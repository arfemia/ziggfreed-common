package com.ziggfreed.common.world;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.ziggfreed.common.util.SafeLog;

/**
 * A block's states read as the block they belong to: the one place the library turns the id of a block in one of its
 * states (a grown crop, a lit furnace, an open door, a corner of a fence or a roof) into the block's own id.
 *
 * <p><b>What the engine does.</b> A block authors its states under {@code State.Definitions}, and the engine registers
 * each one at load as a block type of its own under a generated id: its prefix ({@link ExtraInfo#GENERATED_ID_PREFIX},
 * {@code *}), the block's id, then the key path {@code State_Definitions_<state>} ({@code StateData.generateBlockKey}),
 * so a grown wheat crop is {@code *Plant_Crop_Wheat_Block_State_Definitions_StageFinal}. Such an id is in no asset
 * file, no item carries it, and no lang key names it, so a surface that names or pictures it straight spells the id
 * out with no picture. The engine links a state back to its block itself: the state's {@code getDefaultStateKey()} is
 * the block that defines it (null on the block itself), the link the engine's own interactions read.
 *
 * <p><b>Two reads.</b> {@link #baseOf} is the engine's link alone, for matching and identity (zc-world's
 * {@code BlockOps.baseItemIdOf} is it): any id the engine does not link answers itself. {@link #shownAs} is what a
 * surface names, pictures and counts a block as: the engine's link first, and only for a generated state id the engine
 * does not know (its mod removed since the count, or no asset store standing) the block read off the id's own spelling,
 * so nothing a player reads carries the engine's prefix or the words of its key path. Neither ever touches a plain
 * id's meaning: an id without the prefix is never a generated state. {@link #isState} is the one test of whether an id
 * is a block in one of its states at all: a generated id that is no block state (an item's own state, a pattern such
 * as {@code *Foo_*}) is left exactly as given, its prefix included.
 *
 * <p><b>A breakdown's row takes the plain name.</b> The game names some blocks after one of their states (the wheat
 * block is "Mature Wheat", the name of its StageFinal), which is untrue of a row counting the young ones too. So a
 * breakdown's row ({@link #fold}) stands under the item the game names plainly ({@link #plainOf}: "Wheat"),
 * whose name and picture it then takes.
 *
 * <p>Every engine read is guarded: a store that is not standing (a unit JVM, a read before the registry came up) reads
 * as "the engine does not know it". The {@code Function} overloads are the pure core a unit test drives.
 */
public final class BlockStates {

    /** The key path the engine writes between a block's id and the name of one of its states. */
    static final String STATE_PATH = "_State_Definitions_";

    /** What every item and block name key ends in. */
    private static final String NAME_END = ".name";

    /** How many links a nested state may climb before the read gives up, so a loop can never spin. */
    private static final int MAX_HOPS = 4;

    private BlockStates() {
    }

    /**
     * The block a state id belongs to, by the engine's own link ({@code getDefaultStateKey()}); the id itself for a
     * block that is no state, an id the engine does not know, and any failed read. Never null for a non-null id, so
     * the answer is always usable as an id.
     */
    @Nonnull
    public static String baseOf(@Nonnull String blockId) {
        String base = engineBase(blockId);
        return base != null ? base : blockId;
    }

    /**
     * What a surface names, pictures and counts {@code id} as: the block a generated state belongs to, through the
     * engine's link, else (a state the engine does not know) the block's id read off the state's own spelling; any
     * other id, a plain one above all, answers itself.
     */
    @Nonnull
    public static String shownAs(@Nonnull String id) {
        return shownAs(id, BlockStates::engineBase);
    }

    /**
     * {@link #shownAs(String)} over an explicit engine link ({@code engineBase}: the block a state id belongs to, null
     * for a block that is no state and for an id the engine does not know). The decision core a unit test drives.
     */
    @Nonnull
    public static String shownAs(@Nonnull String id, @Nonnull Function<String, String> engineBase) {
        String current = id;
        for (int hop = 0; hop < MAX_HOPS && isGenerated(current); hop++) {
            String base = engineBase.apply(current);
            if (base == null || base.isBlank()) {
                base = spelledBlockOf(current);
            }
            if (base == null || base.equals(current)) {
                break;
            }
            current = base;
        }
        return current;
    }

    /**
     * Whether {@code id} is a block in one of its states: a generated id whose own spelling carries the engine's state
     * path, or one the engine links to its block. Any other id is none, a generated one included (an item's own state,
     * a pattern such as {@code *Foo_*}), so a surface that asks leaves it exactly as given.
     */
    public static boolean isState(@Nullable String id) {
        return isState(id, BlockStates::engineBase);
    }

    /** {@link #isState(String)} over an explicit engine link, as {@link #shownAs(String, Function)} takes it. Pure. */
    public static boolean isState(@Nullable String id, @Nonnull Function<String, String> engineBase) {
        if (id == null || !isGenerated(id)) {
            return false;
        }
        if (spelledBlockOf(id) != null) {
            return true;
        }
        String base = engineBase.apply(id);
        return base != null && !base.isBlank();
    }

    /** Whether the engine generated this id at load (it carries the engine's prefix) rather than reading it from a file. */
    public static boolean isGenerated(@Nullable String id) {
        return id != null && id.startsWith(ExtraInfo.GENERATED_ID_PREFIX);
    }

    /**
     * {@code id} without the engine's prefix: what a fallback spells out for a block state ({@link #isState}), so a
     * player never reads the mark.
     */
    @Nonnull
    public static String withoutPrefix(@Nonnull String id) {
        int start = 0;
        while (id.startsWith(ExtraInfo.GENERATED_ID_PREFIX, start)) {
            start += ExtraInfo.GENERATED_ID_PREFIX.length();
        }
        return id.substring(start);
    }

    /**
     * The item a row counting every state of {@code blockId} is named and pictured by. A block the game names after one
     * of its own states ({@code ..._Wheat_StageFinal.name} on a block with a {@code StageFinal} state) answers the item
     * carrying that name without the state ({@code ..._Wheat.name}); every other block, and one whose plain name no
     * item carries, answers itself.
     */
    @Nonnull
    public static String plainOf(@Nonnull String blockId) {
        return plainOf(blockId, BlockStates::nameKeyOf, BlockStates::stateNamesOf, BlockStates::itemNamed);
    }

    /**
     * {@link #plainOf(String)} over explicit engine reads: a block's name key (null for none), the names of its states
     * (empty for none) and the item carrying a name key (null for none). Pure.
     */
    @Nonnull
    static String plainOf(@Nonnull String blockId, @Nonnull Function<String, String> nameKeyOf,
            @Nonnull Function<String, Set<String>> stateNamesOf, @Nonnull Function<String, String> itemNamed) {
        String nameKey = nameKeyOf.apply(blockId);
        if (nameKey == null) {
            return blockId;
        }
        for (String state : stateNamesOf.apply(blockId)) {
            String named = "_" + state + NAME_END;
            if (nameKey.endsWith(named)) {
                String plain = itemNamed.apply(nameKey.substring(0, nameKey.length() - named.length()) + NAME_END);
                return plain == null ? blockId : plain;
            }
        }
        return blockId;
    }

    /**
     * A breakdown keyed by block ids with each block's states folded into one entry under the block
     * ({@link #shownAs}), or, where the block's own name is one state's, under the item named plainly
     * ({@link #plainOf}), their counts added, in the order each first appears; a blank key or a missing count is left
     * out. A row of the plain block id alone reads the same way: a crop just planted is that id, in no state. Two ids
     * that differ only in case fold together, under the first spelling met.
     */
    @Nonnull
    public static Map<String, Long> fold(@Nonnull Map<String, Long> byId) {
        return fold(byId, BlockStates::shownAs, BlockStates::plainOf);
    }

    /** {@link #fold(Map)} over an explicit reading of each id and of each block's plain name. Pure. */
    @Nonnull
    public static Map<String, Long> fold(@Nonnull Map<String, Long> byId, @Nonnull UnaryOperator<String> shownAs,
            @Nonnull UnaryOperator<String> plainOf) {
        Map<String, Long> out = new LinkedHashMap<>();
        Map<String, String> spelling = new HashMap<>();
        for (Map.Entry<String, Long> entry : byId.entrySet()) {
            String id = entry.getKey();
            Long count = entry.getValue();
            if (id == null || id.isBlank() || count == null) {
                continue;
            }
            String row = plainOf.apply(shownAs.apply(id));
            String key = spelling.computeIfAbsent(row.toLowerCase(Locale.ROOT), lower -> row);
            out.merge(key, count, Long::sum);
        }
        return out;
    }

    /**
     * The block a generated state id names in its own spelling (the part between the engine's prefix and its
     * {@code _State_Definitions_} path), or null when the id carries no such path. Only for a state the engine does
     * not link: where it does, its link answers.
     */
    @Nullable
    private static String spelledBlockOf(@Nonnull String id) {
        String body = withoutPrefix(id);
        int path = body.indexOf(STATE_PATH);
        return path > 0 ? body.substring(0, path) : null;
    }

    /** The engine's link from a state to its block, or null: no state, an unknown id, or no store to ask. */
    @Nullable
    private static String engineBase(@Nonnull String id) {
        try {
            BlockType type = BlockType.getAssetMap().getAsset(id);
            String base = type == null ? null : type.getDefaultStateKey();
            return base == null || base.isBlank() ? null : base;
        } catch (Throwable t) {
            SafeLog.fine("[block] the block behind '" + id + "' could not be read: " + t.getMessage());
            return null;
        }
    }

    /** The name key a block's item carries, or null: no such item, or no store to ask. */
    @Nullable
    private static String nameKeyOf(@Nonnull String blockId) {
        try {
            Item item = Item.getAssetMap().getAsset(blockId);
            return item == null ? null : item.getTranslationKey();
        } catch (Throwable t) {
            return null;
        }
    }

    /** The names of the states a block defines, empty for none or no store to ask. */
    @Nonnull
    private static Set<String> stateNamesOf(@Nonnull String blockId) {
        try {
            BlockType type = BlockType.getAssetMap().getAsset(blockId);
            Set<String> names = type == null || type.getState() == null ? null : type.getState().getStateNames();
            return names == null ? Set.of() : new HashSet<>(names);
        } catch (Throwable t) {
            return Set.of();
        }
    }

    /**
     * The item carrying the name key {@code nameKey}, or null for none: an item that is no block with states of its own
     * (a crop's eternal block may carry the crop's plain name too), the first by id where several do.
     */
    @Nullable
    private static String itemNamed(@Nonnull String nameKey) {
        try {
            String first = null;
            for (Map.Entry<String, Item> entry : Item.getAssetMap().getAssetMap().entrySet()) {
                String id = entry.getKey();
                if (nameKey.equals(entry.getValue().getTranslationKey()) && (first == null || id.compareTo(first) < 0)
                        && stateNamesOf(id).isEmpty()) {
                    first = id;
                }
            }
            return first;
        } catch (Throwable t) {
            return null;
        }
    }
}
