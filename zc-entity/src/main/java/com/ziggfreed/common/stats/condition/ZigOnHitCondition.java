package com.ziggfreed.common.stats.condition;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.i18n.LangCatalog;
import com.ziggfreed.common.stats.damage.TypedDamageBonuses;
import com.ziggfreed.common.util.Internal;

/**
 * An act condition that holds only on a hit its holder deals that is of the kind it names, and never outside a hit,
 * whatever its {@code Inverse} says: the hit's target meets every {@code Target} condition (a foe family, a burning or
 * held foe, one under half health), the hit meets its {@code Hit} group (the one a conditional stat's file and a proc
 * read: a projectile, the first on its target, from far enough away, a damage class, a crit, a weak spot) and its
 * cause is one of its {@code Types}. Registered into the engine's entity condition map as {@value #TYPE_NAME}. It is
 * hit-aware ({@link HitAwareCondition}), so a grant bound {@code While} it never sits on its stat: the bound hit term
 * pays the grant on each hit it names where its other conditions hold, at every per-hit reader of that stat (the
 * damage step's route term, the crit, weak-spot and lifesteal steps, the true multiplier, the procs). So "more damage
 * against Undead" is the shared {@code DamageBonus} bound to the hit, never a stat type of its own (R757). A hit's
 * target is the entity the damage lands on, noted on the damage as it enters the damage pipeline
 * ({@link HitReads#targetOf}); a damage-over-time tick's is the one wearing the effect, a projectile's the one it
 * strikes. It never holds on a hit its holder deals itself. {@code Inverse} turns the hit's answer around: a hit it
 * does not name (still never a hit on oneself).
 *
 * <pre>{@code
 * { "Kind": "Stat", "Stat": "DamageBonus", "Add": 5,
 *   "While": [ { "Id": "ZigOnHit", "Target": [ { "Id": "ZigFoeFamily", "Groups": [ "Zig_Foe_Undead" ] } ],
 *                "Shared": { "Id": "Foe_Undead", "Max": 50 } } ] }
 * { "Kind": "Stat", "Stat": "CritChance", "Add": 5,
 *   "While": [ { "Id": "ZigOnHit", "Target": [ { "Id": "ZigEffectFamily", "Family": "Hindered" } ] } ] }
 * { "Kind": "Stat", "Stat": "DamageBonus", "Add": 8, "While": [ { "Id": "ZigOnHit", "Hit": { "MinDistance": 8 } } ] }
 * }</pre>
 *
 * <p>Cost: asked only by a per-hit reader of the grant's stat, of a grant that is off (it always is); its reads are
 * the cause's line (one asset read and an inheritance walk per type written), the hit group's reads (as a conditional
 * stat's), and each target condition (a foe family is two hash reads).
 */
@Internal
public final class ZigOnHitCondition extends Condition implements HitAwareCondition, ActCondition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigOnHit";

    @Nullable
    private Condition[] target;

    @Nullable
    private ConditionalStatAsset.Hit hit;

    @Nullable
    private String[] types;

    @Nullable
    private ActShare shared;

    /** {@link #types} trimmed, blanks dropped, on the first read. */
    @Nullable
    private volatile List<String> askedTypes;

    private static final class Holder {
        static final BuilderCodec<ZigOnHitCondition> CODEC = BuilderCodec.builder(
                        ZigOnHitCondition.class, ZigOnHitCondition::new, Condition.BASE_CODEC)
                .documentation("Holds only on a hit its holder deals that meets every knob, never outside a hit: a "
                        + "grant bound While it counts hit by hit and never sits on its stat. Never on a hit its "
                        + "holder deals itself. Inverse: a hit it does not name.")
                .append(new KeyedCodec<>("Target", new ArrayCodec<>(Condition.CODEC, Condition[]::new), false),
                        (c, v) -> c.target = v, c -> c.target)
                .documentation("Entity conditions every one of which must hold on the hit's target (ZigFoeFamily, "
                        + "ZigEffectFamily, ZigStatPercent, ZigBossOrElite). Any target when unauthored.")
                .add()
                .append(new KeyedCodec<>("Hit", ConditionalStatAsset.Hit.CODEC, false), (c, v) -> c.hit = v,
                        c -> c.hit)
                .documentation("What the hit itself must be, the Hit group a conditional stat's file reads: the first "
                        + "on its target, from far enough away, of a damage class, a projectile, a crit. A crit and a "
                        + "weak spot are decided after the damage bonuses, so on a DamageBonus grant they never hold: "
                        + "ask them of a lifesteal, CritDamage, DamageDealt or a proc. Any hit when unauthored.")
                .add()
                .append(new KeyedCodec<>("Types", Codec.STRING_ARRAY, false), (c, v) -> c.types = v, c -> c.types)
                .documentation("Damage types (DamageCause ids; a type covers the causes filed under it), any of which "
                        + "counts, or \"*\" for every hit. Every hit when unauthored.")
                .add()
                .append(new KeyedCodec<>("Shared", ActShare.CODEC, false), (c, v) -> c.shared = v, c -> c.shared)
                .documentation("Grants naming the same Shared Id pay at most its Max together on one hit (a foe "
                        + "family's bonus many trees raise, held to +50%). None when unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigOnHitCondition> codec() {
        return Holder.CODEC;
    }

    /**
     * Make the engine's entity conditions know this kind when nothing has registered it yet (a unit-test JVM, which
     * never runs setup); on a server the library's setup registered it first, so this does nothing. Idempotent.
     */
    public static void ensureKnown() {
        if (Condition.CODEC.getCodecFor(TYPE_NAME) == null) {
            Condition.CODEC.register(TYPE_NAME, ZigOnHitCondition.class, codec());
        }
    }

    /** What one hit answers, as the condition asks it: a seam a test fills with a fixture hit. */
    interface HitView {
        /** Is the hit on its own dealer? */
        boolean onOwnDealer();

        /** Is the hit's cause one of {@code types} or filed under one? */
        boolean ofType(@Nonnull List<String> types);

        /** Does the hit meet {@code group}? */
        boolean meets(@Nonnull ConditionalStatAsset.Hit group);

        /** Does every one of {@code conditions} hold on the hit's target (none known: no)? */
        boolean targetMeets(@Nonnull Condition[] conditions);
    }

    /** Outside a hit it never holds, its {@code Inverse} included. */
    @Override
    public boolean eval(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        return false;
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        return false;
    }

    @Override
    public boolean evalOnHit(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> attacker,
            @Nonnull Damage damage, @Nonnull Instant now) {
        return answer(new LiveHit(accessor, attacker, HitReads.targetOf(damage), damage, now));
    }

    /** The whole answer on one hit: never on the dealer's own hit, else the match with {@code Inverse} applied. */
    boolean answer(@Nonnull HitView view) {
        if (view.onOwnDealer()) {
            return false;
        }
        return inverse != matches(view);
    }

    /** Does the hit meet every knob, before {@code Inverse}? The cheapest read first. Pure over the view. */
    boolean matches(@Nonnull HitView view) {
        List<String> asked = types();
        if (!asked.isEmpty() && !view.ofType(asked)) {
            return false;
        }
        if (hit != null && !hit.isEmpty() && !view.meets(hit)) {
            return false;
        }
        Condition[] targets = targets();
        return targets.length == 0 || view.targetMeets(targets);
    }

    @Nonnull
    @Override
    public String actKind() {
        return HIT;
    }

    /** A hit is read through the bound hit term ({@link #evalOnHit}), never as another act. */
    @Override
    public boolean holdsOnAct(@Nullable ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> holder,
            @Nonnull Act act, @Nonnull Instant now) {
        return false;
    }

    @Nullable
    @Override
    public ActShare share() {
        return shared;
    }

    @Nonnull
    @Override
    public Message words() {
        Condition[] targets = targets();
        Message words = targets.length > 0 ? ActWords.line("hit.against", ActWords.targetWords(targets))
                : ActWords.line("hit");
        List<String> asked = types();
        if (!asked.isEmpty() && !asked.contains(ConditionalStatAsset.EVERY_TYPE)) {
            List<Message> names = new ArrayList<>();
            boolean unnamed = false;
            for (String type : asked) {
                String key = "type." + type.toLowerCase(Locale.ROOT);
                if (LangCatalog.has(ActWords.PREFIX + key)) {
                    names.add(ActWords.line(key));
                } else {
                    unnamed = true;
                }
            }
            if (unnamed) {
                // Types nobody named, said once and last, never by their ids.
                names.add(ActWords.line("type.other"));
            }
            words = ActWords.joined(words, ActWords.line("hit.types", ActWords.either(names)));
        }
        for (Message leaf : hitWords(hit)) {
            words = ActWords.joined(words, leaf);
        }
        return inverse ? ActWords.not(words) : words;
    }

    /** One phrase for each leaf of {@code group} that is written, in its schema's order. */
    @Nonnull
    static List<Message> hitWords(@Nullable ConditionalStatAsset.Hit group) {
        List<Message> out = new ArrayList<>();
        if (group == null || group.isEmpty()) {
            return out;
        }
        flag(out, group.firstHit(), "hit.first");
        flag(out, group.notTargeted(), "hit.unaware");
        if (group.minDistance() != null) {
            out.add(ActWords.line("hit.distance.min", group.minDistance()));
        }
        if (group.maxDistance() != null) {
            out.add(ActWords.line("hit.distance.max", group.maxDistance()));
        }
        if (group.minHeightAbove() != null) {
            out.add(ActWords.line("hit.above", group.minHeightAbove()));
        }
        if (!group.classes().isEmpty()) {
            List<Message> names = new ArrayList<>();
            for (String damageClass : group.classes()) {
                names.add(ActWords.line("hit.class." + damageClass));
            }
            out.add(ActWords.line("hit.classes", ActWords.either(names)));
        }
        flag(out, group.projectile(), "hit.projectile");
        flag(out, group.overTime(), "hit.over_time");
        flag(out, group.headshot(), "hit.headshot");
        flag(out, group.weakSpot(), "hit.weak_spot");
        flag(out, group.laterTarget(), "hit.later");
        flag(out, group.basic(), "hit.basic");
        flag(out, group.crit(), "hit.crit");
        return out;
    }

    private static void flag(@Nonnull List<Message> out, @Nullable Boolean value, @Nonnull String key) {
        if (value != null) {
            out.add(ActWords.line(value ? key : key + ".not"));
        }
    }

    @Override
    public void audit(@Nullable String statId, @Nonnull List<ActConditions.Problem> out) {
        if (hit != null && Boolean.TRUE.equals(hit.onSelf())) {
            out.add(new ActConditions.Problem(ActConditions.ACT_NEVER_HOLDS, "its Hit asks OnSelf true, but a hit its "
                    + "holder deals itself never counts, so it never holds"));
        }
        if (hit != null && (Boolean.TRUE.equals(hit.crit()) || Boolean.TRUE.equals(hit.weakSpot())) && statId != null
                && statId.trim().regionMatches(true, 0, TypedDamageBonuses.EVERY_TYPE_STAT_ID, 0,
                        TypedDamageBonuses.EVERY_TYPE_STAT_ID.length())) {
            out.add(new ActConditions.Problem(ActConditions.ACT_NEVER_HOLDS, "its Hit asks a crit or a weak spot, but "
                    + "the damage step reads '" + statId.trim() + "' before the weak-spot and crit steps decide them, "
                    + "so it never holds there (ask it of a lifesteal, CritDamage, DamageDealt or a proc)"));
        }
        for (String type : types()) {
            if (ConditionalStatAsset.EVERY_TYPE.equals(type)) {
                continue;
            }
            boolean known;
            try {
                known = DamageCause.getAssetMap().getAsset(type) != null;
            } catch (Throwable t) {
                known = true;
            }
            if (!known) {
                out.add(new ActConditions.Problem(ActConditions.ACT_UNKNOWN_DAMAGE_TYPE, "it names the damage type '"
                        + type + "', which this server does not have, so no hit is of it"));
            }
        }
    }

    /** The types as written, trimmed, blanks dropped. */
    @Nonnull
    List<String> types() {
        List<String> cached = askedTypes;
        if (cached != null) {
            return cached;
        }
        List<String> out = new ArrayList<>();
        if (types != null) {
            for (String type : types) {
                if (type != null && !type.isBlank()) {
                    out.add(type.trim());
                }
            }
        }
        askedTypes = List.copyOf(out);
        return askedTypes;
    }

    /** The target conditions, never null. */
    @Nonnull
    Condition[] targets() {
        return target == null ? new Condition[0] : target;
    }

    /** A hit condition with these knobs (a test, a consumer's own default). */
    @Nonnull
    public static ZigOnHitCondition of(@Nullable Condition[] target, @Nullable ConditionalStatAsset.Hit hit,
            @Nullable String[] types, @Nullable ActShare shared) {
        ZigOnHitCondition condition = new ZigOnHitCondition();
        condition.target = target == null ? null : target.clone();
        condition.hit = hit;
        condition.types = types == null ? null : types.clone();
        condition.shared = shared;
        return condition;
    }

    /** The live hit: the engine's reads of one damage, its target as the pipeline noted it. */
    private record LiveHit(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> attacker,
            @Nullable Ref<EntityStore> target, @Nonnull Damage damage, @Nonnull Instant now) implements HitView {

        @Override
        public boolean onOwnDealer() {
            return target != null && Nearby.same(attacker, target);
        }

        @Override
        public boolean ofType(@Nonnull List<String> types) {
            try {
                DamageCause cause = DamageCause.getAssetMap().getAsset(damage.getDamageCauseIndex());
                return ConditionalStats.typeMatches(types, cause == null ? null : cause.getId());
            } catch (Throwable t) {
                return false;
            }
        }

        @Override
        public boolean meets(@Nonnull ConditionalStatAsset.Hit group) {
            return HitReads.meets(accessor, attacker, target, damage, group);
        }

        @Override
        public boolean targetMeets(@Nonnull Condition[] conditions) {
            return target != null && target.isValid() && Nearby.allHold(accessor, target, conditions, now);
        }
    }
}
