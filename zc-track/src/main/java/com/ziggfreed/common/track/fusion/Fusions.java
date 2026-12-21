package com.ziggfreed.common.track.fusion;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.cast.WorldTasks;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.interaction.NativeChainFire;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.resource.ResourceCost;
import com.ziggfreed.common.resource.ResourceCosts;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackReading;
import com.ziggfreed.common.track.TrackService;
import com.ziggfreed.common.track.TrackStore;
import com.ziggfreed.common.track.TrackStores;
import com.ziggfreed.common.track.gain.TrackSettingsAsset;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.util.SafeLog;

/**
 * The one reader and writer of fusion slots (R657, R660): each prestige rank a player earns on a track opens that
 * track's next slot (the settings' {@code Fusion.SlotsPerRank} of them), and a slot holds two abilities the player
 * knows, fused into one on one button. Every write is the live player's own world thread and keeps the record through
 * the track store's fusion seam ({@code TrackStore.putFusions}).
 *
 * <ul>
 *   <li><b>Slots</b> are {@code <track>/<n>} ({@link #slots}): a track's {@code n}th slot opens with its rank
 *       {@code ceil(n / SlotsPerRank)}, read off the climb's prestige count, so a slot is never open before its rank
 *       and an admin lowering a rank closes the slots above it (what they held is kept, unread).</li>
 *   <li><b>A pair</b> ({@link #pair}) is the file naming it in that order, else, where the settings allow any pair,
 *       the plain chain: the first part, then the second. Its cost and cooldown are {@link FusionMath#compose}'s.</li>
 *   <li><b>Fusing</b> ({@link #fuse}) is refused with fusions switched off ({@link Status#OFF}), in combat or
 *       mid-encounter (the respec's rule), for a slot that is not open ({@link Status#NO_SLOT}), one part twice
 *       ({@link Status#SAME_PART}), a part no mod here knows ({@link Status#UNKNOWN_PART}), one the player has not
 *       learned ({@link Status#NOT_LEARNED}), a pair no file names where only named pairs fuse
 *       ({@link Status#NO_PAIR}), a pair whose {@code Requires} the player does not meet ({@link Status#LOCKED}), and a
 *       pair already in another slot ({@link Status#ALREADY_FUSED}).</li>
 *   <li><b>Using</b> one ({@link #usable}) asks it all again at the moment of the cast: an open slot holding it, the
 *       pair still allowed, both parts learned, its {@code Requires} met.</li>
 *   <li><b>Previewing</b> one ({@link #check}) answers what {@link #fuse} would, writing nothing, so a page's preview
 *       and its Fuse never disagree.</li>
 *   <li><b>A key</b> a consumer binds to a fusion ({@link #bindKey}) names the SLOT, saved on the same record
 *       ({@link HeldFusions#keys}), and casts whatever the slot holds at the press ({@link #keyed}): an owner switching
 *       off the file that named a pair, a clear, a respec or a prestige never empties it, and a slot that closes keeps
 *       its key, dormant.</li>
 * </ul>
 *
 * <p>A mod with its own cast pipeline (cost, cooldown, the HUD) casts a fused ability through that pipeline and runs
 * only the chain here ({@link #run}). The library's own press ({@link #castSlot}, the native {@code ZigFusion} Type)
 * pays the fused cost through {@code ResourceCosts} and keeps the fused cooldown in memory (transient,
 * single-process), for a server whose parts are the game's own interactions.
 */
public final class Fusions {

    /** What a fusion write or cast did, or why it did not. */
    public enum Status {
        /** Done. */
        DONE,
        /** Fusion slots are switched off on this server. */
        OFF,
        /** The player is not live here. */
        NOT_LIVE,
        /** The player is in combat. */
        IN_COMBAT,
        /** The player is in an encounter (a boss fight). */
        IN_ENCOUNTER,
        /** No open slot by that name. */
        NO_SLOT,
        /** The same ability twice. */
        SAME_PART,
        /** A part no mod on this server knows. */
        UNKNOWN_PART,
        /** A part the player has not learned. */
        NOT_LEARNED,
        /** Only named pairs fuse here, and no file names this one. */
        NO_PAIR,
        /** The pair's own condition is not met (its prestige rank, say). */
        LOCKED,
        /** The pair is fused in another slot already. */
        ALREADY_FUSED,
        /** The slot holds nothing. */
        EMPTY,
        /** The player holds no such fusion in an open slot. */
        NOT_HELD,
        /** A part, or the fused cast itself, is not ready yet. */
        NOT_READY,
        /** The fused cost cannot be paid. */
        CANNOT_PAY
    }

    /**
     * What a write or a cast did: its status, the slot and the fusion it was about, and for a cast it could not pay
     * for, the line saying what the player still lacks ({@code ResourceCosts.needLine}), else null.
     */
    public record Result(@Nonnull Status status, @Nullable String slot, @Nullable Fusion fusion,
            @Nullable Message need) {

        /** A result with no shortfall line. */
        public Result(@Nonnull Status status, @Nullable String slot, @Nullable Fusion fusion) {
            this(status, slot, fusion, null);
        }

        @Nonnull
        static Result of(@Nonnull Status status) {
            return new Result(status, null, null);
        }

        public boolean done() {
            return status == Status.DONE;
        }
    }

    /** One open slot: its key ({@code <track>/<n>}), its track, its number on that track, and what it holds. */
    public record Slot(@Nonnull String key, @Nonnull String trackId, int number, @Nullable HeldFusions.Held held) {
    }

    /** The library's own press: when each player's fused cast is ready again, by player then fusion id (transient). */
    private static final Map<UUID, Map<String, Long>> READY_AT = new ConcurrentHashMap<>();

    private Fusions() {
    }

    // ==================== the composition ====================

    /** The settings every fusion reads. */
    @Nonnull
    static TrackSettingsAsset settings() {
        return TrackSettingsAsset.Config.getInstance().settings();
    }

    /**
     * The fusion of {@code first} then {@code second} (any case): the file naming that pair in that order, else the
     * plain chain where the settings allow any pair. Null for the same part twice, a part no mod here knows, or a pair
     * only a file could allow. Reads no player.
     */
    @Nullable
    public static Fusion pair(@Nullable String first, @Nullable String second) {
        String a = TrackKey.normalize(first);
        String b = TrackKey.normalize(second);
        if (a.isEmpty() || b.isEmpty() || a.equals(b)) {
            return null;
        }
        FusionParts.Parts parts = FusionParts.current();
        if (!parts.isPart(a) || !parts.isPart(b)) {
            return null;
        }
        TrackSettingsAsset settings = settings();
        FusionAsset asset = FusionConfig.getInstance().forPair(a, b);
        if (asset == null && !settings.fusionAnyPair()) {
            return null;
        }
        return build(a, b, asset, settings, parts);
    }

    /** The fusion {@code id} names: a switched-on file's, else a plain chain's ({@link Fusion#plainId}); or null. */
    @Nullable
    public static Fusion byId(@Nullable String id) {
        String key = TrackKey.normalize(id);
        if (key.isEmpty()) {
            return null;
        }
        FusionAsset asset = FusionConfig.getInstance().live(key);
        if (asset != null) {
            // The pair's fusion is the first file naming it; a later file naming the same pair is no fusion of its own.
            Fusion named = pair(asset.first(), asset.second());
            return named != null && named.id().equals(key) ? named : null;
        }
        FusionParts.Parts parts = FusionParts.current();
        String[] split = Fusion.splitPlainId(key, parts::isPart);
        if (split == null) {
            return null;
        }
        Fusion plain = pair(split[0], split[1]);
        // A pair a file names is that file's fusion, never a plain chain under another id.
        return plain == null || plain.authored() ? null : plain;
    }

    /** Is {@code id} (any case) a fusion's id on this server: a switched-on file's or a plain chain's? */
    public static boolean isFusionId(@Nullable String id) {
        return byId(id) != null;
    }

    /** Every authored fusion whose two parts a mod here knows, by Order then id: what a page offers. */
    @Nonnull
    public static List<Fusion> authored() {
        List<Fusion> out = new ArrayList<>();
        FusionParts.Parts parts = FusionParts.current();
        TrackSettingsAsset settings = settings();
        for (FusionAsset asset : FusionConfig.getInstance().liveFusions()) {
            if (parts.isPart(asset.first()) && parts.isPart(asset.second())) {
                out.add(build(asset.first(), asset.second(), asset, settings, parts));
            }
        }
        return List.copyOf(out);
    }

    @Nonnull
    private static Fusion build(@Nonnull String a, @Nonnull String b, @Nullable FusionAsset asset,
            @Nonnull TrackSettingsAsset settings, @Nonnull FusionParts.Parts parts) {
        FusionParts.Part first = partOf(parts, a);
        FusionParts.Part second = partOf(parts, b);
        double costPercent = asset != null && asset.costPercent() != null ? asset.costPercent()
                : settings.fusionCostPercent();
        double cooldownPercent = asset != null && asset.cooldownPercent() != null ? asset.cooldownPercent()
                : settings.fusionCooldownPercent();
        long floor = asset == null ? 0L : asset.cooldownFloorMs();
        FusionMath.Composed composed = FusionMath.compose(first, second, costPercent, cooldownPercent, floor,
                (part, stat) -> parts.costIn(part.id(), stat));
        long gap = asset != null && asset.gapMs() != null ? asset.gapMs() : settings.fusionGapMs();
        List<FusionMath.Step> steps = FusionMath.timeline(a, b, gap, asset == null ? List.of() : asset.effects());
        String id = asset != null ? TrackKey.normalize(asset.getId()) : Fusion.plainId(a, b);
        return new Fusion(id, a, b, asset, composed, steps);
    }

    @Nonnull
    private static FusionParts.Part partOf(@Nonnull FusionParts.Parts parts, @Nonnull String id) {
        FusionParts.Part part = parts.part(id);
        return part == null ? FusionParts.Part.free(id, 0L) : part;
    }

    // ==================== the slots ====================

    /**
     * Every slot open for the player at {@code ref}, by track (in the tracks' order) then number, each with what it
     * holds: a track's {@code n}th slot is open once its prestige count reaches {@code ceil(n / SlotsPerRank)}. Empty
     * with fusions switched off. World thread.
     */
    @Nonnull
    public static List<Slot> slots(@Nonnull UUID player) {
        TrackSettingsAsset settings = settings();
        int perRank = settings.fusionSlotsPerRank();
        if (!settings.fusionEnabled() || perRank <= 0) {
            return List.of();
        }
        TrackStore store = TrackStores.of(TrackKey.Subject.PLAYER);
        HeldFusions held = store == null ? null : store.fusions(TrackKey.Subject.player(player));
        List<Slot> out = new ArrayList<>();
        for (TrackDef def : TrackService.defs()) {
            if (!def.asset().prestiges()) {
                continue;
            }
            TrackReading reading = TrackService.read(TrackKey.player(player, def.id()));
            int open = reading == null ? 0 : Math.max(0, reading.prestige()) * perRank;
            String track = TrackKey.normalize(def.id());
            for (int n = 1; n <= open; n++) {
                String key = slotKey(track, n);
                out.add(new Slot(key, track, n, held == null ? null : held.in(key)));
            }
        }
        return List.copyOf(out);
    }

    /** The key of track {@code trackId}'s {@code n}th slot: {@code <track>/<n>}, lower case. */
    @Nonnull
    public static String slotKey(@Nonnull String trackId, int n) {
        return TrackKey.normalize(trackId) + "/" + n;
    }

    /**
     * The open slot {@code slot} names (any case) for the player, or null: the one track its key names read alone (its
     * {@code n}th slot open once that track's prestige count reaches {@code ceil(n / SlotsPerRank)}), so a press or a
     * paint asking about one slot reads one climb. Null with fusions switched off. World thread.
     */
    @Nullable
    public static Slot slot(@Nonnull UUID player, @Nullable String slot) {
        String key = TrackKey.normalize(slot);
        int at = key.lastIndexOf('/');
        if (at <= 0 || at == key.length() - 1) {
            return null;
        }
        int number;
        try {
            number = Integer.parseInt(key.substring(at + 1));
        } catch (NumberFormatException e) {
            return null;
        }
        TrackSettingsAsset settings = settings();
        int perRank = settings.fusionSlotsPerRank();
        if (number < 1 || !settings.fusionEnabled() || perRank <= 0) {
            return null;
        }
        TrackDef def = TrackService.def(key.substring(0, at));
        if (def == null || !def.asset().prestiges()) {
            return null;
        }
        TrackReading reading = TrackService.read(TrackKey.player(player, def.id()));
        int open = reading == null ? 0 : Math.max(0, reading.prestige()) * perRank;
        if (number > open) {
            return null;
        }
        String track = TrackKey.normalize(def.id());
        TrackStore store = TrackStores.of(TrackKey.Subject.PLAYER);
        HeldFusions held = store == null ? null : store.fusions(TrackKey.Subject.player(player));
        String own = slotKey(track, number);
        return new Slot(own, track, number, held == null ? null : held.in(own));
    }

    /** Fuse {@code first} then {@code second} into the open slot {@code slot}, replacing what it held. World thread. */
    @Nonnull
    public static Result fuse(@Nonnull UUID player, @Nullable String slot, @Nullable String first,
            @Nullable String second) {
        Live live = live(player);
        if (live == null) {
            return Result.of(Status.NOT_LIVE);
        }
        Result checked = check(live, slot, first, second);
        if (!checked.done()) {
            return checked;
        }
        String key = checked.slot() == null ? TrackKey.normalize(slot) : checked.slot();
        if (!live.store().putFusions(live.subject(),
                live.record().with(key, TrackKey.normalize(first), TrackKey.normalize(second)))) {
            return Result.of(Status.NOT_LIVE);
        }
        return checked;
    }

    /**
     * What {@link #fuse} would answer for {@code first} then {@code second} in {@code slot}, writing nothing: the same
     * refusals in the same order, else {@link Status#DONE} with the slot and the fusion it would hold. What a page
     * previews before a player commits, so the preview and the fuse never disagree. World thread.
     */
    @Nonnull
    public static Result check(@Nonnull UUID player, @Nullable String slot, @Nullable String first,
            @Nullable String second) {
        Live live = live(player);
        return live == null ? Result.of(Status.NOT_LIVE) : check(live, slot, first, second);
    }

    @Nonnull
    private static Result check(@Nonnull Live live, @Nullable String slot, @Nullable String first,
            @Nullable String second) {
        if (!settings().fusionEnabled()) {
            return Result.of(Status.OFF);
        }
        Status refused = fightRefusal(live.player());
        if (refused != null) {
            return Result.of(refused);
        }
        Slot open = slot(live.player(), slot);
        if (open == null) {
            return Result.of(Status.NO_SLOT);
        }
        String a = TrackKey.normalize(first);
        String b = TrackKey.normalize(second);
        Status pairRefused = pairRefusal(live, a, b);
        if (pairRefused != null) {
            return new Result(pairRefused, open.key(), null);
        }
        Fusion fusion = pair(a, b);
        if (fusion == null) {
            return new Result(Status.NO_PAIR, open.key(), null);
        }
        if (!passes(live.ref(), fusion)) {
            return new Result(Status.LOCKED, open.key(), fusion);
        }
        for (HeldFusions.Held row : live.record().rows()) {
            if (!row.slot().equals(open.key()) && row.first().equals(a) && row.second().equals(b)
                    && slot(live.player(), row.slot()) != null) {
                return new Result(Status.ALREADY_FUSED, row.slot(), fusion);
            }
        }
        return new Result(Status.DONE, open.key(), fusion);
    }

    /**
     * Does the player at {@code ref} meet {@code fusion}'s own {@code Requires} (always, for a plain chain)? What a
     * page asks to mark a named pair locked before the player picks it, by the one rule {@link #fuse} reads. World
     * thread.
     */
    public static boolean unlocked(@Nonnull Ref<EntityStore> ref, @Nonnull Fusion fusion) {
        return passes(ref, fusion);
    }

    /** Empty the slot {@code slot} (open or not). World thread. */
    @Nonnull
    public static Result clear(@Nonnull UUID player, @Nullable String slot) {
        Live live = live(player);
        if (live == null) {
            return Result.of(Status.NOT_LIVE);
        }
        Status refused = fightRefusal(player);
        if (refused != null) {
            return Result.of(refused);
        }
        HeldFusions.Held row = live.record().in(slot);
        if (row == null) {
            return Result.of(Status.EMPTY);
        }
        if (!live.store().putFusions(live.subject(), live.record().without(row.slot()))) {
            return Result.of(Status.NOT_LIVE);
        }
        return new Result(Status.DONE, row.slot(), pair(row.first(), row.second()));
    }

    /**
     * An admin's empty of every slot the player holds a fusion in; how many were emptied. A key bound to a slot stays
     * bound, so it casts again once the slot is filled. World thread.
     */
    public static int clearAll(@Nonnull UUID player) {
        Live live = live(player);
        if (live == null || live.record().rows().isEmpty()) {
            return 0;
        }
        int count = live.record().rows().size();
        return live.store().putFusions(live.subject(), live.record().withoutRows()) ? count : 0;
    }

    // ==================== keys bound to slots ====================

    /**
     * What a consumer's key bound to a fusion slot casts now: the slot it names ({@code <track>/<n>}), whether that
     * slot is open for the player, and the fusion it holds ({@code null} for an empty slot, a closed one, or two parts
     * that no longer fuse here). Whether the fusion may be cast is asked at the cast ({@link #usable}).
     */
    public record Keyed(@Nonnull String slot, boolean open, @Nullable Fusion fusion) {

        /** An open slot holding nothing that fuses: the key casts nothing until the player fuses there. */
        public boolean empty() {
            return open && fusion == null;
        }
    }

    /**
     * Bind the consumer's key {@code key} (its own id, such as {@code mymod:key_1}) to the open slot {@code slot} for
     * the player, replacing what the key named: the key then casts whatever the slot holds at each press, the slot's
     * key saved, never the fusion's id (R1253). Refused off ({@link Status#OFF}) and for a slot not open
     * ({@link Status#NO_SLOT}); a slot holding nothing yet binds. World thread.
     */
    @Nonnull
    public static Result bindKey(@Nonnull UUID player, @Nullable String key, @Nullable String slot) {
        Live live = live(player);
        if (live == null) {
            return Result.of(Status.NOT_LIVE);
        }
        if (!settings().fusionEnabled()) {
            return Result.of(Status.OFF);
        }
        String id = TrackKey.normalize(key);
        Slot open = slot(player, slot);
        if (id.isEmpty() || open == null) {
            return Result.of(Status.NO_SLOT);
        }
        if (!open.key().equals(live.record().keyed(id))
                && !live.store().putFusions(live.subject(), live.record().withKey(id, open.key()))) {
            return Result.of(Status.NOT_LIVE);
        }
        forgetTold(player, id);
        return new Result(Status.DONE, open.key(), open.held() == null ? null
                : pair(open.held().first(), open.held().second()));
    }

    /** Let the consumer's key {@code key} name no slot for the player; true when it named one. World thread. */
    public static boolean unbindKey(@Nonnull UUID player, @Nullable String key) {
        Live live = live(player);
        String id = TrackKey.normalize(key);
        if (live == null || live.record().keyed(id) == null) {
            return false;
        }
        forgetTold(player, id);
        return live.store().putFusions(live.subject(), live.record().withoutKey(id));
    }

    /** The slot the consumer's key {@code key} names for the player as saved (open or not), or null. World thread. */
    @Nullable
    public static String keyedSlot(@Nonnull UUID player, @Nullable String key) {
        TrackStore store = TrackStores.of(TrackKey.Subject.PLAYER);
        HeldFusions held = store == null ? null : store.fusions(TrackKey.Subject.player(player));
        return held == null ? null : held.keyed(key);
    }

    /**
     * What the consumer's key {@code key} casts now for the player ({@link Keyed}), or null when it names no slot.
     * A slot that closed (an owner turned prestige off, an admin lowered a rank) reads closed and the key stays bound,
     * dormant, until it opens again. World thread.
     */
    @Nullable
    public static Keyed keyed(@Nonnull UUID player, @Nullable String key) {
        String slotKey = keyedSlot(player, key);
        if (slotKey == null) {
            return null;
        }
        Slot open = slot(player, slotKey);
        if (open == null) {
            return new Keyed(slotKey, false, null);
        }
        HeldFusions.Held held = open.held();
        return new Keyed(open.key(), true, held == null ? null : pair(held.first(), held.second()));
    }

    /** The keys already told this session that their slot held nothing to cast, by player (transient). */
    private static final Map<UUID, Set<String>> TOLD = new ConcurrentHashMap<>();

    /**
     * True the first time a press of the key {@code key} finds its slot holding nothing to cast (empty, or closed)
     * since the player joined or the key was bound again; false after, so a press surface says its one line once,
     * never at every press. Transient, single-process.
     */
    public static boolean firstQuietPress(@Nonnull UUID player, @Nullable String key) {
        return TOLD.computeIfAbsent(player, k -> ConcurrentHashMap.newKeySet()).add(TrackKey.normalize(key));
    }

    private static void forgetTold(@Nonnull UUID player, @Nonnull String key) {
        Set<String> told = TOLD.get(player);
        if (told != null) {
            told.remove(key);
        }
    }

    /**
     * The fusion {@code fusionId} names, when the player holds it in an open slot and may use it now: fusions on, the
     * pair still allowed (the same file, or the plain chain), both parts learned, its {@code Requires} met. Null
     * otherwise. What a cast of a fused ability asks first. World thread.
     */
    @Nullable
    public static Fusion usable(@Nonnull UUID player, @Nullable String fusionId) {
        return usableStatus(player, fusionId).fusion();
    }

    /** {@link #usable}, with why not as a status ({@link Status#DONE} and the fusion when it may be used). */
    @Nonnull
    public static Result usableStatus(@Nonnull UUID player, @Nullable String fusionId) {
        Live live = live(player);
        if (live == null) {
            return Result.of(Status.NOT_LIVE);
        }
        if (!settings().fusionEnabled()) {
            return Result.of(Status.OFF);
        }
        String key = TrackKey.normalize(fusionId);
        for (Slot open : slots(player)) {
            HeldFusions.Held row = open.held();
            if (row == null) {
                continue;
            }
            Fusion fusion = pair(row.first(), row.second());
            if (fusion == null || !fusion.id().equals(key)) {
                continue;
            }
            Status refused = pairRefusal(live, row.first(), row.second());
            if (refused != null) {
                return new Result(refused, open.key(), fusion);
            }
            return passes(live.ref(), fusion) ? new Result(Status.DONE, open.key(), fusion)
                    : new Result(Status.LOCKED, open.key(), fusion);
        }
        return Result.of(Status.NOT_HELD);
    }

    /** Every fusion the player may use now, one per open slot holding one, in slot order. World thread. */
    @Nonnull
    public static List<Fusion> usableAll(@Nonnull UUID player) {
        List<Fusion> out = new ArrayList<>();
        for (Slot open : slots(player)) {
            if (open.held() == null) {
                continue;
            }
            Fusion fusion = pair(open.held().first(), open.held().second());
            if (fusion != null && usable(player, fusion.id()) != null && out.stream().noneMatch(
                    f -> f.id().equals(fusion.id()))) {
                out.add(fusion);
            }
        }
        return List.copyOf(out);
    }

    /** Why the pair {@code a} then {@code b} cannot be fused or cast by the live player, or null when it can. */
    @Nullable
    private static Status pairRefusal(@Nonnull Live live, @Nonnull String a, @Nonnull String b) {
        if (a.isEmpty() || b.isEmpty()) {
            return Status.UNKNOWN_PART;
        }
        if (a.equals(b)) {
            return Status.SAME_PART;
        }
        FusionParts.Parts parts = FusionParts.current();
        if (!parts.isPart(a) || !parts.isPart(b)) {
            return Status.UNKNOWN_PART;
        }
        Store<EntityStore> store = live.ref().getStore();
        if (!parts.learned(store, live.ref(), a) || !parts.learned(store, live.ref(), b)) {
            return Status.NOT_LEARNED;
        }
        return null;
    }

    /** Does the player at {@code ref} meet the fusion's own {@code Requires} (true for a plain chain)? */
    private static boolean passes(@Nonnull Ref<EntityStore> ref, @Nonnull Fusion fusion) {
        GateSpec requires = fusion.asset() == null ? null : fusion.asset().requires();
        if (requires == null) {
            return true;
        }
        try {
            return StoreGates.passes(requires, GateQuery.of(FactorContext.about(ref.getStore(), ref)));
        } catch (Throwable t) {
            SafeLog.fine("[track] a fusion's Requires could not be read: " + t.getMessage());
            return false;
        }
    }

    /** In combat or mid-encounter (the respec's one rule), or null. */
    @Nullable
    private static Status fightRefusal(@Nonnull UUID player) {
        PickService.Status refused = PickService.respecRefusal(player);
        if (refused == PickService.Status.IN_COMBAT) {
            return Status.IN_COMBAT;
        }
        return refused == PickService.Status.IN_ENCOUNTER ? Status.IN_ENCOUNTER : null;
    }

    // ==================== the chain ====================

    /**
     * Run {@code fusion}'s chain on the player at {@code ref}: each step at its time from now, the first at once on
     * this thread, every later one as a world task ({@code WorldTasks}), which drops itself for a player gone or moved
     * to another world. A part casts through the mod that owns it as a part (its own cooldown started, nothing paid),
     * an effect's cast as an effect, an interaction fires on the player. How many steps went off at once (the rest
     * are queued). World thread.
     */
    public static int run(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull Fusion fusion) {
        int now = 0;
        for (FusionMath.Step step : fusion.steps()) {
            if (step.atMs() <= 0L) {
                if (fire(store, ref, step)) {
                    now++;
                }
            } else if (!WorldTasks.later(ref, step.atMs(), live -> fire(live, ref, step))) {
                fire(store, ref, step);
            }
        }
        return now;
    }

    /** One step, now. */
    private static boolean fire(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull FusionMath.Step step) {
        try {
            return switch (step.kind()) {
                case PART -> FusionParts.current().cast(store, ref, step.id(), true);
                case CAST -> FusionParts.current().cast(store, ref, step.id(), false);
                case INTERACTION -> NativeChainFire.fire(store, ref, step.id(), InteractionType.Dodge);
            };
        } catch (Throwable t) {
            SafeLog.warn("[track] a fused cast's step '" + step.id() + "' failed: " + t.getMessage());
            return false;
        }
    }

    /**
     * The library's own press of the player's {@code index}th open slot holding a fusion (1 for the first), for a
     * server whose parts are the game's own interactions or a mod with no cast pipeline of its own: the fusion usable
     * ({@link #usable}), each part ready ({@code FusionParts.Parts.notReady}), the fused cooldown run out (kept in
     * memory), the fused cost paid through {@code ResourceCosts}; then the chain runs. World thread.
     */
    @Nonnull
    public static Result castSlot(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, int index) {
        PlayerRef playerRef = PlayerAccess.playerRef(store, ref);
        if (playerRef == null) {
            return Result.of(Status.NOT_LIVE);
        }
        UUID player = playerRef.getUuid();
        List<Fusion> held = usableAll(player);
        if (index < 1 || index > held.size()) {
            return Result.of(Status.NOT_HELD);
        }
        Fusion fusion = held.get(index - 1);
        long now = System.currentTimeMillis();
        Long readyAt = READY_AT.getOrDefault(player, Map.of()).get(fusion.id());
        if (readyAt != null && readyAt > now) {
            return new Result(Status.NOT_READY, null, fusion);
        }
        FusionParts.Parts parts = FusionParts.current();
        if (parts.notReady(store, ref, fusion.first()) != null || parts.notReady(store, ref, fusion.second()) != null) {
            return new Result(Status.NOT_READY, null, fusion);
        }
        FusionMath.Composed composed = fusion.composed();
        if (composed.costs()) {
            ResourceCost cost = ResourceCost.of(composed.costStat(), composed.costAmount(), null);
            ResourceCosts.Check check = ResourceCosts.check(store, ref, cost);
            if (!check.ok()) {
                return new Result(Status.CANNOT_PAY, null, fusion, ResourceCosts.needLine(cost, check));
            }
            ResourceCosts.drain(store, ref, cost);
        }
        if (composed.cooldownMs() > 0L) {
            READY_AT.computeIfAbsent(player, k -> new ConcurrentHashMap<>()).put(fusion.id(),
                    now + composed.cooldownMs());
        }
        run(store, ref, fusion);
        return new Result(Status.DONE, null, fusion);
    }

    /** Forget a departing player's in-memory fused cooldowns and the keys told they cast nothing. */
    public static void forget(@Nullable UUID player) {
        if (player != null) {
            READY_AT.remove(player);
            TOLD.remove(player);
        }
    }

    /** A departure: the player's in-memory fused cooldowns forgotten. */
    public static void onDisconnect(@Nonnull PlayerDisconnectEvent event) {
        try {
            PlayerRef player = event.getPlayerRef();
            forget(player == null ? null : player.getUuid());
        } catch (Throwable t) {
            SafeLog.fine("[track] could not forget a departing player's fused cooldowns: " + t.getMessage());
        }
    }

    // ==================== the live player ====================

    /** A live player as a write reads them: their entity, the store and the record it holds. */
    private record Live(@Nonnull UUID player, @Nonnull Ref<EntityStore> ref, @Nonnull TrackStore store,
                        @Nonnull TrackKey.Subject subject, @Nonnull HeldFusions record) {
    }

    /** {@code player} live here, with the record their store keeps; null when not. */
    @Nullable
    private static Live live(@Nonnull UUID player) {
        TrackStore store = TrackStores.of(TrackKey.Subject.PLAYER);
        Ref<EntityStore> ref = PlayerAccess.liveRef(player);
        if (store == null || ref == null) {
            return null;
        }
        TrackKey.Subject subject = TrackKey.Subject.player(player);
        HeldFusions record = store.fusions(subject);
        return record == null ? null : new Live(player, ref, store, subject, record);
    }

    /** A predicate over lower-case ids: is it a part a mod here knows? */
    @Nonnull
    public static Predicate<String> isPart() {
        return id -> FusionParts.current().isPart(TrackKey.normalize(id));
    }
}
