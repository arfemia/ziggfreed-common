package com.ziggfreed.common.npc.placement.asset;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.npc.NPCPlugin;
import com.ziggfreed.common.dialogue.asset.DialogueAssetStore;
import com.ziggfreed.common.factor.DerivedFactorConfig;
import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.inventory.ItemIds;
import com.ziggfreed.common.npc.NpcDestinations;
import com.ziggfreed.common.npc.NpcNames;
import com.ziggfreed.common.npc.placement.registry.AnchorResolverRegistry;
import com.ziggfreed.common.npc.placement.registry.PlacementFactorRegistry;
import com.ziggfreed.common.season.SeasonGate;
import com.ziggfreed.common.ui.page.PageSection;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.ui.route.Destinations;
import com.ziggfreed.common.validation.Finding;
import com.ziggfreed.common.world.WhereValidator;
import com.ziggfreed.common.world.WorldIdentity;
import com.ziggfreed.common.world.WorldSelector;

/**
 * Audits authored placements for the mistakes that fail SILENTLY.
 *
 * <p>That is the whole reason this exists: almost every authoring error here produces no exception
 * and no log line, only an NPC that never appears - which is indistinguishable from "the structure
 * has not generated yet" or "I have not walked there". A missing role, a gate on a factor nobody
 * registered, an anchor naming an unregistered provider, a {@code Where} whose patterns describe
 * no world on this server: each of them is invisible at runtime and obvious here.
 *
 * <p>Findings are shared {@link Finding} values, so a consumer maps them into its own reporting
 * command alongside every other validator's.
 *
 * <p><b>Two surfaces, because the checks answer two different kinds of question.</b>
 * <ul>
 *   <li>{@link #auditFileLocal} asks only what a placement file says about ITSELF - shape, spelling
 *       and self-contradiction. Every answer is already in hand the moment the file decodes, so
 *       this is the half that is safe to run on each layer fold.</li>
 *   <li>{@link #audit} adds the CROSS-ASSET half: the checks that ask another store or an open
 *       registry whether an id an author named exists. Those
 *       answers are only trustworthy once every store has folded, every mod's {@code setup()} has
 *       run and the universe is up, so run the full audit at first player-ready. Run earlier, it
 *       reports whatever had not loaded yet.</li>
 * </ul>
 * A check that CANNOT tell (no server, no loaded assets, an empty vocabulary) reports nothing
 * rather than guessing, which is what keeps the cross-asset half silent in a unit JVM.
 */
public final class NpcPlacementValidator {

    /** The content family these findings belong to. */
    public static final String DOMAIN = "placement";

    /** A prop entry naming an item this server does not have: a WARNING, and that entry is skipped. */
    public static final String UNKNOWN_PROP_ITEM = "UNKNOWN_PROP_ITEM";

    /** A prop entry naming no item at all, which draws nothing whatever loads: an ERROR. */
    public static final String PROP_NO_ITEM = "PROP_NO_ITEM";

    /**
     * A placement naming no role (it draws only its props) that authors fields only an NPC reads:
     * a WARNING naming them, since they do nothing there.
     */
    public static final String PROPS_ONLY_NPC_FIELDS = "PROPS_ONLY_NPC_FIELDS";

    /** A trainer block's {@code Sections} entry naming a group no part of the trainer page is registered for. */
    public static final String TRAINER_SECTION_UNKNOWN_PART = "TRAINER_SECTION_UNKNOWN_PART";

    /** A trainer block's {@code Sections} entry naming no part at all. */
    public static final String TRAINER_SECTION_EMPTY = "TRAINER_SECTION_EMPTY";

    /**
     * How the prop-item check reads this server's items: true for an id it has, false for one it does
     * not, null when it cannot tell (no items loaded yet, or a JVM with no asset store).
     */
    @Nonnull
    private static volatile Function<String, Boolean> itemCatalog = ItemIds::loaded;

    private NpcPlacementValidator() {
    }

    /** Answer the prop-item check from {@code catalog} (tests); null restores this server's loaded items. */
    static void useItemCatalogForTests(@Nullable Function<String, Boolean> catalog) {
        itemCatalog = catalog == null ? ItemIds::loaded : catalog;
    }

    // ==================== the full audit ====================

    /** Audit every placement in {@code placements}, cross-asset checks included. */
    @Nonnull
    public static List<Finding> audit(@Nonnull Collection<NpcPlacementAsset> placements) {
        List<Finding> out = new ArrayList<>();
        for (NpcPlacementAsset placement : placements) {
            if (placement != null) {
                validateBoth(placement, out);
            }
        }
        return out;
    }

    /** Audit ONE placement, cross-asset checks included. */
    @Nonnull
    public static List<Finding> audit(@Nonnull NpcPlacementAsset placement) {
        List<Finding> out = new ArrayList<>();
        validateBoth(placement, out);
        return out;
    }

    private static void validateBoth(@Nonnull NpcPlacementAsset placement, @Nonnull List<Finding> out) {
        String id = sourceId(placement);
        validateFileLocal(placement, id, out);
        validateCrossAsset(placement, id, out);
    }

    // ==================== the file-local audit ====================

    /**
     * Audit every placement in {@code placements} on its own terms only: the findings whose whole
     * answer is inside the file. Nothing here reads another store, a registry or a loaded asset, so
     * it is stable however much of the server is still coming up.
     */
    @Nonnull
    public static List<Finding> auditFileLocal(@Nonnull Collection<NpcPlacementAsset> placements) {
        List<Finding> out = new ArrayList<>();
        for (NpcPlacementAsset placement : placements) {
            if (placement != null) {
                validateFileLocal(placement, sourceId(placement), out);
            }
        }
        return out;
    }

    /** Audit ONE placement on its own terms only. See {@link #auditFileLocal(Collection)}. */
    @Nonnull
    public static List<Finding> auditFileLocal(@Nonnull NpcPlacementAsset placement) {
        List<Finding> out = new ArrayList<>();
        validateFileLocal(placement, sourceId(placement), out);
        return out;
    }

    @Nonnull
    private static String sourceId(@Nonnull NpcPlacementAsset placement) {
        return placement.getId() == null ? "<unnamed>" : placement.getId();
    }

    private static void validateFileLocal(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        checkIdentityShape(placement, id, out);
        checkWhereShape(placement, id, out);
        checkAnchorShape(placement, id, out);
        checkRequiresShape(placement, id, out);
        checkLimits(placement, id, out);
        checkInteractForms(placement, id, out);
        checkPropsShape(placement, id, out);
        checkPropsOnlyNpcFields(placement, id, out);
        checkTrainerSections(placement, id, out);
        checkSeasonsShape(placement, id, out);
        checkReplacesSelf(placement, id, out);
    }

    /** {@code Replaces} listing the placement's own id, which is ignored: a WARNING. */
    public static final String REPLACES_SELF = "REPLACES_SELF";

    /** A {@code Replaces} entry naming a placement this server does not hold, so it holds nothing down: a WARNING. */
    public static final String REPLACES_UNKNOWN = "REPLACES_UNKNOWN";

    private static void checkReplacesSelf(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        if (placement.replacesItself()) {
            out.add(Finding.warning(DOMAIN, REPLACES_SELF,
                    "Replaces lists this placement's own id, which is ignored: a placement never stands itself "
                            + "down", id));
        }
    }

    /**
     * Each {@code Replaces} id against the folded pool (the cross-asset audit): one no layer holds, and no mod gate
     * kept out, names nothing, so the placement it was meant to stand in for stands beside this one. Nothing where the
     * pool has not folded yet (cannot tell).
     */
    private static void checkReplacesKnown(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        List<String> others = placement.getReplaces();
        NpcPlacementConfig config = NpcPlacementConfig.getInstance();
        if (others.isEmpty() || !config.hasFolded()) {
            return;
        }
        Map<String, NpcPlacementAsset> refused = config.modGateRefusedFiles();
        for (String other : others) {
            if (config.resolve(other) == null && !refused.containsKey(other)) {
                out.add(Finding.warning(DOMAIN, REPLACES_UNKNOWN,
                        "Replaces names '" + other + "', which no placement on this server carries, so it holds "
                                + "nothing down", id));
            }
        }
    }

    /** A {@code Seasons} entry naming the same event twice is never in effect: the first one always wins. */
    public static final String SEASONS_DUPLICATE = "SEASONS_DUPLICATE";

    /** A {@code Seasons} entry's {@code Interact} written both ways, as {@code INTERACT_BOTH_FORMS} is. */
    public static final String SEASONS_INTERACT_BOTH_FORMS = "SEASONS_INTERACT_BOTH_FORMS";

    /** A {@code Seasons} entry authoring an {@code Anchor} with no group: the character stands nowhere. */
    public static final String SEASONS_EMPTY_ANCHOR = "SEASONS_EMPTY_ANCHOR";

    /** A {@code Seasons} entry's {@code Role} names a role this server has not loaded. */
    public static final String SEASONS_UNKNOWN_ROLE = "SEASONS_UNKNOWN_ROLE";

    /**
     * Each {@code Seasons} entry's {@code Role} against the roles the server loaded (the cross-asset audit, once
     * roles are in): a role it lacks leaves the character in its old look while that entry is in effect. A
     * WARNING, and nothing at all where no role registry can be asked (cannot tell).
     */
    private static void checkSeasonRoles(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        for (NpcPlacementAsset.SeasonEntry entry : placement.getSeasons()) {
            String role = entry.roleId();
            if (role != null && Boolean.FALSE.equals(roleLoaded(role))) {
                out.add(Finding.warning(DOMAIN, SEASONS_UNKNOWN_ROLE,
                        "the Seasons entry for '" + (entry.getSeason() == null ? "all year" : entry.getSeason())
                                + "' names the role '" + role + "', which this server has not loaded, so the "
                                + "character keeps the look it wears while that entry is in effect", id));
            }
        }
    }

    /** Whether the engine loaded {@code role}; null when there is no role registry to ask. */
    @Nullable
    private static Boolean roleLoaded(@Nonnull String role) {
        try {
            NPCPlugin npc = NPCPlugin.get();
            return npc == null ? null : npc.getIndex(role) >= 0;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The {@code Seasons} list's own shape: a season listed twice (the later entry is never in effect) and an
     * entry's {@code Interact} written both ways. WARNINGs: the file loads and the first entry still stands.
     */
    private static void checkSeasonsShape(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        Set<String> seen = new HashSet<>();
        for (NpcPlacementAsset.SeasonEntry entry : placement.getSeasons()) {
            String tag = entry.tag();
            if (!seen.add(tag)) {
                out.add(Finding.warning(DOMAIN, SEASONS_DUPLICATE,
                        "Seasons lists '" + (entry.getSeason() == null ? "all year" : entry.getSeason())
                                + "' more than once; only the first such entry is ever in effect", id));
            }
            if (entry.getAnchor() != null && entry.getAnchor().isBlank()) {
                out.add(Finding.warning(DOMAIN, SEASONS_EMPTY_ANCHOR,
                        "the Seasons entry for '" + (entry.getSeason() == null ? "all year" : entry.getSeason())
                                + "' authors an Anchor with no group in it, so while it is in effect the copy at "
                                + "the file's spot goes and none stands anywhere. Author a group, or leave Anchor "
                                + "out to keep the file's", id));
            }
            if (entry.getInteract() != null && entry.getInteract().hasBothForms()) {
                out.add(Finding.warning(DOMAIN, SEASONS_INTERACT_BOTH_FORMS,
                        "the Seasons entry for '" + (entry.getSeason() == null ? "all year" : entry.getSeason())
                                + "' authors both Interact.Dialogue and "
                                + "Interact.Open; Open is what runs", id));
            }
        }
    }

    private static void validateCrossAsset(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        checkWhereMatchesALoadedWorld(placement, id, out);
        checkAnchorProvider(placement, id, out);
        checkRequiresFactors(placement, id, out);
        SeasonGate.checkKnown(out, DOMAIN, placement.getSeason(), id);
        for (NpcPlacementAsset.SeasonEntry entry : placement.getSeasons()) {
            SeasonGate.checkKnown(out, DOMAIN, entry.getSeason(), id);
        }
        checkSeasonRoles(placement, id, out);
        checkChanceFormulaFactors(placement, id, out);
        checkDestinationParams(placement, id, out);
        checkDialogueExists(placement, id, out);
        checkDisplayName(placement, id, out);
        checkPropItems(placement, id, out);
        checkReplacesKnown(placement, id, out);
    }

    // ==================== identity ====================

    /**
     * Something to place: a role, or props. A placement with props and no role draws only its props, so
     * neither finding applies to it; one with neither has nothing to put anywhere, which stays the error it
     * always was.
     */
    private static void checkIdentityShape(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        if (placement.hasProps()) {
            return;
        }
        NpcPlacementAsset.Identity identity = placement.getIdentity();
        if (!placement.namesSomethingToPlace() || identity == null) {
            out.add(Finding.error(DOMAIN, "NO_IDENTITY",
                    "no Identity is authored and no Props, so there is nothing to place", id));
            return;
        }
        if (!identity.namesRole()) {
            out.add(Finding.error(DOMAIN, "NO_ROLE",
                    "Identity authors no Role and the placement draws no Props, so there is nothing to spawn. "
                            + "Name the role that describes this character, which any pack on the server may "
                            + "ship, or author Props for a placement that only decorates", id));
        }
    }

    // ==================== props ====================

    /** An entry naming no item draws nothing, whatever loads. */
    private static void checkPropsShape(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        List<NpcPlacementAsset.Prop> props = placement.getProps();
        for (int i = 0; i < props.size(); i++) {
            NpcPlacementAsset.Prop prop = props.get(i);
            if (prop == null || prop.itemId() == null) {
                out.add(Finding.error(DOMAIN, PROP_NO_ITEM,
                        "Props entry " + (i + 1) + " names no Item, so it draws nothing", id));
            }
        }
    }

    /**
     * A placement naming no role stands no NPC and draws only its props, so whatever it authors for an NPC
     * ({@code Lifecycle}, {@code Interact}, {@code Identity.NpcId}, {@code Identity.Aliases}) is silently
     * ignored. A WARNING naming each one authored: the props still draw and the file loads.
     */
    private static void checkPropsOnlyNpcFields(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        if (!placement.hasProps()) {
            return; // No props and no role is NO_IDENTITY or NO_ROLE, from checkIdentityShape.
        }
        NpcPlacementAsset.Identity identity = placement.getIdentity();
        if (identity != null && identity.namesRole()) {
            return; // With a role these fields are its NPC's own.
        }
        List<String> idle = new ArrayList<>();
        if (placement.getLifecycle() != null) {
            idle.add("Lifecycle");
        }
        if (placement.getInteract() != null) {
            idle.add("Interact");
        }
        if (identity != null && trimToNull(identity.getNpcId()) != null) {
            idle.add("Identity.NpcId");
        }
        if (identity != null && !NpcPlacementAsset.isAllBlank(identity.getAliases())) {
            idle.add("Identity.Aliases");
        }
        if (placement.isTrainer()) {
            idle.add("Trainer");
        }
        if (idle.isEmpty()) {
            return;
        }
        out.add(Finding.warning(DOMAIN, PROPS_ONLY_NPC_FIELDS,
                "names no Identity.Role, so it stands no NPC and draws only its Props, and these fields only an "
                        + "NPC reads do nothing: " + String.join(", ", idle) + ". Name the Role they are for, or "
                        + "remove them", id));
    }

    // ==================== trainer ====================

    /**
     * Each entry of a trainer block's {@code Sections} names one part of the trainer page: an entry naming a group no
     * part is registered for never draws ({@link #TRAINER_SECTION_UNKNOWN_PART}, one per entry), and one naming no
     * part at all is skipped ({@link #TRAINER_SECTION_EMPTY}). Both WARNINGs: the rest of the page draws, and the part
     * may be a mod's this server does not run.
     */
    private static void checkTrainerSections(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        NpcPlacementAsset.Trainer trainer = placement.getTrainer();
        List<PageSection> sections = trainer == null ? null : trainer.sections();
        if (sections == null) {
            return;
        }
        for (int i = 0; i < sections.size(); i++) {
            PageSection entry = sections.get(i);
            if (!entry.unknownParts().isEmpty()) {
                out.add(Finding.warning(DOMAIN, TRAINER_SECTION_UNKNOWN_PART,
                        "Trainer.Sections entry " + (i + 1) + " names " + String.join(", ", entry.unknownParts())
                                + ", which no installed mod registers as a part of the trainer page, so it never "
                                + "draws", id));
            } else if (entry.part() == null) {
                out.add(Finding.warning(DOMAIN, TRAINER_SECTION_EMPTY,
                        "Trainer.Sections entry " + (i + 1) + " names no part, so it is skipped", id));
            }
        }
    }

    /**
     * Whether this server has each item a prop names. Only ever a WARNING: the runtime skips that entry and
     * draws the rest, and the file loads either way, so one missing id never takes the placement or its mod
     * down. Silent when the items cannot be read (an audit run before the packs load, or a unit JVM).
     */
    private static void checkPropItems(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        List<NpcPlacementAsset.Prop> props = placement.getProps();
        for (int i = 0; i < props.size(); i++) {
            NpcPlacementAsset.Prop prop = props.get(i);
            String item = prop == null ? null : prop.itemId();
            if (item == null) {
                continue; // PROP_NO_ITEM, from the file-local half.
            }
            Boolean known = itemCatalog.apply(item);
            if (known == null) {
                return; // Cannot tell, for this entry or any other.
            }
            if (!known) {
                out.add(Finding.warning(DOMAIN, UNKNOWN_PROP_ITEM,
                        "Props entry " + (i + 1) + " names the item '" + item + "', which this server does not "
                                + "have (ids match case for case), so that prop is skipped and the rest are drawn",
                        id));
            }
        }
    }

    // ==================== where ====================

    /**
     * The shape of the embedded {@code Where} group, which the world layer owns the rules for. A
     * placement's own {@code Where} cannot follow another placement, so it takes the placement form of
     * the check, which reports a {@code Placement} axis rather than looking its ids up.
     */
    private static void checkWhereShape(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        WorldSelector where = placement.getWhere();
        if (where == null || where.isBlank()) {
            return; // Unauthored means the world named "default", which needs no checking.
        }
        out.addAll(WhereValidator.validateForPlacement(where, id + ".Where"));
    }

    /**
     * Does the authored {@code Where} describe any world this server actually has? That question
     * belongs to the world layer, and it can only be answered once the universe is up - which is
     * why it sits in the cross-asset half rather than beside the shape check. It is asked of the
     * {@code Where} the placement really stands under, its {@code Placement} axis dropped.
     */
    private static void checkWhereMatchesALoadedWorld(@Nonnull NpcPlacementAsset placement,
            @Nonnull String id, @Nonnull List<Finding> out) {
        WorldSelector where = placement.getWhere();
        if (where == null || where.isBlank()) {
            return;
        }
        out.addAll(WhereValidator.validateAgainstWorlds(where.withoutPlacement(), id + ".Where",
                WorldIdentity.loadedWorlds()));
    }

    // ==================== anchor ====================

    private static void checkAnchorShape(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        NpcPlacementAsset.Anchor anchor = placement.getAnchor();
        if (anchor == null || anchor.isBlank()) {
            out.add(Finding.error(DOMAIN, "NO_ANCHOR",
                    "no Anchor group is authored, so this placement has nowhere to stand", id));
            return;
        }

        NpcPlacementAsset.Anchor.Coords coords = anchor.getCoords();
        if (coords != null && !coords.isComplete()) {
            out.add(Finding.error(DOMAIN, "INCOMPLETE_COORDS",
                    "Anchor.Coords is authored without all three of X, Y and Z, so it resolves to nothing", id));
        }

        NpcPlacementAsset.Anchor.Structure structure = anchor.getStructure();
        if (structure != null && structure.hasNoMatcher()) {
            out.add(Finding.error(DOMAIN, "STRUCTURE_NO_MATCHER",
                    "Anchor.Structure authors none of MarkerIds, Roles or KeyContains. The match is fail-closed, "
                            + "so it anchors to nothing rather than to every marker", id));
        }

        NpcPlacementAsset.Anchor.Zone zone = anchor.getZone();
        if (zone != null && zone.isBlank()) {
            out.add(Finding.error(DOMAIN, "ZONE_NO_NAME",
                    "Anchor.Zone authors no Zone name, so it can never resolve", id));
        }

        NpcPlacementAsset.Anchor.Custom custom = anchor.getCustom();
        if (custom != null && custom.isBlank()) {
            out.add(Finding.error(DOMAIN, "CUSTOM_NO_PROVIDER",
                    "Anchor.Custom authors no Provider, so it can never resolve", id));
        }
    }

    /** Whether anybody has registered the custom anchor provider this file names. */
    private static void checkAnchorProvider(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        NpcPlacementAsset.Anchor anchor = placement.getAnchor();
        if (anchor == null || anchor.isBlank()) {
            return;
        }
        NpcPlacementAsset.Anchor.Custom custom = anchor.getCustom();
        if (custom == null || custom.isBlank()) {
            return;
        }
        if (!AnchorResolverRegistry.isRegistered(custom.getProvider())) {
            out.add(Finding.warning(DOMAIN, "UNREGISTERED_ANCHOR_PROVIDER",
                    "no anchor resolver is registered for provider '" + custom.getProvider()
                            + "', so this anchor yields no position and the placement will not appear", id));
        }
    }

    // ==================== requires ====================

    private static void checkRequiresShape(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        NpcPlacementAsset.Requires requires = placement.getRequires();
        if (requires == null) {
            return;
        }
        for (FactorCondition condition : requires.conditionsOrEmpty()) {
            if (condition != null && condition.isBlank()) {
                out.add(Finding.warning(DOMAIN, "BLANK_CONDITION",
                        "Requires.Conditions contains an entry with no Factor, which is ignored", id));
            }
        }
    }

    /** Whether anybody has registered a provider for each factor the gate reads. */
    private static void checkRequiresFactors(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        NpcPlacementAsset.Requires requires = placement.getRequires();
        if (requires == null) {
            return;
        }
        for (FactorCondition condition : requires.conditionsOrEmpty()) {
            if (condition == null || condition.isBlank()) {
                continue;
            }
            if (!PlacementFactorRegistry.isRegistered(condition.getFactor())
                    && !DerivedFactorConfig.getInstance().isKnown(condition.getFactor())) {
                out.add(Finding.warning(DOMAIN, "UNREGISTERED_FACTOR",
                        "no provider is registered for factor '" + condition.getFactor()
                                + "'. It cannot resolve and the gate fails closed, so this placement will not "
                                + "appear until the mod that owns it is installed", id));
            }
        }
    }

    // ==================== limits ====================

    private static void checkLimits(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        NpcPlacementAsset.Limits limits = placement.getLimits();
        if (limits == null) {
            return;
        }
        Double chance = limits.getSpawnChance();
        if (chance != null && chance <= 0.0 && !limits.hasChanceFormula()) {
            out.add(Finding.error(DOMAIN, "SPAWN_CHANCE_ZERO",
                    "Limits.SpawnChance is " + chance + ", so no position is ever used and the placement "
                            + "never appears", id));
        }
        checkChanceFormulaShape(limits, id, out);
        Integer max = limits.getMaxPerWorld();
        if (max != null && max < 0) {
            out.add(Finding.warning(DOMAIN, "NEGATIVE_MAX_PER_WORLD",
                    "Limits.MaxPerWorld is negative, which reads as unlimited. Use 0 for unlimited", id));
        }
    }

    /**
     * The chance formula's own contradictions: a group that says nothing, and which source is
     * actually used when both are authored.
     */
    private static void checkChanceFormulaShape(@Nonnull NpcPlacementAsset.Limits limits, @Nonnull String id,
            @Nonnull List<Finding> out) {
        FactorFormula formula = limits.getChanceFormula();
        if (formula == null) {
            return;
        }
        if (formula.isEmpty()) {
            out.add(Finding.warning(DOMAIN, "EMPTY_CHANCE_FORMULA",
                    "Limits.ChanceFormula is authored but carries neither a Base nor a usable term, so it says "
                            + "nothing and the plain SpawnChance is used instead", id));
            return;
        }
        if (limits.getSpawnChance() != null) {
            // Both authored is not a defect: the formula is read and the plain number is simply
            // left over. That is a remark about clarity, not something that stops working.
            out.add(Finding.info(DOMAIN, "CHANCE_FORMULA_AND_SCALAR",
                    "Limits authors both SpawnChance and ChanceFormula. The formula is what is used; the number "
                            + "is left as a note of what was intended. Remove one to make the file say what it "
                            + "does", id));
        }
    }

    /**
     * The terms nobody can answer. A term on an unregistered factor is only ever a WARNING, because
     * on the value side it contributes 0 rather than voiding the whole chance.
     */
    private static void checkChanceFormulaFactors(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        NpcPlacementAsset.Limits limits = placement.getLimits();
        if (limits == null) {
            return;
        }
        FactorFormula formula = limits.getChanceFormula();
        if (formula == null || formula.isEmpty()) {
            return;
        }
        for (FactorFormula.Term term : formula.termsOrEmpty()) {
            if (term == null || term.isBlank()) {
                continue;
            }
            if (!PlacementFactorRegistry.isRegistered(term.getFactor())
                    && !DerivedFactorConfig.getInstance().isKnown(term.getFactor())) {
                out.add(Finding.warning(DOMAIN, "UNREGISTERED_FACTOR",
                        "Limits.ChanceFormula reads the factor '" + term.getFactor() + "', which no provider is "
                                + "registered for. It contributes 0 to the chance rather than voiding it, so "
                                + "author Base for the chance the placement must have without it", id));
            }
        }
    }

    // ==================== interact ====================

    /**
     * One press-F described twice. The two spellings are the same value, so a file authoring both
     * says two things about one moment, and only the explicit one runs.
     */
    private static void checkInteractForms(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        NpcPlacementAsset.Interact interact = placement.getInteract();
        if (interact != null && interact.hasBothForms()) {
            out.add(Finding.error(DOMAIN, "INTERACT_BOTH_FORMS",
                    "Interact authors both Dialogue and Open, which describes one press-F twice. Open is what "
                            + "runs; keep whichever of the two you meant and delete the other", id));
        }
    }

    /**
     * What the destination's OWN owner says about it. Whether the {@code Type} is readable at all was
     * settled at decode (an unknown one fails the read), so what is left is whether the fields beside
     * it name something real - which only the mod that registered the type can answer.
     */
    private static void checkDestinationParams(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        NpcPlacementAsset.Interact interact = placement.getInteract();
        Destination destination = interact == null ? null : interact.destination();
        if (destination != null) {
            out.addAll(Destinations.validate(destination, id + ".Interact"));
        }
    }

    /**
     * A press-F that opens a conversation nothing on this server carries. Both {@code Interact}
     * spellings are read through the ONE destination they mean, so the terse {@code Dialogue} leaf
     * and an explicit {@code Open} of the conversation type are checked by the same line.
     *
     * <p>An empty catalogue means CANNOT TELL and reports nothing: the conversations fold in from a
     * load event, so an audit run before that would name every placement on the server. It is a
     * WARNING rather than an error even so, because the pack carrying the conversation may simply
     * not be installed on this particular server.
     */
    private static void checkDialogueExists(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        checkDialogueExists(placement.getInteract(), id, out);
        for (NpcPlacementAsset.SeasonEntry entry : placement.getSeasons()) {
            checkDialogueExists(entry.getInteract(), id, out);
        }
    }

    /** {@link #checkDialogueExists(NpcPlacementAsset, String, List)} for one {@code Interact} group. */
    private static void checkDialogueExists(@Nullable NpcPlacementAsset.Interact interact, @Nonnull String id,
            @Nonnull List<Finding> out) {
        Destination destination = interact == null ? null : interact.destination();
        if (!(destination instanceof NpcDestinations.Dialogue conversation)) {
            return;
        }
        String dialogueId = trimToNull(conversation.getDialogue());
        if (dialogueId == null) {
            return; // A conversation destination naming none is the destination type's own business.
        }
        Set<String> loaded = loadedDialogueIds();
        if (loaded.isEmpty() || loaded.contains(dialogueId.toLowerCase(Locale.ROOT))) {
            return;
        }
        out.add(Finding.warning(DOMAIN, "UNKNOWN_DIALOGUE",
                "Interact opens the conversation '" + dialogueId + "', which no loaded file carries. "
                        + "Pressing F opens nothing until the pack that ships it is installed", id));
    }

    /** Every conversation in circulation, keyed as the store keys them. Empty means cannot tell. */
    @Nonnull
    private static Set<String> loadedDialogueIds() {
        try {
            return DialogueAssetStore.getInstance().dialogues().keySet();
        } catch (Throwable t) {
            return Set.of();
        }
    }

    /**
     * A character with no name. The role a placement names is the ONE place a display name is
     * authored ({@code NameTranslationKey}), and nothing invents one from an id - so a role that
     * carries none leaves the nameplate, the conversation header and every "Talk to X" line blank,
     * with nothing at runtime to say why.
     *
     * <p>Silent when the role registry cannot be asked (a unit JVM, or an audit run before the packs
     * load), because a null key would otherwise read as an answer about every placement at once.
     * A placement naming no role at all is already {@code NO_ROLE} and is not reported twice.
     */
    private static void checkDisplayName(@Nonnull NpcPlacementAsset placement, @Nonnull String id,
            @Nonnull List<Finding> out) {
        NpcPlacementAsset.Identity identity = placement.getIdentity();
        if (identity == null || !identity.namesRole() || !NpcNames.canResolveNames()) {
            return;
        }
        if (NpcNames.nameKeyOfPlacement(id) == null) {
            out.add(Finding.warning(DOMAIN, "NO_DISPLAY_NAME",
                    "the role '" + identity.getRole() + "' resolves no NameTranslationKey, so this "
                            + "character shows no name anywhere. Author one on the role file", id));
        }
    }

    @Nullable
    private static String trimToNull(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
