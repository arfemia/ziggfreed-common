package com.ziggfreed.common.stats.condition;

import java.time.Instant;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.inventory.InventoryUtil;

/**
 * An entity condition about what the entity carries: it holds while the hotbar, the storage and the backpack together
 * hold at least {@code Min} (1 unless written) of the items {@code Items} names, summed over them (exact item ids).
 * Worn armour and the utility slot never count. With no {@code Items} it never holds. A creature carries
 * nothing, so it never holds on one. Registered into the engine's entity condition map as {@value #TYPE_NAME} (R700),
 * so a bound grant, a proc's {@code Holder} and a building rule ask it alike.
 *
 * <pre>{@code
 * { "Id": "ZigCarrying", "Items": [ "Zig_Builders_Square" ] }
 * { "Id": "ZigCarrying", "Items": [ "Ingredient_Life_Essence" ], "Min": 5 }
 * }</pre>
 */
public final class ZigCarryingCondition extends Condition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigCarrying";

    @Nullable
    private String[] items;
    @Nullable
    private Integer min;

    private static final class Holder {
        static final BuilderCodec<ZigCarryingCondition> CODEC = BuilderCodec.builder(
                        ZigCarryingCondition.class, ZigCarryingCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while the entity's hotbar, storage and backpack together hold at least Min of "
                        + "the items named.")
                .append(new KeyedCodec<>("Items", Codec.STRING_ARRAY, false), (c, v) -> c.items = v, c -> c.items)
                .documentation("The item ids that count, summed. Never holds when unauthored.")
                .add()
                .append(new KeyedCodec<>("Min", Codec.INTEGER, false), (c, v) -> c.min = v, c -> c.min)
                .metadata(EditorSchema.defaultValue(1))
                .documentation("How many of them must be carried. 1 when unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigCarryingCondition> codec() {
        return Holder.CODEC;
    }

    /** How many must be carried: {@code Min}, never below 1. */
    int needed() {
        return min == null || min < 1 ? 1 : min;
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        if (items == null || items.length == 0) {
            return false;
        }
        try {
            int need = needed();
            int carried = 0;
            for (String id : items) {
                if (id == null || id.isBlank()) {
                    continue;
                }
                carried += InventoryUtil.count(componentAccessor, ref, id.trim(),
                        InventoryComponent.HOTBAR_STORAGE_BACKPACK);
                if (carried >= need) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }
}
