package com.ziggfreed.common.track;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.instance.reward.DeferredRewards;
import com.ziggfreed.common.instance.reward.InstanceReward;
import com.ziggfreed.common.inventory.ItemIds;
import com.ziggfreed.common.loot.claim.Claim;
import com.ziggfreed.common.loot.claim.ClaimStore;
import com.ziggfreed.common.loot.reward.RewardGrants;
import com.ziggfreed.common.loot.reward.RewardKinds;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.track.asset.RomanNumerals;
import com.ziggfreed.common.track.asset.SlotRow;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.util.SafeLog;

/**
 * A track's {@code Unlocks} paid as Claims the player collects (M428), once each. A climb keeps, per row, the
 * level the row has paid through ({@link TrackRecord#paidThrough}), filed under the row's key
 * ({@link TrackAsset.Unlock#key()}: its {@code Id}, or a name built from its own levels, never its place in the
 * list), so rows added, removed or reordered on a live track each keep their own mark. A pass pays every level
 * of the row above that mark and at or below the best level ever reached, then moves the mark to the last level
 * it paid (a row with nothing due keeps its mark, so a player who never reached a paying level keeps no
 * record). The mark only rises, and it is read against the BEST level, which a prestige never lowers, so a fall,
 * a climb back and a prestige pay nothing twice, while a row added to a track later pays what is already behind
 * the player.
 *
 * <p>Each level is one Claim, {@code <track>:<row key>:<level>}, paying the row's rewards as they are written at
 * that moment ({@code {Track}} in a leaf filled with the paying track's id and {@code {TrackName}} with what it is
 * called, so a row a parent track writes serves every track under it), through the one deferral every Claim uses ({@code DeferredRewards}). A row's
 * {@code Auto} rewards are granted on the spot beside it, the way an achievement's Auto rewards land (a title, R327),
 * through the one payout every grant takes ({@code RewardGrants}). A row's reward that its own {@code Requires}
 * refuses the player is left out; a level whose row pays nothing here still moves the mark; a row switched off
 * ({@code Enabled} false) is passed over, its mark kept for when it is back. At most {@link #MAX_CLAIMS_PER_PASS}
 * levels a pass: a bigger jump pays the rest on the next change or login.
 *
 * <p><b>A pass is two steps</b>, so a failure never loses or doubles a Claim: {@link #plan} works out the marks
 * and the levels they stand for, the caller saves the marks, and only then {@link #pay} grants and writes. A level
 * whose Auto grant does not land (no live player, a kind that failed) or whose Claim cannot be written puts its row's
 * mark back to the last level that row did pay (or where it stood before the pass) and leaves the rest of that row for
 * the next pass; the caller saves that record again. An Auto grant asked again lands nothing twice for a kind that
 * keeps what it gave (a title already held is a successful no-op).
 */
final class TrackUnlocks {

    /** The most Claims one pass writes. */
    public static final int MAX_CLAIMS_PER_PASS = 50;

    /** What a track's Claim source and its returns key start with. */
    public static final String SOURCE_PREFIX = "track:";

    /** The name a deferred command keeps for whoever presses Claim. */
    private static final String CLAIMER = "{player}";

    /**
     * The mark a climb keeps for its prestige ranks ({@code Prestige.Rewards}): the highest rank whose Claim it wrote,
     * in the same paid map as the unlock rows, under a key no row can take (a row's key holds only letters, digits,
     * {@code _} and {@code -}), so a prestige rank pays once, a rank earned before a reward was written pays at the
     * next pass, and nothing new is saved beside the record's marks.
     */
    static final String PRESTIGE_ROW = "@prestige";

    private TrackUnlocks() {
    }

    /** What a pass did: the record with its marks moved, and how many Claims it wrote. */
    public record Parked(@Nonnull TrackRecord record, int claims) {
    }

    /**
     * One level a pass owes: the row, by its key, the level, what its Claim pays (empty for none) and what lands on
     * the spot ({@code Auto}, empty for none).
     */
    record Owed(@Nonnull String row, int level, @Nonnull List<InstanceReward> rewards, @Nonnull List<RewardSpec> auto) {
    }

    /**
     * A pass worked out and not yet paid: the record with every mark it moves, the Claims those marks stand for
     * (row by row, each row's levels rising), and where each row that owes a Claim stood before the pass.
     */
    record Plan(@Nonnull TrackRecord record, @Nonnull List<Owed> owed, @Nonnull Map<String, Integer> before) {
    }

    /** {@code <track>:<row key>:<level>}: one Claim per row and level, per player. */
    @Nonnull
    public static String claimId(@Nonnull String trackId, @Nonnull String rowKey, int level) {
        return TrackKey.normalize(trackId) + ':' + rowKey + ':' + level;
    }

    /**
     * Work out every Claim {@code record}'s rows owe {@code player} up to {@code best}, writing nothing: each row's
     * reward entries asked of the player through {@code query} (null asks nothing), deferred once per row. The
     * plan's record carries every mark the pass moves; the caller saves it, then hands the plan to {@link #pay}.
     */
    @Nonnull
    static Plan plan(@Nonnull UUID player, @Nullable GateQuery query, @Nonnull TrackDef def,
            @Nonnull TrackRecord record, int best) {
        TrackRecord out = record;
        List<Owed> owed = new ArrayList<>();
        Map<String, Integer> before = new HashMap<>();
        String source = SOURCE_PREFIX + def.id();
        for (TrackAsset.Unlock unlock : def.asset().unlocks()) {
            String row = unlock.key();
            int from = out.paidThrough(row);
            if (from >= best) {
                continue;
            }
            int level = unlock.nextLevelAfter(from);
            if (level == Integer.MAX_VALUE || level > best) {
                continue;
            }
            List<InstanceReward> rewards;
            List<RewardSpec> auto;
            try {
                String trackId = def.asset().getId();
                rewards = rewardsFor(unlock, trackId, player, query, source);
                auto = rewards == null ? null : autoMetBy(unlock, trackId, query);
            } catch (Throwable t) {
                // The row keeps its mark, so the next pass asks again.
                SafeLog.warn("[track] the rewards of unlock row '" + row + "' on '" + def.id() + "' could not be "
                        + "read for " + player + ": " + t.getMessage());
                continue;
            }
            if (rewards == null || auto == null) {
                // A reward names an item no pack loads for this track yet: the row waits with its mark, so it pays
                // every level behind the player once the item ships (or pays nothing while it is switched off).
                continue;
            }
            int paidTo = from;
            while (level != Integer.MAX_VALUE && level <= best) {
                if (!rewards.isEmpty() || !auto.isEmpty()) {
                    if (owed.size() >= MAX_CLAIMS_PER_PASS) {
                        break;
                    }
                    owed.add(new Owed(row, level, rewards, auto));
                }
                // A level whose row paid nothing here (its rewards gated out) is settled all the same.
                paidTo = level;
                level = unlock.nextLevelAfter(level);
            }
            if (paidTo > from) {
                before.putIfAbsent(row, from);
                out = out.withPaid(row, paidTo);
            }
        }
        out = planPrestige(player, query, def, out, owed, before, source);
        return new Plan(out, List.copyOf(owed), Map.copyOf(before));
    }

    /**
     * The prestige ranks {@code record} has reached past its {@link #PRESTIGE_ROW} mark, each one Claim paying the
     * track's {@code Prestige.Rewards} as written now (entries the player does not meet left out, each leaf filled as a
     * row's is, {@link #metBy}; a rank paying nothing here still moves the mark), added to {@code owed} within
     * {@link #MAX_CLAIMS_PER_PASS}; the record with the mark moved. A track that never prestiges, or pays nothing for
     * it, leaves the record as it is, and so does one whose rewards wait on an item no pack loads (mark kept).
     */
    @Nonnull
    private static TrackRecord planPrestige(@Nonnull UUID player, @Nullable GateQuery query, @Nonnull TrackDef def,
            @Nonnull TrackRecord record, @Nonnull List<Owed> owed, @Nonnull Map<String, Integer> before,
            @Nonnull String source) {
        List<RewardSpec> pays = def.asset().prestigeRewards();
        int from = record.paidThrough(PRESTIGE_ROW);
        int ranks = record.prestige();
        if (pays.isEmpty() || ranks <= from) {
            return record;
        }
        List<InstanceReward> rewards;
        try {
            List<RewardSpec> met = metBy(pays, PRESTIGE_ROW, def.asset().getId(), query);
            if (met == null) {
                // A reward names an item no pack loads for this track yet: the ranks wait with their mark.
                return record;
            }
            rewards = deferred(met, player, source);
        } catch (Throwable t) {
            // The mark stays where it was, so the next pass asks again.
            SafeLog.warn("[track] the prestige rewards of '" + def.id() + "' could not be read for " + player + ": "
                    + t.getMessage());
            return record;
        }
        int paidTo = from;
        for (int rank = from + 1; rank <= ranks; rank++) {
            if (!rewards.isEmpty()) {
                if (owed.size() >= MAX_CLAIMS_PER_PASS) {
                    break;
                }
                owed.add(new Owed(PRESTIGE_ROW, rank, rewards, List.of()));
            }
            paidTo = rank;
        }
        if (paidTo <= from) {
            return record;
        }
        before.putIfAbsent(PRESTIGE_ROW, from);
        return record.withPaid(PRESTIGE_ROW, paidTo);
    }

    /**
     * Grant and write what {@code plan} owes, once its record is saved: each level's {@code Auto} rewards granted to
     * {@code subject} on the spot, then its Claim written. A Claim the player still holds by its id is not written
     * again and counts as paid. A level whose Auto rewards do not all land (no {@code subject}, a kind that failed) or
     * whose Claim cannot be written puts its row's mark back to the last level that row paid in this pass (or where it
     * stood before), and the row's later levels wait for the next pass, so the caller saves the answered record again
     * whenever it differs from the plan's.
     *
     * @param subject the live player the Auto rewards land on, or null when there is none (a level carrying any waits)
     */
    @Nonnull
    static Parked pay(@Nonnull UUID player, @Nonnull TrackDef def, @Nonnull Plan plan, long nowMs,
            @Nullable Subject subject) {
        TrackRecord out = plan.record();
        int written = 0;
        String source = SOURCE_PREFIX + def.id();
        Map<String, Integer> lastPaid = new HashMap<>();
        Set<String> failed = new HashSet<>();
        for (Owed claim : plan.owed()) {
            if (failed.contains(claim.row())) {
                continue;
            }
            try {
                grantAuto(subject, claim, source + ":" + claim.row() + ":" + claim.level());
                if (!claim.rewards().isEmpty() && award(player, def, claim, source, nowMs)) {
                    written++;
                }
                lastPaid.put(claim.row(), claim.level());
            } catch (Throwable t) {
                failed.add(claim.row());
                Integer back = lastPaid.get(claim.row());
                out = out.withPaidAt(claim.row(), back != null ? back : plan.before().getOrDefault(claim.row(), 0));
                SafeLog.warn("[track] the level " + claim.level() + " Claim of '" + def.id() + "' for " + player
                        + " could not be written, so it waits for the next pass: " + t.getMessage());
            }
        }
        return new Parked(out, written);
    }

    /**
     * Grant one level's {@code Auto} rewards to {@code subject} now; nothing for a level carrying none. Throws when one
     * did not land (no live subject, a kind that failed and was not parked), which {@link #pay} answers by putting the
     * row's mark back.
     */
    private static void grantAuto(@Nullable Subject subject, @Nonnull Owed owed, @Nonnull String source) {
        if (owed.auto().isEmpty()) {
            return;
        }
        if (subject == null) {
            throw new IllegalStateException("no live player for the rewards that land at once");
        }
        RewardGrants.GrantOutcome outcome = RewardGrants.grantAll(owed.auto(), subject, source, RewardKinds.shared(),
                null, message -> SafeLog.warn("[track] " + message));
        if (!outcome.complete()) {
            throw new IllegalStateException(outcome.failed() + " of the rewards that land at once did not land");
        }
    }

    /**
     * The specs of {@code specs} (one of the lists of the row keyed {@code row}, or {@link #PRESTIGE_ROW}'s
     * {@code Prestige.Rewards}) the player meets ({@code query} null asks nothing), each leaf's
     * {@value SlotRow#TRACK_TOKEN} filled with the paying track's id ({@link #filled}). Null when a filled
     * {@code Item} names an item no pack loads ({@link #missingItem}: a row on a parent track naming each track's own
     * item, on a track that ships none): the row then waits, its mark kept, and one warning a track and row says so.
     */
    @Nullable
    private static List<RewardSpec> metBy(@Nonnull List<RewardSpec> specs, @Nonnull String row,
            @Nonnull String trackId, @Nullable GateQuery query) {
        List<RewardSpec> met = new ArrayList<>();
        for (RewardSpec spec : specs) {
            if (query != null && !StoreGates.passes(spec.requires(), query)) {
                continue;
            }
            RewardSpec filled = filled(spec, trackId);
            String missing = filled == spec ? null : missingItem(filled, ItemIds::loaded);
            if (missing != null) {
                if (WARNED.add(trackId.toLowerCase(Locale.ROOT) + ':' + row + ':' + missing)) {
                    SafeLog.warn("[track] unlock row '" + row + "' on '" + trackId + "' names the item '"
                            + missing + "' for this track, which no pack loads, so the row waits and pays no Claim "
                            + "until the item ships; write the row Enabled false on this track to say so");
                }
                return null;
            }
            met.add(filled);
        }
        return met;
    }

    /**
     * The {@code Auto} specs of {@code unlock} the player meets whose kind a handler answers here, filled as
     * {@link #metBy} fills them: one nothing registered is left out, as a Claim leaves it out, so it never holds its
     * level back (the track audit names it). Null when the row waits on an item no pack loads ({@link #metBy}).
     */
    @Nullable
    private static List<RewardSpec> autoMetBy(@Nonnull TrackAsset.Unlock unlock, @Nonnull String trackId,
            @Nullable GateQuery query) {
        List<RewardSpec> met = metBy(unlock.autoRewards(), unlock.key(), trackId, query);
        if (met == null) {
            return null;
        }
        List<RewardSpec> out = new ArrayList<>();
        for (RewardSpec spec : met) {
            if (RewardKinds.shared().handler(spec.kind()) != null) {
                out.add(spec);
            }
        }
        return out;
    }

    /**
     * One row's rewards as a Claim pays them: the entries the player meets, filled ({@link #metBy}), deferred. Null
     * when the row waits on an item no pack loads ({@link #metBy}).
     */
    @Nullable
    private static List<InstanceReward> rewardsFor(@Nonnull TrackAsset.Unlock unlock, @Nonnull String trackId,
            @Nonnull UUID player, @Nullable GateQuery query, @Nonnull String source) {
        List<RewardSpec> met = metBy(unlock.rewards(), unlock.key(), trackId, query);
        return met == null ? null : deferred(met, player, source);
    }

    /** {@code met} (the entries the player meets, filled) as a Claim pays them, deferred; empty when none is met. */
    @Nonnull
    private static List<InstanceReward> deferred(@Nonnull List<RewardSpec> met, @Nonnull UUID player,
            @Nonnull String source) {
        if (met.isEmpty()) {
            return List.of();
        }
        return InstanceReward.merge(DeferredRewards.fromSpecs(met, RewardKinds.shared(), Subject.of(player, CLAIMER),
                source, message -> SafeLog.warn("[track] " + message)));
    }

    /**
     * {@code spec} with {@value SlotRow#TRACK_TOKEN} in any of its leaves standing for {@code trackId} as the track's
     * file spells it, so one row on a parent track hands each track under it its own (an item named after the
     * track, a lamp that leaves the paying track out), and {@value TrackText#NAME_TOKEN} for what the track is called
     * ({@link TrackText#plainName}, read only for a leaf that writes it); its live {@code Requires} kept.
     */
    @Nonnull
    static RewardSpec filled(@Nonnull RewardSpec spec, @Nonnull String trackId) {
        return filled(spec, trackId, () -> TrackText.plainName(trackId));
    }

    /** {@link #filled(RewardSpec, String)} with the track's name read from {@code name}. Pure over {@code name}. */
    @Nonnull
    static RewardSpec filled(@Nonnull RewardSpec spec, @Nonnull String trackId, @Nonnull Supplier<String> name) {
        RewardSpec out = spec;
        String named = null;
        for (Map.Entry<String, String> param : spec.params().entrySet()) {
            String value = param.getValue();
            if (value == null) {
                continue;
            }
            String filled = value;
            if (filled.contains(SlotRow.TRACK_TOKEN)) {
                filled = filled.replace(SlotRow.TRACK_TOKEN, trackId);
            }
            if (filled.contains(TrackText.NAME_TOKEN)) {
                if (named == null) {
                    named = name.get();
                }
                filled = filled.replace(TrackText.NAME_TOKEN, named);
            }
            if (!filled.equals(value)) {
                out = out.with(param.getKey(), filled);
            }
        }
        return out;
    }

    /**
     * The item {@code filled}'s {@code Item} leaf names when {@code loaded} says, for certain, that no pack loads it
     * (a row on a parent track naming each track's own item, for a track that ships none); null otherwise, a check
     * that cannot answer (no items loaded yet) included. Pure.
     */
    @Nullable
    static String missingItem(@Nonnull RewardSpec filled, @Nonnull Function<String, Boolean> loaded) {
        String item = filled.param(ITEM_PARAM);
        return item != null && !item.isBlank() && Boolean.FALSE.equals(loaded.apply(item.trim())) ? item.trim()
                : null;
    }

    /**
     * What one level of {@code unlock} pays as {@code trackId}'s page shows it: its {@code Rewards}, then its
     * {@code Auto} (one whose kind nothing here answers left out, as {@link #autoMetBy} leaves it), each leaf filled as
     * a pass fills it ({@link #filled}), no player's gate asked; null when the row waits on an item no pack loads
     * ({@link #missingItem}), so a page never offers what a pass would not pay. Logs nothing.
     */
    @Nullable
    static List<RewardSpec> shown(@Nonnull TrackAsset.Unlock unlock, @Nonnull String trackId) {
        List<RewardSpec> out = new ArrayList<>();
        List<RewardSpec> auto = unlock.autoRewards();
        for (List<RewardSpec> specs : List.of(unlock.rewards(), auto)) {
            for (RewardSpec spec : specs) {
                RewardSpec filled = filled(spec, trackId);
                if (filled != spec && missingItem(filled, ItemIds::loaded) != null) {
                    return null;
                }
                if (specs == auto && RewardKinds.shared().handler(filled.kind()) == null) {
                    continue;
                }
                out.add(filled);
            }
        }
        return out;
    }

    /** The reward leaf naming an item, as the {@code Item} kind writes it. */
    static final String ITEM_PARAM = "Item";

    /** The track, row and item each missing-item line was written for: once a boot, transient and single-process. */
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    /**
     * Write one level's Claim; true when it was written, false when the player still holds a Claim by that id or
     * it came to nothing. Throws when it could not be written at all, which {@link #pay} answers by putting the
     * row's mark back.
     */
    private static boolean award(@Nonnull UUID player, @Nonnull TrackDef def, @Nonnull Owed owed,
            @Nonnull String source, long nowMs) {
        boolean rank = PRESTIGE_ROW.equals(owed.row());
        // A prestige rank's Claim is named by its rank's numeral ("Mining Prestige II"), a row's by its level.
        Claim claim = new Claim(claimId(def.id(), owed.row(), owed.level()), source,
                TrackText.PREFIX + (rank ? "claim.prestige" : "claim.unlock"),
                List.of(TrackText.claimNameArg(def.asset()),
                        rank ? RomanNumerals.of(Math.max(1, owed.level())) : Integer.toString(owed.level())),
                null, owed.rewards(), nowMs);
        return ClaimStore.shared().award(player, claim, null, source, nowMs);
    }
}
