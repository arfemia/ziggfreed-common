package com.ziggfreed.common.npc.placement.asset;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.ModGateFold;
import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.npc.NpcIdentities;
import com.ziggfreed.common.npc.placement.runtime.NpcPlacementPositionCache;
import com.ziggfreed.common.npc.placement.runtime.NpcPlacementReconciler;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.validation.Finding;
import com.ziggfreed.common.validation.ValidationReport;

/**
 * The {@code defaults < pack < owner} fold of every {@link NpcPlacementAsset}, and the pool the
 * reconciler walks when it decides what should be standing in a world.
 *
 * <p>Every layer write clears the per-world sweep debounce ({@link NpcPlacementReconciler}) and
 * the resolved-position cache, so a reload takes effect on the next sweep rather than waiting for
 * a world to be entered fresh. Both invalidations live on the merge methods themselves, so no
 * caller can forget them.
 *
 * <p><b>Two audits, at two moments.</b> A layer fold logs the FILE-LOCAL findings
 * ({@link #logFindings()}), which are answerable from the file alone and therefore true whatever
 * else has loaded. The CROSS-ASSET findings - an id in another store, a registry entry, a loaded
 * model - are only trustworthy once every store has folded and every mod's {@code setup()} has run,
 * so they wait for {@link #runLateAudit()} on the first player ready, or for zc's boot audit, which
 * takes that same one run at the boot event ({@link #claimLateFindings()}).
 */
public final class NpcPlacementConfig extends AbstractKeyedAssetConfig<NpcPlacementAsset> {

    /** The store's mod-gate label, which its drop lines carry (a contract the season boot pair parses). */
    public static final String MOD_GATE_STORE = "NpcPlacements";

    /** The label this pool's audit lines carry, at every fold, at the late audit and in zc's boot audit. */
    public static final String LOG_LABEL = "[placement]";

    private static final NpcPlacementConfig INSTANCE = new NpcPlacementConfig();

    /** Whether the late audit has already had its one run this boot. */
    private final AtomicBoolean lateAudited = new AtomicBoolean();

    /** Whether a pack layer has folded yet, so an id this pool lacks is unknown rather than not loaded. */
    private volatile boolean folded;

    /** Who reports this pool's cross-asset findings, when it is not this library. */
    @Nullable
    private volatile String lateAuditOwner;

    /**
     * Each pack file the mod gate refused at the last pack fold, by lower-cased id, as it was read: never
     * part of the pool, kept only so who it would have stood up reads as refused, never unknown
     * ({@link #modGateRefusedFiles}).
     */
    @Nonnull
    private volatile Map<String, NpcPlacementAsset> packRefusedFiles = Map.of();

    private NpcPlacementConfig() {
        super(MOD_GATE_STORE);
    }

    @Nonnull
    public static NpcPlacementConfig getInstance() {
        return INSTANCE;
    }

    /**
     * The role each folded placement stands, keyed by placement id, for an audit that reads role
     * ids against another registry (a placement naming no role is not listed; that is its own
     * {@code NO_ROLE} finding). A fresh map on every call.
     */
    @Nonnull
    public Map<String, List<String>> rolesByPlacement() {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (Map.Entry<String, NpcPlacementAsset> entry : all().entrySet()) {
            NpcPlacementAsset.Identity identity = entry.getValue() == null ? null : entry.getValue().getIdentity();
            if (identity != null && identity.namesRole()) {
                out.put(entry.getKey(), List.of(identity.getRole().trim()));
            }
        }
        return out;
    }

    /**
     * The {@code Custom} anchor's {@code Params} of every folded placement standing on {@code provider} (matched
     * without regard to case), keyed by placement id: what the mod owning that provider audits its spots against. A
     * fresh map on every call.
     */
    @Nonnull
    public Map<String, Map<String, String>> customAnchorParams(@Nonnull String provider) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        for (Map.Entry<String, NpcPlacementAsset> entry : all().entrySet()) {
            NpcPlacementAsset.Anchor anchor = entry.getValue() == null ? null : entry.getValue().getAnchor();
            NpcPlacementAsset.Anchor.Custom custom = anchor == null ? null : anchor.getCustom();
            String named = custom == null ? null : custom.getProvider();
            if (named != null && named.trim().equalsIgnoreCase(provider.trim())) {
                out.put(entry.getKey(), new LinkedHashMap<>(custom.getParams()));
            }
        }
        return out;
    }

    /**
     * Is the folded placement {@code placementId} switched on: its own {@code Enabled}, as the layers resolve it, and
     * the server owner's switch ({@link NpcPlacementOverrides#isEnabled}), the first two gates every placement passes
     * before it stands. False for an id this pool does not hold. Its {@code Season} and {@code Requires} are not read:
     * a placement switched on may still wait for them.
     */
    public boolean isSwitchedOn(@Nullable String placementId) {
        if (placementId == null || placementId.isBlank()) {
            return false;
        }
        NpcPlacementAsset placement = resolve(placementId);
        return placement != null && placement.isEnabled()
                && NpcPlacementOverrides.getInstance().isEnabled(placementId);
    }

    /**
     * Does the folded placement {@code placementId} wait on a reading: its own {@code Requires} holds a condition on
     * {@code factor} for {@code param} (any case) that asks for 1 or more, so it stands only while that reading does?
     * False for an id this pool does not hold, and for a condition that bounds the reading from above. The hub audit
     * asks it of a placement on a district's spot, whose own gate then says when its district is away.
     */
    public boolean waitsOnReading(@Nullable String placementId, @Nonnull String factor, @Nonnull String param) {
        NpcPlacementAsset placement = placementId == null || placementId.isBlank() ? null : resolve(placementId);
        NpcPlacementAsset.Requires requires = placement == null ? null : placement.getRequires();
        if (requires == null) {
            return false;
        }
        for (FactorCondition condition : requires.conditionsOrEmpty()) {
            if (condition != null && factor.equalsIgnoreCase(condition.getFactor())
                    && param.trim().equalsIgnoreCase(condition.getParam() == null ? "" : condition.getParam().trim())
                    && condition.getMin() != null && condition.getMin() > 0) {
                return true;
            }
        }
        return false;
    }

    @Override
    public synchronized void loadDefaults(@Nonnull Map<String, NpcPlacementAsset> jarDefaults) {
        super.loadDefaults(jarDefaults);
        onPoolChanged();
    }

    @Override
    public synchronized void mergePackLayer(@Nonnull Map<String, NpcPlacementAsset> layer) {
        packRefusedFiles = Map.of();
        super.mergePackLayer(layer);
        folded = true;
        onPoolChanged();
        logFindings();
    }

    /**
     * True once a pack layer has folded, so a placement id this pool does not hold is unknown rather
     * than not loaded yet: what an audit of a {@code Where}'s {@code Placement} axis asks first.
     */
    public boolean hasFolded() {
        return folded;
    }

    /**
     * {@link #mergePackLayer(ModGateFold)}, also keeping each file {@code fold} refused as {@code assetMap}
     * read it, so a character only a refused placement declares reads as refused by the gate
     * ({@link NpcIdentities#modGateRefusedNpcId}), never as unknown.
     */
    public synchronized void mergePackLayer(@Nonnull ModGateFold<NpcPlacementAsset> fold,
            @Nonnull Map<String, NpcPlacementAsset> assetMap) {
        Map<String, NpcPlacementAsset> refused = new LinkedHashMap<>();
        for (NpcPlacementAsset asset : assetMap.values()) {
            String id = asset == null ? null : asset.getId();
            if (id != null && fold.refused().containsKey(id.trim().toLowerCase(Locale.ROOT))) {
                refused.put(id.trim().toLowerCase(Locale.ROOT), asset);
            }
        }
        mergePackLayer(fold);
        packRefusedFiles = Collections.unmodifiableMap(refused);
        NpcIdentities.invalidate();
    }

    /**
     * Every placement the mod gate kept out, by lower-cased id: a refused pack file as it was read, and an
     * owner take-out (an owner entry gated on a missing mod) as the layers below the owner hold it. None of
     * them is in the pool; an audit asks them only so it names nothing they would have stood up.
     */
    @Nonnull
    public Map<String, NpcPlacementAsset> modGateRefusedFiles() {
        Map<String, NpcPlacementAsset> out = new LinkedHashMap<>(packRefusedFiles);
        for (String id : modGateRefused().keySet()) {
            if (!out.containsKey(id)) {
                NpcPlacementAsset below = resolveBelowOwner(id);
                if (below != null) {
                    out.put(id, below);
                }
            }
        }
        return out;
    }

    @Override
    public synchronized void mergeOwnerLayer(@Nonnull Map<String, NpcPlacementAsset> layer) {
        super.mergeOwnerLayer(layer);
        onPoolChanged();
        logFindings();
    }

    /** Moves on every change of the folded pool (defaults, pack layer, owner layer): a derived read keys on it. */
    private final java.util.concurrent.atomic.AtomicLong generation = new java.util.concurrent.atomic.AtomicLong();

    /** The pool's generation: it moves whenever {@link #onPoolChanged} runs, so a cache built from the pool can tell it is stale. */
    public long generation() {
        return generation.get();
    }

    /**
     * Drop every derived cache that was computed from the previous pool. Also safe (and correct)
     * to call from a consumer's own config-reload command.
     */
    public void onPoolChanged() {
        generation.incrementAndGet();
        NpcPlacementReconciler.clearDebounce();
        NpcPlacementPositionCache.invalidateAll();
        NpcIdentities.invalidate();
    }

    /**
     * Audit every folded placement in full, cross-asset checks included (see
     * {@link NpcPlacementValidator}), and the server owner's entries over them
     * ({@link NpcPlacementOverrides#audit}). Meaningful once the server is up: a consumer's validation
     * command is the natural caller.
     */
    @Nonnull
    public List<Finding> audit() {
        List<Finding> out = new ArrayList<>(NpcPlacementValidator.audit(all().values()));
        out.addAll(NpcPlacementOverrides.getInstance().audit());
        return out;
    }

    /**
     * Audit every folded placement on its own terms only (the file-local half of
     * {@link NpcPlacementValidator}). Safe at any moment, because nothing it reports depends on
     * anything outside the file.
     */
    @Nonnull
    public List<Finding> auditFileLocal() {
        return NpcPlacementValidator.auditFileLocal(all().values());
    }

    /**
     * Log the file-local findings once per fold: an error as a warning line, anything else at info.
     * The cross-asset half is deliberately absent here - see {@link #runLateAudit()}.
     */
    public void logFindings() {
        ValidationReport.logAll(LOG_LABEL, auditFileLocal(), SafeLog::warn, SafeLog::info);
    }

    // ==================== the late, cross-asset audit ====================

    /**
     * Claim the cross-asset audit of this pool for {@code owner}, so this library's own late audit
     * stands down and the same findings are reported once rather than twice.
     *
     * <p>A consumer that folds these placements into its own content report is already going to say
     * everything {@link #runLateAudit()} would, in its own vocabulary and its own command. Claiming
     * is how it says so. Call it from {@code setup()}: the claim is read on the first player ready,
     * which is always later.
     */
    public void claimLateAudit(@Nonnull String owner) {
        String name = owner.trim();
        if (name.isEmpty()) {
            return;
        }
        lateAuditOwner = name;
    }

    /** Who claimed the cross-asset audit, or {@code null} while this library still owns it. */
    @Nullable
    public String lateAuditOwner() {
        return lateAuditOwner;
    }

    /**
     * Run and log the FULL audit, once per boot. Call it on the first player ready: by then every
     * asset store has folded and every mod's {@code setup()} has run, which is what makes an
     * "unknown id" finding an answer rather than a guess.
     *
     * <p>Does nothing on later calls, and nothing at all where a consumer has claimed the audit
     * through {@link #claimLateAudit(String)}.
     */
    public void runLateAudit() {
        runLateAudit(SafeLog::warn, SafeLog::info);
    }

    /**
     * {@link #runLateAudit()} against caller-supplied sinks, which is what
     * {@link ValidationReport#logAll} is shaped for: a config passes its guarded log methods and a
     * test passes a list. An error goes to {@code errorSink}, everything else - including the line
     * naming a claimant - to {@code noteSink}.
     */
    void runLateAudit(@Nullable Consumer<String> errorSink, @Nullable Consumer<String> noteSink) {
        if (!lateAudited.compareAndSet(false, true)) {
            return;
        }
        String owner = lateAuditOwner;
        if (owner != null) {
            if (noteSink != null) {
                noteSink.accept(LOG_LABEL + " cross-asset content findings are reported by " + owner);
            }
            return;
        }
        ValidationReport.logAll(LOG_LABEL, audit(), errorSink, noteSink);
    }

    /**
     * The late audit's findings, claimed exactly as {@link #runLateAudit()} claims its one run, for a
     * caller that logs them itself (zc-core's {@code BootAudit}, at the boot event): empty when the run
     * is already spent this boot, so the first player's join prints nothing more. Empty too, with the
     * run left unspent, where a consumer claimed the cross-asset audit ({@link #claimLateAudit(String)}):
     * that consumer reports these findings itself, and the first join still names it.
     */
    @Nonnull
    public List<Finding> claimLateFindings() {
        if (lateAuditOwner != null || !lateAudited.compareAndSet(false, true)) {
            return List.of();
        }
        return audit();
    }

    /** Re-arm the late audit and drop any claim, so a test can drive it more than once. */
    void clearLateAuditForTests() {
        lateAudited.set(false);
        lateAuditOwner = null;
    }
}
