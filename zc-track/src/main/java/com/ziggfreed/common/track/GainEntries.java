package com.ziggfreed.common.track;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.loot.stamp.StatWords;
import com.ziggfreed.common.progress.gate.GateEvaluator;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateRefusal;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.RefusalLines;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.stats.condition.ActConditions;
import com.ziggfreed.common.stats.condition.BoundGrants;
import com.ziggfreed.common.stats.condition.ConditionalStats;
import com.ziggfreed.common.stats.page.GiverRows;
import com.ziggfreed.common.stats.page.StatPageDetail;
import com.ziggfreed.common.stats.page.StatPageEntry;
import com.ziggfreed.common.stats.page.StatPageRow;
import com.ziggfreed.common.stats.page.StatPageSource;
import com.ziggfreed.common.stats.page.StatPageSources;
import com.ziggfreed.common.stats.sources.StatContribution;
import com.ziggfreed.common.stats.sources.StatContribution.How;
import com.ziggfreed.common.stats.sources.StatContribution.State;
import com.ziggfreed.common.stats.sources.StatLine;
import com.ziggfreed.common.stats.sources.StatSheet;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.boost.BoostAsset;
import com.ziggfreed.common.track.boost.BoostConfig;
import com.ziggfreed.common.track.boost.BoostText;
import com.ziggfreed.common.track.gain.GainAct;
import com.ziggfreed.common.track.gain.GainFactors;
import com.ziggfreed.common.track.gain.GainScope;
import com.ziggfreed.common.track.gain.TrackGainStats;
import com.ziggfreed.common.track.pick.PickPicture;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.util.WarnOnce;

/**
 * The tracks on the Your Stats page, under the group {@value #GROUP}: what each pays the player now over what an act is
 * worth, and why. One for every track on this server that runs the {@value GainFactors#BONUS} factor and reads no other
 * ({@link DerivedSources} leaving out what a consumer switched off), with nothing here naming a track, a step or a mod.
 *
 * <p>Every number is {@link TrackService#preview}'s, the paying chain's own answer, and the rows fold back to it
 * ({@link GainRows}); a gain that stops says what the step that stopped it said ({@link GainPreview#whyStopped}).
 */
public final class GainEntries implements StatPageSource {

    /** The group's word ({@code ziggfreedcommon.statgroup.lang} titles it). */
    static final String GROUP = "xp";

    /** What an entry's id starts with, before its track. */
    private static final String ID = "xp:";

    /** The gain every entry is worked out for, so a row's percent is also what it adds. */
    private static final double ASKED = 100.0;

    private static final WarnOnce FAILURES = new WarnOnce();

    private GainEntries() {
    }

    /** List the tracks for {@code owner}, once, at setup. */
    static void register(@Nonnull String owner) {
        StatPageSources.register(owner + ":track_gain", new GainEntries());
    }

    /** The id of {@code trackId}'s entry (any case), for a link that opens the page on it ({@code StatPages.open}). */
    @Nonnull
    public static String idOf(@Nonnull String trackId) {
        return ID + trackId.trim().toLowerCase(Locale.ROOT);
    }

    @Nonnull
    @Override
    public List<StatPageEntry> entries(@Nonnull Ask ask) {
        PlayerRef player = ask.store().getComponent(ask.player(), PlayerRef.getComponentType());
        if (player == null) {
            return List.of();
        }
        List<StatPageEntry> out = new ArrayList<>();
        for (TrackDef def : TrackService.defs()) {
            try {
                TrackAsset track = def.asset();
                if (track.isDerived() || !track.runs(GainFactors.BONUS) || !DerivedSources.counts(track)) {
                    continue;
                }
                GainPreview preview = TrackService.preview(TrackKey.player(player.getUuid(), def.id()), ASKED);
                if (preview.status() != GainPreview.Status.UNAVAILABLE) {
                    out.add(entry(def, preview, ask));
                }
            } catch (Throwable t) {
                FAILURES.warn("track:" + def.id(), "[track] what " + def.id()
                        + " pays could not be listed on the Your Stats page", t);
            }
        }
        return out;
    }

    @Nonnull
    private static StatPageEntry entry(@Nonnull TrackDef def, @Nonnull GainPreview preview, @Nonnull Ask ask) {
        Message name = TrackText.name(def.asset());
        Message line = switch (preview.status()) {
            case PAYS -> TrackText.line("gain.tile", name,
                    StatWords.signed(tenth(100.0 * (preview.landed() / preview.asked() - 1.0)), true));
            case AT_TOP -> TrackText.line("gain.tile.top", name);
            default -> TrackText.line("gain.tile.none", name);
        };
        boolean stands = preview.pays() || preview.status() == GainPreview.Status.AT_TOP;
        return StatPageEntry.of(idOf(def.id()), GROUP, line, () -> detail(def, name, preview, ask))
                .pictured(picture(def.asset()))
                .standing(stands ? StatPageEntry.State.PLAIN : StatPageEntry.State.IDLE);
    }

    /** The track's own icon, else its category's, where the server pictures one. */
    @Nonnull
    private static Picture picture(@Nonnull TrackAsset track) {
        PickPicture.Reads reads = PickPicture.LIVE;
        String own = track.icon();
        String icon = reads.pictured(own) ? own : reads.categoryIcon(track.category());
        return reads.pictured(icon) ? Picture.item(icon) : Picture.NONE;
    }

    @Nonnull
    private static StatPageDetail detail(@Nonnull TrackDef def, @Nonnull Message name, @Nonnull GainPreview preview,
            @Nonnull Ask ask) {
        return switch (preview.status()) {
            case PAYS -> paying(def, preview, ask);
            case AT_TOP -> new StatPageDetail(List.of(TrackText.line("gain.top", name)), List.of());
            case LOCKED -> new StatPageDetail(locked(def, name, ask.player()), List.of());
            default -> new StatPageDetail(List.of(stopped(preview, name)), List.of());
        };
    }

    /** Why nothing gets through, in the stopping step's own words, else by its name, else only that nothing does. */
    @Nonnull
    private static Message stopped(@Nonnull GainPreview preview, @Nonnull Message name) {
        String why = preview.whyStopped();
        if (why != null) {
            return Msg.key(why, name);
        }
        Message step = GainFactors.nameOf(preview.stoppedBy());
        return step == null ? TrackText.line("gain.stopped", name) : TrackText.line("gain.stopped.by", name, step);
    }

    @Nonnull
    private static List<Message> locked(@Nonnull TrackDef def, @Nonnull Message name,
            @Nonnull Ref<EntityStore> player) {
        List<Message> notes = new ArrayList<>();
        notes.add(TrackText.line("gain.locked", name));
        Message needs = needs(def.asset().liveRequires(), player);
        if (needs != null) {
            notes.add(needs);
        }
        return notes;
    }

    @Nonnull
    private static StatPageDetail paying(@Nonnull TrackDef def, @Nonnull GainPreview preview, @Nonnull Ask ask) {
        Ref<EntityStore> player = ask.player();
        StatSheet sheet = StatSheet.of(player);
        GainRows rows = GainRows.of(preview, sheet::line);
        String of = def.id();

        List<Message> notes = new ArrayList<>();
        notes.add(TrackText.line("gain.pays", preview.asked(), tenth(preview.paid())));
        if (preview.paid() < preview.landed()) {
            notes.add(TrackText.line("gain.cut", tenth(preview.landed()), preview.room()));
        }
        notes.add(TrackText.line("gain.base"));

        List<StatPageDetail.Section> sections = new ArrayList<>();
        for (int i = 0; i < rows.adding().size(); i++) {
            Message title = i == 0 ? TrackText.line("gain.section.adding") : TrackText.line("gain.section.adding.more");
            add(sections, "adding" + i, title, rows.adding().get(i), of, player);
        }
        add(sections, "multiplying", TrackText.line("gain.section.multiplying"), rows.multiplying(), of, player);
        add(sections, "ontop", TrackText.line("gain.section.on_top"), rows.onTop(), of, player);
        if (sections.isEmpty()) {
            notes.add(TrackText.line("gain.nothing"));
        }

        List<GainTerm> waiting = new ArrayList<>(rows.waiting());
        waiting.removeIf(GainEntries::isOff);
        waiting.addAll(waitingOnStats(def, preview, sheet, ask.store(), player));
        if (!waiting.isEmpty()) {
            sections.add(StatPageDetail.Section.notCounting(
                    waiting.stream().map(term -> row(term, of, player)).toList()));
        }
        return new StatPageDetail(notes, sections);
    }

    private static void add(@Nonnull List<StatPageDetail.Section> sections, @Nonnull String id, @Nonnull Message title,
            @Nonnull List<GainTerm> terms, @Nonnull String of, @Nonnull Ref<EntityStore> player) {
        if (!terms.isEmpty()) {
            sections.add(new StatPageDetail.Section(id, title,
                    terms.stream().map(term -> row(term, of, player)).toList(), false));
        }
    }

    /**
     * Is {@code term}, which does not count, a standing boost: one no player holds and nobody started, there only while
     * its own {@code Requires} holds (a festival's XP)? Off, it is no promise to anybody, so nothing lists it.
     */
    private static boolean isOff(@Nonnull GainTerm term) {
        String giver = term.by().giver();
        if (term.by().state() != State.WAITING || !giver.startsWith(GainTerm.BOOST)) {
            return false;
        }
        BoostAsset boost = BoostConfig.getInstance().live(giver.substring(GainTerm.BOOST.length()));
        return boost != null && boost.isStanding();
    }

    /**
     * What the player holds that would raise this track's gain stats and does not now. A grant that counts on some acts
     * alone is one of them only when those acts are this track's gains and it did not just pay.
     */
    @Nonnull
    private static List<GainTerm> waitingOnStats(@Nonnull TrackDef def, @Nonnull GainPreview preview,
            @Nonnull StatSheet sheet, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player) {
        Set<String> paid = new HashSet<>();
        for (GainTerm term : preview.terms()) {
            for (BoundGrants.Held grant : term.grants()) {
                paid.add(StatSheet.given(grant).giver());
            }
        }
        GainScope scope = new GainScope(preview.key(), def, player, store.getExternalData().getWorld());
        GainAct act = GainAct.of(scope.trackId(), scope.categoryId());
        List<GainTerm> out = new ArrayList<>();
        Set<String> read = new HashSet<>();
        for (String id : TrackGainStats.statIdsFor(scope)) {
            StatLine line = sheet.line(id);
            if (line == null || !read.add(line.statId())) {
                continue;
            }
            for (StatContribution one : GiverRows.waiting(line)) {
                Condition[] asks = one.conditions().toArray(new Condition[0]);
                if (!ActConditions.isActScoped(asks) || (!paid.contains(one.giver()) && ActConditions.holdsOnAct(store,
                        player, asks, act, ConditionalStats.now(store), other -> true))) {
                    out.add(GainTerm.adds(one.giver(), one.amount()).with(one));
                }
            }
        }
        return out;
    }

    @Nonnull
    private static StatPageRow row(@Nonnull GainTerm term, @Nonnull String of, @Nonnull Ref<EntityStore> player) {
        StatContribution by = term.by();
        Message figure = by.how() == How.MULTIPLIES ? GiverRows.times(by.amount())
                : term.pool() != null ? TrackText.line("gain.on_top", tenth(by.amount()))
                : StatWords.signed(by.amount(), true);
        return GiverRows.row(of, by, figure, player, () -> under(term, player));
    }

    /** When {@code term} counts, how long it lasts and what its pool still holds. */
    @Nonnull
    private static List<Message> under(@Nonnull GainTerm term, @Nonnull Ref<EntityStore> player) {
        StatContribution by = term.by();
        List<Message> out = new ArrayList<>();
        Message needs = by.state() == State.WAITING ? needs(term.requires(), player) : null;
        Message when = by.state() == State.OUTDONE ? TrackText.line("gain.outdone")
                : needs != null ? needs : GiverRows.when(by);
        if (when != null) {
            out.add(when);
        }
        if (by.secondsLeft() != null) {
            out.add(TrackText.line("gain.left", BoostText.duration(Math.round(by.secondsLeft() * 1000.0))));
        }
        if (term.pool() != null) {
            out.add(TrackText.line("gain.pool", term.pool()));
        }
        return out;
    }

    /** What the player at {@code player} still lacks of {@code gate}, else what it asks; null for one asking nothing. */
    @Nullable
    private static Message needs(@Nullable GateSpec gate, @Nonnull Ref<EntityStore> player) {
        if (gate == null) {
            return null;
        }
        List<GateRefusal> asks = StoreGates.refusals(gate,
                GateQuery.of(FactorContext.about(player.getStore(), player)));
        if (asks.isEmpty()) {
            asks = GateEvaluator.asks(gate);
        }
        return asks.isEmpty() ? null : RefusalLines.bestLineOf(asks);
    }

    /** {@code value} to one decimal, as every total here reads. */
    private static double tenth(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
