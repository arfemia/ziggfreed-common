package com.ziggfreed.common.stats.condition;

import java.time.Instant;
import java.util.function.Predicate;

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
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.health.HealthUtil;

/**
 * An act condition ({@link ActCondition}) that holds only on a heal its holder gives ({@link HealAct}), read at zc-core's
 * one healing applier, and never as the holder stands, whatever its {@code Inverse} says. Registered into the engine's
 * entity condition map as {@value #TYPE_NAME}. A grant of {@code HealingPower} bound {@code While} it raises only the
 * heals it names, so a heal-on-allies, heal-on-self or heal-the-hurt bonus is the shared stat bound to the heal, never a
 * stat of its own. {@code Inverse} turns the heal's answer around: a heal it does not name.
 *
 * <pre>{@code
 * { "Kind": "Stat", "Stat": "HealingPower", "Add": 10,
 *   "While": [ { "Id": "ZigOnHeal", "OnSelf": false, "Target": [ { "Id": "IsPlayer" } ] } ] }
 * { "Kind": "Stat", "Stat": "HealingPower", "Add": 8,
 *   "While": [ { "Id": "ZigOnHeal", "Target": [ { "Id": "ZigStatPercent", "Stat": "Health", "Below": 50 } ] } ] }
 * }</pre>
 */
public final class ZigOnHealCondition extends Condition implements ActCondition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigOnHeal";

    @Nullable
    private Condition[] target;

    @Nullable
    private Boolean onSelf;

    @Nullable
    private ActShare shared;

    private static final class Holder {
        static final BuilderCodec<ZigOnHealCondition> CODEC = BuilderCodec.builder(
                        ZigOnHealCondition.class, ZigOnHealCondition::new, Condition.BASE_CODEC)
                .documentation("Holds only on a heal its holder gives that meets every knob, never as the holder "
                        + "stands: a HealingPower grant bound While it raises those heals alone. Inverse: a heal it "
                        + "does not name.")
                .append(new KeyedCodec<>("Target", new ArrayCodec<>(Condition.CODEC, Condition[]::new), false),
                        (c, v) -> c.target = v, c -> c.target)
                .documentation("Entity conditions every one of which must hold on the one healed (IsPlayer, "
                        + "ZigStatPercent, ZigEffectFamily). Anyone when unauthored.")
                .add()
                .append(new KeyedCodec<>("OnSelf", Codec.BOOLEAN, false), (c, v) -> c.onSelf = v, c -> c.onSelf)
                .documentation("True: only a heal the holder gives itself. False: only one it gives someone else. "
                        + "Either when unauthored.")
                .add()
                .append(new KeyedCodec<>("Shared", ActShare.CODEC, false), (c, v) -> c.shared = v, c -> c.shared)
                .documentation("Grants naming the same Shared Id pay at most its Max together on one heal. None when "
                        + "unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigOnHealCondition> codec() {
        return Holder.CODEC;
    }

    /**
     * Make the engine's entity conditions know this kind when nothing has registered it yet (a unit-test JVM, which
     * never runs setup); on a server the library's setup registered it first, so this does nothing. Idempotent.
     */
    public static void ensureKnown() {
        if (Condition.CODEC.getCodecFor(TYPE_NAME) == null) {
            Condition.CODEC.register(TYPE_NAME, ZigOnHealCondition.class, codec());
        }
    }

    /** Outside a heal it never holds, its {@code Inverse} included. */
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

    @Nonnull
    @Override
    public String actKind() {
        return HEAL;
    }

    @Override
    public boolean holdsOnAct(@Nullable ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> holder,
            @Nonnull Act act, @Nonnull Instant now) {
        if (!(act instanceof HealAct heal)) {
            return false;
        }
        Ref<EntityStore> healed = heal.target();
        return inverse != matches(heal.onSelf(), conditions -> accessor != null && healed != null && healed.isValid()
                && Nearby.allHold(accessor, healed, conditions, now));
    }

    /**
     * Does a heal meet every knob, before {@code Inverse}: given whether it is the holder's own and how its target
     * answers a condition list ({@code targetMeets}, asked only when {@code Target} is written)? Pure.
     */
    boolean matches(boolean healOnSelf, @Nonnull Predicate<Condition[]> targetMeets) {
        if (onSelf != null && onSelf != healOnSelf) {
            return false;
        }
        Condition[] targets = targets();
        return targets.length == 0 || targetMeets.test(targets);
    }

    /** The healing applier reads one stat for a heal's giver. */
    @Override
    public boolean readsStat(@Nonnull String statId) {
        return HealthUtil.HEALING_POWER_STAT.equalsIgnoreCase(statId.trim());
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
        Message words;
        if (targets.length > 0) {
            words = ActWords.line("heal.to", ActWords.targetWords(targets));
            if (onSelf != null) {
                words = ActWords.joined(words, ActWords.line(onSelf ? "heal.self.only" : "heal.others.only"));
            }
        } else if (onSelf == null) {
            words = ActWords.line("heal");
        } else {
            words = ActWords.line(onSelf ? "heal.self" : "heal.others");
        }
        return inverse ? ActWords.not(words) : words;
    }

    /** The target conditions, never null. */
    @Nonnull
    Condition[] targets() {
        return target == null ? new Condition[0] : target;
    }

    /** A heal condition with these knobs (a test, a consumer's own default). */
    @Nonnull
    public static ZigOnHealCondition of(@Nullable Boolean onSelf, @Nullable Condition[] target,
            @Nullable ActShare shared) {
        ZigOnHealCondition condition = new ZigOnHealCondition();
        condition.onSelf = onSelf;
        condition.target = target == null ? null : target.clone();
        condition.shared = shared;
        return condition;
    }
}
