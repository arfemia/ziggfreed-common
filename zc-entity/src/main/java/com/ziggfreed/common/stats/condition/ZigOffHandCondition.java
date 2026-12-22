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
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.Internal;

/**
 * An entity condition about what the entity holds in its off hand: the active slot of its utility section (a player's
 * off-hand slot; a creature's off-hand item, a role's {@code OffHandItems} at its {@code DefaultOffHandSlot}), which
 * {@code ZigHolding} never reads (it reads the active hotbar slot). With {@code Empty} true, while nothing is there;
 * with {@code Empty} false, while something is; with {@code Items}, while the item there matches one of the listed
 * match keys, read exactly as {@code ZigHolding} reads its own ({@code ItemTag:Family=Shield}, any item tag, a name
 * pattern over the item's id and each {@code Parent}'s); with none written, while anything is there. Registered into
 * the engine's entity condition map as {@value #TYPE_NAME} (R700). Asked about a foe inside {@code ZigHitTarget} it
 * reads that foe's off hand ("a foe holding a shield").
 *
 * <pre>{@code
 * { "Id": "ZigOffHand", "Empty": true }
 * { "Id": "ZigOffHand", "Items": [ "ItemTag:Family=Shield" ] }
 * }</pre>
 */
@Internal
public final class ZigOffHandCondition extends Condition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigOffHand";

    @Nullable
    private Boolean empty;
    @Nullable
    private String[] items;

    /** {@link #items} as {@code ZigHolding}'s matcher, built on the first read (its per-item answers kept there). */
    @Nullable
    private volatile ZigHoldingCondition matcher;

    private static final class Holder {
        static final BuilderCodec<ZigOffHandCondition> CODEC = BuilderCodec.builder(
                        ZigOffHandCondition.class, ZigOffHandCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while what the entity holds in its off hand (its utility slot) is as written. "
                        + "While anything is there when nothing is written.")
                .append(new KeyedCodec<>("Empty", Codec.BOOLEAN, false), (c, v) -> c.empty = v, c -> c.empty)
                .documentation("True: only while the off hand is empty. False: only while something is in it. Either "
                        + "when unauthored.")
                .add()
                .append(new KeyedCodec<>("Items", Codec.STRING_ARRAY, false), (c, v) -> c.items = v, c -> c.items)
                .documentation("Only while the off-hand item matches one of these keys: the game's own item Family "
                        + "(ItemTag:Family=Shield), any item tag (ItemTag:<Tag>), or a name pattern over the item's id "
                        + "and each Parent's (Weapon_Shield_*). Any item when unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigOffHandCondition> codec() {
        return Holder.CODEC;
    }

    /**
     * Make the engine's entity conditions know this kind when nothing has registered it yet: a consumer's file read
     * before setup (a unit-test JVM, which never runs setup) still decodes. Idempotent.
     */
    public static void ensureKnown() {
        if (Condition.CODEC.getCodecFor(TYPE_NAME) == null) {
            Condition.CODEC.register(TYPE_NAME, ZigOffHandCondition.class, codec());
        }
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        try {
            InventoryComponent.Utility utility = componentAccessor.getComponent(ref,
                    InventoryComponent.Utility.getComponentType());
            ItemStack held = utility == null ? null : utility.getActiveItem();
            return holds(held == null || held.isEmpty() ? null : held.getItemId());
        } catch (Throwable t) {
            return false;
        }
    }

    /** Does an off hand holding {@code itemId} (null: nothing) meet the knobs? */
    boolean holds(@Nullable String itemId) {
        boolean nothing = itemId == null || itemId.isBlank();
        if (empty != null) {
            if (empty != nothing) {
                return false;
            }
            if (nothing) {
                return true;
            }
        }
        if (nothing) {
            return false;
        }
        return items == null || items.length == 0 || matcher().remembered(itemId);
    }

    @Nonnull
    private ZigHoldingCondition matcher() {
        ZigHoldingCondition built = matcher;
        if (built == null) {
            built = ZigHoldingCondition.holdingAny(items == null ? new String[0] : items);
            matcher = built;
        }
        return built;
    }
}
