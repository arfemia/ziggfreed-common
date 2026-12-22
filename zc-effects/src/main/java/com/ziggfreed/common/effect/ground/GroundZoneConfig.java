package com.ziggfreed.common.effect.ground;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The {@code defaults < pack < owner} fold of every {@link GroundZoneAsset}, keyed by zone id. The owner layer, from
 * {@code mods/ziggfreedcommon/}{@value #OWNER_FILE}, wins over the packs, and the Ground Zones screen on
 * {@code /zigadmin} writes it ({@link #BINDING}). A file may gate on a mod through its top-level {@code Requires} (its
 * plain mod presence decided at the fold, the rest asked of the owner as a zone is placed).
 *
 * <pre>{@code
 * // mods/ziggfreedcommon/ground-zones.json
 * { "My_Pack_Mine": { "Cap": { "Base": 5 } }, "My_Pack_Smoke": { "Enabled": false } }
 * }</pre>
 */
@Internal
public final class GroundZoneConfig extends AbstractKeyedAssetConfig<GroundZoneAsset> {

    /** The store's mod-gate label, which its drop lines carry. */
    public static final String MOD_GATE_STORE = "GroundZones";

    /** The owner file over the zones. */
    public static final String OWNER_FILE = "ground-zones.json";

    /** The file's id as an owner form names it (zc-core's {@code OwnerFileBindings}): its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + OWNER_FILE;

    private static final GroundZoneConfig INSTANCE = new GroundZoneConfig();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private GroundZoneConfig() {
        super(MOD_GATE_STORE);
    }

    @Nonnull
    public static GroundZoneConfig getInstance() {
        return INSTANCE;
    }

    /** Point the owner file at another directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /** The owner file, for the binding that writes it. */
    @Nonnull
    public static Path file() {
        return directory.resolve(OWNER_FILE);
    }

    /** (Re)read the owner file into the owner layer. From the store's own load event, after the packs. */
    public static void reloadOwner() {
        OwnerLayerReader.apply("ground", file(), GroundZoneAsset.class, GroundZoneAsset.CODEC, INSTANCE,
                "ground zone", z -> GateSpec.missingMod(z.requires()));
    }

    /** The live zone of id {@code id} (any case): folded, switched on; null otherwise. */
    @Nullable
    public GroundZoneAsset zone(@Nullable String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        Map<String, GroundZoneAsset> all = all();
        GroundZoneAsset zone = all.get(id);
        if (zone == null) {
            String folded = id.toLowerCase(Locale.ROOT);
            for (Map.Entry<String, GroundZoneAsset> entry : all.entrySet()) {
                if (entry.getKey() != null && entry.getKey().toLowerCase(Locale.ROOT).equals(folded)) {
                    zone = entry.getValue();
                    break;
                }
            }
        }
        return zone != null && zone.isEnabled() ? zone : null;
    }
}
