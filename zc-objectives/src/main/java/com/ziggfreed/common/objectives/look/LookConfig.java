package com.ziggfreed.common.objectives.look;

import java.util.Collection;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.objectives.title.TitleConfig;
import com.ziggfreed.common.util.Internal;

/**
 * The {@code defaults < pack < owner} fold of {@link LookAsset}, keyed by look id, folded through the mod gate. The one
 * place a reader asks whether a look is on offer ({@link #shown}), in what order a player's looks list
 * ({@link #listing}) and how a player stands against what is on offer ({@link #tally}), in the same order and tally the
 * titles and marks use ({@link TitleConfig#listingOf}, {@link TitleConfig#tallyOf}), so the picker, the factor, the
 * command and the notice agree.
 */
@Internal
public final class LookConfig extends AbstractKeyedAssetConfig<LookAsset> {

    /** The store's contract label in the mod gate's drop line. */
    public static final String MOD_GATE_STORE = "Looks";

    private static final LookConfig INSTANCE = new LookConfig();

    private LookConfig() {
        super(MOD_GATE_STORE);
    }

    @Nonnull
    public static LookConfig getInstance() {
        return INSTANCE;
    }

    /**
     * The folded look under {@code lookId} when one exists and is on offer: not a skeleton ({@code Abstract} in its own
     * file, which an owner entry over it does not undo), switched on, and its {@code Requires} hiding nothing; else
     * null. Any thread.
     */
    @Nullable
    public LookAsset shown(@Nullable String lookId) {
        if (lookId == null || lookId.isBlank()) {
            return null;
        }
        String id = lookId.trim();
        LookAsset look = resolve(id);
        return look != null && !isTemplate(id, look) && look.enabled() && look.gateOpen() ? look : null;
    }

    /**
     * Is {@code lookId} a skeleton: its file says {@code Abstract}, read under the owner's word too, since
     * {@code Abstract} is never inherited and an owner entry retuning a skeleton's order must not put it on offer.
     */
    public boolean isTemplate(@Nonnull String lookId, @Nullable LookAsset folded) {
        if (folded != null && folded.isAbstract()) {
            return true;
        }
        LookAsset below = resolveBelowOwner(lookId.trim());
        return below != null && below.isAbstract();
    }

    /** Of {@code lookIds}, the ids on offer, lower-cased, in list order: {@code Order}, then id. */
    @Nonnull
    public List<String> listing(@Nonnull Collection<String> lookIds) {
        return TitleConfig.listingOf(lookIds, this::shown, LookAsset::order, LookAsset::getId);
    }

    /**
     * How a player owning {@code owned} stands against every look on offer: the owned ones on offer in list order
     * ({@link TitleConfig.Tally#earned}), the rest they may see ({@code toEarn}) and how many {@code Hidden} ones stay a
     * secret from them.
     */
    @Nonnull
    public TitleConfig.Tally tally(@Nonnull Collection<String> owned) {
        return TitleConfig.tallyOf(owned, ids(), this::shown, LookAsset::order, LookAsset::getId, LookAsset::hidden);
    }

    /** Whether any look is on offer at all, a Hidden one included. */
    public boolean anyOnOffer() {
        for (String id : ids()) {
            if (shown(id) != null) {
                return true;
            }
        }
        return false;
    }
}
