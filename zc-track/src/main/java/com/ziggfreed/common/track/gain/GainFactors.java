package com.ziggfreed.common.track.gain;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.util.SafeLog;

/**
 * The open registry of gain factors, by id (matched without regard to case): the seam a consumer adds a factor
 * through (a multiplier of its own, a gear bonus, a permission level cap), and the one the boosts fill. A track runs
 * the factors its {@code Gain.Factors} names, in that order ({@link #DEFAULT_ORDER} when it names none), the ones
 * its {@code Gain.Additive} names adding together ({@link #DEFAULT_ADDITIVE} when it names none); an id nobody
 * registered changes nothing.
 *
 * <p>Ships filled (a zc-only server needs no consumer): {@value #IDLE} stops a gain while the player has been idle
 * longer than the track settings say ({@link IdleGainFactor}), {@value #WORLD} reads the world's track rules
 * ({@code world.TrackWorldRules}), {@value #BONUS} reads the player's gain stats ({@link BonusGainFactor}, R734; a
 * consumer adds its own stats to it through {@link TrackGainStats#registerSource}, never by registering over it),
 * {@value #BOOST} holds the neutral factor until the boost module registers over it at setup
 * ({@code boost.BoostBootstrap}), {@value #PRESTIGE} pays a prestiged track's constant extra (R642, R852) and
 * {@value #RESTED} spends a track's rested pool where its {@code Gain.Rested} group turns one on (off on every
 * track until written). Any other id is a consumer's to register and name in its tracks' {@code Gain.Factors}.
 * Registering again replaces, and every compiled plan is built again.
 */
public final class GainFactors {

    /** Nothing while the player is idle (the track settings' {@code Idle.Minutes}, {@link IdleGainFactor}). */
    public static final String IDLE = "Idle";
    /** The world's track rules: its gain switch and multiplier for the track or its category. */
    public static final String WORLD = "World";
    /** The player's gain stats: TrackGain, CategoryGain_<Category>, TrackGain_<Track> and a consumer's sources (R734). */
    public static final String BONUS = "Bonus";
    /** The boosts: timed ones a player or the server started, and standing ones (boost.BoostFactor). */
    public static final String BOOST = "Boost";
    /** A prestiged track's constant extra (R642; the track's {@code Prestige.GainPercent}). */
    public static final String PRESTIGE = "Prestige";
    /** The rested pool, spent where the track's Gain.Rested group turns it on. */
    public static final String RESTED = "Rested";

    /**
     * The order a track without a {@code Gain.Factors} list runs: the idle check first (an idle player earns nothing,
     * so nothing after it is spent), the world's rules, the bonus, the boosts, the prestige extra after them, and
     * last the rested pool, which pays on top of everything before it.
     */
    public static final List<String> DEFAULT_ORDER = List.of(IDLE, WORLD, BONUS, BOOST, PRESTIGE, RESTED);

    /**
     * The factors a track without a {@code Gain.Additive} list adds together rather than multiplying: the bonus
     * and the boosts ({@code bonus + (boost - 1)}).
     */
    public static final List<String> DEFAULT_ADDITIVE = List.of(BONUS, BOOST);

    private static final Map<String, GainFactor> FACTORS = new ConcurrentHashMap<>();

    /** What a page calls a factor, by its lower-cased id; absent for one registered with no name. */
    private static final Map<String, Supplier<Message>> NAMES = new ConcurrentHashMap<>();

    /** The nameless factors already logged for changing a gain without saying why. */
    private static final Set<String> UNNAMED = ConcurrentHashMap.newKeySet();

    /** The factors, named or not, already logged for saying what does not add up to what they did. */
    private static final Set<String> MISFIT = ConcurrentHashMap.newKeySet();

    static {
        FACTORS.put(key(IDLE), IdleGainFactor.INSTANCE);
        FACTORS.put(key(WORLD), WorldGainFactor.INSTANCE);
        FACTORS.put(key(BONUS), BonusGainFactor.INSTANCE);
        FACTORS.put(key(BOOST), GainFactor.NEUTRAL);
        FACTORS.put(key(PRESTIGE), PrestigeGainFactor.INSTANCE);
        FACTORS.put(key(RESTED), RestedFactor.INSTANCE);
    }

    private GainFactors() {
    }

    /**
     * Register {@code factor} under {@code id} (any case), replacing what was there, and build every compiled plan
     * again. A blank id or a null factor is ignored.
     */
    public static void register(@Nullable String id, @Nullable GainFactor factor) {
        register(id, factor, null);
    }

    /**
     * {@link #register(String, GainFactor)} with what a page calls the factor ({@code name}, a message off a lang key,
     * asked each time it is shown): for a factor whose steps do not say themselves what they did
     * ({@code GainCall.say}). Null for none; a page then has only a general word for it.
     */
    public static void register(@Nullable String id, @Nullable GainFactor factor, @Nullable Supplier<Message> name) {
        if (id == null || id.isBlank() || factor == null) {
            return;
        }
        String key = key(id);
        if (name == null) {
            NAMES.remove(key);
        } else {
            NAMES.put(key, name);
        }
        UNNAMED.remove(key);
        MISFIT.remove(key);
        FACTORS.put(key, factor);
        GainPlans.invalidateAll();
    }

    /** What the factor {@code id} (any case) was registered to be called, or null for none. */
    @Nullable
    public static Message nameOf(@Nullable String id) {
        Supplier<Message> name = id == null ? null : NAMES.get(key(id));
        try {
            return name == null ? null : name.get();
        } catch (Throwable t) {
            SafeLog.fine("[track] the name of the gain factor '" + id + "' could not be read: " + t.getMessage());
            return null;
        }
    }

    /** Log once that the factor {@code id} changed a gain, said nothing of it and has no name to be shown under. */
    static void sayUnnamed(@Nonnull String id) {
        if (!NAMES.containsKey(key(id)) && UNNAMED.add(key(id))) {
            SafeLog.info("[track] the gain factor '" + id + "' changed a gain and does not say why, so a page explaining"
                    + " a gain cannot name it: register it with a name, or have its step say what it did (logged once)");
        }
    }

    /** Log once that the terms the factor {@code id} said, named or not, do not add up to what it did to a gain. */
    static void sayMisfit(@Nonnull String id) {
        if (MISFIT.add(key(id))) {
            SafeLog.info("[track] what the gain factor '" + id + "' says it did to a gain does not add up to what it did,"
                    + " so a page explaining a gain leaves its terms out and shows only its multiplier, if it has one;"
                    + " the gain itself is right: correct what its step says (logged once)");
        }
    }

    /** The factor registered under {@code id} (any case), or null when none is. */
    @Nullable
    public static GainFactor factor(@Nullable String id) {
        return id == null || id.isBlank() ? null : FACTORS.get(key(id));
    }

    /** Is a factor registered under {@code id}? */
    public static boolean isRegistered(@Nullable String id) {
        return factor(id) != null;
    }

    /** Every registered id, lower-cased and sorted (an audit, an authoring hint). */
    @Nonnull
    public static List<String> ids() {
        return List.copyOf(new TreeSet<>(FACTORS.keySet()));
    }

    @Nonnull
    private static String key(@Nonnull String id) {
        return id.trim().toLowerCase(Locale.ROOT);
    }
}
