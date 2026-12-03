package com.ziggfreed.common.i18n;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.giver.GiverSuccession;
import com.ziggfreed.common.spawn.SpawnPlaceNames;
import com.ziggfreed.common.spawn.SpawnPlaces;
import com.ziggfreed.common.text.ContentTextAsset;

/**
 * The argument words an authored text slot may carry beside plain text, read the same way by every surface that
 * fills a content key's {@code {0}, {1}, ...} (a Claim's title, a track pick's name and description): so one lang
 * key serves a whole family of content, each member nesting its own name or number into it, and the family adds one
 * key, never one per member.
 *
 * <ul>
 *   <li>{@value #KEY}{@code <lang key>}: that key's own line, resolved on the reader's client in the reader's
 *       language ({@link ContentKeys#tr}, so an authored key without its file's namespace still resolves), nested as
 *       a {@link Message}: {@code "@key:skill.swords"} names a skill, {@code "@key:yourmod.foe.undead"} a family;
 *       a key whose line has its own slots takes them after a {@code |}, each one of this list's words (or one the
 *       reader's own lookup answers), nested the same way: {@code "@key:yourmod.wait|@num:6"}. When a word nothing
 *       answers, a key that ships a {@value #UNSET} variant ({@code yourmod.wait.unset}, the same line without the
 *       number) reads that one instead, so a clause that cannot be told is left out cleanly; a key without one shows
 *       the word as written in its slot;</li>
 *   <li>{@value #ITEM}{@code <item id>}: the item's own name ({@link NativeNames#itemNameMsg}), nested the same
 *       way;</li>
 *   <li>{@value #FOUND}{@code <role>[,<role>...]}: where those creatures are found, read from their spawn assets and
 *       nested as a {@link Message}: {@code "@found:Wolf_Black,Wolf_White"} ("the mountains, the plains and the glaciers");
 *       a role ending in {@code *} names every role that starts with the rest ({@code "@found:Scarak*"});</li>
 *   <li>{@value #WHEN}{@code <role>[,<role>...]}: when those creatures appear, read from the {@code DayTimeRange} of
 *       every spawn rule that names them and nested as a {@link Message} that follows a place
 *       ({@code ", by day"}, {@code ", at night"}); it is empty when their rules span the whole day or disagree, so
 *       write it right after the place: {@code "in {0}{1}"} with {@code ["@found:Wolf", "@when:Wolf"]}. Such a pair (a
 *       place and a time word of the same roles in one list, read through {@link #expand}) says each place with its
 *       own hours where the rules give the places different ones, the place word then reading "the autumn woods and
 *       the plains at night, and in the forests at any hour" after the line's "in" and the time word empty (R1281,
 *       {@link SpawnPlaces#messageWithHours});</li>
 *   <li>{@value #ZONE}{@code <zone id>}: the zone's own name, as the game names it ({@link NativeNames#zoneNameMsg}:
 *       its {@code map.zone} key, else its {@code map.region} key), nested the same way:
 *       {@code "@zone:Emerald_Wilds"} reads "Emerald Wilds" in the reader's language, so a line that names a zone
 *       never types the name;</li>
 *   <li>{@value #GIVER}{@code <npc id>[/<subject>]}: the name of the character giving what that character authored
 *       for that subject now ({@link GiverSuccession}), nested the same way and live like {@value #FOUND};</li>
 *   <li>{@value #NUM}{@code <number>}: a number bound as a typed param, so the reader's client formats it (a
 *       {@code {0, number}} slot): {@code "@num:5"}, {@code "@num:0.6"}; text that reads as no number stays the
 *       literal it was written as.</li>
 * </ul>
 *
 * <p>Anything else is passed through as written: a consumer's own sentinel (ContentTextAsset's {@code @amount},
 * answered by its {@link ContentTextAsset.ArgLookup}), or plain text.
 */
public final class ContentArgs {

    /** What starts an argument that reads as a lang key's own line. */
    public static final String KEY = "@key:";

    /** What ends the variant of a key read when one of its slot words is answered by nothing. */
    public static final String UNSET = ".unset";

    /** What starts an argument that reads as an item's name. */
    public static final String ITEM = "@item:";

    /** What starts an argument that reads as a typed number. */
    public static final String NUM = "@num:";

    /**
     * What starts an argument that reads as where creatures are found: {@code "@found:Wolf_Black,Wolf_White"} is the
     * places those roles spawn in, read from the game's own world spawn assets ({@link SpawnPlaces}), as a sentence
     * part ("the mountains, the plains and the glaciers"), nested as a {@link Message}.
     */
    public static final String FOUND = "@found:";

    /**
     * What starts an argument that reads as a zone's own name: {@code "@zone:Howling_Sands"} is the game's own
     * {@code map.zone.Howling_Sands} line (a zone with no such key reads as its prettified id), nested as a
     * {@link Message}.
     */
    public static final String ZONE = "@zone:";

    /** What starts an argument that reads as when creatures appear; the roles are named as {@link #FOUND} names them. */
    public static final String WHEN = "@when:";

    /**
     * What starts an argument that reads as a character's name, after whoever stands in for them:
     * {@code "@giver:yourmod_guide/mining"} is the name of the character giving what that character
     * authored for that subject now ({@link GiverSuccession}), plain {@code "@giver:yourmod_guide"} the
     * character's own name. Nested as a {@link Message}; it follows who stands, so it is {@link #isLive}.
     */
    public static final String GIVER = "@giver:";

    private ContentArgs() {
    }

    /**
     * Whether {@code arg} reads the live world, so a surface that keeps its arguments should ask again on every use
     * rather than freeze the answer at the moment its content loaded (spawn assets load and reload on their own, and
     * a character standing in for another comes and goes).
     */
    public static boolean isLive(@Nullable String arg) {
        return arg != null && (arg.startsWith(FOUND) || arg.startsWith(WHEN) || arg.startsWith(GIVER));
    }

    /**
     * What {@code arg} binds as when it is one of this class's words: a nested {@link Message} for a key or an item,
     * a {@link Long} or {@link Double} for a number; null for anything else (plain text, another sentinel).
     */
    @Nullable
    public static Object nested(@Nullable String arg) {
        return nested(arg, null);
    }

    /** {@link #nested(String)}, the slots of a key asked of {@code more} too. */
    @Nullable
    private static Object nested(@Nullable String arg, @Nullable ContentTextAsset.ArgLookup more) {
        if (arg == null || arg.length() < 2 || arg.charAt(0) != '@') {
            return null;
        }
        if (arg.startsWith(KEY) && arg.length() > KEY.length()) {
            String[] parts = arg.substring(KEY.length()).split("\\|");
            Object[] slots = new Object[parts.length - 1];
            boolean unanswered = false;
            for (int i = 1; i < parts.length; i++) {
                String slot = parts[i].trim();
                Object own = nested(slot, more);
                Object value = own != null || more == null || !slot.startsWith("@") ? own : more.resolve(slot);
                unanswered |= value == null && slot.startsWith("@");
                slots[i - 1] = value != null ? value : slot;
            }
            String key = keyFor(parts[0].trim(), unanswered, ContentKeys::known);
            return key.equals(parts[0].trim()) ? ContentKeys.tr(key, slots) : ContentKeys.tr(key);
        }
        if (arg.startsWith(ITEM) && arg.length() > ITEM.length()) {
            return NativeNames.itemNameMsg(arg.substring(ITEM.length()).trim());
        }
        if (arg.startsWith(FOUND) && arg.length() > FOUND.length()) {
            return SpawnPlaces.message(SpawnPlaceNames.roles(arg.substring(FOUND.length())));
        }
        if (arg.startsWith(WHEN) && arg.length() > WHEN.length()) {
            return SpawnPlaces.whenMessage(SpawnPlaceNames.roles(arg.substring(WHEN.length())));
        }
        if (arg.startsWith(ZONE) && arg.length() > ZONE.length()) {
            return NativeNames.zoneNameMsg(arg.substring(ZONE.length()).trim());
        }
        if (arg.startsWith(NUM) && arg.length() > NUM.length()) {
            return number(arg.substring(NUM.length()).trim());
        }
        if (arg.startsWith(GIVER) && arg.length() > GIVER.length()) {
            return giver(arg.substring(GIVER.length()).trim());
        }
        return null;
    }

    /** {@code <npc id>[/<subject>]} as the name of whoever gives it now. */
    @Nonnull
    private static Message giver(@Nonnull String word) {
        int slash = word.indexOf('/');
        String authored = slash < 0 ? word : word.substring(0, slash).trim();
        String subject = slash < 0 ? null : word.substring(slash + 1).trim();
        String id = GiverSuccession.resolve(authored, subject);
        Message name = GiverSuccession.nameOf(id);
        return name != null ? name : ContentKeys.tr("npcs." + id + ".name");
    }

    /**
     * {@code authored} as a key's arguments: each of this class's words nested ({@link #nested}), each other
     * {@code @} word asked of {@code more} (null for none), everything else passed through as written.
     */
    @Nonnull
    public static Object[] expand(@Nullable List<String> authored, @Nullable ContentTextAsset.ArgLookup more) {
        Set<String> paired = pairedRoles(authored);
        return ContentTextAsset.expand(authored, sentinel -> {
            Object own = paired.isEmpty() ? nested(sentinel, more) : pairedOrNested(sentinel, paired, more);
            return own != null || more == null ? own : more.resolve(sentinel);
        });
    }

    /**
     * The role lists {@code authored} names both as a place ({@value #FOUND}) and as a time ({@value #WHEN}), each as
     * {@link #rolesKey} spells it: such a line says where and when those creatures appear ({@code "in {0}{1}"}), so
     * where their rules give the places different hours its place word says each place with its own and its time word
     * reads empty (R1281, {@link SpawnPlaces#messageWithHours}). Empty for none. Pure.
     */
    @Nonnull
    static Set<String> pairedRoles(@Nullable List<String> authored) {
        if (authored == null || authored.size() < 2) {
            return Set.of();
        }
        Set<String> found = new HashSet<>();
        Set<String> when = new HashSet<>();
        for (String arg : authored) {
            if (arg == null) {
                continue;
            }
            if (arg.startsWith(FOUND) && arg.length() > FOUND.length()) {
                found.add(rolesKey(arg.substring(FOUND.length())));
            } else if (arg.startsWith(WHEN) && arg.length() > WHEN.length()) {
                when.add(rolesKey(arg.substring(WHEN.length())));
            }
        }
        found.retainAll(when);
        return found;
    }

    /** An authored role list as one comparable word: its roles in order, lower-cased, joined by commas. Pure. */
    @Nonnull
    static String rolesKey(@Nonnull String list) {
        return String.join(",", SpawnPlaceNames.roles(list)).toLowerCase(Locale.ROOT);
    }

    /** {@link #nested}, a place or a time word of a {@link #pairedRoles} pair read as that pair's half. */
    @Nullable
    private static Object pairedOrNested(@Nonnull String sentinel, @Nonnull Set<String> paired,
            @Nullable ContentTextAsset.ArgLookup more) {
        if (sentinel.startsWith(FOUND) && sentinel.length() > FOUND.length()
                && paired.contains(rolesKey(sentinel.substring(FOUND.length())))) {
            return SpawnPlaces.messageWithHours(SpawnPlaceNames.roles(sentinel.substring(FOUND.length())));
        }
        if (sentinel.startsWith(WHEN) && sentinel.length() > WHEN.length()
                && paired.contains(rolesKey(sentinel.substring(WHEN.length())))) {
            return SpawnPlaces.whenAfterPlaces(SpawnPlaceNames.roles(sentinel.substring(WHEN.length())));
        }
        return nested(sentinel, more);
    }

    /**
     * The key a nested key reads as: its {@value #UNSET} variant when a slot word was answered by nothing and the
     * catalogue ships that variant, else the key itself. Pure.
     */
    @Nonnull
    static String keyFor(@Nonnull String key, boolean unanswered, @Nonnull Predicate<String> known) {
        return unanswered && known.test(key + UNSET) ? key + UNSET : key;
    }

    /** {@code text} as a typed number (a whole one as a Long), or null when it reads as none. */
    @Nullable
    private static Object number(@Nonnull String text) {
        try {
            double value = Double.parseDouble(text);
            if (!Double.isFinite(value)) {
                return null;
            }
            if (value == Math.rint(value) && Math.abs(value) < 9.0e15) {
                return (long) value;
            }
            return value;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
