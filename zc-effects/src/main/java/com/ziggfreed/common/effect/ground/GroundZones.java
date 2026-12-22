package com.ziggfreed.common.effect.ground;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.builtin.deployables.DeployablesUtils;
import com.hypixel.hytale.builtin.deployables.component.DeployableComponent;
import com.hypixel.hytale.builtin.deployables.config.DeployableConfig;
import com.hypixel.hytale.builtin.deployables.config.DeployableSpawner;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.DespawnComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.time.TimeResource;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.cast.ModelParticleService;
import com.ziggfreed.common.damage.DamageCauseIds;
import com.ziggfreed.common.effect.control.AggroControl;
import com.ziggfreed.common.effect.control.ControlLanding;
import com.ziggfreed.common.effect.duration.EffectDurations;
import com.ziggfreed.common.entity.Allies;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.factor.FactorRegistry;
import com.ziggfreed.common.factor.HytaleFactors;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.stats.condition.EffectFamilies;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * What every standing ground zone does ({@link GroundZoneAsset}, carried by a {@link ZigGroundConfig} deployable): its
 * numbers read once, off its owner, as it is placed, then a look every {@code Every} seconds once armed. A field puts
 * its effects on who stands in it (foes through the one control landing, owned by its owner; allies and the owner as
 * its rows say), its spawner's damage on its foes, keeps its foes from their target and its allies from its foes' aim
 * ({@code Hide}), and bursts where a foe that stood in it dies ({@code OnDeath}). A mine waits for a foe within its
 * trigger (or across its link), bursts once (setting off its owner's mines of its id within {@code Chain}) and is gone.
 * A foe is the owner's (CommonLib's one foe read, {@code Nearby.foesAround}: hostile or locked on, a player only where
 * PvP lets the owner harm them), an ally theirs ({@code Nearby.alliesAround}).
 *
 * <p>Nothing is saved: a zone is the game's own non-saved deployable, gone with its chunk, its owner or its life. The
 * zones are kept here per deployable, read by the world thread of the zone's own world (the map is concurrent so the
 * condition {@code ZigInGround} reads it from any thread), and a zone whose deployable is gone is forgotten at the next
 * read.
 */
@Internal
public final class GroundZones {

    /** Blocks from a link's line a crossing foe is looked for beyond the line's own half length. */
    private static final double LINK_SLACK = 1.0;

    private static final Map<Ref<EntityStore>, Zone> ZONES = new ConcurrentHashMap<>();

    /** The vocabulary a zone's numbers read: the engine readings plus every contributed factor (a talent's rank). */
    private static final FactorRegistry FACTORS = factors();

    private GroundZones() {
    }

    private static FactorRegistry factors() {
        FactorRegistry registry = new FactorRegistry("ground zones");
        HytaleFactors.registerInto(registry, "ziggfreedcommon");
        return registry;
    }

    /** One effect row as it counts for one zone: its seconds read off the owner (NaN: the effect's own). */
    private record LiveRow(@Nonnull GroundZoneAsset.Row row, float seconds) {
    }

    /** One blast as it counts for one zone. */
    private record LiveBlast(double damage, @Nonnull String cause, double radius, double arc,
            @Nonnull List<LiveRow> rows, @Nullable String particles, @Nullable String sound) {
    }

    /** One standing zone. Touched by its own world's thread. */
    static final class Zone {
        final Ref<EntityStore> ref;
        final Ref<EntityStore> owner;
        @Nullable final UUID ownerId;
        final String id;
        final Vector3d center;
        final long placedAt;
        final long armedAt;
        final long everyMs;
        final List<LiveRow> rows;
        final boolean hideFoes;
        final int hideAllies;
        final double hideRadius;
        @Nullable final LiveBlast burst;
        final double trigger;
        final double linkRange;
        final double linkWidth;
        final double chain;
        @Nullable final LiveBlast onDeath;
        final double grow;
        final ZigGroundConfig config;
        double reach;
        long lastLook;
        boolean gone;
        @Nullable Zone link;
        final Map<UUID, Integer> hidden = new HashMap<>();
        Map<Ref<EntityStore>, Vector3d> inside = new HashMap<>();
        final Set<Ref<EntityStore>> burstAt = new HashSet<>();

        Zone(Ref<EntityStore> ref, Ref<EntityStore> owner, @Nullable UUID ownerId, String id, Vector3d center,
                long placedAt, long armedAt, long everyMs, List<LiveRow> rows, boolean hideFoes, int hideAllies,
                double hideRadius, @Nullable LiveBlast burst, double trigger, double linkRange, double linkWidth,
                double chain, @Nullable LiveBlast onDeath, double grow, ZigGroundConfig config, double reach) {
            this.ref = ref;
            this.owner = owner;
            this.ownerId = ownerId;
            this.id = id;
            this.center = center;
            this.placedAt = placedAt;
            this.armedAt = armedAt;
            this.everyMs = everyMs;
            this.rows = rows;
            this.hideFoes = hideFoes;
            this.hideAllies = hideAllies;
            this.hideRadius = hideRadius;
            this.burst = burst;
            this.trigger = trigger;
            this.linkRange = linkRange;
            this.linkWidth = linkWidth;
            this.chain = chain;
            this.onDeath = onDeath;
            this.grow = grow;
            this.config = config;
            this.reach = reach;
        }

        boolean live() {
            return !gone && ref.isValid();
        }
    }

    // ==================== placing ====================

    /**
     * May {@code owner} place a zone of {@code config} now: its zone switched on, its {@code Requires} met by the
     * owner and its {@code Holder} conditions holding on them? A config naming no zone may always be placed (it plays
     * as the game's). World thread.
     */
    public static boolean mayPlace(@Nonnull DeployableConfig config, @Nonnull Ref<EntityStore> owner,
            @Nonnull ComponentAccessor<EntityStore> accessor) {
        if (!(config instanceof ZigGroundConfig ground) || ground.zoneId() == null) {
            return true;
        }
        GroundZoneAsset zone = GroundZoneConfig.getInstance().zone(ground.zoneId());
        return zone != null && owner.isValid() && ownerMeets(zone, owner, accessor);
    }

    /**
     * Place the {@code DeployableSpawner} {@code spawnerId} at {@code at}, owned by {@code owner}, when the owner may
     * ({@link #mayPlace}): the one place a zone goes down, for the {@code ZigPlaceGround} step and a proc's
     * {@code Ground} alike. False when nothing was placed (an unknown spawner, a gone owner, a zone refusing them).
     * World thread.
     */
    public static boolean place(@Nonnull CommandBuffer<EntityStore> buffer, @Nonnull Ref<EntityStore> owner,
            @Nullable String spawnerId, @Nullable Vector3d at) {
        DeployableSpawner asset = spawnerId == null || spawnerId.isBlank() ? null
                : DeployableSpawner.getAssetMap().getAsset(spawnerId.trim());
        DeployableConfig config = asset == null ? null : asset.getConfig();
        if (config == null || at == null || !owner.isValid() || !mayPlace(config, owner, buffer)) {
            return false;
        }
        DeployablesUtils.spawnDeployable(buffer, buffer.getStore(), config, owner, at, new Rotation3f(), "UP");
        return true;
    }

    private static boolean ownerMeets(@Nonnull GroundZoneAsset zone, @Nonnull Ref<EntityStore> owner,
            @Nonnull ComponentAccessor<EntityStore> accessor) {
        return passes(zone.liveRequires(), contextOf(owner, accessor))
                && Nearby.allHold(accessor, owner, zone.holder(), Instant.now());
    }

    /**
     * A {@link ZigGroundConfig} deployable's first tick: read its zone's numbers off its owner, set its life, take the
     * owner's oldest of its id away past the cap, link it. A deployable whose zone refuses its owner is taken away at
     * once; one naming no zone is left to the game.
     */
    static void placed(@Nonnull ZigGroundConfig config, @Nonnull DeployableComponent component,
            @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        try {
            GroundZoneAsset zone = GroundZoneConfig.getInstance().zone(config.zoneId());
            if (zone == null) {
                return;
            }
            Ref<EntityStore> owner = component.getOwner();
            if (owner == null || !owner.isValid() || !ownerMeets(zone, owner, store)) {
                despawn(store, ref);
                return;
            }
            Vector3d at = Nearby.positionOf(store, ref);
            if (at == null) {
                return;
            }
            FactorContext context = contextOf(owner, store);
            long now = System.currentTimeMillis();
            double reach = zone.reach() == null ? config.spawnerRadius() : Math.max(0.0, eval(zone.reach(), context));
            double life = zone.life() == null ? config.getLiveDuration() : Math.max(0.0, eval(zone.life(), context));
            setLife(store, ref, life);
            GroundZoneAsset.Hide hide = zone.hide();
            GroundZoneAsset.Burst burst = zone.burst();
            GroundZoneAsset.Link link = zone.link();
            GroundZoneAsset.OnDeath onDeath = zone.onDeath();
            boolean deathLive = onDeath != null && passes(onDeath.liveRequires(), context);
            Zone placed = new Zone(ref, owner, component.getOwnerUUID(), zone.getId(), new Vector3d(at), now,
                    now + (long) (Math.max(0.0, eval(zone.arm(), context)) * 1000.0),
                    (long) (zone.every() * 1000.0), liveRows(zone.effects(), context),
                    hide != null && hide.foes(), hide == null ? 0 : (int) Math.max(0.0, eval(hide.allies(), context)),
                    hide == null ? 16.0 : hide.radius(),
                    burst == null ? null : liveBlast(burst.blast(), context),
                    burst == null || burst.trigger() == null ? reach : Math.max(0.0, eval(burst.trigger(), context)),
                    link == null ? 0.0 : Math.max(0.0, eval(link.range(), context)),
                    link == null ? 1.0 : link.width(), Math.max(0.0, eval(zone.chain(), context)),
                    deathLive ? liveBlast(onDeath.blast(), context) : null,
                    deathLive ? Math.max(0.0, eval(onDeath.grow(), context)) : 0.0, config, reach);
            if (zone.cap() != null) {
                capOwner(store, placed, (int) Math.floor(eval(zone.cap(), context)));
            }
            ZONES.put(ref, placed);
            if (placed.linkRange > 0.0) {
                linkNearest(placed);
            }
        } catch (Throwable t) {
            SafeLog.fine("[ground] a zone could not be placed: " + t.getMessage());
        }
    }

    /** Take the owner's oldest zones of {@code placed}'s id away until {@code cap} minus one stand. */
    private static void capOwner(@Nonnull Store<EntityStore> store, @Nonnull Zone placed, int cap) {
        if (cap <= 0) {
            return;
        }
        List<Zone> mine = new ArrayList<>();
        for (Zone zone : liveZones()) {
            if (sameOwnerAndId(zone, placed)) {
                mine.add(zone);
            }
        }
        mine.sort((a, b) -> Long.compare(a.placedAt, b.placedAt));
        for (int i = 0; i < mine.size() - (cap - 1); i++) {
            forget(mine.get(i));
            despawn(store, mine.get(i).ref);
        }
    }

    /** Link {@code placed} to the owner's nearest unlinked live zone of its id within its link range. */
    private static void linkNearest(@Nonnull Zone placed) {
        Zone best = null;
        double bestSq = placed.linkRange * placed.linkRange;
        for (Zone zone : liveZones()) {
            if (zone == placed || zone.link != null || !sameOwnerAndId(zone, placed)) {
                continue;
            }
            double sq = zone.center.distanceSquared(placed.center);
            if (sq <= bestSq) {
                bestSq = sq;
                best = zone;
            }
        }
        if (best != null) {
            best.link = placed;
            placed.link = best;
        }
    }

    // ==================== looking ====================

    /** Whether {@code ref} is a placed zone's deployable (so the game's own detection stands aside). */
    static boolean isZone(@Nonnull Ref<EntityStore> ref) {
        Zone zone = ZONES.get(ref);
        return zone != null && zone.live();
    }

    /** A zone's tick: its owner gone takes it away; once armed, a look every {@code Every} seconds. */
    static void tick(@Nonnull DeployableComponent component, @Nonnull Ref<EntityStore> ref,
            @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
        Zone zone = ZONES.get(ref);
        if (zone == null) {
            return;
        }
        try {
            if (!zone.live()) {
                forget(zone);
                return;
            }
            if (!zone.owner.isValid()) {
                forget(zone);
                despawn(store, ref);
                return;
            }
            long now = System.currentTimeMillis();
            if (now < zone.armedAt || now - zone.lastLook < zone.everyMs) {
                return;
            }
            zone.lastLook = now;
            if (zone.burst != null) {
                lookAsMine(zone, store, buffer);
            } else {
                lookAsField(zone, store, buffer);
            }
        } catch (Throwable t) {
            SafeLog.fine("[ground] a zone's look failed: " + t.getMessage());
        }
    }

    private static void lookAsField(@Nonnull Zone zone, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> buffer) {
        Instant now = Instant.now();
        List<Ref<EntityStore>> foes = Nearby.foesAround(store, zone.owner, zone.center, zone.reach, null, now, 0);
        Map<Ref<EntityStore>, Vector3d> inside = new HashMap<>();
        for (Ref<EntityStore> foe : foes) {
            Vector3d at = Nearby.positionOf(store, foe);
            if (at != null) {
                inside.put(foe, new Vector3d(at));
            }
            zone.config.attack(foe, zone.owner, buffer);
            land(zone.rows, foe, Kind.FOE, zone.owner, buffer, true);
            if (zone.hideFoes) {
                AggroControl.forgetTarget(buffer, foe);
            }
        }
        boolean helps = zone.hideAllies > 0 || anyHelps(zone.rows);
        if (helps) {
            List<Ref<EntityStore>> friends = new ArrayList<>(
                    Nearby.alliesAround(store, zone.owner, zone.center, zone.reach, null, now, 0));
            Vector3d ownerAt = Nearby.positionOf(store, zone.owner);
            boolean ownerIn = ownerAt != null && ownerAt.distanceSquared(zone.center) <= zone.reach * zone.reach;
            for (Ref<EntityStore> ally : friends) {
                land(zone.rows, ally, Kind.ALLY, zone.owner, buffer, true);
                hideAlly(zone, ally, store, buffer);
            }
            if (ownerIn) {
                land(zone.rows, zone.owner, Kind.OWNER, zone.owner, buffer, true);
                hideAlly(zone, zone.owner, store, buffer);
            }
        }
        if (zone.onDeath != null) {
            watchDeaths(zone, inside, store, buffer);
        }
        zone.inside = inside;
    }

    /** Drop an ally standing in the zone from the foes after them, at most the zone's {@code Hide.Allies} times. */
    private static void hideAlly(@Nonnull Zone zone, @Nonnull Ref<EntityStore> ally, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> buffer) {
        if (zone.hideAllies <= 0) {
            return;
        }
        UUID id = idOf(store, ally);
        if (id == null) {
            return;
        }
        int used = zone.hidden.getOrDefault(id, 0);
        if (used < zone.hideAllies && AggroControl.drop(buffer, ally, zone.hideRadius)) {
            zone.hidden.put(id, used + 1);
        }
    }

    /** A foe that stood in the field at the last look and has died since bursts there, once, and grows the field. */
    private static void watchDeaths(@Nonnull Zone zone, @Nonnull Map<Ref<EntityStore>, Vector3d> inside,
            @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
        for (Map.Entry<Ref<EntityStore>, Vector3d> was : zone.inside.entrySet()) {
            Ref<EntityStore> foe = was.getKey();
            if (inside.containsKey(foe) || zone.burstAt.contains(foe) || !died(store, foe)) {
                continue;
            }
            zone.burstAt.add(foe);
            blast(zone.owner, was.getValue(), zone.onDeath, store, buffer);
            zone.reach += zone.grow;
        }
    }

    private static void lookAsMine(@Nonnull Zone zone, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> buffer) {
        Instant now = Instant.now();
        if (!Nearby.foesAround(store, zone.owner, zone.center, zone.trigger, null, now, 1).isEmpty()) {
            burst(zone, store, buffer);
            return;
        }
        Zone other = zone.link;
        if (other != null && other.live() && crossed(zone, other, store, now)) {
            burst(zone, store, buffer);
            burst(other, store, buffer);
        }
    }

    /** Is a foe of the owner on the line between two linked mines? */
    private static boolean crossed(@Nonnull Zone a, @Nonnull Zone b, @Nonnull Store<EntityStore> store,
            @Nonnull Instant now) {
        Vector3d mid = new Vector3d(a.center).add(b.center).mul(0.5);
        double half = a.center.distance(b.center) / 2.0 + LINK_SLACK;
        for (Ref<EntityStore> foe : Nearby.foesAround(store, a.owner, mid, half, null, now, 0)) {
            Vector3d at = Nearby.positionOf(store, foe);
            if (at != null && distanceToSegment(at, a.center, b.center) <= a.linkWidth) {
                return true;
            }
        }
        return false;
    }

    /** The distance from {@code p} to the segment {@code a}..{@code b}. Pure. */
    static double distanceToSegment(@Nonnull Vector3d p, @Nonnull Vector3d a, @Nonnull Vector3d b) {
        double abx = b.x - a.x;
        double aby = b.y - a.y;
        double abz = b.z - a.z;
        double lengthSq = abx * abx + aby * aby + abz * abz;
        double t = lengthSq <= 0.0 ? 0.0
                : Math.max(0.0, Math.min(1.0, ((p.x - a.x) * abx + (p.y - a.y) * aby + (p.z - a.z) * abz) / lengthSq));
        double dx = a.x + abx * t - p.x;
        double dy = a.y + aby * t - p.y;
        double dz = a.z + abz * t - p.z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** A mine bursts: its blast, gone, and every other of the owner's mines of its id within its chain. */
    private static void burst(@Nonnull Zone zone, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> buffer) {
        if (!zone.live() || zone.burst == null) {
            return;
        }
        forget(zone);
        despawn(store, zone.ref);
        blast(zone.owner, zone.center, zone.burst, store, buffer);
        if (zone.chain > 0.0) {
            double chainSq = zone.chain * zone.chain;
            for (Zone other : liveZones()) {
                if (sameOwnerAndId(other, zone) && other.center.distanceSquared(zone.center) <= chainSq) {
                    burst(other, store, buffer);
                }
            }
        }
    }

    /** A blast at {@code at}: its damage, as the owner's hit, and its effects on every foe of the owner it catches. */
    private static void blast(@Nonnull Ref<EntityStore> owner, @Nonnull Vector3d at, @Nonnull LiveBlast blast,
            @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
        if (owner.isValid()) {
            DamageCause named = DamageCause.getAssetMap().getAsset(blast.cause());
            DamageCause cause = named != null ? named : DamageCause.getAssetMap().getAsset(DamageCauseIds.PHYSICAL);
            List<Ref<EntityStore>> caught = Nearby.foesAround(store, owner, at, blast.radius(), null, Instant.now(), 0);
            if (blast.arc() < 360.0) {
                caught = inCone(store, at, caught, blast.arc());
            }
            for (Ref<EntityStore> foe : caught) {
                if (blast.damage() > 0.0 && cause != null) {
                    DamageSystems.executeDamage(foe, buffer, new Damage(new Damage.EntitySource(owner),
                            cause, (float) blast.damage()));
                }
                land(blast.rows(), foe, Kind.FOE, owner, buffer, false);
            }
        }
        if (blast.particles() != null) {
            ModelParticleService.spawnAt(store, blast.particles(), at, 2f);
        }
        if (blast.sound() != null) {
            int sound = SoundEvent.getAssetMap().getIndex(blast.sound());
            if (sound != AssetMapWithIndexes.NOT_FOUND) {
                SoundUtil.playSoundEvent3d(null, sound, at, buffer);
            }
        }
    }

    /**
     * The foes inside a cone of {@code arc} degrees across, level with the ground, aimed from {@code at} at the
     * nearest of {@code foes} (the one that set a mine off): the aimed-at foe is always in.
     */
    @Nonnull
    private static List<Ref<EntityStore>> inCone(@Nonnull Store<EntityStore> store, @Nonnull Vector3d at,
            @Nonnull List<Ref<EntityStore>> foes, double arc) {
        List<Ref<EntityStore>> out = new ArrayList<>(foes.size());
        List<Vector3d> where = new ArrayList<>(foes.size());
        Vector3d aim = null;
        double best = Double.MAX_VALUE;
        for (Ref<EntityStore> foe : foes) {
            Vector3d p = Nearby.positionOf(store, foe);
            where.add(p);
            if (p != null) {
                double d = flatDistanceSquared(at, p);
                if (d < best) {
                    best = d;
                    aim = p;
                }
            }
        }
        if (aim == null) {
            return foes;
        }
        for (int i = 0; i < foes.size(); i++) {
            Vector3d p = where.get(i);
            if (p != null && ConeArc.contains(at.x, at.z, aim.x, aim.z, p.x, p.z, arc)) {
                out.add(foes.get(i));
            }
        }
        return out;
    }

    private static double flatDistanceSquared(@Nonnull Vector3d a, @Nonnull Vector3d b) {
        double dx = b.x - a.x;
        double dz = b.z - a.z;
        return dx * dx + dz * dz;
    }

    /** Who a row reaches. */
    private enum Kind {
        FOE, ALLY, OWNER
    }

    private static boolean anyHelps(@Nonnull List<LiveRow> rows) {
        for (LiveRow row : rows) {
            if (row.row().allies() || row.row().owner()) {
                return true;
            }
        }
        return false;
    }

    /** Put each row reaching a {@code kind} on {@code target}: a control on a foe through the one landing. */
    private static void land(@Nonnull List<LiveRow> rows, @Nonnull Ref<EntityStore> target, @Nonnull Kind kind,
            @Nonnull Ref<EntityStore> owner, @Nonnull CommandBuffer<EntityStore> buffer, boolean pulse) {
        for (LiveRow live : rows) {
            GroundZoneAsset.Row row = live.row();
            boolean reaches = switch (kind) {
                case FOE -> row.foes();
                case ALLY -> row.allies();
                case OWNER -> row.owner();
            };
            String id = row.effect();
            if (!reaches || id == null || !Nearby.allHold(buffer, target, row.target(), Instant.now())) {
                continue;
            }
            int index = EntityEffect.getAssetMap().getIndex(id);
            EntityEffect effect = index == AssetMapWithIndexes.NOT_FOUND ? null
                    : EntityEffect.getAssetMap().getAsset(index);
            if (effect == null || effect.isInfinite()) {
                continue;
            }
            float seconds = Float.isNaN(live.seconds()) ? effect.getDuration() : live.seconds();
            OverlapBehavior overlap = effect.getOverlapBehavior();
            GroundZoneAsset.Control control = row.control();
            if (kind == Kind.FOE && (control != null || EffectFamilies.controlKindMask(index) != 0)) {
                Double ramp = control == null ? null : control.ramp();
                ControlLanding.land(buffer, target, ControlLanding.Landing.effect(id, ControlLanding.Amount.of(seconds))
                        .by(owner)
                        .talent(control == null || control.byTalent())
                        .overlap(overlap)
                        .shrinks(control == null ? null : control.diminish())
                        .perHit(pulse)
                        .ramp(ramp == null ? null : ControlLanding.Amount.of(ramp)));
            } else {
                EffectDurations.landOwned(buffer, target, id, seconds, overlap, owner);
            }
        }
    }

    // ==================== the read ====================

    /**
     * Does {@code ref} stand in a live zone of one of {@code ids} (any case; any zone when empty) whose owner is, as
     * asked: the entity itself ({@code own}), an ally of it ({@code allies}), a foe of it ({@code foes}); any owner
     * when none is asked. The read behind the {@code ZigInGround} condition. World thread of the entity's world.
     */
    public static boolean standsIn(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull String[] ids, boolean own, boolean allies, boolean foes) {
        Vector3d at = Nearby.positionOf(accessor, ref);
        if (at == null) {
            return false;
        }
        for (Zone zone : liveZones()) {
            if (zone.ref.getStore() != ref.getStore() || !named(zone.id, ids)
                    || zone.center.distanceSquared(at) > zone.reach * zone.reach) {
                continue;
            }
            if (!own && !allies && !foes) {
                return true;
            }
            boolean self = Nearby.same(zone.owner, ref);
            if ((own && self) || (allies && !self && zone.owner.isValid() && Allies.areAllies(accessor, zone.owner, ref))
                    || (foes && zone.owner.isValid() && Allies.isFoe(ref.getStore(), zone.owner, ref, true, false))) {
                return true;
            }
        }
        return false;
    }

    /**
     * The centres of the live zones of {@code owner}'s own (of one of {@code ids}, any case; any zone when empty) in
     * {@code owner}'s world within {@code radius} blocks of {@code near}, nearest first. The read a sense or a guide
     * that points a player to their own zones asks. World thread of the owner's world; empty for none.
     */
    @Nonnull
    public static List<Vector3d> ownedAround(@Nonnull Ref<EntityStore> owner, @Nonnull String[] ids,
            @Nonnull Vector3d near, double radius) {
        List<Vector3d> out = new ArrayList<>();
        for (Placed zone : ownedZonesAround(owner, ids, near, radius)) {
            out.add(zone.center());
        }
        return out;
    }

    /** A live zone as a read sees it: its centre and how far it reaches, in blocks. */
    public record Placed(@Nonnull Vector3d center, double reach) {
    }

    /**
     * The live zones of {@code owner}'s own (of one of {@code ids}, any case; any zone when empty) in {@code owner}'s
     * world whose centre is within {@code radius} blocks of {@code near}, nearest first, each with its reach: the read
     * a sense that draws a zone's edge asks. World thread of the owner's world; empty for none.
     */
    @Nonnull
    public static List<Placed> ownedZonesAround(@Nonnull Ref<EntityStore> owner, @Nonnull String[] ids,
            @Nonnull Vector3d near, double radius) {
        List<Placed> out = new ArrayList<>();
        if (!(radius > 0.0)) {
            return out;
        }
        double reachSq = radius * radius;
        for (Zone zone : liveZones()) {
            if (zone.ref.getStore() != owner.getStore() || !Nearby.same(zone.owner, owner) || !named(zone.id, ids)
                    || zone.center.distanceSquared(near) > reachSq) {
                continue;
            }
            out.add(new Placed(new Vector3d(zone.center), zone.reach));
        }
        out.sort(java.util.Comparator.comparingDouble(p -> p.center().distanceSquared(near)));
        return out;
    }

    private static boolean named(@Nonnull String id, @Nonnull String[] ids) {
        if (ids.length == 0) {
            return true;
        }
        for (String wanted : ids) {
            if (wanted != null && wanted.equalsIgnoreCase(id)) {
                return true;
            }
        }
        return false;
    }

    // ==================== shared reads ====================

    @Nonnull
    private static List<Zone> liveZones() {
        List<Zone> out = new ArrayList<>(ZONES.size());
        for (Zone zone : ZONES.values()) {
            if (zone.live()) {
                out.add(zone);
            } else {
                ZONES.remove(zone.ref, zone);
            }
        }
        return out;
    }

    private static boolean sameOwnerAndId(@Nonnull Zone a, @Nonnull Zone b) {
        return a.id.equalsIgnoreCase(b.id) && a.ref.getStore() == b.ref.getStore()
                && (a.ownerId != null ? a.ownerId.equals(b.ownerId) : Nearby.same(a.owner, b.owner));
    }

    private static void forget(@Nonnull Zone zone) {
        zone.gone = true;
        ZONES.remove(zone.ref, zone);
        Zone other = zone.link;
        if (other != null && other.link == zone) {
            other.link = null;
        }
    }

    /** Take a deployable away now, through its own despawn time (the engine removes it on its next pass). */
    private static void despawn(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        if (ref.isValid()) {
            setLife(store, ref, 0.0);
        }
    }

    /** Set a deployable's despawn {@code seconds} from now through the component the game put on it. */
    private static void setLife(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, double seconds) {
        DespawnComponent despawn = store.getComponent(ref, DespawnComponent.getComponentType());
        if (despawn != null) {
            Instant now = store.getResource(TimeResource.getResourceType()).getNow();
            despawn.setDespawn(now.plus(Duration.ofMillis((long) (Math.max(0.0, seconds) * 1000.0))));
        }
    }

    private static boolean died(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        try {
            return !ref.isValid() || store.getComponent(ref, DeathComponent.getComponentType()) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    @Nullable
    private static UUID idOf(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        UUIDComponent id = store.getComponent(ref, UUIDComponent.getComponentType());
        return id == null ? null : id.getUuid();
    }

    @Nonnull
    private static List<LiveRow> liveRows(@Nonnull GroundZoneAsset.Row[] rows, @Nonnull FactorContext context) {
        List<LiveRow> out = new ArrayList<>(rows.length);
        for (GroundZoneAsset.Row row : rows) {
            if (row != null && row.effect() != null && passes(row.liveRequires(), context)) {
                out.add(new LiveRow(row, row.seconds() == null ? Float.NaN
                        : (float) Math.max(0.0, eval(row.seconds(), context))));
            }
        }
        return List.copyOf(out);
    }

    @Nonnull
    private static LiveBlast liveBlast(@Nonnull GroundZoneAsset.Blast blast, @Nonnull FactorContext context) {
        return new LiveBlast(Math.max(0.0, eval(blast.damage(), context)), blast.cause(),
                blast.radius() == null ? 3.0 : Math.max(0.0, eval(blast.radius(), context)),
                blast.arc() == null ? 360.0 : Math.max(0.0, eval(blast.arc(), context)),
                liveRows(blast.effects(), context), blast.particles(), blast.sound());
    }

    @Nonnull
    private static FactorContext contextOf(@Nonnull Ref<EntityStore> owner,
            @Nonnull ComponentAccessor<EntityStore> accessor) {
        Store<EntityStore> store = owner.getStore();
        return FactorContext.builder().store(store).subject(owner).world(store.getExternalData().getWorld()).build();
    }

    private static double eval(@Nullable FactorFormula formula, @Nonnull FactorContext context) {
        if (formula == null) {
            return 0.0;
        }
        try {
            double value = formula.evaluate(FACTORS, context);
            return Double.isFinite(value) ? value : 0.0;
        } catch (Throwable t) {
            return 0.0;
        }
    }

    private static boolean passes(@Nullable GateSpec live, @Nonnull FactorContext context) {
        return live == null || StoreGates.passes(live, GateQuery.builder().context(context).local(FACTORS).build());
    }

    /** Forget every zone (a test's reset). */
    static void clearForTests() {
        ZONES.clear();
    }
}
