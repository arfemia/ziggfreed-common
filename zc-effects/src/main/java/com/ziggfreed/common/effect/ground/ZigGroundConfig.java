package com.ziggfreed.common.effect.ground;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.builtin.deployables.component.DeployableComponent;
import com.hypixel.hytale.builtin.deployables.config.DeployableAoeConfig;
import com.hypixel.hytale.builtin.deployables.config.DeployableConfig;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * The game's own deployable config ({@code DeployableConfig}, a {@code DeployableSpawner}'s {@code Config}) as a
 * ground zone, mine or trap: registered into the engine's open config registry as {@value #TYPE_ID}, so a pack writes
 * it in a spawner like the game's {@code Aoe}:
 *
 * <pre>{@code
 * { "Config": { "Type": "ZigGround", "Zone": "My_Pack_Mine", "Id": "My_Pack_Mine", "Model": "Bomb",
 *               "LiveDuration": 60, "StartRadius": 2, "AttackEnemies": true } }
 * }</pre>
 *
 * <p>Everything the game's deployable does stays the game's (the entity, its model, sounds, particles and growing
 * animation, its owner, its lifetime and {@code MaxLiveCount}); what it does to who stands in it is
 * {@link GroundZones}', read off the {@link GroundZoneAsset} its {@code Zone} names (else the config's own {@code Id}).
 * With no such zone it plays as the game's {@code Aoe} would.
 */
public class ZigGroundConfig extends DeployableAoeConfig {

    /** The {@code Config.Type} a spawner names. */
    public static final String TYPE_ID = "ZigGround";

    @Nullable
    protected String zone;

    /** Lazy holder: the game's deployable codecs reach engine assets at class init. */
    private static final class Holder {
        static final BuilderCodec<ZigGroundConfig> CODEC = BuilderCodec.builder(ZigGroundConfig.class,
                        ZigGroundConfig::new, DeployableAoeConfig.CODEC)
                .documentation("A ground zone, mine or trap: the game's Aoe deployable whose doings are the ground "
                        + "zone (Server/ZiggfreedCommon/GroundZones) its Zone names.")
                .appendInherited(new KeyedCodec<>("Zone", Codec.STRING, false),
                        (o, v) -> o.zone = v, o -> o.zone, (o, p) -> o.zone = p.zone)
                .documentation("The ground zone this deployable is (its effects, mine burst, cap and life). The "
                        + "config's own Id when unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigGroundConfig> getCODEC() {
        return Holder.CODEC;
    }

    /** Register the type into the engine's deployable config registry. Setup; a failure rethrows. */
    public static void register() {
        DeployableConfig.CODEC.register(TYPE_ID, ZigGroundConfig.class, getCODEC());
    }

    protected ZigGroundConfig() {
    }

    /** The ground zone id this config is, or null when neither its {@code Zone} nor its {@code Id} names one. */
    @Nullable
    public String zoneId() {
        if (zone != null && !zone.isBlank()) {
            return zone;
        }
        String id = getId();
        return id == null || id.isBlank() ? null : id;
    }

    /** The spawner's own reach: the larger of its start and end radius. */
    double spawnerRadius() {
        return Math.max(startRadius, endRadius);
    }

    @Override
    public void firstTick(@Nonnull DeployableComponent deployableComponent, float dt, int index,
            @Nonnull ArchetypeChunk<EntityStore> archetypeChunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        super.firstTick(deployableComponent, dt, index, archetypeChunk, store, commandBuffer);
        GroundZones.placed(this, deployableComponent, archetypeChunk.getReferenceTo(index), store);
    }

    @Override
    public void tick(@Nonnull DeployableComponent deployableComponent, float dt, int index,
            @Nonnull ArchetypeChunk<EntityStore> archetypeChunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        // The game's own tick plays the growing animation; its detection below hands over to the zone.
        super.tick(deployableComponent, dt, index, archetypeChunk, store, commandBuffer);
        GroundZones.tick(deployableComponent, archetypeChunk.getReferenceTo(index), store, commandBuffer);
    }

    /** A zone's looks are {@link GroundZones}'; a config with no zone detects as the game's Aoe does. */
    @Override
    protected void handleDetection(@Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> deployableRef, @Nonnull DeployableComponent deployableComponent,
            @Nonnull Vector3d position, float radius, @Nonnull DamageCause damageCause) {
        if (!GroundZones.isZone(deployableRef)) {
            super.handleDetection(store, commandBuffer, deployableRef, deployableComponent, position, radius,
                    damageCause);
        }
    }

    /** The spawner's own damage a field deals each foe at a look: its {@code DamageAmount} and cause. */
    void attack(@Nonnull Ref<EntityStore> target, @Nonnull Ref<EntityStore> owner,
            @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        DamageCause cause = getDamageCause();
        if (damageAmount > 0f && cause != null) {
            attackTarget(target, owner, cause, commandBuffer);
        }
    }
}
