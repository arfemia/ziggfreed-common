package com.ziggfreed.common.objectives.trainer;

import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.factor.FactorContributions;
import com.ziggfreed.common.giver.GiverSuccession;
import com.ziggfreed.common.npc.NpcIdentities;
import com.ziggfreed.common.npc.NpcNames;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementAsset;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementConfig;
import com.ziggfreed.common.objectives.book.BookVerbs;
import com.ziggfreed.common.track.pick.PickTrainers;

/**
 * The one read of which trainer has taken a track over from another: a trainer placement whose {@code Trainer.Takes}
 * names the other trainer's placement and the track, while it stands and teaches ({@link Trainers#teaches}). It
 * answers both seams that need it, so a lesson, a task, a page's trainer list and every line naming a trainer agree:
 * zc-track's {@link PickTrainers.Succession} (which placement teaches a pick on a track) and zc-core's
 * {@link GiverSuccession.Reader} (which character gives a quest about a track). A server with no {@code Takes}
 * anywhere answers null to both, as it always did.
 */
public final class TrainerTakeovers implements PickTrainers.Succession {

    /** The instance the bootstrap installs. */
    static final TrainerTakeovers INSTANCE = new TrainerTakeovers();

    /** The reading: Param {@code <placement id>/<track id>}, 1 while another trainer stands in for that trainer there. */
    public static final String FACTOR = "ziggfreedcommon:trainer_taken_over";

    private TrainerTakeovers() {
    }

    /** Claim {@value #FACTOR} process-wide. Once, at setup. */
    static void contribute() {
        FactorContributions.register(FACTOR, "ziggfreedcommon", ctx -> reading(ctx.param()));
    }

    /** {@value #FACTOR} for one {@code <placement>/<track>} param: 1 or 0, null for a param that names no track. */
    @Nullable
    static Double reading(@Nullable String param) {
        if (param == null) {
            return null;
        }
        int slash = param.indexOf('/');
        if (slash <= 0 || slash == param.length() - 1) {
            return null;
        }
        try {
            return takerOf(param.substring(0, slash).trim(), param.substring(slash + 1).trim()) != null ? 1.0 : 0.0;
        } catch (Throwable t) {
            return null;
        }
    }

    @Nullable
    @Override
    public String standingIn(@Nonnull String id, @Nonnull String track) {
        // Both seams call this: PickTrainers with a placement id, GiverSuccession with a character id. A placement's
        // own id is tried first, then the character standing at the placement a Take names.
        NpcPlacementAsset taker = takerOf(id, track);
        if (taker == null || taker.getId() == null) {
            return null;
        }
        return taker.getId().toLowerCase(Locale.ROOT);
    }

    /** One authored takeover: the placement taking over, the trainer it replaces and the tracks (lower-cased). */
    record Taking(String taker, String from, java.util.Set<String> tracks) {
    }

    /** The takeovers as authored for one generation of the placement pool. */
    private record Cache(long generation, java.util.List<Taking> takings) {
    }

    private static volatile Cache cache;

    /**
     * Every takeover the loaded placements write, kept until the pool changes
     * ({@link NpcPlacementConfig#generation}, which moves in {@code onPoolChanged}: a default, pack or owner fold). A
     * server with no {@code Takes} anywhere pays one read here. Whether the taker teaches is asked live by the caller.
     */
    static java.util.List<Taking> takings() {
        NpcPlacementConfig config = NpcPlacementConfig.getInstance();
        long now = config.generation();
        Cache kept = cache;
        if (kept != null && kept.generation() == now) {
            return kept.takings();
        }
        java.util.List<Taking> out = new java.util.ArrayList<>();
        for (NpcPlacementAsset candidate : config.all().values()) {
            if (candidate == null || !candidate.isTrainer() || candidate.getId() == null) {
                continue;
            }
            for (NpcPlacementAsset.Trainer.Take take : candidate.getTrainer().takes()) {
                java.util.Set<String> tracks = new java.util.HashSet<>();
                for (String named : take.tracks()) {
                    tracks.add(named.toLowerCase(Locale.ROOT));
                }
                out.add(new Taking(candidate.getId(), take.from(), java.util.Set.copyOf(tracks)));
            }
        }
        java.util.List<Taking> built = java.util.List.copyOf(out);
        cache = new Cache(now, built);
        return built;
    }

    /** The placement that stands in for the trainer {@code id} names on {@code track}, or null. */
    @Nullable
    private static NpcPlacementAsset takerOf(@Nonnull String id, @Nonnull String track) {
        java.util.List<Taking> takings = takings();
        if (takings.isEmpty()) {
            return null;
        }
        String wanted = track.toLowerCase(Locale.ROOT);
        for (Taking taking : takings) {
            if (!taking.tracks().contains(wanted) || !namesTrainer(taking.from(), id)) {
                continue;
            }
            if (Trainers.teaches(taking.taker())) {
                return NpcPlacementConfig.getInstance().resolve(taking.taker());
            }
        }
        return null;
    }

    /** Does a Take's {@code From} (a placement id) mean {@code id}: that placement, or the character standing there? */
    private static boolean namesTrainer(@Nullable String from, @Nonnull String id) {
        if (from == null) {
            return false;
        }
        if (from.equalsIgnoreCase(id)) {
            return true;
        }
        String character = NpcIdentities.npcIdOfPlacement(from);
        return character != null && character.equalsIgnoreCase(id);
    }

    /**
     * The character a quest about {@code subject} is given by now, for {@link GiverSuccession}: the character at the
     * placement standing in, else null.
     */
    @Nullable
    String characterStandingIn(@Nonnull String npcId, @Nonnull String subject) {
        NpcPlacementAsset taker = takerOf(npcId, subject);
        if (taker == null || taker.getId() == null) {
            return null;
        }
        String character = Trainers.npcOf(taker.getId());
        return character != null ? character : taker.getId();
    }

    /** The name of the character {@code npcId}: its own standings before any placement that only aliases it. */
    @Nullable
    private static Message nameOf(@Nonnull String npcId) {
        return NpcNames.nameFor(npcId);
    }

    /** Whether another trainer has taken {@code track} over from the trainer at {@code placementId} now. */
    static boolean takenOver(@Nonnull String placementId, @Nonnull String track) {
        try {
            return takerOf(placementId, track) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The {@link GiverSuccession.Reader} face: characters in, characters out. */
    @Nonnull
    GiverSuccession.Reader giverReader() {
        return new GiverSuccession.Reader() {
            @Nullable
            @Override
            public String standingIn(@Nonnull String npcId, @Nonnull String subject) {
                return characterStandingIn(npcId, subject);
            }

            @Nullable
            @Override
            public Message nameOf(@Nonnull String npcId) {
                return TrainerTakeovers.nameOf(npcId);
            }

            @Override
            public boolean stands(@Nonnull String npcId) {
                return BookVerbs.giverStands(npcId);
            }
        };
    }
}
