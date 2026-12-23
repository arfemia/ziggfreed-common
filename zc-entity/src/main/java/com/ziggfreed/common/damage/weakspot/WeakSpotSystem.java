package com.ziggfreed.common.damage.weakspot;

import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector4d;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.asset.type.model.config.DetailBox;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSourceType;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.damage.onhit.HitWords;
import com.ziggfreed.common.stats.condition.BoundGrants;
import com.ziggfreed.common.stats.condition.HitReads;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.stats.damage.NativeOutgoing;
import com.ziggfreed.common.stats.damage.SentOnHits;
import com.ziggfreed.common.stats.damage.TypedDamageBonusSystem;
import com.ziggfreed.common.stats.damage.TypedDamageBonuses;
import com.ziggfreed.common.usegate.UseGateDamageSystem;
import com.ziggfreed.common.util.SafeLog;

/**
 * The weak-spot step ({@link WeakSpots}): in the Filter damage group, after the engine's outgoing step and the
 * library's route step ({@link TypedDamageBonusSystem}, itself after it) and after the use gate (a refused hit is
 * already cancelled), so the bonus multiplies the whole hit, flats included, on top as a crit does. A consumer
 * whose fold must see the weak-spot amount (a lifesteal read off the hit) orders itself {@code AFTER} this class.
 *
 * <p><b>Cost.</b> A hit by an entity whose weak-spot stats are all 0 (every one until something raises them) and who
 * holds no bound grant a hit may pay ({@code BoundGrants.hasHitTerms}) pays one component read and a stat read each and
 * returns; one who holds such a grant has each stat read again with its hit term once the hit is known to land. A
 * damage-over-time tick never asks. Only a nonzero attacker
 * asks the ways in, cheapest first: vanilla's own headshot or backstab branch (a meta read, decided once a hit and
 * applied to each of its causes), the target's window effects (one pass over its active effects against a table), the
 * rear arc (two transform reads), the head box (the target's detail boxes), and last the target's health against the
 * attacker's {@code WeakSpot_FoeLow}; once the hit is a weak spot, only a way whose own stat pays more is asked. An
 * attacker wearing a next-hit effect ({@code ZigWeakSpot_Next}, one flag read when no effect carries the tag) makes
 * the hit a weak spot and loses the effect with the first hit that lands (one naming {@code Basic}, with the first
 * basic attack that lands); a window tagged {@code Once} comes off the
 * target with the hit it paid. Both are decided once a hit: a hit of several causes is several damages sharing one
 * source object, and the later ones take the first landing damage's answer ({@code HitNote}, as vanilla's own branch
 * is answered), so an effect it spent still counts for them. A weak spot puts {@link WeakSpots#hitKey} on the hit and
 * shows the attacker the combat text. A hit sent on whole from another ({@link SentOnHits}) is no weak spot and spends
 * nothing: the hit it came from was asked.
 */
public final class WeakSpotSystem extends DamageEventSystem {

    /** Where the word floats, beside the crit's (the crit step's, at -20). */
    private static final float TEXT_ANGLE = 20f;

    /** The word's lang key, in this module's {@code ziggfreedcommon.weakspot.lang}. */
    static final String TEXT_KEY = "ziggfreedcommon.weakspot.combattext";

    @Nonnull
    private final Set<Dependency<EntityStore>> dependencies = Set.of(
            new SystemDependency<>(Order.AFTER, UseGateDamageSystem.class),
            new SystemDependency<>(Order.AFTER, TypedDamageBonusSystem.class));

    @Nonnull
    @Override
    public SystemGroup<EntityStore> getGroup() {
        return DamageModule.get().getFilterDamageGroup();
    }

    @Nonnull
    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return dependencies;
    }

    @Nullable
    @Override
    public Query<EntityStore> getQuery() {
        return Query.any();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Damage damage) {
        try {
            if (!(damage.getSource() instanceof Damage.EntitySource source)
                    || source.getSourceType() == DamageSourceType.DoT || SentOnHits.whole(damage)) {
                return;
            }
            Ref<EntityStore> attacker = source.getRef();
            if (attacker == null || !attacker.isValid()) {
                return;
            }
            EntityStatMap stats = store.getComponent(attacker, EntityStatMap.getComponentType());
            if (stats == null) {
                return;
            }
            Ref<EntityStore> target = chunk.getReferenceTo(index);
            // Read before the cancel check: only a hit's first damage names vanilla's branch, and every later damage
            // of the same hit (another cause) takes the same answer, even when the first was refused.
            VanillaWeakSpots.Paid vanilla = VanillaWeakSpots.paidForHit(damage, target);
            double paid = vanilla == null ? 0.0 : vanilla.share();
            // The whole weak-spot multiplier this hit carries, recorded once on every way out below (R992): vanilla's
            // own headshot or backstab share is in the base whether or not ours pays, so a flat a later step adds
            // takes it too; where ours pays, the larger of the two.
            double whole = WeakSpots.wholeFactor(0.0, paid);
            try {
                // An effect waiting for a basic attack (ZigWeakSpot_Next Basic) neither spends on any other hit nor
                // pays it the bonus it carries. Asked only when some effect waits for one.
                boolean basic = !WeakSpotWindows.anyBasicOnly() || HitReads.isBasicAttack(store, damage);
                Ways ways = Ways.of(stats).lessBase(basic ? 0.0 : WeakSpotWindows.heldForBasic(store, attacker));
                boolean bound = BoundGrants.hasHitTerms(attacker);
                // A later cause of a hit that already landed (the same source object on the same target) takes that
                // hit's answer: its first landing damage spent the next-hit effect, and a once window it paid, so a
                // second read would find neither.
                HitNote note = NOTE.get();
                boolean later = VanillaWeakSpots.laterDamageOf(note.source, note.target, damage, target);
                // The attacker's next-hit effect (ZigWeakSpot_Next): its own bonus is on the stats read above, and the
                // first hit that lands spends it, paying or not.
                int next = later ? WeakSpotWindows.NO_EFFECT : WeakSpotWindows.nextOn(store, attacker, basic);
                boolean nextOnHit = later ? note.next : next != WeakSpotWindows.NO_EFFECT;
                if (!ways.mayPay() && !bound && !nextOnHit) {
                    return;
                }
                if (damage.isCancelled() || damage.getAmount() <= 0f
                        || target.equals(attacker) || !TypedDamageBonuses.attackerAllowed(store, attacker)) {
                    return;
                }
                if (!later) {
                    note.start(damage.getSource(), target, nextOnHit);
                    if (next != WeakSpotWindows.NO_EFFECT) {
                        spend(commandBuffer, attacker, next);
                    }
                }
                if (!ways.mayPay() && !bound) {
                    return;
                }
                if (bound) {
                    // A bound grant that is off may still count on this hit (R945): read once the hit is known to land.
                    ways = ways.withHitTerms(store, attacker, damage);
                    if (!ways.mayPay()) {
                        return;
                    }
                }
                double base = ways.base() + WeakSpots.sourcePoints(store, attacker, damage, stats);
                WeakSpotSettingsAsset settings = WeakSpotSettingsConfig.getInstance().settings();
                // Vanilla's own headshot or backstab branch is a weak spot (when that way counts here) and, either
                // way, the bonus it already paid counts against ours: one weak-spot bonus a hit, the larger of the two.
                boolean vanillaHead = vanilla != null && vanilla.head() && settings.headEnabled();
                boolean vanillaBack = vanilla != null && vanilla.backstab() && settings.backstabEnabled();
                // The ways are read once a hit, by its first damage that gets this far; its later causes reuse them.
                if (!note.decided) {
                    int[] window = {WeakSpotWindows.NO_EFFECT};
                    note.found = waysOf(store, damage, target, attacker, settings, ways,
                            vanillaHead || vanillaBack || nextOnHit, window);
                    note.window = window[0];
                    note.decided = true;
                }
                int found = note.found;
                if (vanillaHead) {
                    found |= HEAD;
                }
                if (vanillaBack) {
                    found |= BACK;
                }
                if (nextOnHit) {
                    found |= NEXT;
                }
                if (found == 0) {
                    return;
                }
                double points = base + ((found & HEAD) != 0 ? ways.head() : 0.0)
                        + ((found & BACK) != 0 ? ways.back() : 0.0) + ((found & WINDOW) != 0 ? ways.staggered() : 0.0);
                if (points <= 0.0) {
                    return;
                }
                // A window a paid hit spends (ZigWeakSpot Once) comes off with the hit it paid, once for all its causes.
                if ((found & WINDOW) != 0 && !note.windowSpent && WeakSpotWindows.spentByHit(note.window)) {
                    spend(commandBuffer, target, note.window);
                    note.windowSpent = true;
                }
                double ours = WeakSpots.bonusFraction(points, WeakSpots.ceilingPercent(stats));
                double factor = WeakSpots.factorOver(ours, paid);
                if (factor > 1.0) {
                    SentOnHits.multiply(damage, factor);
                }
                damage.putMetaObject(WeakSpots.hitKey(), (float) Math.max(0.0, ours - paid));
                whole = WeakSpots.wholeFactor(ours, paid);
                if (settings.textEnabled()) {
                    HitWords.show(store, attacker, target, TEXT_KEY, settings.textColor(), TEXT_ANGLE);
                }
            } finally {
                NativeOutgoing.scaleHit(damage, whole);
            }
        } catch (Throwable t) {
            SafeLog.warn("[weakspot] the weak-spot step failed: " + t.getMessage());
        }
    }

    /** The hit is a weak spot through a window effect on the target. */
    static final int WINDOW = 1;

    /** The hit is a weak spot from behind. */
    static final int BACK = 2;

    /** The hit is a weak spot on the head. */
    static final int HEAD = 4;

    /** The hit is a weak spot on a target low enough for the attacker's {@code WeakSpot_FoeLow}. */
    static final int LOW = 8;

    /** The hit is a weak spot through the attacker's next-hit effect ({@code ZigWeakSpot_Next}). */
    static final int NEXT = 16;

    /**
     * What the hit last decided on this thread left for its later causes: its source object and target (the key, as
     * {@link VanillaWeakSpots#laterDamageOf} reads it), whether it carried the attacker's next-hit effect (spent by its
     * first landing damage), the ways found once read ({@code decided}), and the once window among them, spent by the
     * first of its damages that pays. The engine runs a hit's damages one after the other on the world thread.
     */
    private static final class HitNote {
        @Nullable Damage.Source source;
        @Nullable Ref<EntityStore> target;
        boolean next;
        boolean decided;
        int found;
        int window = WeakSpotWindows.NO_EFFECT;
        boolean windowSpent;

        /** A new hit lands: forget the last one. */
        void start(@Nullable Damage.Source hitSource, @Nonnull Ref<EntityStore> hitTarget, boolean hitNext) {
            source = hitSource;
            target = hitTarget;
            next = hitNext;
            decided = false;
            found = 0;
            window = WeakSpotWindows.NO_EFFECT;
            windowSpent = false;
        }
    }

    private static final ThreadLocal<HitNote> NOTE = ThreadLocal.withInitial(HitNote::new);

    /** Take the effect at {@code index} off {@code ref}: a spent next-hit effect or once window. Never throws. */
    private static void spend(@Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Ref<EntityStore> ref,
            int index) {
        if (index < 0) {
            return;
        }
        try {
            EffectControllerComponent ctrl =
                    commandBuffer.getComponent(ref, EffectControllerComponent.getComponentType());
            if (ctrl != null) {
                ctrl.removeEffect(ref, index, commandBuffer);
            }
        } catch (Throwable t) {
            SafeLog.fine("[weakspot] spending a weak-spot effect failed: " + t.getMessage());
        }
    }

    /** The attacker's weak-spot stats for one hit, read once. */
    record Ways(double base, double head, double back, double staggered, double foeLow, boolean sourcesMayPay) {

        static Ways of(@Nonnull EntityStatMap stats) {
            return new Ways(WeakSpots.damagePoints(stats), WeakSpots.pointsOf(stats, WeakSpots.HEAD_STAT),
                    WeakSpots.pointsOf(stats, WeakSpots.BACK_STAT), WeakSpots.pointsOf(stats, WeakSpots.STAGGERED_STAT),
                    WeakSpots.pointsOf(stats, WeakSpots.FOE_LOW_STAT), WeakSpots.anySource(stats));
        }

        /** These stats with {@code points} off the bonus every way pays, never below 0; itself for none. */
        @Nonnull
        Ways lessBase(double points) {
            return points <= 0.0 ? this
                    : new Ways(Math.max(0.0, base - points), head, back, staggered, foeLow, sourcesMayPay);
        }

        /** Does a way of its own pay more on top (a head, back or window stat raised)? */
        boolean anyWay() {
            return head > 0.0 || back > 0.0 || staggered > 0.0;
        }

        /** Could a weak spot pay anything: the bonus, a way of its own or a source raised? */
        boolean mayPay() {
            return base > 0.0 || anyWay() || sourcesMayPay;
        }

        /**
         * These stats on this hit: each with the attacker's bound grants on it that are off but hold on the hit
         * ({@link BoundGrants#hitPoints}, R945).
         */
        @Nonnull
        Ways withHitTerms(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> attacker,
                @Nonnull Damage damage) {
            return new Ways(base + BoundGrants.hitPoints(accessor, attacker, WeakSpots.DAMAGE_STAT, damage),
                    head + BoundGrants.hitPoints(accessor, attacker, WeakSpots.HEAD_STAT, damage),
                    back + BoundGrants.hitPoints(accessor, attacker, WeakSpots.BACK_STAT, damage),
                    staggered + BoundGrants.hitPoints(accessor, attacker, WeakSpots.STAGGERED_STAT, damage),
                    foeLow + BoundGrants.hitPoints(accessor, attacker, WeakSpots.FOE_LOW_STAT, damage),
                    sourcesMayPay);
        }
    }

    /**
     * The ways the hit is a weak spot, as a mask of {@link #WINDOW}, {@link #BACK}, {@link #HEAD} and {@link #LOW},
     * cheapest first: once the hit is a weak spot (or {@code alreadyWeak}, vanilla's own branch), only a way that pays
     * more of its own is asked.
     */
    private static int waysOf(@Nonnull Store<EntityStore> store, @Nonnull Damage damage,
            @Nonnull Ref<EntityStore> target, @Nonnull Ref<EntityStore> attacker,
            @Nonnull WeakSpotSettingsAsset settings, @Nonnull Ways ways, boolean alreadyWeak, @Nonnull int[] window) {
        int found = 0;
        boolean weak = alreadyWeak;
        if (!weak || ways.staggered() > 0.0) {
            window[0] = WeakSpotWindows.windowOn(store, target, attacker);
            if (window[0] != WeakSpotWindows.NO_EFFECT) {
                found |= WINDOW;
                weak = true;
            }
        }
        TransformComponent targetAt = store.getComponent(target, TransformComponent.getComponentType());
        if ((!weak || ways.back() > 0.0) && targetAt != null && settings.backstabEnabled()
                && settings.backstabArc() > 0.0) {
            TransformComponent attackerAt = store.getComponent(attacker, TransformComponent.getComponentType());
            if (attackerAt != null && behind(attackerAt.getPosition().x, attackerAt.getPosition().z,
                    targetAt.getPosition().x, targetAt.getPosition().z, targetAt.getRotation().yaw(),
                    settings.backstabArc())) {
                found |= BACK;
                weak = true;
            }
        }
        // The unaware way: an attacker wearing a ZigWeakSpot_Unaware effect strikes a creature busy with someone else
        // (or with no one) as from behind, whatever side they strike it from.
        if ((found & BACK) == 0 && (!weak || ways.back() > 0.0) && settings.backstabEnabled()
                && WeakSpotWindows.unawareOn(store, attacker) && Nearby.unaware(store, target, attacker)) {
            found |= BACK;
            weak = true;
        }
        if ((!weak || ways.head() > 0.0) && targetAt != null && settings.headEnabled()
                && inHead(store, damage, target, targetAt, settings.headMargin())) {
            found |= HEAD;
            weak = true;
        }
        if (!weak && ways.foeLow() > 0.0 && lowEnough(store, target, ways.foeLow())) {
            found |= LOW;
        }
        return found;
    }

    /** Is the target at or under {@code percent} of its health? */
    private static boolean lowEnough(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> target,
            double percent) {
        EntityStatMap targetStats = store.getComponent(target, EntityStatMap.getComponentType());
        EntityStatValue health = targetStats == null ? null : targetStats.get(DefaultEntityStatTypes.getHealth());
        return health != null && health.getMax() > 0f
                && health.get() * 100.0 / health.getMax() <= Math.min(100.0, percent);
    }

    /** The hit's location inside one of the target's {@code Head} detail boxes, grown by {@code margin}. */
    private static boolean inHead(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Damage damage,
            @Nonnull Ref<EntityStore> target, @Nonnull TransformComponent targetAt, double margin) {
        Vector4d hit = damage.getIfPresentMetaObject(Damage.HIT_LOCATION);
        if (hit == null) {
            return false;
        }
        BoundingBox bounds = accessor.getComponent(target, BoundingBox.getComponentType());
        Map<String, DetailBox[]> details = bounds == null ? null : bounds.getDetailBoxes();
        if (details == null || details.isEmpty()) {
            return false;
        }
        Vector3d at = targetAt.getPosition();
        float yaw = targetAt.getRotation().yaw();
        for (Map.Entry<String, DetailBox[]> entry : details.entrySet()) {
            if (entry.getKey() == null || !entry.getKey().equalsIgnoreCase(VanillaWeakSpots.HEAD) || entry.getValue() == null) {
                continue;
            }
            for (DetailBox box : entry.getValue()) {
                if (box == null || box.getBox() == null) {
                    continue;
                }
                // Placed as the engine's own projectile test places it: the offset turned with the body, the box
                // itself axis-aligned (EntityRefCollisionProvider.isColliding).
                Vector3d center = new Vector3d(box.getOffset()).rotateY(yaw).add(at);
                Box shape = box.getBox();
                if (inside(hit.x, hit.y, hit.z, center.x + shape.min.x, center.y + shape.min.y, center.z + shape.min.z,
                        center.x + shape.max.x, center.y + shape.max.y, center.z + shape.max.z, margin)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Is an attacker at ({@code ax}, {@code az}) behind a target at ({@code tx}, {@code tz}) facing {@code yaw}
     * (radians), within an arc of {@code arcDegrees} centred on straight behind? The game's own dagger backstab
     * test (DamageEntityInteraction's {@code AngledDamage}: the angle from the target to the attacker, against the
     * target's body yaw, 180 degrees being behind). Pure.
     */
    static boolean behind(double ax, double az, double tx, double tz, double yaw, double arcDegrees) {
        if (!(arcDegrees > 0.0)) {
            return false;
        }
        double between = Math.atan2(ax - tx, az - tz);
        double relative = between + Math.PI - yaw;
        double turn = Math.PI * 2.0;
        double diff = Math.PI - relative + Math.PI;
        diff = diff - turn * Math.floor(diff / turn) - Math.PI;
        return Math.abs(diff) < Math.toRadians(Math.min(360.0, arcDegrees) / 2.0);
    }

    /** Is a point inside a box grown by {@code margin} on every side? Pure. */
    static boolean inside(double x, double y, double z, double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ, double margin) {
        double m = Math.max(0.0, margin);
        return x >= minX - m && x <= maxX + m && y >= minY - m && y <= maxY + m && z >= minZ - m && z <= maxZ + m;
    }
}
