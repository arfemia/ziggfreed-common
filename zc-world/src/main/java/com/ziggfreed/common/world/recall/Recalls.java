package com.ziggfreed.common.world.recall;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.entity.CombatState;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The one recall: a player sent back to where the game would respawn them (their bed, else the world's spawn, read
 * through the engine's own {@code Player.getRespawnPosition}, the path a death takes), or to a spot they marked
 * ({@link RecallMarksComponent}), through the engine's own {@code Teleport}. Refused, with the reason told to the
 * player in {@code ziggfreedcommon.recall.lang}, while they fight (zc-entity's {@code CombatState}) unless the step
 * allows it, and to a mark in another world or none at all. World thread; never throws.
 */
@Internal
public final class Recalls {

    /** How a recall went. */
    public enum Outcome {
        /** The player is on their way. */
        SENT,
        /** The mark is written. */
        MARKED,
        /** Refused: the player is fighting. */
        IN_COMBAT,
        /** Refused: no such mark. */
        NO_MARK,
        /** Refused: the mark lies in another world. */
        OTHER_WORLD,
        /** Nothing could be read (no player, no world, no record). */
        FAILED
    }

    private static final String PREFIX = "ziggfreedcommon.recall.";

    private Recalls() {
    }

    /** Send {@code player} to where the game would respawn them. */
    @Nonnull
    public static Outcome toRespawn(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> player,
            boolean inCombat) {
        try {
            World world = accessor.getExternalData().getWorld();
            if (!player.isValid() || world == null || accessor.getComponent(player, Player.getComponentType()) == null) {
                return Outcome.FAILED;
            }
            if (!inCombat && CombatState.inCombat(accessor, player)) {
                return told(accessor, player, Outcome.IN_COMBAT);
            }
            Player.getRespawnPosition(player, world.getName(), accessor).thenAcceptAsync(home -> {
                if (player.isValid() && home != null) {
                    player.getStore().addComponent(player, Teleport.getComponentType(), Teleport.createForPlayer(home));
                }
            }, world);
            return Outcome.SENT;
        } catch (Throwable t) {
            SafeLog.warn("[recall] a recall to the respawn point failed", t);
            return Outcome.FAILED;
        }
    }

    /** Mark where {@code player} stands as {@code markId}, over any older mark of that id. */
    @Nonnull
    public static Outcome mark(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> player,
            @Nonnull String markId) {
        try {
            RecallMarksComponent record = record(accessor, player);
            World world = accessor.getExternalData().getWorld();
            TransformComponent at = accessor.getComponent(player, TransformComponent.getComponentType());
            if (record == null || world == null || at == null || markId.isBlank()) {
                return Outcome.FAILED;
            }
            Vector3d p = at.getPosition();
            Rotation3f r = at.getRotation();
            record.put(markId, new RecallMarksComponent.Mark(world.getName(), p.x, p.y, p.z, r == null ? 0f : r.yaw()));
            return told(accessor, player, Outcome.MARKED);
        } catch (Throwable t) {
            SafeLog.warn("[recall] a recall mark could not be written", t);
            return Outcome.FAILED;
        }
    }

    /** Send {@code player} to their mark {@code markId}, in the world they stand in. */
    @Nonnull
    public static Outcome toMark(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> player,
            @Nonnull String markId, boolean inCombat) {
        try {
            RecallMarksComponent record = record(accessor, player);
            World world = accessor.getExternalData().getWorld();
            if (record == null || world == null) {
                return Outcome.FAILED;
            }
            RecallMarksComponent.Mark mark = record.mark(markId);
            if (mark == null) {
                return told(accessor, player, Outcome.NO_MARK);
            }
            if (mark.world() == null || !mark.world().equalsIgnoreCase(world.getName())) {
                return told(accessor, player, Outcome.OTHER_WORLD);
            }
            if (!inCombat && CombatState.inCombat(accessor, player)) {
                return told(accessor, player, Outcome.IN_COMBAT);
            }
            Transform there = new Transform(mark.x(), mark.y(), mark.z(), 0f, mark.yaw(), 0f);
            world.execute(() -> {
                if (player.isValid()) {
                    player.getStore().addComponent(player, Teleport.getComponentType(), Teleport.createForPlayer(there));
                }
            });
            return Outcome.SENT;
        } catch (Throwable t) {
            SafeLog.warn("[recall] a recall to a mark failed", t);
            return Outcome.FAILED;
        }
    }

    @Nullable
    private static RecallMarksComponent record(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> player) {
        ComponentType<EntityStore, RecallMarksComponent> type = RecallMarksComponent.getComponentType();
        return type == null || !player.isValid() ? null : accessor.getComponent(player, type);
    }

    /** Tell the player what a recall did or why it was refused; answer {@code outcome}. */
    @Nonnull
    private static Outcome told(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> player,
            @Nonnull Outcome outcome) {
        try {
            Store<EntityStore> store = player.getStore();
            PlayerRef ref = PlayerAccess.playerRef(store, player);
            if (ref != null) {
                ref.sendMessage(Msg.key(PREFIX + switch (outcome) {
                    case MARKED -> "marked";
                    case IN_COMBAT -> "refused.combat";
                    case NO_MARK -> "refused.no_mark";
                    case OTHER_WORLD -> "refused.other_world";
                    default -> "refused.failed";
                }));
            }
        } catch (Throwable t) {
            SafeLog.fine("[recall] the recall line could not be sent: " + t.getMessage());
        }
        return outcome;
    }
}
