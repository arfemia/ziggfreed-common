package com.ziggfreed.common.pack;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.common.semver.Semver;
import com.ziggfreed.common.asset.EditorSchema;

/**
 * The oldest version of a companion asset pack a mod works with, at
 * {@code Server/ZiggfreedCommon/PackFloors/<Owner>/<Id>.json}: a mod ships one file per companion pack it outgrew,
 * and a server that installs the mod but keeps an older copy of that pack runs none of the old pack's content.
 *
 * <pre>{@code
 * {
 *   "Pack": "Group:CompanionPack",          // the pack as the engine names it: its manifest's Group:Name
 *   "Floor": "3.0.0",                        // the first version the mod works with
 *   "Title": "mymod.packs.companion",        // what an owner calls the pack (a lang key)
 *   "Line": "mymod.packs.companion.below"    // what an owner should know while it is older (a lang key)
 * }
 * }</pre>
 *
 * <p>The engine checks no version between asset packs (a pack's dependency on another only orders the load), so an
 * old pack loads beside the mod that outgrew it and pays its old content into the new version. Below its floor the
 * pack is left out of the server as it starts ({@code PackFloors}): nothing it ships loads anywhere, and nothing in
 * its file or in a player's save is touched, so it comes back whole when the owner installs the floor or rolls the
 * mod back. One warning at boot and one chat line to each operator who joins say which pack, its version, the floor and
 * the line. A pre-release of the floor counts as the floor; a pack whose version cannot be read is below it.
 *
 * <p>The owner file {@code mods/ziggfreedcommon/pack-floors.json} (the owner menu's Pack Floors screen writes it)
 * switches a floor off with {@code "LeaveOut": false}: the old pack's content then runs, as it would with no floor.
 * Either way takes effect at the next start, since the engine settles its packs once, before anything loads.
 */
public final class PackFloorAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, PackFloorAsset>> {

    /** The store's content path. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/PackFloors";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable protected String pack;
    @Nullable protected String floor;
    @Nullable protected String title;
    @Nullable protected String line;
    @Nullable protected Boolean leaveOut;

    public static final AssetBuilderCodec<String, PackFloorAsset> CODEC = AssetBuilderCodec.builder(
                    PackFloorAsset.class,
                    PackFloorAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Pack", Codec.STRING, false),
                    (a, v) -> a.pack = v, a -> a.pack, (a, p) -> a.pack = p.pack)
            .documentation("The companion pack as the engine names it: its manifest's Group and Name joined by a "
                    + "colon (Group:Name), matched whatever its case.").add()
            .appendInherited(new KeyedCodec<>("Floor", Codec.STRING, false),
                    (a, v) -> a.floor = v, a -> a.floor, (a, p) -> a.floor = p.floor)
            .documentation("The first version of that pack this mod works with, as major.minor.patch (3.0.0). A "
                    + "pre-release of it counts as it; an older version, or one whose version cannot be read, is "
                    + "below it.").add()
            .appendInherited(new KeyedCodec<>("Title", Codec.STRING, false),
                    (a, v) -> a.title = v, a -> a.title, (a, p) -> a.title = p.title)
            .documentation("A localization key naming the pack as an owner knows it, read on the owner screen, the "
                    + "boot warning and the operators' chat line. Unauthored reads the pack's engine name.").add()
            .appendInherited(new KeyedCodec<>("Line", Codec.STRING, false),
                    (a, v) -> a.line = v, a -> a.line, (a, p) -> a.line = p.line)
            .documentation("A localization key for what an owner should know while the pack is below its floor (what "
                    + "waits, what to keep), added to the boot warning and the operators' chat line. Optional.").add()
            .appendInherited(new KeyedCodec<>("LeaveOut", Codec.BOOLEAN, false),
                    (a, v) -> a.leaveOut = v, a -> a.leaveOut, (a, p) -> a.leaveOut = p.leaveOut)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("True (the default) leaves a pack below its floor out of the server as it starts: none of "
                    + "its content loads. False runs its old content anyway, as if this file did not exist. Takes "
                    + "effect at the next start.").add()
            .build();

    public PackFloorAsset() {
    }

    /** Java-side factory (a test); sets the same fields the codec fills. */
    @Nonnull
    public static PackFloorAsset of(@Nonnull String id, @Nullable String pack, @Nullable String floor,
            @Nullable Boolean leaveOut) {
        PackFloorAsset asset = new PackFloorAsset();
        asset.id = id;
        asset.pack = pack;
        asset.floor = floor;
        asset.leaveOut = leaveOut;
        return asset;
    }

    @Override
    public String getId() {
        return id;
    }

    /** The companion pack's engine name, trimmed, or null when unwritten. */
    @Nullable
    public String pack() {
        return pack == null || pack.isBlank() ? null : pack.trim();
    }

    /** The floor as written, trimmed, or null when unwritten. */
    @Nullable
    public String floorText() {
        return floor == null || floor.isBlank() ? null : floor.trim();
    }

    /** The floor read as a version, or null when unwritten or not a version. */
    @Nullable
    public Semver floor() {
        return PackFloorRule.parse(floorText());
    }

    /** The lang key naming the pack, or null to read its engine name. */
    @Nullable
    public String title() {
        return title == null || title.isBlank() ? null : title.trim();
    }

    /** The lang key of what an owner should know below the floor, or null for none. */
    @Nullable
    public String line() {
        return line == null || line.isBlank() ? null : line.trim();
    }

    /** Does a pack below this floor stay out of the server? True unless written false. */
    public boolean leavesOut() {
        return !Boolean.FALSE.equals(leaveOut);
    }
}
