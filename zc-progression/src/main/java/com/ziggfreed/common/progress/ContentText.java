package com.ziggfreed.common.progress;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.ContentArgs;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.util.NumberFormatter;

/**
 * What a piece of content is CALLED, carried on the runtime object the engines run.
 *
 * <p>The engines carry mechanics, not words, and that was fine for exactly as long as one mod owned
 * every catalogue. The moment two mods publish into one runtime, a shared surface walking the merged
 * catalogue has to be able to name every row - and whoever folded a row is the only one holding its
 * words. Carrying the words HERE, on the object every fold already builds, is what lets one text
 * source answer for content authored in any format rather than one source per format.
 *
 * <p><b>Keys, not sentences.</b> Every leaf is a localization key the player's own client resolves
 * in the player's own language; nothing on the server ever reads a locale. {@code displayName} and
 * {@code description} are the plain fallbacks for content whose key is not written yet - they reach
 * every player in the one language they were typed in, so anything shipping to players carries a key.
 * The one composed leaf is a STEP's line, which a fold may hand over already built from its own keys
 * (an authored step key included, resolved with the arguments its slots need); see
 * {@link #objective(String)} for why that is not a sentence and why it outranks the bare key.
 *
 * <p><b>Two keys per line, because most content has a convention.</b> An EXPLICIT key is what the
 * file literally says; a CONVENTION key is what a mod's own naming rule would call it
 * ({@code quest.<id>.title} and friends), so a pack ships localized titles through {@code .lang}
 * alone with no per-file edit. The explicit key wins when it resolves, the convention key next, the
 * plain fallback after that - and a NAME has one rung more, the first step's own line, so content
 * that wrote no name at all is still called something a player can act on; see {@link #title()}.
 * A row's OWN title line comes first of all when it ships: a key naming this one row apart from the
 * rest of its kind (a yearly copy's own year), passed over in silence when no catalogue carries it.
 *
 * <p>Arguments are bound ONCE, where the content is folded, because everything they can say is fixed
 * per row: the amount a step asks for, the thing it names. A caller that wants a localized argument
 * passes a nested {@link Message} and it stays one.
 */
public final class ContentText {

    /**
     * The empty argument list every unset args leaf points at.
     *
     * <p>It is declared BEFORE {@link #EMPTY} on purpose: static fields initialize in source order,
     * and {@link #EMPTY} builds an instance whose args leaves read this one. Declared after, it is
     * still null while that instance is being built, and the shared constant ends up carrying null
     * args whose two {@code @Nonnull} readers then throw.
     */
    private static final Object[] NO_ARGS = new Object[0];

    /** Nothing at all: every read answers null, which is the honest answer for content with no words. */
    public static final ContentText EMPTY = builder().build();

    @Nullable private final String titleKey;
    @Nullable private final String titleOwnKey;
    @Nullable private final String titleConventionKey;
    @Nullable private final String displayName;
    private final Supplier<Object[]> titleArgs;
    @Nullable private final String flavorKey;
    @Nullable private final String flavorConventionKey;
    @Nullable private final String description;
    private final Supplier<Object[]> flavorArgs;
    private final Map<String, String> objectiveKeys;
    private final Map<String, Supplier<Message>> objectiveLines;
    @Nullable private final String firstObjectiveId;
    private final Map<String, String> lore;

    private ContentText(@Nonnull Builder b) {
        this.titleKey = blankToNull(b.titleKey);
        this.titleOwnKey = blankToNull(b.titleOwnKey);
        this.titleConventionKey = blankToNull(b.titleConventionKey);
        this.displayName = blankToNull(b.displayName);
        this.titleArgs = b.titleArgs;
        this.flavorKey = blankToNull(b.flavorKey);
        this.flavorConventionKey = blankToNull(b.flavorConventionKey);
        this.description = blankToNull(b.description);
        this.flavorArgs = b.flavorArgs;
        this.objectiveKeys = Map.copyOf(b.objectiveKeys);
        // Insertion order is kept on purpose: the first line a fold stamped is the first step the
        // content asks for, and that step is what names the content when nothing else does.
        this.objectiveLines = Collections.unmodifiableMap(new LinkedHashMap<>(b.objectiveLines));
        // A fold may stamp a composed line per step, a key per step, or both, so the first step is
        // whichever of the two was stamped first rather than whichever map happens to be filled: a
        // fold that carries only keys still has a first step, and naming content after it is the
        // whole point of the rung.
        this.firstObjectiveId = !b.objectiveLines.isEmpty()
                ? b.objectiveLines.keySet().iterator().next()
                : (b.objectiveKeys.isEmpty() ? null : b.objectiveKeys.keySet().iterator().next());
        this.lore = Map.copyOf(b.lore);
    }

    /**
     * True when this carries nothing at all, a convention key or a row's own key included, so a
     * source can skip the row without resolving it. A fold stamps convention keys from every id, so
     * content folded with an id is never empty here even when nothing ships its keys; what it can
     * actually show is {@link #title()}'s and {@link #flavor()}'s answer, and an unshipped convention
     * or own key alone answers null there.
     */
    public boolean isEmpty() {
        return titleKey == null && titleOwnKey == null && titleConventionKey == null
                && displayName == null && flavorKey == null && flavorConventionKey == null && description == null
                && objectiveKeys.isEmpty() && objectiveLines.isEmpty() && lore.isEmpty();
    }

    /**
     * What this content is called, or null when it carries no name at all.
     *
     * <p>The ladder: the row's own key that resolves (a line naming this one row apart from the rest
     * of its kind, such as a yearly copy's own year, so it outranks even the explicit key the copies
     * share; unshipped, it is passed over and never painted), an explicit key that resolves, a
     * convention key that resolves, the plain name, then <b>the first step's own line</b> - what
     * content whose author wrote neither key nor name (a generated entry, a file with no
     * {@code Text} block) reads as ("Mine 10 Iron Ore"), the same words its step list opens with -
     * and last the explicit key exactly as written. The step rung sits BEFORE the written
     * key because a player reads the first and only a translator the second: a sentence about the
     * work is a name they can act on, a key is not. The written key survives as the last resort
     * for content with no steps, where it is still the one thing a screenshot can be traced from.
     */
    @Nullable
    public Message title() {
        if (titleOwnKey != null && ContentKeys.known(titleOwnKey)) {
            return ContentKeys.tr(titleOwnKey, titleArgs.get());
        }
        Object[] titleNow = titleArgs.get();
        Message name = resolved(titleKey, titleConventionKey, displayName, titleNow);
        if (name != null) {
            return name;
        }
        Message firstStep = firstObjectiveId == null ? null : objective(firstObjectiveId);
        return firstStep != null ? firstStep : written(titleKey, titleNow);
    }

    /**
     * What this content is called, falling back to its own id written out.
     *
     * <p>For a reader that has to say SOMETHING: a moment announcing an achievement or a quest reads
     * far better naming an id than going silent, which is what a null title would cost it.
     */
    @Nonnull
    public Message titleOr(@Nonnull String id) {
        Message title = title();
        return title != null ? title : Msg.raw(id);
    }

    /**
     * The line under the title, or null: an explicit key that resolves, a convention key that
     * resolves, the plain description, then the explicit key exactly as written. No step rung here
     * - a step is a name for content with none, not a description of it - and an unfilled
     * CONVENTION key answers null rather than painting itself, because most content has no line
     * under its title at all and that is what a missing convention key means.
     */
    @Nullable
    public Message flavor() {
        Object[] flavorNow = flavorArgs.get();
        Message line = resolved(flavorKey, flavorConventionKey, description, flavorNow);
        return line != null ? line : written(flavorKey, flavorNow);
    }

    /**
     * What one step is called: the line the fold composed for it when there is one, else the
     * authored key, else null.
     *
     * <p>Nothing is INVENTED here - this carries words, it does not write them. But a fold that
     * already knows how its own steps read is the one layer that can say so, and a step with no line
     * at all renders as a generic "unnamed step" on every shared surface at once, which is what the
     * player sees while the content file still reads as perfectly correct. So a fold may hand over a
     * composed line, and it hands over a SUPPLIER because whatever composes it is often installed
     * later in a boot than the catalogue is folded. A supplier that throws, or that answers null
     * because it has nothing to say yet, costs its own line and nothing else: the authored key takes
     * over exactly as if no line had been offered.
     *
     * <p>The composed line is asked FIRST, unlike the title ladder, because it is not a rival to
     * the authored key - it is the fold's fuller reading of the same authorship. A fold's composer
     * resolves the step's own key itself, WITH the arguments the key's slots need (a hand-in's
     * character name, a kill or collect count) and any wrapping the step declares; this seam holds
     * no per-step arguments, so resolving a parameterized key here paints its {@code {0}} literally
     * on every shared surface at once. The bare key resolution is the fallback, for the step whose
     * fold composed nothing.
     */
    @Nullable
    public Message objective(@Nonnull String objectiveId) {
        Supplier<Message> line = objectiveLines.get(objectiveId);
        if (line != null) {
            try {
                Message composed = line.get();
                if (composed != null) {
                    return composed;
                }
            } catch (Throwable composerFailed) {
                // Costs its own line, never the screen.
            }
        }
        String key = objectiveKeys.get(objectiveId);
        return key == null ? null : ContentKeys.tr(key);
    }

    /** The authored narrative for a lifecycle state, or null when this content wrote none. */
    @Nullable
    public Message lore(@Nonnull String state) {
        String raw = lore.get(state);
        return raw == null || raw.isEmpty() ? null : Msg.raw(raw);
    }

    /**
     * What binds the title key's numbered slots, already expanded - for a surface that resolves the
     * key itself rather than taking the {@link #title()} message. A copy, so nothing can rewrite
     * what a fold decided.
     */
    @Nonnull
    public Object[] titleArgs() {
        return titleArgs.get().clone();
    }

    /** What binds the flavor key's numbered slots, on the same terms. */
    @Nonnull
    public Object[] flavorArgs() {
        return flavorArgs.get().clone();
    }

    /** The explicit title key exactly as authored, for a surface that wants the key rather than the text. */
    @Nullable
    public String titleKey() {
        return titleKey;
    }

    /**
     * The key naming this one row apart from the rest of its kind (a yearly copy's own year), or null
     * when its fold named none. It titles the row only once a catalogue ships it.
     */
    @Nullable
    public String titleOwnKey() {
        return titleOwnKey;
    }

    /** The key this content's own naming rule would title it by, or null when its fold named none. */
    @Nullable
    public String titleConventionKey() {
        return titleConventionKey;
    }

    /** The key this content's own naming rule would give the line under its title, or null. */
    @Nullable
    public String flavorConventionKey() {
        return flavorConventionKey;
    }

    /** Does the loaded catalogue ship the row's own title key, the explicit one or the convention one? */
    public boolean titleKeyShipped() {
        return (titleOwnKey != null && ContentKeys.known(titleOwnKey))
                || (titleKey != null && ContentKeys.known(titleKey))
                || (titleConventionKey != null && ContentKeys.known(titleConventionKey));
    }

    /**
     * The key a surface should ask a client to resolve for this content's NAME, or null when there
     * is none: the row's own key when it resolves, else the explicit key when it does, else the
     * convention key when it does, else the explicit key as written. An own or convention key that
     * ships nowhere is never handed over: a fold derives a convention key from every id (and a
     * yearly copy's own key from its id), so content named only by a DisplayName would reach a
     * reader of null (which falls back to the name it knows) as a raw, untranslatable key. Handing a key
     * rather than a {@link Message} is what an offer listing wants, since it carries keys across
     * to whatever paints it.
     */
    @Nullable
    public String resolvableTitleKey() {
        if (titleOwnKey != null && ContentKeys.known(titleOwnKey)) {
            return titleOwnKey;
        }
        if (titleKey != null && ContentKeys.known(titleKey)) {
            return titleKey;
        }
        if (titleConventionKey != null && ContentKeys.known(titleConventionKey)) {
            return titleConventionKey;
        }
        return titleKey;
    }

    /**
     * The shared head of both ladders: an explicit key that resolves, then a convention key that
     * resolves, then the plain fallback; null when none of the three has anything to say.
     */
    @Nullable
    private static Message resolved(@Nullable String explicitKey, @Nullable String conventionKey,
            @Nullable String raw, @Nonnull Object[] args) {
        if (explicitKey != null && ContentKeys.known(explicitKey)) {
            return ContentKeys.tr(explicitKey, args);
        }
        if (conventionKey != null && ContentKeys.known(conventionKey)) {
            return ContentKeys.tr(conventionKey, args);
        }
        return raw == null ? null : Msg.raw(raw);
    }

    /**
     * The last rung of both ladders: the EXPLICIT key handed over exactly as the file wrote it, or
     * null when the file wrote none.
     *
     * <p>A row on a server whose translation has not landed yet then paints the key rather than
     * nothing at all, which is a thing somebody reading a screenshot or a support log can trace
     * back to the file it came from; a blank is not. The convention key is deliberately NOT painted
     * this way: nobody wrote it, a fold derived it from the id, so its absence from every catalogue
     * is the ordinary state of content with nothing to say there, not a translation that went
     * missing.
     */
    @Nullable
    private static Message written(@Nullable String explicitKey, @Nonnull Object[] args) {
        return explicitKey == null ? null : ContentKeys.tr(explicitKey, args);
    }

    @Nullable
    private static String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /**
     * An authored {@code TextArgs} list bound to concrete values, with the shared schema's one
     * sentinel answered.
     *
     * <p>A whole ladder of content is usually ONE translated line with each rung supplying its own
     * number, so a key resolved WITHOUT its args renders that line with an empty slot on every rung
     * at once while the content file still reads as perfectly correct. {@code @amount} is grouped
     * for readability and passed raw, since a digit needs no translating; anything else an author
     * wrote is passed through exactly as typed, so a sentinel nothing answers shows up in the line
     * instead of leaving a blank nobody can diagnose.
     */
    @Nonnull
    public static Object[] amountArgs(@Nullable List<String> authored, long amount) {
        return ContentArgs.expand(authored, sentinel ->
                ContentTextAsset.ARG_AMOUNT.equals(sentinel)
                        ? NumberFormatter.grouped(amount) : null);
    }

    /**
     * {@link #amountArgs} as a reading asked again on every use when an argument reads the live world
     * ({@link ContentArgs#isLive}: a creature's spawn places), else as the one answer, so a place a
     * quest names follows the spawn assets as they load and reload and never freezes the fold's moment.
     */
    @Nonnull
    public static Supplier<Object[]> lazyArgs(@Nullable List<String> authored, long amount) {
        List<String> words = authored == null ? List.of() : List.copyOf(authored);
        if (words.stream().noneMatch(ContentArgs::isLive)) {
            Object[] fixed = amountArgs(words, amount);
            return () -> fixed;
        }
        return () -> amountArgs(words, amount);
    }

    @Nonnull
    public static Builder builder() {
        return new Builder();
    }

    /** Assembles a {@link ContentText}; every leaf is optional and an unset one simply reads null. */
    public static final class Builder {

        @Nullable private String titleKey;
        @Nullable private String titleOwnKey;
        @Nullable private String titleConventionKey;
        @Nullable private String displayName;
        private Supplier<Object[]> titleArgs = () -> NO_ARGS;
        @Nullable private String flavorKey;
        @Nullable private String flavorConventionKey;
        @Nullable private String description;
        private Supplier<Object[]> flavorArgs = () -> NO_ARGS;
        private final Map<String, String> objectiveKeys = new LinkedHashMap<>();
        private final Map<String, Supplier<Message>> objectiveLines = new LinkedHashMap<>();
        private final Map<String, String> lore = new LinkedHashMap<>();

        private Builder() {
        }

        /** The key the content file literally names for the title. */
        @Nonnull
        public Builder titleKey(@Nullable String titleKey) {
            this.titleKey = titleKey;
            return this;
        }

        /**
         * The key naming this one row apart from the rest of its kind (a yearly copy's own year): it
         * outranks even the explicit key once a catalogue ships it, and is passed over until then.
         */
        @Nonnull
        public Builder titleOwnKey(@Nullable String ownKey) {
            this.titleOwnKey = ownKey;
            return this;
        }

        /** The key this content's own naming rule would use for the title. */
        @Nonnull
        public Builder titleConventionKey(@Nullable String conventionKey) {
            this.titleConventionKey = conventionKey;
            return this;
        }

        /** The plain name to fall back on while a key is being written. */
        @Nonnull
        public Builder displayName(@Nullable String displayName) {
            this.displayName = displayName;
            return this;
        }

        /** What binds the title key's {@code {0}/{1}/...} slots, already expanded. */
        @Nonnull
        public Builder titleArgs(@Nullable Object[] titleArgs) {
            Object[] fixed = titleArgs == null ? NO_ARGS : titleArgs.clone();
            this.titleArgs = () -> fixed;
            return this;
        }

        /** What binds the title key's slots, asked again on every read (see {@link #lazyArgs}). */
        @Nonnull
        public Builder titleArgsLater(@Nonnull Supplier<Object[]> titleArgs) {
            this.titleArgs = titleArgs;
            return this;
        }

        @Nonnull
        public Builder flavorKey(@Nullable String flavorKey) {
            this.flavorKey = flavorKey;
            return this;
        }

        @Nonnull
        public Builder flavorConventionKey(@Nullable String conventionKey) {
            this.flavorConventionKey = conventionKey;
            return this;
        }

        /** The plain description to fall back on while a key is being written. */
        @Nonnull
        public Builder description(@Nullable String description) {
            this.description = description;
            return this;
        }

        /** What binds the flavor key's {@code {0}/{1}/...} slots, already expanded. */
        @Nonnull
        public Builder flavorArgs(@Nullable Object[] flavorArgs) {
            Object[] fixed = flavorArgs == null ? NO_ARGS : flavorArgs.clone();
            this.flavorArgs = () -> fixed;
            return this;
        }

        /** What binds the flavor key's slots, asked again on every read (see {@link #lazyArgs}). */
        @Nonnull
        public Builder flavorArgsLater(@Nonnull Supplier<Object[]> flavorArgs) {
            this.flavorArgs = flavorArgs;
            return this;
        }

        /** The key one step is named by. A blank id or key is ignored rather than stored. */
        @Nonnull
        public Builder objectiveKey(@Nullable String objectiveId, @Nullable String key) {
            if (objectiveId != null && !objectiveId.isBlank() && key != null && !key.isBlank()) {
                objectiveKeys.put(objectiveId.trim(), key.trim());
            }
            return this;
        }

        /**
         * The line one step reads with, composed by the fold (its authored key resolved with its
         * arguments, or a generated sentence for a step that authored none) and asked for on
         * demand. A blank id or a null supplier is ignored rather than stored.
         *
         * <p>Stamp the steps in AUTHORED order: the first one stamped is the step content with no
         * name of its own is titled by ({@link ContentText#title()}).
         */
        @Nonnull
        public Builder objectiveLine(@Nullable String objectiveId, @Nullable Supplier<Message> line) {
            if (objectiveId != null && !objectiveId.isBlank() && line != null) {
                objectiveLines.put(objectiveId.trim(), line);
            }
            return this;
        }

        /** The narrative this content reads with in one lifecycle state, as authored. */
        @Nonnull
        public Builder lore(@Nullable String state, @Nullable String text) {
            if (state != null && !state.isBlank() && text != null && !text.isEmpty()) {
                lore.put(state.trim(), text);
            }
            return this;
        }

        @Nonnull
        public ContentText build() {
            return new ContentText(this);
        }
    }
}
