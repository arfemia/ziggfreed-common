package com.ziggfreed.common.loot.reward;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.ziggfreed.common.asset.EditorPick;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.codec.InheritMapCodec;
import com.ziggfreed.common.util.Internal;

/**
 * A reward KIND written as content instead of code: {@code Server/ZiggfreedCommon/RewardKinds/<Id>.json},
 * a declared parameter schema plus one command line to run. The kind's id is the FILENAME.
 *
 * <pre>{@code
 * // Server/ZiggfreedCommon/RewardKinds/Mmo_Xp.json
 * {
 *   "$Comment": "Awards skill experience. Skill is a skill id as it appears in /mmoskills.",
 *   "Name": "Skill experience",
 *   "Params": {
 *     "Skill":  { "Required": true },
 *     "Amount": { "Required": true },
 *     "Silent": { "Default": "false" }
 *   },
 *   "Command": "mmoawardxp {player} {Skill} {Amount} --silent={Silent}"
 * }
 * }</pre>
 *
 * <p>Content then authors it like any other reward: {@code {"Kind": "Mmo_Xp", "Params": {"Skill":
 * "MINING", "Amount": "500"}}}. Nothing about that line tells a reader whether a mod wrote the kind
 * in Java or an owner wrote it in a file, which is the point - a server with an admin command it
 * wants paid out as a reward needs no plugin to say so.
 *
 * <h2>The command template</h2>
 *
 * <p>{@code Command} is one console command line. Three substitutions are made, all case-sensitive:
 *
 * <table>
 *   <caption>What a template may write</caption>
 *   <tr><th>Written</th><th>Becomes</th></tr>
 *   <tr><td>{@code {player}}</td><td>the receiving player's name</td></tr>
 *   <tr><td>{@code {uuid}}</td><td>the receiving player's UUID</td></tr>
 *   <tr><td>{@code {<ParamName>}}</td><td>that parameter, spelled exactly as {@code Params} declares it</td></tr>
 * </table>
 *
 * <p>A placeholder naming nothing is LEFT STANDING rather than blanked, so a typo turns up in the
 * command that ran instead of quietly becoming an empty argument. The content validator reports one
 * before a player ever earns the reward.
 *
 * <p>The line runs as the server console, so it is not limited to what the player who earned the
 * reward may do, and it goes through the shared command primitive - which means a {@code give} with a
 * trailing count is corrected to the {@code --quantity=N} form the engine actually reads.
 *
 * <h2>Parameters</h2>
 *
 * <p>Each entry under {@code Params} is a nested group of two independent knobs. {@code Required}
 * means a reward that does not name this parameter REFUSES to pay out, loudly, rather than running a
 * half-written command; {@code Default} is what stands in when a reward leaves it out. Declaring both
 * makes {@code Required} inert, because the default always satisfies it.
 *
 * <p>An optional parameter with no default substitutes as EMPTY. Author a {@code Default} for every
 * optional parameter the command names unless an empty argument is genuinely what you want there.
 *
 * <p>Three more leaves describe a parameter to the in-game Asset Editor and change nothing at payout:
 * {@code Type} (Text, Integer, Number or Boolean, the box a reward row shows for it), {@code Description}
 * (one sentence beside it) and {@code Pick} (the editor's own picker over an asset type, or a pick list).
 * Together the declared parameters are the form a reward row of this kind shows ({@link RewardParams}).
 *
 * <h2>How a reward of this kind READS</h2>
 *
 * <p>A payout that is shown before it is handed over - an end-of-run spoils screen, a claim waiting
 * for the player to walk back - needs a label and a picture, and a console line is neither. The
 * optional {@code Presentation} group is where a kind says how its rewards read, once, instead of
 * every reward repeating it:
 *
 * <pre>{@code
 * "Presentation": {
 *   "NameKey": "mymod.reward.xp.{Skill}",
 *   "Icon": {
 *     "ByParam": "Skill",
 *     "Default": "Rock_Crystal_Iridescent_Small",
 *     "Values": { "MINING": "Tool_Pickaxe_Crude", "SWORDS": "Weapon_Sword_Crude" }
 *   }
 * }
 * }</pre>
 *
 * <p>A reward may still write its own {@code NameKey} / {@code Icon} and that wins; the group is the
 * default for every reward that does not. See {@link Presentation}.
 *
 * <h2>A kind whose command hands over an item</h2>
 *
 * <p>Nothing can read a command line and know that an item is about to arrive in a bag, so the room
 * check a payout asks before its irreversible half ({@link LootRewardKinds#canAddAll}) cannot see
 * what such a kind hands over, and a claim made with a full bag lands the item at the player's feet.
 * The optional {@code Hands} group names it:
 *
 * <pre>{@code
 * "Command": "giftbox {player} {Tier}",
 * "Hands": { "Item": "Furniture_Ancient_Chest_Small", "Count": 1 }
 * }</pre>
 *
 * <p>The room check then counts {@code Count} of {@code Item} for every reward of this kind, in the
 * same one batch as every other item the payout hands over, so the claim waits for room the way an
 * {@code Item} reward does. It speaks for room alone: the command still decides what is paid. The
 * check counts a plain stack of the item, so it may ask for a free slot the real stack would not have
 * needed (one it could have joined), which errs toward waiting. See {@link Hands}.
 *
 * <h2>Naming a kind</h2>
 *
 * <p>An id is native-asset style: PascalCase with underscores, and the file name IS the id. The
 * framework's own kinds are unprefixed ({@code Item}, {@code Lootable}, {@code Stamped_Item},
 * {@code Effect}, {@code Droplist}); a kind belonging to one mod carries that mod's prefix
 * ({@code Mmo_Xp}, {@code Mmo_Currency}), so two mods installed side by side cannot collide by
 * accident. Ids are matched case-insensitively wherever a reward names one.
 *
 * <h2>Shadowing a kind a mod already provides</h2>
 *
 * <p>Authoring a file whose id matches a kind some mod registered in Java REPLACES it. That is
 * allowed on purpose - an owner who wants a different payout for {@code Item} may have it - and it is
 * loud: the server logs one warning at boot naming the file, and the content audit reports it.
 *
 * <p><b>Read that warning before keeping such a file.</b> A command-backed kind is a command line and
 * nothing more, so it gives up the services the Java kind had: the ask-first inventory fit check that
 * turns "your bag is full" into a message before a price is charged (a {@code Hands} group naming the
 * item the command hands over gives that check back), and the replayable retry that parks a failed
 * payout for the player's next connect. A command line can still be retried, but only as the
 * same line - nothing knows whether running it twice pays twice.
 *
 * <h2>Overriding and inheriting</h2>
 *
 * <p>A file carrying {@code "Parent": "<id>"} starts from that kind. {@code Params} merges per
 * PARAMETER, so a child redeclares one parameter and keeps the rest; {@code Presentation} and
 * {@code Hands} merge per LEAF and {@code Icon.Values} merges per VALUE, so a child adds one mapping
 * and keeps the rest; {@code Command} replaces. To retune a kind someone else shipped, drop a file
 * with the same name into your own pack.
 *
 * <p><b>Those two are different moves.</b> A {@code Parent} MERGES; a file that takes an id another
 * layer already used REPLACES that kind outright, map and all. Extending a mapping table means
 * writing a kind of your own with a {@code Parent}, not re-shipping the id and hoping the halves add
 * up.
 *
 * <p>Any key starting with {@code $} is authoring metadata the codec ignores, both on the file and
 * inside {@code Params}. Write a {@code $Comment} saying what the reward does, what each parameter
 * means in game, and anything an author would get wrong - it ships with the file and is read by
 * whoever opens it next.
 */
@Internal
public final class RewardKindAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, RewardKindAsset>> {

    /** Where these files live. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/RewardKinds";

    /** The placeholder standing for the receiving player's name. */
    public static final String PLACEHOLDER_PLAYER = "player";

    /** The placeholder standing for the receiving player's UUID. */
    public static final String PLACEHOLDER_UUID = "uuid";

    /** Every placeholder the engine fills in itself, so a parameter never has to be declared for one. */
    public static final Set<String> RESERVED_PLACEHOLDERS = Set.of(PLACEHOLDER_PLAYER, PLACEHOLDER_UUID);

    /** {@code {Name}}, the one spelling a template writes a substitution in. */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z0-9_]+)}");

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private String authoredId;
    @Nullable private String name;
    @Nullable private Map<String, Param> params;
    @Nullable private String command;
    @Nullable private Presentation presentation;
    @Nullable private Hands hands;

    public static final AssetBuilderCodec<String, RewardKindAsset> CODEC = AssetBuilderCodec.builder(
                    RewardKindAsset.class,
                    RewardKindAsset::new,
                    Codec.STRING,
                    (a, id) -> {
                        a.authoredId = id;
                        a.id = id == null ? null : id.toLowerCase(Locale.ROOT);
                    },
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .append(new KeyedCodec<>("Name", Codec.STRING, false),
                    (a, name) -> a.name = name,
                    a -> a.name)
            .documentation("A human-readable label for editors, shown in the Asset Editor beside a reward of this "
                    + "kind. The kind's id comes from the filename, so changing this changes nothing at "
                    + "runtime.").add()
            .appendInherited(new KeyedCodec<>("Params",
                            new InheritMapCodec<>(Param.CODEC, LinkedHashMap::new), false),
                    (a, v) -> a.params = v, a -> a.params, (a, parent) -> a.params = parent.params)
            .documentation("The parameters a reward of this kind may name, keyed by the exact spelling the "
                    + "Command writes them in. Merged per parameter under Parent inheritance, so a child "
                    + "redeclares one and keeps the rest.").add()
            .appendInherited(new KeyedCodec<>("Command", Codec.STRING, false),
                    (a, v) -> a.command = v, a -> a.command, (a, parent) -> a.command = parent.command)
            .documentation("The console command line this reward runs, with {player}, {uuid} and each "
                    + "declared parameter substituted in. A kind with no command pays out nothing.").add()
            .appendInherited(new KeyedCodec<>("Presentation", Presentation.CODEC, false),
                    (a, v) -> a.presentation = v, a -> a.presentation,
                    (a, parent) -> a.presentation = parent.presentation)
            .documentation("How a reward of this kind READS on a screen that shows it before it is handed "
                    + "over: a label key and an icon. Omit it and such a screen falls back to whatever it "
                    + "can work out on its own. A reward writing its own NameKey or Icon wins over this.").add()
            .appendInherited(new KeyedCodec<>("Hands", Hands.CODEC, false),
                    (a, v) -> a.hands = v, a -> a.hands, (a, parent) -> a.hands = parent.hands)
            .documentation("The item the Command hands over, when it hands one over: Item, and Count for "
                    + "how many (1 when left out). A payout that asks first whether the player's bag has "
                    + "room counts it, so a claim waits for room instead of the item landing at the "
                    + "player's feet. Leave it out for a command that hands over no item.").add()
            .build();

    public RewardKindAsset() {
    }

    /** Java-side construction path; sets the same fields the codec fills. */
    @Nonnull
    public static RewardKindAsset of(@Nonnull String id, @Nullable Map<String, Param> params,
            @Nullable String command) {
        return of(id, params, command, null);
    }

    /** As {@link #of(String, Map, String)}, with a default presentation. */
    @Nonnull
    public static RewardKindAsset of(@Nonnull String id, @Nullable Map<String, Param> params,
            @Nullable String command, @Nullable Presentation presentation) {
        return of(id, params, command, presentation, null);
    }

    /** As {@link #of(String, Map, String, Presentation)}, naming the item the command hands over. */
    @Nonnull
    public static RewardKindAsset of(@Nonnull String id, @Nullable Map<String, Param> params,
            @Nullable String command, @Nullable Presentation presentation, @Nullable Hands hands) {
        RewardKindAsset a = new RewardKindAsset();
        a.authoredId = id;
        a.id = id.toLowerCase(Locale.ROOT);
        a.params = params;
        a.command = command;
        a.presentation = presentation;
        a.hands = hands;
        return a;
    }

    @Override
    public String getId() {
        return id;
    }

    /**
     * The id spelled the way the file spells it, for a log line or a finding an owner has to find the
     * file from. {@link #getId()} is the lower-cased key everything else matches on.
     */
    @Nonnull
    public String authoredId() {
        return authoredId != null && !authoredId.isBlank() ? authoredId : (id == null ? "" : id);
    }

    /** The file's {@code Name}, a label for editors, or null when it writes none. */
    @Nullable
    public String getName() {
        return name == null || name.isBlank() ? null : name.trim();
    }

    @Nullable
    public Map<String, Param> getParams() {
        return params;
    }

    /** The declared parameters, with a null read as none so a caller never branches on it. */
    @Nonnull
    public Map<String, Param> paramsOrEmpty() {
        return params == null ? Map.of() : params;
    }

    @Nullable
    public String getCommand() {
        return command;
    }

    /** True when this kind names no command, so registering it would pay out nothing. */
    public boolean isBlank() {
        return command == null || command.isBlank();
    }

    /**
     * The declaration for {@code name}, matched case-insensitively so an author's casing in a reward's
     * {@code Params} never has to agree with the declaration's before the reward will pay out.
     */
    @Nullable
    public Param param(@Nullable String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        Map<String, Param> declared = paramsOrEmpty();
        Param exact = declared.get(name);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, Param> entry : declared.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return null;
    }

    /** Is {@code name} declared (case-insensitively)? */
    public boolean declares(@Nullable String name) {
        return param(name) != null;
    }

    /**
     * What one parameter resolves to for {@code spec}: the reward's own value, else the declared
     * default, else empty. The ONE answer to that question, so a command line, a chip label and an
     * icon lookup can never read the same parameter differently.
     */
    @Nonnull
    public String effectiveParam(@Nonnull RewardSpec spec, @Nullable String name) {
        if (name == null || name.isBlank()) {
            return "";
        }
        String written = spec.param(name);
        if (written != null) {
            return written;
        }
        Param declaration = param(name);
        String fallback = declaration == null ? null : declaration.getDefault();
        return fallback == null ? "" : fallback;
    }

    // ==================== the default presentation ====================

    @Nullable
    public Presentation getPresentation() {
        return presentation;
    }

    /**
     * The localization key a reward of this kind reads under, with every {@code {Param}} filled in
     * from {@code spec}, or null when this kind names no template.
     *
     * @see Presentation#getNameKey()
     */
    @Nullable
    public String presentationNameKey(@Nonnull RewardSpec spec) {
        String template = presentation == null ? null : presentation.getNameKey();
        if (template == null || template.isBlank()) {
            return null;
        }
        return fillKeyTemplate(spec, template);
    }

    /**
     * A localization-key template with every {@code {Param}} filled in from {@code spec}: each
     * declared parameter's effective value, lower-cased so a value written the way a command reads
     * it ({@code MINING}) lands in a key written the way keys are written. The ONE template fill,
     * shared by {@link #presentationNameKey} and the {@code Args} entries that name a key.
     */
    @Nonnull
    public String fillKeyTemplate(@Nonnull RewardSpec spec, @Nonnull String template) {
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder(template.length());
        while (matcher.find()) {
            String name = matcher.group(1);
            // An undeclared placeholder is LEFT STANDING, exactly as the command template leaves one,
            // so a typo turns up in the key that was asked for instead of quietly becoming a blank
            // segment that half-resolves.
            String replacement = declares(name)
                    ? effectiveParam(spec, name).toLowerCase(Locale.ROOT)
                    : matcher.group(0);
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /**
     * The item id a reward of this kind is drawn with, or null when this kind names none.
     *
     * @see Presentation#getIcon()
     */
    @Nullable
    public String presentationIcon(@Nonnull RewardSpec spec) {
        Icon icon = presentation == null ? null : presentation.getIcon();
        if (icon == null) {
            return null;
        }
        String byParam = icon.getByParam();
        if (byParam == null || byParam.isBlank()) {
            return blankToNull(icon.getDefaultItem());
        }
        String mapped = icon.valueFor(effectiveParam(spec, byParam));
        return mapped != null ? mapped : blankToNull(icon.getDefaultItem());
    }

    @Nullable
    private static String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value;
    }

    // ==================== the item the command hands over ====================

    /** The item this kind's command hands over, or null when the file names none. */
    @Nullable
    public Hands getHands() {
        return hands;
    }

    /**
     * Every placeholder the command line writes, in the order written and without duplicates,
     * including the reserved ones. Empty when there is no command.
     */
    @Nonnull
    public List<String> commandPlaceholders() {
        if (isBlank()) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        Matcher matcher = PLACEHOLDER.matcher(command);
        while (matcher.find()) {
            seen.add(matcher.group(1));
        }
        return List.copyOf(seen);
    }

    /**
     * The first word of the command line with any leading slash stripped, or an empty string when
     * there is no command - the command HEAD, which is what a dry check asks the server about.
     */
    @Nonnull
    public String commandHead() {
        if (isBlank()) {
            return "";
        }
        String trimmed = command.trim();
        String bare = trimmed.startsWith("/") ? trimmed.substring(1) : trimmed;
        int space = bare.indexOf(' ');
        String head = space < 0 ? bare : bare.substring(0, space);
        return head.trim();
    }

    /** Every declared parameter the command never names, so a knob nobody reads is visible. */
    @Nonnull
    public List<String> unusedParams() {
        List<String> written = commandPlaceholders();
        List<String> out = new ArrayList<>();
        for (String declared : paramsOrEmpty().keySet()) {
            if (declared == null || declared.isBlank()) {
                continue;
            }
            boolean used = false;
            for (String placeholder : written) {
                if (placeholder.equalsIgnoreCase(declared)) {
                    used = true;
                    break;
                }
            }
            if (!used) {
                out.add(declared);
            }
        }
        return out;
    }

    // ==================== Param ====================

    /**
     * ONE declared parameter: whether a reward has to name it, and what stands in when it does not.
     *
     * <p>The two are independent, and between them cover every parameter anyone authors. Neither knob
     * makes a parameter exist - declaring it does; these say what happens when a reward leaves it out.
     * Required alone refuses the payout and says which parameter was missing. A default alone quietly
     * fills in. Both together means the default always applies, so the requirement never fires.
     */
    public static final class Param {

        @Nullable protected Boolean required;
        @Nullable protected String defaultValue;
        @Nullable protected String type;
        @Nullable protected String description;
        @Nullable protected EditorPick pick;

        public static final BuilderCodec<Param> CODEC = BuilderCodec.builder(Param.class, Param::new)
                .appendInherited(new KeyedCodec<>("Required", Codec.BOOLEAN, false),
                        (o, v) -> o.required = v, o -> o.required, (o, p) -> o.required = p.required)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("When true, a reward that does not name this parameter refuses to pay out and "
                        + "says so, instead of running a half-written command. Omit for false.").add()
                .appendInherited(new KeyedCodec<>("Default", Codec.STRING, false),
                        (o, v) -> o.defaultValue = v, o -> o.defaultValue, (o, p) -> o.defaultValue = p.defaultValue)
                .documentation("What stands in when a reward leaves this parameter out. Author one for every "
                        + "optional parameter the command names, or it substitutes as empty.").add()
                .appendInherited(new KeyedCodec<>("Type", Codec.STRING, false),
                        (o, v) -> o.type = v, o -> o.type, (o, p) -> o.type = p.type)
                .metadata(EditorSchema.oneOfDocumented(
                        RewardParam.Type.TEXT.authored(), "Any text: an id, a word, a list",
                        RewardParam.Type.INTEGER.authored(), "A whole number",
                        RewardParam.Type.NUMBER.authored(), "A number that may have a fraction",
                        RewardParam.Type.BOOLEAN.authored(), "True or false"))
                .metadata(EditorSchema.defaultValue(RewardParam.Type.TEXT.authored()))
                .documentation("The shape of the value, which picks the box the Asset Editor shows for it on a "
                        + "reward of this kind: Text, Integer, Number or Boolean. Omit for Text. It changes "
                        + "nothing at payout: the value still reaches the command as written.").add()
                .appendInherited(new KeyedCodec<>("Description", Codec.STRING, false),
                        (o, v) -> o.description = v, o -> o.description, (o, p) -> o.description = p.description)
                .documentation("What the parameter means in game, one sentence the Asset Editor shows beside it on "
                        + "a reward of this kind.").add()
                .appendInherited(new KeyedCodec<>("Pick", EditorPick.CODEC, false),
                        (o, v) -> o.pick = v, o -> o.pick, (o, p) -> o.pick = p.pick)
                .documentation("How the Asset Editor offers a Text value: Asset for the editor's own picker over an "
                        + "asset type (Item, EntityEffect), or List for a pick list this server serves. Omit for "
                        + "a plain text box.").add()
                .build();

        public Param() {
        }

        /** Java-side factory; sets the same fields the codec fills. */
        @Nonnull
        public static Param of(@Nullable Boolean required, @Nullable String defaultValue) {
            Param p = new Param();
            p.required = required;
            p.defaultValue = defaultValue;
            return p;
        }

        @Nullable
        public Boolean getRequired() {
            return required;
        }

        @Nullable
        public String getDefault() {
            return defaultValue;
        }

        /** The authored {@code Type} word, unparsed; {@link RewardParam.Type#fromAuthored} reads it. */
        @Nullable
        public String getType() {
            return type;
        }

        /** The authored sentence, or null when the file writes none. */
        @Nullable
        public String getDescription() {
            return description == null || description.isBlank() ? null : description.trim();
        }

        /** How the editor offers the value, or null for a plain text box. */
        @Nullable
        public EditorPick getPick() {
            return pick == null || pick.isEmpty() ? null : pick;
        }

        /** {@link #required}, reader-defaulted to false. */
        public boolean isRequired() {
            return required != null && required;
        }

        /** True when a value stands in for an omitted parameter, so requiring it can never fire. */
        public boolean hasDefault() {
            return defaultValue != null;
        }
    }

    // ==================== Presentation ====================

    /**
     * How a reward of this kind READS, written once on the kind instead of on every reward.
     *
     * <p>A payout shown before it is granted has to be readable: a results screen showing
     * {@code "mmoawardxp {player} MINING 500"} has told the player nothing. Both leaves here are
     * DEFAULTS a reward may override by writing its own {@code NameKey} / {@code Icon}, and both are
     * ignored anywhere a reward is granted outright, because a screen nobody is looking at needs no
     * label.
     *
     * <p>The two are independent: a kind may name a label and no icon, an icon and no label, or both.
     *
     * <h2>{@code NameKey} is a template, not a key</h2>
     *
     * <p>It is written with the same {@code {Param}} placeholders the command line uses, and each one
     * is replaced by that parameter's VALUE, lower-cased - so one line covers a whole family of
     * localization keys:
     *
     * <pre>{@code
     * "NameKey": "mymod.reward.xp.{Skill}"     // Skill: "MINING"  ->  mymod.reward.xp.mining
     * }</pre>
     *
     * <p>Lower-casing is what makes that work in practice: parameter values are written the way the
     * command wants to read them ({@code MINING}, {@code ARTILLERY}), while localization keys are
     * conventionally lower-case, and a template that could not bridge the two would need a second
     * parameter carrying the same word twice.
     *
     * <p>A key spelled entirely by hand is simply a template with no placeholders in it, which is
     * what a kind whose rewards all read the same wants. A placeholder naming a parameter this kind
     * does not declare is LEFT STANDING, exactly as the command line leaves one.
     *
     * <p><b>Aim the template at a key family that already exists</b> wherever there is one. A kind
     * paying out a thing that is already named somewhere - a currency, an unlockable, an item - can
     * usually point straight at that thing's own name key and ship no new translations at all, and a
     * pack adding another one of those things then works with no further authoring.
     *
     * <h2>{@code Args} names what fills the key's blanks</h2>
     *
     * <p>Unauthored, the one blank {@code {0}} is the reward's amount, which is what a simple
     * "+{0} things" line wants. A key with more blanks than that lists what fills them, in order:
     *
     * <pre>{@code
     * "NameKey": "mymod.reward.line.xp",
     * "Args": ["Amount", "mymod.skill.{Skill}"]     // {0} = the amount, {1} = the skill's NAME
     * }</pre>
     *
     * <p>An entry naming one of this kind's declared parameters fills its blank with that
     * parameter's value - as a NUMBER when the value reads as one, so a {@code {0, number}} blank
     * groups its digits in the player's own locale. <b>An entry carrying a {@code .} or a
     * {@code {} is a localization-key template</b> (the same {@code {Param}} filling as
     * {@code NameKey}) whose resolved key fills the blank as a nested, client-translated name -
     * which is how a {@code Skill} parameter renders as the translated word for mining rather than
     * the literal {@code MINING}. An entry that is neither - a plain word naming no declared
     * parameter, almost always a mis-spelled one - is DROPPED: its blank renders empty rather than
     * as a raw token, and the content audit reports it.
     */
    public static final class Presentation {

        @Nullable protected String nameKey;
        @Nullable protected Icon icon;
        @Nullable protected String[] args;

        public static final BuilderCodec<Presentation> CODEC =
                BuilderCodec.builder(Presentation.class, Presentation::new)
                .appendInherited(new KeyedCodec<>("NameKey", Codec.STRING, false),
                        (o, v) -> o.nameKey = v, o -> o.nameKey, (o, p) -> o.nameKey = p.nameKey)
                .documentation("The localization key a reward of this kind reads under, written as a "
                        + "template: each {Param} is replaced by that parameter's VALUE, lower-cased, so "
                        + "\"mymod.reward.xp.{Skill}\" with Skill MINING asks for mymod.reward.xp.mining. "
                        + "Write it with no placeholders when every reward of this kind reads the same. "
                        + "Point it at a key family that already exists where one covers the need.").add()
                .appendInherited(new KeyedCodec<>("Icon", Icon.CODEC, false),
                        (o, v) -> o.icon = v, o -> o.icon, (o, p) -> o.icon = p.icon)
                .documentation("The item drawn beside the label. One item for every reward of this kind, "
                        + "or a per-value mapping when one parameter decides what it should be.").add()
                .appendInherited(new KeyedCodec<>("Args", Codec.STRING_ARRAY, false),
                        (o, v) -> o.args = v, o -> o.args, (o, p) -> o.args = p.args)
                .documentation("What fills the key's {0}, {1}, ... blanks, in order. An entry naming one "
                        + "of this kind's declared parameters fills in that parameter's value (as a number "
                        + "when it reads as one, so a {0, number} blank groups its digits per locale); an "
                        + "entry carrying a '.' or a '{' is a localization-key template, {Param} "
                        + "placeholders filled like NameKey's, rendered as a nested translated name; "
                        + "anything else - almost always a mis-spelled parameter name - is dropped and its "
                        + "blank renders empty, and the content audit reports it. Omit the list and the "
                        + "one blank {0} is the reward's amount.").add()
                .build();

        public Presentation() {
        }

        /** Java-side factory; sets the same fields the codec fills. */
        @Nonnull
        public static Presentation of(@Nullable String nameKey, @Nullable Icon icon) {
            return of(nameKey, icon, null);
        }

        /** As {@link #of(String, Icon)}, with the key's blank-filling {@code Args} named too. */
        @Nonnull
        public static Presentation of(@Nullable String nameKey, @Nullable Icon icon,
                @Nullable String[] args) {
            Presentation p = new Presentation();
            p.nameKey = nameKey;
            p.icon = icon;
            p.args = args == null ? null : args.clone();
            return p;
        }

        /**
         * The raw template, placeholders and all. {@link RewardKindAsset#presentationNameKey} is what
         * fills it in for one reward.
         */
        @Nullable
        public String getNameKey() {
            return nameKey;
        }

        /**
         * The icon rule. {@link RewardKindAsset#presentationIcon} is what answers it for one reward.
         */
        @Nullable
        public Icon getIcon() {
            return icon;
        }

        @Nullable
        public String[] getArgs() {
            return args;
        }

        /**
         * The authored blank-filling entries, in order, blanks dropped; empty when none were
         * authored, which is the caller's cue to bind the reward's amount as the one {@code {0}}.
         */
        @Nonnull
        public List<String> argsList() {
            if (args == null) {
                return List.of();
            }
            List<String> out = new ArrayList<>(args.length);
            for (String entry : args) {
                if (entry != null && !entry.isBlank()) {
                    out.add(entry.trim());
                }
            }
            return out;
        }
    }

    // ==================== Icon ====================

    /**
     * Which item stands for a reward of this kind: one item, or one per parameter value.
     *
     * <p>Three independent knobs. {@code Default} alone is a kind whose rewards all look the same.
     * Adding {@code ByParam} and {@code Values} says "the picture depends on this parameter", which is
     * how a skill-experience reward shows a pickaxe for mining and a bomb for artillery without the
     * screen knowing what a skill is. A value the map does not answer for falls back to
     * {@code Default}, so a mapping table is never a list of everything that exists - only of the
     * cases worth distinguishing.
     *
     * <pre>{@code
     * "Icon": {
     *   "ByParam": "Skill",
     *   "Default": "Rock_Crystal_Iridescent_Small",
     *   "Values": { "MINING": "Tool_Pickaxe_Crude", "ARTILLERY": "Weapon_Bomb" }
     * }
     * }</pre>
     *
     * <p>Map keys are matched case-insensitively against the parameter's value, so a value written the
     * way the command reads it ({@code MINING}) finds a mapping written any other way.
     *
     * <p><b>Extending a mapping table</b> is a {@code Parent}: {@code Values} merges per VALUE, so a
     * pack adding one entry keeps every entry it inherited. Re-shipping the kind's own id instead
     * REPLACES the kind, map and all - which is the right move when the whole table is being
     * rewritten, and the wrong one when a single row is being added.
     */
    public static final class Icon {

        @Nullable protected String defaultItem;
        @Nullable protected String byParam;
        @Nullable protected Map<String, String> values;

        public static final BuilderCodec<Icon> CODEC = BuilderCodec.builder(Icon.class, Icon::new)
                .appendInherited(new KeyedCodec<>("Default", Codec.STRING, false),
                        (o, v) -> o.defaultItem = v, o -> o.defaultItem,
                        (o, p) -> o.defaultItem = p.defaultItem)
                .documentation("The item id drawn when nothing more specific applies: the whole answer for "
                        + "a kind that always looks the same, and the fallback for a value the mapping "
                        + "below does not name. Leave it out to draw no icon at all.").add()
                .appendInherited(new KeyedCodec<>("ByParam", Codec.STRING, false),
                        (o, v) -> o.byParam = v, o -> o.byParam, (o, p) -> o.byParam = p.byParam)
                .documentation("The parameter whose value picks the icon, spelled as this kind's Params "
                        + "declares it. Omit it and every reward of this kind draws the Default.").add()
                .appendInherited(new KeyedCodec<>("Values",
                                new InheritMapCodec<>(Codec.STRING, LinkedHashMap::new), false),
                        (o, v) -> o.values = v, o -> o.values, (o, p) -> o.values = p.values)
                .documentation("Item id per value of the ByParam parameter, matched case-insensitively. "
                        + "Merged per VALUE under Parent inheritance, so a child adds one mapping and keeps "
                        + "the rest. Name only the values worth distinguishing; the others take the "
                        + "Default.").add()
                .build();

        public Icon() {
        }

        /** Java-side factory; sets the same fields the codec fills. */
        @Nonnull
        public static Icon of(@Nullable String defaultItem, @Nullable String byParam,
                @Nullable Map<String, String> values) {
            Icon i = new Icon();
            i.defaultItem = defaultItem;
            i.byParam = byParam;
            i.values = values;
            return i;
        }

        @Nullable
        public String getDefaultItem() {
            return defaultItem;
        }

        @Nullable
        public String getByParam() {
            return byParam;
        }

        @Nullable
        public Map<String, String> getValues() {
            return values;
        }

        /** The mapping table, with a null read as none so a caller never branches on it. */
        @Nonnull
        public Map<String, String> valuesOrEmpty() {
            return values == null ? Map.of() : values;
        }

        /**
         * The item mapped to {@code value}, matched case-insensitively, or null when nothing is
         * mapped to it - which is the caller's cue to fall back to {@link #getDefaultItem()}.
         */
        @Nullable
        public String valueFor(@Nullable String value) {
            if (value == null || value.isBlank()) {
                return null;
            }
            Map<String, String> mapped = valuesOrEmpty();
            String exact = mapped.get(value);
            if (exact != null && !exact.isBlank()) {
                return exact;
            }
            for (Map.Entry<String, String> entry : mapped.entrySet()) {
                if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(value)) {
                    return entry.getValue() == null || entry.getValue().isBlank() ? null : entry.getValue();
                }
            }
            return null;
        }
    }

    // ==================== Hands ====================

    /**
     * The item a kind's command hands over, so the ask-first room check can count it: {@code Item},
     * and {@code Count} for how many each reward of the kind hands over.
     *
     * <pre>{@code
     * "Hands": { "Item": "Furniture_Ancient_Chest_Small" }
     * }</pre>
     *
     * <p>Two independent leaves, each inherited on its own under {@code Parent}. {@code Item} alone is
     * one of that item per reward; a group with no {@code Item} counts nothing. A {@code Count} under 1
     * is read as 1, since a command that hands over an item hands over at least one, and the content
     * audit reports it. An {@code Item} no loaded item answers to is still counted, and the audit
     * reports it as a warning, never a refused file: the pack that ships the item may load later.
     *
     * <p>It changes no payout. The command runs exactly as written; this group only stops a payout
     * that asks first from promising room it does not have.
     */
    public static final class Hands {

        /** What {@link #effectiveCount()} answers when no positive {@code Count} is authored. */
        public static final int DEFAULT_COUNT = 1;

        @Nullable protected String item;
        @Nullable protected Integer count;

        public static final BuilderCodec<Hands> CODEC = BuilderCodec.builder(Hands.class, Hands::new)
                .appendInherited(new KeyedCodec<>("Item", Codec.STRING, false),
                        (o, v) -> o.item = v, o -> o.item, (o, p) -> o.item = p.item)
                .metadata(EditorSchema.assetRef(Item.class))
                .documentation("The item id the Command hands over (the item file's name). Leave it out and "
                        + "the room check counts nothing for this kind.").add()
                .appendInherited(new KeyedCodec<>("Count", Codec.INTEGER, false),
                        (o, v) -> o.count = v, o -> o.count, (o, p) -> o.count = p.count)
                .metadata(EditorSchema.defaultValue(DEFAULT_COUNT))
                .documentation("How many of the item one reward of this kind hands over, a whole number of "
                        + "1 or more. Omit for 1.").add()
                .build();

        public Hands() {
        }

        /** Java-side factory; sets the same fields the codec fills. */
        @Nonnull
        public static Hands of(@Nullable String item, @Nullable Integer count) {
            Hands h = new Hands();
            h.item = item;
            h.count = count;
            return h;
        }

        /** The authored item id, as written. */
        @Nullable
        public String getItem() {
            return item;
        }

        /** The authored count, as written. */
        @Nullable
        public Integer getCount() {
            return count;
        }

        /** The item id trimmed, or null when the group names none. */
        @Nullable
        public String itemId() {
            return item == null || item.isBlank() ? null : item.trim();
        }

        /** How many one reward hands over: the authored count, or {@link #DEFAULT_COUNT} below 1 or absent. */
        public int effectiveCount() {
            return count != null && count > 0 ? count : DEFAULT_COUNT;
        }
    }
}
