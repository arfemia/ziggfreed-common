package com.ziggfreed.common.asset;

import static com.ziggfreed.common.asset.AssetMergeAdapterKeepTest.MISSING_MOD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.ziggfreed.common.asset.AssetMergeAdapterKeepTest.PackMap;
import com.ziggfreed.common.asset.AssetMergeAdapterKeepTest.Probe;
import com.ziggfreed.common.factor.ModGates;

/**
 * An owner entry decodes under the spelling of the pack entry it reads over, so a line naming it reads as the pack
 * writes it (Old_Mill, never old_mill), whatever case the owner's file keys it by; it still resolves by any casing, and an
 * id only the owner's file holds keeps the lower-cased id it always had.
 */
class OwnerEntrySpellingTest {

    private static final class ProbeConfig extends AbstractKeyedAssetConfig<Probe> {

        ProbeConfig() {
            super("Probes");
        }
    }

    @TempDir
    Path dir;

    @AfterEach
    void restore() {
        ModGates.useProbeForTests(null);
    }

    @Test
    void anOwnerEntryOverAPackEntryTakesThePackEntrysSpellingAndStillResolvesByAnyCase() throws IOException {
        ModGates.useProbeForTests(param -> 1.0);
        ProbeConfig config = new ProbeConfig();
        PackMap packs = new PackMap().load("Harvest_Feast_Job", "{}");
        Path ownerFile = Files.writeString(dir.resolve("probes.json"), "{"
                + " \"harvest_feast_job\": { },"
                + " \"Owner_Own_Job\": { } }", StandardCharsets.UTF_8);

        config.mergePackLayer(AssetMergeAdapter.gate("Probes", packs, MISSING_MOD));
        OwnerLayerReader.apply("probe", ownerFile, Probe.class, Probe.CODEC, config, "probe", MISSING_MOD);

        Probe retuned = config.resolve("harvest_feast_job");
        assertNotNull(retuned, "an owner file keyed by the lower-cased id still lands on the pack's entry");
        assertEquals("Harvest_Feast_Job", retuned.getId(), "it reads under the pack entry's own spelling");
        assertEquals("Harvest_Feast_Job", config.resolve("HARVEST_FEAST_JOB").getId(), "matched without case");
        assertEquals("owner_own_job", config.resolve("Owner_Own_Job").getId(),
                "an id only the owner's file holds keeps the id it always had");
    }

    @Test
    void theSpellingIsThePackEntrysOnlyForTheSameId() {
        Probe pack = new Probe();
        pack.id = "Old_Mill";

        assertEquals("Old_Mill", OwnerLayerReader.spelledAs(pack, "old_mill"));
        assertEquals("old_mill", OwnerLayerReader.spelledAs(null, "old_mill"), "nothing under it: the key as read");
        assertEquals("new_mill", OwnerLayerReader.spelledAs(pack, "new_mill"), "a base of another id lends no spelling");
    }
}
