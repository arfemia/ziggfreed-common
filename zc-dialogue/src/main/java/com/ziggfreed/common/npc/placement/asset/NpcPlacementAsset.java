package com.ziggfreed.common.npc.placement.asset;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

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
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.SeasonLeaf;
import com.ziggfreed.common.codec.InheritMapCodec;
import com.ziggfreed.common.codec.ScalarStringCodec;
import com.ziggfreed.common.codec.Vec3;
import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.factor.ModGates;
import com.ziggfreed.common.npc.NpcDestinations;
import com.ziggfreed.common.npc.placement.registry.AnchorResolverRegistry;
import com.ziggfreed.common.season.SeasonGate;
import com.ziggfreed.common.ui.page.PageParts;
import com.ziggfreed.common.ui.page.PageSection;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.world.WorldSelector;

/**
 * "Put this NPC here, in these worlds, under these conditions" - one placement, authored at
 * {@code Server/ZiggfreedCommon/NpcPlacements/<id>.json}.
 *
 * <p>Pattern A: this codec IS the schema, the engine decodes straight into typed fields. Every
 * leaf of every nested group is registered with {@code appendInherited}, so a file carrying
 * {@code "Parent": "<id>"} that overrides one leaf still inherits every untouched sibling instead
 * of silently losing it. That is what makes "the same NPC, but standing in the temple" a
 * three-line file.
 *
 * <p>Authored shape (every group optional):
 * <pre>{@code
 * { "Enabled": true,
 *   "Identity": { "Role": "MyMod_Guide", "NpcId": "guide" },
 *   "Where":    { "Match": ["default"] },
 *   "Anchor":   { "WorldSpawn": { "Offset": {"X": 2.5}, "Yaw": 180 } },
 *   "Requires": { "Factors": [ {"Factor": "yourmod:feature", "Param": "shop", "Min": 1} ] },
 *   "Limits":   { "SpawnChance": 1.0, "OncePerWorld": true },
 *   "Lifecycle":{ "KeepAlive": true, "Fortify": true },
 *   "Interact": { "Dialogue": "guide_intro" },
 *   "Props":    [ { "Item": "Furniture_Tavern_Table", "Offset": {"Z": 1.5}, "Yaw": 90 } ],
 *   "Trainer":  { "Tracks": ["Mining"] } }
 * }</pre>
 *
 * <p><b>The groups, and why each is where it is.</b>
 * <ul>
 *   <li><b>{@link Identity}</b> - who stands there. {@code Role} names an NPC role, which owns
 *       everything about the character: the look, the nameplate, the press-F prompt, what it wears
 *       and holds. Two placements standing the same character in different worlds name the same
 *       role; a character that should look or read differently gets its own role file, most often
 *       a three-line native {@code Variant} of a shared template. {@code NpcId} and
 *       {@code Aliases} are what CONTENT calls this character - a quest's giver, a hand-in target,
 *       a talk objective - and both are optional: unauthored, the placement answers to its own
 *       id.</li>
 *   <li><b>{@code Where}</b> - a {@link WorldSelector}, the shared world-targeting vocabulary.
 *       The group carries no default of its own; THIS read site treats a null or empty
 *       {@code Where} as {@code Match: ["default"]}, i.e. the ordinary persistent world, which a
 *       stock Hytale server calls {@code default}.</li>
 *   <li><b>{@link Anchor}</b> - where in the world. Five INDEPENDENT nullable groups, never a
 *       placement-mode enum: authoring several produces the UNION of their resolved positions,
 *       each an independent instance. See that class for the multi-anchor rules.</li>
 *   <li><b>{@link Requires}</b> - whether it appears at all, in authored terms (see
 *       {@link FactorCondition}); it feeds the same gate chain an admin override does.</li>
 *   <li><b>{@code Season}</b> - the calendar event it stands for; outside that event's run it is not
 *       placed, and a standing NPC is despawned on the next sweep.</li>
 *   <li><b>{@link SeasonEntry Seasons}</b> (since 2.5.3) - one character through several events, each
 *       entry with its own look, conversation, spot and props; the first entry whose event runs is in
 *       effect ({@link #inEffect()}), and the list replaces {@code Season} as the season gate.</li>
 *   <li><b>{@link Limits}</b> - how many, and how likely.</li>
 *   <li><b>{@link Lifecycle}</b> - what happens to it afterwards. Every knob is OPT-IN and
 *       defaults false, because each one costs something (a pinned chunk, a re-place, a health
 *       pool) that a placement should only pay for when it asks to.</li>
 *   <li><b>{@link Interact}</b> - what press-F opens. {@code Dialogue} is the terse spelling of a
 *       conversation, {@code Open} names any registered destination; both are the same value
 *       underneath, so author one or the other.</li>
 *   <li><b>{@link Prop Props}</b> - decorations drawn at the placement's spot while it stands (a
 *       feast table beside a seasonal cook), gone with it. With props, {@code Identity.Role} is
 *       optional: a placement naming no role draws only its props, with no NPC, no conversation and
 *       nothing to press F on.</li>
 *   <li><b>{@link Trainer}</b> - makes the character a trainer: what it teaches and the parts of its
 *       trainer page. A placement without it is no trainer.</li>
 *   <li><b>{@code Replaces}</b> - other placements, any mod's, that stand down in a world while this one
 *       stands there, and come back when it does not ({@code registry/PlacementGates}): how a mod puts its own
 *       character in another's place without a copy of the other's file.</li>
 * </ul>
 *
 * <p>To re-tune a placement someone else shipped, override the file by id (a same-named file in a
 * later pack or in the owner layer), or ship your own file with {@code "Parent"} set to theirs and
 * author only the leaves you change. To stop one entirely without editing any file, use the owner
 * override at {@code mods/ziggfreedcommon/npc-placements.json}.
 */
public final class NpcPlacementAsset
        implements JsonAssetWithMap<String, DefaultAssetMap<String, NpcPlacementAsset>> {

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private Boolean enabled;
    @Nullable private Identity identity;
    @Nullable private WorldSelector where;
    @Nullable private Anchor anchor;
    @Nullable private Requires requires;
    @Nullable private Limits limits;
    @Nullable private Lifecycle lifecycle;
    @Nullable private Interact interact;
    @Nullable private Prop[] props;
    @Nullable private Trainer trainer;
    @Nullable private String season;
    @Nullable private SeasonEntry[] seasons;
    @Nullable private String[] replaces;

    /**
     * Set only on a view {@link #inEffect()} builds from an entry with an {@code Anchor} of its own: the tag its
     * anchor keys carry, so that entry's standing is its own instance. Never decoded, never encoded.
     */
    @Nullable private String anchorTag;

    public static final AssetBuilderCodec<String, NpcPlacementAsset> CODEC = SeasonLeaf.append(AssetBuilderCodec.builder(
                    NpcPlacementAsset.class,
                    NpcPlacementAsset::new,
                    Codec.STRING,
                    // Canonicalize the id at decode: the engine's asset key is the verbatim
                    // filename, while every consumer (the ledger, owner overrides, a binding
                    // lookup) addresses it lowercased. One transform, at the one decode
                    // authority, keeps getId() canonical everywhere.
                    (a, id) -> a.id = id == null ? null : id.toLowerCase(Locale.ROOT),
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            // An optional human-readable echo of the asset key (the authoritative key is the
            // filename), consumed by a no-op setter and emitted on encode for round-trip.
            .append(new KeyedCodec<>("Name", Codec.STRING, false),
                    (a, name) -> { /* no-op: the id comes from the filename */ },
                    a -> a.id)
            .add()
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether this placement may appear at all; unauthored means true. Setting false is a "
                    + "permanent off switch in the content itself, and despawns a standing NPC on the next sweep.")
            .add()
            .appendInherited(new KeyedCodec<>("Identity", Identity.CODEC, false),
                    (a, v) -> a.identity = v, a -> a.identity, (a, p) -> a.identity = p.identity)
            .documentation("Who stands here: the NPC role to place, plus the character id content binds to.")
            .add()
            .appendInherited(new KeyedCodec<>("Where", WorldSelector.CODEC, false),
                    (a, v) -> a.where = v, a -> a.where, (a, p) -> a.where = p.where)
            .documentation("Which worlds this placement PUTS AN NPC IN: Match (world-name patterns), "
                    + "GameplayConfig (exact config keys) and ExcludeMatch. Placement does nothing here, "
                    + "since a placement cannot follow another placement. Leave it out and the "
                    + "placement stands in the world named 'default', the ordinary persistent world "
                    + "players log into rather than any instance. It governs placement and nothing "
                    + "else: an NPC standing in some other world, by whatever route it got there, "
                    + "still answers press-F normally.")
            .add()
            .appendInherited(new KeyedCodec<>("Anchor", Anchor.CODEC, false),
                    (a, v) -> a.anchor = v, a -> a.anchor, (a, p) -> a.anchor = p.anchor)
            .documentation("Where in the world. Author any combination of the five groups; they produce the union "
                    + "of their positions.")
            .add()
            .appendInherited(new KeyedCodec<>("Requires", Requires.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation("Authored gate conditions. A condition on a factor nobody registered fails closed, so "
                    + "the placement simply does not appear.")
            .add()
            .appendInherited(new KeyedCodec<>("Limits", Limits.CODEC, false),
                    (a, v) -> a.limits = v, a -> a.limits, (a, p) -> a.limits = p.limits)
            .documentation("How many of this placement may stand in one world, and how likely each one is.")
            .add()
            .appendInherited(new KeyedCodec<>("Lifecycle", Lifecycle.CODEC, false),
                    (a, v) -> a.lifecycle = v, a -> a.lifecycle, (a, p) -> a.lifecycle = p.lifecycle)
            .documentation("Opt-in upkeep knobs: keep the chunk loaded, re-place after loss, fortify health.")
            .add()
            .appendInherited(new KeyedCodec<>("Interact", Interact.CODEC, false),
                    (a, v) -> a.interact = v, a -> a.interact, (a, p) -> a.interact = p.interact)
            .documentation("What pressing F on this NPC opens: a conversation, or any destination a mod on "
                    + "this server registered.")
            .add()
            .appendInherited(new KeyedCodec<>("Props", new ArrayCodec<>(Prop.CODEC, Prop[]::new), false),
                    (a, v) -> a.props = v, a -> a.props, (a, p) -> a.props = p.props)
            .documentation("Decorations drawn at this placement's spot while it stands, such as a table beside "
                    + "a cook: one still item per entry, which a swing or an arrow passes through and nobody can "
                    + "sit on, pick up or press F on. They go whenever the placement does (its season ending, its "
                    + "Requires failing, an owner switching it off). With Props, Identity.Role is optional: a "
                    + "placement naming no role draws only its props. Authoring this replaces the parent's whole "
                    + "list rather than adding to it.")
            .add()
            .appendInherited(new KeyedCodec<>("Trainer", Trainer.CODEC, false),
                    (a, v) -> a.trainer = v, a -> a.trainer, (a, p) -> a.trainer = p.trainer)
            .documentation("Makes the character standing here a trainer: the tracks or categories it teaches, and "
                    + "what its trainer page shows. A placement without it is no trainer. Its page lists every pick "
                    + "whose Where names this placement, the quests this character gives, and a respec for each "
                    + "track it teaches. Open the page with the Trainer destination (a conversation's Open, or this "
                    + "placement's Interact) or the ZigOpenTrainer interaction.")
            .add()
            .appendInherited(new KeyedCodec<>("Seasons", new ArrayCodec<>(SeasonEntry.CODEC, SeasonEntry[]::new), false),
                    (a, v) -> a.seasons = v, a -> a.seasons, (a, p) -> a.seasons = p.seasons)
            .documentation("One character through several calendar events: each entry names an event (Season) "
                    + "and, for while it is the entry in effect, its own Role (the look), Interact (what press-F "
                    + "opens), Anchor (where it stands) and Props. The entry in effect is the first one, in list "
                    + "order, whose event is running; a leaf it leaves out reads this file's own. With at least "
                    + "one entry the NPC stands while any listed event runs, and this file's own Season is not "
                    + "read. The character's id never changes (Identity.NpcId, else this file's Identity.Role), "
                    + "so quests and talk steps find it in every season. A new Role changes the standing NPC in "
                    + "place; a new Anchor stands it at the new spot instead of the old one. Both happen when an "
                    + "event starts or ends and when the NPC is loaded, with no restart. Authoring this "
                    + "replaces the parent's whole list.")
            .add()
            .appendInherited(new KeyedCodec<>("Replaces", Codec.STRING_ARRAY, false),
                    (a, v) -> a.replaces = v, a -> a.replaces, (a, p) -> a.replaces = p.replaces)
            .documentation("The characters this placement stands in for: other placements' ids, from any mod, that "
                    + "stand down in a world while this placement stands there: switched on, by its own Enabled and the server owner's switch, in season, its "
                    + "Requires passing and its Where naming that world. They come back on the next sweep once it "
                    + "does not, so switching this placement off, or anything it waits on going away, brings them "
                    + "back. This is how a mod puts its own character in another's place without a copy of the "
                    + "other's file. Ids match without regard to case; this placement's own id is ignored. Authoring "
                    + "this replaces the parent's whole list.")
            .add(),
                    (a, v) -> a.season = v, a -> a.season)
            .build();

    public NpcPlacementAsset() {
    }

    /** Java-side construction (tests, a consumer building a placement in code). */
    @Nonnull
    public static NpcPlacementAsset of(@Nonnull String id, @Nullable Boolean enabled, @Nullable Identity identity,
            @Nullable WorldSelector where, @Nullable Anchor anchor, @Nullable Requires requires,
            @Nullable Limits limits, @Nullable Lifecycle lifecycle, @Nullable Interact interact) {
        NpcPlacementAsset a = new NpcPlacementAsset();
        a.id = id.toLowerCase(Locale.ROOT);
        a.enabled = enabled;
        a.identity = identity;
        a.where = where;
        a.anchor = anchor;
        a.requires = requires;
        a.limits = limits;
        a.lifecycle = lifecycle;
        a.interact = interact;
        return a;
    }

    /** As the nine-group {@code of}, with the decorations it draws (none authored when {@code props} is empty). */
    @Nonnull
    public static NpcPlacementAsset of(@Nonnull String id, @Nullable Boolean enabled, @Nullable Identity identity,
            @Nullable WorldSelector where, @Nullable Anchor anchor, @Nullable Requires requires,
            @Nullable Limits limits, @Nullable Lifecycle lifecycle, @Nullable Interact interact,
            @Nullable Prop... props) {
        NpcPlacementAsset a = of(id, enabled, identity, where, anchor, requires, limits, lifecycle, interact);
        a.props = props == null ? null : props.clone();
        return a;
    }

    @Override
    public String getId() {
        return id;
    }

    /** {@code Enabled}, reader-defaulted to {@code true} (a placement ships on unless it says otherwise). */
    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    /**
     * The calendar event this placement stands for, trimmed, or null when it stands all year. Not the season
     * gate when {@code Seasons} lists an entry ({@link #inSeason()} reads the list then).
     */
    @Nullable
    public String getSeason() {
        return SeasonGate.normalize(season);
    }

    @Nullable
    public Identity getIdentity() {
        return identity;
    }

    @Nullable
    public WorldSelector getWhere() {
        return where;
    }

    @Nullable
    public Anchor getAnchor() {
        return anchor;
    }

    @Nullable
    public Requires getRequires() {
        return requires;
    }

    @Nullable
    public Limits getLimits() {
        return limits;
    }

    @Nullable
    public Lifecycle getLifecycle() {
        return lifecycle;
    }

    @Nullable
    public Interact getInteract() {
        return interact;
    }

    /**
     * The decorations this placement draws, in authored order (an entry's place in the list is its
     * identity): empty when it authors none, never null. An entry may be null where the file wrote one.
     */
    @Nonnull
    public List<Prop> getProps() {
        return props == null || props.length == 0 ? List.of()
                : Collections.unmodifiableList(Arrays.asList(props.clone()));
    }

    /**
     * True when at least one prop entry is authored. That is what makes {@code Identity.Role}
     * optional: a placement with props and no role draws only its props.
     */
    public boolean hasProps() {
        return props != null && props.length > 0;
    }

    /**
     * True when this placement draws props and names no {@code Identity.Role}, so it stands no NPC: nothing to press F
     * on, no quest list, no identity. The one answer to that question for the sweep, the admin page, the audit and a
     * consumer's own checks.
     */
    public boolean isPropsOnly() {
        return hasProps() && (identity == null || !identity.namesRole());
    }

    /**
     * True when this placement names something to place: an {@code Identity} or props. One naming neither describes
     * no placement by itself (the validator's {@code NO_IDENTITY}); in the owner's file that is a change to a placement
     * some layer below ships, which waits for that placement to load ({@link NpcPlacementOverrides#applyOwnerLayer}).
     */
    public boolean namesSomethingToPlace() {
        return identity != null || hasProps();
    }

    /** The trainer block, or null for a placement that is no trainer. */
    @Nullable
    public Trainer getTrainer() {
        return trainer;
    }

    /** True when this placement authors a trainer block (whether it stands right now is the gates' to say). */
    public boolean isTrainer() {
        return trainer != null;
    }

    /**
     * The placements this one stands in for, held down while it stands ({@code Replaces}): lower-cased and trimmed,
     * blanks and this placement's own id dropped, each once, in authored order. Empty when it lists none.
     */
    @Nonnull
    public List<String> getReplaces() {
        if (replaces == null || replaces.length == 0) {
            return List.of();
        }
        List<String> out = new ArrayList<>(replaces.length);
        for (String raw : replaces) {
            String other = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
            if (!other.isEmpty() && !other.equals(id) && !out.contains(other)) {
                out.add(other);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** True when {@code Replaces} lists this placement's own id, which holds nothing down (an audit's read). */
    public boolean replacesItself() {
        if (replaces == null || id == null) {
            return false;
        }
        for (String raw : replaces) {
            if (raw != null && raw.trim().equalsIgnoreCase(id)) {
                return true;
            }
        }
        return false;
    }

    // ==================== Seasons ====================

    /** The authored {@code Seasons} entries, in list order (a null entry dropped); empty when it lists none. */
    @Nonnull
    public List<SeasonEntry> getSeasons() {
        if (seasons == null || seasons.length == 0) {
            return List.of();
        }
        List<SeasonEntry> out = new ArrayList<>(seasons.length);
        for (SeasonEntry entry : seasons) {
            if (entry != null) {
                out.add(entry);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** True when {@code Seasons} lists at least one entry, so it, not {@code Season}, decides when this stands. */
    public boolean hasSeasons() {
        if (seasons == null) {
            return false;
        }
        for (SeasonEntry entry : seasons) {
            if (entry != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * The {@code Seasons} entry in effect right now: the first, in list order, whose calendar event is running
     * (zc-core {@code SeasonGate}, a blank one always); null when the placement lists none or none runs.
     */
    @Nullable
    public SeasonEntry activeSeason() {
        if (seasons == null) {
            return null;
        }
        for (SeasonEntry entry : seasons) {
            if (entry != null && SeasonGate.live(entry.getSeason())) {
                return entry;
            }
        }
        return null;
    }

    /**
     * Is this placement's season running: with {@code Seasons}, any listed entry's event; otherwise its own
     * {@code Season} leaf (blank is all year). The season gate's one read.
     */
    public boolean inSeason() {
        return hasSeasons() ? activeSeason() != null : SeasonGate.live(getSeason());
    }

    /**
     * This placement as it stands RIGHT NOW. Itself, unless {@code Seasons} has an entry in effect
     * ({@link #activeSeason()}); then a view whose {@code Role}, {@code Interact}, {@code Anchor} and
     * {@code Props} are that entry's where it authors them and this file's where it does not. Each is
     * replaced whole, never merged (an anchor is a set of places, so a merged one would stand the NPC at
     * both). The view keeps every other leaf, and its {@code Identity.NpcId} is always the character's own
     * (this file's {@code NpcId}, else its {@code Role}), so a season's role never changes who stands here.
     * An entry with its own {@code Anchor} tags the view ({@link #anchorTag()}), and every position its
     * anchor resolves carries the tag, so that season's standing is an instance of its own.
     *
     * <p>What the sweep places, what press-F opens and what a standing NPC should wear all read this view;
     * the identity index, the audit and the owner switch read the file. A fresh view per call: cheap, and
     * read live, so a season starting or ending needs nothing cached dropped.
     */
    @Nonnull
    public NpcPlacementAsset inEffect() {
        SeasonEntry entry = activeSeason();
        String role = entry == null ? null : entry.roleId();
        if (entry == null || (role == null && entry.interact == null && entry.anchor == null && entry.props == null)) {
            return this;
        }
        NpcPlacementAsset view = copy();
        if (role != null) {
            String npcId = identity == null ? null : identity.npcId;
            if (npcId == null || npcId.isBlank()) {
                npcId = identity == null ? null : identity.role;
            }
            view.identity = Identity.of(role, npcId, identity == null ? null : identity.aliases);
        }
        if (entry.interact != null) {
            view.interact = entry.interact;
        }
        if (entry.anchor != null) {
            view.anchor = entry.anchor;
            view.anchorTag = entry.tag();
        }
        if (entry.props != null) {
            view.props = entry.props;
        }
        return view;
    }

    /**
     * The tag this view's anchor keys carry: the entry's, when the {@code Seasons} entry in effect authors an
     * {@code Anchor} of its own; null when the file's own anchor stands (the file itself, or a view whose entry
     * keeps it).
     */
    @Nullable
    public String anchorTag() {
        return anchorTag;
    }

    /**
     * Does a standing instance keyed {@code anchorKey} belong to this placement as it stands now? Always
     * true without {@code Seasons}; with them, true exactly when the key carries the tag the entry in effect
     * stands under ({@link #anchorTagOf}), so a copy left at a season's old spot is taken away at the switch,
     * and so is a copy under a tag no entry carries any more (an entry renamed, dropped or stripped of its
     * {@code Anchor} by a pack update). Never asks whether the anchor resolves (absence proves nothing here
     * either).
     */
    public boolean ownsAnchorKey(@Nullable String anchorKey) {
        if (!hasSeasons()) {
            return true;
        }
        return Objects.equals(anchorTagOf(anchorKey), inEffect().anchorTag());
    }

    /**
     * The season tag an anchor key carries ({@code worldspawn:@christmas~0} carries {@code christmas}), or null
     * for an untagged key, the file's own anchor. A key is tagged only when its instance id opens with
     * {@link SeasonEntry#TAG_MARK} and holds {@link SeasonEntry#TAG_SEPARATOR}, so an ordinary id holding the
     * separator stays untagged, and a tag no current entry carries still reads as a tag (a copy nobody owns).
     * PURE.
     */
    @Nullable
    public static String anchorTagOf(@Nullable String anchorKey) {
        if (anchorKey == null) {
            return null;
        }
        int mark = anchorKey.indexOf(':') + 1;
        if (mark >= anchorKey.length() || anchorKey.charAt(mark) != SeasonEntry.TAG_MARK) {
            return null;
        }
        int tilde = anchorKey.indexOf(SeasonEntry.TAG_SEPARATOR, mark + 1);
        return tilde < 0 ? null : anchorKey.substring(mark + 1, tilde);
    }

    /**
     * A copy of this placement listing {@code entries} as its {@code Seasons} (Java-side construction: tests,
     * a consumer building a placement in code).
     */
    @Nonnull
    public NpcPlacementAsset withSeasons(@Nullable SeasonEntry... entries) {
        NpcPlacementAsset copy = copy();
        copy.seasons = entries == null ? null : entries.clone();
        copy.anchorTag = null;
        return copy;
    }

    /** A shallow copy, every field shared. */
    @Nonnull
    private NpcPlacementAsset copy() {
        NpcPlacementAsset copy = new NpcPlacementAsset();
        copy.id = id;
        copy.data = data;
        copy.enabled = enabled;
        copy.identity = identity;
        copy.where = where;
        copy.anchor = anchor;
        copy.requires = requires;
        copy.limits = limits;
        copy.lifecycle = lifecycle;
        copy.interact = interact;
        copy.props = props;
        copy.trainer = trainer;
        copy.season = season;
        copy.seasons = seasons;
        copy.replaces = replaces;
        copy.anchorTag = anchorTag;
        return copy;
    }

    // ==================== Identity ====================

    /** Who stands at this placement. */
    public static final class Identity {

        @Nullable protected String role;
        @Nullable protected String npcId;
        @Nullable protected String[] aliases;

        public static final BuilderCodec<Identity> CODEC = BuilderCodec.builder(Identity.class, Identity::new)
                .appendInherited(new KeyedCodec<>("Role", Codec.STRING, false),
                        (o, v) -> o.role = v, o -> o.role, (o, p) -> o.role = p.role)
                .documentation("The NPC role id to place. The role file owns everything about the character - the "
                        + "look, the nameplate, the press-F prompt, what it wears and holds - so a placement that "
                        + "names no role has nothing to spawn.").add()
                .appendInherited(new KeyedCodec<>("NpcId", Codec.STRING, false),
                        (o, v) -> o.npcId = v, o -> o.npcId, (o, p) -> o.npcId = p.npcId)
                .documentation("The character id content binds to: a quest's giver, a hand-in target, a talk "
                        + "objective's target, and the waypoint marked for it. Unauthored, the character IS "
                        + "its Role, so an ordinary placement needs no line here at all and two placements of "
                        + "one role are two standings of one character - a quest bound to it is offered, "
                        + "credited and handed in at either. Author an id to opt OUT of that and become a "
                        + "character nothing else answers to, which is how a quest step is scoped to one "
                        + "standing.").add()
                .appendInherited(new KeyedCodec<>("Aliases", Codec.STRING_ARRAY, false),
                        (o, v) -> o.aliases = v, o -> o.aliases, (o, p) -> o.aliases = p.aliases)
                .documentation("Further ids this placement also ANSWERS to, one per entry, for the same "
                        + "character standing somewhere else. The primary is what the placement IS; an alias "
                        + "is only what it responds to, and aliases go one way. Authoring this replaces the "
                        + "parent's whole list rather than adding to it.").add()
                .build();

        public Identity() {
        }

        @Nonnull
        public static Identity of(@Nullable String role) {
            return of(role, null, null);
        }

        /** As {@link #of(String)}, with the character id it answers as and its further ids. */
        @Nonnull
        public static Identity of(@Nullable String role, @Nullable String npcId, @Nullable String[] aliases) {
            Identity i = new Identity();
            i.role = role;
            i.npcId = npcId;
            i.aliases = aliases == null ? null : aliases.clone();
            return i;
        }

        @Nullable
        public String getRole() {
            return role;
        }

        /**
         * The character id this placement IS, or null when it authors none - in which case the
         * character is its {@link #getRole() role} (see {@code npc/NpcIdentities}).
         */
        @Nullable
        public String getNpcId() {
            return npcId;
        }

        /** The further ids this placement also answers to, or null when it lists none. */
        @Nullable
        public String[] getAliases() {
            return aliases == null ? null : aliases.clone();
        }

        /** True when a role id is authored, which is the minimum for anything to be spawnable. */
        public boolean namesRole() {
            return role != null && !role.isBlank();
        }
    }

    // ==================== Anchor ====================

    /**
     * Where in a matching world the NPC stands. Five INDEPENDENT nullable groups rather than one
     * placement-mode enum, so a placement can say "at the world spawn AND at every matching
     * structure" without the schema growing a new enum value for the combination.
     *
     * <p><b>Multi-anchor semantics.</b> Several authored groups produce the UNION of their
     * resolved positions, each an independent instance keyed by its anchor kind plus an instance
     * id (so two matching structures are two NPCs, not one). {@code Limits.MaxPerWorld} counts
     * ACROSS the union rather than per group, and {@code Limits.OncePerWorld} collapses the union
     * to the first resolved position in declaration order: WorldSpawn, Coords, Structure, Zone,
     * Custom.
     */
    public static final class Anchor {

        @Nullable protected WorldSpawn worldSpawn;
        @Nullable protected Coords coords;
        @Nullable protected Structure structure;
        @Nullable protected Zone zone;
        @Nullable protected Custom custom;

        public static final BuilderCodec<Anchor> CODEC = BuilderCodec.builder(Anchor.class, Anchor::new)
                .appendInherited(new KeyedCodec<>("WorldSpawn", WorldSpawn.CODEC, false),
                        (o, v) -> o.worldSpawn = v, o -> o.worldSpawn, (o, p) -> o.worldSpawn = p.worldSpawn)
                .documentation("Stand at the world's own spawn point, plus an offset.").add()
                .appendInherited(new KeyedCodec<>("Coords", Coords.CODEC, false),
                        (o, v) -> o.coords = v, o -> o.coords, (o, p) -> o.coords = p.coords)
                .documentation("Stand at fixed world coordinates. Only useful in a world whose layout you control.").add()
                .appendInherited(new KeyedCodec<>("Structure", Structure.CODEC, false),
                        (o, v) -> o.structure = v, o -> o.structure, (o, p) -> o.structure = p.structure)
                .documentation("Stand beside a matching worldgen spawn marker, so the NPC lands in a generated "
                        + "village or camp instead of an arbitrary spot.").add()
                .appendInherited(new KeyedCodec<>("Zone", Zone.CODEC, false),
                        (o, v) -> o.zone = v, o -> o.zone, (o, p) -> o.zone = p.zone)
                .documentation("Stand where a named zone was discovered. A consumer supplies the discovery trigger.").add()
                .appendInherited(new KeyedCodec<>("Custom", Custom.CODEC, false),
                        (o, v) -> o.custom = v, o -> o.custom, (o, p) -> o.custom = p.custom)
                .documentation("Stand wherever a registered anchor provider says. The extension point for a mod that "
                        + "owns positions this library knows nothing about.").add()
                .build();

        public Anchor() {
        }

        @Nonnull
        public static Anchor of(@Nullable WorldSpawn worldSpawn, @Nullable Coords coords,
                @Nullable Structure structure, @Nullable Zone zone, @Nullable Custom custom) {
            Anchor a = new Anchor();
            a.worldSpawn = worldSpawn;
            a.coords = coords;
            a.structure = structure;
            a.zone = zone;
            a.custom = custom;
            return a;
        }

        @Nullable
        public WorldSpawn getWorldSpawn() {
            return worldSpawn;
        }

        @Nullable
        public Coords getCoords() {
            return coords;
        }

        @Nullable
        public Structure getStructure() {
            return structure;
        }

        @Nullable
        public Zone getZone() {
            return zone;
        }

        @Nullable
        public Custom getCustom() {
            return custom;
        }

        /** True when no anchor group is authored at all, so this placement has nowhere to stand. */
        public boolean isBlank() {
            return worldSpawn == null && coords == null && structure == null && zone == null && custom == null;
        }

        /** The world spawn point plus an offset. */
        public static final class WorldSpawn {

            @Nullable protected Vec3 offset;
            @Nullable protected Double yaw;

            public static final BuilderCodec<WorldSpawn> CODEC =
                    BuilderCodec.builder(WorldSpawn.class, WorldSpawn::new)
                            .appendInherited(new KeyedCodec<>("Offset", Vec3.CODEC, false),
                                    (o, v) -> o.offset = v, o -> o.offset, (o, p) -> o.offset = p.offset)
                            .documentation("World-space shift from the spawn point, in blocks. Unauthored axes are 0.").add()
                            .appendInherited(new KeyedCodec<>("Yaw", Codec.DOUBLE, false),
                                    (o, v) -> o.yaw = v, o -> o.yaw, (o, p) -> o.yaw = p.yaw)
                            .documentation("Facing in degrees; unauthored means 0.").add()
                            .build();

            public WorldSpawn() {
            }

            @Nonnull
            public static WorldSpawn of(@Nullable Vec3 offset, @Nullable Double yaw) {
                WorldSpawn w = new WorldSpawn();
                w.offset = offset;
                w.yaw = yaw;
                return w;
            }

            @Nullable
            public Vec3 getOffset() {
                return offset;
            }

            @Nullable
            public Double getYaw() {
                return yaw;
            }

            public float effectiveYaw() {
                return yaw != null ? yaw.floatValue() : 0.0f;
            }
        }

        /** Fixed world coordinates. */
        public static final class Coords {

            @Nullable protected Double x;
            @Nullable protected Double y;
            @Nullable protected Double z;
            @Nullable protected Double yaw;

            public static final BuilderCodec<Coords> CODEC = BuilderCodec.builder(Coords.class, Coords::new)
                    .appendInherited(new KeyedCodec<>("X", Codec.DOUBLE, false),
                            (o, v) -> o.x = v, o -> o.x, (o, p) -> o.x = p.x)
                    .documentation("World X in blocks.").add()
                    .appendInherited(new KeyedCodec<>("Y", Codec.DOUBLE, false),
                            (o, v) -> o.y = v, o -> o.y, (o, p) -> o.y = p.y)
                    .documentation("World Y in blocks.").add()
                    .appendInherited(new KeyedCodec<>("Z", Codec.DOUBLE, false),
                            (o, v) -> o.z = v, o -> o.z, (o, p) -> o.z = p.z)
                    .documentation("World Z in blocks.").add()
                    .appendInherited(new KeyedCodec<>("Yaw", Codec.DOUBLE, false),
                            (o, v) -> o.yaw = v, o -> o.yaw, (o, p) -> o.yaw = p.yaw)
                    .documentation("Facing in degrees; unauthored means 0.").add()
                    .build();

            public Coords() {
            }

            @Nonnull
            public static Coords of(@Nullable Double x, @Nullable Double y, @Nullable Double z, @Nullable Double yaw) {
                Coords c = new Coords();
                c.x = x;
                c.y = y;
                c.z = z;
                c.yaw = yaw;
                return c;
            }

            @Nullable
            public Double getX() {
                return x;
            }

            @Nullable
            public Double getY() {
                return y;
            }

            @Nullable
            public Double getZ() {
                return z;
            }

            @Nullable
            public Double getYaw() {
                return yaw;
            }

            public float effectiveYaw() {
                return yaw != null ? yaw.floatValue() : 0.0f;
            }

            /** True when all three axes are authored, which is the minimum for a usable position. */
            public boolean isComplete() {
                return x != null && y != null && z != null;
            }
        }

        /**
         * Beside a worldgen spawn marker. The three match lists are an ANY-of allow-list and are
         * FAIL-CLOSED together: authoring none anchors to nothing, so a typo leaves the NPC
         * absent rather than standing beside every marker in the world.
         */
        public static final class Structure {

            @Nullable protected String[] markerIds;
            @Nullable protected String[] roles;
            @Nullable protected String[] keyContains;
            @Nullable protected Vec3 offset;
            @Nullable protected Double yaw;

            public static final BuilderCodec<Structure> CODEC = BuilderCodec.builder(Structure.class, Structure::new)
                    .appendInherited(new KeyedCodec<>("MarkerIds", Codec.STRING_ARRAY, false),
                            (o, v) -> o.markerIds = v, o -> o.markerIds, (o, p) -> o.markerIds = p.markerIds)
                    .documentation("Spawn-marker asset ids to anchor to, matched case-insensitively.").add()
                    .appendInherited(new KeyedCodec<>("Roles", Codec.STRING_ARRAY, false),
                            (o, v) -> o.roles = v, o -> o.roles, (o, p) -> o.roles = p.roles)
                    .documentation("NPC role names the marker itself can spawn; anchors to any marker offering one.").add()
                    .appendInherited(new KeyedCodec<>("KeyContains", Codec.STRING_ARRAY, false),
                            (o, v) -> o.keyContains = v, o -> o.keyContains, (o, p) -> o.keyContains = p.keyContains)
                    .documentation("Substrings of the marker id, for matching a family of markers without listing each.").add()
                    .appendInherited(new KeyedCodec<>("Offset", Vec3.CODEC, false),
                            (o, v) -> o.offset = v, o -> o.offset, (o, p) -> o.offset = p.offset)
                    .documentation("World-space shift from the marker, in blocks. Unauthored axes are 0.").add()
                    .appendInherited(new KeyedCodec<>("Yaw", Codec.DOUBLE, false),
                            (o, v) -> o.yaw = v, o -> o.yaw, (o, p) -> o.yaw = p.yaw)
                    .documentation("Facing in degrees; unauthored means 0.").add()
                    .build();

            public Structure() {
            }

            @Nonnull
            public static Structure of(@Nullable String[] markerIds, @Nullable String[] roles,
                    @Nullable String[] keyContains, @Nullable Vec3 offset, @Nullable Double yaw) {
                Structure s = new Structure();
                s.markerIds = markerIds;
                s.roles = roles;
                s.keyContains = keyContains;
                s.offset = offset;
                s.yaw = yaw;
                return s;
            }

            @Nullable
            public String[] getMarkerIds() {
                return markerIds;
            }

            @Nullable
            public String[] getRoles() {
                return roles;
            }

            @Nullable
            public String[] getKeyContains() {
                return keyContains;
            }

            @Nullable
            public Vec3 getOffset() {
                return offset;
            }

            @Nullable
            public Double getYaw() {
                return yaw;
            }

            public float effectiveYaw() {
                return yaw != null ? yaw.floatValue() : 0.0f;
            }

            /** True when no allow-list entry is authored, so this anchor can never match. */
            public boolean hasNoMatcher() {
                return isAllBlank(markerIds) && isAllBlank(roles) && isAllBlank(keyContains);
            }

            /**
             * The PURE match test: does a sighted marker satisfy this allow-list? Fail-closed on
             * an empty allow-list. {@code markerId} and {@code roleName} are each optional so a
             * caller can test the two axes independently.
             */
            public boolean matches(@Nullable String markerId, @Nullable String roleName) {
                if (hasNoMatcher()) {
                    return false;
                }
                if (markerId != null && !markerId.isBlank()) {
                    if (containsIgnoreCase(markerIds, markerId)) {
                        return true;
                    }
                    String lower = markerId.toLowerCase(Locale.ROOT);
                    if (keyContains != null) {
                        for (String k : keyContains) {
                            if (k != null && !k.isBlank() && lower.contains(k.trim().toLowerCase(Locale.ROOT))) {
                                return true;
                            }
                        }
                    }
                }
                return roleName != null && !roleName.isBlank() && containsIgnoreCase(roles, roleName);
            }
        }

        /** Where a named zone was discovered. */
        public static final class Zone {

            @Nullable protected String zone;
            @Nullable protected Vec3 offset;
            @Nullable protected Double yaw;

            public static final BuilderCodec<Zone> CODEC = BuilderCodec.builder(Zone.class, Zone::new)
                    .appendInherited(new KeyedCodec<>("Zone", Codec.STRING, false),
                            (o, v) -> o.zone = v, o -> o.zone, (o, p) -> o.zone = p.zone)
                    .documentation("The zone or region name, matched case-insensitively against whichever name the "
                            + "consumer reports on discovery.").add()
                    .appendInherited(new KeyedCodec<>("Offset", Vec3.CODEC, false),
                            (o, v) -> o.offset = v, o -> o.offset, (o, p) -> o.offset = p.offset)
                    .documentation("World-space shift from the discovery position, in blocks.").add()
                    .appendInherited(new KeyedCodec<>("Yaw", Codec.DOUBLE, false),
                            (o, v) -> o.yaw = v, o -> o.yaw, (o, p) -> o.yaw = p.yaw)
                    .documentation("Facing in degrees; unauthored means 0.").add()
                    .build();

            public Zone() {
            }

            @Nonnull
            public static Zone of(@Nullable String zone, @Nullable Vec3 offset, @Nullable Double yaw) {
                Zone z = new Zone();
                z.zone = zone;
                z.offset = offset;
                z.yaw = yaw;
                return z;
            }

            @Nullable
            public String getZone() {
                return zone;
            }

            @Nullable
            public Vec3 getOffset() {
                return offset;
            }

            @Nullable
            public Double getYaw() {
                return yaw;
            }

            public float effectiveYaw() {
                return yaw != null ? yaw.floatValue() : 0.0f;
            }

            /** True when no zone name is authored, so this anchor can never resolve. */
            public boolean isBlank() {
                return zone == null || zone.isBlank();
            }
        }

        /**
         * Wherever a registered anchor provider says. This is what keeps the engine open: a mod
         * that owns positions this library knows nothing about registers a provider id with
         * {@link AnchorResolverRegistry} and content addresses it by name, with no change here.
         *
         * <pre>{@code "Custom": { "Provider": "yourmod:station_block", "Params": { "Station": "sawmill" } } }</pre>
         *
         * <p>A provider nobody registered resolves to no position, so the placement stays absent
         * rather than crashing; {@link NpcPlacementValidator} reports it.
         */
        public static final class Custom {

            @Nullable protected String provider;
            @Nullable protected Map<String, String> params;

            public static final BuilderCodec<Custom> CODEC = BuilderCodec.builder(Custom.class, Custom::new)
                    .appendInherited(new KeyedCodec<>("Provider", Codec.STRING, false),
                            (o, v) -> o.provider = v, o -> o.provider, (o, p) -> o.provider = p.provider)
                    .documentation("The namespaced provider id that resolves positions for this anchor. Unregistered "
                            + "means no position, never a crash.").add()
                    .appendInherited(new KeyedCodec<>("Params", new InheritMapCodec<>(ScalarStringCodec.INSTANCE), false),
                            (o, v) -> o.params = v, o -> o.params, (o, p) -> o.params = p.params)
                    .documentation("Free-form arguments passed to the provider verbatim; whatever that provider "
                            + "documents. Merged per key under Parent inheritance. A number or true/false may be "
                            + "written bare (Radius: 6); other values take quotes.").add()
                    .build();

            public Custom() {
            }

            @Nonnull
            public static Custom of(@Nullable String provider, @Nullable Map<String, String> params) {
                Custom c = new Custom();
                c.provider = provider;
                c.params = params == null ? null : new LinkedHashMap<>(params);
                return c;
            }

            @Nullable
            public String getProvider() {
                return provider;
            }

            /** The authored params, never null (an unauthored map reads as empty). */
            @Nonnull
            public Map<String, String> getParams() {
                return params == null ? Map.of() : params;
            }

            /** True when no provider id is authored, so this anchor can never resolve. */
            public boolean isBlank() {
                return provider == null || provider.isBlank();
            }
        }
    }

    // ==================== Requires ====================

    /**
     * The authored gate: every condition must pass for the placement to appear. Each entry is the
     * shared {@link FactorCondition} leaf, so a factor id gating a placement means exactly what
     * the same id means gating a dialogue option.
     */
    public static final class Requires {

        @Nullable protected FactorCondition[] conditions;

        public static final BuilderCodec<Requires> CODEC = BuilderCodec.builder(Requires.class, Requires::new)
                // "Factors", matching the Requires block on quests and achievements: one spelling
                // for "the factor bounds that must all pass", wherever it gates.
                .appendInherited(new KeyedCodec<>("Factors",
                                new ArrayCodec<>(FactorCondition.codec(EditorDataSets.PLACEMENT_FACTORS),
                                        FactorCondition[]::new), false),
                        (o, v) -> o.conditions = v, o -> o.conditions, (o, p) -> o.conditions = p.conditions)
                .documentation("All of these must pass. A condition naming a factor nobody registered cannot "
                        + "resolve and fails closed, so the placement does not appear.").add()
                .build();

        public Requires() {
        }

        @Nonnull
        public static Requires of(@Nullable FactorCondition[] conditions) {
            Requires r = new Requires();
            r.conditions = conditions == null ? null : conditions.clone();
            return r;
        }

        @Nullable
        public FactorCondition[] getConditions() {
            return conditions == null ? null : conditions.clone();
        }

        /**
         * The authored conditions without copying, for the hot evaluation path. Public:
         * {@code npc.placement.registry.PlacementFactorRegistry} reads it from across the
         * asset/registry package boundary.
         */
        @Nonnull
        public FactorCondition[] conditionsOrEmpty() {
            return conditions == null ? new FactorCondition[0] : conditions;
        }

        /**
         * Does a placement carrying {@code requires} load on this server? False only when a plain
         * {@code hytale:mod_installed} condition with {@code Min: 1} names a mod this server lacks
         * (zc-core {@code ModGates}): such a placement never reaches the store, a sweep or the audit.
         */
        public static boolean passesModGate(@Nullable Requires requires) {
            return missingMod(requires) == null;
        }

        /**
         * The mod ({@code Group:Name}) that keeps a placement carrying {@code requires} off this server,
         * or null when it loads here: the read the load handler and the owner file pass on.
         */
        @Nullable
        public static String missingMod(@Nullable Requires requires) {
            return requires == null ? null : ModGates.missingMod(requires.conditionsOrEmpty());
        }
    }

    // ==================== Limits ====================

    /**
     * How many of this placement may stand in one world, and how likely each one is.
     *
     * <p>The chance has two independent sources and they are not a mode: {@code SpawnChance} is a
     * plain number, {@code ChanceFormula} works it out from live factor readings. Author whichever
     * suits the placement; author both and the formula is what is used, with the number left as the
     * value a server owner reads to see what was intended.
     */
    public static final class Limits {

        @Nullable protected Double spawnChance;
        @Nullable protected FactorFormula chanceFormula;
        @Nullable protected Integer maxPerWorld;
        @Nullable protected Boolean oncePerWorld;

        public static final BuilderCodec<Limits> CODEC = BuilderCodec.builder(Limits.class, Limits::new)
                .appendInherited(new KeyedCodec<>("SpawnChance", Codec.DOUBLE, false),
                        (o, v) -> o.spawnChance = v, o -> o.spawnChance, (o, p) -> o.spawnChance = p.spawnChance)
                .metadata(EditorSchema.defaultValue(1.0))
                .documentation("Chance in 0..1 that a resolved position is actually used; unauthored means 1 (always). "
                        + "The roll is deterministic per position, so it never re-rolls on a reload.").add()
                .appendInherited(new KeyedCodec<>("ChanceFormula",
                                FactorFormula.codec(EditorDataSets.PLACEMENT_FACTORS), false),
                        (o, v) -> o.chanceFormula = v, o -> o.chanceFormula,
                        (o, p) -> o.chanceFormula = p.chanceFormula)
                .documentation("Work the chance out from factor readings instead of writing a fixed number, e.g. a "
                        + "base of 0.2 plus a world-difficulty factor, clamped to 0..1. It is read once per position "
                        + "and then rolled the same deterministic way SpawnChance is. Authored beside SpawnChance, "
                        + "this is what wins. Factors that need an entity to ask about cannot answer here (nothing "
                        + "stands at the spot yet), so they contribute 0 - author Base for the value the formula "
                        + "must have on its own.").add()
                .appendInherited(new KeyedCodec<>("MaxPerWorld", Codec.INTEGER, false),
                        (o, v) -> o.maxPerWorld = v, o -> o.maxPerWorld, (o, p) -> o.maxPerWorld = p.maxPerWorld)
                .documentation("Ceiling on how many of this placement may stand in one world, counted across every "
                        + "anchor group together. Unauthored or 0 means unlimited.").add()
                .appendInherited(new KeyedCodec<>("OncePerWorld", Codec.BOOLEAN, false),
                        (o, v) -> o.oncePerWorld = v, o -> o.oncePerWorld, (o, p) -> o.oncePerWorld = p.oncePerWorld)
                .documentation("Collapse every resolved position to the first one, in the order WorldSpawn, Coords, "
                        + "Structure, Zone, Custom. Unauthored means false.").add()
                .build();

        public Limits() {
        }

        @Nonnull
        public static Limits of(@Nullable Double spawnChance, @Nullable Integer maxPerWorld,
                @Nullable Boolean oncePerWorld) {
            return of(spawnChance, null, maxPerWorld, oncePerWorld);
        }

        /** Java-side construction including the formula form of the chance. */
        @Nonnull
        public static Limits of(@Nullable Double spawnChance, @Nullable FactorFormula chanceFormula,
                @Nullable Integer maxPerWorld, @Nullable Boolean oncePerWorld) {
            Limits l = new Limits();
            l.spawnChance = spawnChance;
            l.chanceFormula = chanceFormula;
            l.maxPerWorld = maxPerWorld;
            l.oncePerWorld = oncePerWorld;
            return l;
        }

        @Nullable
        public Double getSpawnChance() {
            return spawnChance;
        }

        @Nullable
        public FactorFormula getChanceFormula() {
            return chanceFormula;
        }

        /**
         * True when a formula is authored AND says something, so it is the chance source. An empty
         * formula group is an authoring accident rather than a constant 0, so it is ignored here
         * and reported by {@link NpcPlacementValidator}.
         */
        public boolean hasChanceFormula() {
            return chanceFormula != null && !chanceFormula.isEmpty();
        }

        @Nullable
        public Integer getMaxPerWorld() {
            return maxPerWorld;
        }

        @Nullable
        public Boolean getOncePerWorld() {
            return oncePerWorld;
        }

        /** {@code SpawnChance}, reader-defaulted to {@code 1.0}. */
        public double effectiveSpawnChance() {
            return spawnChance != null ? spawnChance : 1.0;
        }

        /** {@code MaxPerWorld}, reader-defaulted to {@code 0} (unlimited). */
        public int effectiveMaxPerWorld() {
            return maxPerWorld != null ? maxPerWorld : 0;
        }

        /** {@code OncePerWorld}, reader-defaulted to {@code false}. */
        public boolean effectiveOncePerWorld() {
            return oncePerWorld != null && oncePerWorld;
        }
    }

    // ==================== Lifecycle ====================

    /**
     * Opt-in upkeep. Every knob defaults FALSE because each costs something real, and a placement
     * should only pay for what it asks for: {@code KeepAlive} pins a chunk in memory for the life
     * of the world, {@code Respawn} lets a lost NPC come back, {@code Fortify} makes it
     * effectively unkillable.
     */
    public static final class Lifecycle {

        @Nullable protected Boolean keepAlive;
        @Nullable protected Boolean respawn;
        @Nullable protected Boolean fortify;
        @Nullable protected Double fortifyHealth;

        /** The health bonus a fortified placement gets when it does not name its own. */
        public static final double DEFAULT_FORTIFY_HEALTH = 1_000_000.0;

        public static final BuilderCodec<Lifecycle> CODEC = BuilderCodec.builder(Lifecycle.class, Lifecycle::new)
                .appendInherited(new KeyedCodec<>("KeepAlive", Codec.BOOLEAN, false),
                        (o, v) -> o.keepAlive = v, o -> o.keepAlive, (o, p) -> o.keepAlive = p.keepAlive)
                .documentation("Keep the NPC's own chunk loaded so it is always there, at the cost of that chunk never "
                        + "unloading. Reserve it for an NPC players must always be able to find.").add()
                .appendInherited(new KeyedCodec<>("Respawn", Codec.BOOLEAN, false),
                        (o, v) -> o.respawn = v, o -> o.respawn, (o, p) -> o.respawn = p.respawn)
                .documentation("Place the NPC again if it is genuinely gone (killed or removed) while its chunk is "
                        + "loaded. Without this a lost NPC stays lost until an admin re-places it.").add()
                .appendInherited(new KeyedCodec<>("Fortify", Codec.BOOLEAN, false),
                        (o, v) -> o.fortify = v, o -> o.fortify, (o, p) -> o.fortify = p.fortify)
                .documentation("Raise the NPC's max health enormously at spawn so a direct health write cannot kill it. "
                        + "A role's Invulnerable flag does NOT cover that case.").add()
                .appendInherited(new KeyedCodec<>("FortifyHealth", Codec.DOUBLE, false),
                        (o, v) -> o.fortifyHealth = v, o -> o.fortifyHealth, (o, p) -> o.fortifyHealth = p.fortifyHealth)
                .metadata(EditorSchema.defaultValue(1000000.0))
                .documentation("The additive max-health bonus Fortify applies; unauthored means 1000000.").add()
                .build();

        public Lifecycle() {
        }

        @Nonnull
        public static Lifecycle of(@Nullable Boolean keepAlive, @Nullable Boolean respawn,
                @Nullable Boolean fortify, @Nullable Double fortifyHealth) {
            Lifecycle l = new Lifecycle();
            l.keepAlive = keepAlive;
            l.respawn = respawn;
            l.fortify = fortify;
            l.fortifyHealth = fortifyHealth;
            return l;
        }

        /** {@code KeepAlive}, reader-defaulted to {@code false}. */
        public boolean effectiveKeepAlive() {
            return keepAlive != null && keepAlive;
        }

        /** {@code Respawn}, reader-defaulted to {@code false}. */
        public boolean effectiveRespawn() {
            return respawn != null && respawn;
        }

        /** {@code Fortify}, reader-defaulted to {@code false}. */
        public boolean effectiveFortify() {
            return fortify != null && fortify;
        }

        /** {@code FortifyHealth}, reader-defaulted to {@link #DEFAULT_FORTIFY_HEALTH}. */
        public double effectiveFortifyHealth() {
            return fortifyHealth != null && fortifyHealth > 0 ? fortifyHealth : DEFAULT_FORTIFY_HEALTH;
        }
    }

    // ==================== Interact ====================

    /**
     * What pressing F on the NPC opens.
     *
     * <p>Two spellings of ONE value. {@code Dialogue} is the terse form of the case almost every
     * talking NPC wants - {@code "Interact": { "Dialogue": "guide_intro" }} - and {@code Open} names
     * any destination a mod on this server registered:
     *
     * <pre>{@code
     * "Interact": { "Dialogue": "guide_intro" }
     * "Interact": { "Open": "Quests" }
     * "Interact": { "Open": { "Type": "Mmo_Board", "Board": "daily" } }
     * "Interact": { "Enabled": false }
     * }</pre>
     *
     * <p><b>Author one or the other.</b> Both together is an authoring mistake the validator reports
     * as {@code INTERACT_BOTH_FORMS}, since the file then says two things about one press-F; the
     * explicit {@code Open} is what runs, so the behaviour is at least the one written out in full.
     *
     * <p>The conversation is automatically WITH the character standing here: header name,
     * {@code @self}, talk credit and quest conditions all read this placement's own identity, so
     * nothing about a destination ever restates an npc id. A placement authoring neither leaf opens
     * that character's quest list, unless {@code Enabled} is false: then press-F opens nothing at all,
     * for a character that is part of the scenery (a builder at work, a training dummy) and whose role
     * may carry no press-F of its own.
     *
     * <p><b>A destination is a whole leaf under {@code Parent} inheritance</b>: a child that authors
     * one REPLACES the one it inherited rather than merging into it, because half of one type's
     * fields under another type's discriminator is not a destination anybody meant to write. The two
     * leaves inherit independently, so a child changing what its parent opens writes the SAME leaf
     * the parent used - a child answering an inherited {@code Open} with the terse {@code Dialogue}
     * spelling ends up carrying both, which the validator reports. Author
     * {@code "Open": {"Type": "Dialogue", "Dialogue": "..."}} there instead.
     */
    public static final class Interact {

        @Nullable protected Boolean enabled;
        @Nullable protected String dialogue;
        @Nullable protected Destination open;

        public static final BuilderCodec<Interact> CODEC = BuilderCodec.builder(Interact.class, Interact::new)
                .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                        (o, v) -> o.enabled = v, o -> o.enabled, (o, p) -> o.enabled = p.enabled)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("Set false and pressing F on this character opens nothing, not even its quest "
                        + "list: a character that is part of the scenery, such as a builder hammering away or a "
                        + "training dummy, whose role may have no press-F at all. Unauthored, press-F opens what "
                        + "Dialogue or Open names, else the character's quest list.").add()
                .appendInherited(new KeyedCodec<>("Dialogue", Codec.STRING, false),
                        (o, v) -> o.dialogue = v, o -> o.dialogue, (o, p) -> o.dialogue = p.dialogue)
                .documentation("The conversation to open on press-F, named by its file id. The short way to "
                        + "write the Dialogue destination, and what almost every talking NPC wants.").add()
                .appendInherited(new KeyedCodec<>("Open", Destination.CODEC, false),
                        (o, v) -> o.open = v, o -> o.open, (o, p) -> o.open = p.open)
                .documentation("Any destination a mod on this server registered, as {\"Type\": \"...\"} plus "
                        + "that type's own fields, or one word for a type that has none. Author this OR "
                        + "Dialogue, never both.").add()
                .build();

        public Interact() {
        }

        /** The terse conversation form: {@code Interact.of("guide_intro")}. */
        @Nonnull
        public static Interact of(@Nullable String dialogue) {
            return of(dialogue, null);
        }

        /** Java-side construction of either form; authoring both is what the validator reports. */
        @Nonnull
        public static Interact of(@Nullable String dialogue, @Nullable Destination open) {
            Interact i = new Interact();
            i.dialogue = dialogue;
            i.open = open;
            return i;
        }

        /** A press-F switched off ({@code "Enabled": false}): the character is only scenery. */
        @Nonnull
        public static Interact disabled() {
            Interact i = new Interact();
            i.enabled = false;
            return i;
        }

        /** The authored dialogue id, or null when this placement opens something else (or nothing). */
        @Nullable
        public String getDialogue() {
            return dialogue;
        }

        /** The authored destination, or null when only the terse {@code Dialogue} form is written. */
        @Nullable
        public Destination getOpen() {
            return open;
        }

        /**
         * WHAT press-F opens, as the one model both spellings mean: the authored {@code Open} when
         * there is one, otherwise the {@code Dialogue} id folded into the conversation destination.
         * Null when neither is authored, which the caller reads as this character's quest list.
         */
        @Nullable
        public Destination destination() {
            if (open != null) {
                return open;
            }
            String id = dialogue == null ? null : dialogue.trim();
            return id == null || id.isEmpty() ? null : NpcDestinations.Dialogue.of(id);
        }

        /** {@code Enabled}: true unless written false, when press-F opens nothing. */
        public boolean isEnabled() {
            return enabled == null || enabled;
        }

        /** True when both spellings are authored, which is one press-F described twice. */
        public boolean hasBothForms() {
            return open != null && dialogue != null && !dialogue.isBlank();
        }
    }

    // ==================== Props ====================

    /**
     * One decoration drawn at the placement's spot: an item (a block item draws its own block model),
     * shifted by a world-space {@code Offset}, turned to its own {@code Yaw}, at a {@code Scale}.
     *
     * <p><b>The spot.</b> {@code Offset} is from the placement's own resolved position (its anchor plus
     * the anchor group's own {@code Offset}), in WORLD axes: the anchor's {@code Yaw} turns the NPC, never
     * its props' offsets, so a prop authored 1.5 blocks along Z stays there whichever way the NPC faces.
     *
     * <p><b>Decorative only.</b> The runtime draws it as the library's item prop
     * ({@code entity/ItemPropEntityService}), intangible, unpickable and with no interaction, and never
     * saves it: it is drawn again whenever its chunk section ticks, so a placement that stops standing
     * leaves nothing behind.
     *
     * <p><b>The item stays a plain string.</b> {@code EditorSchema.assetRef} gives the editor its item
     * picker and nothing is checked at decode: an id this server does not have skips that entry at
     * runtime and is the validator's {@code UNKNOWN_PROP_ITEM} warning, never a refused file.
     */
    public static final class Prop {

        @Nullable protected String item;
        @Nullable protected Vec3 offset;
        @Nullable protected Double yaw;
        @Nullable protected Double scale;

        /** The size a prop is drawn at when it names none: the item's own. */
        public static final double DEFAULT_SCALE = 1.0;

        public static final BuilderCodec<Prop> CODEC = BuilderCodec.builder(Prop.class, Prop::new)
                .appendInherited(new KeyedCodec<>("Item", Codec.STRING, false),
                        (o, v) -> o.item = v, o -> o.item, (o, p) -> o.item = p.item)
                .metadata(EditorSchema.assetRef(Item.class))
                .documentation("The item to draw, by its id, matched case for case. A block item (furniture, a "
                        + "lantern, a crate) draws its own block model. An id this server does not have is "
                        + "skipped, and the rest of the props still draw.").add()
                .appendInherited(new KeyedCodec<>("Offset", Vec3.CODEC, false),
                        (o, v) -> o.offset = v, o -> o.offset, (o, p) -> o.offset = p.offset)
                .documentation("Shift from the placement's own spot (its anchor plus the anchor's Offset), in "
                        + "blocks, along the world's own axes: the anchor's Yaw does not turn it. Unauthored axes "
                        + "are 0.").add()
                .appendInherited(new KeyedCodec<>("Yaw", Codec.DOUBLE, false),
                        (o, v) -> o.yaw = v, o -> o.yaw, (o, p) -> o.yaw = p.yaw)
                .metadata(EditorSchema.defaultValue(0.0))
                .documentation("The prop's own facing in degrees, like the anchor's Yaw; unauthored means 0.").add()
                .appendInherited(new KeyedCodec<>("Scale", Codec.DOUBLE, false),
                        (o, v) -> o.scale = v, o -> o.scale, (o, p) -> o.scale = p.scale)
                .metadata(EditorSchema.defaultValue(DEFAULT_SCALE))
                .documentation("How large to draw it: 1 is the item's own size, so a block item is one block "
                        + "wide. Unauthored, or 0 and below, means 1.").add()
                .build();

        public Prop() {
        }

        /** Java-side construction (tests, a consumer building a placement in code). */
        @Nonnull
        public static Prop of(@Nullable String item, @Nullable Vec3 offset, @Nullable Double yaw,
                @Nullable Double scale) {
            Prop p = new Prop();
            p.item = item;
            p.offset = offset;
            p.yaw = yaw;
            p.scale = scale;
            return p;
        }

        /** The authored item id, as written. */
        @Nullable
        public String getItem() {
            return item;
        }

        /** The item id trimmed, or null when none is authored, so the entry draws nothing. */
        @Nullable
        public String itemId() {
            if (item == null) {
                return null;
            }
            String trimmed = item.trim();
            return trimmed.isEmpty() ? null : trimmed;
        }

        /** The authored world-space offset from the placement's spot, or null for none. */
        @Nullable
        public Vec3 getOffset() {
            return offset;
        }

        @Nullable
        public Double getYaw() {
            return yaw;
        }

        @Nullable
        public Double getScale() {
            return scale;
        }

        /** {@code Yaw} in degrees, reader-defaulted to 0. */
        public double effectiveYaw() {
            return yaw != null ? yaw : 0.0;
        }

        /** {@code Scale}, reader-defaulted to {@link #DEFAULT_SCALE}; a value at or below 0 would draw nothing. */
        public double effectiveScale() {
            return scale != null && scale > 0 ? scale : DEFAULT_SCALE;
        }
    }

    // ==================== Trainer ====================

    /**
     * What makes the character standing here a trainer (R608): the tracks and track categories it teaches, and the
     * parts its trainer page shows.
     *
     * <pre>{@code
     * "Trainer": { "Tracks": [ "Mining" ], "Categories": [ "Gathering" ],
     *              "Sections": [ { "Feats": {} }, { "Learn": {} }, { "Quests": {} }, { "Services": {} } ] }
     * }</pre>
     *
     * <p><b>What it teaches rides the picks.</b> Every pick whose {@code Where} names this placement is on its page's
     * Learn list, so another mod's pick opts in from its own file (R751), whichever track it sits on. {@code Tracks}
     * and {@code Categories} name the climbs the trainer serves beyond that: a respec of each, the achievements about
     * it, and any service a mod adds. A placement authoring no block is no trainer, however its picks name it.
     *
     * <p><b>The page's parts.</b> {@code Sections} lays out the page in the order written, one registered part per
     * entry (the page kit's {@link PageSection}, read against the parts registered on {@link #PAGE} when the file
     * decodes). Unwritten, the page shows every registered part, in registration order; a part with nothing to show
     * at this trainer is left out either way.
     *
     * <p>Every leaf inherits through {@code Parent}; {@code Sections} replaces the inherited list whole. The owner
     * layer overrides the block like any other group of a placement.
     */
    public static final class Trainer {

        /** The trainer page's name on the page kit's part registry. */
        public static final String PAGE = "Trainer";

        /** One entry of {@code Sections}, read against the parts registered on {@link #PAGE} when the file decodes. */
        public static final Codec<PageSection> SECTION_CODEC =
                PageParts.of(PAGE).sectionCodec(PageSection.class, PageSection::new);

        /** How near the trainer a player must stand to learn or buy, in blocks, when {@code Reach} is unwritten. */
        public static final double DEFAULT_REACH = 8.0;

        @Nullable protected String[] tracks;
        @Nullable protected String[] categories;
        @Nullable protected PageSection[] sections;
        @Nullable protected Double reach;
        @Nullable protected Take[] takes;

        public static final BuilderCodec<Trainer> CODEC = BuilderCodec.builder(Trainer.class, Trainer::new)
                .appendInherited(new KeyedCodec<>("Takes", new ArrayCodec<>(Take.CODEC, Take[]::new), false),
                        (o, v) -> o.takes = v, o -> o.takes, (o, p) -> o.takes = p.takes)
                .documentation("Tracks this trainer takes over from another trainer while it stands and teaches: "
                        + "each entry names the placement whose trainer it replaces (From) and the tracks "
                        + "(Tracks). While this trainer teaches, every lesson, quest and line that named the From "
                        + "trainer for one of those tracks names this trainer instead, and the From trainer stops "
                        + "teaching them. Switch this trainer off (or let its Requires refuse it) and the From "
                        + "trainer teaches them again. Authoring this replaces the parent's whole list.").add()
                .appendInherited(new KeyedCodec<>("Tracks", Codec.STRING_ARRAY, false),
                        (o, v) -> o.tracks = v, o -> o.tracks, (o, p) -> o.tracks = p.tracks)
                .documentation("The tracks this trainer teaches, by id: its page offers a respec of each, and any "
                        + "service another mod adds. What there is to learn is every pick whose Where names this "
                        + "placement, whichever track it sits on.").add()
                .appendInherited(new KeyedCodec<>("Categories", Codec.STRING_ARRAY, false),
                        (o, v) -> o.categories = v, o -> o.categories, (o, p) -> o.categories = p.categories)
                .documentation("Track categories this trainer teaches, by id: every track in one counts as if "
                        + "Tracks named it.").add()
                .appendInherited(new KeyedCodec<>("Sections",
                                new ArrayCodec<>(SECTION_CODEC, PageSection[]::new), false),
                        (o, v) -> o.sections = v, o -> o.sections, (o, p) -> o.sections = p.sections)
                .documentation("The parts of this trainer's page, in the order written, one per entry: "
                        + "{ \"Feats\": {} }, { \"Learn\": {} }, { \"Quests\": {} }, { \"Services\": {} }, or a part "
                        + "another mod registers. A part with nothing to show here is left out. Leave it out to show every part, "
                        + "in the order they were registered. A child's list replaces its parent's whole.").add()
                .appendInherited(new KeyedCodec<>("Reach", Codec.DOUBLE, false),
                        (o, v) -> o.reach = v, o -> o.reach, (o, p) -> o.reach = p.reach)
                .metadata(EditorSchema.defaultValue(DEFAULT_REACH))
                .documentation("How near this trainer, in blocks, a player must stand to learn from it or buy a "
                        + "service: the page opened from afar (an item, a block) still shows everything, and its "
                        + "buttons ask the player to come closer. 8 when unwritten; 0 or less lets a player learn "
                        + "from anywhere.").add()
                .build();

        public Trainer() {
        }

        /** Java-side construction (tests, a consumer building a placement in code). */
        @Nonnull
        public static Trainer of(@Nullable String[] tracks, @Nullable String[] categories) {
            Trainer t = new Trainer();
            t.tracks = tracks == null ? null : tracks.clone();
            t.categories = categories == null ? null : categories.clone();
            return t;
        }

        /** The track ids as written, trimmed, blanks and repeats (in any case) left out, in authored order. */
        @Nonnull
        public List<String> tracks() {
            return ids(tracks);
        }

        /** The category ids as written, trimmed, blanks and repeats (in any case) left out, in authored order. */
        @Nonnull
        public List<String> categories() {
            return ids(categories);
        }

        /** The takeovers as authored, in order (an entry naming no trainer or no track left out). */
        @Nonnull
        public List<Take> takes() {
            if (takes == null) {
                return List.of();
            }
            List<Take> out = new ArrayList<>();
            for (Take take : takes) {
                if (take != null && take.from() != null && !take.tracks().isEmpty()) {
                    out.add(take);
                }
            }
            return List.copyOf(out);
        }

        /** How near, in blocks, a player must stand to learn or buy: {@link #DEFAULT_REACH} unwritten; 0 for anywhere. */
        public double reach() {
            if (reach == null) {
                return DEFAULT_REACH;
            }
            return reach > 0 ? reach : 0.0;
        }

        /**
         * The page's parts as authored, in the order written: null when no {@code Sections} is written (the page
         * then shows every registered part), else every entry the list holds (a null one left out), an empty list
         * staying empty.
         */
        @Nullable
        public List<PageSection> sections() {
            if (sections == null) {
                return null;
            }
            List<PageSection> out = new ArrayList<>();
            for (PageSection section : sections) {
                if (section != null) {
                    out.add(section);
                }
            }
            return List.copyOf(out);
        }

        @Nonnull
        private static List<String> ids(@Nullable String[] values) {
            if (values == null) {
                return List.of();
            }
            Map<String, String> out = new LinkedHashMap<>();
            for (String value : values) {
                String id = value == null ? "" : value.trim();
                if (!id.isEmpty()) {
                    out.putIfAbsent(id.toLowerCase(Locale.ROOT), id);
                }
            }
            return List.copyOf(out.values());
        }

        /** One entry of {@code Takes}: the trainer replaced, and the tracks it is replaced for. */
        public static final class Take {

            @Nullable protected String from;
            @Nullable protected String[] tracks;

            public static final BuilderCodec<Take> CODEC = BuilderCodec.builder(Take.class, Take::new)
                    .appendInherited(new KeyedCodec<>("From", Codec.STRING, false),
                            (o, v) -> o.from = v, o -> o.from, (o, p) -> o.from = p.from)
                    .documentation("The placement id of the trainer this one replaces for the tracks below.").add()
                    .appendInherited(new KeyedCodec<>("Tracks", Codec.STRING_ARRAY, false),
                            (o, v) -> o.tracks = v, o -> o.tracks, (o, p) -> o.tracks = p.tracks)
                    .documentation("The tracks, by id, this trainer teaches in the From trainer's place.").add()
                    .build();

            public Take() {
            }

            /** The replaced trainer's placement id as written, or null when none. */
            @Nullable
            public String from() {
                return from == null || from.isBlank() ? null : from.trim();
            }

            /** The track ids as written, trimmed, blanks left out. */
            @Nonnull
            public List<String> tracks() {
                return ids(tracks);
            }
        }
    }

    // ==================== SeasonEntry ====================

    /**
     * One entry of {@code Seasons}: a calendar event, and what this placement stands as while that entry is
     * the one in effect ({@link NpcPlacementAsset#inEffect()}).
     *
     * <pre>{@code
     * "Seasons": [
     *   { "Season": "Yourpack_Autumn_Fair" },
     *   { "Season": "Yourpack_Winter_Fair", "Role": "Yourpack_Miller_Winter",
     *     "Interact": { "Dialogue": "Yourpack_Miller_Winter" },
     *     "Anchor": { "WorldSpawn": { "Offset": { "X": -18, "Z": -8 } } } } ]
     * }</pre>
     *
     * <p>Every leaf but {@code Season} is optional and, authored, replaces the file's own leaf of that name
     * whole. A blank {@code Season} is in effect all year: a fallback at the end of the list.
     */
    public static final class SeasonEntry {

        /** What separates an entry's tag from the anchor's own instance id inside an anchor key. */
        public static final char TAG_SEPARATOR = '~';

        /**
         * What opens a tagged instance id ({@code worldspawn:@christmas~0}): a tag reads only from an instance
         * id that starts with it, so an ordinary id holding the separator is never mistaken for one.
         */
        public static final char TAG_MARK = '@';

        /** The tag of an entry whose {@code Season} is blank (in effect all year). */
        public static final String ALL_YEAR_TAG = "all_year";

        @Nullable protected String season;
        @Nullable protected String role;
        @Nullable protected Interact interact;
        @Nullable protected Anchor anchor;
        @Nullable protected Prop[] props;

        public static final BuilderCodec<SeasonEntry> CODEC = SeasonLeaf.append(
                BuilderCodec.builder(SeasonEntry.class, SeasonEntry::new)
                        .appendInherited(new KeyedCodec<>("Role", Codec.STRING, false),
                                (o, v) -> o.role = v, o -> o.role, (o, p) -> o.role = p.role)
                        .documentation("The NPC role this character wears while this entry is in effect: its "
                                + "look, nameplate and what it holds. The standing NPC changes role in place, "
                                + "keeping who it is. Leave it out to keep the file's Identity.Role.").add()
                        .appendInherited(new KeyedCodec<>("Interact", Interact.CODEC, false),
                                (o, v) -> o.interact = v, o -> o.interact, (o, p) -> o.interact = p.interact)
                        .documentation("What pressing F opens while this entry is in effect, written as the "
                                + "file's Interact is. Leave it out to keep the file's.").add()
                        .appendInherited(new KeyedCodec<>("Anchor", Anchor.CODEC, false),
                                (o, v) -> o.anchor = v, o -> o.anchor, (o, p) -> o.anchor = p.anchor)
                        .documentation("Where the character stands while this entry is in effect, written as "
                                + "the file's Anchor is, and replacing it whole. At the switch the NPC at the "
                                + "old spot goes and one stands at this one, the same character. Leave it out "
                                + "to keep the file's.").add()
                        .appendInherited(new KeyedCodec<>("Props", new ArrayCodec<>(Prop.CODEC, Prop[]::new), false),
                                (o, v) -> o.props = v, o -> o.props, (o, p) -> o.props = p.props)
                        .documentation("The decorations drawn at the character's spot while this entry is in "
                                + "effect, replacing the file's whole list. Leave it out to keep the file's.")
                        .add(),
                (o, v) -> o.season = v, o -> o.season,
                "The calendar event this entry is for, by its id, such as Christmas. The first entry whose event "
                        + "is running is the one in effect. Leave it out for an entry in effect all year, the "
                        + "last word when no other entry's event runs.")
                .build();

        public SeasonEntry() {
        }

        /** Java-side construction (tests, a consumer building a placement in code); every leaf optional. */
        @Nonnull
        public static SeasonEntry of(@Nullable String season, @Nullable String role, @Nullable Interact interact,
                @Nullable Anchor anchor, @Nullable Prop... props) {
            SeasonEntry e = new SeasonEntry();
            e.season = season;
            e.role = role;
            e.interact = interact;
            e.anchor = anchor;
            e.props = props == null || props.length == 0 ? null : props.clone();
            return e;
        }

        /** The calendar event this entry is for, trimmed, or null when it is in effect all year. */
        @Nullable
        public String getSeason() {
            return SeasonGate.normalize(season);
        }

        /** The authored role, as written. */
        @Nullable
        public String getRole() {
            return role;
        }

        /** The authored role trimmed, or null when the entry keeps the file's. */
        @Nullable
        public String roleId() {
            return role == null || role.isBlank() ? null : role.trim();
        }

        @Nullable
        public Interact getInteract() {
            return interact;
        }

        @Nullable
        public Anchor getAnchor() {
            return anchor;
        }

        /** The authored props in order, or empty when the entry keeps the file's. */
        @Nonnull
        public List<Prop> getProps() {
            return props == null ? List.of() : Collections.unmodifiableList(Arrays.asList(props.clone()));
        }

        /**
         * The tag an anchor key of this entry's own {@code Anchor} carries: its season id, lower-cased, with
         * any {@link #TAG_SEPARATOR} or {@code :} taken out; {@link #ALL_YEAR_TAG} for a blank season.
         */
        @Nonnull
        public String tag() {
            String id = getSeason();
            if (id == null) {
                return ALL_YEAR_TAG;
            }
            return id.toLowerCase(Locale.ROOT).replace(String.valueOf(TAG_SEPARATOR), "")
                    .replace(String.valueOf(TAG_MARK), "").replace(":", "");
        }
    }

    // ==================== shared helpers ====================

    static boolean isAllBlank(@Nullable String[] values) {
        if (values == null || values.length == 0) {
            return true;
        }
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return false;
            }
        }
        return true;
    }

    static boolean containsIgnoreCase(@Nullable String[] values, @Nonnull String wanted) {
        if (values == null) {
            return false;
        }
        String want = wanted.trim().toLowerCase(Locale.ROOT);
        for (String v : values) {
            if (v != null && v.trim().toLowerCase(Locale.ROOT).equals(want)) {
                return true;
            }
        }
        return false;
    }
}
