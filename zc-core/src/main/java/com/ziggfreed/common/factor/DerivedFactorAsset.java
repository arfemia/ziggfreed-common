package com.ziggfreed.common.factor;

import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.codec.InheritMapCodec;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.registry.RegistryLedger;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.util.Internal;

/**
 * One {@code Server/ZiggfreedCommon/Factors/<file>.json} file, doing either or both of two jobs
 * with no Java: DEFINING a new factor id out of the ones that already exist, and NAMING a factor so
 * every surface that has to explain a requirement on it reads a real name instead of a generic
 * line.
 *
 * <h2>Defining a factor</h2>
 *
 * <p>The file's NAME is the factor id, and its {@code Formula} is what that id resolves to
 * (Pattern A - this codec IS the schema):
 * <pre>{@code
 * // Server/ZiggfreedCommon/Factors/yourmod_gear_score.json
 * { "Formula": {
 *     "Base": 1.0,
 *     "Factors": [ {"Factor": "hytale:tool_quality",    "Weight": 0.5},
 *                  {"Factor": "hytale:tool_item_level", "Weight": 0.1} ],
 *     "Clamp": {"Min": 1.0, "Max": 5.0} } }
 * }</pre>
 *
 * <p>Anything that reads the vocabulary can then address {@code yourmod_gear_score} exactly like a
 * mod-registered id - a placement's {@code Requires}, a dialogue {@code Factor} condition, another
 * formula's term. Nothing tells them apart, which is the whole point: a server owner retunes a
 * number by editing one small file instead of asking a mod author for a new reading. Override a
 * definition by dropping a same-named file in a later pack or in the owner layer; reuse one with a
 * top-level {@code "Parent": "<id>"}, which inherits leaf by leaf.
 *
 * <p><b>A derived factor answers whenever its file exists.</b> An input nobody can read contributes
 * 0 rather than voiding the result ({@link FactorFormula} explains why the value side degrades
 * where a gate fails closed), so a bounds-less condition on a derived id passes as soon as the
 * definition is installed. Author {@code Base} for the value it must have when everything optional
 * is missing, and gate on a {@code Min} when an input is what really matters. A definition that
 * reaches itself, directly or through another one, cannot resolve and fails closed;
 * {@link DerivedFactorValidator} reports the cycle at load.
 *
 * <h2>Gating a file on a mod (since 2.5.3)</h2>
 *
 * <p>A top-level {@code Requires} (the shared block, {@link GateSpec}) follows
 * the mod gate every keyed store reads: a plain {@code hytale:mod_installed} condition with {@code Min: 1}
 * keeps the file out where that mod is missing, and one with {@code Max: 0} where it is installed
 * ({@link ModGates}). A factor left out this way is absent ON PURPOSE ({@link DerivedFactorConfig#refusedByModGate}):
 * a condition on it fails closed, a formula term naming it adds 0, a lock line on it reads as not met, and
 * no validator reports it as unknown and no resolve warns about it. Only mod presence is read there;
 * {@link DerivedFactorValidator} reports anything else in the block as ignored.
 *
 * <h2>Naming a factor - any factor, including one a mod registered in code</h2>
 *
 * <p>A file may carry the naming half ALONE, with no {@code Formula} at all: that file is a NAMING
 * OVERLAY on a factor whose value comes from somewhere else, and it registers no value of its own,
 * so it can never shadow the real reading. The overlay's target is the explicit {@code Factor}
 * leaf - explicit because factor ids carry colons a filename cannot - so the file itself may be
 * named anything:
 * <pre>{@code
 * // names the pair yourmod:rank@veteran with one bespoke key
 * { "Factor": "yourmod:rank", "Param": "veteran",
 *   "Text": { "TitleKey": "yourmod.rank.veteran.name" } }
 *
 * // names a whole param family through one key pattern, with one bespoke override beside it
 * { "Factor": "hytale:stat",
 *   "ParamNames": { "KeyPattern": "yourmod.stats.{param}.name",
 *                   "Keys": { "Special_Channel": "yourmod.special.name" } } }
 * }</pre>
 *
 * <p>A file that DEFINES a factor (its filename is already the id) needs no {@code Factor} leaf to
 * name itself - it carries {@code Text} beside its {@code Formula}. {@code Factor} (an overlay
 * pointing elsewhere) and {@code Formula} (a definition of this file's own id) are therefore
 * mutually exclusive, and the validator reports a file carrying both.
 *
 * <p><b>Keys are written IN FULL, exactly as registered, and nothing ever prepends a namespace to
 * them.</b> That is what lets one mod name something with another mod's shipped key, and it is why
 * several mods can each ship an overlay on the SAME shared factor: overlays COMPOSE, tried most
 * specific first (an exact {@code Param} match or a {@code Keys} entry, then a {@code KeyPattern}
 * whose resolved key actually exists, then a bare {@code Text}), and a pattern whose resolved key
 * is not shipped is skipped so another mod's overlay still gets its turn. See {@link FactorNames}.
 */
@Internal
public final class DerivedFactorAsset
        implements JsonAssetWithMap<String, DefaultAssetMap<String, DerivedFactorAsset>> {

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private FactorFormula formula;
    @Nullable private String factor;
    @Nullable private String param;
    @Nullable private ContentTextAsset text;
    @Nullable private ParamNames paramNames;
    @Nullable private String paramDataSet;
    @Nullable private Double absentReads;
    @Nullable private String volatility;
    @Nullable private MomentParts readsMoment;
    @Nullable private GateSpec requires;

    /** The sentence the Asset Editor shows beside this store's {@code Requires} leaf. */
    static final String REQUIRES_DOCUMENTATION = "Whether this file loads on this server at all. A condition "
            + "{ \"Factor\": \"hytale:mod_installed\", \"Param\": \"Group:Name\", \"Min\": 1 } keeps the file out "
            + "where that mod is not installed, and one with \"Max\": 0 keeps it out where that mod is installed. "
            + "A factor left out this way is absent on purpose: a condition on it fails, a formula term naming it "
            + "adds 0, and nothing reports it as unknown. Only mod presence is read here; anything else in the "
            + "block is reported and ignored.";

    public static final AssetBuilderCodec<String, DerivedFactorAsset> CODEC = AssetBuilderCodec.builder(
                    DerivedFactorAsset.class,
                    DerivedFactorAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Formula", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.formula = v, a -> a.formula, (a, p) -> a.formula = p.formula)
            .documentation("What this file's own factor id (the file name) resolves to: a Base plus weighted "
                    + "readings of other factors, optionally clamped. Omit it for a file that only NAMES a "
                    + "factor whose value a mod already provides. Mutually exclusive with Factor.")
            .add()
            .appendInherited(new KeyedCodec<>("Factor", Codec.STRING, false),
                    (a, v) -> a.factor = v, a -> a.factor, (a, p) -> a.factor = p.factor)
            .documentation("The factor id this file NAMES, when that id is defined elsewhere (a mod-registered "
                    + "reading, or another Factors file) - explicit because ids carry colons a filename cannot, "
                    + "so the file itself may be named anything. A file defining its own id (a Formula file) "
                    + "omits this: its filename is already the id it names. Mutually exclusive with Formula.")
            .add()
            .appendInherited(new KeyedCodec<>("Param", Codec.STRING, false),
                    (a, v) -> a.param = v, a -> a.param, (a, p) -> a.param = p.param)
            .documentation("Narrows this file's Text to ONE factor+param pair (a single channel, a single "
                    + "node), so the name applies only when a requirement authored exactly that Param is "
                    + "explained. Omit it to name the factor itself, or use ParamNames for a whole family.")
            .add()
            .appendInherited(new KeyedCodec<>("Text", ContentTextAsset.CODEC, false),
                    (a, v) -> a.text = v, a -> a.text, (a, p) -> a.text = p.text)
            .documentation("What the factor is CALLED, as the shared Text group: TitleKey is the localization "
                    + "key surfaces resolve when they explain a requirement on this factor. Write the key IN "
                    + "FULL, exactly as it is registered - it is never namespaced for you, so it may point at "
                    + "any mod's shipped key.")
            .add()
            .appendInherited(new KeyedCodec<>("ParamNames", ParamNames.CODEC, false),
                    (a, v) -> a.paramNames = v, a -> a.paramNames, (a, p) -> a.paramNames = p.paramNames)
            .documentation("Names for a whole PARAM family of the target factor (per-channel stats, per-node "
                    + "permissions): a KeyPattern filled with each requirement's own Param, plus bespoke "
                    + "per-param Keys beside it. Several mods may each ship one of these for the same shared "
                    + "factor - a pattern whose resolved key is not shipped is skipped, so the overlays "
                    + "compose instead of colliding.")
            .add()
            .appendInherited(new KeyedCodec<>("ParamDataSet", Codec.STRING, false),
                    (a, v) -> a.paramDataSet = v, a -> a.paramDataSet, (a, p) -> a.paramDataSet = p.paramDataSet)
            .documentation("The editor dataset whose values are this factor's valid Params (a list of items, "
                    + "currencies, stat channels): the requirements editor offers it as a pick list, and the "
                    + "load check warns about a Requires condition whose Param is not in it. A dataset nobody "
                    + "serves on this server checks nothing. Omit it for a factor whose Param is free text.")
            .add()
            .appendInherited(new KeyedCodec<>("AbsentReads", Codec.DOUBLE, false),
                    (a, v) -> a.absentReads = v, a -> a.absentReads, (a, p) -> a.absentReads = p.absentReads)
            .documentation("The number this factor reads when what it asks about is absent (a mod not "
                    + "installed, an item not held), for a factor that reads a definite number rather than "
                    + "nothing. A condition with no Max whose bounds this number meets gates nothing, so the "
                    + "load check asks for a Min above it. Omit it for a factor that reads nothing when absent.")
            .add()
            .appendInherited(new KeyedCodec<>("Volatility", Codec.STRING, false),
                    (a, v) -> a.volatility = v, a -> a.volatility, (a, p) -> a.volatility = p.volatility)
            .metadata(EditorSchema.oneOfDocumented(
                    "Server", "the same for everyone, changing only with the server (a mod installed)",
                    "Player", "one player's own state, changing only through their own moments",
                    "Moment", "anything else: the hand, the target, the clock"))
            .metadata(EditorSchema.defaultValue("Moment"))
            .documentation("How often the reading can change, which decides whether a gate's answer over it may "
                    + "be kept: Server until the server changes, Player until that player's own state changes, "
                    + "Moment (the default) never kept. Declare Server or Player only when it is true, or a "
                    + "gate keeps a stale answer.")
            .add()
            .appendInherited(new KeyedCodec<>("ReadsMoment", MomentParts.CODEC, false),
                    (a, v) -> a.readsMoment = v, a -> a.readsMoment, (a, p) -> a.readsMoment = p.readsMoment)
            .documentation("Which parts of a moment this factor answers from, any one of them enough, for a "
                    + "factor that means nothing without one: { \"Kill\": true } for a reading about the blow "
                    + "that killed. A quest step or an achievement criterion whose While names the factor on a "
                    + "Kind whose moments carry none of them is then reported at load. Omit it for a factor "
                    + "that reads the player, the server or the clock.")
            .add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation(REQUIRES_DOCUMENTATION)
            .add()
            .build();

    public DerivedFactorAsset() {
    }

    /**
     * The full Java-side factory: the naming and value leaves, plus three of the traits a gate reads
     * ({@code ParamDataSet}, {@code AbsentReads}, {@code Volatility}).
     */
    @Nonnull
    public static DerivedFactorAsset of(@Nullable String id, @Nullable FactorFormula formula,
            @Nullable String factor, @Nullable String param, @Nullable ContentTextAsset text,
            @Nullable ParamNames paramNames, @Nullable String paramDataSet, @Nullable Double absentReads,
            @Nullable String volatility) {
        DerivedFactorAsset a = of(id, formula, factor, param, text, paramNames);
        a.paramDataSet = paramDataSet;
        a.absentReads = absentReads;
        a.volatility = volatility;
        return a;
    }

    /**
     * The file's top-level {@code Requires}, or null when it authors none: only its plain mod-presence gate
     * (or its {@code Max: 0} mirror) is read, at the load handler's fold ({@link GateSpec#missingMod}).
     */
    @Nullable
    public GateSpec requires() {
        return requires;
    }

    /** Java-side factory; sets the same fields the codec fills, every leaf optional. */
    @Nonnull
    public static DerivedFactorAsset of(@Nullable String id, @Nullable FactorFormula formula,
            @Nullable String factor, @Nullable String param, @Nullable ContentTextAsset text,
            @Nullable ParamNames paramNames) {
        DerivedFactorAsset a = new DerivedFactorAsset();
        a.id = id;
        a.formula = formula;
        a.factor = factor;
        a.param = param;
        a.text = text;
        a.paramNames = paramNames;
        return a;
    }

    @Override
    public String getId() {
        return id;
    }

    /** The authored formula, or null when the file defines no value of its own. */
    @Nullable
    public FactorFormula getFormula() {
        return formula;
    }

    /** The factor id this file's naming half targets when it is an overlay, or null. */
    @Nullable
    public String getFactor() {
        return factor;
    }

    /** The one param this file's {@code Text} is narrowed to, or null for the bare factor. */
    @Nullable
    public String getParam() {
        return param;
    }

    /** What the factor is called, or null when this file names nothing directly. */
    @Nullable
    public ContentTextAsset getText() {
        return text;
    }

    /** The param-family naming block, or null. */
    @Nullable
    public ParamNames getParamNames() {
        return paramNames;
    }

    /** The editor dataset listing this factor's valid Params, or null when its Param is free text. */
    @Nullable
    public String getParamDataSet() {
        return paramDataSet == null || paramDataSet.isBlank() ? null : paramDataSet.trim();
    }

    /** What the factor reads when what it asks about is absent, or null when it reads nothing then. */
    @Nullable
    public Double getAbsentReads() {
        return absentReads;
    }

    /** The authored {@code Volatility} word as written, or null; {@link Volatility#of} reads it. */
    @Nullable
    public String getVolatility() {
        return volatility;
    }

    /** The authored {@code ReadsMoment} parts, or null when the file names none. */
    @Nullable
    public MomentParts getReadsMoment() {
        return readsMoment == null || readsMoment.isEmpty() ? null : readsMoment;
    }

    /** True when the file declares any of the traits a gate and its load check read. */
    public boolean carriesTraits() {
        return getParamDataSet() != null || absentReads != null || (volatility != null && !volatility.isBlank())
                || getReadsMoment() != null;
    }

    /** True when this file carries a usable value definition of its own id. */
    public boolean definesValue() {
        return !isOverlay() && formula != null && !formula.isEmpty();
    }

    /** True when the file targets another id ({@code Factor} authored non-blank). */
    public boolean isOverlay() {
        return factor != null && !factor.isBlank();
    }

    /** True when the file carries any naming content at all ({@code Text} or {@code ParamNames}). */
    public boolean carriesNaming() {
        return text != null || paramNames != null;
    }

    /**
     * The factor id this file's NAMING half addresses, normalized: the explicit {@code Factor}
     * target for an overlay, else the file's own id. Null when neither exists (an id-less decode).
     */
    @Nullable
    public String namedFactorId() {
        if (isOverlay()) {
            return RegistryLedger.normalize(factor);
        }
        return id == null || id.isBlank() ? null : RegistryLedger.normalize(id);
    }

    // ==================== ParamNames ====================

    /**
     * How a factor's PARAM FAMILY reads: one key pattern covering every param, and bespoke
     * per-param keys for the few that need their own wording. Independent optional leaves - a
     * file may carry any of them.
     *
     * <p>{@code StripPrefix}, {@code StripThrough} and {@code Case} are the bridge from a CHANNEL
     * spelling to an existing key family: many factors address a param by a technical id
     * ({@code Level_Mining}, a compound {@code track:node}) while the names for that family
     * already ship under friendlier keys ({@code ...skill.mining}, {@code ...node.title}). All
     * three transforms apply to the param BEFORE it drops into {@code KeyPattern} - the prefix is
     * stripped first, then everything through the delimiter, then the case fold runs - and none of
     * them touches {@code Keys}: a bespoke entry is matched against the requirement's param
     * exactly as authored, because its author writes the whole key by hand anyway.
     *
     * <p>{@code WrapKey} folds the pattern's RESOLVED name into a phrase ({@code "{0} level"}
     * reads Mining as "Mining level"). It rides the pattern arm alone, and never a {@code Keys}
     * entry or an exact {@code Param} claim, for the same reason the transforms do not: those
     * authors write the whole name by hand, and wrapping a complete name doubles its own words.
     */
    public static final class ParamNames {

        /** The literal a {@code KeyPattern} carries where the requirement's own param drops in. */
        public static final String PARAM_SLOT = "{param}";

        /** {@code Case} value: fold the (stripped) param to lower case before substitution. */
        public static final String CASE_LOWER = "Lower";

        /** {@code Case} value: fold the (stripped) param to upper case before substitution. */
        public static final String CASE_UPPER = "Upper";

        @Nullable protected String keyPattern;
        @Nullable protected String stripPrefix;
        @Nullable protected String stripThrough;
        @Nullable protected String caseFold;
        @Nullable protected String wrapKey;
        @Nullable protected Map<String, String> keys;

        public static final BuilderCodec<ParamNames> CODEC =
                BuilderCodec.builder(ParamNames.class, ParamNames::new)
                        .appendInherited(new KeyedCodec<>("KeyPattern", Codec.STRING, false),
                                (o, v) -> o.keyPattern = v, o -> o.keyPattern,
                                (o, p) -> o.keyPattern = p.keyPattern)
                        .documentation("A full localization key with {param} where the requirement's own Param "
                                + "drops in, verbatim (e.g. \"yourmod.stats.{param}.name\"). It answers only "
                                + "for a param whose resolved key is actually shipped; one that is not is "
                                + "skipped, so another overlay on the same factor still gets its turn.")
                        .add()
                        .appendInherited(new KeyedCodec<>("StripPrefix", Codec.STRING, false),
                                (o, v) -> o.stripPrefix = v, o -> o.stripPrefix,
                                (o, p) -> o.stripPrefix = p.stripPrefix)
                        .documentation("A prefix removed from the requirement's Param before it drops into "
                                + "KeyPattern (e.g. \"Level_\" turns the channel Level_Mining into "
                                + "Mining), so one pattern can point a whole channel family at name keys that "
                                + "never carried the technical prefix. A param that does not start with it is "
                                + "left alone. Compared case-insensitively; omit for no stripping.")
                        .add()
                        .appendInherited(new KeyedCodec<>("StripThrough", Codec.STRING, false),
                                (o, v) -> o.stripThrough = v, o -> o.stripThrough,
                                (o, p) -> o.stripThrough = p.stripThrough)
                        .documentation("A delimiter: everything up to and including its FIRST occurrence is "
                                + "removed from the requirement's Param before it drops into KeyPattern (e.g. "
                                + "\":\" turns a compound track:node Param into node), so one pattern can "
                                + "reach keys keyed by a compound id's tail. A param that does not contain it "
                                + "is left alone. Runs after StripPrefix and before Case; omit for no "
                                + "stripping.")
                        .add()
                        .appendInherited(new KeyedCodec<>("Case", Codec.STRING, false),
                                (o, v) -> o.caseFold = v, o -> o.caseFold,
                                (o, p) -> o.caseFold = p.caseFold)
                        .documentation("Folds the (stripped) param's case before it drops into KeyPattern, "
                                + "bridging a channel spelling to a key family registered in the other case "
                                + "(MINING to ...skill.mining). Omit to substitute the param exactly as the "
                                + "requirement authored it.")
                        .metadata(EditorSchema.oneOfDocumented(
                                CASE_LOWER, "lower-case the param before substitution",
                                CASE_UPPER, "upper-case the param before substitution"))
                        .add()
                        .appendInherited(new KeyedCodec<>("WrapKey", Codec.STRING, false),
                                (o, v) -> o.wrapKey = v, o -> o.wrapKey,
                                (o, p) -> o.wrapKey = p.wrapKey)
                        .documentation("A full localization key that WRAPS the name the pattern resolves, "
                                + "receiving it as {0} (authored as e.g. \"{0} level\", it reads Mining as "
                                + "\"Mining level\"). It applies ONLY to the KeyPattern arm, never to a Keys "
                                + "entry or an exact Param claim - those authors write the complete name by "
                                + "hand, and wrapping it would double the phrase's own words. Written in full "
                                + "and used exactly as authored; omit for the bare resolved name.")
                        .add()
                        .appendInherited(new KeyedCodec<>("Keys", new InheritMapCodec<>(Codec.STRING), false),
                                (o, v) -> o.keys = v, o -> o.keys, (o, p) -> o.keys = p.keys)
                        .documentation("Bespoke per-param keys, each written IN FULL: a param listed here reads "
                                + "with its own key instead of the pattern (StripPrefix and Case never apply "
                                + "here - entries match the requirement's Param as authored). Under a Parent "
                                + "the map merges per key, so a child file adds or replaces single entries.")
                        .add()
                        .build();

        public ParamNames() {
        }

        /** Java-side factory; sets the same fields the codec fills. */
        @Nonnull
        public static ParamNames of(@Nullable String keyPattern, @Nullable Map<String, String> keys) {
            return of(keyPattern, null, null, keys);
        }

        /** The factory with the two original transform knobs; delegates to the full one. */
        @Nonnull
        public static ParamNames of(@Nullable String keyPattern, @Nullable String stripPrefix,
                @Nullable String caseFold, @Nullable Map<String, String> keys) {
            return of(keyPattern, stripPrefix, null, caseFold, null, keys);
        }

        /** The full factory, every transform knob and the wrap key included. */
        @Nonnull
        public static ParamNames of(@Nullable String keyPattern, @Nullable String stripPrefix,
                @Nullable String stripThrough, @Nullable String caseFold, @Nullable String wrapKey,
                @Nullable Map<String, String> keys) {
            ParamNames p = new ParamNames();
            p.keyPattern = keyPattern;
            p.stripPrefix = stripPrefix;
            p.stripThrough = stripThrough;
            p.caseFold = caseFold;
            p.wrapKey = wrapKey;
            p.keys = keys;
            return p;
        }

        @Nullable
        public String getKeyPattern() {
            return keyPattern;
        }

        /** The prefix stripped from a param before pattern substitution, or null for none. */
        @Nullable
        public String getStripPrefix() {
            return stripPrefix;
        }

        /** The delimiter a param is stripped through before pattern substitution, or null for none. */
        @Nullable
        public String getStripThrough() {
            return stripThrough;
        }

        /** The case fold applied before pattern substitution, or null for as-authored. */
        @Nullable
        public String getCase() {
            return caseFold;
        }

        /** The phrase key the pattern's resolved name is wrapped in as {@code {0}}, or null for none. */
        @Nullable
        public String getWrapKey() {
            return wrapKey == null || wrapKey.isBlank() ? null : wrapKey.trim();
        }

        /** The bespoke per-param keys, never null. */
        @Nonnull
        public Map<String, String> keysOrEmpty() {
            return keys == null ? Map.of() : keys;
        }

        /**
         * The bespoke key for {@code param}, matched exactly first and then case-insensitively (a
         * requirement's Param and an override entry are typed by two different authors), or null.
         */
        @Nullable
        public String keyFor(@Nonnull String param) {
            Map<String, String> map = keysOrEmpty();
            String exact = map.get(param);
            if (exact != null && !exact.isBlank()) {
                return exact;
            }
            for (Map.Entry<String, String> entry : map.entrySet()) {
                if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(param)
                        && entry.getValue() != null && !entry.getValue().isBlank()) {
                    return entry.getValue();
                }
            }
            return null;
        }

        /**
         * {@code KeyPattern} with the slot filled for {@code param} - transformed first by
         * {@code StripPrefix}, then by {@code StripThrough}, then by {@code Case} - or null when
         * no pattern is authored.
         */
        @Nullable
        public String patternKeyFor(@Nonnull String param) {
            if (keyPattern == null || keyPattern.isBlank()) {
                return null;
            }
            return keyPattern.replace(PARAM_SLOT, transform(param));
        }

        /** The param as the pattern substitutes it: prefix stripped, delimiter cut, case folded. */
        @Nonnull
        private String transform(@Nonnull String param) {
            String value = param;
            if (stripPrefix != null && !stripPrefix.isBlank()
                    && value.length() > stripPrefix.length()
                    && value.regionMatches(true, 0, stripPrefix, 0, stripPrefix.length())) {
                value = value.substring(stripPrefix.length());
            }
            if (stripThrough != null && !stripThrough.isBlank()) {
                int at = value.indexOf(stripThrough);
                if (at >= 0 && at + stripThrough.length() < value.length()) {
                    value = value.substring(at + stripThrough.length());
                }
            }
            if (CASE_LOWER.equalsIgnoreCase(caseFold)) {
                return value.toLowerCase(Locale.ROOT);
            }
            if (CASE_UPPER.equalsIgnoreCase(caseFold)) {
                return value.toUpperCase(Locale.ROOT);
            }
            return value;
        }
    }
}
