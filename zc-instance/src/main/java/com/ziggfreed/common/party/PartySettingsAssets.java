package com.ziggfreed.common.party;

import javax.annotation.Nonnull;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.util.Internal;

/**
 * The party settings as their files write them ({@link PartySettingsAsset}), folded {@code defaults < pack < owner}:
 * what the owner's {@code mods/ziggfreedcommon/party.json} is decoded over, and what its owner form reads its Default
 * from. {@link PartySettingsConfig} holds the same settings resolved to {@link PartyConfig}, which the party service
 * reads; {@link PartySettingsOwnerLayers} keeps the two in step.
 */
@Internal
public final class PartySettingsAssets extends AbstractKeyedAssetConfig<PartySettingsAsset> {

    private static final PartySettingsAssets INSTANCE = new PartySettingsAssets();

    @Nonnull
    public static PartySettingsAssets getInstance() {
        return INSTANCE;
    }

    private PartySettingsAssets() {
    }
}
