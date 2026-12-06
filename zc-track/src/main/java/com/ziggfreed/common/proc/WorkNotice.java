package com.ziggfreed.common.proc;

import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.factor.FactorFormula;

/**
 * The kinds of moment a {@link ProcTrigger#WORK_NOTICE} names, a closed vocabulary: a work place (a mod's station, a
 * bench that keeps working) telling the player whose work it is that the work reached a point. The library raises
 * none of them itself: a mod that runs such work calls {@link Procs#workNotice} as each happens, naming the kind, the
 * work's id (the moment's subject, so a proc's {@code Match} names the stations it hears), how many pieces still wait
 * (the moment's amount) and the work's block (the moment's spot), so a proc can answer it with a chime or a mark
 * ({@code Notify}) and ask how far the holder is from it ({@link Filter#within()}). The kind being answered rides
 * {@link #answering()} while the moment runs.
 */
public enum WorkNotice {

    CYCLE("Cycle", "One round of the work finished while the holder worked it (one cycle of a loop, one piece of a "
            + "queue)"),
    DONE("Done", "The holder's work came to its end: a ritual or a queue finished, or the work ran out of what it "
            + "uses"),
    EMPTY("Empty", "Work going on with nobody there ran dry: everything the holder loaded has been worked"),
    QUEUE_LEFT("QueueLeft", "A queue of pieces the holder is working moved on, with pieces still waiting (the "
            + "moment's amount is how many)");

    @Nonnull private final String id;
    @Nonnull private final String meaning;

    /** The kind of the WorkNotice this thread is answering; null outside one. */
    private static final ThreadLocal<WorkNotice> ANSWERING = new ThreadLocal<>();

    WorkNotice(@Nonnull String id, @Nonnull String meaning) {
        this.id = id;
        this.meaning = meaning;
    }

    /** The authored spelling. */
    @Nonnull
    public String id() {
        return id;
    }

    /** What it means, for documentation. */
    @Nonnull
    public String meaning() {
        return meaning;
    }

    /** The kind {@code raw} names (any case), or null when blank or unknown. */
    @Nullable
    public static WorkNotice parse(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String folded = raw.trim().toLowerCase(Locale.ROOT);
        for (WorkNotice kind : values()) {
            if (kind.id.toLowerCase(Locale.ROOT).equals(folded)) {
                return kind;
            }
        }
        return null;
    }

    /** Every spelling, for a string-array leaf's closed set. */
    @Nonnull
    static String[] ids() {
        WorkNotice[] all = values();
        String[] out = new String[all.length];
        for (int i = 0; i < all.length; i++) {
            out[i] = all[i].id;
        }
        return out;
    }

    /** The kind of the WorkNotice being answered on this thread, or null outside one. */
    @Nullable
    static WorkNotice answering() {
        return ANSWERING.get();
    }

    /** Run {@code body} as the answer to a notice of {@code kind}, putting back whatever was answered before. */
    static void answer(@Nonnull WorkNotice kind, @Nonnull Runnable body) {
        WorkNotice outer = ANSWERING.get();
        ANSWERING.set(kind);
        try {
            body.run();
        } finally {
            if (outer == null) {
                ANSWERING.remove();
            } else {
                ANSWERING.set(outer);
            }
        }
    }

    /**
     * A proc's {@code Notice} group: which WorkNotice moments it answers. Every leaf asks one thing and asks nothing
     * when unauthored: {@code Kinds} the kinds that count, {@code MaxLeft} and {@code MinLeft} the pieces still waiting
     * (formulas, so a talent's rank can move them), {@code Within} how far, in blocks, the holder may stand from the
     * work (a formula, so a rank can widen it; 0 or less reaches nowhere).
     */
    public static final class Filter {

        @Nullable protected String[] kinds;
        @Nullable protected FactorFormula maxLeft;
        @Nullable protected FactorFormula minLeft;
        @Nullable protected FactorFormula within;

        public static final BuilderCodec<Filter> CODEC = BuilderCodec.builder(Filter.class, Filter::new)
                .appendInherited(new KeyedCodec<>("Kinds", Codec.STRING_ARRAY, false),
                        (o, v) -> o.kinds = v, o -> o.kinds, (o, p) -> o.kinds = p.kinds)
                .metadata(EditorSchema.oneOf(ids()))
                .documentation("The kinds of notice that count: Cycle (one round of the work finished), Done (the "
                        + "work came to its end), Empty (work going on with nobody there ran dry), QueueLeft (a queue "
                        + "of pieces moved on with pieces still waiting). Every kind when unauthored.").add()
                .appendInherited(new KeyedCodec<>("MaxLeft", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.maxLeft = v, o -> o.maxLeft, (o, p) -> o.maxLeft = p.maxLeft)
                .documentation("The most pieces that may still be waiting, a formula (a talent's rank). No most "
                        + "when unauthored.").add()
                .appendInherited(new KeyedCodec<>("MinLeft", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.minLeft = v, o -> o.minLeft, (o, p) -> o.minLeft = p.minLeft)
                .documentation("The fewest pieces that must still be waiting, a formula. No least when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Within", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.within = v, o -> o.within, (o, p) -> o.within = p.within)
                .documentation("How far, in blocks, the holder may stand from the work's block, a formula (a "
                        + "talent's rank widens it); 0 or less reaches nowhere. Any distance in the holder's world "
                        + "when unauthored.").add()
                .build();

        public Filter() {
        }

        /** The kinds that count, as written, trimmed (an unknown one kept, for the validator); empty for every kind. */
        @Nonnull
        public List<String> kinds() {
            return ProcAction.trimmed(kinds);
        }

        /** Does a notice of {@code seen} pass {@link #kinds()}: none written, or one naming it (any case)? */
        public boolean counts(@Nullable WorkNotice seen) {
            List<String> wanted = kinds();
            if (wanted.isEmpty()) {
                return true;
            }
            if (seen == null) {
                return false;
            }
            for (String raw : wanted) {
                if (parse(raw) == seen) {
                    return true;
                }
            }
            return false;
        }

        @Nullable
        public FactorFormula maxLeft() {
            return maxLeft == null || maxLeft.isEmpty() ? null : maxLeft;
        }

        @Nullable
        public FactorFormula minLeft() {
            return minLeft == null || minLeft.isEmpty() ? null : minLeft;
        }

        @Nullable
        public FactorFormula within() {
            return within == null || within.isEmpty() ? null : within;
        }

        /** Does the group ask nothing? */
        public boolean isEmpty() {
            return kinds().isEmpty() && maxLeft() == null && minLeft() == null && within() == null;
        }
    }

    /**
     * Does a notice with {@code left} pieces waiting, read {@code distanceSquared} from the holder (negative when the
     * holder's place could not be read), pass the group's numbers as read ({@code max}, {@code min} and {@code within}
     * each null when unwritten)? Pure.
     */
    static boolean numbersPass(int left, double distanceSquared, @Nullable Double max, @Nullable Double min,
            @Nullable Double within) {
        if (max != null && left > max) {
            return false;
        }
        if (min != null && left < min) {
            return false;
        }
        if (within == null) {
            return true;
        }
        if (!(within > 0.0) || distanceSquared < 0.0) {
            return false;
        }
        return distanceSquared <= within * within;
    }
}
