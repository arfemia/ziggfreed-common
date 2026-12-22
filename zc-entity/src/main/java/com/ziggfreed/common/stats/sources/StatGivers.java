package com.ziggfreed.common.stats.sources;

import java.util.Comparator;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.registry.RegistryLedger;
import com.ziggfreed.common.util.WarnOnce;

/**
 * Who a {@link StatContribution}'s giver is, as a player reads it: its kind, name, picture and the screen it opens
 * ({@link Giver}). The one place a page, a card or a command asks, so a giver reads the same on all of them.
 *
 * <p><b>An engine names itself, never its content.</b> Whoever WRITES a kind of key registers its prefix once, where it
 * already boots, with a {@link Namer} that reads the content behind the key live. A new talent, set, effect or item
 * needs nothing here, and neither does this class: it knows no prefix. The library's own are all registered by the
 * modules that write them ({@link ItemGivers} for this one), so a server with no other mod names every one of them.
 *
 * <p><b>The longest prefix answers</b>, whatever the case; one whose namer answers null passes to the next shorter one.
 * A key nobody claims reads "Something else", said once in the log for each mod that wrote one (what stands before the
 * key's first colon; a key with no colon names no mod, so each such key is said once), so a bonus nobody named is never
 * hidden and a page's rows still add up. A namer that throws costs its own answer alone, named once.
 *
 * <p>{@link #of} and {@link StatContribution#words} never throw, so a page calls both for every row.
 */
public final class StatGivers {

    /** The full prefix of what this package says ({@code ziggfreedcommon.giver.lang}). */
    static final String PREFIX = "ziggfreedcommon.giver.";

    /**
     * One row asking who its giver is.
     *
     * @param row    the contribution, its item and conditions with it
     * @param rest   its key past the prefix the asked namer claimed, spelt as written
     * @param player the player it is read off, or null when the asker has none: only for a namer whose key does not say
     *               what the player has (a class); world thread when it is set
     */
    public record Ask(@Nonnull StatContribution row, @Nonnull String rest, @Nullable Ref<EntityStore> player) {
    }

    /** Names the givers whose keys one engine writes. */
    @FunctionalInterface
    public interface Namer {

        /** The giver asked for, or null to leave it to a shorter prefix's namer and then to "Something else". */
        @Nullable
        Giver name(@Nonnull Ask ask);
    }

    /** Says what put an effect on a player where the effect's own file names nothing. */
    @FunctionalInterface
    public interface EffectSource {

        /** The giver that puts the effect {@code effectId} on, or null when it is not known to be one of this mod's. */
        @Nullable
        Giver of(@Nonnull String effectId);
    }

    private static final RegistryLedger<Namer> NAMERS = new RegistryLedger<>("stat givers");

    private static final RegistryLedger<EffectSource> EFFECT_SOURCES = new RegistryLedger<>("effect givers");

    private static final WarnOnce FAILURES = new WarnOnce();

    private static final String NAMER = "namer:";

    private static final String SOURCE = "effect:";

    private StatGivers() {
    }

    /**
     * Name every giver whose key starts with {@code prefix} (the separator included, {@code "mymod:"}); {@code owner} is
     * the mod asking, for the log. Once, at setup; the same prefix again replaces its namer.
     */
    public static void register(@Nonnull String prefix, @Nonnull String owner, @Nonnull Namer namer) {
        NAMERS.put(prefix, owner, namer);
        FAILURES.forget(NAMER + RegistryLedger.normalize(prefix));
    }

    /**
     * Ask {@code source} what puts an effect on a player, for an effect whose own file writes no name. Once per
     * {@code owner}, at setup; the same owner again replaces its source.
     */
    public static void registerEffectSource(@Nonnull String owner, @Nonnull EffectSource source) {
        EFFECT_SOURCES.put(owner, owner, source);
        FAILURES.forget(SOURCE + RegistryLedger.normalize(owner));
    }

    /**
     * Who gives {@code row}; "Something else" for a key nobody claims. {@code player} is the one it is read off, or null.
     * Never throws.
     */
    @Nonnull
    public static Giver of(@Nonnull StatContribution row, @Nullable Ref<EntityStore> player) {
        String key = row.giver();
        List<String> claims = NAMERS.ids().stream().filter(prefix -> key.regionMatches(true, 0, prefix, 0,
                prefix.length())).sorted(Comparator.comparingInt(String::length).reversed()).toList();
        for (String prefix : claims) {
            Namer namer = NAMERS.get(prefix);
            try {
                Giver giver = namer == null ? null
                        : namer.name(new Ask(row, key.substring(prefix.length()), player));
                if (giver != null) {
                    return giver;
                }
            } catch (Throwable t) {
                NAMERS.recordFailure(prefix, String.valueOf(t.getMessage()));
                FAILURES.warn(NAMER + prefix, "[stats] the namer of the givers under '" + prefix
                        + "' failed, so a page names them as if it were not there", t);
            }
        }
        if (claims.isEmpty()) {
            int colon = key.indexOf(':');
            String mod = colon < 0 ? key : key.substring(0, colon + 1);
            FAILURES.warn("unclaimed:" + mod, "[stats] nobody names the giver '" + key + "', so a page shows it as "
                    + "something else: whoever writes '" + mod + "' keys names them through StatGivers.register");
        }
        return somethingElse();
    }

    /** What puts the effect {@code effectId} on, as the first source that knows it says; null when none does. */
    @Nullable
    static Giver effectGiver(@Nonnull String effectId) {
        for (String owner : EFFECT_SOURCES.ids()) {
            EffectSource source = EFFECT_SOURCES.get(owner);
            try {
                Giver giver = source == null ? null : source.of(effectId);
                if (giver != null) {
                    return giver;
                }
            } catch (Throwable t) {
                EFFECT_SOURCES.recordFailure(owner, String.valueOf(t.getMessage()));
                FAILURES.warn(SOURCE + owner, "[stats] '" + owner + "' could not say what puts an effect on, so a page "
                        + "names it as an effect alone", t);
            }
        }
        return null;
    }

    /** The giver nobody names. */
    @Nonnull
    static Giver somethingElse() {
        return Giver.of(GiverKind.OTHER, line("other"));
    }

    /** One of this package's lines. */
    @Nonnull
    static Message line(@Nonnull String key, @Nonnull Object... args) {
        return Msg.tr(PREFIX, key, args);
    }

    /** Forget every namer and source. Tests only. */
    static void clearForTests() {
        NAMERS.clear();
        EFFECT_SOURCES.clear();
    }
}
