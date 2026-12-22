package com.ziggfreed.common.world.building;

import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.interaction.type.InteractionCtx;
import com.ziggfreed.common.interaction.type.InteractionOutcome;
import com.ziggfreed.common.util.Internal;

/**
 * A builder's square's presses, on a block:
 *
 * <pre>{@code
 * "Interactions": { "Primary": { "Interactions": [ { "Type": "ZigSquare" } ] },
 *                   "Secondary": { "Interactions": [ { "Type": "ZigSquare" } ] } }
 * }</pre>
 *
 * <ul>
 * <li>Use (Secondary): sets the next of the square's two marks; the second shows the distance between them while a
 * building rule's {@code Measure} holds for the player (and the blocks between, with its {@code Count}). Crouched, it
 * sets or clears a mirror line through the block while a {@code Mirror} rule holds (the first along the way the player
 * faces, a second square to it while the rule allows two).</li>
 * <li>Strike (Primary): saves the player's own placed blocks between the marks on the square while a
 * {@code Blueprint} rule holds (each side at most its {@code MaxSide}). Crouched, it raises the saved build on top of
 * the block, turned the way the player faces, a course every {@code CourseSeconds}.</li>
 * </ul>
 *
 * <p>A press on no block does nothing. What the player may do is the building rules' answer ({@link BuildRules}), and
 * every press says what happened in a line, so a player who has not learned a use is told so at the tool. Always
 * resolves Finished; server only.
 */
@Internal
public final class ZigSquareInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigSquare";

    private static final String LANG = "ziggfreedcommon.build.";

    /** Lazy holder: an eager codec would class-init {@code Interaction}, which throws outside a live server. */
    private static final class Holder {
        static final BuilderCodec<ZigSquareInteraction> CODEC = BuilderCodec.builder(
                        ZigSquareInteraction.class, ZigSquareInteraction::new, SimpleInstantInteraction.CODEC)
                .documentation("A builder's square's press on a block. Use sets a mark (the second measures), "
                        + "crouched it sets or clears a mirror line; Strike saves a blueprint between the marks, "
                        + "crouched it raises the saved one. What a player may do is read from the building rules.")
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigSquareInteraction> getCODEC() {
        return Holder.CODEC;
    }

    @Override
    protected void simulateFirstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        // Server tick only.
    }

    @Override
    protected void firstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        InteractionOutcome.guard(ctx, TYPE_NAME, () -> {
            CommandBuffer<EntityStore> buffer = InteractionCtx.buffer(ctx);
            Ref<EntityStore> ref = ctx.getEntity();
            BlockPosition target = ctx.getTargetBlock();
            if (buffer == null || ref == null || !ref.isValid() || target == null) {
                return true;
            }
            World world = buffer.getExternalData().getWorld();
            PlayerRef player = buffer.getComponent(ref, PlayerRef.getComponentType());
            if (world == null || player == null) {
                return true;
            }
            Store<EntityStore> store = world.getEntityStore().getStore();
            Vector3i at = new Vector3i(target.x, target.y, target.z);
            boolean crouched = BuildPlaceSystem.crouching(buffer, ref);
            FactorContext context = BuildRules.context(store, ref, ctx.getHeldItem(), null);
            List<BuildRuleAsset> rules = BuildRules.holding(context);
            int facing = facingIndex(InteractionCtx.lookDirection(ctx, ref));
            if (interactionType == InteractionType.Primary) {
                if (crouched) {
                    raise(world, player, rules, context, ctx.getHeldItem(), at, facing);
                } else {
                    save(world, player, rules, context, buffer, ref, at, facing);
                }
            } else if (crouched) {
                mirrorLine(player, rules, context, at, facing);
            } else {
                mark(player, rules, context, at);
            }
            return true;
        });
    }

    private static void mark(@Nonnull PlayerRef player, @Nonnull List<BuildRuleAsset> rules,
            @Nonnull FactorContext context, @Nonnull Vector3i at) {
        int which = SquareState.mark(player.getUuid(), player.getWorldUuid(), at);
        if (which == 1) {
            player.sendMessage(Msg.key(LANG + "square.mark.first"));
            return;
        }
        player.sendMessage(Msg.key(LANG + "square.mark.second"));
        if (!BuildRules.has(rules, BuildRuleAsset::measure, null, true, null)) {
            return;
        }
        SquareState.Mark[] marks = SquareState.marks(player.getUuid(), player.getWorldUuid());
        if (marks == null) {
            return;
        }
        Vector3i a = marks[0].at();
        Vector3i b = marks[1].at();
        long dx = Math.abs(a.x - b.x) + 1L;
        long dy = Math.abs(a.y - b.y) + 1L;
        long dz = Math.abs(a.z - b.z) + 1L;
        double apart = Math.round(Math.sqrt(Math.pow(a.x - b.x, 2) + Math.pow(a.y - b.y, 2)
                + Math.pow(a.z - b.z, 2)) * 10.0) / 10.0;
        player.sendMessage(Msg.key(LANG + "square.measure", apart, dx, dy, dz));
        Boolean count = BuildRules.leaf(rules, BuildRuleAsset::measure, BuildRuleAsset.Measure::count, null, true,
                null);
        if (Boolean.TRUE.equals(count)) {
            player.sendMessage(Msg.key(LANG + "square.measure.count", dx * dy * dz));
        }
    }

    private static void mirrorLine(@Nonnull PlayerRef player, @Nonnull List<BuildRuleAsset> rules,
            @Nonnull FactorContext context, @Nonnull Vector3i at, int facing) {
        if (!BuildRules.has(rules, BuildRuleAsset::mirror, null, true, null)) {
            player.sendMessage(Msg.key(LANG + "square.mirror.unknown"));
            return;
        }
        if (BuildRules.number(BuildRules.leaf(rules, BuildRuleAsset::mirror, BuildRuleAsset.Mirror::point, null, true,
                null), context, 0.0) >= 1.0) {
            boolean set = SquareState.togglePoint(player.getUuid(), player.getWorldUuid(), at);
            player.sendMessage(Msg.key(LANG + (set ? "square.mirror.point" : "square.mirror.point_cleared")));
            return;
        }
        int max = (int) Math.floor(BuildRules.number(BuildRules.leaf(rules, BuildRuleAsset::mirror,
                BuildRuleAsset.Mirror::lines, null, true, null), context, 1.0));
        int before = SquareState.lines(player.getUuid(), player.getWorldUuid(), 2).size();
        List<SquareState.Line> now = SquareState.toggleLine(player.getUuid(), player.getWorldUuid(), at,
                facing == 1 || facing == 3, max);
        String key = now.size() < before ? "square.mirror.cleared"
                : now.size() >= 2 ? "square.mirror.second" : "square.mirror.set";
        player.sendMessage(Msg.key(LANG + key));
    }

    private static void save(@Nonnull World world, @Nonnull PlayerRef player, @Nonnull List<BuildRuleAsset> rules,
            @Nonnull FactorContext context, @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull Ref<EntityStore> ref,
            @Nonnull Vector3i at, int facing) {
        if (!BuildRules.has(rules, BuildRuleAsset::blueprint, null, true, null)) {
            player.sendMessage(Msg.key(LANG + "blueprint.unknown"));
            return;
        }
        SquareState.Mark[] marks = SquareState.marks(player.getUuid(), player.getWorldUuid());
        if (marks == null) {
            player.sendMessage(Msg.key(LANG + "blueprint.marks"));
            return;
        }
        int maxSide = (int) Math.floor(BuildRules.number(BuildRules.leaf(rules, BuildRuleAsset::blueprint,
                BuildRuleAsset.Blueprint::maxSide, null, true, null), context, 8.0));
        Blueprints.Build build = Blueprints.collect(world, player.getUuid(), marks[0].at(), marks[1].at(), maxSide,
                facing);
        if (build == null) {
            player.sendMessage(Msg.key(LANG + "blueprint.too_big", (long) maxSide));
            return;
        }
        if (build.cells().isEmpty()) {
            player.sendMessage(Msg.key(LANG + "blueprint.empty"));
            return;
        }
        if (!writeOnHeld(buffer, ref, build)) {
            return;
        }
        player.sendMessage(Msg.key(LANG + "blueprint.saved", (long) build.cells().size()));
    }

    private static void raise(@Nonnull World world, @Nonnull PlayerRef player, @Nonnull List<BuildRuleAsset> rules,
            @Nonnull FactorContext context, @Nullable ItemStack held, @Nonnull Vector3i at, int facing) {
        if (!BuildRules.has(rules, BuildRuleAsset::blueprint, null, true, null)) {
            player.sendMessage(Msg.key(LANG + "blueprint.unknown"));
            return;
        }
        Blueprints.Build build = Blueprints.read(held);
        if (build == null || build.cells().isEmpty()) {
            player.sendMessage(Msg.key(LANG + "blueprint.none"));
            return;
        }
        double seconds = BuildRules.number(BuildRules.leaf(rules, BuildRuleAsset::blueprint,
                BuildRuleAsset.Blueprint::courseSeconds, null, true, null), context, 1.0);
        player.sendMessage(Msg.key(LANG + "blueprint.raising", (long) build.cells().size()));
        UUID id = player.getUuid();
        Vector3i anchor = new Vector3i(at.x, at.y + 1, at.z);
        world.execute(() -> Blueprints.raise(world, id, build, anchor, facing, (long) (Math.max(0.0, seconds) * 1000)));
    }

    /** Write {@code build} on the held square (the active hotbar slot). */
    private static boolean writeOnHeld(@Nonnull CommandBuffer<EntityStore> buffer, @Nonnull Ref<EntityStore> ref,
            @Nonnull Blueprints.Build build) {
        InventoryComponent.Hotbar hotbar = buffer.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (hotbar == null || hotbar.getInventory() == null) {
            return false;
        }
        byte slot = hotbar.getActiveSlot();
        ItemStack held = slot < 0 ? null : hotbar.getInventory().getItemStack(slot);
        if (held == null || held.isEmpty()) {
            return false;
        }
        hotbar.getInventory().setItemStackForSlot(slot, held.withMetadata(Blueprints.KEY, Blueprints.write(build)));
        return true;
    }

    /** The way a look faces, level: 0 +Z, 1 +X, 2 -Z, 3 -X; +Z when it cannot be read. */
    public static int facingIndex(@Nullable Vector3d look) {
        if (look == null) {
            return 0;
        }
        if (Math.abs(look.x) > Math.abs(look.z)) {
            return look.x > 0 ? 1 : 3;
        }
        return look.z >= 0 ? 0 : 2;
    }
}
