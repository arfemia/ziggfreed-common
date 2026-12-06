package com.ziggfreed.common.objectives.title;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;

/**
 * The {@code defaults < pack < owner} fold of {@link MarkAsset}, keyed by mark id, folded through the mod gate. The
 * one place a reader asks whether a mark is on offer ({@link #shown}), in what order a player's marks list
 * ({@link #listing}) and how a player stands against what is on offer ({@link #tally}), in the same order and tally the
 * titles use ({@link TitleConfig#listingOf}, {@link TitleConfig#tallyOf}), so the picker, every name and a command
 * agree.
 */
public final class MarkConfig extends AbstractKeyedAssetConfig<MarkAsset> {

    /** The store's contract label in the mod gate's drop line. */
    public static final String MOD_GATE_STORE = "Marks";

    private static final MarkConfig INSTANCE = new MarkConfig();

    /** What each provider last handed the defaults layer, by provider, in the order they first spoke. */
    private final Map<String, Map<String, MarkAsset>> providers = new LinkedHashMap<>();

    private MarkConfig() {
        super(MOD_GATE_STORE);
    }

    @Nonnull
    public static MarkConfig getInstance() {
        return INSTANCE;
    }

    /**
     * Hand the defaults layer the marks {@code owner} derives (an offer family's), replacing what that owner handed
     * before and leaving every other owner's. The layer is under every pack file and the owner's own file, which is
     * read again here, so an owner entry on a derived mark (its order, its switch) decodes over the derived mark
     * whichever came first at boot.
     */
    public void provide(@Nonnull String owner, @Nonnull Map<String, MarkAsset> marks) {
        synchronized (this) {
            providers.put(owner, Map.copyOf(marks));
            Map<String, MarkAsset> union = new LinkedHashMap<>();
            for (Map<String, MarkAsset> provided : providers.values()) {
                union.putAll(provided);
            }
            loadDefaults(union);
        }
        MarkOwnerLayers.reload();
    }

    /**
     * The folded mark under {@code markId} when one exists and is on offer: not a look for others ({@code Abstract} in
     * its own file, which an owner entry over it does not undo), switched on, and its {@code Requires} hiding nothing;
     * else null. Any thread.
     */
    @Nullable
    public MarkAsset shown(@Nullable String markId) {
        if (markId == null || markId.isBlank()) {
            return null;
        }
        String id = markId.trim();
        MarkAsset mark = resolve(id);
        return mark != null && !isTemplate(id, mark) && mark.enabled() && mark.gateOpen() ? mark : null;
    }

    /**
     * Is {@code markId} a look for others: its file says {@code Abstract}, read under the owner's word too, since
     * {@code Abstract} is never inherited and an owner entry retuning a template's order must not put it on offer.
     */
    public boolean isTemplate(@Nonnull String markId, @Nullable MarkAsset folded) {
        if (folded != null && folded.isAbstract()) {
            return true;
        }
        MarkAsset below = resolveBelowOwner(markId.trim());
        return below != null && below.isAbstract();
    }

    /** Of {@code markIds}, the ids on offer, lower-cased, in picker order: {@code Order}, then id. */
    @Nonnull
    public List<String> listing(@Nonnull Collection<String> markIds) {
        return TitleConfig.listingOf(markIds, this::shown, MarkAsset::order, MarkAsset::getId);
    }

    /** How a player holding {@code held} stands against every mark on offer (a Hidden one counts once held). */
    @Nonnull
    public TitleConfig.Tally tally(@Nonnull Collection<String> held) {
        return TitleConfig.tallyOf(held, ids(), this::shown, MarkAsset::order, MarkAsset::getId, MarkAsset::hidden);
    }
}
