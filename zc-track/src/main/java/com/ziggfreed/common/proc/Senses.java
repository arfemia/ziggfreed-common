package com.ziggfreed.common.proc;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.entity.entities.player.data.PlayerRespawnPointData;
import com.hypixel.hytale.server.core.entity.entities.player.data.PlayerWorldData;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.ziggfreed.common.cast.ModelParticleService;
import com.ziggfreed.common.effect.ground.GroundZones;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.progress.runtime.Moment;
import com.ziggfreed.common.stats.condition.ConditionalStats;
import com.ziggfreed.common.stats.condition.EffectFamilies;
import com.ziggfreed.common.stats.condition.FirstHits;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.world.SectionBlockCursor;
import com.ziggfreed.common.world.cache.BuriedCaches;
import com.ziggfreed.common.world.gather.BlockFamilyConfig;
import com.ziggfreed.common.world.growth.FarmingStates;
import com.ziggfreed.common.world.placed.PlacedBlockLedger;
import com.ziggfreed.common.worldmap.GatewayAsset;
import com.ziggfreed.common.worldmap.Gateways;
import com.ziggfreed.common.worldmap.WaypointPosition;

/**
 * The runtime of senses ({@link SenseAsset}): each holder's running senses, cast by a proc's {@code Sense} action for
 * their {@code Seconds} or kept up by a held effect's {@code Sense} while it is on, and drawn on the holder pass every
 * {@code Interval}: what each shows is read again (its blocks and items only every {@code Rescan}), and each find is
 * marked to the viewers alone (the holder, and their allies near with {@code Party}): particles where each viewer sees
 * it (on the wall it lies behind, {@code ThroughWalls}), a sound as it first finds something, and a mark on their
 * compass ({@link SenseMarks}) with {@code Compass}. Nothing is saved: a holder's senses go when they leave, die or
 * change worlds. World thread; a holder's runs are touched by its own world's thread alone.
 */
final class Senses {

    /** How long a held sense stands after the held effect last said so: past one holder pass, under two. */
    static final long HOLD_NANOS = Procs.PASS_EVERY_NANOS * 2 + Procs.PASS_EVERY_NANOS / 2;

    /** How high above the feet a viewer's eye sits. */
    static final double EYE_HEIGHT = 1.6;

    /** How high above the feet a creature's mark is drawn: its chest. */
    static final double CHEST_HEIGHT = 1.2;

    /** How long a gateway index read here may be old, in milliseconds. */
    static final long GATEWAY_INDEX_MILLIS = 5000L;

    /** The blocks between the marks of a zone's edge ring. */
    static final double ZONE_EDGE_GAP = 2.0;

    /** How long past the next draw a compass mark is kept, in milliseconds, so it never blinks between draws. */
    static final long COMPASS_SLACK_MILLIS = 1500L;

    /** One running sense on one holder. */
    static final class Run {
        @Nonnull final String id;
        final boolean held;
        long until;
        long nextDraw;
        long nextScan;
        boolean found;
        @Nullable Ref<EntityStore> target;
        @Nullable Vector3d point;
        @Nullable Vector3d spotAt;
        @Nonnull List<Vector3d> scanned = List.of();
        @Nonnull List<SenseScan.Cell> cells = List.of();
        @Nullable SenseFarState far;
        @Nullable String role;
        long graceNanos;
        final long serial;

        Run(@Nonnull String id, boolean held, long serial) {
            this.id = id;
            this.held = held;
            this.serial = serial;
        }
    }

    /** One find a draw marks: where it is, the key its compass mark goes under, and whether it is a creature's. */
    record Find(@Nonnull Vector3d at, @Nonnull String key, boolean point) {
    }

    private static final Map<Ref<EntityStore>, List<Run>> RUNS = new ConcurrentHashMap<>();

    private static final AtomicLong SERIALS = new AtomicLong();

    private Senses() {
    }

    // ==================== Starting and keeping ====================

    /** A proc's {@code Sense} action: cast the sense {@code senseId} for its {@code Seconds} on the moment's holder. */
    static void cast(@Nonnull ProcMoment moment, @Nonnull String senseId, @Nonnull FactorContext context) {
        SenseAsset sense = SenseConfig.getInstance().live(senseId);
        if (sense == null || sense.show().isEmpty()) {
            return;
        }
        long nanos = System.nanoTime();
        double seconds = sense.seconds() == null ? SenseAsset.DEFAULT_SECONDS : Procs.evaluate(sense.seconds(), context);
        if (!(seconds > 0.0)) {
            return;
        }
        Ref<EntityStore> holder = moment.holder();
        List<Run> runs = RUNS.computeIfAbsent(holder, h -> new ArrayList<>());
        String key = senseId.trim().toLowerCase(Locale.ROOT);
        int running = 0;
        Run oldest = null;
        for (Run run : runs) {
            if (!run.held && run.id.equals(key)) {
                running++;
                if (oldest == null || run.serial < oldest.serial) {
                    oldest = run;
                }
            }
        }
        if (oldest != null && running >= sense.keep()) {
            runs.remove(oldest);
        }
        Run run = new Run(key, false, SERIALS.incrementAndGet());
        run.until = nanos + (long) (seconds * 1_000_000_000.0);
        if (sense.show().zones() != null && sense.show().zones().lasts()) {
            run.graceNanos = run.until - nanos;
        }
        run.nextDraw = nanos;
        run.nextScan = nanos;
        if (sense.show().target()) {
            run.target = moment.target();
        }
        if (sense.show().creatures() != null && sense.show().creatures().ofItem()) {
            // The kind the moment's item stands up: the item a harvest picked, else what the moment names.
            String itemId = moment.subjectId();
            Moment harvest = moment.trigger() == ProcTrigger.HARVEST ? ProcMoments.answering() : null;
            if (harvest != null && harvest.target() != null) {
                itemId = harvest.target();
            }
            run.role = CatchItems.roleFor(itemId);
        }
        if (sense.show().here()) {
            Vector3d at = Nearby.positionOf(moment.accessor(), holder);
            run.point = at == null ? null : new Vector3d(at);
        }
        // The moment's place, kept for a Spot find and for a drawing that starts on the spot alike.
        SenseDraw drawing = sense.show().draw();
        if ((sense.show().spot() || (drawing != null && drawing.onSpot())) && moment.spot() != null) {
            run.spotAt = new Vector3d(moment.spot().x + 0.5, moment.spot().y + 0.5, moment.spot().z + 0.5);
        }
        runs.add(run);
        draw(moment.store(), moment.accessor(), holder, context, run, sense, nanos);
    }

    /**
     * The test each block of a family read must pass besides its family: placed by the viewing holder (the
     * placed-block ledger) and at the growth stage the sense's {@code Where} names ({@link FarmingStates}). Accepts
     * every cell for a sense that narrows nothing.
     */
    @Nonnull
    private static SenseScan.CellFilter cellFilter(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull World world, @Nullable SenseAsset.Where where) {
        if (where == null || !where.narrows()) {
            return (x, y, z) -> true;
        }
        UUID placer = where.own() ? FirstHits.idOf(accessor, holder) : null;
        UUID worldId = where.own() ? world.getWorldConfig().getUuid() : null;
        String stage = where.stage();
        boolean own = where.own();
        return (x, y, z) -> {
            if (own && (placer == null || worldId == null
                    || !PlacedBlockLedger.getInstance().isPlacedBy(placer, worldId, x, y, z))) {
                return false;
            }
            if (stage == null) {
                return true;
            }
            return SenseAsset.Where.GROWING.equals(stage) == FarmingStates.growing(world, x, y, z);
        };
    }

    /** A held effect's {@code Sense}: keep the sense {@code senseId} up on {@code holder} past this pass. */
    static void hold(@Nonnull Ref<EntityStore> holder, @Nonnull String senseId, long nanos) {
        String key = senseId.trim().toLowerCase(Locale.ROOT);
        List<Run> runs = RUNS.computeIfAbsent(holder, h -> new ArrayList<>());
        for (Run run : runs) {
            if (run.held && run.id.equals(key)) {
                run.until = nanos + HOLD_NANOS;
                return;
            }
        }
        Run run = new Run(key, true, SERIALS.incrementAndGet());
        run.until = nanos + HOLD_NANOS;
        run.nextDraw = nanos;
        run.nextScan = nanos;
        runs.add(run);
    }

    // ==================== The holder pass ====================

    /** Draw every sense of {@code holder}'s that is due, and drop those whose time is up. */
    static void tick(@Nonnull Store<EntityStore> store, @Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull FactorContext context, long nanos) {
        UUID self = FirstHits.idOf(accessor, holder);
        if (self != null) {
            SenseMarks.sweep(self, System.currentTimeMillis());
        }
        List<Run> runs = RUNS.get(holder);
        if (runs == null || runs.isEmpty()) {
            return;
        }
        for (Iterator<Run> it = runs.iterator(); it.hasNext(); ) {
            Run run = it.next();
            SenseAsset sense = SenseConfig.getInstance().live(run.id);
            if (sense != null && run.graceNanos > 0L && sense.show().zones() != null) {
                // A cast that lasts as long as a zone does: while one stands it runs on, else the grace runs out.
                Vector3d at = Nearby.positionOf(accessor, holder);
                if (at != null && !GroundZones.ownedZonesAround(holder, sense.show().zones().ids(), at,
                        SenseAsset.RADIUS_CAP).isEmpty()) {
                    run.until = nanos + run.graceNanos;
                }
            }
            if (sense == null || nanos >= run.until) {
                it.remove();
                continue;
            }
            stepFar(store, accessor, holder, context, run, sense, nanos);
            if (nanos >= run.nextDraw) {
                draw(store, accessor, holder, context, run, sense, nanos);
            }
        }
    }

    /** Forget a holder that left its store (a world change, a death's respawn, a disconnect). */
    static void forget(@Nonnull Ref<EntityStore> ref) {
        RUNS.remove(ref);
    }

    /** A player left the server: the compass marks every sense put up for them go. */
    static void onDisconnect(@Nonnull PlayerDisconnectEvent event) {
        try {
            PlayerRef player = event.getPlayerRef();
            UUID id = player == null ? null : player.getUuid();
            if (id != null) {
                SenseMarks.clear(id);
            }
        } catch (Throwable t) {
            Procs.failed("a sense's marks at a disconnect", t);
        }
    }

    // ==================== One draw ====================

    private static void draw(@Nonnull Store<EntityStore> store, @Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull FactorContext context, @Nonnull Run run,
            @Nonnull SenseAsset sense, long nanos) {
        double interval = sense.interval();
        run.nextDraw = nanos + (long) (interval * 1_000_000_000.0);
        Vector3d feet = Nearby.positionOf(accessor, holder);
        World world = worldOf(store);
        if (feet == null || world == null) {
            return;
        }
        double radius = sense.radius() == null ? SenseAsset.DEFAULT_RADIUS : Procs.evaluate(sense.radius(), context);
        radius = Math.max(0.0, Math.min(SenseAsset.RADIUS_CAP, radius));
        SenseAsset.Zones zones = sense.show().zones();
        if (zones != null && zones.around()) {
            // Read round each of the holder's live zones, out to that zone's own reach, shown to who is near it.
            boolean any = false;
            for (GroundZones.Placed zone : GroundZones.ownedZonesAround(holder, zones.ids(), feet,
                    SenseAsset.RADIUS_CAP)) {
                Vector3d at = new Vector3d(zone.center()).add(0.0, 0.5, 0.0);
                any |= drawView(store, accessor, holder, context, run, sense, feet, at,
                        Math.min(SenseAsset.RADIUS_CAP, zone.reach()), world, nanos, interval);
            }
            run.found = any;
            return;
        }
        run.found = drawView(store, accessor, holder, context, run, sense, feet, feet, radius, world, nanos, interval);
    }

    /** One place a sense reads round and draws: true when it found something. */
    private static boolean drawView(@Nonnull Store<EntityStore> store, @Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull FactorContext context, @Nonnull Run run,
            @Nonnull SenseAsset sense, @Nonnull Vector3d feet, @Nonnull Vector3d centre, double radius,
            @Nonnull World world, long nanos, double interval) {
        List<Ref<EntityStore>> viewers = viewers(accessor, holder, centre, sense);
        List<Find> finds = finds(store, accessor, holder, context, run, sense, centre, radius, world, nanos);
        SenseDraw drawing = sense.show().draw();
        if (drawing != null) {
            Vector3d eye = new Vector3d(feet).add(0.0, EYE_HEIGHT, 0.0);
            SenseShapes.draw(store, accessor, holder, viewers, drawing, context,
                    drawing.onSpot() && run.spotAt != null ? run.spotAt : new Vector3d(feet).add(0.0, 0.5, 0.0), eye,
                    SenseScan.Blocks.of(SectionBlockCursor.of(world)),
                    Math.max(SenseAsset.MIN_INTERVAL, Math.min(interval, (run.until - nanos) / 1_000_000_000.0)), sense);
        }
        if (finds.isEmpty()) {
            return false;
        }
        boolean firstFind = !run.found;
        SenseAsset.Mark mark = sense.mark();
        if (mark != null) {
            drawMarks(store, accessor, viewers, finds, sense, mark, (float) interval, world, radius);
            if (firstFind && mark.sound() != null) {
                chime(accessor, viewers, mark.sound(), finds.get(0).at());
            }
        }
        SenseAsset.Compass compass = sense.compass();
        if (compass != null) {
            long untilMillis = System.currentTimeMillis() + (long) (interval * 1000.0) + COMPASS_SLACK_MILLIS;
            for (Ref<EntityStore> viewer : viewers) {
                UUID id = FirstHits.idOf(accessor, viewer);
                if (id == null) {
                    continue;
                }
                for (Find find : finds) {
                    SenseMarks.put(world, id, run.id + ":" + find.key(), find.at().x, find.at().y, find.at().z,
                            compass.title(), compass.icon(), untilMillis);
                }
            }
        }
        return true;
    }

    /** Who is shown: the holder, and with {@code Party} their allies within its reach. */
    @Nonnull
    private static List<Ref<EntityStore>> viewers(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull Vector3d feet, @Nonnull SenseAsset sense) {
        List<Ref<EntityStore>> out = new ArrayList<>();
        out.add(holder);
        SenseAsset.Party party = sense.party();
        if (party != null && party.radius() > 0.0) {
            out.addAll(party.everyone()
                    ? Nearby.playersAround(accessor, holder, feet, party.radius(), null,
                            ConditionalStats.now(accessor), 0)
                    : Nearby.alliesAround(accessor, holder, feet, party.radius(), null,
                            ConditionalStats.now(accessor), 0));
        }
        return out;
    }

    /** Every find this draw marks, nearest first, held to the sense's {@code MaxMarks}. */
    @Nonnull
    private static List<Find> finds(@Nonnull Store<EntityStore> store, @Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull FactorContext context, @Nonnull Run run,
            @Nonnull SenseAsset sense, @Nonnull Vector3d feet, double radius, @Nonnull World world, long nanos) {
        SenseAsset.Show show = sense.show();
        int cap = sense.maxMarks();
        List<Find> out = new ArrayList<>();
        if (cap <= 0) {
            return out;
        }
        if (show.target() && run.target != null && run.target.isValid()) {
            Vector3d at = Nearby.positionOf(accessor, run.target);
            if (at != null && at.distance(feet) <= radius && alive(accessor, run.target)) {
                out.add(new Find(new Vector3d(at).add(0.0, CHEST_HEIGHT, 0.0), "t" + run.target.getIndex(), false));
            }
        }
        SenseAsset.Creatures creatures = show.creatures();
        if (creatures != null && out.size() < cap) {
            for (Ref<EntityStore> creature : creatures(accessor, holder, context, creatures, feet, radius, run.role)) {
                Vector3d at = Nearby.positionOf(accessor, creature);
                if (at != null) {
                    out.add(new Find(new Vector3d(at).add(0.0, CHEST_HEIGHT, 0.0), "c" + creature.getIndex(), false));
                }
                if (out.size() >= cap) {
                    break;
                }
            }
        }
        boolean blocks = show.families().length > 0;
        SenseAsset.Items items = show.items();
        if ((blocks || items != null) && nanos >= run.nextScan) {
            run.nextScan = nanos + (long) (sense.rescan() * 1_000_000_000.0);
            SectionBlockCursor cursor = SectionBlockCursor.of(world);
            if (blocks) {
                String[] families = show.families();
                BlockFamilyConfig config = BlockFamilyConfig.getInstance();
                run.cells = SenseScan.cells(SenseScan.Blocks.of(cursor), feet,
                        Math.min(SenseAsset.BLOCK_RADIUS_CAP, radius), id -> {
                            BlockType type = BlockType.getAssetMap().getAsset(id);
                            return type != null && type.getId() != null && config.holdsAny(families, type.getId());
                        }, cellFilter(accessor, holder, world, show.where()), cap);
            }
            if (items != null) {
                run.scanned = items(accessor, feet, radius, items, cap);
            }
        }
        if (blocks && !run.cells.isEmpty()) {
            SectionBlockCursor cursor = SectionBlockCursor.of(world);
            for (SenseScan.Cell cell : run.cells) {
                if (out.size() >= cap) {
                    break;
                }
                if (cursor.blockId(cell.x(), cell.y(), cell.z()) == cell.blockId()) {
                    out.add(new Find(new Vector3d(cell.x() + 0.5, cell.y() + 0.5, cell.z() + 0.5),
                            "b" + cell.x() + "_" + cell.y() + "_" + cell.z(), false));
                }
            }
        }
        if (items != null) {
            for (Vector3d at : run.scanned) {
                if (out.size() >= cap) {
                    break;
                }
                out.add(new Find(at, "i" + Math.round(at.x) + "_" + Math.round(at.y) + "_" + Math.round(at.z), false));
            }
        }
        if (show.zones() != null && !show.zones().around() && out.size() < cap) {
            // The viewer's own ground zones, each at its centre.
            boolean edge = show.zones().edge();
            for (GroundZones.Placed zone : GroundZones.ownedZonesAround(holder, show.zones().ids(), feet, radius)) {
                Vector3d centre = zone.center();
                if (!edge) {
                    out.add(new Find(new Vector3d(centre).add(0.0, 0.5, 0.0), "z" + Math.round(centre.x) + "_"
                            + Math.round(centre.y) + "_" + Math.round(centre.z), false));
                } else {
                    // A ring along the edge, a mark every two blocks.
                    int points = Math.max(6, (int) Math.ceil(2.0 * Math.PI * zone.reach() / ZONE_EDGE_GAP));
                    SectionBlockCursor ground = SectionBlockCursor.of(world);
                    for (int i = 0; i < points && out.size() < cap; i++) {
                        double angle = 2.0 * Math.PI * i / points;
                        double x = centre.x + Math.cos(angle) * zone.reach();
                        double z = centre.z + Math.sin(angle) * zone.reach();
                        out.add(new Find(new Vector3d(x, edgeHeight(ground, x, centre.y, z), z), "e"
                                + Math.round(centre.x) + "_" + Math.round(centre.z) + "_" + i, false));
                    }
                }
                if (out.size() >= cap) {
                    break;
                }
            }
        }
        if (show.caches() && out.size() < cap) {
            UUID owner = FirstHits.idOf(accessor, holder);
            if (owner != null) {
                for (Vector3i cell : BuriedCaches.near(world, owner, feet, radius)) {
                    if (out.size() >= cap) {
                        break;
                    }
                    out.add(new Find(new Vector3d(cell.x + 0.5, cell.y + 0.5, cell.z + 0.5),
                            "c" + cell.x + "_" + cell.y + "_" + cell.z, false));
                }
            }
        }
        SenseFar far = show.far();
        if (far != null && run.far != null && out.size() < cap) {
            for (Vector3d at : run.far.finds(feet, far.reachFor(radius))) {
                if (out.size() >= cap) {
                    break;
                }
                out.add(new Find(at, "f" + Math.round(at.x) + "_" + Math.round(at.y) + "_" + Math.round(at.z), true));
            }
        }
        if (show.here() && run.point != null && out.size() < cap) {
            out.add(new Find(new Vector3d(run.point).add(0.0, 0.5, 0.0), "here" + run.serial, true));
        }
        // The moment's own place (a ripened crop, a filled trap): shown only while it lies within the sense's reach.
        if (show.spot() && run.spotAt != null && out.size() < cap && run.spotAt.distance(feet) <= radius) {
            out.add(new Find(new Vector3d(run.spotAt), "spot" + run.serial, true));
        }
        if (show.respawn() && out.size() < cap) {
            Vector3d home = respawnOf(accessor, holder, world, feet);
            if (home != null) {
                out.add(new Find(new Vector3d(home).add(0.0, 0.5, 0.0), "home", true));
            }
        }
        if (show.gateways() && out.size() < cap) {
            Gateways.indexAtMostEvery(world, GATEWAY_INDEX_MILLIS);
            for (GatewayAsset gateway : Gateways.all()) {
                if (gateway == null || gateway.getId() == null || !gateway.isEnabled()) {
                    continue;
                }
                for (WaypointPosition way : Gateways.positions(world.getName(), gateway.getId())) {
                    Vector3d at = new Vector3d(way.x(), way.y(), way.z());
                    if (at.distance(feet) <= radius) {
                        out.add(new Find(at.add(0.0, 1.0, 0.0), "g" + gateway.getId() + "_" + way.anchorKey(), true));
                    }
                    if (out.size() >= cap) {
                        return out;
                    }
                }
            }
        }
        return out;
    }

    /**
     * How high a mark on a zone's edge stands at ({@code x}, {@code z}): half a block into the first open cell that
     * has a block under it, looking from two blocks under the zone's centre up to six over it, so a ring on level
     * ground stands on the ground and never inside it. The centre's own height when no such cell is read.
     */
    private static double edgeHeight(@Nonnull SectionBlockCursor ground, double x, double centreY, double z) {
        int cx = (int) Math.floor(x);
        int cz = (int) Math.floor(z);
        int from = (int) Math.floor(centreY) - 2;
        for (int y = from; y <= from + 8; y++) {
            if (ground.blockId(cx, y, cz) == BlockType.EMPTY_ID && ground.blockId(cx, y - 1, cz) != BlockType.EMPTY_ID) {
                return y + 0.5;
            }
        }
        return centreY + 1.0;
    }

    /** Spend this pass's far-ground budget (a sense with a {@code Far} group), every pass and not only each draw. */
    private static void stepFar(@Nonnull Store<EntityStore> store, @Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull FactorContext context, @Nonnull Run run,
            @Nonnull SenseAsset sense, long nanos) {
        SenseFar far = sense.show().far();
        if (far == null) {
            run.far = null;
            return;
        }
        Vector3d feet = Nearby.positionOf(accessor, holder);
        World world = worldOf(store);
        if (feet == null || world == null) {
            return;
        }
        if (run.far == null) {
            run.far = new SenseFarState();
        }
        double reach = far.reach();
        if (far.followsRadius()) {
            double radius = sense.radius() == null ? SenseAsset.DEFAULT_RADIUS : Procs.evaluate(sense.radius(), context);
            reach = far.reachFor(Math.max(0.0, Math.min(SenseAsset.RADIUS_CAP, radius)));
        }
        run.far.step(world, feet, far, reach, sense, cellFilter(accessor, holder, world, sense.show().where()), nanos);
    }

    /** The creatures a sense's {@code Creatures} group shows, nearest first. */
    @Nonnull
    private static List<Ref<EntityStore>> creatures(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull FactorContext context, @Nonnull SenseAsset.Creatures group,
            @Nonnull Vector3d feet, double radius, @Nullable String role) {
        if (group.ofItem() && role == null) {
            return List.of();
        }
        Instant now = ConditionalStats.now(accessor);
        List<Ref<EntityStore>> near = group.foes()
                ? Nearby.foesAround(accessor, holder, feet, radius, group.conditions(), now, 0)
                : Nearby.creaturesAround(accessor, holder, feet, radius, group.conditions(), now, 0);
        if (group.ofItem()) {
            List<Ref<EntityStore>> kind = new ArrayList<>();
            for (Ref<EntityStore> creature : near) {
                NPCComponent npc = accessor.getComponent(creature, NPCComponent.getComponentType());
                if (npc != null && role != null && role.equalsIgnoreCase(npc.getRoleName())) {
                    kind.add(creature);
                }
            }
            near = kind;
        }
        if (!group.onHolder() && group.carriesFrom().length == 0 && group.liveRequires() == null) {
            return near;
        }
        List<Ref<EntityStore>> out = new ArrayList<>();
        for (Ref<EntityStore> creature : near) {
            if (group.onHolder() && !Nearby.isTargeting(accessor, creature, holder)) {
                continue;
            }
            boolean carries = true;
            for (String family : group.carriesFrom()) {
                if (!EffectFamilies.carriesFrom(accessor, creature, family, holder)) {
                    carries = false;
                    break;
                }
            }
            if (!carries) {
                continue;
            }
            if (group.liveRequires() != null
                    && !Procs.gatePasses(group.liveRequires(), context.toBuilder().target(creature).build())) {
                continue;
            }
            out.add(creature);
        }
        return out;
    }

    /** Where each loose item a sense's {@code Items} group names lies within reach, nearest first. */
    @Nonnull
    private static List<Vector3d> items(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Vector3d feet,
            double radius, @Nonnull SenseAsset.Items group, int cap) {
        List<MatchKey> keys = new ArrayList<>();
        for (String raw : group.match()) {
            if (raw != null && !raw.isBlank()) {
                keys.add(MatchKey.parse(raw));
            }
        }
        List<Vector3d> out = new ArrayList<>();
        String[] carrying = group.carrying();
        if (keys.isEmpty() && carrying.length == 0) {
            return out;
        }
        try {
            SpatialResource<Ref<EntityStore>, EntityStore> tree =
                    accessor.getResource(EntityModule.get().getItemSpatialResourceType());
            if (tree == null) {
                return out;
            }
            List<Ref<EntityStore>> found = new ArrayList<>();
            tree.getSpatialStructure().collect(feet, radius, found);
            List<Double> distances = new ArrayList<>();
            for (Ref<EntityStore> ref : found) {
                ItemComponent item = ref == null || !ref.isValid() ? null
                        : accessor.getComponent(ref, ItemComponent.getComponentType());
                ItemStack stack = item == null ? null : item.getItemStack();
                Vector3d at = stack == null || stack.isEmpty() ? null : Nearby.positionOf(accessor, ref);
                if (at == null || !(keys.isEmpty() || matchesAny(keys, stack.getItemId()))
                        || !carriesAny(stack, carrying)) {
                    continue;
                }
                double distance = at.distanceSquared(feet);
                int slot = 0;
                while (slot < distances.size() && distances.get(slot) <= distance) {
                    slot++;
                }
                out.add(slot, new Vector3d(at).add(0.0, 0.3, 0.0));
                distances.add(slot, distance);
            }
        } catch (Throwable t) {
            Procs.failed("a sense reading loose items", t);
        }
        return out.size() > cap ? new ArrayList<>(out.subList(0, cap)) : out;
    }

    /** Does the stack's metadata hold a document under one of {@code keys}? True when none are asked. */
    private static boolean carriesAny(@Nonnull ItemStack stack, @Nonnull String[] keys) {
        if (keys.length == 0) {
            return true;
        }
        for (String key : keys) {
            try {
                // DEPRECATION-KEPT: the engine names no successor for Codec.BSON_DOCUMENT; the one other read of a stack's raw metadata encodes the whole stack through ItemStack.CODEC (zc-entity's ItemReadings).
                if (key != null && !key.isBlank() && stack.getFromMetadataOrNull(key.trim(), Codec.BSON_DOCUMENT) != null) {
                    return true;
                }
            } catch (Throwable t) {
                // a document this reader cannot decode counts as absent
            }
        }
        return false;
    }

    private static boolean matchesAny(@Nonnull List<MatchKey> keys, @Nullable String itemId) {
        if (itemId == null) {
            return false;
        }
        String lower = itemId.toLowerCase(Locale.ROOT);
        for (MatchKey key : keys) {
            if (key.matches(itemId, lower)) {
                return true;
            }
        }
        return false;
    }

    /** The holder's nearest respawn point in this world, or null when they have none here. */
    @Nullable
    private static Vector3d respawnOf(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull World world, @Nonnull Vector3d feet) {
        try {
            Player player = accessor.getComponent(holder, Player.getComponentType());
            PlayerWorldData data = player == null ? null
                    : player.getPlayerConfigData().getPerWorldData(world.getName());
            PlayerRespawnPointData[] points = data == null ? null : data.getRespawnPoints();
            if (points == null) {
                return null;
            }
            Vector3d best = null;
            double bestSq = Double.MAX_VALUE;
            for (PlayerRespawnPointData point : points) {
                Vector3d at = point == null ? null : point.getRespawnPosition();
                if (at != null && at.distanceSquared(feet) < bestSq) {
                    best = at;
                    bestSq = at.distanceSquared(feet);
                }
            }
            return best == null ? null : new Vector3d(best);
        } catch (Throwable t) {
            return null;
        }
    }

    /** The particles of one draw, to each viewer where they see each find (a far point as its trail). */
    private static void drawMarks(@Nonnull Store<EntityStore> store, @Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull List<Ref<EntityStore>> viewers, @Nonnull List<Find> finds, @Nonnull SenseAsset sense,
            @Nonnull SenseAsset.Mark mark, float seconds, @Nonnull World world, double radius) {
        String particles = mark.particles();
        if (particles == null) {
            return;
        }
        Color tint = ModelParticleService.tint(mark.color());
        SenseScan.Blocks blocks = SenseScan.Blocks.of(SectionBlockCursor.of(world));
        for (Ref<EntityStore> viewer : viewers) {
            Vector3d feet = Nearby.positionOf(accessor, viewer);
            if (feet == null) {
                continue;
            }
            Vector3d eye = new Vector3d(feet).add(0.0, EYE_HEIGHT, 0.0);
            List<Ref<EntityStore>> one = List.of(viewer);
            for (Find find : finds) {
                if (find.point() && find.at().distance(feet) > radius) {
                    for (Vector3d step : SenseScan.trail(new Vector3d(feet).add(0.0, 1.0, 0.0), find.at(),
                            sense.trail())) {
                        ModelParticleService.spawnFor(store, particles, step, one, mark.scale(), tint, seconds);
                    }
                    continue;
                }
                Vector3d at = sense.throughWalls() ? SenseScan.sightOf(blocks, eye, find.at()) : find.at();
                ModelParticleService.spawnFor(store, particles, at, one, mark.scale(), tint, seconds);
            }
        }
    }

    /** The sense's sound, to each viewer alone, at {@code at}. */
    private static void chime(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull List<Ref<EntityStore>> viewers, @Nonnull String soundId, @Nonnull Vector3d at) {
        try {
            int index = SoundEvent.getAssetMap().getIndex(soundId);
            if (index == AssetMapWithIndexes.NOT_FOUND) {
                return;
            }
            for (Ref<EntityStore> viewer : viewers) {
                SoundUtil.playSoundEvent3dToPlayer(viewer, index, SoundCategory.SFX, at, accessor);
            }
        } catch (Throwable t) {
            Procs.failed("a sense's sound", t);
        }
    }

    private static boolean alive(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
        try {
            return accessor.getComponent(ref, DeathComponent.getComponentType()) == null;
        } catch (Throwable t) {
            return false;
        }
    }

    @Nullable
    private static World worldOf(@Nonnull Store<EntityStore> store) {
        try {
            return store.getExternalData().getWorld();
        } catch (Throwable t) {
            return null;
        }
    }
}
