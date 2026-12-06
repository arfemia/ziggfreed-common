package com.ziggfreed.common.npc.placement.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.asset.AssetMergeAdapter;
import com.ziggfreed.common.validation.Finding;
import com.ziggfreed.common.validation.Severity;

/**
 * An owner's save over a pack's placement (a screen writes one leaf, such as a trainer's {@code Trainer.Takes}) is read
 * once per pack the store loads, the first times before the pack that ships the placement: it waits for that pack
 * rather than standing as a placement with nothing to place and nowhere to stand, then reads every other leaf from it.
 * This bit (NO_IDENTITY and NO_ANCHOR at every fold before the pack loaded), so it is held here.
 */
class NpcPlacementOwnerBodyTest {

    private static final String PACK_TRAINER = "{ \"Identity\": { \"Role\": \"Zc_Sawyer\" },"
            + " \"Anchor\": { \"Coords\": { \"X\": 1.0, \"Y\": 2.0, \"Z\": 3.0 } },"
            + " \"Lifecycle\": { \"KeepAlive\": true, \"Respawn\": true },"
            + " \"Trainer\": { \"Tracks\": [ \"Felling\" ] } }";

    /** The engine map with its pack-loading door opened, as the load event hands it over. */
    private static final class PackMap extends DefaultAssetMap<String, NpcPlacementAsset> {

        PackMap load(String id, String json) throws IOException {
            NpcPlacementAsset asset = NpcPlacementAsset.CODEC.decodeAndInheritJsonAsset(
                    RawJsonReader.fromJsonString(json), null,
                    new AssetExtraInfo<>(new AssetExtraInfo.Data(NpcPlacementAsset.class, id, null)));
            putAll("Ziggfreed:StationsPack", NpcPlacementAsset.CODEC, Map.of(id, asset),
                    Map.of(id, Path.of("StationsPack", id + ".json")), Map.of(id, Set.of()));
            return this;
        }
    }

    @TempDir
    Path dir;

    @BeforeEach
    void anOwnerFileWritingOneLeafOfATrainerAndOneOfAPlacementNoPackShips() throws IOException {
        Path file = Files.writeString(dir.resolve("npc-placements.json"), "{"
                + " \"Zc_Trainer_Sawyer\": { \"Trainer\": { \"Takes\": [ { \"From\": \"Zc_Trainer_Gathering\","
                + " \"Tracks\": [ \"Felling\" ] } ] } },"
                + " \"Zc_Gone\": { \"Limits\": { \"MaxPerWorld\": 2 } },"
                + " \"Zc_Owner_Guard\": { \"Identity\": { \"Role\": \"Zc_Guard\" } } }", StandardCharsets.UTF_8);
        NpcPlacementOverrides.getInstance().setFile(file);
    }

    @AfterEach
    void restore() {
        NpcPlacementOverrides.getInstance().setFile(Path.of("mods", "ziggfreedcommon", "npc-placements.json"));
        NpcPlacementConfig.getInstance().mergePackLayer(Map.of());
        NpcPlacementConfig.getInstance().mergeOwnerLayer(Map.of());
    }

    /** Fold the packs loaded so far and apply the owner file, exactly as the placement store's load handler does. */
    private static void fold(PackMap packs) {
        NpcPlacementConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate("NpcPlacements", packs,
                p -> NpcPlacementAsset.Requires.missingMod(p.getRequires())));
        NpcPlacementOverrides.getInstance().applyOwnerLayer();
    }

    private static boolean names(List<Finding> findings, String id) {
        return findings.stream().anyMatch(f -> f.sourceId().equalsIgnoreCase(id));
    }

    @Test
    void aChangeReadBeforeItsPackWaitsThenReadsEveryOtherLeafFromThePacksPlacement() throws IOException {
        PackMap packs = new PackMap().load("Zc_Other", "{ \"Identity\": { \"Role\": \"Zc_Other\" } }");
        fold(packs);

        NpcPlacementConfig config = NpcPlacementConfig.getInstance();
        assertNull(config.resolve("zc_trainer_sawyer"), "before its pack loads the change stands as nothing");
        assertFalse(names(config.auditFileLocal(), "zc_trainer_sawyer"),
                "so no fold reports it as a placement with nothing to place: " + config.auditFileLocal());

        fold(packs.load("Zc_Trainer_Sawyer", PACK_TRAINER));

        NpcPlacementAsset sawyer = config.resolve("zc_trainer_sawyer");
        assertNotNull(sawyer);
        assertEquals("Zc_Sawyer", sawyer.getIdentity().getRole(), "the pack's role");
        assertNotNull(sawyer.getAnchor().getCoords(), "the pack's anchor");
        assertTrue(sawyer.getLifecycle().effectiveKeepAlive() && sawyer.getLifecycle().effectiveRespawn(),
                "the pack's lifecycle");
        assertEquals(List.of("Felling"), sawyer.getTrainer().tracks(), "the pack's tracks");
        assertEquals(1, sawyer.getTrainer().takes().size(), "and the owner's one leaf");
        assertFalse(names(config.auditFileLocal(), "zc_trainer_sawyer"), "a whole placement: " + config.auditFileLocal());
    }

    @Test
    void theOwnersOwnWholePlacementStillStandsWithNothingBelowIt() throws IOException {
        fold(new PackMap().load("Zc_Other", "{ \"Identity\": { \"Role\": \"Zc_Other\" } }"));

        assertEquals("Zc_Guard", NpcPlacementConfig.getInstance().resolve("zc_owner_guard").getIdentity().getRole());
    }

    @Test
    void theLateAuditNamesAChangeNoPackShipsAndDescribesALaidOne() throws IOException {
        fold(new PackMap().load("Zc_Trainer_Sawyer", PACK_TRAINER));

        List<Finding> audit = NpcPlacementOverrides.getInstance().audit();
        Finding gone = audit.stream().filter(f -> f.sourceId().equals("zc_gone")).findFirst().orElseThrow();
        assertEquals(NpcPlacementOverrides.OWNER_ENTRY_NO_PLACEMENT, gone.code());
        assertEquals(Severity.WARNING, gone.severity());
        Finding laid = audit.stream().filter(f -> f.sourceId().equals("zc_trainer_sawyer")).findFirst().orElseThrow();
        assertEquals(NpcPlacementOverrides.OWNER_ENTRY, laid.code());
        assertEquals(Severity.INFO, laid.severity());
        assertTrue(laid.message().contains("Trainer.Takes=[") && laid.message().contains("Zc_Trainer_Gathering")
                && laid.message().contains("role Zc_Sawyer") && laid.message().contains("anchor Coords"),
                laid.message());
        assertFalse(names(audit, "zc_owner_guard"),"the owner's own placement is audited as any placement: " + audit);
    }
}
