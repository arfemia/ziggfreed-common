package com.ziggfreed.common.proc;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import javax.annotation.Nonnull;

import org.joml.Vector3d;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.cast.WorldTasks;
import com.ziggfreed.common.entity.CreatureOwners;
import com.ziggfreed.common.entity.CreatureTamers;
import com.ziggfreed.common.feedback.Notify;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BlockAsk;

/**
 * Claim by care: a tamed animal nobody owns becomes the player's who first cares for it where he may build. zc-entity's
 * record of tamers ({@code CreatureTamers}) knows only the animals tamed while the library ran, so a herd tamed before it
 * has no owner and is open to anyone. The first feeding, harvest (the game's shearing and milking) or breeding of such
 * an animal by a player, heard as the one counted {@link ZigAnimalCareEvent} (the game's own livestock through
 * {@link AnimalCares}, or a mod that keeps animals through {@link Procs#animalCare}), writes that player as its tamer
 * through {@code CreatureTamers.record}, the write a taming makes, so the animal reads as his everywhere an owner is asked.
 * A pet and a taming never claim (a taming writes its own record).
 *
 * <p>Only an animal that is in a tamed role ({@code Zig_Tamed}), carries no tamer record, readable or not, and that no
 * claim or mod source names an owner for (a companion a mod keeps, a summon; a mod's companion counts only through the
 * source that mod or a consumer registers, since the library knows no mod) is claimed, and only where the family's one
 * build check ({@link BlockAsk#ask}, {@link BlockAsk.Act#PLACE}, at the cell the animal stands in, as the player) lets
 * the player build: a herd in a claimed pen goes to the claim's holder the first time he tends it, on open ground to
 * whoever tends it first. A refused ask claims nothing and says nothing; a claim made tells the player once, in one line.
 *
 * <p>Cost: the event's own reads (the animal's role group, one component, the owner sources) and nothing more while the
 * animal is owned, which is every care of a herd after its first; no scan, no poll. The care fires inside a system's
 * tick, where the store cannot be written, so the claim itself is a world task right after: there the whole decision is
 * asked again before the one write, so two cares of one animal in one tick claim it once.
 */
final class CareClaims {

    /** The cares that claim: a feeding, a harvest (shearing, milking) and a breeding. */
    static final Set<AnimalCare> CLAIMING = EnumSet.of(AnimalCare.FEED, AnimalCare.HARVEST, AnimalCare.BREED);

    /** The line a player reads when his care made an animal his. */
    static final String CLAIMED_KEY = "ziggfreedcommon.proc.care.claimed";

    /** The notice's tag: a run of claims (a herd tended one after another) is one line, not one each. */
    private static final String CLAIMED_TAG = "ziggfreedcommon.care.claimed";

    private CareClaims() {
    }

    /**
     * Does a {@code care} claim the animal for the one who gave it? Pure: the care is one that claims, the animal is in a
     * tamed role, carries no tamer record, nobody else keeps it (a claim or a mod's source naming an owner), and the
     * player may build where it stands, asked last and only when the rest holds (it fires the claim probe).
     */
    static boolean claims(@Nonnull AnimalCare care, boolean tamed, boolean recorded, boolean kept,
            @Nonnull BooleanSupplier mayBuild) {
        return CLAIMING.contains(care) && tamed && !recorded && !kept && mayBuild.getAsBoolean();
    }

    /** A care heard (the event's own thread, inside the tick that heard it): a claim it may make is queued. */
    static void onCare(@Nonnull ZigAnimalCareEvent event) {
        try {
            AnimalCare care = event.care();
            Ref<EntityStore> holder = event.holder();
            Ref<EntityStore> animal = event.animal();
            if (!CLAIMING.contains(care) || !holder.isValid() || !animal.isValid()) {
                return;
            }
            Store<EntityStore> store = event.store();
            if (!open(store, animal, care)) {
                return;
            }
            PlayerRef player = PlayerAccess.playerRef(store, holder);
            UUID id = player == null ? null : player.getUuid();
            if (id == null) {
                return;
            }
            WorldTasks.later(animal, 0L, live -> settle(live, holder, animal, care, id));
        } catch (Throwable t) {
            SafeLog.fine("[creatures] a care's claim could not be weighed: " + t.getMessage());
        }
    }

    /** Is the animal one a care could claim, the build check left aside? Reads only. */
    private static boolean open(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> animal,
            @Nonnull AnimalCare care) {
        boolean recorded = CreatureTamers.hasRecord(accessor, animal);
        return claims(care, CreatureTamers.inTamedRole(accessor, animal), recorded,
                !recorded && CreatureOwners.ownerOf(accessor, animal) != null, () -> true);
    }

    /**
     * The claim, in a world task once the care's tick is done: the whole decision asked again of the live store (an
     * owner written since, another player's claim a moment before, wins), the build check asked last, then the one write.
     */
    private static void settle(@Nonnull Store<EntityStore> live, @Nonnull Ref<EntityStore> holder,
            @Nonnull Ref<EntityStore> animal, @Nonnull AnimalCare care, @Nonnull UUID player) {
        if (!holder.isValid() || holder.getStore() != live || !animal.isValid()) {
            return;
        }
        boolean recorded = CreatureTamers.hasRecord(live, animal);
        boolean kept = !recorded && CreatureOwners.ownerOf(live, animal) != null;
        if (!claims(care, CreatureTamers.inTamedRole(live, animal), recorded, kept,
                () -> mayBuildWhereItStands(live, holder, animal))) {
            return;
        }
        if (CreatureTamers.record(live, animal, player, System.currentTimeMillis())) {
            tell(live, holder);
        }
    }

    /**
     * May the player build in the cell the animal stands in? The family's one build check, as the player: the world's
     * own rule there (the Forgotten Temple's, a protected place's) and a claim mod's answer to the place event asked for
     * him there. False when the animal has no position.
     */
    private static boolean mayBuildWhereItStands(@Nonnull Store<EntityStore> live, @Nonnull Ref<EntityStore> holder,
            @Nonnull Ref<EntityStore> animal) {
        Vector3d at = Nearby.positionOf(live, animal);
        if (at == null) {
            return false;
        }
        World world = live.getExternalData().getWorld();
        return !BlockAsk.ask(world, holder, live, BlockAsk.Act.PLACE, null, (int) Math.floor(at.x),
                (int) Math.floor(at.y), (int) Math.floor(at.z), true).refuses();
    }

    /** The player's one line: the animal is his now. */
    private static void tell(@Nonnull Store<EntityStore> live, @Nonnull Ref<EntityStore> holder) {
        PlayerRef player = PlayerAccess.playerRef(live, holder);
        if (player != null) {
            Notify.send(player, Message.translation(CLAIMED_KEY), NotificationStyle.Success, CLAIMED_TAG);
        }
    }
}
