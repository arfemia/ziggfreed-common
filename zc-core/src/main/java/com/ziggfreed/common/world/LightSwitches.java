package com.ziggfreed.common.world;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent;
import com.hypixel.hytale.assetstore.map.BlockTypeAssetMap;
import com.hypixel.hytale.assetstore.map.IndexedLookupTableAssetMap;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.HytaleAssetStore;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.StateData;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.ChangeStateInteraction;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * Lets a world's gameplay config switch off the press-F of every lamp. The engine drops both the use and its prompt for a
 * root interaction whose tag the config lists in {@code World.BlockedRootInteractionTags}, but a lamp's own Use carries no
 * tag. So each time blocks load, the Use of every block that gives light, in any state, and does nothing but change its
 * state is tagged {@code ZigUse=LightSwitch}, whichever pack ships it. A world keeps its lamps as they stand with:
 *
 * <pre>{@code
 * "World": { "BlockedRootInteractionTags": ["ZigUse=LightSwitch"] }
 * }</pre>
 *
 * <p>The tag alone changes nothing in a world that does not list it. A light with a longer use (a bench, a door, a
 * gateway) is never tagged; a root interaction that writes the tag in its own {@code Tags} is blocked the same way.
 */
@Internal
public final class LightSwitches {

    /** The tag as a gameplay config names it. */
    public static final String BLOCKED_TAG = "ZigUse=LightSwitch";

    private static final Map<String, String[]> TAGS = Map.of("ZigUse", new String[] {"LightSwitch"});

    private LightSwitches() {
    }

    /**
     * Tags the lamps among the blocks just loaded. Runs inside the block store's own load, once the blocks' Use roots are
     * in, so a joining player's root interactions carry the tag; players already online are sent the changed ones.
     */
    public static void onBlocksLoaded(
            @Nonnull LoadedAssetsEvent<String, BlockType, BlockTypeAssetMap<String, BlockType>> event) {
        try {
            int index = AssetRegistry.getOrCreateTagIndex(BLOCKED_TAG);
            Map<String, RootInteraction> tagged = new LinkedHashMap<>();
            for (BlockType block : event.getLoadedAssets().values()) {
                RootInteraction use = givesLight(block) ? useOf(block) : null;
                AssetExtraInfo.Data data = use == null ? null : use.getData();
                if (data != null && !data.getExpandedTagIndexes().contains(index) && onlyChangesState(use)) {
                    data.putTags(TAGS);
                    tagged.put(use.getId(), use);
                }
            }
            if (!tagged.isEmpty() && RootInteraction.getAssetStore() instanceof HytaleAssetStore<String, RootInteraction,
                    IndexedLookupTableAssetMap<String, RootInteraction>> store) {
                store.broadcastUpdate(tagged);
            }
        } catch (Throwable t) {
            SafeLog.warn("[world] the lamps' use could not be tagged, so a world that blocks it still lets players switch"
                    + " them", t);
        }
    }

    private static boolean givesLight(@Nonnull BlockType block) {
        if (block.getLight() != null) {
            return true;
        }
        BlockType base = block.getBlockForState(StateData.NULL_STATE_ID);
        if (base != null && base.getLight() != null) {
            return true;
        }
        StateData states = block.getState();
        Set<String> names = states == null ? null : states.getStateNames();
        if (names == null) {
            return false;
        }
        for (String name : names) {
            BlockType state = block.getBlockForState(name);
            if (state != null && state.getLight() != null) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static RootInteraction useOf(@Nonnull BlockType block) {
        Map<InteractionType, String> interactions = block.getInteractions();
        String root = interactions == null ? null : interactions.get(InteractionType.Use);
        return root == null ? null : RootInteraction.getAssetMap().getAsset(root);
    }

    private static boolean onlyChangesState(@Nonnull RootInteraction use) {
        String[] steps = use.getInteractionIds();
        if (steps == null || steps.length == 0) {
            return false;
        }
        for (String step : steps) {
            if (!(Interaction.getAssetMap().getAsset(step) instanceof ChangeStateInteraction)) {
                return false;
            }
        }
        return true;
    }
}
