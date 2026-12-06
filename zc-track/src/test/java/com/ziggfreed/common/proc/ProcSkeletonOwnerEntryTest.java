package com.ziggfreed.common.proc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;

/**
 * An owner entry in procs.json on a proc skeleton keeps the skeleton's {@code Abstract}, which is never inherited: the
 * owner's leaf lands, and the skeleton still never runs as a proc of its own (a pick's owner entry keeps its lineage
 * the same way).
 */
class ProcSkeletonOwnerEntryTest {

    private static final String ID = "Your_Signature_Skeleton";

    @Test
    void anOwnerEntryOnASkeleton_keepsItsAbstract_soItNeverRuns() throws IOException {
        ProcConfig config = ProcConfig.getInstance();
        Map<String, ProcAsset> pack = config.packLayer();
        Map<String, ProcAsset> owner = config.ownerLayer();
        try {
            ProcAsset skeleton = decode("{ \"Abstract\": true, \"Trigger\": \"Hit\" }", null);
            config.mergePackLayer(Map.of(ID, skeleton));
            ProcAsset entry = decode("{ \"Order\": 5 }", skeleton);
            assertFalse(entry.isAbstract(), "Abstract is never inherited, so the entry alone would run");

            config.mergeOwnerLayer(Map.of(ID, entry));

            ProcAsset resolved = config.resolve(ID);
            assertTrue(resolved.isAbstract(), "the owner entry keeps the skeleton's Abstract");
            assertEquals(5, resolved.order(), "and the owner's own leaf still lands");
            assertTrue(config.forTrigger(ProcTrigger.HIT).isEmpty(), "so the skeleton never runs");
        } finally {
            config.mergePackLayer(pack);
            config.mergeOwnerLayer(owner);
        }
    }

    private static ProcAsset decode(String json, ProcAsset parent) throws IOException {
        return ProcAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), parent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(ProcAsset.class, ID, null)));
    }
}
