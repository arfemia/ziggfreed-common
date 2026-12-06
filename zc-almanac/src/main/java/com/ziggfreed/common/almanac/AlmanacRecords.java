package com.ziggfreed.common.almanac;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.registry.RegistryLedger;
import com.ziggfreed.common.ui.kit.DetailBlock;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.util.SafeLog;

/**
 * The records a mod supplies for an Almanac page's {@code Record} part: an open table of sources keyed by id, each
 * answering one viewer's record as the page kit's own records (a title, a line, blocks of labelled lines, a hint and a
 * row of buttons), which the Almanac paints itself. A page file names the source it shows
 * ({@code { "Record": { "Source": "<id>" } }}), so a mod adds a record to any page, its own or another's, with one
 * registration and never paints inside the Almanac.
 *
 * <p>The library registers one, the sample its own sample page reads ({@code AlmanacExampleRecord}); a page naming a
 * source no installed mod registers draws no record, and the Almanac audit names it (M513: nothing here needs a
 * consumer). Backed by the shared registry ledger, as the trainer's services are: ids match without regard
 * to case, a second registration of one id replaces the first with the ledger's one warning, and a source that throws
 * costs its own record and nobody else's ({@link #info} keeps its history). Asked on the viewer's world thread, once
 * per build of the page.
 */
public final class AlmanacRecords {

    /** Who is looking, and at which page: one source may serve several pages. The page's world thread. */
    public record Viewer(@Nonnull UUID player, @Nonnull String pageId, @Nullable Store<EntityStore> store,
            @Nullable Ref<EntityStore> ref) {

        public Viewer {
            Objects.requireNonNull(player, "player");
            Objects.requireNonNull(pageId, "pageId");
        }

        /** A viewer known by id alone (a test, or a reader with no live store). */
        @Nonnull
        public static Viewer of(@Nonnull UUID player, @Nonnull String pageId) {
            return new Viewer(player, pageId, null, null);
        }
    }

    /** One button under a record: its words and what it opens, in the shared destination vocabulary. */
    public record Action(@Nonnull Message label, @Nonnull Destination destination) {

        public Action {
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(destination, "destination");
        }
    }

    /**
     * One viewer's record, drawn under its heading: {@code title} in place of the page file's heading (null keeps the
     * file's), {@code meta} at the heading's end, {@code line} under it (null keeps the file's line), the
     * {@code blocks} of labelled lines (the kit's {@link DetailBlock}: a block's label, its caption, and each line's
     * words, value and tick), a {@code hint} under the blocks, and the {@code actions}, drawn as a row of buttons right
     * under the record (the first four).
     */
    public record Record(@Nullable Message title, @Nullable Message meta, @Nullable Message line,
            @Nonnull List<DetailBlock> blocks, @Nullable Message hint, @Nonnull List<Action> actions) {

        public Record {
            blocks = blocks == null ? List.of() : List.copyOf(blocks);
            actions = actions == null ? List.of() : List.copyOf(actions);
        }
    }

    /** What one source answers for one viewer: their record, or null to draw nothing for them. */
    @FunctionalInterface
    public interface Source {

        @Nullable
        Record read(@Nonnull Viewer viewer);
    }

    private static final RegistryLedger<Source> LEDGER = new RegistryLedger<>("almanac records");

    private AlmanacRecords() {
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
        return LEDGER.isRegistered(id);
    }

    /** Every registered source's owner and failure history, by id (an admin read). */
    @Nonnull
    public static Map<String, RegistryLedger.RegistrationInfo> info() {
        return LEDGER.info();
    }

    /**
     * {@code viewer}'s record from the source {@code id}, or null: no such source, it answers nothing for them, or it
     * threw (said once and kept in its history).
     */
    @Nullable
    public static Record read(@Nullable String id, @Nonnull Viewer viewer) {
        Source source = id == null || id.isBlank() ? null : LEDGER.get(id);
        if (source == null) {
            return null;
        }
        try {
            return source.read(viewer);
        } catch (Throwable t) {
            LEDGER.recordFailure(id, t.getMessage());
            SafeLog.warn("[almanac] the record source '" + id.trim() + "' failed: " + t.getMessage());
            return null;
        }
    }

    /** Forget every source, for a test starting from nothing. */
    public static void clearForTests() {
        LEDGER.clear();
    }
}
