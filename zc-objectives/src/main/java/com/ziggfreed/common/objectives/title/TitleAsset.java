package com.ziggfreed.common.objectives.title;

import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.text.ContentTextAsset;

/**
 * One TITLE a player can earn and show beside their name, at
 * {@code Server/ZiggfreedCommon/Titles/<Id>.json}. The FILE NAME is the title id, lower-cased; a
 * {@code Title} reward and {@code /zigtitle grant} name it.
 *
 * <pre>{@code
 * { "Order": 10,
 *   "Text": { "TitleKey": "title.example_title.name", "FlavorKey": "title.example_title.flavor" } }
 * }</pre>
 *
 * <p>{@code Enabled: false} hides a title everywhere (the picker, menus and leaderboards) without
 * taking it from anybody: a player who earned it keeps it and sees it again once it is back on. The
 * owner layer is {@code mods/ziggfreedcommon/titles.json}. {@code Hidden: true} keeps a title a secret
 * until a player earns it (R166). {@code Text} names and describes it; with
 * nothing authored, {@code title.<id>.name} and {@code title.<id>.flavor} from any loaded lang file
 * do, and {@code title.<id>.display} (its {@code {0}} is the player's name) places it around a name.
 */
public final class TitleAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, TitleAsset>> {

    /** Where these are authored. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/Titles";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private Boolean enabled;
    @Nullable private ContentTextAsset text;
    @Nullable private Integer order;
    @Nullable private Boolean hidden;
    @Nullable private Boolean isAbstract;

    public static final AssetBuilderCodec<String, TitleAsset> CODEC = AssetBuilderCodec.builder(
                    TitleAsset.class,
                    TitleAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id == null ? null : id.toLowerCase(Locale.ROOT),
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether the title is on offer on this server; unauthored means true. False hides "
                    + "it from the picker, menus and leaderboards without taking it from anybody: a player "
                    + "who earned it keeps it, and it shows again once it is back on.")
            .add()
            .appendInherited(new KeyedCodec<>("Text", ContentTextAsset.CODEC, false),
                    (a, v) -> a.text = v, a -> a.text, (a, p) -> a.text = p.text)
            .documentation("What the title is called (TitleKey) and how it was earned (FlavorKey), as "
                    + "localization keys. Unauthored, title.<id>.name and title.<id>.flavor from any loaded "
                    + "lang file name and describe it, and a title nothing names reads as its id spelled "
                    + "out. Where it sits around a player's name is title.<id>.display, whose {0} is the "
                    + "name; without one the title follows the name after a comma.")
            .add()
            .appendInherited(new KeyedCodec<>("Order", Codec.INTEGER, false),
                    (a, v) -> a.order = v, a -> a.order, (a, p) -> a.order = p.order)
            .documentation("Lower sorts first in the title picker; unauthored means 0, and titles that tie "
                    + "sort by id. Leave gaps (10, 20, 30) so a later title can slot between two.")
            .add()
            .appendInherited(new KeyedCodec<>("Hidden", Codec.BOOLEAN, false),
                    (a, v) -> a.hidden = v, a -> a.hidden, (a, p) -> a.hidden = p.hidden)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("Whether the title stays a secret until a player earns it; unauthored means false. "
                    + "True keeps it off the picker's \"Not earned yet\" list and out of the count of titles "
                    + "to earn until it is theirs; once earned it shows like any other.")
            .add()
            .append(new KeyedCodec<>("Abstract", Codec.BOOLEAN, false),
                    (a, v) -> a.isAbstract = v, a -> a.isAbstract)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("Whether this file is only a body other titles inherit from (through Parent, or as a "
                    + "title generator's Base); unauthored means false. A skeleton is never on offer, listed, counted "
                    + "or shown, and it is not inherited: a child of it is a real title.")
            .add()
            .build();

    public TitleAsset() {
    }

    /**
     * Java-side factory for a title a module derives in code from assets of its own (a track's prestige ranks,
     * {@code PrestigeTitles}): its id (lower-cased, as a file name would be), what names it, its picker order and
     * whether it stays a secret until earned. Sets the same fields the codec fills, so an owner entry in
     * {@code titles.json} retunes it leaf by leaf.
     */
    @Nonnull
    public static TitleAsset of(@Nonnull String id, @Nullable ContentTextAsset text, int order, boolean hidden) {
        TitleAsset a = new TitleAsset();
        a.id = id.trim().toLowerCase(Locale.ROOT);
        a.text = text;
        a.order = order;
        a.hidden = hidden;
        return a;
    }

    @Override
    public String getId() {
        return id;
    }

    /** Whether the title is on offer; unauthored means true. */
    public boolean enabled() {
        return enabled == null || enabled;
    }

    /** Its picker order; unauthored means 0. */
    public int order() {
        return order == null ? 0 : order;
    }

    /** Whether it stays a secret until earned; unauthored means false. */
    public boolean hidden() {
        return hidden != null && hidden;
    }

    /** Whether it is only a skeleton other titles inherit from, never a title of its own; unauthored means false. */
    public boolean isAbstract() {
        return isAbstract != null && isAbstract;
    }

    /** The authored text group, or null when the file wrote none. */
    @Nullable
    public ContentTextAsset text() {
        return text;
    }
}
