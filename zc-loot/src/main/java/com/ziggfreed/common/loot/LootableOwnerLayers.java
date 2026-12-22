package com.ziggfreed.common.loot;

import java.nio.file.Path;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The server owner's last word on the loot tables, at {@code mods/ziggfreedcommon/lootables.json}: a bare map from a
 * table's id to the leaves that table should read differently, decoded against the packs' own answer through the
 * table's own codec, so an entry that writes one leaf keeps every other.
 *
 * <pre>{@code
 * { "My_Pack_Finds": { "Pool": { "Entries": [ { "Weight": 3, "Grants": { ... } } ] } } }
 * }</pre>
 *
 * <p>{@code Rolls} and {@code Pool.Entries} are lists the codec replaces whole, so an entry that writes one carries
 * every row of it: the Loot Table Rolls and Loot Table Pool screens do that for an owner (zc-core's rows kind writes
 * the whole list back with only the changed row different, {@code OwnerRows}). An id no pack authored stands on its own as a new
 * table. Read from the store's own load event, since an owner entry has nothing to inherit from until the packs have
 * landed. An entry follows the mod gate as a table file does.
 */
@Internal
public final class LootableOwnerLayers {

    /** The owner file over the tables. */
    public static final String FILE = "lootables.json";

    /** The file's id among the owner files an in-game editor may write ({@code OwnerFileBindings}). */
    public static final String BINDING = "ziggfreedcommon/" + FILE;

    private static final String LOG_TAG = "loot";

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private LootableOwnerLayers() {
    }

    /** Point the owner file at a different directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /** The owner file being read. */
    @Nonnull
    public static Path file() {
        return directory.resolve(FILE);
    }

    /** (Re)read {@code lootables.json} into the table fold's owner layer. */
    public static void reload() {
        OwnerLayerReader.apply(LOG_TAG, file(), LootableAsset.class, LootableAsset.CODEC,
                LootableConfig.getInstance(), "loot table", t -> GateSpec.missingMod(t.requires()));
    }
}
