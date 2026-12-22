package com.ziggfreed.common.cast;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3f;

import com.hypixel.hytale.builtin.beam.AttachedBeam;
import com.hypixel.hytale.builtin.beam.BeamComponent;
import com.hypixel.hytale.builtin.beam.BeamPlugin;
import com.hypixel.hytale.builtin.beam.asset.Beam;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.ChunkSections;

/**
 * Draws a straight line between two points for a moment, then takes it away: the visible path of an
 * instant ray, a jump between two targets, a strike from above. The line is one of the game's own
 * {@code Beam} assets (its texture is its look), owned by a model-less entity the engine despawns by
 * itself and never saves.
 *
 * <p>One end is a fixed point. The other is a fixed point ({@link #draw}), an entity the line runs to
 * ({@link #drawTo}) or the hand of the player it leaves ({@link #drawFrom}), followed while it lasts.
 *
 * <p>Call it on the world thread, inside a system tick too: the entity is added through the world's own
 * task queue, never in the middle of a tick. Purely visual and fully guarded: nothing here throws, and
 * a line that cannot be drawn answers {@code false}. The game's Beam module is an optional dependency,
 * so on a server that turned it off every call draws nothing and the log says so once.
 *
 * <p>A line never loads a chunk: when the point its entity belongs at is not in a loaded, ticking section, the
 * line is cut back to the nearest point on it that is.
 */
public final class DrawnLines {

    /** The answer of the engine's indexed asset maps for an id they do not hold. */
    private static final int UNKNOWN_BEAM = Integer.MIN_VALUE;

    /** Shorter than this there is nothing to see, and the client has no direction to draw along. */
    private static final double MIN_LENGTH = 0.05;

    /** The player model's right hand, where the game's own hookshot and chain hook beams end. */
    static final String HAND_NODE = "R-Attachment";

    /** How much of its width a line has at the hand, which sits close to a first-person camera. */
    private static final float HAND_WIDTH_SHARE = 0.25f;

    /**
     * About how far the hand is from the eye (0.92 blocks on the player model at rest, eye height 1.6): a line
     * ending nearer than that would run back past the hand.
     */
    private static final double HAND_FROM_EYE = 1.0;

    /**
     * How many times its width away a player's line has to end. A beam looks a little over twice its width across on
     * a client, so at this distance its end takes up about a third of a right angle of the view, and nearer it
     * starts to cover the screen. The usual 0.4 wide line needs 1.5 blocks.
     */
    private static final double LEAST_LENGTH_PER_WIDTH = 3.75;

    private static final AtomicBoolean MODULE_OFF_SAID = new AtomicBoolean();

    private DrawnLines() {}

    /**
     * Draws a line between two fixed points.
     *
     * @param beamId  the game {@code Beam} asset to draw with; null or blank draws nothing
     * @param width   how wide the line is, in the engine's beam scale; zero or less draws nothing
     * @param seconds how long the line stays; zero or less draws nothing
     * @return whether a line was handed to the world
     */
    public static boolean draw(@Nonnull Store<EntityStore> store, @Nullable String beamId,
                               @Nonnull Vector3d from, @Nonnull Vector3d to, float width, float seconds) {
        if (from.distance(to) < MIN_LENGTH) {
            return false;
        }
        int beam = beamIndex(beamId, width, seconds);
        if (beam == UNKNOWN_BEAM) {
            return false;
        }
        Vector3d end = new Vector3d(to);
        return spawnSoon(store, from, end, MIN_LENGTH, seconds, null,
                () -> AttachedBeam.toPosition(beam, width, null, end));
    }

    /**
     * Draws a line from a fixed point to an entity; the end follows the entity while the line lasts.
     *
     * @param targetHeight how far above the target's feet the line ends, in blocks
     * @return whether a line was handed to the world
     * @see #draw
     */
    public static boolean drawTo(@Nonnull Store<EntityStore> store, @Nullable String beamId,
                                 @Nonnull Vector3d from, @Nonnull Ref<EntityStore> target, double targetHeight,
                                 float width, float seconds) {
        if (!target.isValid()) {
            return false;
        }
        int beam = beamIndex(beamId, width, seconds);
        if (beam == UNKNOWN_BEAM) {
            return false;
        }
        Vector3f lift = new Vector3f(0.0f, (float) targetHeight, 0.0f);
        return spawnSoon(store, from, from, 0.0, seconds, target,
                () -> AttachedBeam.toEntity(beam, width, null, new Vector3f(), target, null, lift));
    }

    /**
     * Draws a line that leaves {@code shooter} and ends at a fixed point. A player's leaves the hand, thin there
     * and full width at the far end, and follows the hand while it lasts. Any other entity's starts at
     * {@code otherwiseFrom}, since not every model has a hand.
     *
     * <p>A line of a player's own never starts at a fixed point near the eye: a beam is two crossed sheets, so in
     * first person one that starts there and runs along the look fills the screen. For the same reason a player's
     * line is not drawn at all when its far end, the wide one, is close to them (a touching foe, a wall in the face).
     *
     * @param otherwiseFrom about the shooter's chest: where a line without a hand starts, and where a player's is
     *                      measured from
     * @return whether a line was handed to the world
     * @see #draw
     */
    public static boolean drawFrom(@Nonnull Store<EntityStore> store, @Nullable String beamId,
                                   @Nonnull Ref<EntityStore> shooter, @Nonnull Vector3d otherwiseFrom,
                                   @Nonnull Vector3d to, float width, float seconds) {
        if (!shooter.isValid() || store.getComponent(shooter, PlayerRef.getComponentType()) == null) {
            return draw(store, beamId, otherwiseFrom, to, width, seconds);
        }
        double least = leastFromPlayer(width);
        if (otherwiseFrom.distance(to) < least) {
            return false;
        }
        int beam = beamIndex(beamId, width, seconds);
        if (beam == UNKNOWN_BEAM) {
            return false;
        }
        return spawnSoon(store, to, otherwiseFrom, least, seconds, shooter, () -> toHand(beam, width, shooter));
    }

    /** The beam from the far end back to the shooter's hand: only a beam's target end can sit on another entity. */
    @Nonnull
    static AttachedBeam toHand(int beam, float width, @Nonnull Ref<EntityStore> shooter) {
        return AttachedBeam.toEntity(beam, width, width * HAND_WIDTH_SHARE, null, shooter, HAND_NODE);
    }

    /** The runtime index of a drawable line's beam, or {@link #UNKNOWN_BEAM} when nothing can be drawn. */
    private static int beamIndex(@Nullable String beamId, float width, float seconds) {
        if (beamId == null || beamId.isBlank() || !(width > 0.0f) || !(seconds > 0.0f)) {
            return UNKNOWN_BEAM;
        }
        try {
            BeamPlugin module = BeamPlugin.getInstance();
            if (module == null || module.getBeamComponentType() == null) {
                if (MODULE_OFF_SAID.compareAndSet(false, true)) {
                    SafeLog.warn("[DrawnLines] The game's Hytale:Beam module is off on this server, "
                            + "so no line is drawn");
                }
                return UNKNOWN_BEAM;
            }
            int index = Beam.getAssetMap().getIndex(beamId);
            if (index == UNKNOWN_BEAM) {
                SafeLog.fine("[DrawnLines] Unknown Beam asset '" + beamId + "', no line is drawn");
            }
            return index;
        } catch (Throwable t) {
            SafeLog.fine("[DrawnLines] Reading Beam asset '" + beamId + "' failed", t);
            return UNKNOWN_BEAM;
        }
    }

    /** The least length a player's own line of this {@code width} is drawn at, from the chest to its far end. */
    static double leastFromPlayer(float width) {
        return Math.max(HAND_FROM_EYE, width * LEAST_LENGTH_PER_WIDTH);
    }

    /**
     * {@code at} when it {@code holds}, else the first point a block at a time towards {@code toward} that does;
     * null when none does, or when what is left up to {@code toward} is shorter than {@code least}.
     */
    @Nullable
    static Vector3d nearestHeld(@Nonnull Vector3d at, @Nonnull Vector3d toward, double least,
                                @Nonnull Predicate<Vector3d> holds) {
        double length = at.distance(toward);
        Vector3d place = new Vector3d(at);
        for (double gone = 0.0; length - gone >= least; gone += 1.0) {
            if (gone > 0.0) {
                place.set(at).lerp(toward, gone / length);
            }
            if (holds.test(place)) {
                return place;
            }
        }
        return null;
    }

    /**
     * Whether the engine takes an entity here without a word. Its {@code UpdateLocationSystems} removes one under
     * the kill plane with a warning, warns and loads the section for one in a section not in memory, and puts one in
     * a section that is not ticking away with that section. This only looks: it never loads a section.
     */
    private static boolean holdsQuietly(@Nonnull ChunkStore chunks, @Nonnull Vector3d p) {
        if (p.y < ChunkGrid.KILL_PLANE_Y && !chunks.supportsCubicSections()) {
            return false;
        }
        Ref<ChunkStore> section = ChunkSections.at(chunks, (int) Math.floor(p.x), (int) Math.floor(p.y),
                (int) Math.floor(p.z));
        return section != null && !chunks.getStore().getArchetype(section)
                .contains(ChunkStore.REGISTRY.getNonTickingComponentType());
    }

    /** What the line ends at, built only once the world runs the task. */
    @FunctionalInterface
    private interface BeamEnd {
        @Nonnull
        AttachedBeam build();
    }

    /**
     * Spawns the beam's entity at {@code at}, or as near to it on the way to {@code toward} as the world can hold
     * it; a line that would then be shorter than {@code least} is not drawn.
     */
    private static boolean spawnSoon(@Nonnull Store<EntityStore> store, @Nonnull Vector3d at,
                                     @Nonnull Vector3d toward, double least, float seconds,
                                     @Nullable Ref<EntityStore> target, @Nonnull BeamEnd end) {
        Vector3d wanted = new Vector3d(at);
        Vector3d other = new Vector3d(toward);
        try {
            World world = store.getExternalData().getWorld();
            world.execute(() -> {
                if (target != null && !target.isValid()) {
                    return;
                }
                try {
                    ChunkStore chunks = world.getChunkStore();
                    Vector3d place = nearestHeld(wanted, other, least, p -> holdsQuietly(chunks, p));
                    if (place == null) {
                        return;
                    }
                    BeamComponent.spawn(store, place, seconds, end.build());
                } catch (Throwable t) {
                    SafeLog.fine("[DrawnLines] Drawing a line failed", t);
                }
            });
            return true;
        } catch (Throwable t) {
            SafeLog.fine("[DrawnLines] Could not reach the world to draw a line", t);
            return false;
        }
    }
}
