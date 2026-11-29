package com.ziggfreed.common.track.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;

/**
 * The parent refold (a structural seam: without it an owner's edit of a ladder written once on a parent reaches no
 * track): an owner entry on a parent track reaches every track whose file names it, each child's own leaves still
 * winning; an owner entry on a child decodes over that in turn; a consumer's contribution lands over the packs' answer
 * under the owner file; and with no word nothing under the owner changes. Every id and number is the test's own.
 */
class TrackParentRefoldTest {

    private static final String PARENT = "Test_Refold_Base";
    private static final String PLAIN = "Test_Refold_Plain";
    private static final String OWN = "Test_Refold_Own";

    private static final String PARENT_FILE = "{ \"Enabled\": false, \"Curve\": \"Skill_Hybrid\", \"Unlocks\": ["
            + " { \"Id\": \"cache\", \"At\": [ 25 ], \"Rewards\": [ { \"Kind\": \"Item\", \"Params\": { \"Item\":"
            + " \"Test_Bar\", \"Count\": \"2\" } } ] },"
            + " { \"Id\": \"cape\", \"At\": [ 100 ], \"Rewards\": [ { \"Kind\": \"Item\", \"Params\": { \"Item\":"
            + " \"Test_Cape\" } } ] } ] }";
    private static final String PLAIN_FILE = "{ \"Parent\": \"" + PARENT + "\", \"Enabled\": true, \"Order\": 4 }";
    private static final String OWN_FILE = "{ \"Parent\": \"" + PARENT + "\", \"Enabled\": true,"
            + " \"Unlocks\": [ { \"Id\": \"cache\", \"At\": [ 30 ] }, { \"Id\": \"cape\", \"Enabled\": false } ] }";

    @TempDir
    Path ownerDir;

    private Map<String, TrackAsset> packBefore;

    @BeforeEach
    void foldAFamily() throws IOException {
        packBefore = TrackConfig.getInstance().packLayer();
        TrackAsset noParent = null;
        TrackAsset parent = decode(PARENT_FILE, PARENT, null, noParent);
        Map<String, TrackAsset> pack = new LinkedHashMap<>();
        pack.put(PARENT, parent);
        pack.put(PLAIN, decode(PLAIN_FILE, PLAIN, PARENT, parent));
        pack.put(OWN, decode(OWN_FILE, OWN, PARENT, parent));
        Map<String, String> files = Map.of(PARENT, PARENT_FILE, PLAIN, PLAIN_FILE, OWN, OWN_FILE);
        TrackConfig.getInstance().setFileBodies(track -> parse(files.get(track.getId())));
        TrackConfig.getInstance().mergePackLayer(pack);
        TrackOwnerLayers.setDirectory(ownerDir);
        TrackOwnerLayers.reload();
    }

    @AfterEach
    void putTheStoreBack() {
        TrackConfig.getInstance().contribute("test-refold", Map.of());
        TrackConfig.getInstance().setFileBodies(null);
        TrackOwnerLayers.setDirectory(TrackOwnerLayers.DEFAULT_DIRECTORY);
        TrackConfig.getInstance().mergePackLayer(packBefore);
        TrackOwnerLayers.reload();
    }

    @Test
    void anOwnerEntryOnTheParentReachesEveryChildAndTheChildsOwnRowsStillWin() throws IOException {
        assertTrue(paysAt(PLAIN, "cache", 25), "no word: the child reads the parent's row");
        write("{ \"" + PARENT + "\": { \"Unlocks\": [ { \"Id\": \"cache\", \"At\": [ 40 ] },"
                + " { \"Id\": \"cape\", \"Rewards\": [ { \"Kind\": \"Item\", \"Params\": { \"Item\": \"Test_Cape_New\" }"
                + " } ] } ] } }");

        assertTrue(paysAt(PLAIN, "cache", 40), "the parent's moved row reaches the child");
        assertFalse(paysAt(PLAIN, "cache", 25));
        assertTrue(rewardsOf(PLAIN, "cape").contains("Test_Cape_New"), "and what a row pays");
        assertTrue(rewardsOf(PLAIN, "cache").contains("Test_Bar"), "a leaf the entry leaves out stays the parent's");
        assertEquals(4, TrackConfig.getInstance().resolve(PLAIN).order(), "the child's own leaves stay");

        assertTrue(paysAt(OWN, "cache", 30), "a child that moved the row itself keeps its own levels");
        assertTrue(rewardsOf(OWN, "cache").contains("Test_Bar"));
        assertTrue(row(OWN, "cape") == null, "and its own switch: its cape stays off");
        assertEquals(PARENT, TrackConfig.getInstance().resolve(PLAIN).parentId(), "the child still names its parent");
    }

    @Test
    void anOwnerEntryOnAChildDecodesOverTheRefold() throws IOException {
        write("{ \"" + PARENT + "\": { \"Unlocks\": [ { \"Id\": \"cache\", \"At\": [ 40 ] } ] },"
                + " \"" + PLAIN + "\": { \"Unlocks\": [ { \"Id\": \"extra\", \"At\": [ 60 ], \"Rewards\": [ { \"Kind\":"
                + " \"Item\", \"Params\": { \"Item\": \"Test_Gem\" } } ] } ] } }");

        assertTrue(paysAt(PLAIN, "cache", 40), "the parent's word reaches the child under the child's own entry");
        assertTrue(paysAt(PLAIN, "extra", 60), "and the child's entry adds its row");
        TrackAsset below = TrackConfig.getInstance().resolveBelowOwner(PLAIN);
        assertNotNull(below);
        assertTrue(below.unlocks().stream().anyMatch(r -> r.key().equals("cache") && r.paysAt(40)),
                "what the child's entry decodes against is the refold");
    }

    @Test
    void aContributionLandsUnderTheOwnerFile() throws IOException {
        JsonObject body = parse("{ \"Unlocks\": [ { \"Id\": \"level_15\", \"At\": [ 15 ], \"Rewards\": [ { \"Kind\":"
                + " \"Item\", \"Params\": { \"Item\": \"Test_Pack_Gift\" } } ] } ] }");
        TrackConfig.getInstance().contribute("test-refold", Map.of(PLAIN, body));
        assertTrue(paysAt(PLAIN, "level_15", 15), "the contribution's row merges into the track's own");
        assertTrue(paysAt(PLAIN, "cache", 25), "every other row kept");

        write("{ \"" + PLAIN + "\": { \"Unlocks\": [ { \"Id\": \"level_15\", \"Enabled\": false } ] } }");
        assertTrue(row(PLAIN, "level_15") == null, "the owner file switches the contributed row off");

        TrackConfig.getInstance().contribute("test-refold", Map.of());
        write("{}");
        assertTrue(row(PLAIN, "level_15") == null, "withdrawn, the row is gone");
    }

    @Test
    void anEntryForATrackNotLoadedWaitsAndLandsWhenItLoads() throws IOException {
        write("{ \"Test_Refold_Later\": { \"Unlocks\": [ { \"Id\": \"level_15\", \"At\": [ 15 ], \"Rewards\": [ {"
                + " \"Kind\": \"Item\", \"Params\": { \"Item\": \"Test_Gem\" } } ] } ] } }");
        assertTrue(TrackConfig.getInstance().resolve("Test_Refold_Later") == null,
                "rows for a track nobody ships make no track of their own (no Curve, nothing to climb)");

        Map<String, TrackAsset> pack = new LinkedHashMap<>(TrackConfig.getInstance().packLayer());
        TrackAsset parent = pack.get(PARENT.toLowerCase(Locale.ROOT));
        String later = "{ \"Parent\": \"" + PARENT + "\", \"Enabled\": true }";
        pack.put("Test_Refold_Later", decode(later, "Test_Refold_Later", PARENT, parent));
        TrackConfig.getInstance().setFileBodies(track -> parse(track.getId().equals("Test_Refold_Later") ? later
                : track.getId().equals(PLAIN) ? PLAIN_FILE : track.getId().equals(OWN) ? OWN_FILE : PARENT_FILE));
        TrackConfig.getInstance().mergePackLayer(pack);
        TrackOwnerLayers.reload();
        assertTrue(paysAt("Test_Refold_Later", "level_15", 15), "the track loads, and the waiting rows land on it");
        assertTrue(paysAt("Test_Refold_Later", "cache", 25), "over what it takes from its parent");
    }

    private void write(@Nonnull String json) throws IOException {
        Files.writeString(ownerDir.resolve(TrackOwnerLayers.FILE), json, StandardCharsets.UTF_8);
        TrackOwnerLayers.reload();
    }

    private static boolean paysAt(@Nonnull String track, @Nonnull String key, int level) {
        TrackAsset.Unlock row = row(track, key);
        return row != null && row.paysAt(level);
    }

    @Nonnull
    private static String rewardsOf(@Nonnull String track, @Nonnull String key) {
        TrackAsset.Unlock row = row(track, key);
        StringBuilder out = new StringBuilder();
        if (row != null) {
            row.rewards().forEach(spec -> out.append(spec.paramOr("item", "")).append(' '));
        }
        return out.toString();
    }

    @Nullable
    private static TrackAsset.Unlock row(@Nonnull String track, @Nonnull String key) {
        TrackAsset asset = TrackConfig.getInstance().resolve(track);
        if (asset == null) {
            return null;
        }
        for (TrackAsset.Unlock row : asset.unlocks()) {
            if (row.key().equals(key)) {
                return row;
            }
        }
        return null;
    }

    @Nonnull
    private static TrackAsset decode(@Nonnull String json, @Nonnull String id, @Nullable String parentId,
            @Nullable TrackAsset parent) throws IOException {
        JsonObject body = parse(json);
        body.remove("Parent");
        return TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(body.toString()), parent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, id, parentId)));
    }

    @Nullable
    private static JsonObject parse(@Nullable String json) {
        return json == null ? null : JsonParser.parseString(json).getAsJsonObject();
    }
}
