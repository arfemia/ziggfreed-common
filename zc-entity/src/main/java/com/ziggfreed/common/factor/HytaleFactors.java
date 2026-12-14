package com.ziggfreed.common.factor;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatsModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.codec.TagMatch;
import com.ziggfreed.common.entity.HeldItemUtil;
import com.ziggfreed.common.entity.ItemReadings;
import com.ziggfreed.common.inventory.ItemLineage;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.match.NamePattern;
import com.ziggfreed.common.owner.ServerOperators;
import com.ziggfreed.common.stats.MirroredStats;
import com.ziggfreed.common.stats.StatIndexCache;

/**
 * The PORTABLE {@code hytale:} factor standard library: straight reads of NATIVE engine data about
 * the context's own subject, meaningful in any mod with no further setup. Register them into your
 * own {@link FactorRegistry} once at setup with {@link #registerInto}.
 *
 * <p><b>The namespace names the vocabulary's OWNER, not whoever registered it.</b> Every id here
 * addresses data the ENGINE owns - a stat channel's value, an item's tool spec, an item's tags -
 * so two mods converging on {@code hytale:tool_quality} is agreement rather than a collision, and
 * an author can tell from the id alone that the factor is portable. A factor that only makes sense
 * inside one mod's own machinery belongs under that mod's own namespace instead.
 *
 * <p><b>Every one of them answers {@code null} rather than {@code 0} when it cannot answer</b>
 * (no subject, nothing held, an unregistered stat channel), which is what lets a gate authored
 * against them fail CLOSED - see {@link FactorProvider} and {@link FactorCondition#accepts}.
 *
 * <p>The ids, and what each {@code Param} addresses:
 * <table>
 *   <caption>The portable factor ids</caption>
 *   <tr><th>Id</th><th>Param</th><th>Value</th></tr>
 *   <tr><td>{@code hytale:stat}</td><td>a registered {@code EntityStatType} id</td>
 *       <td>the subject's EFFECTIVE (folded max) value for that channel</td></tr>
 *   <tr><td>{@code hytale:stat_percent}</td><td>a registered {@code EntityStatType} id</td>
 *       <td>0..100: where the channel's current value sits between its minimum and that maximum</td></tr>
 *   <tr><td>{@code hytale:tool_power}</td><td>a native {@code GatherType} name (omit for the best
 *       of any type)</td><td>the held tool's gather power</td></tr>
 *   <tr><td>{@code hytale:tool_tier}</td><td>a native {@code GatherType} name (omit for the best
 *       of any type)</td><td>the held tool's per-type harvest-TIER GATE ({@code ItemToolSpec
 *       .Quality}) - a different number from {@code tool_quality} below</td></tr>
 *   <tr><td>{@code hytale:tool_durability_percent}</td><td>ignored</td><td>0..100 of the held stack</td></tr>
 *   <tr><td>{@code hytale:tool_quality}</td><td>ignored</td><td>the held ITEM's current quality tier
 *       value (the item asset's, never a quality stamped on the stack)</td></tr>
 *   <tr><td>{@code hytale:tool_item_level}</td><td>ignored</td><td>the held item's native item level</td></tr>
 *   <tr><td>{@code hytale:held_tag}</td><td>{@code family:value}, or a bare value</td>
 *       <td>1 when the held item carries it, else 0</td></tr>
 *   <tr><td>{@code hytale:held_item}</td><td>an item id, or a name pattern matched along the item's
 *       {@code Parent} lineage</td><td>1 on a match, else 0</td></tr>
 *   <tr><td>{@code hytale:permission}</td><td>a permission node</td>
 *       <td>1 when the subject's connection holds it, else 0</td></tr>
 *   <tr><td>{@code hytale:operator}</td><td>ignored</td>
 *       <td>1 when the subject is one of the server's operators (the game's own operator group, never a node),
 *       else 0</td></tr>
 *   <tr><td>{@code hytale:item_quality}</td><td>ignored</td>
 *       <td>the context STACK's quality tier value (a quality stamped on it, else its item's)</td></tr>
 *   <tr><td>{@code hytale:item_level}</td><td>ignored</td><td>the context item's native item level</td></tr>
 *   <tr><td>{@code hytale:item_match}</td><td>an item id, a name pattern, or an {@code ItemTag:} or
 *       {@code BlockFamily:} key</td><td>1 when the context item answers it, else 0</td></tr>
 *   <tr><td>{@code hytale:item_durability_percent}</td><td>ignored</td>
 *       <td>0..100 of the context stack; 100 for an item that tracks no durability</td></tr>
 *   <tr><td>{@code hytale:item_stat}</td><td>a registered {@code EntityStatType} id</td>
 *       <td>the ADDITIVE amount the context item's own armor, weapon and utility
 *       {@code StatModifiers} author toward that channel</td></tr>
 *   <tr><td>{@code hytale:worn_item_level}</td><td>ignored</td>
 *       <td>the mean native item level across the subject's armor slots, an empty slot counting 0</td></tr>
 *   <tr><td>{@code hytale:best_weapon_item_level}</td><td>ignored</td>
 *       <td>the highest native item level among the weapons on the subject's hotbar, 0 with none</td></tr>
 *   <tr><td>{@code hytale:world_pvp}</td><td>ignored</td>
 *       <td>1 when the world's own PvP switch ({@code WorldConfig.IsPvpEnabled}) is on, else 0</td></tr>
 * </table>
 *
 * <p><b>The two gear readings read what the subject CARRIES, not one item.</b> {@code worn_item_level} averages every
 * armor slot the subject has, so a full set of one tier reads that tier's level and a missing piece pulls it down;
 * {@code best_weapon_item_level} reads the best weapon anywhere on the hotbar (an item whose asset carries a
 * {@code Weapon} block, its {@code Parent}'s included), so a reading taken while a tool is in hand is the same one.
 * Both answer null only when the subject has no such container to read.
 *
 * <p><b>Two families read items, and they read DIFFERENT items.</b> The {@code tool_*} ids (and
 * {@code held_tag}, {@code held_item}) read what is in the SUBJECT'S HAND: the moment's own held leaf
 * ({@link FactorContext#held()}) when it carries one, else the live active hotbar stack. The {@code item_*} ids read the stack the moment itself carries in
 * {@link FactorContext#item()} - the piece on a work surface, the input a recipe consumed - and
 * answer null wherever a moment carries none, so a gate on an item that is not there stays shut.
 * Both families read through the one item reader ({@link ItemReadings}), so level and wear read the
 * same held or placed. <b>Quality differs on purpose</b>: {@code tool_quality} reads the held
 * ITEM's current quality, as it always has, while {@code item_quality} reads the STACK's: a quality
 * stamped on it ({@code ItemStack#withQuality}, saved with the stack), else its item's current one.
 * Since Update 7 an unstamped stack follows its item, so the two differ only for a stamped stack.
 *
 * <p><b>{@code hytale:permission} belongs to this portable set for the same reason the rest do:
 * permissions are the ENGINE's own paradigm</b> (a node on the player's connection, declared in a
 * mod's manifest and answered by {@code PlayerRef#hasPermission}), not any one mod's invention. It
 * is the factor spelling of the requirement a shared {@code Requires} block writes as its
 * {@code Permission} leaf, and both bottom out in that same engine call, so one permission question
 * has one answer whichever way it is authored.
 *
 * <p>The FOUR tool-shaped axes are deliberately four, and none subsumes another. {@code tool_power}
 * is the FUNCTIONAL read but SATURATES across a family's upper tiers, so it cannot separate the top
 * rungs; {@code tool_tier} is the per-job GATE the engine itself enforces before a spec's power
 * counts at all (a spec below a block's required tier never damages it, whatever its power reads);
 * {@code tool_quality} is the authored number that ORDERS rarity tiers (so a pack shipping its own
 * tier participates for free) but cannot separate two tools inside one tier;
 * {@code tool_item_level} separates same-tier tools but does NOT track rarity, so it belongs as a
 * small tiebreaker rather than a leading term. Weighting them is the author's call.
 *
 * <p><b>{@code tool_power} and {@code tool_tier} are the only two TOOL axes that take a
 * {@code Param}, and that is the engine's shape rather than a choice made here.</b> A tool's gather
 * powers AND its
 * harvest-tier gates are each one native {@code ItemToolSpec} field PER {@code GatherType}, so
 * neither question is meaningful until an author says which job is being asked about; rarity, item
 * level and durability are each authored once for the whole item (or, for durability, carried on
 * the stack), so there is nothing inside them to address and a {@code Param} on those three is
 * simply ignored rather than narrowing anything.
 *
 * <p>A consumer whose own evaluation site resolves these differently (a work session holding a
 * tool snapshot rather than reading the live hand) registers its OWN provider under the SAME id in
 * its OWN registry - same vocabulary, context-appropriate resolution.
 */
public final class HytaleFactors {

    /** {@code hytale:stat} - the subject's effective value for the {@code EntityStatType} named by Param. */
    public static final String STAT = "hytale:stat";
    /**
     * {@code hytale:stat_percent} - how full the subject's {@code EntityStatType} named by Param is right now:
     * where its current value sits between its minimum and its effective maximum, 0..100 ({@link #percentOf}).
     */
    public static final String STAT_PERCENT = "hytale:stat_percent";
    /** {@code hytale:tool_power} - the held tool's gather power for the GatherType named by Param. */
    public static final String TOOL_POWER = "hytale:tool_power";
    /**
     * {@code hytale:tool_tier} - the held tool's harvest-TIER GATE ({@code ItemToolSpec.Quality})
     * for the GatherType named by Param. A different number from {@link #TOOL_QUALITY}.
     */
    public static final String TOOL_TIER = "hytale:tool_tier";
    /** {@code hytale:tool_durability_percent} - the held stack's remaining durability, 0..100. */
    public static final String TOOL_DURABILITY_PERCENT = "hytale:tool_durability_percent";
    /**
     * {@code hytale:tool_quality} - the held ITEM's current native quality-tier ordering value (the
     * item asset's quality, never one stamped on the held stack).
     */
    public static final String TOOL_QUALITY = "hytale:tool_quality";
    /** {@code hytale:tool_item_level} - the held item's native item level. */
    public static final String TOOL_ITEM_LEVEL = "hytale:tool_item_level";
    /** {@code hytale:held_tag} - 1 when the held item carries the tag named by Param, else 0. */
    public static final String HELD_TAG = "hytale:held_tag";
    /** {@code hytale:held_item} - 1 when the held item is Param (an exact id) or matches it (a name pattern), else 0. */
    public static final String HELD_ITEM = "hytale:held_item";
    /** {@code hytale:permission} - 1 when the subject holds the permission node named by Param, else 0. */
    public static final String PERMISSION = "hytale:permission";
    /**
     * {@code hytale:operator} - 1 when the subject is one of the server's operators, the game's own operator status
     * (zc-core's {@code ServerOperators}), else 0; never a permission node, so no node grant reads as an operator.
     */
    public static final String OPERATOR = "hytale:operator";
    /** {@code hytale:item_quality} - the context STACK's quality-tier ordering value (its stamped quality, else its item's). */
    public static final String ITEM_QUALITY = "hytale:item_quality";
    /** {@code hytale:item_level} - the context item's native item level. */
    public static final String ITEM_LEVEL = "hytale:item_level";
    /**
     * {@code hytale:item_match} - 1 when the context item is Param (an exact id), matches it (a name pattern along its
     * {@code Parent} lineage), or is in the set a key names ({@code ItemTag:Type=Weapon}, {@code BlockFamily:Hard_Wood}),
     * else 0. The piece-on-a-work-surface twin of {@link #HELD_ITEM}.
     */
    public static final String ITEM_MATCH = "hytale:item_match";
    /** {@code hytale:item_durability_percent} - the context stack's remaining durability, 0..100. */
    public static final String ITEM_DURABILITY_PERCENT = "hytale:item_durability_percent";
    /**
     * {@code hytale:item_stat} - the ADDITIVE amount the context item's own {@code StatModifiers}
     * author toward the {@code EntityStatType} named by Param.
     */
    public static final String ITEM_STAT = "hytale:item_stat";
    /** {@code hytale:worn_item_level} - the mean native item level across the subject's armor slots, an empty slot 0. */
    public static final String WORN_ITEM_LEVEL = "hytale:worn_item_level";
    /** {@code hytale:best_weapon_item_level} - the highest native item level among the weapons on the subject's hotbar. */
    public static final String BEST_WEAPON_ITEM_LEVEL = "hytale:best_weapon_item_level";
    /**
     * {@code hytale:world_pvp} - 1 when the world the question is asked in lets players hurt each other (the world's
     * own {@code IsPvpEnabled}, set by {@code /world config pvp}), else 0.
     */
    public static final String WORLD_PVP = "hytale:world_pvp";

    private static final Double YES = 1.0;
    private static final Double NO = 0.0;

    private HytaleFactors() {
    }

    /**
     * Register every id above into {@code registry}, attributed to {@code owner}. Idempotent -
     * re-registering the same provider instance is silent - and safe to call from any consumer
     * that wants the portable vocabulary in its own registry.
     */
    public static void registerInto(@Nonnull FactorRegistry registry, @Nullable String owner) {
        registry.register(STAT, owner, HytaleFactors::resolveStat);
        registry.register(STAT_PERCENT, owner, HytaleFactors::resolveStatPercent);
        registry.register(TOOL_POWER, owner, HytaleFactors::resolveToolPower);
        registry.register(TOOL_TIER, owner, HytaleFactors::resolveToolTier);
        registry.register(TOOL_DURABILITY_PERCENT, owner, HytaleFactors::resolveToolDurabilityPercent);
        registry.register(TOOL_QUALITY, owner, HytaleFactors::resolveToolQuality);
        registry.register(TOOL_ITEM_LEVEL, owner, HytaleFactors::resolveToolItemLevel);
        registry.register(HELD_TAG, owner, HytaleFactors::resolveHeldTag);
        registry.register(HELD_ITEM, owner, HytaleFactors::resolveHeldItem);
        registry.register(PERMISSION, owner, HytaleFactors::resolvePermission);
        registry.register(OPERATOR, owner, HytaleFactors::resolveOperator);
        registry.register(ITEM_QUALITY, owner, HytaleFactors::resolveItemQuality);
        registry.register(ITEM_LEVEL, owner, HytaleFactors::resolveItemLevel);
        registry.register(ITEM_MATCH, owner, HytaleFactors::resolveItemMatch);
        registry.register(ITEM_DURABILITY_PERCENT, owner, HytaleFactors::resolveItemDurabilityPercent);
        registry.register(ITEM_STAT, owner, HytaleFactors::resolveItemStat);
        registry.register(WORN_ITEM_LEVEL, owner, HytaleFactors::resolveWornItemLevel);
        registry.register(BEST_WEAPON_ITEM_LEVEL, owner, HytaleFactors::resolveBestWeaponItemLevel);
        registry.register(WORLD_PVP, owner, HytaleFactors::resolveWorldPvp);
    }

    // ==================== providers ====================

    /**
     * The subject's EFFECTIVE value for the native stat channel named by {@code Param} - the
     * folded max (base plus every live modifier), never the current value, so a formula reads the
     * player's capability rather than how hurt they are right now. Null when there is no live
     * subject, no {@code Param}, or nothing registered under that channel id. That last case is
     * the only one that is an authoring mistake rather than a normal evaluation shape, so it is
     * named in the log once per channel id. Public so a consumer's own reading composed over a
     * stat ({@code ctx.withParam(statId)}) reads it exactly as {@code hytale:stat} does.
     *
     * <p>A stat its owner mirrors from a record ({@link MirroredStats}) reads the owner's record instead, never the
     * fold, so no modifier on it (gear, an effect, a grant) moves the answer.
     */
    @Nullable
    public static Double resolveStat(@Nonnull FactorContext ctx) {
        String statId = trimmed(ctx.param());
        if (statId == null || !ctx.hasLiveSubject()) {
            return null;
        }
        MirroredStats.Claim mirrored = MirroredStats.claimOf(statId);
        if (mirrored != null) {
            return MirroredStats.read(mirrored, ctx);
        }
        int index = StatIndexCache.resolveCurrent(statId);
        if (index == StatIndexCache.UNRESOLVED) {
            StatIndexCache.warnUnknownOnce(statId);
            return null;
        }
        Store<EntityStore> store = ctx.store();
        Ref<EntityStore> subject = ctx.subject();
        if (store == null || subject == null) {
            return null;
        }
        EntityStatMap stats = store.getComponent(subject, EntityStatsModule.get().getEntityStatMapComponentType());
        if (stats == null) {
            return null;
        }
        EntityStatValue value = stats.get(index);
        return value == null ? null : (double) value.getMax();
    }

    /**
     * How full the subject's native stat channel named by {@code Param} is right now, 0..100: its CURRENT
     * value over its effective maximum ({@code hytale:stat} reads that maximum). The reading a "below half
     * health" condition wants. Null where {@code hytale:stat} is null, and where the maximum is not above 0,
     * since a share of nothing is no answer.
     */
    @Nullable
    static Double resolveStatPercent(@Nonnull FactorContext ctx) {
        String statId = trimmed(ctx.param());
        if (statId == null || !ctx.hasLiveSubject()) {
            return null;
        }
        int index = StatIndexCache.resolveCurrent(statId);
        if (index == StatIndexCache.UNRESOLVED) {
            StatIndexCache.warnUnknownOnce(statId);
            return null;
        }
        Store<EntityStore> store = ctx.store();
        Ref<EntityStore> subject = ctx.subject();
        if (store == null || subject == null) {
            return null;
        }
        EntityStatMap stats = store.getComponent(subject, EntityStatsModule.get().getEntityStatMapComponentType());
        EntityStatValue value = stats == null ? null : stats.get(index);
        return value == null ? null : percentOf(value.get(), value.getMin(), value.getMax());
    }

    /**
     * Where {@code current} sits in the range {@code min} to {@code max}, 0..100: the engine's own reading
     * ({@code EntityStatValue.asPercentage}, 0 at the minimum and 100 at the maximum), the one the {@code ZigStatPercent}
     * condition asks too, so a stat with a negative minimum reads alike in a formula and a condition. Null when the
     * range is empty or the value is not a number. Pure.
     */
    @Nullable
    public static Double percentOf(double current, double min, double max) {
        if (!(max > min) || !Double.isFinite(current) || !Double.isFinite(min) || !Double.isFinite(max)) {
            return null;
        }
        return Math.max(0.0, Math.min(100.0, (current - min) / (max - min) * 100.0));
    }

    /**
     * The held tool's gather power, ADDRESSED by {@code Param}.
     *
     * <p>A tool does not have "a power": the native {@code ItemToolSpec} is one entry per
     * {@code GatherType}, and a real tool carries a whole spread of them (a hatchet's authored
     * {@code Woods} power sits beside token powers for soils, rocks, and every ore tier). So
     * {@code Param} names WHICH gather type is being asked about - {@code "Woods"},
     * {@code "Rocks"}, {@code "OreMithril"} - matched case-insensitively, and only that spec counts.
     *
     * <p>With NO {@code Param} (absent or blank) it answers the AGGREGATE form instead: the BEST
     * power the tool has for any gather type, the portable "how good a tool is this at all" read.
     * Use it when the site does not care what the tool is FOR; name a gather type the moment it
     * does, because the aggregate of a pickaxe and the aggregate of a hatchet are the same kind of
     * number and say nothing about chopping.
     *
     * <p>Null when nothing is held, the held item is not a tool, or a NAMED gather type has no spec
     * on it - a tool that cannot do the job at all is not the same as one that does it badly, so a
     * formula term contributes nothing and a gate on it stays shut rather than reading a
     * fabricated {@code 0} as a real, very low power.
     */
    @Nullable
    static Double resolveToolPower(@Nonnull FactorContext ctx) {
        Item item = HeldItemUtil.itemOf(heldStackOf(ctx));
        return HeldItemUtil.toolPowerFor(HeldItemUtil.toolPowersOf(item), ctx.param());
    }

    /**
     * The held tool's harvest-TIER GATE, ADDRESSED by {@code Param} - the native
     * {@code ItemToolSpec.Quality} integer {@code BlockHarvestUtils} compares against a block's
     * required {@code Gathering.Breaking.Quality} before the spec's {@code Power} counts at all. A
     * spec below the required tier never damages that block, whatever its {@code tool_power} reads,
     * so this is the GATE a formula or condition checks to ask "can this tool even do the job", where
     * {@code tool_power} answers "how well".
     *
     * <p><b>A different number from {@link #resolveToolQuality} ({@code hytale:tool_quality})</b>:
     * that id reads the held ITEM's own rarity tier, one value authored once for the whole item;
     * this id reads a per-{@code GatherType} field on the tool's own spec array. Two tools of the
     * same rarity quality can gate very differently by job, and this is the only id that says so.
     *
     * <p>Same {@code Param} contract as {@link #resolveToolPower}: a named gather type
     * (case-insensitive) selects that spec's tier alone; absent/blank asks for the AGGREGATE - the
     * BEST tier the tool reaches for any type. Null when nothing is held, the held item is not a
     * tool, or a NAMED gather type has no spec on it at all - failing to answer, not answering
     * {@code 0}, because "cannot do this job" must not read as "gated at the lowest tier".
     */
    @Nullable
    static Double resolveToolTier(@Nonnull FactorContext ctx) {
        Item item = HeldItemUtil.itemOf(heldStackOf(ctx));
        return HeldItemUtil.toolTierFor(HeldItemUtil.toolTiersOf(item), ctx.param());
    }

    /**
     * The held stack's remaining durability as a percent in {@code [0, 100]}; an item that tracks
     * no durability reads 100 (it can never be worn). Null when nothing is held.
     *
     * <p><b>{@code Param} is ignored.</b> Durability is one number on the STACK, not per gather
     * type, so there is nothing to address within it.
     */
    @Nullable
    static Double resolveToolDurabilityPercent(@Nonnull FactorContext ctx) {
        return ItemReadings.durabilityPercent(heldStackOf(ctx));
    }

    /**
     * The held ITEM's native quality-tier ordering value: the quality its item asset names now,
     * read through {@link ItemReadings#quality(Item)}. Deliberately NOT a quality stamped on the held
     * stack (that is {@link #ITEM_QUALITY}'s reading of a context stack): a stamp stays with its stack
     * when the item's quality is reloaded or the index order moves between boots, so a stack read
     * would drift from this reading. Null when nothing is held.
     *
     * <p><b>{@code Param} is ignored.</b> This is the item's own RARITY - its {@code Quality} field
     * names one {@code ItemQuality} asset for the whole item - so it is a single value with nothing
     * to address within it.
     */
    @Nullable
    static Double resolveToolQuality(@Nonnull FactorContext ctx) {
        return toolQualityOfHeld(heldStackOf(ctx));
    }

    /**
     * {@link #TOOL_QUALITY}'s reading of a held stack: the quality the stack's ITEM names now, never
     * a quality stamped on the stack. Kept apart from the hand read so a test can pin that choice on a
     * stamped stack whose quality differs from its item's.
     */
    @Nullable
    static Double toolQualityOfHeld(@Nullable ItemStack held) {
        return ItemReadings.quality(HeldItemUtil.itemOf(held));
    }

    /**
     * The held item's native item level. Null when nothing is held.
     *
     * <p><b>{@code Param} is ignored.</b> {@code ItemLevel} is one integer authored on the item, not
     * per gather type.
     */
    @Nullable
    static Double resolveToolItemLevel(@Nonnull FactorContext ctx) {
        return ItemReadings.itemLevel(heldStackOf(ctx));
    }

    /**
     * {@code 1} when the held item carries the tag named by {@code Param}, else {@code 0}. Write
     * the {@code Param} as {@code "<family>:<value>"} to pin the family ({@code "Family:Hatchet"}),
     * or as a bare value to accept it under ANY family. Matching is case-insensitive through the
     * shared tag matcher. Null when nothing is held or no {@code Param} was authored - so a gate
     * on a tag is shut when the hand is empty, rather than reading as a definite "no".
     */
    @Nullable
    static Double resolveHeldTag(@Nonnull FactorContext ctx) {
        String tag = trimmed(ctx.param());
        String itemId = heldIdOf(ctx);
        if (tag == null || itemId == null) {
            return null;
        }
        Map<String, String[]> actual = HeldItemUtil.rawTagsOf(itemId);
        if (actual.isEmpty()) {
            return NO;
        }
        int colon = tag.indexOf(':');
        if (colon > 0 && colon < tag.length() - 1) {
            String family = tag.substring(0, colon).trim();
            String value = tag.substring(colon + 1).trim();
            return matchesFamily(actual, family, value) ? YES : NO;
        }
        for (String family : actual.keySet()) {
            if (matchesFamily(actual, family, tag)) {
                return YES;
            }
        }
        return NO;
    }

    /**
     * {@code 1} when the held item answers {@code Param}, else {@code 0}. An exact id (no {@code *}) means
     * what it always has: the held item's own id equals it, case-insensitively. A name pattern
     * ({@code Tool_Pickaxe_*}, {@code *_Sword}, {@code *Iron*}; zc-core's {@code NamePattern}) matches the
     * held item's own id or any id it inherits from through {@code Parent} ({@code ItemLineage}), so a pack's
     * copy of a pickaxe counts as a pickaxe. Null when nothing is held or no {@code Param} was authored.
     */
    @Nullable
    static Double resolveHeldItem(@Nonnull FactorContext ctx) {
        String wanted = trimmed(ctx.param());
        String itemId = heldIdOf(ctx);
        if (wanted == null || itemId == null) {
            return null;
        }
        return heldItemMatches(wanted, itemId, ItemLineage::of) ? YES : NO;
    }

    /**
     * The {@code hytale:held_item} answer for {@code itemId} against the authored {@code wanted}: an exact id
     * against the item's own id alone, a pattern against its lineage ({@code lineageOf}, the item's own id
     * first). Kept apart so a test drives it with a lineage of its own.
     */
    static boolean heldItemMatches(@Nonnull String wanted, @Nonnull String itemId,
            @Nonnull Function<String, List<String>> lineageOf) {
        if (wanted.indexOf('*') < 0) {
            return wanted.equalsIgnoreCase(itemId);
        }
        NamePattern pattern = NamePattern.parse(wanted);
        for (String id : lineageOf.apply(itemId)) {
            if (id != null && pattern.matches(id.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    /**
     * The stack standing for the subject's hand: the moment's own held leaf ({@link FactorContext#held()})
     * when it carries one, else the live active hotbar stack; null when nothing usable is held.
     */
    @Nullable
    static ItemStack heldStackOf(@Nonnull FactorContext ctx) {
        ItemStack held = ctx.held();
        if (held != null) {
            return held.isEmpty() ? null : held;
        }
        return HeldItemUtil.heldStack(ctx.store(), ctx.subject());
    }

    /** The id of {@link #heldStackOf}, or null when nothing usable is held. */
    @Nullable
    static String heldIdOf(@Nonnull FactorContext ctx) {
        ItemStack held = heldStackOf(ctx);
        String id = held == null ? null : held.getItemId();
        return id == null || id.isBlank() ? null : id;
    }

    /**
     * {@code 1} when the subject's connection holds the permission node named by {@code Param},
     * else {@code 0} - the engine's own {@code PlayerRef#hasPermission} answer, node matched
     * exactly as the server's permission system matches it (this reads, it never interprets).
     *
     * <p>Null when there is no live subject, no {@code Param}, or the subject is not a PLAYER at
     * all: an entity with no connection has no permissions to hold, and reporting that as a
     * definite {@code 0} would let a "must NOT hold this" bound pass for a mob. Cannot tell and no
     * are different answers, so a gate on either side of a permission stays shut where there is
     * nobody to ask.
     *
     * <p>The same node written as a {@code Requires} block's {@code Permission} leaf is answered
     * through that gate's own probe, which reads this identical engine call - author it either
     * way and a server sees one answer.
     */
    @Nullable
    static Double resolvePermission(@Nonnull FactorContext ctx) {
        String node = trimmed(ctx.param());
        Store<EntityStore> store = ctx.store();
        Ref<EntityStore> subject = ctx.subject();
        if (node == null || !ctx.hasLiveSubject() || store == null || subject == null) {
            return null;
        }
        PlayerRef playerRef = store.getComponent(subject, PlayerRef.getComponentType());
        return playerRef == null ? null : (playerRef.hasPermission(node) ? YES : NO);
    }

    /**
     * {@code 1} when the subject is one of the server's operators, else {@code 0}: the game's own operator status, read
     * through zc-core's {@link ServerOperators} (the group {@code /op} puts a player in), never a permission node, so a
     * player granted a node, even {@code *}, reads 0. {@code Param} is ignored.
     *
     * <p>Null when there is no live subject or the subject is not a player, as for {@link #resolvePermission}: nobody to
     * ask is not a definite "no", so a gate on either side stays shut.
     */
    @Nullable
    static Double resolveOperator(@Nonnull FactorContext ctx) {
        Store<EntityStore> store = ctx.store();
        Ref<EntityStore> subject = ctx.subject();
        if (!ctx.hasLiveSubject() || store == null || subject == null) {
            return null;
        }
        PlayerRef playerRef = store.getComponent(subject, PlayerRef.getComponentType());
        return playerRef == null ? null : (ServerOperators.isOperator(playerRef) ? YES : NO);
    }

    /**
     * {@code 1} when the world the question is asked in lets players hurt each other, else {@code 0}: the world's own
     * {@code WorldConfig.isPvpEnabled}, read live (the engine announces no change to it), so a gate on it follows
     * {@code /world config pvp} at once. The world is the context's own, else the one its store belongs to. Null when
     * there is no world to read. {@code Param} is ignored.
     */
    @Nullable
    static Double resolveWorldPvp(@Nonnull FactorContext ctx) {
        try {
            World world = ctx.world();
            if (world == null && ctx.store() != null) {
                world = ctx.store().getExternalData().getWorld();
            }
            return world == null ? null : (world.getWorldConfig().isPvpEnabled() ? YES : NO);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The context STACK's quality-tier ordering value ({@link FactorContext#item()}): a quality
     * stamped on the stack ({@code ItemStack#withQuality}), else its item's current one, through
     * {@link ItemReadings#quality(ItemStack)}. Null when the context carries no item.
     * {@code Param} is ignored.
     */
    @Nullable
    static Double resolveItemQuality(@Nonnull FactorContext ctx) {
        return ItemReadings.quality(ctx.item());
    }

    /** The context item's native item level. Null when the context carries no item. {@code Param} is ignored. */
    @Nullable
    static Double resolveItemLevel(@Nonnull FactorContext ctx) {
        return ItemReadings.itemLevel(ctx.item());
    }

    /**
     * {@code 1} when the context item answers {@code Param}, else {@code 0}: the same question {@code hytale:held_item}
     * asks of the hand, asked of the piece the moment carries, and a set key ({@code ItemTag:Type=Weapon},
     * {@code BlockFamily:Hard_Wood}) reads what the item's own asset says it is. Null when the context carries no item
     * or no {@code Param} was authored, so a gate on a piece that is not there stays shut.
     */
    @Nullable
    static Double resolveItemMatch(@Nonnull FactorContext ctx) {
        String wanted = trimmed(ctx.param());
        ItemStack item = ctx.item();
        String itemId = item == null || item.isEmpty() ? null : item.getItemId();
        if (wanted == null || itemId == null || itemId.isBlank()) {
            return null;
        }
        MatchKey key = MatchKey.parse(wanted);
        if (key.isSet()) {
            return key.matches(itemId, itemId.toLowerCase(Locale.ROOT)) ? YES : NO;
        }
        return heldItemMatches(wanted, itemId, ItemLineage::of) ? YES : NO;
    }

    /**
     * The context stack's remaining durability, 0..100; a stack whose item tracks no durability
     * reads 100. Null when the context carries no item. {@code Param} is ignored.
     */
    @Nullable
    static Double resolveItemDurabilityPercent(@Nonnull FactorContext ctx) {
        return ItemReadings.durabilityPercent(ctx.item());
    }

    /**
     * What the context item's own asset authors toward the stat channel named by {@code Param}: the
     * ADDITIVE {@code StatModifiers} amounts across its armor, weapon and utility blocks (a
     * multiplicative modifier adds nothing; see {@link ItemReadings#statTotal(ItemStack, String)}).
     * {@code 0} for an item that authors nothing toward that channel. Null when the context carries
     * no item, no {@code Param} was authored, or no channel is registered under it; the last is
     * named in the log once per channel id, as for {@link #STAT}.
     */
    @Nullable
    static Double resolveItemStat(@Nonnull FactorContext ctx) {
        String statId = trimmed(ctx.param());
        if (statId == null || !ctx.hasItem()) {
            return null;
        }
        if (StatIndexCache.resolveCurrent(statId) == StatIndexCache.UNRESOLVED) {
            StatIndexCache.warnUnknownOnce(statId);
            return null;
        }
        return ItemReadings.statTotal(ctx.item(), statId);
    }

    /**
     * The mean native item level across the subject's armor slots ({@code InventoryComponent.Armor}), every slot it
     * has counted and an empty one reading 0, so a full set of one tier reads that tier's level. Null when there is
     * no live subject or it has no armor container. {@code Param} is ignored.
     */
    @Nullable
    static Double resolveWornItemLevel(@Nonnull FactorContext ctx) {
        ItemContainer worn = containerOf(ctx, InventoryComponent.Armor::getComponentType);
        if (worn == null) {
            return null;
        }
        try {
            int slots = Math.max(0, worn.getCapacity());
            double[] levels = new double[slots];
            for (short slot = 0; slot < slots; slot++) {
                Double level = ItemReadings.itemLevel(worn.getItemStack(slot));
                levels[slot] = level == null ? 0.0 : level;
            }
            return meanLevel(levels);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The highest native item level among the weapons on the subject's hotbar ({@code InventoryComponent.Hotbar}): an
     * item whose asset carries a {@code Weapon} block, its {@code Parent}'s included. 0 when the hotbar holds no weapon;
     * null when there is no live subject or it has no hotbar. {@code Param} is ignored.
     */
    @Nullable
    static Double resolveBestWeaponItemLevel(@Nonnull FactorContext ctx) {
        ItemContainer hotbar = containerOf(ctx, InventoryComponent.Hotbar::getComponentType);
        if (hotbar == null) {
            return null;
        }
        try {
            double best = 0.0;
            int slots = Math.max(0, hotbar.getCapacity());
            for (short slot = 0; slot < slots; slot++) {
                ItemStack stack = hotbar.getItemStack(slot);
                Item item = HeldItemUtil.itemOf(stack == null || stack.isEmpty() ? null : stack);
                if (item == null || item.getWeapon() == null) {
                    continue;
                }
                Double level = ItemReadings.itemLevel(item);
                if (level != null && level > best) {
                    best = level;
                }
            }
            return best;
        } catch (Throwable t) {
            return null;
        }
    }

    /** The mean of {@code levels}, 0 for none. Pure. */
    static double meanLevel(@Nonnull double[] levels) {
        if (levels.length == 0) {
            return 0.0;
        }
        double sum = 0.0;
        for (double level : levels) {
            sum += Double.isFinite(level) ? level : 0.0;
        }
        return sum / levels.length;
    }

    /**
     * The live subject's container of one inventory section, or null when it has none (or no live subject). The
     * section's type is resolved only once a subject is there to read, since it asks the engine's entity module.
     */
    @Nullable
    private static <C extends InventoryComponent> ItemContainer containerOf(@Nonnull FactorContext ctx,
            @Nonnull Supplier<ComponentType<EntityStore, C>> type) {
        Store<EntityStore> store = ctx.store();
        Ref<EntityStore> subject = ctx.subject();
        if (!ctx.hasLiveSubject() || store == null || subject == null) {
            return null;
        }
        try {
            C section = store.getComponent(subject, type.get());
            return section == null ? null : section.getInventory();
        } catch (Throwable t) {
            return null;
        }
    }

    // ==================== helpers ====================

    /**
     * One family/value probe through the shared {@code TagMatch} matcher, so the tag semantics a
     * consumer's own authored tag leaves use are the same ones this factor answers with. The
     * FAMILY key is resolved case-insensitively first, because the matcher itself keys the map
     * exactly while an author writing a factor {@code Param} by hand has no reason to know the
     * asset's own casing.
     */
    private static boolean matchesFamily(@Nonnull Map<String, String[]> actual,
            @Nonnull String family, @Nonnull String value) {
        if (family.isBlank() || value.isBlank()) {
            return false;
        }
        for (String key : actual.keySet()) {
            if (key != null && key.equalsIgnoreCase(family)
                    && TagMatch.matches(Map.of(key, new String[]{value}), actual)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static String trimmed(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
