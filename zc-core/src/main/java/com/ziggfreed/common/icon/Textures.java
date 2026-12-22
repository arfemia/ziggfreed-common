package com.ziggfreed.common.icon;

import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.asset.common.CommonAssetRegistry;
import com.ziggfreed.common.util.Internal;

/**
 * Does the game ship a Common-rooted texture? Asked once here, by every surface that draws a texture path it read
 * from data, so a picture named in a file that the server lacks falls back the same way everywhere.
 */
@Internal
public final class Textures {

    private Textures() {
    }

    /**
     * Does the game ship this Common-rooted texture ({@code "UI/StatusEffects/Burn.png"}), or its {@code @2x} twin?
     * The engine's own rule for a UI picture ({@code CommonAssetValidator}: a missing {@code X.png} is fine when
     * {@code X@2x.png} ships). False for a blank path, and in a JVM with no asset registry.
     */
    public static boolean ships(@Nullable String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        try {
            String unix = path.trim().replace('\\', '/');
            return CommonAssetRegistry.hasCommonAsset(unix) || (unix.endsWith(".png")
                    && CommonAssetRegistry.hasCommonAsset(unix.substring(0, unix.length() - 4) + "@2x.png"));
        } catch (Throwable t) {
            return false;
        }
    }
}
