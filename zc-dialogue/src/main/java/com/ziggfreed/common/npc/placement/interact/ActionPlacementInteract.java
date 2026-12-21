package com.ziggfreed.common.npc.placement.interact;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.asset.builder.BuilderSupport;
import com.hypixel.hytale.server.npc.corecomponents.ActionBase;
import com.hypixel.hytale.server.npc.instructions.ExecutionSupport;
import com.hypixel.hytale.server.npc.sensorinfo.InfoProvider;
import com.ziggfreed.common.npc.NpcDestinations;
import com.ziggfreed.common.npc.NpcIdentities;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementAsset;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementConfig;
import com.ziggfreed.common.npc.placement.runtime.PlacedNpcComponent;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.ui.route.DestinationContext;
import com.ziggfreed.common.ui.route.Destinations;
import com.ziggfreed.common.util.SafeLog;

/**
 * The ONE press-F action a placed NPC needs, whatever it is for.
 *
 * <p>Registered as {@code "ZigPlacementInteract"} and referenced from a base role's
 * {@code InteractionInstruction}, it reads the NPC's own {@link PlacedNpcComponent}, resolves the
 * placement behind it, and opens whatever that placement's {@code Interact} says - a conversation,
 * or any destination a mod on this server registered. A placement authoring neither opens that
 * character's quest list.
 *
 * <p><b>An NPC nothing placed still works.</b> The stamp is attached only by the placement sweep, so
 * an NPC spawned by a command ({@code /npc spawn <role>}), an egg, a prefab or another mod carries
 * none. The ROLE therefore authors its own {@code Dialogue} or {@code Open} (see
 * {@link BuilderActionPlacementInteract}), used when there is no placement to read, and a role
 * authoring neither opens that character's quest list, so a press-F never renders a prompt and then
 * opens nothing. The role's answer is a FALLBACK, never an override: a placement standing this NPC
 * still decides, so one shared role can be re-pointed per standing.
 *
 * <p><b>Why one action instead of one per behaviour.</b> A role cannot carry PER-PLACEMENT data, so
 * an action that could only be told a destination in the role file would need one role per
 * placement. Reading the identity off the ENTITY is what lets one base role serve every placement on
 * the server, and a mod gets press-F behaviour by registering a destination rather than by shipping
 * a role and an action class. The role-level fields add a default for the case where there is no
 * placement to read; they do not make the role the authority.
 *
 * <p><b>The identity always travels with the open.</b> Whatever the destination turns out to be, it
 * is told which character the player is standing at: without that a {@code MarkTalked} beat has
 * nobody to credit, {@code @self} substitutes nothing, and every quest-aware condition asks about a
 * character with no name and is answered no. The placement knows exactly who stands here, so it says
 * so, and pressing F behaves identically to opening the same destination from anywhere else.
 *
 * <p>Every step is guarded: an unreadable authored destination or a handler that throws each degrade
 * to doing less, never to an exception inside the interaction.
 */
public class ActionPlacementInteract extends ActionBase {

    /** The conversation this ROLE opens when no placement stamp says otherwise, or null. */
    @Nullable
    private final String roleDialogue;

    /** The destination this ROLE opens, as authored JSON, decoded on first use. */
    @Nullable
    private final JsonElement roleOpen;

    /** The decoded {@link #roleOpen}, resolved once and then reused. */
    @Nullable
    private volatile Destination roleOpenDecoded;

    /** Whether {@link #roleOpen} has been through a decode attempt, successful or not. */
    private volatile boolean roleOpenResolved;

    public ActionPlacementInteract(@Nonnull BuilderActionPlacementInteract builder, @Nonnull BuilderSupport support) {
        super(builder);
        this.roleDialogue = trimToNull(builder.getDialogue(support));
        this.roleOpen = builder.getOpen();
    }

    @Override
    public boolean canExecute(@Nonnull Ref<EntityStore> ref, @Nonnull ExecutionSupport executionSupport,
            @Nullable InfoProvider sensorInfo, double dt, @Nonnull Store<EntityStore> store) {
        return super.canExecute(ref, executionSupport, sensorInfo, dt, store)
                && executionSupport.getStateSupport().getInteractionIterationTarget() != null;
    }

    @Override
    public boolean execute(@Nonnull Ref<EntityStore> ref, @Nonnull ExecutionSupport executionSupport, @Nullable InfoProvider sensorInfo,
            double dt, @Nonnull Store<EntityStore> store) {
        super.execute(ref, executionSupport, sensorInfo, dt, store);

        Ref<EntityStore> playerReference = executionSupport.getStateSupport().getInteractionIterationTarget();
        if (playerReference == null) {
            return false;
        }

        String placementId = placementIdOf(ref, store);
        NpcPlacementAsset placement = placementId == null
                ? null
                : NpcPlacementConfig.getInstance().resolve(placementId);

        Destination destination = destinationFor(placement);
        if (destination == null) {
            SafeLog.fine("[placement] press-F on an NPC whose placement switches press-F off - nothing to open");
            return false;
        }

        DestinationContext ctx = contextOf(ref, playerReference, store, placementId);
        if (ctx == null) {
            return false;
        }
        return Destinations.open(destination, ctx);
    }

    /**
     * WHAT to open, in the one order that keeps a placement authoritative: the placement standing
     * this NPC (its {@code Interact}, an owner's override included), else the ROLE's
     * {@code Dialogue}, else the role's {@code Open}, else the character's quest list.
     *
     * <p>The role's answer is a FALLBACK rather than an override so a placement can always re-point
     * one standing of a shared role, and a placed NPC resolves exactly as its placement says, whatever
     * its role authors. Only a placement can switch press-F off ({@code Interact.Enabled} false);
     * every other path ends at the quest list, {@link #orQuestList}.
     */
    @Nullable
    private Destination destinationFor(@Nullable NpcPlacementAsset placement) {
        if (placement != null) {
            return destinationOf(placement);
        }
        return orQuestList(roleDestination());
    }

    /**
     * The role's own authored destination: its {@code Dialogue} when that names a conversation, else
     * its {@code Open}, else null.
     *
     * <p>{@code Dialogue} comes first because it is the one a template can bind per character: it is
     * computable, so a template's {@code Dialogue} parameter left blank by a variant falls through to
     * whatever {@code Open} the template authors literally, while a variant naming a conversation
     * opens it. {@code Open} cannot be bound, so it can only ever be the shared answer.
     */
    @Nullable
    private Destination roleDestination() {
        if (roleDialogue != null) {
            return NpcDestinations.Dialogue.of(roleDialogue);
        }
        return decodedRoleOpen();
    }

    /**
     * {@code authored}, or the character's quest list when nothing was authored: the last rung of
     * both the placement's ladder and the role's, kept in one place.
     */
    @Nonnull
    private static Destination orQuestList(@Nullable Destination authored) {
        return authored != null ? authored : NpcDestinations.Quests.of(null);
    }

    /**
     * {@link #roleOpen} decoded, once. Deferred to first press-F because decoding a destination marks
     * the process-wide vocabulary as read, and a role asset is read at boot while a mod registering
     * its screens is still coming up.
     */
    @Nullable
    private Destination decodedRoleOpen() {
        if (roleOpenResolved) {
            return roleOpenDecoded;
        }
        Destination decoded = null;
        if (roleOpen != null && !roleOpen.isJsonNull()) {
            try {
                decoded = Destination.CODEC.decodeJson(
                        RawJsonReader.fromJsonString(roleOpen.toString()), new ExtraInfo());
            } catch (Throwable t) {
                SafeLog.warn("[placement] a role's press-F Open could not be read, so it opens"
                        + " nothing: " + t.getMessage());
            }
        }
        roleOpenDecoded = decoded;
        roleOpenResolved = true;
        return decoded;
    }

    /** {@code value} without surrounding blanks, or null when there was nothing but blanks. */
    @Nullable
    private static String trimToNull(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * WHAT this placement opens: its authored destination, or - when it authors no {@code Interact}
     * at all - the character's quest list, which is what a placed NPC with nothing else to say is
     * for; nothing when its {@code Interact.Enabled} is false, a character that is only scenery. A placement
     * listing {@code Seasons} opens what the entry in effect says ({@link NpcPlacementAsset#inEffect()}), so a
     * character speaks the season's lines.
     */
    @Nullable
    private static Destination destinationOf(@Nonnull NpcPlacementAsset placement) {
        NpcPlacementAsset.Interact interact = placement.inEffect().getInteract();
        if (interact != null && !interact.isEnabled()) {
            return null;
        }
        return orQuestList(interact == null ? null : interact.destination());
    }

    /**
     * The moment as a destination handler sees it: the player's live handles, plus WHO is standing
     * here and WHERE, so nothing downstream has to resolve an identity of its own. Null when the
     * interacting entity turns out not to be a player.
     *
     * <p>With no placement to read the character off, the identity comes from
     * {@link NpcIdentities#npcIdOfEntity}, which walks an identity overlay on the role, an overlay on
     * a group it belongs to, and finally the role id itself - including through a chain of native
     * {@code Variant}s. That is what keeps a {@code MarkTalked} beat crediting somebody and
     * {@code @self} substituting a name for an NPC nothing placed.
     */
    @Nullable
    private DestinationContext contextOf(@Nonnull Ref<EntityStore> npcRef,
            @Nonnull Ref<EntityStore> playerReference, @Nonnull Store<EntityStore> store,
            @Nullable String placementId) {
        try {
            PlayerRef playerRef = store.getComponent(playerReference, PlayerRef.getComponentType());
            Player player = store.getComponent(playerReference, Player.getComponentType());
            if (playerRef == null || player == null) {
                return null;
            }
            String npcId = placementId != null
                    ? NpcIdentities.npcIdOfPlacement(placementId)
                    : NpcIdentities.npcIdOfEntity(store, npcRef);
            return DestinationContext.of(store, playerReference, player)
                    .withNpc(npcRef, npcId, placementId);
        } catch (Throwable t) {
            SafeLog.warn("[placement] could not read the interacting player: " + t.getMessage());
            return null;
        }
    }

    /** The placement id stamped on this NPC, or {@code null} when it carries no stamp. */
    @Nullable
    private static String placementIdOf(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        try {
            var type = PlacedNpcComponent.getComponentType();
            if (type == null) {
                return null;
            }
            PlacedNpcComponent component = store.getComponent(ref, type);
            if (component == null || component.placementId == null || component.placementId.isBlank()) {
                return null;
            }
            return component.placementId;
        } catch (Throwable t) {
            SafeLog.fine("[placement] could not read the placement stamp: " + t.getMessage());
            return null;
        }
    }
}
