package com.ziggfreed.common.progress.asset;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The {@code defaults < pack < owner} fold of every {@link GeneratorRowAsset}, keyed by row id. The owner layer,
 * from {@code mods/ziggfreedcommon/}{@value #OWNER_FILE}, is a map from a row id to the leaves that row should read
 * differently, decoded against the packs' own row through the same codec, so one value under {@code Values} is
 * retuned alone and an entry for an id no pack ships adds a row of the owner's own:
 *
 * <pre>{@code
 * { "Yours_School_Fire": { "Values": { "First": 6 } },     // retune one member's value
 *   "Yours_School_Ice":  { "Enabled": false } }             // or take a member out of its set
 * }</pre>
 *
 * <p>A generator reads the fold through {@link GeneratorRows}; after the packs land and after every read of the
 * owner file, {@link #reloadOwner} settles it there, which re-expands every generator store that walked a set
 * whose rows moved.
 */
@Internal
public final class GeneratorRowConfig extends AbstractKeyedAssetConfig<GeneratorRowAsset> {

    /** The owner file over the rows. */
    public static final String OWNER_FILE = "generator-rows.json";

    /** The owner file's id as an owner form names it (zc-core's {@code OwnerFileBindings}): its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + OWNER_FILE;

    /** The list of words the Generator Rows form reads a row's {@code Values} as ({@code token=value}). */
    public static final String VALUE_LIST = "ValueList";

    private static final GeneratorRowConfig INSTANCE = new GeneratorRowConfig();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private GeneratorRowConfig() {
    }

    @Nonnull
    public static GeneratorRowConfig getInstance() {
        return INSTANCE;
    }

    /** Point the owner file at another directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /** The owner file ({@value #OWNER_FILE}), for the owner form's binding over it ({@link #BINDING}). */
    @Nonnull
    public static Path file() {
        return directory.resolve(OWNER_FILE);
    }

    /**
     * The owner layer with every row under an owner entry read over it: an entry on a parent row (a kind's shared
     * defaults) reaches each row written with that {@code Parent}, at any depth, wherever the row inherits the leaf
     * or the value rather than writing its own ({@link GeneratorRowAsset#rebasedOver}); an entry of a row's own id
     * still wins for what it writes. A row an entry reaches is laid into the owner layer as it now reads.
     */
    @Override
    public synchronized void mergeOwnerLayer(@Nonnull Map<String, GeneratorRowAsset> layer) {
        super.mergeOwnerLayer(withParentsReached(layer));
    }

    /**
     * {@code id} as it reads under the owner's word for it alone: the packs' row read over its parent as that reads
     * now (an owner entry on the parent, or on one above it, laid on), so a row's Default on its owner screen shows
     * the value it inherits today.
     */
    @Override
    @Nullable
    public GeneratorRowAsset resolveBelowOwner(@Nonnull String id) {
        GeneratorRowAsset row = super.resolveBelowOwner(id);
        String parentId = row == null || ownerLayer().isEmpty() ? null : row.parentId();
        if (parentId == null) {
            return row;
        }
        GeneratorRowAsset packParent = super.resolveBelowOwner(parentId);
        GeneratorRowAsset parent = resolve(parentId);
        return packParent == null || parent == null || parent == packParent ? row
                : row.rebasedOver(packParent, parent);
    }

    /** {@code entries} with every row under one of them (and each of them under another) read over it. */
    @Nonnull
    private Map<String, GeneratorRowAsset> withParentsReached(@Nonnull Map<String, GeneratorRowAsset> entries) {
        if (entries.isEmpty()) {
            return entries;
        }
        Map<String, GeneratorRowAsset> own = new LinkedHashMap<>();
        entries.forEach((id, row) -> {
            if (id != null && row != null) {
                own.put(id.toLowerCase(Locale.ROOT), row);
            }
        });
        Map<String, GeneratorRowAsset> packs = packLayer();
        Map<String, GeneratorRowAsset> reached = new HashMap<>();
        Map<String, GeneratorRowAsset> out = new LinkedHashMap<>(own);
        Set<String> ids = new LinkedHashSet<>(packs.keySet());
        ids.addAll(own.keySet());
        for (String id : ids) {
            GeneratorRowAsset now = reach(id, own, packs, reached, new HashSet<>());
            if (now != null && now != packs.get(id)) {
                out.put(id, now);
            }
        }
        return out;
    }

    /**
     * {@code id} as it reads with the owner's entries laid on: its own entry (else the packs' row) read over its
     * parent as that reads, the parent named by the packs' row (an owner entry keeps its file's lineage).
     */
    @Nullable
    private static GeneratorRowAsset reach(@Nonnull String id, @Nonnull Map<String, GeneratorRowAsset> own,
            @Nonnull Map<String, GeneratorRowAsset> packs, @Nonnull Map<String, GeneratorRowAsset> reached,
            @Nonnull Set<String> walking) {
        if (reached.containsKey(id)) {
            return reached.get(id);
        }
        GeneratorRowAsset pack = packs.get(id);
        GeneratorRowAsset base = own.getOrDefault(id, pack);
        if (base == null || !walking.add(id)) {
            return base;
        }
        String parentId = pack == null ? null : pack.parentId();
        GeneratorRowAsset result = base;
        if (parentId != null && !parentId.equals(id)) {
            GeneratorRowAsset packParent = packs.get(parentId);
            GeneratorRowAsset parent = reach(parentId, own, packs, reached, walking);
            if (packParent != null && parent != null && parent != packParent) {
                result = base.rebasedOver(packParent, parent);
            }
        }
        reached.put(id, result);
        return result;
    }

    /**
     * (Re)read the owner file into the owner layer, then settle the rows ({@link GeneratorRows#settle}): every
     * generator store that walked a set whose rows moved is expanded again. Run from the store's own load event,
     * after the packs; whatever writes the file while the server runs (an owner screen's binding) runs it after its
     * write, since nothing watches the file.
     */
    public static void reloadOwner() {
        OwnerLayerReader.apply("generator", file(), GeneratorRowAsset.class,
                GeneratorRowAsset.CODEC, INSTANCE, "generator row");
        GeneratorRows.settle();
    }
}
