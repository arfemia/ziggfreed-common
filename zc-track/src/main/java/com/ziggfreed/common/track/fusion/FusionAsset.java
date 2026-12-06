package com.ziggfreed.common.track.fusion;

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
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.track.TrackKey;

/**
 * One authored fusion, at {@code Server/ZiggfreedCommon/Fusions/<Owner>/<Id>.json}: two abilities a player knows that
 * become one ability on one button once they fuse them in a fusion slot (a slot opens with each prestige rank, the
 * {@code Fusion} group of the track settings). The FILE NAME is the id; the folders are the author's own. A pair no
 * file names still fuses where the settings allow any pair, as the plain chain: the first part, then the second after
 * {@code Fusion.GapMs}. A file is how a pair gets its own name, its own timing and a fused effect.
 *
 * <ul>
 *   <li>{@code Parts}: the two abilities, by the id the mod that owns them gives them, in the order they cast. The
 *       library knows no ability of its own: a mod with abilities fills {@link FusionParts}; with none, a part is a
 *       game {@code RootInteraction} id.</li>
 *   <li>{@code GapMs}: how long the second part waits after the first.</li>
 *   <li>{@code Effects}: what the fusion adds, each at a time from the press ({@code AtMs}): a {@code Cast} (an id the
 *       owning mod casts for free, such as an ability only a chain casts) or an {@code Interaction} (a game
 *       {@code RootInteraction} id).</li>
 *   <li>{@code Cost} and {@code Cooldown}: the fused cast costs and waits the larger of its two parts' plus the
 *       settings' share; {@code ExtraPercent} replaces that share for this pair, and {@code Cooldown.Ms} is the least
 *       it waits (it never lowers the larger part's).</li>
 *   <li>{@code Requires}: what a player must meet to fuse the pair and to cast it (the prestige rank a pair opens at,
 *       through {@code ziggfreedcommon:track_prestige}), on top of an open slot.</li>
 * </ul>
 *
 * <pre>{@code
 * { "Text": { "TitleKey": "yourmod.fusion.leaping_spin.name", "FlavorKey": "yourmod.fusion.leaping_spin.desc" },
 *   "Parts": [ "Your_Leap", "Your_Strike" ], "GapMs": 450,
 *   "Effects": [ { "Cast": "Your_Spin", "AtMs": 350 } ],
 *   "Requires": { "Factors": [ { "Factor": "ziggfreedcommon:track_prestige", "Param": "Your_Track", "Min": 1 } ] } }
 * }</pre>
 *
 * <p>Under the owner file {@code mods/ziggfreedcommon/fusions.json} an owner switches one off, retimes it or changes
 * its share, leaf by leaf (the Fusions screen on {@code /zigadmin}).
 */
public final class FusionAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, FusionAsset>> {

    /** The store's content path; the folders below it are the author's own grouping. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/Fusions";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable protected Boolean enabled;
    @Nullable protected ContentTextAsset text;
    @Nullable protected String icon;
    @Nullable protected Integer order;
    @Nullable protected String[] parts;
    @Nullable protected Long gapMs;
    @Nullable protected Effect[] effects;
    @Nullable protected Share cost;
    @Nullable protected Wait cooldown;
    @Nullable protected GateSpec requires;

    public static final AssetBuilderCodec<String, FusionAsset> CODEC = AssetBuilderCodec.builder(
                    FusionAsset.class,
                    FusionAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether this fusion exists on this server; unauthored means true. False takes its name, "
                    + "timing and effect away: where any pair may be fused its two parts fuse as the plain chain, "
                    + "and where only named pairs may, nobody can fuse them. A slot already holding the pair keeps "
                    + "it.").add()
            .appendInherited(new KeyedCodec<>("Text", ContentTextAsset.CODEC, false),
                    (a, v) -> a.text = v, a -> a.text, (a, p) -> a.text = p.text)
            .documentation("What the fused ability is called (TitleKey) and a line on what it does (FlavorKey), as "
                    + "localization keys in your own lang file. Without a TitleKey it is named after its two "
                    + "parts.").add()
            .appendInherited(new KeyedCodec<>("Icon", Codec.STRING, false),
                    (a, v) -> a.icon = v, a -> a.icon, (a, p) -> a.icon = p.icon)
            .metadata(EditorSchema.assetRef(Item.class))
            .documentation("The item whose picture stands for the fused ability. Without one it shows its first "
                    + "part's.").add()
            .appendInherited(new KeyedCodec<>("Order", Codec.INTEGER, false),
                    (a, v) -> a.order = v, a -> a.order, (a, p) -> a.order = p.order)
            .metadata(EditorSchema.defaultValue(0L))
            .documentation("Where the fusion sorts among the others on a page: lower first, then by id. Of two "
                    + "files naming the same pair, the first in this order counts.").add()
            .appendInherited(new KeyedCodec<>("Parts", Codec.STRING_ARRAY, false),
                    (a, v) -> a.parts = v, a -> a.parts, (a, p) -> a.parts = p.parts)
            .documentation("The two abilities fused, by the id the mod that owns them gives them, in the order they "
                    + "cast: the first at the press, the second GapMs later. A player fusing them in the other "
                    + "order makes the plain chain of that order, never this fusion. Exactly two, never the same "
                    + "one twice.").add()
            .appendInherited(new KeyedCodec<>("GapMs", Codec.LONG, false),
                    (a, v) -> a.gapMs = v, a -> a.gapMs, (a, p) -> a.gapMs = p.gapMs)
            .documentation("How long, in milliseconds, the second part waits after the first. Unauthored, the track "
                    + "settings' Fusion.GapMs.").add()
            .appendInherited(new KeyedCodec<>("Effects", new ArrayCodec<>(Effect.CODEC, Effect[]::new), false),
                    (a, v) -> a.effects = v, a -> a.effects, (a, p) -> a.effects = p.effects)
            .documentation("What the fusion adds beside its two parts, each at its own time from the press: an "
                    + "ability the owning mod casts for free (Cast), or a game RootInteraction (Interaction). Under "
                    + "Parent this list replaces the parent's whole. Leave it out for the two parts alone.").add()
            .appendInherited(new KeyedCodec<>("Cost", Share.CODEC, false),
                    (a, v) -> a.cost = v, a -> a.cost, (a, p) -> a.cost = p.cost)
            .documentation("How much more the fused cast costs than the larger cost of its two parts. Unauthored, "
                    + "the track settings' Fusion.CostPercent.").add()
            .appendInherited(new KeyedCodec<>("Cooldown", Wait.CODEC, false),
                    (a, v) -> a.cooldown = v, a -> a.cooldown, (a, p) -> a.cooldown = p.cooldown)
            .documentation("How much longer the fused cast waits than the longer cooldown of its two parts, and the "
                    + "least it waits at all.").add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation("What a player must meet to fuse this pair and to cast it, beyond an open slot, in the "
                    + "Requires shape quests use: the prestige rank it opens at "
                    + "(ziggfreedcommon:track_prestige), a level, a quest. Leave it out for none.").add()
            .build();

    /** One thing a fusion adds at a time from the press. */
    public static final class Effect {

        @Nullable protected String cast;
        @Nullable protected String interaction;
        @Nullable protected Long atMs;

        public static final BuilderCodec<Effect> CODEC = BuilderCodec.builder(Effect.class, Effect::new)
                .appendInherited(new KeyedCodec<>("Cast", Codec.STRING, false),
                        (o, v) -> o.cast = v, o -> o.cast, (o, p) -> o.cast = p.cast)
                .documentation("An id the mod that owns the parts casts for free at this time: an ability only a "
                        + "chain casts, for one. Write this or Interaction, never both.").add()
                .appendInherited(new KeyedCodec<>("Interaction", Codec.STRING, false),
                        (o, v) -> o.interaction = v, o -> o.interaction, (o, p) -> o.interaction = p.interaction)
                .metadata(EditorSchema.assetRef("RootInteraction"))
                .documentation("A game RootInteraction run on the player at this time: a sound, a burst of "
                        + "particles, a native attack. Write this or Cast, never both.").add()
                .appendInherited(new KeyedCodec<>("AtMs", Codec.LONG, false),
                        (o, v) -> o.atMs = v, o -> o.atMs, (o, p) -> o.atMs = p.atMs)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("When, in milliseconds after the press. 0 when unauthored.").add()
                .build();

        public Effect() {
        }

        /** Java-side factory (a test); sets the same fields the codec fills. */
        @Nonnull
        public static Effect of(@Nullable String cast, @Nullable String interaction, long atMs) {
            Effect e = new Effect();
            e.cast = cast;
            e.interaction = interaction;
            e.atMs = atMs;
            return e;
        }

        /** The id cast, lower case, or null for none. */
        @Nullable
        public String cast() {
            String key = TrackKey.normalize(cast);
            return key.isEmpty() ? null : key;
        }

        /** The RootInteraction id as written (the engine's ids keep their case), or null for none. */
        @Nullable
        public String interaction() {
            return interaction == null || interaction.isBlank() ? null : interaction.trim();
        }

        /** When, in milliseconds after the press, 0 or more. */
        public long atMs() {
            return atMs == null ? 0L : Math.max(0L, atMs);
        }
    }

    /** {@code Cost}: the extra share over the larger part. */
    public static final class Share {

        @Nullable protected Double extraPercent;

        public static final BuilderCodec<Share> CODEC = BuilderCodec.builder(Share.class, Share::new)
                .appendInherited(new KeyedCodec<>("ExtraPercent", Codec.DOUBLE, false),
                        (o, v) -> o.extraPercent = v, o -> o.extraPercent, (o, p) -> o.extraPercent = p.extraPercent)
                .documentation("The extra over the larger part, in percent (10 is a tenth more). Unauthored, the "
                        + "track settings' share.").add()
                .build();

        public Share() {
        }
    }

    /** {@code Cooldown}: the extra share over the longer part, and the least wait. */
    public static final class Wait {

        @Nullable protected Double extraPercent;
        @Nullable protected Long ms;

        public static final BuilderCodec<Wait> CODEC = BuilderCodec.builder(Wait.class, Wait::new)
                .appendInherited(new KeyedCodec<>("ExtraPercent", Codec.DOUBLE, false),
                        (o, v) -> o.extraPercent = v, o -> o.extraPercent, (o, p) -> o.extraPercent = p.extraPercent)
                .documentation("The extra over the longer cooldown of the two parts, in percent. Unauthored, the "
                        + "track settings' share.").add()
                .appendInherited(new KeyedCodec<>("Ms", Codec.LONG, false),
                        (o, v) -> o.ms = v, o -> o.ms, (o, p) -> o.ms = p.ms)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("The least the fused cast waits, in milliseconds: it waits this long when its "
                        + "parts' own cooldowns come to less (two game interactions with none, say), and never less "
                        + "than its parts allow. 0 when unauthored.").add()
                .build();

        public Wait() {
        }
    }

    public FusionAsset() {
    }

    /** Java-side factory (a test); sets the same fields the codec fills. */
    @Nonnull
    public static FusionAsset of(@Nonnull String id, @Nullable String[] parts, @Nullable Long gapMs,
            @Nullable Effect[] effects, @Nullable Double costPercent, @Nullable Double cooldownPercent,
            @Nullable Long cooldownMs) {
        FusionAsset a = new FusionAsset();
        a.id = id;
        a.parts = parts;
        a.gapMs = gapMs;
        a.effects = effects;
        if (costPercent != null) {
            a.cost = new Share();
            a.cost.extraPercent = costPercent;
        }
        if (cooldownPercent != null || cooldownMs != null) {
            a.cooldown = new Wait();
            a.cooldown.extraPercent = cooldownPercent;
            a.cooldown.ms = cooldownMs;
        }
        return a;
    }

    @Override
    public String getId() {
        return id;
    }

    /** Is the fusion switched on? Unauthored means true. */
    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    @Nullable
    public ContentTextAsset getText() {
        return text;
    }

    /** The localization key the fused ability is named by, or null. */
    @Nullable
    public String titleKey() {
        String key = text == null ? null : text.getTitleKey();
        return key == null || key.isBlank() ? null : key.trim();
    }

    /** The localization key of the line on what it does, or null. */
    @Nullable
    public String flavorKey() {
        String key = text == null ? null : text.getFlavorKey();
        return key == null || key.isBlank() ? null : key.trim();
    }

    /** The item standing for the fused ability, or null. */
    @Nullable
    public String icon() {
        return icon == null || icon.isBlank() ? null : icon.trim();
    }

    public int order() {
        return order == null ? 0 : order;
    }

    /** The parts as written, each lower-cased, blanks left out. */
    @Nonnull
    public List<String> parts() {
        if (parts == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>(parts.length);
        for (String part : parts) {
            String key = TrackKey.normalize(part);
            if (!key.isEmpty()) {
                out.add(key);
            }
        }
        return List.copyOf(out);
    }

    /** Does this file name two distinct parts, the shape a fusion needs? */
    public boolean hasPair() {
        List<String> p = parts();
        return p.size() == 2 && !p.get(0).equals(p.get(1));
    }

    /** The first part, lower case, or null when the file does not name a pair. */
    @Nullable
    public String first() {
        return hasPair() ? parts().get(0) : null;
    }

    /** The second part, lower case, or null when the file does not name a pair. */
    @Nullable
    public String second() {
        return hasPair() ? parts().get(1) : null;
    }

    /** The authored wait before the second part, or null for the settings'. */
    @Nullable
    public Long gapMs() {
        return gapMs == null ? null : Math.max(0L, gapMs);
    }

    /** The effects, in authored order, a null row left out. */
    @Nonnull
    public List<Effect> effects() {
        if (effects == null || effects.length == 0) {
            return List.of();
        }
        List<Effect> out = new ArrayList<>(effects.length);
        for (Effect e : effects) {
            if (e != null) {
                out.add(e);
            }
        }
        return List.copyOf(out);
    }

    /** The authored cost share, or null for the settings'. */
    @Nullable
    public Double costPercent() {
        return cost == null || cost.extraPercent == null || cost.extraPercent.isNaN() ? null
                : Math.max(0.0, cost.extraPercent);
    }

    /** The authored cooldown share, or null for the settings'. */
    @Nullable
    public Double cooldownPercent() {
        return cooldown == null || cooldown.extraPercent == null || cooldown.extraPercent.isNaN() ? null
                : Math.max(0.0, cooldown.extraPercent);
    }

    /** The least the fused cast waits, in milliseconds, 0 for no floor. */
    public long cooldownFloorMs() {
        return cooldown == null || cooldown.ms == null ? 0L : Math.max(0L, cooldown.ms);
    }

    /** The {@code Requires} block as written, or null for none. */
    @Nullable
    public GateSpec requires() {
        return requires;
    }
}
