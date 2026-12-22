package com.ziggfreed.common.factor;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.util.Internal;

/**
 * Which parts of a moment something is about: the one it happened to, a killing blow, an item, a block. One group
 * said from both ends, so a load check can hold them together with no list of factors or kinds in code:
 * <ul>
 *   <li>a {@code Factors} file's {@code ReadsMoment} says which parts the factor can answer from (any ONE it names is
 *       enough), so a reading that means nothing away from a kill says so itself;</li>
 *   <li>an {@code ObjectiveKinds} file's {@code Carries}, or the Java registration it refines, says which parts that
 *       kind's moments hand a reading (the leaves the producer's payload lays on the {@link FactorContext}).</li>
 * </ul>
 *
 * <pre>{@code
 * "ReadsMoment": { "Kill": true }            // a factor that asks about the blow that killed
 * "Carries": { "Target": true, "Kill": true }  // a kind whose moments are kills
 * }</pre>
 *
 * <p>The four are independent, and {@code Kill} never implies {@code Target}: a kind that hands over the slain writes
 * both. An unwritten part is false once nothing beneath it says otherwise ({@link #over}).
 */
@Internal
public final class MomentParts {

    /** Says nothing about any part. */
    public static final MomentParts NONE = new MomentParts();

    public static final BuilderCodec<MomentParts> CODEC =
            BuilderCodec.builder(MomentParts.class, MomentParts::new)
                    .documentation("Parts of a moment: who it happened to, a killing blow, an item, a block.")
                    .appendInherited(new KeyedCodec<>("Target", Codec.BOOLEAN, false),
                            (o, v) -> o.target = v, o -> o.target, (o, p) -> o.target = p.target)
                    .metadata(EditorSchema.defaultValue(false))
                    .documentation("The entity the moment happened to: the creature killed, hit or cared for.").add()
                    .appendInherited(new KeyedCodec<>("Kill", Codec.BOOLEAN, false),
                            (o, v) -> o.kill = v, o -> o.kill, (o, p) -> o.kill = p.kill)
                    .metadata(EditorSchema.defaultValue(false))
                    .documentation("A killing blow: the entity the moment happened to has just died, and the game "
                            + "still knows the hit that killed it.").add()
                    .appendInherited(new KeyedCodec<>("Item", Codec.BOOLEAN, false),
                            (o, v) -> o.item = v, o -> o.item, (o, p) -> o.item = p.item)
                    .metadata(EditorSchema.defaultValue(false))
                    .documentation("The item the moment is about, such as the stack picked up.").add()
                    .appendInherited(new KeyedCodec<>("Block", Codec.BOOLEAN, false),
                            (o, v) -> o.block = v, o -> o.block, (o, p) -> o.block = p.block)
                    .metadata(EditorSchema.defaultValue(false))
                    .documentation("The place of the block the moment is about, such as the block broken.").add()
                    .build();

    @Nullable private Boolean target;
    @Nullable private Boolean kill;
    @Nullable private Boolean item;
    @Nullable private Boolean block;

    public MomentParts() {
    }

    /** Java-side factory; states every part. */
    @Nonnull
    public static MomentParts of(boolean target, boolean kill, boolean item, boolean block) {
        MomentParts parts = new MomentParts();
        parts.target = target;
        parts.kill = kill;
        parts.item = item;
        parts.block = block;
        return parts;
    }

    public boolean target() {
        return Boolean.TRUE.equals(target);
    }

    public boolean kill() {
        return Boolean.TRUE.equals(kill);
    }

    public boolean item() {
        return Boolean.TRUE.equals(item);
    }

    public boolean block() {
        return Boolean.TRUE.equals(block);
    }

    /** Does this name any part at all? */
    public boolean isEmpty() {
        return !target() && !kill() && !item() && !block();
    }

    /** Is any one part this names among {@code carried}? False when this names none. */
    public boolean anyIn(@Nonnull MomentParts carried) {
        return (target() && carried.target()) || (kill() && carried.kill()) || (item() && carried.item())
                || (block() && carried.block());
    }

    /** This laid over {@code beneath}, part by part: a part this does not write keeps what {@code beneath} says. */
    @Nonnull
    public MomentParts over(@Nonnull MomentParts beneath) {
        return of(target != null ? target : beneath.target(), kill != null ? kill : beneath.kill(),
                item != null ? item : beneath.item(), block != null ? block : beneath.block());
    }

    /** The parts named, as a file writes them ({@code "Kill or Item"}), for a load message; blank when none. */
    @Nonnull
    public String words() {
        List<String> named = new ArrayList<>();
        if (target()) {
            named.add("Target");
        }
        if (kill()) {
            named.add("Kill");
        }
        if (item()) {
            named.add("Item");
        }
        if (block()) {
            named.add("Block");
        }
        return String.join(" or ", named);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof MomentParts that && target() == that.target() && kill() == that.kill()
                && item() == that.item() && block() == that.block();
    }

    @Override
    public int hashCode() {
        return Objects.hash(target(), kill(), item(), block());
    }

    @Override
    public String toString() {
        return "MomentParts[" + words() + "]";
    }
}
