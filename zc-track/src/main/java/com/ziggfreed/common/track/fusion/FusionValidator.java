package com.ziggfreed.common.track.fusion;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import javax.annotation.Nonnull;

import com.ziggfreed.common.progress.gate.GateRuntime;
import com.ziggfreed.common.progress.gate.GateValidator;
import com.ziggfreed.common.track.TrackValidator;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.validation.Finding;

/**
 * The fusion audit, filed under the track audit's domain (inside {@code TrackValidator.audit}); every finding is a
 * WARNING, since a part may belong to a mod this server does not run:
 *
 * <ul>
 *   <li>{@link #FUSION_NOT_A_PAIR}: {@code Parts} naming other than two different abilities (the file fuses
 *       nothing);</li>
 *   <li>{@link #FUSION_UNKNOWN_PART}: a part no mod on this server knows as an ability a player presses (nobody can
 *       fuse it);</li>
 *   <li>{@link #FUSION_EMPTY_EFFECT}: an effect naming neither a {@code Cast} nor an {@code Interaction} (it does
 *       nothing), and {@link #FUSION_EFFECT_BOTH}: one naming both (only its cast runs);</li>
 *   <li>{@link #FUSION_UNKNOWN_EFFECT}: an effect casting what no mod here casts, or firing an interaction the game does
 *       not have (it does nothing);</li>
 *   <li>{@link #FUSION_DUPLICATE_PAIR}: a second switched-on file naming a pair another already names, in the same
 *       order (only the first by Order then id counts).</li>
 * </ul>
 * A fusion's {@code Requires} is checked by the one gate audit ({@code GateValidator}). Whether a fused ability keeps
 * to its parts' damage and cost is the owning mod's audit: the library knows no budget.
 */
@Internal
public final class FusionValidator {

    public static final String FUSION_NOT_A_PAIR = "FUSION_NOT_A_PAIR";
    public static final String FUSION_UNKNOWN_PART = "FUSION_UNKNOWN_PART";
    public static final String FUSION_EMPTY_EFFECT = "FUSION_EMPTY_EFFECT";
    public static final String FUSION_EFFECT_BOTH = "FUSION_EFFECT_BOTH";
    public static final String FUSION_UNKNOWN_EFFECT = "FUSION_UNKNOWN_EFFECT";
    public static final String FUSION_DUPLICATE_PAIR = "FUSION_DUPLICATE_PAIR";

    private static final String DOMAIN = TrackValidator.DOMAIN;

    private FusionValidator() {
    }

    /** The engine walk over every switched-on fusion. Never throws. */
    @Nonnull
    public static List<Finding> audit() {
        try {
            List<FusionAsset> fusions = new ArrayList<>();
            for (FusionAsset fusion : FusionConfig.getInstance().all().values()) {
                if (fusion != null && fusion.isEnabled()) {
                    fusions.add(fusion);
                }
            }
            fusions.sort((a, b) -> a.order() != b.order() ? Integer.compare(a.order(), b.order())
                    : String.CASE_INSENSITIVE_ORDER.compare(a.getId(), b.getId()));
            FusionParts.Parts parts = FusionParts.current();
            List<Finding> out = new ArrayList<>(audit(fusions, parts::isPart, parts::isCastable,
                    id -> FusionParts.root(id) != null));
            for (FusionAsset fusion : fusions) {
                if (fusion.requires() != null) {
                    out.addAll(GateValidator.validate(fusion.requires(), DOMAIN, fusion.getId(), "fusion",
                            GateRuntime.kinds(), GateRuntime.vocabulary()::isRegistered, null));
                }
            }
            return out;
        } catch (Throwable t) {
            SafeLog.warn("[track] the fusion audit failed: " + t.getMessage(), t);
            return List.of();
        }
    }

    /**
     * The pure core: {@code fusions} (the switched-on ones, by Order then id) read against {@code isPart} (an id a
     * player presses), {@code isCastable} (an id a chain may cast) and {@code rootExists} (a game RootInteraction id).
     */
    @Nonnull
    public static List<Finding> audit(@Nonnull Collection<FusionAsset> fusions, @Nonnull Predicate<String> isPart,
            @Nonnull Predicate<String> isCastable, @Nonnull Predicate<String> rootExists) {
        List<Finding> out = new ArrayList<>();
        Map<String, String> pairs = new HashMap<>();
        for (FusionAsset fusion : fusions) {
            String id = fusion.getId();
            if (!fusion.hasPair()) {
                out.add(Finding.warning(DOMAIN, FUSION_NOT_A_PAIR, "fusion '" + id + "' names " + fusion.parts()
                        + " as its Parts, not two different abilities, so it fuses nothing", id));
                continue;
            }
            for (String part : fusion.parts()) {
                if (!isPart.test(part)) {
                    out.add(Finding.warning(DOMAIN, FUSION_UNKNOWN_PART, "fusion '" + id + "' names the part '" + part
                            + "', which no mod on this server knows as an ability a player presses, so nobody can "
                            + "fuse it", id));
                }
            }
            String pair = fusion.first() + " then " + fusion.second();
            String before = pairs.putIfAbsent(pair, id);
            if (before != null) {
                out.add(Finding.warning(DOMAIN, FUSION_DUPLICATE_PAIR, "fusion '" + id + "' names " + pair
                        + ", which the fusion '" + before + "' names already, so only '" + before + "' counts", id));
            }
            int row = 0;
            for (FusionAsset.Effect effect : fusion.effects()) {
                row++;
                String cast = effect.cast();
                String interaction = effect.interaction();
                if (cast == null && interaction == null) {
                    out.add(Finding.warning(DOMAIN, FUSION_EMPTY_EFFECT, "fusion '" + id + "' effect " + row
                            + " names neither a Cast nor an Interaction, so it does nothing", id));
                    continue;
                }
                if (cast != null && interaction != null) {
                    out.add(Finding.warning(DOMAIN, FUSION_EFFECT_BOTH, "fusion '" + id + "' effect " + row
                            + " names both a Cast and an Interaction; only its Cast '" + cast + "' runs", id));
                }
                if (cast != null && !isCastable.test(cast)) {
                    out.add(Finding.warning(DOMAIN, FUSION_UNKNOWN_EFFECT, "fusion '" + id + "' effect " + row
                            + " casts '" + cast + "', which no mod on this server casts, so it does nothing", id));
                } else if (cast == null && !rootExists.test(interaction)) {
                    out.add(Finding.warning(DOMAIN, FUSION_UNKNOWN_EFFECT, "fusion '" + id + "' effect " + row
                            + " fires the interaction '" + interaction + "', which the game does not have, so it "
                            + "does nothing", id));
                }
            }
        }
        return out;
    }
}
