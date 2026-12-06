package com.ziggfreed.common.world.growth;

import java.util.Arrays;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;

/**
 * What the growth pieces remember about one block, kept on its chunk section ({@link GrowthMarks}) and saved with the
 * chunk:
 *
 * <ul>
 *   <li>{@code GrownBy} and {@code Block} - the player whose sapling this log grew from, and the log it was written
 *       for: the record holds only while the cell still holds that block, so a log a player sets in the cell later
 *       never reads as grown.</li>
 *   <li>{@code Spent} - the memory keys a growth jump ({@code ZigGrow} with {@code OncePerBlock}) has spent on this
 *       block; a player's placement into the cell forgets them, so a new sapling starts fresh.</li>
 *   <li>{@code PickedBy} and {@code PickedAt} - the last player who picked this wild plant and when (wall-clock
 *       milliseconds), so its regrowth runs sooner for them; forgotten once it is ready again.</li>
 * </ul>
 */
public final class GrowthMark {

    @Nullable protected String grownBy;
    @Nullable protected String block;
    @Nullable protected String[] spent;
    @Nullable protected String pickedBy;
    @Nullable protected Long pickedAt;

    public static final BuilderCodec<GrowthMark> CODEC = BuilderCodec.builder(GrowthMark.class, GrowthMark::new)
            .append(new KeyedCodec<>("GrownBy", Codec.STRING, false), (r, v) -> r.grownBy = v, r -> r.grownBy)
            .documentation("Uuid string of the player whose sapling this log grew from.").add()
            .append(new KeyedCodec<>("Block", Codec.STRING, false), (r, v) -> r.block = v, r -> r.block)
            .documentation("The block GrownBy was written for; GrownBy holds only while the cell holds it.").add()
            .append(new KeyedCodec<>("Spent", new ArrayCodec<>(Codec.STRING, String[]::new), false),
                    (r, v) -> r.spent = v, r -> r.spent)
            .documentation("Memory keys a once-per-block growth jump has spent on this block.").add()
            .append(new KeyedCodec<>("PickedBy", Codec.STRING, false), (r, v) -> r.pickedBy = v, r -> r.pickedBy)
            .documentation("Uuid string of the last player who picked this wild plant.").add()
            .append(new KeyedCodec<>("PickedAt", Codec.LONG, false), (r, v) -> r.pickedAt = v, r -> r.pickedAt)
            .documentation("When that pick was, in wall-clock milliseconds since the epoch.").add()
            .build();

    public GrowthMark() {
    }

    /** Whether nothing is left in the record, so its cell's entry can go. */
    boolean isEmpty() {
        return grownBy == null && (spent == null || spent.length == 0) && pickedBy == null;
    }

    /** The grower this record names for {@code blockId}, or null when it names none or another block. */
    @Nullable
    String grownByFor(@Nonnull String blockId) {
        return grownBy != null && blockId.equalsIgnoreCase(block) ? grownBy : null;
    }

    void setGrown(@Nonnull String grower, @Nonnull String blockId) {
        this.grownBy = grower;
        this.block = blockId;
    }

    void clearGrown() {
        this.grownBy = null;
        this.block = null;
    }

    /** Whether {@code key} was spent here (case-insensitive). */
    boolean hasSpent(@Nonnull String key) {
        if (spent == null) {
            return false;
        }
        for (String s : spent) {
            if (s != null && s.equalsIgnoreCase(key)) {
                return true;
            }
        }
        return false;
    }

    void spend(@Nonnull String key) {
        if (hasSpent(key)) {
            return;
        }
        String[] next = spent == null ? new String[1] : Arrays.copyOf(spent, spent.length + 1);
        next[next.length - 1] = key.toLowerCase(Locale.ROOT);
        spent = next;
    }

    void clearSpent() {
        spent = null;
    }

    @Nullable
    String pickedBy() {
        return pickedBy;
    }

    long pickedAt() {
        return pickedAt != null ? pickedAt : 0L;
    }

    void setPicked(@Nonnull String picker, long at) {
        this.pickedBy = picker;
        this.pickedAt = at;
    }

    void clearPicked() {
        this.pickedBy = null;
        this.pickedAt = null;
    }
}
