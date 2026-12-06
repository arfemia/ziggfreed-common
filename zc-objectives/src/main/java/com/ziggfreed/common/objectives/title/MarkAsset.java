package com.ziggfreed.common.objectives.title;

import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.progress.gate.FeatureLift;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.text.ContentTextAsset;

/**
 * One MARK a player can hold and show beside their name: a short sign drawn after the name above their head, in every
 * menu and leaderboard, and in chat where the server shows names there, at
 * {@code Server/ZiggfreedCommon/Marks/<Id>.json}. The FILE NAME is the mark id, lower-cased; a {@code Mark} reward and
 * {@code /zigmark grant} name it. A player shows one mark at a time, beside one title.
 *
 * <pre>{@code
 * { "Order": 10,
 *   "Look": { "Symbol": "«¤»", "Colour": "#ffd700" },
 *   "Text": { "TitleKey": "mark.example_mark.name", "FlavorKey": "mark.example_mark.flavor" } }
 * }</pre>
 *
 * <p><b>What a mark is on each surface.</b> The nameplate above a head is one plain string the engine sends unchanged
 * to every viewer, in one colour and in no viewer's language, so a mark there is its {@code Look.Plate} (else its
 * {@code Symbol}): plain characters that need no translation, drawn from what every Latin font the game client ships
 * holds ({@link #drawable}). A menu row and a chat line are formatted text, so there the {@code Symbol} shows in the
 * mark's {@code Colour}. Its {@code Text} names and describes it in the picker and the notice, never beside a name.
 *
 * <p>{@code Enabled: false} hides a mark everywhere (beside every name, in the picker) without taking it from anybody.
 * {@code Hidden: true} keeps it off the picker's list of marks to earn until a player holds it. {@code Abstract: true}
 * makes a look other marks take ({@code Parent}, or a writer deriving a family of marks): never on offer, never shown.
 * {@code Requires} keeps the file out where a mod it names is missing, hides it where a feature it names is off, and
 * asks the rest of the player when they choose it. The owner layer is {@code mods/ziggfreedcommon/marks.json}.
 */
public final class MarkAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, MarkAsset>> {

    /** Where these are authored. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/Marks";

    /**
     * How a mark looks: {@code Symbol} the sign itself (in a menu and in chat), {@code Colour} what it is drawn in there,
     * {@code Plate} the sign above the head when it should differ from {@code Symbol} (the nameplate takes one colour
     * and plain characters only). Each leaf is optional; an unwritten {@code Plate} is the {@code Symbol}.
     */
    public static final class Look {

        @Nullable private String symbol;
        @Nullable private String colour;
        @Nullable private String plate;

        public static final BuilderCodec<Look> CODEC = BuilderCodec.builder(Look.class, Look::new)
                .append(new KeyedCodec<>("Symbol", Codec.STRING, false),
                        (l, v) -> l.symbol = v, l -> l.symbol)
                .documentation("The mark itself, as a few characters shown after a player's name in menus, "
                        + "leaderboards and chat. Use plain letters, digits and signs such as « » ‹ › ¤ § ° • × "
                        + "and the like: every font the game draws a name in holds those. A sign outside them "
                        + "draws as an empty box for some players.")
                .add()
                .append(new KeyedCodec<>("Colour", Codec.STRING, false),
                        (l, v) -> l.colour = v, l -> l.colour)
                .documentation("The colour the Symbol is drawn in, in menus and chat, as #rrggbb. Unwritten, it "
                        + "takes the colour of the name beside it. The nameplate above a head has one colour for "
                        + "every viewer, so it never shows this.")
                .add()
                .append(new KeyedCodec<>("Plate", Codec.STRING, false),
                        (l, v) -> l.plate = v, l -> l.plate)
                .documentation("The mark above a player's head, when it should differ from Symbol (unwritten, the "
                        + "Symbol shows there too). Plain characters only, the same ones Symbol may use: the "
                        + "nameplate is sent to every viewer as written, in one colour and in no viewer's language.")
                .add()
                .build();

        public Look() {
        }

        /** A look built in code (a writer deriving a family of marks). */
        @Nonnull
        public static Look of(@Nullable String symbol, @Nullable String colour, @Nullable String plate) {
            Look look = new Look();
            look.symbol = symbol;
            look.colour = colour;
            look.plate = plate;
            return look;
        }

        /** The sign in a menu and in chat, trimmed, or null for none. */
        @Nullable
        public String symbol() {
            return blankToNull(symbol);
        }

        /** The {@code #rrggbb} the sign is drawn in, trimmed, or null to take the name's own colour. */
        @Nullable
        public String colour() {
            return blankToNull(colour);
        }

        /** The sign above the head: {@code Plate} when written, else {@code Symbol}; null for none. */
        @Nullable
        public String plate() {
            String own = blankToNull(plate);
            return own != null ? own : symbol();
        }

        /** The authored {@code Plate} alone, or null. */
        @Nullable
        public String plateAsWritten() {
            return blankToNull(plate);
        }
    }

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private Boolean enabled;
    @Nullable private ContentTextAsset text;
    @Nullable private Integer order;
    @Nullable private Boolean hidden;
    @Nullable private Look look;
    @Nullable private GateSpec gate;
    @Nullable private Boolean isAbstract;

    /** The hide-axis conditions of {@code Requires}, lifted on first ask; never encoded. */
    @Nullable private volatile List<FeatureLift.Lifted> lifted;

    public static final AssetBuilderCodec<String, MarkAsset> CODEC = AssetBuilderCodec.builder(
                    MarkAsset.class,
                    MarkAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id == null ? null : id.toLowerCase(Locale.ROOT),
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether the mark is on offer on this server; unauthored means true. False hides it "
                    + "beside every name and in the picker without taking it from anybody: a player who holds it "
                    + "keeps it, and it shows again once it is back on.")
            .add()
            .appendInherited(new KeyedCodec<>("Look", Look.CODEC, false),
                    (a, v) -> a.look = v, a -> a.look, (a, p) -> a.look = p.look)
            .documentation("How the mark looks beside a name: Symbol (menus, leaderboards, chat), Colour (there) "
                    + "and Plate (above the head, when it should differ from Symbol). A mark with no Symbol "
                    + "shows nothing.")
            .add()
            .appendInherited(new KeyedCodec<>("Text", ContentTextAsset.CODEC, false),
                    (a, v) -> a.text = v, a -> a.text, (a, p) -> a.text = p.text)
            .documentation("What the mark is called (TitleKey) and how it was earned (FlavorKey), as localization "
                    + "keys, shown in the picker and the notice a player gets with it, never beside a name. "
                    + "Unauthored, mark.<id>.name and mark.<id>.flavor from any loaded lang file name and describe "
                    + "it, and a mark nothing names reads as its id spelled out.")
            .add()
            .appendInherited(new KeyedCodec<>("Order", Codec.INTEGER, false),
                    (a, v) -> a.order = v, a -> a.order, (a, p) -> a.order = p.order)
            .documentation("Lower sorts first in the picker; unauthored means 0, and marks that tie sort by id. "
                    + "Leave gaps (10, 20, 30) so a later mark can slot between two.")
            .add()
            .appendInherited(new KeyedCodec<>("Hidden", Codec.BOOLEAN, false),
                    (a, v) -> a.hidden = v, a -> a.hidden, (a, p) -> a.hidden = p.hidden)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("Whether the mark stays a secret until a player earns it; unauthored means false. True "
                    + "keeps it off the picker's list of marks to earn until it is theirs.")
            .add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.gate = v, a -> a.gate, (a, p) -> a.gate = p.gate)
            .documentation(StoreGates.DOCUMENTATION + " For a mark, a feature condition at the top hides it "
                    + "where that feature is off, and the rest is asked when a player chooses to show it.")
            .add()
            .append(new KeyedCodec<>("Abstract", Codec.BOOLEAN, false),
                    (a, v) -> a.isAbstract = v, a -> a.isAbstract)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True makes this file a look other marks take (through Parent, or a writer that "
                    + "makes a family of marks): never on offer, never shown, never granted. Not inherited.")
            .add()
            .build();

    public MarkAsset() {
    }

    /**
     * Java-side factory for a mark a module derives in code from assets of its own (an offer family): its id
     * (lower-cased, as a file name would be), what names it, its look, its picker order and whether it stays a secret
     * until earned. Sets the same fields the codec fills, so an owner entry in {@code marks.json} retunes it.
     */
    @Nonnull
    public static MarkAsset of(@Nonnull String id, @Nullable ContentTextAsset text, @Nullable Look look, int order,
            boolean hidden) {
        MarkAsset a = new MarkAsset();
        a.id = id.trim().toLowerCase(Locale.ROOT);
        a.text = text;
        a.look = look;
        a.order = order;
        a.hidden = hidden;
        return a;
    }

    @Override
    public String getId() {
        return id;
    }

    /** Whether the mark is on offer; unauthored means true. */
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

    /** Whether this file is a look for other marks alone; never inherited. */
    public boolean isAbstract() {
        return isAbstract != null && isAbstract;
    }

    /** The authored look, or null when the file wrote none. */
    @Nullable
    public Look look() {
        return look;
    }

    /** The authored text group, or null when the file wrote none. */
    @Nullable
    public ContentTextAsset text() {
        return text;
    }

    /** The file's {@code Requires}, or null. */
    @Nullable
    public GateSpec requires() {
        return gate;
    }

    /**
     * Is the mark present now as far as its {@code Requires} hides it: every top-level feature or mod-presence condition
     * on ({@link FeatureLift#liftKnown}, read live, lifted once per decoded file)? Any thread.
     */
    public boolean gateOpen() {
        List<FeatureLift.Lifted> known = lifted;
        if (known == null) {
            known = FeatureLift.liftKnown(gate).lifted();
            lifted = known;
        }
        return FeatureLift.allOn(known);
    }

    /** What of {@code Requires} is asked of a player choosing the mark (the rest of the block), or null for nothing. */
    @Nullable
    public GateSpec chooseGate() {
        return gate == null ? null : FeatureLift.liftKnown(gate).requires();
    }

    /**
     * Does every character of {@code text} draw in every font the game client ships for names: printable ASCII,
     * printable Latin-1 ({@code «} {@code »} {@code §} {@code ¤} {@code °} {@code ×} and the like) and the
     * daggers, the bullet and the single angle quotes ({@code † ‡ • ‹ ›})? Checked against the client's own fonts
     * (NunitoSans, Lexend, NotoSans, NotoMono and the CJK Noto fonts): a sign outside these draws as an empty box in
     * at least one of them. A blank text is not drawable.
     */
    public static boolean drawable(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean ascii = c >= 0x20 && c <= 0x7E;
            // Latin-1 less the soft hyphen (U+00AD), which every font holds and none draws.
            boolean latin1 = c >= 0xA1 && c <= 0xFF && c != 0xAD;
            boolean extra = c == 0x2020 || c == 0x2021 || c == 0x2022 || c == 0x2039 || c == 0x203A;
            if (!ascii && !latin1 && !extra) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    private static String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
