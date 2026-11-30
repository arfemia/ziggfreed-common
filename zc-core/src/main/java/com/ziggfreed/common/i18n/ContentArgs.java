package com.ziggfreed.common.i18n;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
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
 *       a {@link Message}: {@code "@key:skill.swords"} names a skill, {@code "@key:yourmod.foe.undead"} a family;</li>
 *   <li>{@value #ITEM}{@code <item id>}: the item's own name ({@link NativeNames#itemNameMsg}), nested the same
 *       way;</li>
 *   <li>{@value #FOUND}{@code <role>[,<role>...]}: where those creatures are found, read from their spawn assets and
 *       nested as a {@link Message}: {@code "@found:Wolf_Black,Wolf_White"} ("the mountains, the plains and the glaciers");
 *       a role ending in {@code *} names every role that starts with the rest ({@code "@found:Scarak*"});</li>
 *   <li>{@value #WHEN}{@code <role>[,<role>...]}: when those creatures appear, read from the {@code DayTimeRange} of
 *       every spawn rule that names them and nested as a {@link Message} that follows a place
 *       ({@code ", by day"}, {@code ", at night"}); it is empty when their rules span the whole day or disagree, so
 *       write it right after the place: {@code "in {0}{1}"} with {@code ["@found:Wolf", "@when:Wolf"]};</li>
 *   <li>{@value #ZONE}{@code <zone id>}: the zone's own name, as the game names it ({@link NativeNames#zoneNameMsg}:
 *       its {@code map.zone} key, else its {@code map.region} key), nested the same way:
 *       {@code "@zone:Emerald_Wilds"} reads "Emerald Wilds" in the reader's language, so a line that names a zone
 *       never types the name;</li>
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

    private ContentArgs() {
    }

    /**
     * Whether {@code arg} reads the live world, so a surface that keeps its arguments should ask again on every use
     * rather than freeze the answer at the moment its content loaded (spawn assets load and reload on their own).
     */
    public static boolean isLive(@Nullable String arg) {
        return arg != null && (arg.startsWith(FOUND) || arg.startsWith(WHEN));
    }

    /**
     * What {@code arg} binds as when it is one of this class's words: a nested {@link Message} for a key or an item,
     * a {@link Long} or {@link Double} for a number; null for anything else (plain text, another sentinel).
     */
    @Nullable
    public static Object nested(@Nullable String arg) {
        if (arg == null || arg.length() < 2 || arg.charAt(0) != '@') {
            return null;
        }
        if (arg.startsWith(KEY) && arg.length() > KEY.length()) {
            return ContentKeys.tr(arg.substring(KEY.length()).trim());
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
        return null;
    }

    /**
     * {@code authored} as a key's arguments: each of this class's words nested ({@link #nested}), each other
     * {@code @} word asked of {@code more} (null for none), everything else passed through as written.
     */
    @Nonnull
    public static Object[] expand(@Nullable List<String> authored, @Nullable ContentTextAsset.ArgLookup more) {
        return ContentTextAsset.expand(authored, sentinel -> {
            Object own = nested(sentinel);
            return own != null || more == null ? own : more.resolve(sentinel);
        });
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
