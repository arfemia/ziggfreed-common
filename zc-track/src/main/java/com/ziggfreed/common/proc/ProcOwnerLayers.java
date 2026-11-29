package com.ziggfreed.common.proc;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.OwnerEntryStore;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The server owner's last word on procs, counters, held effects and senses, each a bare map from an id to the leaves
 * that file should read differently, decoded against the packs' own answer through the file's own codec:
 * {@code mods/ziggfreedcommon/}{@value #PROCS_FILE}, {@value #COUNTERS_FILE}, {@value #HELD_EFFECTS_FILE} and
 * {@value #SENSES_FILE}.
 *
 * <pre>{@code
 * // mods/ziggfreedcommon/procs.json
 * { "Mmo_Defense_Cleanse_Step": { "Cooldown": { "Seconds": { "Base": 15 } } },
 *   "Mmo_Archery_Called_Shot": { "Enabled": false } }
 * }</pre>
 *
 * <p>An id no pack authored stands on its own as a new file. Each is read from its store's own load event. Every entry
 * follows the mod gate as its file does: one gated on a missing mod, or retuning a file the gate kept out, is dropped.
 */
public final class ProcOwnerLayers {

    /** The owner file over the procs. */
    public static final String PROCS_FILE = "procs.json";

    /**
     * The procs' owner file's id as an owner form names it (zc-core's {@code OwnerFileBindings}): its path under
     * {@code mods/}. The Procs form ({@code OwnerForms/Procs.json}) edits each proc's switch, order, chance, strength
     * and wait through it.
     */
    public static final String PROCS_BINDING = "ziggfreedcommon/" + PROCS_FILE;

    /** The owner file over the counters. */
    public static final String COUNTERS_FILE = "counters.json";

    /** The owner file over the held effects. */
    public static final String HELD_EFFECTS_FILE = "held-effects.json";

    /** The held effects' owner file as the Held Effects form names it: its path under {@code mods/}. */
    public static final String HELD_EFFECTS_BINDING = "ziggfreedcommon/" + HELD_EFFECTS_FILE;

    /** The owner file over the senses. */
    public static final String SENSES_FILE = "senses.json";

    /** The senses' owner file as the Senses form names it: its path under {@code mods/}. */
    public static final String SENSES_BINDING = "ziggfreedcommon/" + SENSES_FILE;

    private static final String LOG_TAG = "proc";

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private ProcOwnerLayers() {
    }

    /** Point the owner files at a different directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /** The owner file over the procs ({@value #PROCS_FILE}). */
    @Nonnull
    public static Path procsFile() {
        return directory.resolve(PROCS_FILE);
    }

    /**
     * The binding of {@value #PROCS_FILE}, edited one proc at a time ({@link #PROCS_BINDING}): it lists every proc but
     * a skeleton (an {@code Abstract} file only others inherit from, which no owner entry reaches the children of), and
     * reads the file again after a write.
     */
    @Nonnull
    public static OwnerFileBinding procsBinding() {
        return OwnerFileBinding.keyedStore(PROCS_BINDING, ProcOwnerLayers::procsFile, LISTED, ProcAsset.CODEC,
                ProcOwnerLayers::reloadProcs, List.of());
    }

    /** The proc store as the procs' form lists it: every proc in force but a skeleton. */
    private static final OwnerEntryStore<ProcAsset> LISTED = new OwnerEntryStore<>() {
        @Override
        @Nonnull
        public Map<String, ProcAsset> all() {
            Map<String, ProcAsset> out = new LinkedHashMap<>();
            ProcConfig.getInstance().all().forEach((id, proc) -> {
                if (proc != null && !proc.isAbstract()) {
                    out.put(id, proc);
                }
            });
            return out;
        }

        @Override
        @Nullable
        public ProcAsset resolve(@Nonnull String id) {
            return ProcConfig.getInstance().resolve(id);
        }

        @Override
        @Nullable
        public ProcAsset resolveBelowOwner(@Nonnull String id) {
            return ProcConfig.getInstance().resolveBelowOwner(id);
        }

        @Override
        public boolean acceptsOwnerEntryId(@Nullable String id) {
            return ProcConfig.getInstance().acceptsOwnerEntryId(id);
        }

        @Override
        public boolean putOwnerLeaves(@Nonnull Path ownerFile, @Nonnull String id,
                @Nonnull Map<String, Object> leaves) {
            return ProcConfig.getInstance().putOwnerLeaves(ownerFile, id, leaves);
        }

        @Override
        public boolean removeOwnerEntry(@Nonnull Path ownerFile, @Nonnull String id) {
            return ProcConfig.getInstance().removeOwnerEntry(ownerFile, id);
        }
    };

    /** (Re)read {@value #PROCS_FILE} into the proc fold's owner layer. */
    public static void reloadProcs() {
        OwnerLayerReader.apply(LOG_TAG, procsFile(), ProcAsset.class, ProcAsset.CODEC,
                ProcConfig.getInstance(), "proc", p -> GateSpec.missingMod(p.requires()));
    }

    /** (Re)read {@value #COUNTERS_FILE} into the counter fold's owner layer. */
    public static void reloadCounters() {
        OwnerLayerReader.apply(LOG_TAG, directory.resolve(COUNTERS_FILE), CounterAsset.class, CounterAsset.CODEC,
                CounterConfig.getInstance(), "counter", c -> GateSpec.missingMod(c.requires()));
    }

    /** {@value #HELD_EFFECTS_FILE} where it lives right now, for the Held Effects screen's binding. */
    @Nonnull
    public static Path heldEffectsFile() {
        return directory.resolve(HELD_EFFECTS_FILE);
    }

    /** {@value #SENSES_FILE} where it lives right now, for the Senses screen's binding. */
    @Nonnull
    public static Path sensesFile() {
        return directory.resolve(SENSES_FILE);
    }

    /** (Re)read {@value #SENSES_FILE} into the sense fold's owner layer. A sense carries no gate of its own. */
    public static void reloadSenses() {
        OwnerLayerReader.apply(LOG_TAG, sensesFile(), SenseAsset.class, SenseAsset.CODEC, SenseConfig.getInstance(),
                "sense");
    }

    /** (Re)read {@value #HELD_EFFECTS_FILE} into the held-effect fold's owner layer. */
    public static void reloadHeldEffects() {
        OwnerLayerReader.apply(LOG_TAG, heldEffectsFile(), HeldEffectAsset.class,
                HeldEffectAsset.CODEC, HeldEffectConfig.getInstance(), "held effect",
                h -> GateSpec.missingMod(h.requires()));
    }
}
