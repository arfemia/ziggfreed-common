package com.ziggfreed.common.stats.condition;

import javax.annotation.Nonnull;

import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent;
import com.hypixel.hytale.assetstore.event.RemovedAssetsEvent;
import com.hypixel.hytale.assetstore.map.IndexedLookupTableAssetMap;
import com.hypixel.hytale.builtin.tagset.config.NPCGroup;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.entity.CombatState;
import com.ziggfreed.common.entity.CreatureOwners;
import com.ziggfreed.common.health.HealthUtil;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.stats.RenamedStats;
import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.stats.damage.TypedDamageBonuses;
import com.ziggfreed.common.stats.sources.StatGivers;
import com.ziggfreed.common.util.Internal;

/**
 * Registers conditional stats ({@link ConditionalStats}, R757) at plugin {@code setup()}, before any asset decodes:
 * the library's entity conditions into the engine's own condition map (R700), so an effect's {@code ApplyConditions}
 * and a stat's regeneration may name them too (the act conditions of a hit and a heal, {@code ZigOnHit} and
 * {@code ZigOnHeal}, among them); the holder pass, the first-hit record, the swing-order and hit-target notes and the
 * forgetting of an entity that left; the damage route terms (the conditional payouts and the bound grants' hit term)
 * and the healing term the payouts and the heal-scoped grants ride; the marks that keep the effect family table and the
 * crowd-control rule tables
 * ({@link BossRules}) in step with effect and NPC group loads; the retired
 * conditional ids' aliases onto the plain stats a grant now binds ({@code ConditionalStats.RETIRED}) and the renamed
 * stats' onto their new ids ({@link RenamedStats}); and the
 * {@code ziggfreedcommon:station_stat} reading ({@link StationStatReading}) beside the station condition it reads, with
 * the killing hit's type ({@link MomentDamageType}) beside the hit reads;
 * and the owner-form bindings of the two crowd-control owner files ({@link ControlKindConfig},
 * {@link ControlSettingsConfig}). Registration only. The stores are the root's, with every framework store. A failed
 * registration rethrows (R700): every conditional stat would be gone.
 */
@Internal
public final class ConditionBootstrap {

    private ConditionBootstrap() {
    }

    /** Call once from plugin {@code setup()}, after the per-type damage bonus step is installed. */
    public static void install(@Nonnull PluginBase plugin) {
        try {
            ConditionalStats.registerRetiredAliases();
            RenamedStats.register();
            StatHolds.registerDeciding("conditional stats", ConditionalStats::holdOf);
            StatGivers.register(ConditionalStats.MODIFIER_PREFIX, "ziggfreedcommon", ConditionalStats::giverOf);
            // NpcGroup:Zig_Boss_Or_Elite in a source or bonus row reads the same check as ZigBossOrElite (our rank
            // tag included), never a second list of bosses.
            BossRules.installMatchKey();
            var conditions = plugin.getCodecRegistry(Condition.CODEC);
            conditions.register(ZigNightCondition.TYPE_NAME, ZigNightCondition.class, ZigNightCondition.codec());
            conditions.register(ZigWeatherCondition.TYPE_NAME, ZigWeatherCondition.class,
                    ZigWeatherCondition.codec());
            conditions.register(ZigFoesNearCondition.TYPE_NAME, ZigFoesNearCondition.class,
                    ZigFoesNearCondition.codec());
            conditions.register(ZigPlayersNearCondition.TYPE_NAME, ZigPlayersNearCondition.class,
                    ZigPlayersNearCondition.codec());
            conditions.register(ZigOutnumberedCondition.TYPE_NAME, ZigOutnumberedCondition.class,
                    ZigOutnumberedCondition.codec());
            conditions.register(ZigStatPercentCondition.TYPE_NAME, ZigStatPercentCondition.class,
                    ZigStatPercentCondition.codec());
            conditions.register(ZigMovingCondition.TYPE_NAME, ZigMovingCondition.class, ZigMovingCondition.codec());
            conditions.register(ZigFoeFamilyCondition.TYPE_NAME, ZigFoeFamilyCondition.class,
                    ZigFoeFamilyCondition.codec());
            conditions.register(ZigEffectFamilyCondition.TYPE_NAME, ZigEffectFamilyCondition.class,
                    ZigEffectFamilyCondition.codec());
            conditions.register(ZigHoldingCondition.TYPE_NAME, ZigHoldingCondition.class, ZigHoldingCondition.codec());
            conditions.register(ZigCarryingCondition.TYPE_NAME, ZigCarryingCondition.class,
                    ZigCarryingCondition.codec());
            conditions.register(ZigOpenSkyCondition.TYPE_NAME, ZigOpenSkyCondition.class, ZigOpenSkyCondition.codec());
            conditions.register(ZigHeightCondition.TYPE_NAME, ZigHeightCondition.class, ZigHeightCondition.codec());
            conditions.register(ZigOverlookCondition.TYPE_NAME, ZigOverlookCondition.class,
                    ZigOverlookCondition.codec());
            conditions.register(ZigDropAheadCondition.TYPE_NAME, ZigDropAheadCondition.class,
                    ZigDropAheadCondition.codec());
            conditions.register(ZigCrouchingCondition.TYPE_NAME, ZigCrouchingCondition.class,
                    ZigCrouchingCondition.codec());
            conditions.register(ZigWorkingAtCondition.TYPE_NAME, ZigWorkingAtCondition.class,
                    ZigWorkingAtCondition.codec());
            conditions.register(ZigDirectHitCondition.TYPE_NAME, ZigDirectHitCondition.class,
                    ZigDirectHitCondition.codec());
            conditions.register(ZigHitTagCondition.TYPE_NAME, ZigHitTagCondition.class, ZigHitTagCondition.codec());
            conditions.register(ZigControlCondition.TYPE_NAME, ZigControlCondition.class, ZigControlCondition.codec());
            conditions.register(ZigBossOrEliteCondition.TYPE_NAME, ZigBossOrEliteCondition.class,
                    ZigBossOrEliteCondition.codec());
            conditions.register(ZigTamedNearCondition.TYPE_NAME, ZigTamedNearCondition.class,
                    ZigTamedNearCondition.codec());
            conditions.register(ZigOnHitCondition.TYPE_NAME, ZigOnHitCondition.class, ZigOnHitCondition.codec());
            conditions.register(ZigOnHealCondition.TYPE_NAME, ZigOnHealCondition.class, ZigOnHealCondition.codec());
            // The hit-target conditions (SK7h-b1): a hit's target asked through ZigHitTarget, the off hand, a creature
            // coming at the one asking, the holder's creatures out, a projectile that bounced and a blast.
            conditions.register(ZigHitTargetCondition.TYPE_NAME, ZigHitTargetCondition.class,
                    ZigHitTargetCondition.codec());
            conditions.register(ZigOffHandCondition.TYPE_NAME, ZigOffHandCondition.class, ZigOffHandCondition.codec());
            conditions.register(ZigApproachingCondition.TYPE_NAME, ZigApproachingCondition.class,
                    ZigApproachingCondition.codec());
            conditions.register(ZigSummonOutCondition.TYPE_NAME, ZigSummonOutCondition.class,
                    ZigSummonOutCondition.codec());
            conditions.register(ZigBouncedCondition.TYPE_NAME, ZigBouncedCondition.class, ZigBouncedCondition.codec());
            conditions.register(ZigBlastCondition.TYPE_NAME, ZigBlastCondition.class, ZigBlastCondition.codec());
            conditions.register(ZigWaterDepthCondition.TYPE_NAME, ZigWaterDepthCondition.class,
                    ZigWaterDepthCondition.codec());
            conditions.register(ZigAirBelowCondition.TYPE_NAME, ZigAirBelowCondition.class,
                    ZigAirBelowCondition.codec());
            conditions.register(ZigTameableCondition.TYPE_NAME, ZigTameableCondition.class,
                    ZigTameableCondition.codec());
            StationStatReading.contribute();
            CombatState.contribute();
            MomentDamageType.contribute();
            plugin.getEntityStoreRegistry().registerSystem(new ConditionalStatSystems.HolderPass());
            plugin.getEntityStoreRegistry().registerSystem(new ConditionalStatSystems.FirstHitRecord());
            plugin.getEntityStoreRegistry().registerSystem(new ConditionalStatSystems.SwingOrderStamp());
            plugin.getEntityStoreRegistry().registerSystem(new ConditionalStatSystems.HitTargetStamp());
            plugin.getEntityStoreRegistry().registerSystem(new ConditionalStatSystems.Left());
            // The engine's deployables claimed under their owners, so ZigSummonOut counts a turret with no wiring.
            plugin.getEntityStoreRegistry().registerSystem(new CreatureOwners.Deployables());
            TypedDamageBonuses.registerRouteTerm(ConditionalStats.ROUTE_TERM_OWNER, ConditionalStats::damagePoints);
            TypedDamageBonuses.registerRouteTerm(BoundGrants.ROUTE_TERM_OWNER, BoundGrants::damagePoints);
            HealthUtil.installHealingTerm(ConditionalStats::healingTerm);
            // Declared here, since zc-core, which reads the stat, sits below StatHolds.
            StatHolds.register("healing power", StatHolds.alone(HealthUtil.HEALING_POWER_STAT, StatHolds.EVERYWHERE,
                    HealthUtil.MIN_HEALING_POWER, stats -> Double.POSITIVE_INFINITY));
            plugin.getEventRegistry().register(LoadedAssetsEvent.class, EntityEffect.class,
                    (LoadedAssetsEvent<String, EntityEffect, IndexedLookupTableAssetMap<String, EntityEffect>> ev) -> {
                        EffectFamilies.effectsLoaded(ev.getLoadedAssets());
                        ControlRuleTables.effectsLoaded(ev.getLoadedAssets());
                    });
            plugin.getEventRegistry().register(RemovedAssetsEvent.class, EntityEffect.class,
                    (RemovedAssetsEvent<String, EntityEffect, IndexedLookupTableAssetMap<String, EntityEffect>> ev) -> {
                        EffectFamilies.effectsRemoved(ev.getRemovedAssets());
                        ControlRuleTables.effectsRemoved(ev.getRemovedAssets());
                    });
            plugin.getEventRegistry().register(LoadedAssetsEvent.class, NPCGroup.class,
                    (LoadedAssetsEvent<String, NPCGroup, IndexedLookupTableAssetMap<String, NPCGroup>> ev) ->
                            ControlRuleTables.groupsChanged());
            plugin.getEventRegistry().register(RemovedAssetsEvent.class, NPCGroup.class,
                    (RemovedAssetsEvent<String, NPCGroup, IndexedLookupTableAssetMap<String, NPCGroup>> ev) ->
                            ControlRuleTables.groupsChanged());
            // The two crowd-control owner files the owner forms write (Control_Kinds one kind at a time,
            // Control_Settings under Default): each Default read off its store under the owner's layer, each write
            // through the store's own entry writer, each reload the store's own owner read.
            OwnerFileBindings.register(OwnerFileBinding.keyedStore(ControlKindConfig.BINDING, ControlKindConfig::file,
                    ControlKindConfig.getInstance(), ControlKindAsset.CODEC, ControlKindConfig::reloadOwner));
            OwnerFileBindings.register(OwnerFileBinding.keyedStore(ControlSettingsConfig.BINDING,
                    ControlSettingsConfig::file, ControlSettingsConfig.getInstance(), ControlSettingsAsset.CODEC,
                    ControlSettingsConfig::reloadOwner));
        } catch (Throwable t) {
            throw new IllegalStateException("[condition] could not register conditional stats", t);
        }
    }
}
