package com.ziggfreed.common.track;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.util.MessageUtil;
import com.ziggfreed.common.commerce.page.CommerceRefusals;
import com.ziggfreed.common.cost.Cost;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.i18n.ContentArgs;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.loot.claim.Claim;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.proc.CounterConfig;
import com.ziggfreed.common.proc.ProcAsset;
import com.ziggfreed.common.proc.ProcConfig;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackCategoryAsset;
import com.ziggfreed.common.track.asset.TrackCategoryConfig;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.track.curve.CurveTable;
import com.ziggfreed.common.track.pick.PickOptionAsset;
import com.ziggfreed.common.track.pick.PickOptionConfig;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.track.pick.PickService.Status;
import com.ziggfreed.common.track.pick.PickTextAsset;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.pick.TrackPickConfig;
import com.ziggfreed.common.track.pick.TrackPickRespecAsset;
import com.ziggfreed.common.track.stance.StanceText;
import com.ziggfreed.common.track.stance.Stances;
import com.ziggfreed.common.util.WarnOnce;

/**
 * Every word the track module says: its lines are keys in {@code ziggfreedcommon.track.lang}, and a track or a
 * tier is called by its own authored key, else its id. Why a pick, a respec or a build swap was refused, and what a
 * respec did, read here once ({@link #refusal(Status, int, Message)}, {@link #refusal(Status)}, {@link #respecLine}),
 * for every page that offers one (a track's tree, a trainer), so no two pages word one answer two ways.
 */
public final class TrackText {

    /** The key family every line here resolves under. */
    public static final String PREFIX = "ziggfreedcommon.track.";

    /**
     * The token a reward leaf of a track's {@code Unlocks} or {@code Prestige.Rewards} writes for the paying track's
     * name ({@link #plainName}), filled when the row pays, as {@code {Track}} is filled with its id: one row on a
     * parent track names each track under it in its own words.
     */
    public static final String NAME_TOKEN = "{TrackName}";

    /** Each consumer's names for its own tracks ({@link #nameSource}), by owner. */
    private static final Map<String, Function<String, Message>> NAME_SOURCES = new ConcurrentHashMap<>();

    /** The name sources that threw, each said once until it is registered again. */
    private static final WarnOnce FAILURES = new WarnOnce();

    private TrackText() {
    }

    /**
     * A consumer answers its own pick-text sentinels here: an argument an author writes as {@code "<prefix><rest>"}
     * (for instance {@code "@yourmod:LogKeep:10"}, the prefix {@code "@yourmod:"}) reaches {@code source} with
     * {@code rest}, and a typed number or a {@code Message} it answers is bound in place of the sentinel, so a line
     * quoting an owner's setting follows the setting. Registering again under one prefix replaces its source. The
     * prefix starts with {@code @} and is not one this module reads. Where nothing answers (the consumer's mod is not
     * running, or its source answers null), a sentinel ending in {@code :<whole number>} binds that number, so its line
     * quotes the authored figure; else a registered word reads as nothing ({@link ContentArgs#unanswered}). The one
     * registry is zc-core's {@link ContentArgs#source}, so the word reads the same in a shop offer's or a Claim's text
     * as in a pick's.
     */
    public static void argSource(@Nonnull String prefix, @Nonnull Function<String, Object> source) {
        ContentArgs.source(prefix, source);
    }

    /** One of this module's lines, its arguments bound as given. */
    @Nonnull
    public static Message line(@Nonnull String key, @Nonnull Object... args) {
        return Msg.key(PREFIX + key, args);
    }

    /**
     * What {@code track} is called: its {@code Text.TitleKey}, else a consumer's name for it ({@link #nameSource}), else
     * its id.
     */
    @Nonnull
    public static Message name(@Nonnull TrackAsset track) {
        String key = track.titleKey();
        if (key != null) {
            return Msg.key(key);
        }
        Message sourced = sourcedName(track.getId());
        return sourced != null ? sourced : Msg.raw(track.getId());
    }

    /** What the first consumer with a name for {@code trackId} calls it, or null; a source that throws has none. */
    @Nullable
    private static Message sourcedName(@Nonnull String trackId) {
        for (Map.Entry<String, Function<String, Message>> source : NAME_SOURCES.entrySet()) {
            try {
                Message name = source.getValue().apply(trackId);
                if (name != null) {
                    return name;
                }
            } catch (Throwable t) {
                FAILURES.warn(source.getKey(), "[track] '" + source.getKey() + "' could not name the track '" + trackId
                        + "', so it is named as if that source were not there", t);
            }
        }
        return null;
    }

    /** What the track {@code trackId} is called, or null when no folded track has that id. */
    @Nullable
    public static Message nameOf(@Nullable String trackId) {
        if (!TrackAsset.usableId(trackId)) {
            return null;
        }
        TrackAsset track = TrackConfig.getInstance().resolve(trackId.trim());
        return track == null ? null : name(track);
    }

    /**
     * A consumer that keeps some tracks' names in its own words (an older file's name, which the track's own file does
     * not write) answers them here, per owner, null for a track it has no name for. {@link #name} asks for a track whose
     * file writes no {@code Text.TitleKey}; {@link #plainName} asks before it reads that key, so a reward keeps the
     * consumer's word. Registering again under one owner replaces its source.
     */
    public static void nameSource(@Nonnull String owner, @Nonnull Function<String, Message> source) {
        NAME_SOURCES.put(owner, source);
        FAILURES.forget(owner);
    }

    /**
     * What the track {@code trackId} is called, as plain text in the server's own language: a consumer's name for it
     * ({@link #nameSource}), else its {@code Text.TitleKey}, else its id as written. The words a reward leaf's
     * {@value #NAME_TOKEN} reads when the row pays (a command or a message naming the paying track). Never throws.
     */
    @Nonnull
    public static String plainName(@Nonnull String trackId) {
        try {
            Message name = sourcedName(trackId);
            if (name == null) {
                name = nameOf(trackId);
            }
            String text = name == null ? null : MessageUtil.formatMessageToPlainString(name.getFormattedMessage());
            return text == null || text.isBlank() ? trackId : text;
        } catch (Throwable t) {
            return trackId;
        }
    }

    /** What the category {@code categoryId} is called: its own {@code TitleKey}, else its id. */
    @Nonnull
    public static Message categoryName(@Nonnull String categoryId) {
        TrackCategoryAsset category = TrackCategoryConfig.getInstance().category(categoryId);
        String key = category == null ? null : category.getTitleKey();
        return key == null || key.isBlank() ? Msg.raw(categoryId) : ContentKeys.tr(key);
    }

    /**
     * What starts a pick text argument that reads a proc's own number: {@code "@proc:<Proc id>.Seconds"}, its wait, or
     * {@code "@proc:<Proc id>.<Leaf>"}, the number at that dotted path inside the proc as the resolved file holds it (an
     * owner's retune included): at the proc's own top level, else inside the first of its {@code Actions} that writes it
     * ({@code "@proc:Herd.Lead.Radius"}, {@code "@proc:Mark.ApplyEffect.Duration"}), a formula read at its
     * {@code Base}.
     */
    public static final String PROC_SECONDS = "@proc:";

    /**
     * What starts a pick text argument that reads a counter's own size: {@code "@counter:<Counter id>.Size"}, the
     * {@code Size.Base} of the resolved counter (an owner's retune included), so a line saying how many it takes
     * follows the counter and quotes no copied number.
     */
    public static final String COUNTER_SIZE = "@counter:";

    /**
     * A pick text's own words past {@link ContentArgs}: {@code @proc:<Proc id>.Seconds}, the seconds of that proc's
     * {@code Cooldown} as the resolved file (an owner's retune included) holds them, a typed number; null for a proc
     * that is none or names no whole wait, so the authored text stays as written. A line saying how often a talent
     * works reads it from the proc, so a retune on the owner screen changes the line with it; any other number the proc
     * holds reads the same way, {@code @proc:<Proc id>.<Leaf>} ({@link #procLeaf}). It also answers
     * {@link #COUNTER_SIZE}. A consumer's word ({@link #argSource}, like {@code @build:}) is asked first, by
     * {@link ContentArgs}, and one nothing answers reads as {@link ContentArgs#unanswered} says (the number it ends in).
     */
    private static final ContentTextAsset.ArgLookup PROC_ARGS = sentinel -> {
        if (sentinel.startsWith(COUNTER_SIZE) && sentinel.endsWith(".Size")) {
            String counter = sentinel.substring(COUNTER_SIZE.length(), sentinel.length() - ".Size".length()).trim();
            CounterConfig.Def def = counter.isEmpty() ? null
                    : CounterConfig.getInstance().live(counter.toLowerCase(Locale.ROOT));
            FactorFormula size = def == null ? null : def.asset().size();
            Double base = size == null ? null : size.getBase();
            if (base == null || base <= 0 || !Double.isFinite(base)) {
                return null;
            }
            return base;
        }
        if (sentinel.startsWith(PROC_SECONDS) && !sentinel.endsWith(".Seconds")) {
            return procLeaf(sentinel.substring(PROC_SECONDS.length()));
        }
        if (!sentinel.startsWith(PROC_SECONDS)) {
            // A word no source answered: ContentArgs.unanswered's one fallback reads it (the number it ends in).
            return null;
        }
        String id = sentinel.substring(PROC_SECONDS.length(), sentinel.length() - ".Seconds".length()).trim();
        ProcAsset proc = id.isEmpty() ? null : ProcConfig.getInstance().resolve(id);
        ProcAsset.Cooldown cooldown = proc == null ? null : proc.cooldown();
        FactorFormula seconds = cooldown == null ? null : cooldown.seconds();
        Double base = seconds == null ? null : seconds.getBase();
        if (base == null || base <= 0 || !Double.isFinite(base)) {
            return null;
        }
        return base;
    };

    /**
     * {@code word} ({@code <Proc id>.<Leaf>}) as the number at that leaf of the resolved proc, a typed number; null for
     * a proc that is none or a leaf holding no number, so the authored text stays as written.
     */
    @Nullable
    private static Object procLeaf(@Nonnull String word) {
        int dot = word.indexOf('.');
        if (dot <= 0 || dot == word.length() - 1) {
            return null;
        }
        ProcAsset proc = ProcConfig.getInstance().resolve(word.substring(0, dot).trim());
        Double value = proc == null ? null : leafNumber(OwnerLifts.encoded(proc, ProcAsset.CODEC),
                word.substring(dot + 1).trim());
        return value == null || !Double.isFinite(value) ? null : value;
    }

    /**
     * The number at the dotted {@code path} inside an encoded proc: at its top level, else inside the first of its
     * {@code Actions} that writes the path; a formula ({@code Base} and its factors) read at its {@code Base}. Null when
     * none holds a number there. Pure.
     */
    @Nullable
    static Double leafNumber(@Nullable JsonObject proc, @Nonnull String path) {
        if (proc == null || path.isBlank()) {
            return null;
        }
        Double own = numberOf(OwnerLifts.elementAt(proc, path));
        if (own != null) {
            return own;
        }
        JsonElement actions = proc.get("Actions");
        if (actions != null && actions.isJsonArray()) {
            for (JsonElement action : actions.getAsJsonArray()) {
                Double found = action.isJsonObject() ? numberOf(OwnerLifts.elementAt(action.getAsJsonObject(), path))
                        : null;
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** A number, or a formula's {@code Base}, as a double; null for anything else. */
    @Nullable
    private static Double numberOf(@Nullable JsonElement value) {
        if (value != null && value.isJsonObject()) {
            value = value.getAsJsonObject().get("Base");
        }
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                ? value.getAsDouble() : null;
    }

    /**
     * What the option or pick {@code id} is called: an option file's {@code Text.TitleKey}, else a pick file's, its
     * slots filled from {@code Text.TextArgs.Title} ({@link ContentArgs}: a family's one key naming each member, a
     * skill's or a foe family's name nested from its own key), else the id as written.
     */
    @Nonnull
    public static Message pickName(@Nullable String id) {
        if (id == null || id.isBlank()) {
            return Msg.raw("");
        }
        String trimmed = id.trim();
        ContentTextAsset text = pickText(trimmed, true);
        String key = text == null ? null : blankToNull(text.getTitleKey());
        return key != null ? ContentKeys.tr(key, ContentArgs.expand(text.titleArgs(), argsOf(trimmed)))
                : Msg.raw(trimmed);
    }

    /**
     * {@link #PROC_ARGS} for the pick {@code id}'s own text, where a {@code PickService.BUILD_WORD} naming no pick
     * ({@code "@build:"}, {@code "@build:.Last"}) reads the pick itself: so one skeleton's line ("Opens saved build
     * {0}") serves every key written under it, each saying the build its own row numbers.
     */
    @Nonnull
    private static ContentTextAsset.ArgLookup argsOf(@Nonnull String id) {
        return sentinel -> {
            if (sentinel.startsWith(PickService.BUILD_WORD)) {
                String rest = sentinel.substring(PickService.BUILD_WORD.length()).trim();
                if (rest.isEmpty() || rest.startsWith(".")) {
                    return PickService.buildWord(id + rest);
                }
            }
            return PROC_ARGS.resolve(sentinel);
        };
    }

    /**
     * The description of the option or pick {@code id}: its file's {@code Text.FlavorKey} (an option's first, then a
     * pick's), its slots filled from {@code Text.TextArgs.Flavor} as {@link #pickName} fills a name; null when it
     * names none, so a surface shows no line.
     */
    @Nullable
    public static Message pickDescription(@Nullable String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        ContentTextAsset text = pickText(id.trim(), false);
        String key = text == null ? null : blankToNull(text.getFlavorKey());
        return key == null ? null : ContentKeys.tr(key, ContentArgs.expand(text.flavorArgs(), argsOf(id.trim())));
    }

    /**
     * What the pick {@code id} does at {@code rank} that no number of it says: its file's {@code Text.Ranks} sentences
     * the rank has reached, their slots filled as {@link #pickDescription} fills a description's. A sentence with a slot
     * nothing answers (a file it points at not loaded) is left out: it is true only with its number. Empty for a pick
     * that writes none.
     */
    @Nonnull
    public static List<Message> rankLines(@Nullable String id, int rank) {
        TrackPickAsset pick = id == null || id.isBlank() || rank <= 0 ? null
                : TrackPickConfig.getInstance().resolve(id.trim());
        List<Message> out = new ArrayList<>();
        if (pick != null) {
            for (PickTextAsset.RankLine line : pick.ranksAt(rank)) {
                Object[] slots = ContentArgs.expandAnswered(line.args(rank), argsOf(id.trim()));
                if (slots != null) {
                    out.add(ContentKeys.tr(line.key(), slots));
                }
            }
        }
        return out;
    }

    /** The {@code Text} of the option file {@code id} names if it writes the key asked for, else the pick file's. */
    @Nullable
    private static ContentTextAsset pickText(@Nonnull String id, boolean title) {
        PickOptionAsset option = PickOptionConfig.getInstance().resolve(id);
        ContentTextAsset text = option == null ? null : option.getText();
        if (text != null && blankToNull(title ? text.getTitleKey() : text.getFlavorKey()) != null) {
            return text;
        }
        TrackPickAsset pick = TrackPickConfig.getInstance().resolve(id);
        return pick == null ? null : pick.getText();
    }

    @Nullable
    private static String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** What the branch {@code branch} of {@code track}'s tree is called: its {@code Branches} TitleKey, else its id. */
    @Nonnull
    public static Message branchName(@Nonnull TrackAsset track, @Nullable String branch) {
        TrackAsset.Branch declared = track.branch(branch);
        String key = declared == null ? null : declared.titleKey();
        return key != null ? Msg.key(key) : Msg.raw(branch == null ? "" : branch.trim());
    }

    /**
     * Why a take of a pick that opens at {@code opensAt} on the track called {@code track} was or would be refused
     * ({@code PickService.take}'s answer, or the status a page reads before it), in the player's words: the level
     * it opens at for {@link Status#NOT_OPEN}, else {@link #refusal(Status)}.
     */
    @Nonnull
    public static Message refusal(@Nonnull Status status, int opensAt, @Nonnull Message track) {
        return refusal(status, opensAt, track, null);
    }

    /**
     * {@link #refusal(Status, int, Message)} for a page that knows what the player still lacks of the pick's price
     * ({@code unpaid}: a take's {@code Result.unpaid}, or {@code PickService.unpaid} read before a press), so a price
     * they cannot pay says what is missing ({@link #cannotPay}).
     */
    @Nonnull
    public static Message refusal(@Nonnull Status status, int opensAt, @Nonnull Message track, @Nullable Cost unpaid) {
        return status == Status.NOT_OPEN ? levelNeeded(opensAt, track)
                : status == Status.CANNOT_PAY ? cannotPay(unpaid) : refusal(status);
    }

    /** {@link #refusal(Status, int, Message, Cost)} straight off a take's result. */
    @Nonnull
    public static Message refusal(@Nonnull PickService.Result result, int opensAt, @Nonnull Message track) {
        return refusal(result.status(), opensAt, track, result.unpaid());
    }

    /**
     * Why a write on a player's picks (a take, a respec, a build swap, a re-spend) was refused, for an answer that
     * names nothing: one sentence per status, a pick not open yet reading as one whose needs are unmet (the take's
     * own form, {@link #refusal(Status, int, Message)}, names the level), and every status with nothing to say to a
     * player (unknown, not live, a lost build) the one "not right now" line.
     */
    @Nonnull
    public static Message refusal(@Nonnull Status status) {
        return switch (status) {
            case NOT_OPEN, LOCKED -> line("refused.locked");
            case NEEDS_PREREQUISITE -> line("refused.before");
            case NODE_TAKEN -> line("refused.node");
            case NO_POINTS -> line("refused.points");
            case SPEND_CAP -> line("refused.cap");
            case MAXED -> line("refused.maxed");
            case ELSEWHERE -> line("refused.elsewhere");
            case CANNOT_PAY -> line("refused.pay");
            case IN_COMBAT -> line("refused.combat");
            case IN_ENCOUNTER -> line("refused.encounter");
            default -> line("refused.other");
        };
    }

    /**
     * Why a write on a player's picks was refused, straight off its result: {@link #refusal(Status)}, except that a
     * price the player could not pay says what they still lack ({@link #cannotPay}).
     */
    @Nonnull
    public static Message refusal(@Nonnull PickService.Result result) {
        return refusal(result, null);
    }

    /**
     * {@link #refusal(PickService.Result)} for an operator's line about another player: a price not paid says what
     * {@code who} still lacks ("Mira still needs ..."); of the reader when null. Null when {@code who} is named and
     * there is nothing to weigh ({@link #cannotPay(Cost, Message)}): the command's own sentence then stands alone.
     */
    @Nullable
    public static Message refusal(@Nonnull PickService.Result result, @Nullable Message who) {
        return result.status() == Status.CANNOT_PAY ? cannotPay(result.unpaid(), who) : refusal(result.status());
    }

    /**
     * Why a hold or a release was refused, straight off its result ({@code Stances.hold}, {@code release} or the check a
     * page reads before them): {@link #refusal(Stances.Status)}, except that a price the player could not pay says what
     * they still lack ({@link #cannotPay}).
     */
    @Nonnull
    public static Message refusal(@Nonnull Stances.Result result) {
        return refusal(result, null);
    }

    /**
     * {@link #refusal(Stances.Result)} for an operator's line about {@code who}; of the reader when null. Null as
     * {@link #refusal(PickService.Result, Message)} is.
     */
    @Nullable
    public static Message refusal(@Nonnull Stances.Result result, @Nullable Message who) {
        return result.status() == Stances.Status.CANNOT_PAY ? cannotPay(result.unpaid(), who)
                : refusal(result.status());
    }

    /**
     * A price the player could not pay, said as every refusal for a price in the library says it: what they still lack
     * of it ({@code unpaid}, {@link CommerceRefusals#need}), else, with nothing to weigh, that it cannot be paid.
     */
    @Nonnull
    public static Message cannotPay(@Nullable Cost unpaid) {
        return cannotPay(unpaid, null);
    }

    /**
     * {@link #cannotPay(Cost)} said of {@code who} ("Mira still needs ..."); of the reader when null. With nothing to
     * weigh (the price unread, or met between the charge and the weigh) a line about {@code who} adds nothing and this
     * is null; only the reader's own line falls back to "You cannot pay for this yet" ({@code refused.pay}).
     */
    @Nullable
    public static Message cannotPay(@Nullable Cost unpaid, @Nullable Message who) {
        if (unpaid == null || unpaid.isFree()) {
            return who == null ? line("refused.pay") : null;
        }
        return CommerceRefusals.need(unpaid, null, who);
    }

    /**
     * Why a hold or a release of a stance's face was refused ({@code Stances.hold} and {@code release}, or the status
     * a page reads before it), in the player's words: the stance's own lines ({@code ziggfreedcommon.stance.lang}),
     * and for a fight, an encounter or a price the very lines a pick's refusal says.
     */
    @Nonnull
    public static Message refusal(@Nonnull Stances.Status status) {
        return switch (status) {
            case NOT_OWNED -> StanceText.line("refused.not_owned");
            case ALREADY_HELD -> StanceText.line("refused.held");
            case KIND_FULL -> StanceText.line("refused.kind");
            case NO_SLOT -> StanceText.line("refused.slot");
            case NOT_HELD -> StanceText.line("refused.not_held");
            case NOT_HERE -> StanceText.line("refused.here");
            case IN_COMBAT -> line("refused.combat");
            case IN_ENCOUNTER -> line("refused.encounter");
            case CANNOT_PAY -> line("refused.pay");
            default -> line("refused.other");
        };
    }

    /**
     * {@link Status#NODE_TAKEN} for a page that knows which face closed the choice off: the face the player holds
     * ({@code face}) and the track it is held on ({@code track}), so they know what to undo or respec.
     */
    @Nonnull
    public static Message nodeTaken(@Nonnull Message face, @Nonnull Message track) {
        return line("refused.node.face", face, track);
    }

    /** The line that asks for level {@code level} on the track called {@code track} first. */
    @Nonnull
    public static Message levelNeeded(int level, @Nonnull Message track) {
        return line("refused.level", level, track);
    }

    /**
     * What a player's own respec of the track called {@code track} answered ({@code PickService.buyRespec}): done,
     * with how many picks it cleared ({@code cleared}); nothing to clear (also what a respec offer reads before
     * there is anything to clear); else why it was refused ({@link #refusal(Status)}).
     */
    @Nonnull
    public static Message respecLine(@Nonnull Status status, int cleared, @Nonnull Message track) {
        return switch (status) {
            case DONE -> line("respec.done", track, cleared);
            case NOTHING -> line("respec.nothing", track);
            default -> refusal(status);
        };
    }

    /**
     * {@link #respecLine(Status, int, Message)} straight off a respec's result, a price the player could not pay saying
     * what they still lack ({@link #refusal(PickService.Result)}).
     */
    @Nonnull
    public static Message respecLine(@Nonnull PickService.Result result, @Nonnull Message track) {
        return result.status() == Status.CANNOT_PAY ? refusal(result)
                : respecLine(result.status(), result.count(), track);
    }

    /**
     * What a player's respec of a kind of pick, the respec called {@code respec}, answered
     * ({@code PickService.respecKind}): done, with how many picks it cleared; nothing to clear (also what an offer of
     * it reads before there is anything); else why it was refused ({@link #refusal(Status)}).
     */
    @Nonnull
    public static Message respecKindLine(@Nonnull Status status, int cleared, @Nonnull Message respec) {
        return switch (status) {
            case DONE -> line("respec.kind.done", respec, cleared);
            case NOTHING -> line("respec.kind.nothing", respec);
            default -> refusal(status);
        };
    }

    /**
     * {@link #respecKindLine(Status, int, Message)} straight off a kind respec's result, a price the player could not pay
     * saying what they still lack ({@link #refusal(PickService.Result)}).
     */
    @Nonnull
    public static Message respecKindLine(@Nonnull PickService.Result result, @Nonnull Message respec) {
        return result.status() == Status.CANNOT_PAY ? refusal(result)
                : respecKindLine(result.status(), result.count(), respec);
    }

    /** What the respec {@code respec} is called: its TitleKey, else its id. */
    @Nonnull
    public static Message respecName(@Nonnull TrackPickRespecAsset respec) {
        String key = respec.titleKey();
        return key != null ? Msg.key(key) : Msg.raw(respec.getId() == null ? "" : respec.getId());
    }

    /** What {@code tier} is called: its {@code Name}, else its id. */
    @Nonnull
    public static Message tierName(@Nonnull CurveTable.Tier tier) {
        return tier.nameKey() != null ? Msg.key(tier.nameKey()) : Msg.raw(tier.id());
    }

    /**
     * A Claim title argument naming {@code track}: its title key, resolved on the reader's own client, else its id
     * as written ({@link Claim#keyArg}).
     */
    @Nonnull
    public static String claimNameArg(@Nonnull TrackAsset track) {
        String key = track.titleKey();
        return key != null ? Claim.keyArg(key) : track.getId();
    }
}
