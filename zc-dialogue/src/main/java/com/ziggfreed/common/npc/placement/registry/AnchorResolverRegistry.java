package com.ziggfreed.common.npc.placement.registry;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.npc.placement.anchor.AnchorPosition;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementValidator;
import com.ziggfreed.common.util.SafeLog;

/**
 * The open extension point for WHERE an NPC can stand: a mod registers a namespaced provider id
 * and the positions behind it, and content addresses it through
 * {@code Anchor.Custom { "Provider": "<id>", "Params": {...} }} with no change to this library.
 *
 * <p>The five built-in anchor groups cover the cases this library can compute for itself (a world
 * spawn point, fixed coordinates, a worldgen marker, a discovered zone). Everything else - a
 * station block, a boss room, a guild hall a mod places itself - is a position only its owner
 * knows about, and this registry is how that owner contributes it without the schema growing a
 * group per mod.
 *
 * <p><b>An unregistered provider yields NO position</b>, so the placement stays absent; it is
 * never a crash, and {@link NpcPlacementValidator} reports it so the silence is visible at
 * authoring time. A provider that throws is guarded the same way.
 *
 * <p>A provider may return several positions. Each becomes an independent placement instance, so
 * its {@link AnchorPosition#instanceId()} must be STABLE across restarts: an id derived from the
 * position's own identity (a block key, a room id) keeps the ledger row matching, while a bare
 * loop index changes whenever the provider's ordering changes and mints a duplicate NPC.
 *
 * <p>Registration bookkeeping (who owns a provider id, how often it has failed) lives in the
 * shared {@link PlacementRegistryLedger}, JVM-global like every other cross-mod registry here.
 * Registration is idempotent per id with last-write-wins; ids are matched case-insensitively.
 */
public final class AnchorResolverRegistry {

    /** What a resolver is asked for. Field-additive: a new field never breaks an implementer. */
    public record AnchorRequest(@Nonnull String placementId,
                                @Nonnull World world,
                                @Nonnull Store<EntityStore> store,
                                @Nonnull Map<String, String> params) {
    }

    /** Resolves a custom anchor to zero or more positions. Never throws (the registry guards anyway). */
    @FunctionalInterface
    public interface AnchorResolver {
        @Nonnull
        List<AnchorPosition> resolve(@Nonnull AnchorRequest request);

        /**
         * Why a request that resolved to no position is absent from this world ON PURPOSE, for as long as the world
         * is open, as the end of a log line ("the spot belongs to ..."); null, the default, when it is not. An
         * explained placement is left out quietly; an unexplained one is retried and then warned of, so answer only
         * for a spot known to exist elsewhere, never for a name nobody recognises.
         */
        @Nullable
        default String whyAbsent(@Nonnull AnchorRequest request) {
            return null;
        }
    }

    private static final PlacementRegistryLedger<AnchorResolver> LEDGER = new PlacementRegistryLedger<>();

    /** Providers already warned about, so an unregistered id logs once rather than once per sweep. */
    private static final Map<String, Boolean> WARNED = new ConcurrentHashMap<>();

    private AnchorResolverRegistry() {
    }

    /**
     * Register (or replace) the resolver for {@code providerId}. Call once from a consumer's
     * plugin {@code setup()}. A blank id is ignored.
     */
    public static void register(@Nullable String providerId, @Nullable AnchorResolver resolver) {
        register(providerId, PlacementRegistryLedger.UNATTRIBUTED, resolver);
    }

    /** As {@link #register(String, AnchorResolver)}, attributing the claim to {@code owner}. */
    public static void register(@Nullable String providerId, @Nullable String owner, @Nullable AnchorResolver resolver) {
        if (providerId == null || providerId.isBlank() || resolver == null) {
            return;
        }
        LEDGER.put(providerId, owner, resolver);
        WARNED.remove(normalize(providerId));
    }

    /** Is {@code providerId} registered? Used by the validator to report an anchor that resolves to nothing. */
    public static boolean isRegistered(@Nullable String providerId) {
        return LEDGER.isRegistered(providerId);
    }

    /** Every registered provider id's owner + failure history, keyed by id (an admin channels-list read). */
    @Nonnull
    public static Map<String, PlacementRegistryLedger.RegistrationInfo> info() {
        return LEDGER.info();
    }

    /**
     * Resolve a custom anchor. Returns an EMPTY list when the provider is unregistered, returned
     * null, or threw. The positions are re-stamped with {@link AnchorPosition.AnchorKind#CUSTOM}
     * and a provider-prefixed instance id, so two providers contributing to one placement can
     * never collide on an anchor key.
     */
    @Nonnull
    public static List<AnchorPosition> resolve(@Nullable String providerId, @Nonnull AnchorRequest request) {
        if (providerId == null || providerId.isBlank()) {
            return List.of();
        }
        String key = normalize(providerId);
        AnchorResolver resolver = LEDGER.get(key);
        if (resolver == null) {
            warnOnce(key, "no anchor resolver registered for provider '" + providerId
                    + "' - placements anchored to it will not appear");
            return List.of();
        }
        try {
            List<AnchorPosition> raw = resolver.resolve(request);
            if (raw == null || raw.isEmpty()) {
                return List.of();
            }
            return raw.stream()
                    .filter(java.util.Objects::nonNull)
                    .map(p -> new AnchorPosition(AnchorPosition.AnchorKind.CUSTOM,
                            key + "#" + p.instanceId(), p.x(), p.y(), p.z(), p.yaw()))
                    .toList();
        } catch (Throwable t) {
            LEDGER.recordFailure(key, t.getMessage());
            warnOnce(key, "anchor resolver '" + providerId + "' failed: " + t.getMessage());
            return List.of();
        }
    }

    /**
     * Why the provider leaves {@code request} without a position on purpose ({@link AnchorResolver#whyAbsent}); null
     * when it does not say, is not registered, or threw.
     */
    @Nullable
    public static String whyAbsent(@Nullable String providerId, @Nonnull AnchorRequest request) {
        AnchorResolver resolver = providerId == null || providerId.isBlank() ? null : LEDGER.get(normalize(providerId));
        if (resolver == null) {
            return null;
        }
        try {
            return resolver.whyAbsent(request);
        } catch (Throwable t) {
            LEDGER.recordFailure(normalize(providerId), t.getMessage());
            return null;
        }
    }

    /** Drop every registration. Tests only. */
    static void clearForTests() {
        LEDGER.clear();
        WARNED.clear();
    }

    @Nonnull
    private static String normalize(@Nonnull String id) {
        return id.trim().toLowerCase(Locale.ROOT);
    }

    private static void warnOnce(@Nonnull String key, @Nonnull String message) {
        if (WARNED.putIfAbsent(key, Boolean.TRUE) == null) {
            SafeLog.warn("[placement] " + message);
        }
    }
}
