package com.ziggfreed.common.world.building;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;
import org.joml.Vector3ic;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.VariantRotation;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.world.PlaceProbe;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BuildPermission;
import com.ziggfreed.common.world.SectionBlockCursor;
import com.ziggfreed.common.world.gather.ThriftSystem;
import com.ziggfreed.common.world.temp.TempBlocks;

/**
 * The building rules' one listener on a player's placement ({@link BuildRuleAsset}): asked on the native place event
 * once thrift has run, for a placement the world lets the player make ({@link BuildPermission}). In the event it turns
 * the block ({@code Turn}, and the rotation a laid block asks for); once the engine has really put the block down (a
 * world task reads the cell, since an uncancelled event does not prove it), the block crumbles later ({@code Crumble})
 * and shows the player's mark ({@code Mark}), and a placement of the player's own (never one a rule laid, which
 * {@link BagPlacements#current()} tells apart) lays its shape ({@code Shape}) and its mirrored copies ({@code Mirror})
 * from the bag, a walk stopping at its first refused cell so a claim mod speaks once.
 */
public final class BuildPlaceSystem extends EntityEventSystem<EntityStore, PlaceBlockEvent> {

    private static final Set<Dependency<EntityStore>> DEPENDENCIES =
            Set.of(new SystemDependency<>(Order.AFTER, ThriftSystem.class));

    public BuildPlaceSystem() {
        super(PlaceBlockEvent.class);
    }

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return Player.getComponentType();
    }

    @Nonnull
    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return DEPENDENCIES;
    }

    /** What a placement does once it has landed. */
    private record Plan(@Nonnull Vector3i origin, @Nonnull String itemId, int typeIndex, long crumbleMs,
            @Nullable String particle, @Nonnull List<Vector3i> shape, @Nonnull List<Vector3i> mirrored,
            double mirrorThrift, @Nonnull RotationTuple rotation) {

        boolean empty() {
            return crumbleMs <= 0L && particle == null && shape.isEmpty() && mirrored.isEmpty();
        }
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull PlaceBlockEvent event) {
        if (PlaceProbe.active()) {
            // A probe asks a claim mod a question and places nothing: no mark, no count, no payment.
            return;
        }
        try {
            if (event.isCancelled()) {
                return;
            }
            BagPlacements.Context laid = BagPlacements.current();
            if (laid != null && laid.rotation() != null) {
                event.setRotation(laid.rotation());
            }
            Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
            PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
            ItemStack item = event.getItemInHand();
            Vector3i pos = event.getTargetBlock();
            World world = store.getExternalData().getWorld();
            if (player == null || item == null || item.isEmpty() || pos == null || world == null) {
                return;
            }
            String itemId = item.getItemId();
            String blockKey = item.getBlockKey();
            int typeIndex = blockKey == null ? Integer.MIN_VALUE : BlockType.getAssetMap().getIndex(blockKey);
            if (itemId == null || typeIndex == Integer.MIN_VALUE
                    || !BuildPermission.allowsPlacement(world, BagPlacements.gameModeOf(store, ref), pos.x, pos.y,
                            pos.z)) {
                return;
            }
            FactorContext context = BuildRules.context(store, ref, item, itemId);
            List<BuildRuleAsset> rules = BuildRules.holding(context);
            if (rules.isEmpty()) {
                return;
            }
            boolean own = laid == null;
            boolean crouched = crouching(store, ref);
            if (own) {
                turn(event, rules, context, store, ref, pos, typeIndex, crouched);
            }
            double seconds = BuildRules.number(BuildRules.leaf(rules, BuildRuleAsset::crumble,
                    BuildRuleAsset.Crumble::seconds, BuildRuleAsset.Crumble::blocks, false, itemId), context, 0.0);
            String particle = BuildRules.leaf(rules, BuildRuleAsset::mark, BuildRuleAsset.Mark::particle,
                    BuildRuleAsset.Mark::blocks, true, itemId);
            List<Vector3i> shape = own ? shapeCells(rules, context, store, ref, pos, itemId) : List.of();
            List<Vector3i> mirrored = List.of();
            double mirrorThrift = 1.0;
            if (own && BuildRules.has(rules, BuildRuleAsset::mirror, null, true, itemId)) {
                int reach = (int) Math.floor(BuildRules.number(BuildRules.leaf(rules, BuildRuleAsset::mirror,
                        BuildRuleAsset.Mirror::reach, null, true, itemId), context, 0.0));
                int lines = (int) Math.floor(BuildRules.number(BuildRules.leaf(rules, BuildRuleAsset::mirror,
                        BuildRuleAsset.Mirror::lines, null, true, itemId), context, 1.0));
                mirrorThrift = Math.max(0.0, BuildRules.number(BuildRules.leaf(rules, BuildRuleAsset::mirror,
                        BuildRuleAsset.Mirror::thriftScale, null, true, itemId), context, 1.0));
                boolean point = BuildRules.number(BuildRules.leaf(rules, BuildRuleAsset::mirror,
                        BuildRuleAsset.Mirror::point, null, true, itemId), context, 0.0) >= 1.0;
                List<SquareState.Line> held = point ? List.of()
                        : SquareState.lines(player.getUuid(), player.getWorldUuid(), lines);
                Vector3i centre = point ? SquareState.point(player.getUuid(), player.getWorldUuid()) : null;
                if ((!held.isEmpty() || centre != null) && reach > 0) {
                    List<Vector3i> out = new ArrayList<>();
                    List<Vector3i> sources = new ArrayList<>(shape.size() + 1);
                    sources.add(new Vector3i(pos));
                    sources.addAll(shape);
                    for (Vector3i source : sources) {
                        List<Vector3i> copies = centre != null ? SquareState.pointMirrored(source, centre, reach)
                                : SquareState.mirrored(source, held, reach);
                        for (Vector3i copy : copies) {
                            if (!sources.contains(copy) && !out.contains(copy)) {
                                out.add(copy);
                            }
                        }
                    }
                    mirrored = out;
                }
            }
            Plan plan = new Plan(new Vector3i(pos), itemId, typeIndex, (long) Math.max(0.0, seconds * 1000.0),
                    particle, shape, mirrored, mirrorThrift, event.getRotation());
            if (plan.empty()) {
                return;
            }
            UUID playerId = player.getUuid();
            world.execute(() -> after(world, ref, playerId, plan));
        } catch (Throwable t) {
            SafeLog.fine("[build] a placement's building rules could not be read: " + t.getMessage());
        }
    }

    /** Once the engine has run the placement: only if the block really landed, the plan. World thread. */
    private static void after(@Nonnull World world, @Nonnull Ref<EntityStore> ref, @Nonnull UUID playerId,
            @Nonnull Plan plan) {
        try {
            Vector3i at = plan.origin();
            if (!ref.isValid() || SectionBlockCursor.of(world).blockId(at.x, at.y, at.z) != plan.typeIndex()) {
                return;
            }
            if (plan.crumbleMs() > 0L) {
                TempBlocks.adopt(world, playerId, at.x, at.y, at.z, plan.crumbleMs());
            }
            Store<EntityStore> store = world.getEntityStore().getStore();
            if (plan.particle() != null && !plan.particle().isBlank()) {
                ParticleUtil.spawnParticleEffect(plan.particle(), new Vector3d(at.x + 0.5, at.y + 0.5, at.z + 0.5),
                        store);
            }
            lay(world, ref, store, plan.shape(), plan.itemId(), new BagPlacements.Context(1.0, plan.rotation()));
            lay(world, ref, store, plan.mirrored(), plan.itemId(),
                    new BagPlacements.Context(plan.mirrorThrift(), plan.rotation()));
        } catch (Throwable t) {
            SafeLog.warn("[build] a placement's building rules could not run: " + t.getMessage());
        }
    }

    /** Lay {@code cells} from the bag in order, stopping at the first refusal (a cell merely taken is skipped). */
    static void lay(@Nonnull World world, @Nonnull Ref<EntityStore> ref, @Nonnull ComponentAccessor<EntityStore> store,
            @Nonnull List<Vector3i> cells, @Nonnull String itemId, @Nonnull BagPlacements.Context context) {
        for (Vector3i cell : cells) {
            BagPlacements.Outcome outcome = BagPlacements.place(world, ref, store, cell.x, cell.y, cell.z, itemId,
                    context);
            if (outcome.stopsWalk()) {
                return;
            }
        }
    }

    /** The first shape the player holds that this placement starts, laid out; empty when none does. */
    @Nonnull
    private static List<Vector3i> shapeCells(@Nonnull List<BuildRuleAsset> rules, @Nonnull FactorContext context,
            @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull Vector3i pos,
            @Nonnull String itemId) {
        for (BuildRuleAsset rule : rules) {
            BuildRuleAsset.Shape shape = rule.shape();
            BuildRuleAsset.Walk walk = shape == null ? null : shape.walk();
            if (walk == null || !BuildRules.takes(shape.blocks(), itemId, true)
                    || !BuildRules.allHold(shape.holder(), store, ref)) {
                continue;
            }
            int size = (int) Math.floor(BuildRules.number(shape.size(), context, 1.0));
            int width = (int) Math.floor(BuildRules.number(shape.width(), context, 3.0));
            Vector3d feet = position(store, ref);
            Vector3i facing = feet == null ? new Vector3i(0, 0, 1) : ShapeCells.facing(feet.x, feet.z, pos.x, pos.z);
            boolean down = feet != null && pos.y < Math.floor(feet.y);
            return ShapeCells.cells(walk, pos, facing, down, size, width);
        }
        return List.of();
    }

    /**
     * Turn the block in the event: its front toward the player ({@code FaceThePlacer}) and a crouched placement a
     * further {@code CrouchDegrees}, for a block that turns on its yaw.
     */
    private static void turn(@Nonnull PlaceBlockEvent event, @Nonnull List<BuildRuleAsset> rules,
            @Nonnull FactorContext context, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull Vector3i pos, int typeIndex, boolean crouched) {
        String itemId = event.getItemInHand() == null ? null : event.getItemInHand().getItemId();
        if (!BuildRules.has(rules, BuildRuleAsset::turn, BuildRuleAsset.Turn::blocks, false, itemId)) {
            return;
        }
        BlockType type = BlockType.getAssetMap().getAsset(typeIndex);
        VariantRotation variants = type == null ? null : type.getVariantRotation();
        if (variants != VariantRotation.NESW && variants != VariantRotation.UpDownNESW) {
            return;
        }
        RotationTuple now = event.getRotation();
        Rotation yaw = now == null ? Rotation.None : now.yaw();
        Boolean face = BuildRules.leaf(rules, BuildRuleAsset::turn, BuildRuleAsset.Turn::faceThePlacer,
                BuildRuleAsset.Turn::blocks, false, itemId);
        Vector3d feet = position(store, ref);
        if (Boolean.TRUE.equals(face) && feet != null) {
            yaw = facingPlayer(feet, pos, yaw);
        }
        if (crouched) {
            double degrees = BuildRules.number(BuildRules.leaf(rules, BuildRuleAsset::turn,
                    BuildRuleAsset.Turn::crouchDegrees, BuildRuleAsset.Turn::blocks, false, itemId), context, 0.0);
            if (degrees != 0.0) {
                yaw = yaw.add(Rotation.closestOfDegrees((float) degrees));
            }
        }
        event.setRotation(RotationTuple.of(yaw, now == null ? Rotation.None : now.pitch(),
                now == null ? Rotation.None : now.roll()));
    }

    /** The quarter turn whose front points from the block toward the player, else {@code fallback}. */
    @Nonnull
    static Rotation facingPlayer(@Nonnull Vector3d feet, @Nonnull Vector3i pos, @Nonnull Rotation fallback) {
        Vector3i toward = ShapeCells.facing(pos.x + 0.5, pos.z + 0.5, (int) Math.floor(feet.x),
                (int) Math.floor(feet.z));
        for (Rotation rotation : Rotation.NORMAL) {
            Vector3ic front = rotation.getAxisDirection();
            if (front.x() == toward.x && front.z() == toward.z) {
                return rotation;
            }
        }
        return fallback;
    }

    @Nullable
    static Vector3d position(@Nonnull ComponentAccessor<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        try {
            TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
            return transform == null ? null : transform.getPosition();
        } catch (Throwable t) {
            return null;
        }
    }

    static boolean crouching(@Nonnull ComponentAccessor<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        try {
            MovementStatesComponent states = store.getComponent(ref, MovementStatesComponent.getComponentType());
            MovementStates now = states == null ? null : states.getMovementStates();
            return now != null && now.crouching;
        } catch (Throwable t) {
            return false;
        }
    }
}
