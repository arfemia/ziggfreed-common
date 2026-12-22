package com.ziggfreed.common.party;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The server owner's word on the party settings, in {@code mods/ziggfreedcommon/party.json}: each top-level entry is a
 * settings id (the library's party reads {@code ZiggfreedCommon}) and the leaves it should read differently, decoded
 * against the packs' own answer through the same codec.
 *
 * <pre>{@code
 * // mods/ziggfreedcommon/party.json
 * { "ZiggfreedCommon": { "MaxSize": 8, "OwnerOnlyInvite": true } }
 * }</pre>
 *
 * <p>Read from the settings store's own load event, after the packs. A reload keeps the service already built and the
 * parties already formed; a party made afterwards starts with the new settings ({@link ZcParty#settingsChanged}).
 */
@Internal
public final class PartySettingsOwnerLayers {

    /** The owner file the party settings are read from. */
    public static final String FILE = "party.json";

    /** The file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + FILE;

    private static final String LOG_TAG = "party";

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private PartySettingsOwnerLayers() {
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

    /**
     * (Re)read the owner file over the pack layer, hand the result to the resolved store, and tell the library's party
     * service. A pack layer folded before this call is what an owner entry decodes against.
     */
    public static void reload() {
        PartySettingsAssets assets = PartySettingsAssets.getInstance();
        OwnerLayerReader.apply(LOG_TAG, file(), PartySettingsAsset.class, PartySettingsAsset.CODEC, assets,
                "party settings");
        Map<String, PartyConfig> resolved = new LinkedHashMap<>();
        for (Map.Entry<String, PartySettingsAsset> entry : assets.ownerLayer().entrySet()) {
            resolved.put(entry.getKey(), entry.getValue().toConfig());
        }
        PartySettingsConfig.getInstance().mergeOwnerLayer(resolved);
        ZcParty.settingsChanged();
    }

    /** The binding of {@code party.json}, its Default read off the settings under the owner's layer. */
    @Nonnull
    public static OwnerFileBinding binding() {
        return OwnerFileBinding.keyedStore(BINDING, PartySettingsOwnerLayers::file, PartySettingsAssets.getInstance(),
                PartySettingsAsset.CODEC, PartySettingsOwnerLayers::reload);
    }
}
