package com.ziggfreed.common.owner;

import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonObject;

/**
 * One part of an id-keyed owner file's entries that an owner form cannot address as the file spells it, and how an
 * editor reads and writes it instead ({@link OwnerLifts}; {@code OwnerFileBinding.keyedStore} with lifts builds the
 * binding through {@link OwnerLifts#keyedStore}): a map whose keys carry underscores or hyphens (a price's currencies,
 * an achievement's criteria) read under keys of letters and digits,
 * or a list or a map of a pack's own keys (slot rows, kinds, items) read as one list of words. The binding lifts the
 * owner's file, each entry as it reads now and the Default under it the same way, and lowers what a form writes back
 * into the file's own shape, so the form's own paths stay dotted letters and digits.
 */
public interface OwnerLift {

    /**
     * Add to {@code entry} (one entry as JSON, a fresh copy: the owner's own entry as written, or an entry as it reads)
     * the paths an editor reads in place of the file's own. Never throws; a shape it does not know is left alone.
     */
    void lift(@Nonnull JsonObject entry);

    /** Does {@code path} (a dotted path inside an entry, as a form names it) belong to this lift? */
    boolean owns(@Nonnull String path);

    /**
     * {@code value} written at {@code path} (null for a Reset) as the leaves the file itself takes: dotted paths inside
     * the entry, a null value removing its leaf.
     *
     * @throws IllegalArgumentException when the value cannot be written (a word that does not read), so nothing is
     *                                  written
     */
    @Nonnull
    Map<String, Object> lower(@Nonnull String path, @Nullable Object value, @Nonnull Entry entry);

    /**
     * A value a lift carries along with the leaf it was asked to write (the half of a group that stands whole, as it
     * reads now), which gives way to a value another leaf of the same save writes at that path: a lowered map holds a
     * carried value only where no typed one landed ({@link OwnerLifts}). Wrapped by the lift, unwrapped by the binding.
     */
    record Carry(@Nullable Object value) {

        /** {@code value} without its wrapper. */
        @Nullable
        public static Object plain(@Nullable Object value) {
            return value instanceof Carry carried ? carried.value() : value;
        }
    }

    /**
     * One entry as a write sees it, each as the file spells it (never lifted), each a JSON object, empty for none.
     *
     * @param owner   the owner's own entry as written
     * @param inForce the entry as it reads now, the owner's word included
     * @param below   the entry as it reads under the owner's word (the packs')
     */
    record Entry(@Nonnull JsonObject owner, @Nonnull JsonObject inForce, @Nonnull JsonObject below) {
    }
}
