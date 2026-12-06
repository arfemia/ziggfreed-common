package com.ziggfreed.common.entity;

import javax.annotation.Nonnull;

import com.google.gson.JsonElement;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.npc.asset.builder.Builder;
import com.hypixel.hytale.server.npc.asset.builder.BuilderDescriptorState;
import com.hypixel.hytale.server.npc.asset.builder.BuilderSupport;
import com.hypixel.hytale.server.npc.asset.builder.Feature;
import com.hypixel.hytale.server.npc.asset.builder.holder.AssetHolder;
import com.hypixel.hytale.server.npc.asset.builder.validators.asset.EntityEffectExistsValidator;
import com.hypixel.hytale.server.npc.corecomponents.builders.BuilderActionBase;
import com.hypixel.hytale.server.npc.instructions.Action;

/**
 * Builds {@link ActionZigApplyEffectForOwner}: {@code {"Type": "ZigApplyEffectForOwner", "EntityEffect": "My_Mark"}}
 * inside a creature role's instruction whose sensor gives a target (a {@code Target} sensor on its locked target). The
 * game's own {@code ApplyEntityEffect} puts an effect on with no owner; this one puts it on in the name of the player
 * the creature acts for, so that player's own effect procs and owner-only windows answer it.
 */
public class BuilderActionZigApplyEffectForOwner extends BuilderActionBase {

    /** The {@code Type} a role writes. */
    public static final String TYPE = "ZigApplyEffectForOwner";

    protected final AssetHolder entityEffect = new AssetHolder();

    @Nonnull
    @Override
    public String getShortDescription() {
        return "Put an entity effect on the target in the name of the player this creature acts for";
    }

    @Nonnull
    @Override
    public String getLongDescription() {
        return "Puts EntityEffect, for its own Duration, on the target the sensor gives, owned by the player this "
                + "creature acts for (its summoner, keeper or tamer), so that player's effect procs and owner-only "
                + "windows (an effect tagged ZigWeakSpot Owner) answer it as if he had put it on. Nothing happens for "
                + "a creature nobody owns, an owner away from its world, a target that already wears the effect, a "
                + "target he may not harm (himself, a player PvP keeps safe from him, a friend's creature) or in a "
                + "world that keeps its creatures from harm.";
    }

    @Nonnull
    @Override
    public Action build(@Nonnull BuilderSupport builderSupport) {
        return new ActionZigApplyEffectForOwner(this, builderSupport);
    }

    @Nonnull
    @Override
    public BuilderDescriptorState getBuilderDescriptorState() {
        return BuilderDescriptorState.Stable;
    }

    @Nonnull
    @Override
    public Builder<Action> readConfig(@Nonnull JsonElement data) {
        requireAsset(data, "EntityEffect", entityEffect, EntityEffectExistsValidator.required(),
                BuilderDescriptorState.Stable, "The entity effect to put on the target", null);
        requireFeature(Feature.LiveEntity);
        return this;
    }

    /** The effect's index in the effect store. */
    public int getEntityEffect(@Nonnull BuilderSupport support) {
        return EntityEffect.getAssetMap().getIndex(entityEffect.get(support.getExecutionContext()));
    }
}
