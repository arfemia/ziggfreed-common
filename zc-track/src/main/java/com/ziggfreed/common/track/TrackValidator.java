package com.ziggfreed.common.track;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.grant.Grant;
import com.ziggfreed.common.grant.StatGrant;
import com.ziggfreed.common.inventory.ItemIds;
import com.ziggfreed.common.loot.reward.RewardKinds;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.match.MatchSets;
import com.ziggfreed.common.match.When;
import com.ziggfreed.common.progress.asset.RewardEntryAsset;
import com.ziggfreed.common.progress.gate.GateClause;
import com.ziggfreed.common.progress.gate.GateRuntime;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.GateValidator;
import com.ziggfreed.common.stats.MirroredStats;
import com.ziggfreed.common.stats.StatIndexCache;
import com.ziggfreed.common.stats.condition.ActConditions;
import com.ziggfreed.common.track.asset.SlotRow;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackCategoryConfig;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.track.asset.TrackCurveAsset;
import com.ziggfreed.common.track.asset.TrackCurveConfig;
import com.ziggfreed.common.track.boost.BoostValidator;
import com.ziggfreed.common.track.curve.CurveTable;
import com.ziggfreed.common.track.gain.GainFactors;
import com.ziggfreed.common.track.pick.PickRespecValidator;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.pick.TrackPickConfig;
import com.ziggfreed.common.track.pick.TrackPicks;
import com.ziggfreed.common.track.source.OwnClimbs;
import com.ziggfreed.common.track.source.SourcePace;
import com.ziggfreed.common.track.source.SourceRow;
import com.ziggfreed.common.track.source.TrackRoutes;
import com.ziggfreed.common.track.source.TrackSourceAsset;
import com.ziggfreed.common.track.source.TrackSourceConfig;
import com.ziggfreed.common.track.source.TrackSourceKinds;
import com.ziggfreed.common.track.source.TrackSources;
import com.ziggfreed.common.track.fusion.FusionValidator;
import com.ziggfreed.common.track.stance.StanceValidator;
import com.ziggfreed.common.track.world.TrackRules;
import com.ziggfreed.common.track.world.TrackWorldRuleAsset;
import com.ziggfreed.common.track.world.TrackWorldRuleConfig;
import com.ziggfreed.common.ui.icon.ItemQualityLook;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.validation.BootAudit;
import com.ziggfreed.common.world.WhereValidator;
import com.ziggfreed.common.world.WorldSelector;
import com.ziggfreed.common.validation.Finding;
import com.ziggfreed.common.validation.Severity;

/**
 * The content audit over tracks and their curves, filed under the {@value #DOMAIN} domain. Split the way every
 * validator in this family is: {@link #audit()} is the engine walk (it never throws), and
 * {@link #audit(Collection, Collection, Predicate, Predicate, Predicate)} the pure core. {@link #logErrorsOnce()}
 * logs the ERRORs once at boot, unless the process asked for zc's boot audit, whose {@value #LOG_LABEL} pass
 * prints every finding, so an error prints once either way. A switched-off track is skipped, except for its id.
 *
 * <ul>
 *   <li>ERROR {@link #RESERVED_CHARACTER} (a track id with {@code @}: such a track is never usable),
 *       {@link #NO_CURVE}, {@link #PIECE_SHAPE} (a piece with both or neither of Hybrid and Floors),
 *       {@link #PIECE_WITHOUT_TO}, {@link #FLOORS_NOT_ASCENDING}, {@link #TOO_MANY_LEVELS};</li>
 *   <li>WARNING {@link #UNKNOWN_CURVE}, {@link #UNKNOWN_CATEGORY}, {@link #UNKNOWN_MIRROR_STAT} (from the pure core
 *       only: a {@code Mirror} may name a reading no stat file ships, and every live track's own {@code Mirror} is
 *       claimed, {@code TrackMirrors}, so the engine walk accepts every switched-on track's; a misspelled one shows
 *       where content reads the intended id, which {@code hytale:stat} names once as unknown),
 *       {@link #UNKNOWN_REWARD_KIND} (an unknown id is a warning: its owner may register later or be a mod this
 *       server does not run), {@link #UNLOCK_WITHOUT_LEVEL}, {@link #UNLOCK_WITHOUT_REWARDS},
 *       {@link #DUPLICATE_UNLOCK_KEY} (two rows of one track known by one key: they share one record),
 *       {@link #PRESTIGE_OUT_OF_REACH}, {@link #CAP_PAST_CURVE}, {@link #TIER_PAST_TOP}, and the gate audit's
 *       findings over a track's {@code Requires};</li>
 *   <li>WARNING, for derived tracks ({@link #auditDerived}): {@link #DERIVED_WITHOUT_SOURCES},
 *       {@link #UNKNOWN_DERIVED_SOURCE}, {@link #DERIVED_FROM_DERIVED};</li>
 *   <li>WARNING, for growth ({@link #auditGrowth}): {@link #UNKNOWN_GAIN_FACTOR}, {@link #PRESTIGE_GAIN_UNPAID} (a
 *       prestiging track whose {@code Prestige.GainPercent} is above 0 and whose {@code Gain.Factors} names no
 *       factor to pay it: {@code Prestige}, or {@code Boost} under {@code Prestige.InBoostCap}),
 *       {@link #SOURCE_WITHOUT_TRACK},
 *       {@link #UNKNOWN_SOURCE_TRACK}, {@link #SOURCE_WITHOUT_KIND}, {@link #UNKNOWN_SOURCE_KIND} (any kind it answers,
 *       {@code AlsoKinds} included), {@link #UNKNOWN_SOURCE_ROUTE} (a {@code Route} no mod registered),
 *       {@link #UNKNOWN_SOURCE_SET} (a {@code BlockFamily:} or {@code NpcGroup:} key in a source's {@code Rows},
 *       {@code When.Match} or {@code When.Qualifier} naming a set this server does not have, or a set key naming
 *       nothing, which matches nothing; an {@code ItemTag:} key is never judged, since any item may carry any tag),
 *       {@link #SOURCE_PAYS_NOTHING}, {@link #RULE_WITHOUT_WHERE}, {@link #UNKNOWN_RULE_TRACK},
 *       {@link #DUPLICATE_RULE_WHERE} (two rule files naming the same worlds: one shadows the other),
 *       {@link #CONFLICTING_RULE_TRACK} (one id both allowed and turned off: it stays off), the gate audit over a
 *       source's {@code Requires} and the {@code Where} audit over a world rule file's ({@link #auditWorldRules}
 *       is the rules' part alone, for a consumer's own audit), a skeleton source ({@code Abstract}) weighed by none
 *       of them; the source generators' findings ({@code source.TrackSourceGenerators}, with zc-progression's
 *       {@code GeneratorCore}'s own);</li>
 *   <li>for picks: the fold's own findings ({@code TrackPicks}: ERROR {@code UNRESOLVED_PICK_TOKEN} and
 *       {@code UNREADABLE_PICK_GRANTS}, an option left out; WARNING {@code PICK_WITHOUT_TRACK},
 *       {@code UNKNOWN_PICK_TRACK}, {@code UNKNOWN_PICK_OPTION}, {@code GROUP_WITHOUT_LEVEL},
 *       {@code GROUP_WITHOUT_OPTIONS}), then WARNING
 *       {@link #UNKNOWN_PICK_PREREQUISITE}, {@link #UNKNOWN_COST_TRACK}, {@link #COST_WITHOUT_POINTS},
 *       {@link #WHERE_ON_CHOICE} (a choice naming trainers, which no trainer's page offers),
 *       {@link #PRICE_ON_CHOICE} (a choice with a {@code Cost.Price}, which only a pick bought outright is charged),
 *       {@link #UNKNOWN_SCALING_CURVE}, {@link #SCALING_WITHOUT_PRICE} (a {@code Cost.Scaling} on a choice or a pick
 *       with no price, which grows nothing),
 *       {@link #UNKNOWN_GRANT_STAT} ({@link #auditPicks}; also over a track's {@code Points.Grants}), each finding of
 *       a grant scoped to an act under zc-entity's {@code ActConditions} codes ({@code ACT_KINDS_MIXED},
 *       {@code ACT_STAT_UNREAD}, {@code ACT_UNKNOWN_TRACK} and the rest, over both lists) and the gate
 *       audit over a pick's {@code Requires}; the kind respecs' own audit ({@code pick.PickRespecValidator});</li>
 *   <li>WARNING, for the trees' looks ({@link #auditLooks}): {@link #UNKNOWN_PICK_FRAME},
 *       {@link #UNREADABLE_BRANCH_COLOR};</li>
 *   <li>WARNING, for trees ({@link #auditTrees}): {@link #UNDECLARED_BRANCH}, {@link #UNKNOWN_GATE_BRANCH}, {@link #UNKNOWN_STARTER_PICK}, {@link #RESERVED_PICK_ID},
 *       {@link #UNKNOWN_LOADOUT_SLOT_PICK} (a track's own {@code Loadouts.Slots}
 *       row, its {@code Requires} the gate audit's); then the shape audit
 *       ({@link TrackTreeAudit}: branches, row gates and their slack, branch totals, node faces, the starter build
 *       walked to the whole pool, stat ceilings, grant kinds) and the pick generators' findings
 *       ({@code TrackPickGenerators}, with zc-progression's {@code GeneratorCore}'s own).</li>
 *   <li>The boosts' own audit ({@code boost.BoostValidator}, its {@code boost} domain), run inside this one so the
 *       boot audit and the once-at-boot error log carry it.</li>
 * </ul>
 */
@Internal
public final class TrackValidator {

    public static final String DOMAIN = "track";

    /** The label this audit's lines carry, in zc's boot audit. */
    public static final String LOG_LABEL = "[track] audit";

    public static final String RESERVED_CHARACTER = "RESERVED_CHARACTER";
    public static final String NO_CURVE = "NO_CURVE";
    public static final String UNKNOWN_CURVE = "UNKNOWN_CURVE";
    public static final String UNKNOWN_CATEGORY = "UNKNOWN_CATEGORY";
    public static final String UNKNOWN_MIRROR_STAT = "UNKNOWN_MIRROR_STAT";
    public static final String UNKNOWN_REWARD_KIND = "UNKNOWN_REWARD_KIND";
    public static final String UNLOCK_WITHOUT_LEVEL = "UNLOCK_WITHOUT_LEVEL";
    public static final String UNLOCK_WITHOUT_REWARDS = "UNLOCK_WITHOUT_REWARDS";
    /** An unlock row's {@code {Track}}-filled item that no pack loads for that track (its Claim leaves it out). */
    public static final String UNLOCK_ITEM_NOT_LOADED = "UNLOCK_ITEM_NOT_LOADED";
    public static final String PRESTIGE_OUT_OF_REACH = "PRESTIGE_OUT_OF_REACH";
    public static final String CAP_PAST_CURVE = "CAP_PAST_CURVE";
    public static final String PIECE_SHAPE = "PIECE_SHAPE";
    public static final String PIECE_WITHOUT_TO = "PIECE_WITHOUT_TO";
    public static final String FLOORS_NOT_ASCENDING = "FLOORS_NOT_ASCENDING";
    public static final String TOO_MANY_LEVELS = "TOO_MANY_LEVELS";
    public static final String TIER_PAST_TOP = "TIER_PAST_TOP";
    public static final String DUPLICATE_UNLOCK_KEY = "DUPLICATE_UNLOCK_KEY";
    public static final String UNKNOWN_GAIN_FACTOR = "UNKNOWN_GAIN_FACTOR";
    public static final String PRESTIGE_GAIN_UNPAID = "PRESTIGE_GAIN_UNPAID";
    public static final String SOURCE_WITHOUT_TRACK = "SOURCE_WITHOUT_TRACK";
    public static final String UNKNOWN_SOURCE_TRACK = "UNKNOWN_SOURCE_TRACK";
    public static final String SOURCE_WITHOUT_KIND = "SOURCE_WITHOUT_KIND";
    public static final String UNKNOWN_SOURCE_KIND = "UNKNOWN_SOURCE_KIND";
    public static final String UNKNOWN_SOURCE_ROUTE = "UNKNOWN_SOURCE_ROUTE";
    public static final String UNKNOWN_SOURCE_SET = "UNKNOWN_SOURCE_SET";
    public static final String SOURCE_PAYS_NOTHING = "SOURCE_PAYS_NOTHING";
    /** An ERROR: a source row writing both a flat leaf (Xp, PerAmount, PerMaxHealth) and Minutes; it pays flat. */
    public static final String ROW_FLAT_AND_MINUTES = "ROW_FLAT_AND_MINUTES";
    /** A WARNING: a source row priced in minutes on a track whose curve writes no Pace, so it pays nothing. */
    public static final String SOURCE_MINUTES_WITHOUT_PACE = "SOURCE_MINUTES_WITHOUT_PACE";
    public static final String RULE_WITHOUT_WHERE = "RULE_WITHOUT_WHERE";
    public static final String UNKNOWN_RULE_TRACK = "UNKNOWN_RULE_TRACK";
    public static final String DUPLICATE_RULE_WHERE = "DUPLICATE_RULE_WHERE";
    public static final String CONFLICTING_RULE_TRACK = "CONFLICTING_RULE_TRACK";
    public static final String UNKNOWN_PICK_PREREQUISITE = "UNKNOWN_PICK_PREREQUISITE";
    public static final String UNKNOWN_COST_TRACK = "UNKNOWN_COST_TRACK";
    public static final String COST_WITHOUT_POINTS = "COST_WITHOUT_POINTS";
    public static final String WHERE_ON_CHOICE = "WHERE_ON_CHOICE";
    public static final String PRICE_ON_CHOICE = "PRICE_ON_CHOICE";
    public static final String UNKNOWN_SCALING_CURVE = "UNKNOWN_SCALING_CURVE";
    public static final String SCALING_WITHOUT_PRICE = "SCALING_WITHOUT_PRICE";
    public static final String UNKNOWN_LOADOUT_SLOT_PICK = "UNKNOWN_LOADOUT_SLOT_PICK";
    public static final String UNKNOWN_GRANT_STAT = "UNKNOWN_GRANT_STAT";
    public static final String UNDECLARED_BRANCH = "UNDECLARED_BRANCH";
    public static final String UNKNOWN_GATE_BRANCH = "UNKNOWN_GATE_BRANCH";
    public static final String UNKNOWN_STARTER_PICK = "UNKNOWN_STARTER_PICK";
    public static final String RESERVED_PICK_ID = "RESERVED_PICK_ID";
    public static final String DERIVED_WITHOUT_SOURCES = "DERIVED_WITHOUT_SOURCES";
    public static final String UNKNOWN_DERIVED_SOURCE = "UNKNOWN_DERIVED_SOURCE";
    public static final String DERIVED_FROM_DERIVED = "DERIVED_FROM_DERIVED";
    public static final String UNKNOWN_PICK_FRAME = "UNKNOWN_PICK_FRAME";
    public static final String UNREADABLE_BRANCH_COLOR = "UNREADABLE_BRANCH_COLOR";
    /** INFO: an owner entry in {@code tracks.json} for a track that has not loaded, waiting out of the fold. */
    public static final String OWNER_ENTRY_WAITING = "OWNER_ENTRY_WAITING";

    private static final AtomicBoolean LOGGED = new AtomicBoolean();

    private TrackValidator() {
    }

    /** The engine walk over every folded track and curve. Never throws. */
    @Nonnull
    public static List<Finding> audit() {
        try {
            List<Finding> out = new ArrayList<>(audit(TrackConfig.getInstance().all().values(),
                    TrackCurveConfig.getInstance().all().values(),
                    id -> TrackCategoryConfig.getInstance().category(id) != null,
                    // A Mirror may name a reading no file ships: a claimed stat answers hytale:stat off its record
                    // (TrackMirrors claims every live track's), and the mirror write is skipped where none loads. So a
                    // switched-on track's Mirror always passes here, on a server running this library alone too.
                    id -> StatIndexCache.resolveCurrent(id) != StatIndexCache.UNRESOLVED
                            || MirroredStats.claimOf(id) != null,
                    StatIndexCache::resolvesForWrite,
                    kind -> RewardKinds.shared().isRegistered(kind)));
            out.addAll(auditDerived(TrackConfig.getInstance().all().values()));
            for (String id : TrackConfig.getInstance().waitingOwnerEntries()) {
                out.add(Finding.info(DOMAIN, OWNER_ENTRY_WAITING, "tracks.json's entry '" + id + "' names a track"
                        + " that has not loaded (a mod or pack not installed, a track made later) and no Curve of its"
                        + " own, so it waits in the file and is laid on the moment a track of that id loads", id));
            }
            out.addAll(auditFilledItems(TrackConfig.getInstance().all().values(), ItemIds::loaded));
            for (Map.Entry<String, TrackAsset> entry : TrackConfig.getInstance().all().entrySet()) {
                if (entry.getValue().isEnabled()) {
                    out.addAll(GateValidator.validate(entry.getValue().requires(), DOMAIN, entry.getKey(), "track",
                            GateRuntime.kinds(), GateRuntime.vocabulary()::isRegistered, null));
                }
            }
            // A consumer's own climb (OwnClimbs) is paid as a track is, so a source or a rule naming one is known.
            Predicate<String> trackKnown = id -> TrackSources.trackIdOf(id) != null;
            Predicate<String> categoryKnown = id -> TrackCategoryConfig.getInstance().category(id) != null;
            out.addAll(auditGrowth(TrackConfig.getInstance().all().values(),
                    TrackSourceConfig.getInstance().all().values(), TrackWorldRuleConfig.getInstance().all().values(),
                    trackKnown, categoryKnown, ProgressionRuntime.objectiveKinds()::isRegistered,
                    GainFactors::isRegistered));
            for (Map.Entry<String, TrackSourceAsset> entry : TrackSourceConfig.getInstance().all().entrySet()) {
                if (entry.getValue().isEnabled() && !entry.getValue().isAbstract()) {
                    out.addAll(GateValidator.validate(entry.getValue().requires(), DOMAIN, entry.getKey(),
                            "track source", GateRuntime.kinds(), GateRuntime.vocabulary()::isRegistered, null));
                }
            }
            out.addAll(auditSwitchedKinds(TrackSourceConfig.getInstance().all().values()));
            out.addAll(TrackSourceConfig.getInstance().generatorIssues());
            for (Map.Entry<String, TrackWorldRuleAsset> entry : TrackWorldRuleConfig.getInstance().all().entrySet()) {
                if (entry.getValue().isEnabled()) {
                    out.addAll(WhereValidator.validateSelector(entry.getValue().where(), entry.getKey() + ".Where"));
                }
            }
            out.addAll(TrackPickConfig.getInstance().generatorIssues());
            out.addAll(TrackPicks.issues());
            out.addAll(auditPicks(TrackPicks.all().values(),
                    id -> {
                        TrackAsset track = TrackConfig.getInstance().live(id);
                        return track == null ? -1 : track.pointsPerLevel();
                    },
                    StatIndexCache::resolvesForWrite));
            out.addAll(auditTrees(TrackConfig.getInstance().liveTracks(), TrackPicks.all().values(), id -> {
                TrackPickAsset file = TrackPickConfig.getInstance().resolve(id);
                return file != null && (!file.isEnabled() || TrackPicks.pick(id) == null);
            }));
            out.addAll(auditLooks(TrackConfig.getInstance().liveTracks(), TrackPicks.all().values(),
                    quality -> ItemQualityLook.ofQuality(quality) != null));
            out.addAll(TrackTreeAudit.audit(TrackConfig.getInstance().liveTracks(), TrackPicks.authored().values()));
            for (Map.Entry<String, TrackPickAsset> entry : TrackPickConfig.getInstance().all().entrySet()) {
                if (entry.getValue().isEnabled()) {
                    out.addAll(GateValidator.validate(entry.getValue().requires(), DOMAIN, entry.getKey(),
                            "track pick", GateRuntime.kinds(), GateRuntime.vocabulary()::isRegistered, null));
                }
            }
            out.addAll(BoostValidator.audit());
            out.addAll(StanceValidator.audit());
            out.addAll(PickRespecValidator.audit());
            out.addAll(FusionValidator.audit());
            for (TrackDef def : TrackService.defs()) {
                List<SlotRow> rows = def.loadoutRows();
                boolean own = def.asset().loadouts() != null && def.asset().loadouts().slots() != null;
                if (!own) {
                    // Rows the track's category supplies: the pure tree audit read only the track's own.
                    auditLoadoutRows(def.asset(), rows, TrackPicks.all().values(), id -> {
                        TrackPickAsset file = TrackPickConfig.getInstance().resolve(id);
                        return file != null && !file.isEnabled();
                    }, out);
                }
                for (SlotRow row : rows) {
                    out.addAll(GateValidator.validate(row.requires(), DOMAIN, def.asset().getId() + "/loadouts/"
                            + row.key(), "saved build slot", GateRuntime.kinds(), GateRuntime.vocabulary()::isRegistered,
                            null));
                }
            }
            return out;
        } catch (Throwable t) {
            SafeLog.warn("[track] the track audit failed: " + t.getMessage(), t);
            return List.of();
        }
    }

    /**
     * The pure core.
     *
     * @param categoryKnown whether a category id names a loaded category
     * @param statKnown     whether a stat channel id is registered
     * @param kindKnown     whether a reward kind id is registered
     */
    @Nonnull
    public static List<Finding> audit(@Nonnull Collection<TrackAsset> tracks, @Nonnull Collection<TrackCurveAsset> curves,
            @Nonnull Predicate<String> categoryKnown, @Nonnull Predicate<String> statKnown,
            @Nonnull Predicate<String> kindKnown) {
        return audit(tracks, curves, categoryKnown, statKnown, statKnown, kindKnown);
    }

    /**
     * The pure core, a track's mirror stat (one stat the level is written to) and its point grants (a grant lands on
     * each successor of a retired id) asked apart.
     *
     * @param categoryKnown whether a category id names a loaded category
     * @param mirrorKnown   whether a mirror stat id resolves to one loaded stat or is a claimed reading (the engine
     *                      walk accepts a claim, since a {@code Mirror} may name a reading no file ships)
     * @param grantKnown    whether a granted stat id lands whole
     * @param kindKnown     whether a reward kind id is registered
     */
    @Nonnull
    public static List<Finding> audit(@Nonnull Collection<TrackAsset> tracks, @Nonnull Collection<TrackCurveAsset> curves,
            @Nonnull Predicate<String> categoryKnown, @Nonnull Predicate<String> mirrorKnown,
            @Nonnull Predicate<String> grantKnown, @Nonnull Predicate<String> kindKnown) {
        List<Finding> out = new ArrayList<>();
        Map<String, TrackCurveAsset> byId = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (TrackCurveAsset curve : curves) {
            if (curve != null && curve.getId() != null) {
                byId.put(curve.getId(), curve);
                auditCurve(curve, out);
            }
        }
        Function<String, CurveTable> tableOf = id -> {
            TrackCurveAsset curve = id == null ? null : byId.get(id);
            return curve == null ? null : curve.table();
        };
        for (TrackAsset track : tracks) {
            if (track != null && track.getId() != null) {
                auditTrack(track, tableOf, categoryKnown, mirrorKnown, grantKnown, kindKnown, out);
            }
        }
        return out;
    }

    private static void auditTrack(@Nonnull TrackAsset track, @Nonnull Function<String, CurveTable> tableOf,
            @Nonnull Predicate<String> categoryKnown, @Nonnull Predicate<String> mirrorKnown,
            @Nonnull Predicate<String> grantKnown, @Nonnull Predicate<String> kindKnown, @Nonnull List<Finding> out) {
        String id = track.getId();
        if (!TrackAsset.usableId(id)) {
            out.add(Finding.error(DOMAIN, RESERVED_CHARACTER, "track '" + id + "' has '" + TrackAsset.RUN_SEPARATOR
                    + "' in its id, which a seasonal run's key reserves, so the track is never usable; rename the "
                    + "file", id));
            return;
        }
        if (!track.isEnabled()) {
            return;
        }
        String curveId = track.curveId();
        CurveTable table = null;
        if (curveId == null) {
            out.add(Finding.error(DOMAIN, NO_CURVE, "track '" + id + "' names no Curve, so it has no levels and "
                    + "answers nothing", id));
        } else {
            table = tableOf.apply(curveId);
            if (table == null) {
                out.add(Finding.warning(DOMAIN, UNKNOWN_CURVE, "track '" + id + "' names the curve '" + curveId
                        + "', which no loaded file defines, so the track answers nothing until it loads", id));
            }
        }
        String category = track.category();
        if (category != null && !categoryKnown.test(category)) {
            out.add(Finding.warning(DOMAIN, UNKNOWN_CATEGORY, "track '" + id + "' names the category '" + category
                    + "', which no loaded TrackCategories file describes, so its prestige build defaults to Keep",
                    id));
        }
        String stat = track.mirrorStat();
        if (stat != null && !mirrorKnown.test(stat)) {
            out.add(Finding.warning(DOMAIN, UNKNOWN_MIRROR_STAT, "track '" + id + "' mirrors its level onto the "
                    + "stat '" + stat + "', which is not registered here, so nothing is written", id));
        }
        for (Grant grant : track.pointsGrants()) {
            if (grant instanceof StatGrant granted && granted.stat() != null && !grantKnown.test(granted.stat())) {
                out.add(Finding.warning(DOMAIN, UNKNOWN_GRANT_STAT, "track '" + id + "' grants the stat '"
                        + granted.stat() + "' for each point spent, which is not registered here, so that grant "
                        + "raises nothing", id));
            }
            auditActScoped(grant, "track '" + id + "'", id, out);
        }
        if (table != null) {
            Integer cap = track.cap();
            if (cap != null && cap > table.top() && table.every() <= 0) {
                out.add(Finding.warning(DOMAIN, CAP_PAST_CURVE, "track '" + id + "' caps at level " + cap
                        + ", past its curve's top level " + table.top() + " with no Beyond, so the top is "
                        + table.top(), id));
            }
            int reachable = cap != null ? Math.min(cap, table.every() > 0 ? cap : table.top())
                    : (table.every() > 0 ? Integer.MAX_VALUE : table.top());
            if (track.prestiges() && track.prestigeLevel(1) > reachable) {
                out.add(Finding.warning(DOMAIN, PRESTIGE_OUT_OF_REACH, "track '" + id + "' prestiges first at level "
                        + track.prestigeLevel(1) + ", above the highest level it reaches (" + reachable
                        + "), so nobody can prestige; lower Prestige.Base", id));
            }
        }
        List<TrackAsset.Unlock> rows = track.unlocks();
        Map<String, Integer> firstByKey = new TreeMap<>();
        for (int row = 0; row < rows.size(); row++) {
            TrackAsset.Unlock unlock = rows.get(row);
            String key = unlock.key();
            String where = "track '" + id + "' unlock row " + row + " ('" + key + "')";
            Integer first = firstByKey.putIfAbsent(key, row);
            if (first != null) {
                out.add(Finding.warning(DOMAIN, DUPLICATE_UNLOCK_KEY, where + " is known by the same name as row "
                        + first + ", so the two share one record and this one pays no level the first has passed; "
                        + "give one of them its own Id", id));
            }
            if (!unlock.namesALevel()) {
                out.add(Finding.warning(DOMAIN, UNLOCK_WITHOUT_LEVEL, where + " names no At level and no Every, so "
                        + "it never pays", id));
            }
            RewardEntryAsset[] entries = unlock.presentEntries();
            RewardEntryAsset[] auto = unlock.presentAutoEntries();
            if (entries.length == 0 && auto.length == 0) {
                out.add(Finding.warning(DOMAIN, UNLOCK_WITHOUT_REWARDS, where + " pays no Rewards", id));
            }
            for (RewardEntryAsset entry : entries) {
                String kind = entry == null ? null : entry.getKind();
                if (kind != null && !kind.isBlank() && !kindKnown.test(kind.trim())) {
                    out.add(Finding.warning(DOMAIN, UNKNOWN_REWARD_KIND, where + " pays the reward kind '"
                            + kind.trim() + "', which nothing registered here, so that reward is left out of "
                            + "its Claims", id));
                }
            }
            for (RewardEntryAsset entry : auto) {
                String kind = entry == null ? null : entry.getKind();
                if (kind != null && !kind.isBlank() && !kindKnown.test(kind.trim())) {
                    out.add(Finding.warning(DOMAIN, UNKNOWN_REWARD_KIND, where + " grants the reward kind '"
                            + kind.trim() + "' at once, which nothing registered here, so that reward is left out",
                            id));
                }
            }
        }
    }

    /**
     * Each switched-on, ordinary track's unlock rows whose {@code {Track}}-filled reward names an item that
     * {@code loaded} says, for certain, no pack loads ({@link #UNLOCK_ITEM_NOT_LOADED}, a WARNING): a row a parent
     * track writes for every track under it (each track's own cape), on a track that ships no such item. The row
     * waits and pays no Claim until the item ships, so the finding names the fix: the row written {@code Enabled}
     * false on that track.
     * A check that cannot answer (no items loaded) finds nothing. Pure over {@code loaded}.
     */
    @Nonnull
    static List<Finding> auditFilledItems(@Nonnull Collection<TrackAsset> tracks,
            @Nonnull Function<String, Boolean> loaded) {
        List<Finding> out = new ArrayList<>();
        for (TrackAsset track : tracks) {
            if (track == null || track.getId() == null || !track.isEnabled() || track.isDerived()) {
                continue;
            }
            for (TrackAsset.Unlock row : track.unlocks()) {
                List<RewardSpec> named = new ArrayList<>(row.rewards());
                // An Auto row waits on a missing item just as a Claim's does (TrackUnlocks.metBy reads both).
                named.addAll(row.autoRewards());
                for (RewardSpec reward : named) {
                    RewardSpec filled = TrackUnlocks.filled(reward, track.getId());
                    String missing = filled == reward ? null : TrackUnlocks.missingItem(filled, loaded);
                    if (missing != null) {
                        out.add(Finding.warning(DOMAIN, UNLOCK_ITEM_NOT_LOADED, "track '" + track.getId()
                                + "' unlock row '" + row.key() + "' names the item '" + missing + "', which no pack "
                                + "loads, so the row waits and pays no Claim until it ships; write { \"Id\": \""
                                + row.key() + "\", \"Enabled\": false } in this track's Unlocks until the item ships",
                                track.getId()));
                    }
                }
            }
        }
        return out;
    }

    /**
     * The pure core of the derived tracks' audit, over every folded track: a switched-on derived track naming no
     * source ({@link #DERIVED_WITHOUT_SOURCES}), a source id no switched-on track has, a category no switched-on
     * track sits in or a tag no switched-on track carries ({@link #UNKNOWN_DERIVED_SOURCE}), and a source that is
     * itself derived or is the track itself
     * ({@link #DERIVED_FROM_DERIVED}, left out). Every finding is a WARNING: a source may be a mod's that is not
     * installed here.
     */
    @Nonnull
    public static List<Finding> auditDerived(@Nonnull Collection<TrackAsset> tracks) {
        List<Finding> out = new ArrayList<>();
        Map<String, TrackAsset> live = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (TrackAsset track : tracks) {
            if (track != null && track.getId() != null && track.isEnabled() && TrackAsset.usableId(track.getId())) {
                live.put(track.getId(), track);
            }
        }
        for (TrackAsset track : live.values()) {
            TrackAsset.Derived derived = track.derived();
            if (derived == null) {
                continue;
            }
            String id = track.getId();
            if (!derived.namesAnySource()) {
                out.add(Finding.warning(DOMAIN, DERIVED_WITHOUT_SOURCES, "derived track '" + id + "' names no "
                        + "track, category or tag in Derived.From, so it has nothing to read and is not usable", id));
            }
            for (String tag : derived.tags()) {
                boolean any = false;
                for (TrackAsset candidate : live.values()) {
                    any |= candidate != track && candidate.hasTag(tag);
                }
                if (!any) {
                    out.add(Finding.warning(DOMAIN, UNKNOWN_DERIVED_SOURCE, "derived track '" + id + "' reads the "
                            + "tracks tagged '" + tag + "', and no switched-on track carries that tag", id));
                }
            }
            for (String source : derived.tracks()) {
                TrackAsset named = live.get(source);
                if (named == null) {
                    out.add(Finding.warning(DOMAIN, UNKNOWN_DERIVED_SOURCE, "derived track '" + id + "' reads the "
                            + "track '" + source + "', which is not switched on here, so it is left out", id));
                } else if (named == track || named.isDerived()) {
                    out.add(Finding.warning(DOMAIN, DERIVED_FROM_DERIVED, "derived track '" + id + "' reads '"
                            + source + "', which is itself derived, so it is left out", id));
                }
            }
            for (String category : derived.categories()) {
                boolean any = false;
                for (TrackAsset candidate : live.values()) {
                    any |= category.equalsIgnoreCase(candidate.category() == null ? "" : candidate.category());
                }
                if (!any) {
                    out.add(Finding.warning(DOMAIN, UNKNOWN_DERIVED_SOURCE, "derived track '" + id + "' reads the "
                            + "category '" + category + "', which no switched-on track sits in", id));
                }
            }
        }
        return out;
    }

    /**
     * The pure core of growth's audit: each track's own gain factors, each enabled source and each enabled world
     * rule file. Every finding is a WARNING: an unknown id may belong to a mod that registers later or does not
     * run here.
     *
     * @param trackKnown    whether an id names a switched-on track
     * @param categoryKnown whether an id names a loaded category
     * @param kindKnown     whether an objective kind id is registered
     * @param factorKnown   whether a gain factor id is registered
     */
    @Nonnull
    public static List<Finding> auditGrowth(@Nonnull Collection<TrackAsset> tracks,
            @Nonnull Collection<TrackSourceAsset> sources, @Nonnull Collection<TrackWorldRuleAsset> rules,
            @Nonnull Predicate<String> trackKnown, @Nonnull Predicate<String> categoryKnown,
            @Nonnull Predicate<String> kindKnown, @Nonnull Predicate<String> factorKnown) {
        List<Finding> out = new ArrayList<>();
        for (TrackAsset track : tracks) {
            if (track == null || !track.isEnabled()) {
                continue;
            }
            auditPrestigeGain(track, out);
            if (!track.writesGainFactors()) {
                continue;
            }
            for (String factor : track.gainFactors()) {
                if (!factorKnown.test(factor)) {
                    out.add(Finding.warning(DOMAIN, UNKNOWN_GAIN_FACTOR, "track '" + track.getId() + "' runs the "
                            + "gain factor '" + factor + "', which nothing registered here, so it changes nothing",
                            track.getId()));
                }
            }
        }
        for (TrackSourceAsset source : sources) {
            if (source != null && source.getId() != null && source.isEnabled() && !source.isAbstract()) {
                auditSource(source, trackKnown, kindKnown, out);
            }
        }
        out.addAll(auditWorldRules(rules, trackKnown, categoryKnown));
        return out;
    }

    /**
     * {@link #PRESTIGE_GAIN_UNPAID}: a track that prestiges and writes a {@code Prestige.GainPercent} above 0 pays it
     * only through a factor its {@code Gain.Factors} runs ({@code Prestige}, or {@code Boost} when
     * {@code Prestige.InBoostCap} counts it with the boosts), so a list leaving that factor out pays nothing, silently.
     */
    private static void auditPrestigeGain(@Nonnull TrackAsset track, @Nonnull List<Finding> out) {
        if (track.isDerived() || !track.prestiges() || !(track.prestigeGainPercent() > 0.0)) {
            return;
        }
        String needed = track.prestigeInBoostCap() ? GainFactors.BOOST : GainFactors.PRESTIGE;
        for (String factor : track.gainFactors()) {
            if (factor.equalsIgnoreCase(needed)) {
                return;
            }
        }
        out.add(Finding.warning(DOMAIN, PRESTIGE_GAIN_UNPAID, "track '" + track.getId() + "' gives a prestiged "
                + "climb " + track.prestigeGainPercent() + " percent more (Prestige.GainPercent), but its Gain.Factors "
                + "names no " + needed + " factor, so it is never paid; add " + needed + " to Gain.Factors",
                track.getId()));
    }

    /**
     * The engine walk over the world rules in force alone ({@link #auditWorldRules(Collection, Predicate, Predicate)}
     * with the switched-on tracks and the loaded categories): the part of this audit the world rules screen counts.
     * Never throws; empty on failure.
     */
    @Nonnull
    public static List<Finding> auditWorldRules() {
        try {
            return auditWorldRules(TrackWorldRuleConfig.getInstance().all().values(),
                    id -> TrackConfig.getInstance().live(id) != null,
                    id -> TrackCategoryConfig.getInstance().category(id) != null);
        } catch (Throwable t) {
            SafeLog.warn("[track] the world rules' audit failed: " + t.getMessage());
            return List.of();
        }
    }

    /**
     * The world rules' part of growth's audit, over the enabled rule files: one naming no world
     * ({@link #RULE_WITHOUT_WHERE}), a list or entry naming neither a track nor a category
     * ({@link #UNKNOWN_RULE_TRACK}), two naming the very same worlds, of which only the first by id ever applies to
     * them ({@link #DUPLICATE_RULE_WHERE}), and an id both allowed and turned off, which stays off
     * ({@link #CONFLICTING_RULE_TRACK}). Every finding is a WARNING. A consumer whose own climbs are no track
     * (a skill no track file names) passes a {@code trackKnown} that knows them too.
     */
    @Nonnull
    public static List<Finding> auditWorldRules(@Nonnull Collection<TrackWorldRuleAsset> rules,
            @Nonnull Predicate<String> trackKnown, @Nonnull Predicate<String> categoryKnown) {
        List<Finding> out = new ArrayList<>();
        List<TrackWorldRuleAsset> sorted = new ArrayList<>();
        for (TrackWorldRuleAsset rule : rules) {
            if (rule != null && rule.getId() != null && rule.isEnabled()) {
                sorted.add(rule);
            }
        }
        sorted.sort(Comparator.comparing(rule -> rule.getId().toLowerCase(Locale.ROOT)));
        Map<String, String> seenWhere = new HashMap<>();
        for (TrackWorldRuleAsset rule : sorted) {
            auditRule(rule, trackKnown, categoryKnown, out);
            WorldSelector where = rule.where();
            if (where == null || where.hasNoPositiveAxis()) {
                continue;
            }
            String prior = seenWhere.putIfAbsent(whereKey(where), rule.getId());
            if (prior != null) {
                out.add(Finding.warning(DOMAIN, DUPLICATE_RULE_WHERE, "track world rule '" + rule.getId()
                        + "' names the same worlds as '" + prior + "', so only '" + prior + "' applies there",
                        rule.getId()));
            }
        }
        return out;
    }

    /** One selector's axes as a comparable key: each axis lower-cased and sorted, since its entries are OR'd. */
    @Nonnull
    private static String whereKey(@Nonnull WorldSelector where) {
        return "match=" + axisKey(where.getMatch()) + "|config=" + axisKey(where.getGameplayConfig())
                + "|placement=" + axisKey(where.getPlacement()) + "|exclude=" + axisKey(where.getExcludeMatch())
                + "|pvp=" + where.getPvp();
    }

    @Nonnull
    private static String axisKey(@Nullable String[] values) {
        if (values == null) {
            return "";
        }
        TreeSet<String> out = new TreeSet<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                out.add(value.trim().toLowerCase(Locale.ROOT));
            }
        }
        return String.join(",", out);
    }

    /** INFO: a source of a kill or hit kind that pays nothing while the track settings' switch for it is off. */
    public static final String SOURCE_SWITCHED_OFF = "SOURCE_SWITCHED_OFF";

    /**
     * One INFO a source (skeletons left out) answering a kill or a hit kind whose switch ({@code Sources.KillXp},
     * {@code Sources.HitXp}) is off: the source pays nothing, a content pack's own included. Names what the switch
     * silences so an owner sees the reach of it.
     */
    @Nonnull
    static List<Finding> auditSwitchedKinds(@Nonnull Collection<TrackSourceAsset> sources) {
        List<Finding> out = new ArrayList<>();
        for (TrackSourceAsset source : sources) {
            if (source.isAbstract()) {
                continue;
            }
            for (String kind : source.kindIds()) {
                if (!TrackSourceKinds.pays(kind)) {
                    boolean kill = TrackSourceKinds.isKill(kind);
                    out.add(Finding.info(DOMAIN, SOURCE_SWITCHED_OFF, "track source '" + source.getId()
                            + "' pays nothing while " + (kill ? "Kills" : "Hits") + " pay XP is off on Track Settings",
                            source.getId()));
                    break;
                }
            }
        }
        return out;
    }

    private static void auditSource(@Nonnull TrackSourceAsset source, @Nonnull Predicate<String> trackKnown,
            @Nonnull Predicate<String> kindKnown, @Nonnull List<Finding> out) {
        String id = source.getId();
        String where = "track source '" + id + "'";
        String route = source.route();
        String track = source.trackId();
        if (route != null) {
            if (!TrackRoutes.has(route)) {
                out.add(Finding.warning(DOMAIN, UNKNOWN_SOURCE_ROUTE, where + " pays through the route '" + route
                        + "', which no mod registered here, so it pays nothing", id));
            }
        } else if (track == null) {
            out.add(Finding.warning(DOMAIN, SOURCE_WITHOUT_TRACK, where + " names no Track, so it pays nothing", id));
        } else if (!trackKnown.test(track)) {
            out.add(Finding.warning(DOMAIN, UNKNOWN_SOURCE_TRACK, where + " pays onto the track '" + track
                    + "', which is not switched on here, so it pays nothing", id));
        }
        String kind = source.when() == null ? null : source.when().kindId();
        if (kind == null) {
            out.add(Finding.warning(DOMAIN, SOURCE_WITHOUT_KIND, where + " names no When.Kind, so no moment pays",
                    id));
        }
        for (String answered : source.kindIds()) {
            if (!kindKnown.test(answered)) {
                out.add(Finding.warning(DOMAIN, UNKNOWN_SOURCE_KIND, where + " answers the moment '" + answered
                        + "', which no objective kind registered here is, so it pays nothing until one is", id));
            }
        }
        auditSetKeys(source, where, out);
        boolean pays = source.baseRow() != null && source.baseRow().pays();
        boolean minutes = source.baseRow() != null && source.baseRow().inMinutes();
        if (source.baseRow() != null && source.baseRow().mixed()) {
            out.add(mixedRow(where, "its top-level row", id));
        }
        for (Map.Entry<String, SourceRow> entry : source.rows().entrySet()) {
            SourceRow row = entry.getValue();
            pays |= row != null && row.pays();
            minutes |= row != null && row.inMinutes();
            if (row != null && row.mixed()) {
                out.add(mixedRow(where, "the row '" + entry.getKey() + "'", id));
            }
        }
        if (!pays) {
            out.add(Finding.warning(DOMAIN, SOURCE_PAYS_NOTHING, where + " writes no Xp, PerAmount or Minutes "
                    + "above 0, so it pays nothing (a row of 0 only stops a broader pattern)", id));
        }
        if (minutes && track != null && (trackKnown.test(track) || OwnClimbs.owns(track))
                && SourcePace.of(track).isEmpty()) {
            out.add(Finding.warning(DOMAIN, SOURCE_MINUTES_WITHOUT_PACE, where + " prices rows in minutes on the "
                    + "track '" + track + "', whose curve writes no Pace, so those rows pay nothing", id));
        }
    }

    private static Finding mixedRow(@Nonnull String where, @Nonnull String what, @Nonnull String id) {
        return Finding.error(DOMAIN, ROW_FLAT_AND_MINUTES, where + " writes both a flat amount (Xp, PerAmount or "
                + "PerMaxHealth) and Minutes in " + what + "; a row writes one or the other, so it pays only its "
                + "flat amount until one is taken out", id);
    }

    /**
     * {@link #UNKNOWN_SOURCE_SET}: each set key a source writes ({@code Rows}, {@code When.Match},
     * {@code When.Qualifier}), parsed as the table parses it ({@code MatchKey}), that can never match: one naming
     * nothing after its prefix, or a block family or NPC group this server does not have ({@code MatchSets.known}
     * false; a set it cannot tell, an item tag among them, passes). A WARNING: its owner may be a mod this server does
     * not run.
     */
    private static void auditSetKeys(@Nonnull TrackSourceAsset source, @Nonnull String where,
            @Nonnull List<Finding> out) {
        Map<String, String> keys = new LinkedHashMap<>();
        for (String row : source.rows().keySet()) {
            keys.putIfAbsent(row, "Rows");
        }
        When when = source.when();
        if (when != null) {
            keys.putIfAbsent(when.match(), "When.Match");
            if (when.qualifier() != null) {
                keys.putIfAbsent(when.qualifier(), "When.Qualifier");
            }
        }
        for (Map.Entry<String, String> entry : keys.entrySet()) {
            MatchKey key = MatchKey.parse(entry.getKey());
            if (!key.isSet()) {
                continue;
            }
            if (key.set().isEmpty()) {
                out.add(Finding.warning(DOMAIN, UNKNOWN_SOURCE_SET, where + " writes the key '" + key.raw + "' in "
                        + entry.getValue() + ", which names nothing after " + key.form().prefix()
                        + ", so it matches nothing", source.getId()));
            } else if (Boolean.FALSE.equals(MatchSets.known(key))) {
                out.add(Finding.warning(DOMAIN, UNKNOWN_SOURCE_SET, where + " writes the key '" + key.raw + "' in "
                        + entry.getValue() + ", which names " + key.form().noun() + " this server does not have, so "
                        + "it matches nothing; check the spelling, or install the mod that ships it",
                        source.getId()));
            }
        }
    }

    private static void auditRule(@Nonnull TrackWorldRuleAsset rule, @Nonnull Predicate<String> trackKnown,
            @Nonnull Predicate<String> categoryKnown, @Nonnull List<Finding> out) {
        String id = rule.getId();
        if (rule.where() == null || rule.where().hasNoPositiveAxis()) {
            out.add(Finding.warning(DOMAIN, RULE_WITHOUT_WHERE, "track world rule '" + id + "' names no world in "
                    + "its Where, so it applies nowhere", id));
        }
        TrackRules rules = rule.rules();
        TrackRules.GainRules gain = rules == null ? null : rules.gain();
        if (gain == null) {
            return;
        }
        List<String> named = new ArrayList<>(List.of(gain.enabledTracks()));
        named.addAll(List.of(gain.disabledTracks()));
        named.addAll(gain.tracks().keySet());
        for (String name : named) {
            if (name != null && !name.isBlank() && !trackKnown.test(name.trim()) && !categoryKnown.test(name.trim())) {
                out.add(Finding.warning(DOMAIN, UNKNOWN_RULE_TRACK, "track world rule '" + id + "' names '"
                        + name.trim() + "', which is neither a switched-on track nor a category here", id));
            }
        }
        Set<String> allowed = new HashSet<>();
        for (String name : gain.enabledTracks()) {
            if (name != null && !name.isBlank()) {
                allowed.add(name.trim().toLowerCase(Locale.ROOT));
            }
        }
        Set<String> reported = new HashSet<>();
        for (String name : gain.disabledTracks()) {
            String key = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
            if (!key.isEmpty() && allowed.contains(key) && reported.add(key)) {
                out.add(Finding.warning(DOMAIN, CONFLICTING_RULE_TRACK, "track world rule '" + id + "' lists '"
                        + name.trim() + "' in both EnabledTracks and DisabledTracks, so it stays off", id));
            }
        }
    }

    /**
     * The pure core of the picks' audit, over the folded picks (the fold reports its own findings): a prerequisite
     * naming no pick or option on the same track, an {@code Improves} naming none on any track, a cost priced in a
     * track not switched on or one that earns no points, and a {@code Stat} grant naming a stat this server does not
     * have. Every finding is a WARNING.
     *
     * @param pointsPerLevel a switched-on track's {@code Points.PerLevel}, or -1 when the id names none
     * @param statKnown      whether a native stat id is registered
     */
    @Nonnull
    public static List<Finding> auditPicks(@Nonnull Collection<TrackPicks.PickDef> picks,
            @Nonnull ToIntFunction<String> pointsPerLevel, @Nonnull Predicate<String> statKnown) {
        List<Finding> out = new ArrayList<>();
        // What each track knows is read off the picks handed in, never the server's live fold, so the audit is the
        // pure core it says it is: a caller auditing its own fold (a test over the shipped files) gets that fold's
        // answer.
        Map<String, Set<String>> known = new HashMap<>();
        for (TrackPicks.PickDef pick : picks) {
            Set<String> ids = known.computeIfAbsent(pick.trackId(), t -> new HashSet<>());
            ids.add(pick.id());
            for (TrackPicks.GroupDef group : pick.groups()) {
                ids.addAll(group.options().keySet());
            }
        }
        for (TrackPicks.PickDef pick : picks) {
            TrackPickAsset asset = pick.asset();
            String id = asset.getId();
            String where = "track pick '" + id + "'";
            for (String needed : asset.prerequisites()) {
                if (!known.getOrDefault(pick.trackId(), Set.of()).contains(TrackKey.normalize(needed))) {
                    out.add(Finding.warning(DOMAIN, UNKNOWN_PICK_PREREQUISITE, where + " needs '" + needed
                            + "' first, which is no pick or option on its track, so it never opens", id));
                }
            }
            for (String base : asset.improves()) {
                if (known.values().stream().noneMatch(ids -> ids.contains(TrackKey.normalize(base)))) {
                    out.add(Finding.warning(DOMAIN, UNKNOWN_PICK_PREREQUISITE, where + " says it Improves '" + base
                            + "', which is no pick or option here, so what it gives with that one is never shown",
                            id));
                }
            }
            if (pick.isChoice() && !asset.placements().isEmpty()) {
                out.add(Finding.warning(DOMAIN, WHERE_ON_CHOICE, where + " is a choice whose Where names trainers, "
                        + "but a trainer's page takes only picks bought outright, so its slots are never offered "
                        + "anywhere while one of those trainers stands. Leave Where out of a choice", id));
            }
            if (pick.isChoice() && asset.price() != null) {
                out.add(Finding.warning(DOMAIN, PRICE_ON_CHOICE, where + " is a choice with a Cost.Price, but only a "
                        + "pick bought outright is charged one, so making its choice costs nothing. Leave Price out "
                        + "of a choice", id));
            }
            TrackPickAsset.Scaling scaling = asset.priceScaling();
            if (scaling != null && scaling.hasUnknownCurve()) {
                out.add(Finding.warning(DOMAIN, UNKNOWN_SCALING_CURVE, where + " grows its price on the Curve '"
                        + scaling.getCurve() + "', which is neither Exponential nor Polynomial, so it grows "
                        + "Exponential", id));
            }
            if (scaling != null && (pick.isChoice() || asset.price() == null)) {
                out.add(Finding.warning(DOMAIN, SCALING_WITHOUT_PRICE, where + " writes a Cost.Scaling, but "
                        + (pick.isChoice() ? "it is a choice, which is charged no price" : "it has no Cost.Price")
                        + ", so nothing grows. Scaling grows the Price of a pick bought outright", id));
            }
            if (asset.costPoints() > 0) {
                String costTrack = asset.costTrack();
                int perLevel = costTrack == null ? -1 : pointsPerLevel.applyAsInt(costTrack);
                if (perLevel < 0) {
                    out.add(Finding.warning(DOMAIN, UNKNOWN_COST_TRACK, where + " is priced in the points of '"
                            + costTrack + "', which is not a switched-on track here, so nobody can pay for it", id));
                } else if (perLevel == 0) {
                    out.add(Finding.warning(DOMAIN, COST_WITHOUT_POINTS, where + " is priced in the points of '"
                            + costTrack + "', which earns none (no Points.PerLevel), so nobody can pay for it", id));
                }
            }
            List<Grant> grants = new ArrayList<>(asset.grants());
            for (TrackPicks.GroupDef group : pick.groups()) {
                for (TrackPicks.OptionDef option : group.options().values()) {
                    grants.addAll(option.grants());
                }
            }
            for (Grant grant : grants) {
                if (grant instanceof StatGrant stat && stat.stat() != null && !statKnown.test(stat.stat())) {
                    out.add(Finding.warning(DOMAIN, UNKNOWN_GRANT_STAT, where + " grants the stat '" + stat.stat()
                            + "', which is not registered here, so that grant raises nothing", id));
                }
                auditActScoped(grant, where, id, out);
            }
        }
        return out;
    }

    /**
     * A Stat grant scoped to an act (zc-entity's {@code ActCondition} in its {@code While}): each thing wrong with it
     * as authored (two kinds of act, a stat its act never reads, a track or family nothing ships), one WARNING each
     * under its {@code ActConditions} code.
     */
    private static void auditActScoped(@Nullable Grant grant, @Nonnull String where, @Nonnull String id,
            @Nonnull List<Finding> out) {
        if (!(grant instanceof StatGrant stat) || !ActConditions.isActScoped(stat.whileConditions())) {
            return;
        }
        for (ActConditions.Problem problem : ActConditions.audit(stat.stat(), stat.whileConditions(),
                stat.holdSeconds())) {
            out.add(Finding.warning(DOMAIN, problem.code(), where + " grants '" + stat.stat() + "' bound to an act, but "
                    + problem.text(), id));
        }
    }

    /**
     * The pure core of the looks' audit, over the switched-on tracks and the folded picks: a pick whose {@code Frame}
     * names an item quality this server does not have, which draws the plain frame ({@link #UNKNOWN_PICK_FRAME}), and a
     * branch whose {@code Color} is no {@code #rrggbb}, which takes its place's colour ({@link #UNREADABLE_BRANCH_COLOR}).
     * Every finding is a WARNING.
     *
     * @param qualityKnown whether an item quality id is one this server has
     */
    @Nonnull
    public static List<Finding> auditLooks(@Nonnull Collection<TrackAsset> tracks,
            @Nonnull Collection<TrackPicks.PickDef> picks, @Nonnull Predicate<String> qualityKnown) {
        List<Finding> out = new ArrayList<>();
        for (TrackPicks.PickDef pick : picks) {
            TrackPickAsset asset = pick.asset();
            if (asset.writesFrame() && !qualityKnown.test(asset.frame())) {
                out.add(Finding.warning(DOMAIN, UNKNOWN_PICK_FRAME, "track pick '" + asset.getId() + "' is framed by "
                        + "the item quality '" + asset.frame() + "', which this server does not have, so it draws "
                        + "the " + TrackPickAsset.DEFAULT_FRAME + " frame", asset.getId()));
            }
        }
        for (TrackAsset track : tracks) {
            for (Map.Entry<String, TrackAsset.Branch> branch : track.branches().entrySet()) {
                if (branch.getValue().colorMalformed()) {
                    out.add(Finding.warning(DOMAIN, UNREADABLE_BRANCH_COLOR, "track '" + track.getId()
                            + "' gives its branch '" + branch.getKey() + "' a Color that is no #rrggbb, so it takes "
                            + "the page's own colour for its place", track.getId()));
                }
            }
        }
        return out;
    }

    /**
     * The pure core of the trees' audit, over the switched-on tracks and the folded picks: a pick's {@code Branch}
     * its track's {@code Branches} does not declare ({@link #UNDECLARED_BRANCH}), a branch gate
     * ({@code ziggfreedcommon:track_branch_spent}) naming a branch no pick on its track sits in, which never opens
     * ({@link #UNKNOWN_GATE_BRANCH}), a {@code Starter} entry that is no pick bought outright on its track
     * ({@link #UNKNOWN_STARTER_PICK}; one naming a pick switched off is passed over quietly), and a pick whose id
     * is {@value TrackDerived#POINTS} in any case, whose grants would be written under its track's
     * {@code Points.Grants} key {@code zigtrack:<track>:points} ({@link #RESERVED_PICK_ID}). Every finding is a
     * WARNING.
     *
     * @param switchedOff whether a pick id names a pick file that is switched off
     */
    @Nonnull
    public static List<Finding> auditTrees(@Nonnull Collection<TrackAsset> tracks,
            @Nonnull Collection<TrackPicks.PickDef> picks, @Nonnull Predicate<String> switchedOff) {
        List<Finding> out = new ArrayList<>();
        Map<String, TrackAsset> byId = new TreeMap<>();
        for (TrackAsset track : tracks) {
            if (track != null && track.getId() != null) {
                byId.put(TrackKey.normalize(track.getId()), track);
            }
        }
        Map<String, Set<String>> branchesInUse = new TreeMap<>();
        Map<String, Set<String>> boughtOn = new TreeMap<>();
        for (TrackPicks.PickDef pick : picks) {
            if (!pick.isChoice()) {
                boughtOn.computeIfAbsent(pick.trackId(), k -> new TreeSet<>()).add(pick.id());
            }
            if (TrackDerived.POINTS.equals(pick.id())) {
                out.add(Finding.warning(DOMAIN, RESERVED_PICK_ID, "track pick '" + pick.asset().getId() + "' has "
                        + "the id its track's Points.Grants are written under (" + TrackDerived.grantKey(
                        pick.trackId(), TrackDerived.POINTS) + "), so the two would overwrite each other's grants; "
                        + "give the pick another id", pick.asset().getId()));
            }
            String branch = pick.asset().branch();
            if (branch != null) {
                branchesInUse.computeIfAbsent(pick.trackId(), k -> new TreeSet<>()).add(branch);
                TrackAsset track = byId.get(pick.trackId());
                if (track != null && track.branch(branch) == null) {
                    out.add(Finding.warning(DOMAIN, UNDECLARED_BRANCH, "track pick '" + pick.asset().getId()
                            + "' sits in the branch '" + branch + "', which its track '" + track.getId()
                            + "' does not declare in Branches, so the branch is named by its id", pick.asset().getId()));
                }
            }
        }
        for (TrackPicks.PickDef pick : picks) {
            GateSpec requires = pick.asset().requires();
            if (requires == null) {
                continue;
            }
            for (String param : branchParams(requires)) {
                String[] parts = TrackFactors.splitBranch(param);
                if (parts == null) {
                    continue;
                }
                String trackId = TrackKey.normalize(parts[0]);
                String branch = TrackKey.normalize(parts[1]);
                if (byId.containsKey(trackId) && !branchesInUse.getOrDefault(trackId, Set.of()).contains(branch)) {
                    out.add(Finding.warning(DOMAIN, UNKNOWN_GATE_BRANCH, "track pick '" + pick.asset().getId()
                            + "' opens on the points spent in the branch '" + parts[1] + "' of '" + parts[0]
                            + "', where no pick sits, so it never opens", pick.asset().getId()));
                }
            }
        }
        for (TrackAsset track : byId.values()) {
            String trackId = TrackKey.normalize(track.getId());
            Set<String> reported = new TreeSet<>();
            for (String entry : track.starter()) {
                if (!boughtOn.getOrDefault(trackId, Set.of()).contains(entry) && !switchedOff.test(entry)
                        && reported.add(entry)) {
                    out.add(Finding.warning(DOMAIN, UNKNOWN_STARTER_PICK, "track '" + track.getId() + "' starts its "
                            + "starter build with '" + entry + "', which is no pick bought outright on it, so that "
                            + "step is passed over", track.getId()));
                }
            }
            List<SlotRow> rows = track.loadouts() == null ? null : track.loadouts().slots();
            auditLoadoutRows(track, rows == null ? List.of() : rows, picks, switchedOff, out);
        }
        return out;
    }

    /**
     * The {@code Loadouts.Slots} rows {@code track} reads (its own, or its category's): a row whose key pick,
     * {@code {Track}} filled with the track's id, is no loaded pick never opens ({@link #UNKNOWN_LOADOUT_SLOT_PICK}; one
     * switched off is passed over quietly). A row's {@code Requires} is the gate audit's. Each row numbers the next
     * build past {@code Max} by its place in the list, so no id is read as a number.
     */
    static void auditLoadoutRows(@Nonnull TrackAsset track, @Nonnull List<SlotRow> rows,
            @Nonnull Collection<TrackPicks.PickDef> picks, @Nonnull Predicate<String> switchedOff,
            @Nonnull List<Finding> out) {
        if (rows.isEmpty()) {
            return;
        }
        Set<String> known = new HashSet<>();
        for (TrackPicks.PickDef pick : picks) {
            known.add(pick.id());
        }
        for (SlotRow row : rows) {
            String key = row.pick(track.getId());
            if (key != null && !known.contains(key) && !switchedOff.test(key)) {
                out.add(Finding.warning(DOMAIN, UNKNOWN_LOADOUT_SLOT_PICK, "track '" + track.getId() + "' Loadouts "
                        + "slot '" + row.id() + "' opens on the pick '" + key + "', which no loaded file defines, so "
                        + "it never opens", track.getId()));
            }
        }
    }

    /** Every Param a {@code ziggfreedcommon:track_branch_spent} condition anywhere in {@code requires} names. */
    @Nonnull
    private static List<String> branchParams(@Nonnull GateSpec requires) {
        List<String> out = new ArrayList<>();
        List<GateClause> clauses = new ArrayList<>();
        clauses.add(requires);
        clauses.addAll(List.of(requires.allOfOrEmpty()));
        clauses.addAll(List.of(requires.anyOfOrEmpty()));
        clauses.addAll(List.of(requires.notOrEmpty()));
        for (GateClause clause : clauses) {
            if (clause == null) {
                continue;
            }
            for (FactorCondition condition : clause.factorsOrEmpty()) {
                if (condition != null && TrackFactors.BRANCH_SPENT.equalsIgnoreCase(
                        String.valueOf(condition.getFactor()).trim()) && condition.getParam() != null) {
                    out.add(condition.getParam());
                }
            }
        }
        return out;
    }

    private static void auditCurve(@Nonnull TrackCurveAsset curve, @Nonnull List<Finding> out) {
        String id = curve.getId();
        long levels = 0;
        long previous = Long.MIN_VALUE;
        List<TrackCurveAsset.Piece> pieces = curve.pieces();
        for (int i = 0; i < pieces.size(); i++) {
            TrackCurveAsset.Piece piece = pieces.get(i);
            String where = "curve '" + id + "' piece " + i;
            if (piece.hasHybrid() == piece.hasFloors()) {
                out.add(Finding.error(DOMAIN, PIECE_SHAPE, where + " writes " + (piece.hasHybrid() ? "both Hybrid "
                        + "and Floors (Floors is read)" : "neither Hybrid nor Floors, so it adds no levels"), id));
            }
            if (piece.hasFloors()) {
                for (long floor : piece.floorsOrEmpty()) {
                    if (floor < previous) {
                        out.add(Finding.error(DOMAIN, FLOORS_NOT_ASCENDING, where + " lists " + floor + " after "
                                + previous + "; floors climb, so it is raised to " + previous, id));
                    }
                    previous = Math.max(previous, floor);
                    levels++;
                }
            } else if (piece.hasHybrid()) {
                if (piece.to() == null) {
                    out.add(Finding.error(DOMAIN, PIECE_WITHOUT_TO, where + " is a Hybrid piece with no To level, "
                            + "so it adds no levels", id));
                } else {
                    levels = Math.max(levels, piece.to());
                    // A Floors piece after this one starts from the formula's top, which only the table knows.
                    previous = Long.MIN_VALUE;
                }
            }
        }
        if (levels > CurveTable.MAX_LEVELS) {
            out.add(Finding.error(DOMAIN, TOO_MANY_LEVELS, "curve '" + id + "' runs to " + levels + " levels; only "
                    + CurveTable.MAX_LEVELS + " are tabulated", id));
        }
        CurveTable table = curve.table();
        for (CurveTable.Tier tier : table.tiers()) {
            if (tier.from() > table.top() && table.every() <= 0) {
                out.add(Finding.warning(DOMAIN, TIER_PAST_TOP, "curve '" + id + "' starts the tier '" + tier.id()
                        + "' at level " + tier.from() + ", past its top level " + table.top()
                        + " with no Beyond, so nobody reaches it", id));
            }
        }
    }

    /**
     * Log every ERROR of the engine walk, once per boot, unless the process asked for zc's boot audit: its
     * {@value #LOG_LABEL} pass prints them then, with the warnings, so no error prints twice.
     */
    public static void logErrorsOnce() {
        if (BootAudit.asked() || !LOGGED.compareAndSet(false, true)) {
            return;
        }
        for (Finding finding : audit()) {
            if (finding.severity() == Severity.ERROR) {
                SafeLog.warn("[track] " + finding.code() + " (" + finding.sourceId() + "): " + finding.message());
            }
        }
    }
}
