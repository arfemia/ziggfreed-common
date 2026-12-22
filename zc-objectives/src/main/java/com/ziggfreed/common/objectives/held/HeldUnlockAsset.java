package com.ziggfreed.common.objectives.held;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.Internal;

/**
 * A HELD UNLOCK, written as content: {@code Server/ZiggfreedCommon/HeldUnlocks/<Owner>/<Id>.json}. While a player meets
 * its {@code Requires} (a talent's {@code ziggfreedcommon:track_pick}, a quest, a trainer's lesson, a level), they hold
 * what it names: the game's own {@code KnowledgeRequired} crafting recipes of its {@code Recipes} (shown at the bench
 * and craftable only once known), its {@code Flairs} (the cosmetic ids a renderer such as a station's overlay reads)
 * and its {@code Titles} (shown beside their name where titles show); once it no longer holds, they lose them unless
 * another held unlock names them too. So a talent teaches a recipe or opens a flair with one file.
 *
 * <pre>{@code
 * // Server/ZiggfreedCommon/HeldUnlocks/MyMod/My_Fletching.json
 * {
 *   "Recipes": [ "Weapon_Arrow_Crude" ],
 *   "Requires": { "Factors": [ { "Factor": "ziggfreedcommon:track_pick", "Param": "Archery/My_Fletcher", "Min": 1 } ] }
 * }
 * }</pre>
 *
 * <p>An id a held unlock names is held only through held unlocks ({@link HeldUnlocks}): name in one only what no other
 * part of the server gives. A later-loaded pack's same-id file replaces it whole, and the server owner's
 * {@code mods/ziggfreedcommon/held-unlocks.json} merges over it leaf by leaf ({@code Enabled} on the Held Unlocks
 * screen). A file gated on a missing mod through a plain top-level {@code hytale:mod_installed} is dropped at load.
 */
@Internal
public final class HeldUnlockAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, HeldUnlockAsset>> {

    /** Where these files live. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/HeldUnlocks";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable protected Boolean enabled;
    @Nullable protected String[] recipes;
    @Nullable protected String[] flairs;
    @Nullable protected String[] titles;
    @Nullable protected GateSpec requires;
    @Nullable private volatile GateSpec live;
    private volatile boolean lifted;

    public static final AssetBuilderCodec<String, HeldUnlockAsset> CODEC = AssetBuilderCodec.builder(
                    HeldUnlockAsset.class,
                    HeldUnlockAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Set false to switch it off: nobody holds what it names through it, and what no other held "
                    + "unlock names is taken away. True when unauthored. The owner file is the place to flip it.").add()
            .appendInherited(new KeyedCodec<>("Recipes", new ArrayCodec<>(Codec.STRING, String[]::new), false),
                    (a, v) -> a.recipes = v, a -> a.recipes, (a, p) -> a.recipes = p.recipes)
            .metadata(EditorSchema.assetRef(Item.class))
            .documentation("Items whose crafting recipes are known while it holds, by item id: the recipe that makes "
                    + "each (its primary output), which a KnowledgeRequired recipe asks the player to know. None "
                    + "when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Flairs", new ArrayCodec<>(Codec.STRING, String[]::new), false),
                    (a, v) -> a.flairs = v, a -> a.flairs, (a, p) -> a.flairs = p.flairs)
            .documentation("Flair ids unlocked while it holds (what a renderer of flairs, such as a station's "
                    + "overlay, shows). None when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Titles", new ArrayCodec<>(Codec.STRING, String[]::new), false),
                    (a, v) -> a.titles = v, a -> a.titles, (a, p) -> a.titles = p.titles)
            .documentation("Title ids (Server/ZiggfreedCommon/Titles) earned while it holds and taken away once it "
                    + "no longer does. None when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation(StoreGates.DOCUMENTATION + " While it holds, the player holds what this names; once it no "
                    + "longer does, they lose it unless another held unlock names it.").add()
            .build();

    public HeldUnlockAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    /** Whether it is switched on; unauthored means yes. */
    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    /** The recipe item ids it names, trimmed, blanks left out; empty, never null. */
    @Nonnull
    public List<String> recipes() {
        return trimmed(recipes);
    }

    /** The flair ids it names, trimmed, blanks left out; empty, never null. */
    @Nonnull
    public List<String> flairs() {
        return trimmed(flairs);
    }

    /** The title ids it names, trimmed, blanks left out; empty, never null. */
    @Nonnull
    public List<String> titles() {
        return trimmed(titles);
    }

    /** The {@code Requires} block as authored, or null. */
    @Nullable
    public GateSpec requires() {
        return requires;
    }

    /** What of {@code Requires} is asked of the player (mod presence decided at load), or null for nothing. */
    @Nullable
    public GateSpec liveRequires() {
        if (!lifted) {
            live = StoreGates.live(requires);
            lifted = true;
        }
        return live;
    }

    @Nonnull
    private static List<String> trimmed(@Nullable String[] raw) {
        List<String> out = new ArrayList<>();
        if (raw != null) {
            for (String one : raw) {
                if (one != null && !one.isBlank()) {
                    out.add(one.trim());
                }
            }
        }
        return out;
    }
}
