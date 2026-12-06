package com.ziggfreed.common.effect.control;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.map.IndexedLookupTableAssetMap;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.ziggfreed.common.util.SafeLog;

/**
 * The aggro ignore an effect carries (R751: the effect itself says what it does, so any mod's held effect, potion or
 * ability opts in with one line of its own {@code Tags}). Two forms:
 *
 * <pre>{@code
 * "Tags": { "ZigIgnoredBy": ["Zig_Foe_Undead"], "ZigIgnoredByUnseen": ["true"], "ZigIgnoreBreak": ["10"] }
 * "Tags": { "ZigIgnoresOwner": ["true"] }
 * }</pre>
 *
 * <ul>
 *   <li>{@value #TAG_IGNORED_BY} on an effect an entity wears (a player held in shadow, a night's truce): the creatures
 *       of the NPC groups it names ({@value #EVERY} for every creature) ignore and forget the wearer while it is worn;
 *       with {@value #TAG_UNSEEN} only those that have not marked or remembered the wearer. A direct hit the wearer
 *       lands (never a damage-over-time tick) breaks it until the effect comes off, or for {@value #TAG_BREAK} seconds
 *       when written.</li>
 *   <li>{@value #TAG_IGNORES_OWNER} on an effect a creature wears (an animal calmed by a touch): the creature ignores
 *       and forgets the one who put it on (the effect's owner) while it wears it; that owner's direct hit on anyone
 *       takes the effect off.</li>
 * </ul>
 *
 * <p>Either asks the creature's rules (zc-entity's {@code BossRules}) as a talent's {@code Decoy}, so under the family
 * default a boss or an elite is never fooled. Read from the effect files as they load; nothing else is kept.
 */
public final class AggroIgnores {

    /** On a worn effect: the NPC groups whose creatures ignore the wearer. */
    public static final String TAG_IGNORED_BY = "ZigIgnoredBy";

    /** On a worn effect with {@value #TAG_IGNORED_BY}: only creatures that have not marked or remembered the wearer. */
    public static final String TAG_UNSEEN = "ZigIgnoredByUnseen";

    /** On a worn effect with {@value #TAG_IGNORED_BY}: the seconds a strike breaks it (unwritten: until it comes off). */
    public static final String TAG_BREAK = "ZigIgnoreBreak";

    /** On an effect a creature wears: the creature ignores the effect's owner. */
    public static final String TAG_IGNORES_OWNER = "ZigIgnoresOwner";

    /** The group word for every creature. */
    public static final String EVERY = "*";

    /**
     * One effect's ignore.
     *
     * @param groups       the NPC groups whose creatures ignore its wearer (empty for none; {@link #every} for all)
     * @param every        every creature ignores its wearer
     * @param unseen       only creatures that have not marked or remembered the wearer
     * @param breakSeconds the seconds a strike breaks it; 0 or less: until the effect comes off
     * @param ignoresOwner the creature wearing it ignores its owner
     */
    public record Ignore(@Nonnull List<String> groups, boolean every, boolean unseen, double breakSeconds,
                         boolean ignoresOwner) {

        /** Does it make anyone ignore the wearer (the family form)? */
        public boolean ignoredBy() {
            return every || !groups.isEmpty();
        }
    }

    private static final Object LOCK = new Object();
    private static final AtomicBoolean BUILD_FAILURE_LOGGED = new AtomicBoolean();

    /** The ignores by effect index; an index with none answers null. */
    @Nonnull
    private static volatile Ignore[] table = new Ignore[0];

    private static volatile boolean dirty = true;

    private AggroIgnores() {
    }

    /** An effect load or removal: the table is read again on its next use. */
    static void markDirty() {
        dirty = true;
    }

    /** The ignore the effect at {@code index} carries, or null. */
    @Nullable
    static Ignore at(int index) {
        Ignore[] now = current();
        return index >= 0 && index < now.length ? now[index] : null;
    }

    /** Whether any loaded effect carries an ignore: a server with none watches nothing. */
    static boolean any() {
        return current().length > 0;
    }

    /**
     * The ignore an effect's raw native tags describe, or null when they carry neither form. Pure over the tags: a
     * break that does not read is until the effect comes off, and a blank group is skipped.
     */
    @Nullable
    public static Ignore of(@Nullable Map<String, String[]> rawTags) {
        String[] named = values(rawTags, TAG_IGNORED_BY);
        List<String> groups = new ArrayList<>();
        boolean every = false;
        if (named != null) {
            for (String group : named) {
                if (group == null || group.isBlank()) {
                    continue;
                }
                if (EVERY.equals(group.trim())) {
                    every = true;
                } else {
                    groups.add(group.trim());
                }
            }
        }
        boolean ignoresOwner = truthy(values(rawTags, TAG_IGNORES_OWNER));
        if (!every && groups.isEmpty() && !ignoresOwner) {
            return null;
        }
        return new Ignore(List.copyOf(groups), every, truthy(values(rawTags, TAG_UNSEEN)),
                number(first(values(rawTags, TAG_BREAK)), 0.0), ignoresOwner);
    }

    @Nonnull
    private static Ignore[] current() {
        if (dirty) {
            rebuild();
        }
        return table;
    }

    private static void rebuild() {
        synchronized (LOCK) {
            if (!dirty) {
                return;
            }
            dirty = false;
            try {
                table = build();
            } catch (Throwable t) {
                if (BUILD_FAILURE_LOGGED.compareAndSet(false, true)) {
                    SafeLog.warn("[control] could not read which effects carry an aggro ignore; none does until the next"
                            + " effect load", t);
                }
                table = new Ignore[0];
            }
        }
    }

    @Nonnull
    private static Ignore[] build() {
        IndexedLookupTableAssetMap<String, EntityEffect> map = EntityEffect.getAssetMap();
        int end = Math.max(0, map.getNextIndex());
        Map<Integer, Ignore> found = new HashMap<>();
        for (int index = 0; index < end; index++) {
            EntityEffect effect = map.getAsset(index);
            if (effect == null) {
                continue;
            }
            AssetExtraInfo.Data data = EntityEffect.CODEC.getData(effect);
            Ignore ignore = of(data == null ? null : data.getRawTags());
            if (ignore != null) {
                found.put(index, ignore);
            }
        }
        if (found.isEmpty()) {
            return new Ignore[0];
        }
        Ignore[] out = new Ignore[end];
        for (Map.Entry<Integer, Ignore> entry : found.entrySet()) {
            out[entry.getKey()] = entry.getValue();
        }
        return out;
    }

    private static boolean truthy(@Nullable String[] values) {
        String value = first(values);
        return value != null && !"false".equalsIgnoreCase(value) && !"0".equals(value);
    }

    @Nullable
    private static String first(@Nullable String[] values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    @Nullable
    private static String[] values(@Nullable Map<String, String[]> rawTags, @Nonnull String key) {
        if (rawTags == null) {
            return null;
        }
        String wanted = key.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String[]> entry : rawTags.entrySet()) {
            if (entry.getKey() != null && entry.getKey().toLowerCase(Locale.ROOT).equals(wanted)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static double number(@Nullable String value, double fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            double parsed = Double.parseDouble(value.trim());
            return Double.isFinite(parsed) ? parsed : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
