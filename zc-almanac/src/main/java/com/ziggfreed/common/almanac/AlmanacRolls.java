package com.ziggfreed.common.almanac;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.almanac.asset.AlmanacEntryAsset;
import com.ziggfreed.common.almanac.asset.AlmanacRollAsset;
import com.ziggfreed.common.almanac.asset.AlmanacSectionAsset;
import com.ziggfreed.common.registry.RegistryLedger;
import com.ziggfreed.common.util.SafeLog;

/**
 * The title lists a mod supplies for an Almanac page's {@code Roll}: an open table of sources keyed by id, each
 * answering the title ids whose holders the roll names, highest first, so a ladder a mod keeps as rows (one title a
 * tier, the tiers an owner adds) reaches the roll with no title written in the page file. A roll names its source
 * ({@code { "Roll": { "Source": "<id>" } }}); while one answers, the roll reads its titles, and with none registered
 * under that id the roll reads its own {@code Titles} (the file list, the other way, which needs no code).
 *
 * <p>The library registers none (M513: nothing here needs a consumer). Backed by the shared registry ledger, as the
 * record sources are ({@link AlmanacRecords}): ids match without regard to case, a second registration of one id
 * replaces the first with the ledger's one warning, and a source that throws reads as no titles for that roll and
 * nobody else's ({@link #info} keeps its history). Asked on any thread, at every build of a page and every listing.
 */
public final class AlmanacRolls {

    /** What one source answers: the title ids, highest first. */
    @FunctionalInterface
    public interface Source {

        @Nonnull
        List<String> titles();
    }

    private static final RegistryLedger<Source> LEDGER = new RegistryLedger<>("almanac rolls");

    private AlmanacRolls() {
    }

    /** Register {@code source} under {@code id} for {@code owner}. Call at setup. */
    public static void register(@Nullable String id, @Nullable String owner, @Nullable Source source) {
        if (id == null || id.isBlank() || source == null) {
            return;
        }
        LEDGER.put(id, owner, source);
    }

    /** Whether anything answers for {@code id}. */
    public static boolean has(@Nullable String id) {
        return id != null && !id.isBlank() && LEDGER.isRegistered(id);
    }

    /** Every registered source's owner and failure history, by id (an admin read). */
    @Nonnull
    public static Map<String, RegistryLedger.RegistrationInfo> info() {
        return LEDGER.info();
    }

    /**
     * The titles {@code roll} names, highest first, each once (matched without case): its source's while one is
     * registered under the id it writes, else its own {@code Titles}; empty for no roll.
     */
    @Nonnull
    public static List<String> titlesOf(@Nullable AlmanacRollAsset roll) {
        if (roll == null) {
            return List.of();
        }
        String id = roll.source();
        Source source = has(id) ? LEDGER.get(id) : null;
        if (source == null) {
            return roll.titles();
        }
        try {
            List<String> answered = source.titles();
            Set<String> seen = new LinkedHashSet<>();
            List<String> out = new ArrayList<>();
            for (String title : answered == null ? List.<String>of() : answered) {
                if (title != null && !title.isBlank() && seen.add(title.trim().toLowerCase(Locale.ROOT))) {
                    out.add(title.trim());
                }
            }
            return List.copyOf(out);
        } catch (Throwable t) {
            LEDGER.recordFailure(id, t.getMessage());
            SafeLog.warn("[almanac] the roll source '" + id + "' failed: " + t.getMessage());
            return List.of();
        }
    }

    /**
     * Does any {@code Roll} on {@code page} name somebody now: a holder, online or not, of one of its titles? Any
     * thread. False for a page with no roll.
     */
    public static boolean anyNamed(@Nullable AlmanacEntryAsset page) {
        if (page == null) {
            return false;
        }
        for (AlmanacSectionAsset section : page.sections()) {
            for (String title : titlesOf(section.roll())) {
                if (!AlmanacTitles.holdersOf(title).isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Forget every source, for a test starting from nothing. */
    public static void clearForTests() {
        LEDGER.clear();
    }
}
