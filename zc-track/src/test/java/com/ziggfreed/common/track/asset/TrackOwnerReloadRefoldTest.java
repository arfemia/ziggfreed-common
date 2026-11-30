package com.ziggfreed.common.track.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;
import com.ziggfreed.common.progress.asset.GeneratorAxisAsset;
import com.ziggfreed.common.progress.asset.GeneratorRows;
import com.ziggfreed.common.progress.asset.GeneratorSpec;

/**
 * A server owner's edit of a track (its cap or its prestige, saved through the owner file, which reads again with no
 * asset load event) writes every generated family again at once, so an offer a cap or a prestige switches on or off
 * follows the edit without a restart.
 */
class TrackOwnerReloadRefoldTest {

    /** A generator type of this test's own, so no real store's re-fold is replaced. */
    private abstract static class YourGenerator implements GeneratorSpec {
        @Override
        public String generatorId() {
            return "";
        }

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Nullable
        @Override
        public String getBase() {
            return null;
        }

        @Nullable
        @Override
        public String getIdPattern() {
            return null;
        }

        @Nonnull
        @Override
        public GeneratorAxisAsset[] axesOrEmpty() {
            return new GeneratorAxisAsset[0];
        }

        @Nullable
        @Override
        public JsonObject getChild() {
            return null;
        }
    }

    @Test
    void reloadingTheOwnerFileRefoldsTheGeneratedFamilies(@TempDir Path dir) {
        Path before = TrackOwnerLayers.directory();
        AtomicInteger refolds = new AtomicInteger();
        try {
            TrackOwnerLayers.setDirectory(dir);
            GeneratorRows.onRefold(YourGenerator.class, refolds::incrementAndGet);

            TrackOwnerLayers.reload();

            assertEquals(1, refolds.get(), "a reload of tracks.json expands the registered families again");
        } finally {
            TrackOwnerLayers.setDirectory(before);
        }
    }
}
