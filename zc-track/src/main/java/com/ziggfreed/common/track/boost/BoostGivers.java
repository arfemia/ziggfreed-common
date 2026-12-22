package com.ziggfreed.common.track.boost;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.icon.IconSpec;
import com.ziggfreed.common.stats.sources.Giver;
import com.ziggfreed.common.stats.sources.GiverKind;
import com.ziggfreed.common.stats.sources.StatGivers;
import com.ziggfreed.common.stats.sources.StatGivers.Ask;
import com.ziggfreed.common.track.GainTerm;
import com.ziggfreed.common.track.pick.PickPicture;

/**
 * A boost as zc-entity's {@link StatGivers} names it ({@link GainTerm#BOOST}{@code <id>}): its own title and icon, read
 * live, and the screen that lists boosts where one does ({@link Boosts#listedAt}).
 */
final class BoostGivers {

    /** A boost a player started for themselves. */
    private static final GiverKind PERSONAL = new GiverKind("Boost", BoostText.PREFIX + "name.personal");

    /** A boost every player has: one the server started, or a standing one. */
    private static final GiverKind SERVER = new GiverKind("Server_Boost", BoostText.PREFIX + "name.server");

    private BoostGivers() {
    }

    /** Claim the boosts' prefix for {@code owner}, once, at setup. */
    static void register(@Nonnull String owner) {
        StatGivers.register(GainTerm.BOOST, owner, BoostGivers::name);
    }

    /** {@code <boost id>}; one this server no longer has is only a boost. */
    @Nonnull
    private static Giver name(@Nonnull Ask ask) {
        BoostAsset boost = BoostConfig.getInstance().live(ask.rest());
        if (boost == null) {
            return Giver.unnamed(PERSONAL);
        }
        // A standing boost lifts everybody its Requires lets in, whatever its Scope says (BoostFactor).
        GiverKind kind = boost.isStanding() || boost.scope() == BoostScope.SERVER ? SERVER : PERSONAL;
        Giver giver = boost.titleKey() == null ? Giver.unnamed(kind) : Giver.of(kind, BoostText.name(boost));
        return opening(giver.pictured(icon(boost)));
    }

    @Nullable
    private static IconSpec icon(@Nonnull BoostAsset boost) {
        return PickPicture.LIVE.pictured(boost.icon()) ? IconSpec.ofItem(boost.icon()) : null;
    }

    @Nonnull
    private static Giver opening(@Nonnull Giver giver) {
        String screen = Boosts.listedAt();
        return screen == null ? giver : giver.opening(screen, null, null);
    }
}
