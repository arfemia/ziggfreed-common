package com.ziggfreed.common.track.tree;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonValue;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.BoolParamValue;
import com.hypixel.hytale.protocol.DoubleParamValue;
import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.protocol.IntParamValue;
import com.hypixel.hytale.protocol.LongParamValue;
import com.hypixel.hytale.protocol.ParamValue;
import com.hypixel.hytale.protocol.StringParamValue;
import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.effect.EffectPresence;
import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.factor.FactorTraits;
import com.ziggfreed.common.factor.Volatility;
import com.ziggfreed.common.i18n.LangCatalog;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.proc.CounterAsset;
import com.ziggfreed.common.proc.CounterConfig;
import com.ziggfreed.common.proc.ProcOwnerLayers;
import com.ziggfreed.common.proc.SenseAsset;
import com.ziggfreed.common.proc.SenseConfig;
import com.ziggfreed.common.progress.gate.GateClause;
import com.ziggfreed.common.progress.gate.GateEvaluator;
import com.ziggfreed.common.progress.gate.GateRuntime;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.ServerWideGates;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.pick.TrackPickOwnerLayers;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.util.ZigScheduler;

/**
 * What a pick gives at a rank, as lines of name and value read from its data: the one reading every surface shows
 * (the tree's panel, its Choose screen, a trainer's lesson, a reward's chip), so a talent, mastery or knack shows
 * its numbers the day its file is written.
 *
 * <p>Three readings, in order. Its own {@code Grants} ({@link TreeGrants}, summed over the rank). Every number in
 * any id-keyed data file an owner may edit ({@link OwnerFileBindings}: procs, held effects, senses, counters,
 * pockets, and any store another mod registers) that is KNOWN to be the pick's at the rank. And what each registered
 * {@link Source} adds (a consumer's own kind, such as the MMO's ability mods).
 *
 * <p><b>Known, never guessed.</b> A number shows only where the reading can tell it is this pick's, at this rank,
 * and shows nothing anywhere else. The gates over a number (the file's {@code Requires}, any {@code Requires}
 * nested above it, and the {@code Conditions} of a roll or a pool's entry above it) are read with the engine's own
 * {@link GateSpec} and {@link FactorCondition}: each factor they ask
 * is this pick's rank, a reading every player shares now (a mod installed, a feature switched on: read once), a
 * player's own (another pick, a level, a permission, a quest: {@link Volatility#PLAYER} in its {@code Factors}
 * files), or a reading of the moment (what is held, a counter's stacks). A number belongs to the pick when the
 * gates shut at rank 0 whatever else holds, and open at the rank for EVERY reading of the player's own (some
 * moment then opens them): a file that also needs another pick, or one that runs only while this pick is untaken,
 * never shows. A formula ({@link FactorFormula}, worked by the engine's own {@code evaluate}) shows when its only
 * terms are this pick's rank and the gates over it open at the rank; one with any other term (a level, a stat,
 * another pick) never shows.
 *
 * <p><b>Felt, never the file's own bookkeeping.</b> A number shows only when what it is ABOUT is something a player
 * meets: a thing that by itself gives, takes or shows something ({@link Felt}). An effect put on for a while that a
 * player cannot tell is on (a mark, or a bonus with no look: {@link EffectPresence}), a counter whose stacks give
 * nothing ({@link CounterAsset#givesPerStack()}), taking off an effect the pick's own files put on, and the reach of an
 * entry that does nothing but such things are how the file works, so none of their numbers shows. The one of them that
 * can matter to a player is a time to play by (the seconds a hidden mark gives them to act), and only its file knows
 * what that time is for: a number whose object writes a lang key beside it, its own name with {@code Key} after
 * ({@code Duration} and {@code DurationKey}, {@code After} and {@code AfterKey}), reads under that key's words,
 * whatever it is about.
 *
 * <p><b>Labels.</b> Any other number reads only where its store labels it: the key
 * {@code ziggfreedcommon.numbers.<store>.<path>}, where {@code <store>} is the owner file's binding id in lower case
 * with {@code .json} dropped and every other mark an underscore ({@code ziggfreedcommon/procs.json} is
 * {@code ziggfreedcommon_procs}), and {@code <path>} the dotted field names in lower case, array places dropped (a
 * proc's {@code Cooldown.Seconds} is {@code cooldown.seconds}). Each switch its own object writes true (not the
 * file's own, and never {@code Enabled}) joins the path in name order, so a form that changes what the number means
 * ({@code ByAmount}, {@code OnSelf}, {@code PerTarget}) reads only through its own label and a form nobody labels
 * reads nothing; an {@code Amount} paid every so often (an {@code Every} beside it) joins {@code .every} the same way.
 * Then, on the number as it is printed (rounded, a share as a percent): a 0 reads only through {@code <label>.zero}
 * (a count where 0 means every one), a negative only through {@code <label>.negative} (bound as its size), words
 * shipped under {@code <label>.percent} read a share (0.25) as a percent (25), and one of {@link #LEAST_FELT} or less
 * reads nothing (a quarter of a second is a file's own inner beat). Words shipped under {@code <label>.one_in} read a
 * percent (0.125) as the whole number N of "1 in N" (800), for a chance too small to say as a percent, so they have no
 * such floor. A file that names a label (a roll's {@code ChanceKey}) writes it without any of these suffixes. When the number's own object names a {@code Stat}, that stat's
 * name is {@code {1}} and the number as that stat's own line ("Damage: +6%") {@code {2}}, a label ending in the stat's
 * id in lower case wins over the plain one (a stat whose rise is a player's good in other words), and a stat nobody
 * named has no line. A pack or a third party labels its own store by shipping keys; a store nobody labels is never
 * read.
 *
 * <p><b>Two numbers under the same words.</b> When a pick's files give two different numbers that would read under
 * the very same words, nothing on the line says which is which: the one the pick's rank moves shows alone (what the
 * next point buys), and when neither moves, or more than one does, none shows. The same number twice shows once
 * ({@link #apart}).
 *
 * <p><b>Cost.</b> The index of files by the picks they name is built on the library's scheduler once the server has
 * booted and again after any store or text changes, only from the stores that carry a label, and swapped in whole
 * once no store moved while it was read. A paint never builds it and never waits for it: until it is ready, and in
 * the moment after a change, a page shows the pick's own {@code Grants} and the {@link Source}s, and nothing from
 * the files.
 */
public final class PickNumbers {

    /** Lines another mod adds for a pick at a rank. */
    @FunctionalInterface
    public interface Source {

        /** What {@code pickId} gives at {@code rank} that this mod alone can read; empty for nothing. */
        @Nonnull
        List<Message> lines(@Nonnull String pickId, int rank);
    }

    /**
     * One number a file holds for a pick at a rank: its dotted path (forms included), its value, its object's stat, the
     * lang key its own object words it by (null for its store's label), and whether the pick's rank moves it.
     */
    record Leaf(@Nonnull String path, double value, @Nullable String stat, @Nullable String words, boolean moves) {

        Leaf(@Nonnull String path, double value, @Nullable String stat) {
            this(path, value, stat, null, false);
        }
    }

    /** One line read for a pick, and whether the pick's rank moves its number. */
    record Line(@Nonnull Message message, boolean moves) {
    }

    /** What the things a file names are to a player: does each give, take or show something by itself? */
    interface Felt {

        /** Can a player tell that the effect {@code effectId} is on them or on a foe? */
        boolean effect(@Nonnull String effectId);

        /**
         * Does the effect {@code effectId} a held effect keeps on give its holder anything? A bonus with no look counts
         * here: it is what the pick gives for as long as it is held, not a moment nobody sees pass.
         */
        default boolean held(@Nonnull String effectId) {
            return effect(effectId);
        }

        /** Does a stack of the counter {@code counterId} itself give something? */
        boolean stack(@Nonnull String counterId);

        /** Do the pick's own files put the effect {@code effectId} on? */
        boolean own(@Nonnull String effectId);
    }

    /** The live answers, over the effects ({@code own}, lower-cased) a pick's files put on. */
    private record LiveFelt(@Nonnull Set<String> own) implements Felt {

        @Override
        public boolean effect(@Nonnull String effectId) {
            return EffectPresence.perceived(effectId);
        }

        @Override
        public boolean held(@Nonnull String effectId) {
            return EffectPresence.changes(effectId);
        }

        @Override
        public boolean stack(@Nonnull String counterId) {
            CounterAsset counter = CounterConfig.getInstance().resolve(counterId);
            return counter != null && counter.givesPerStack();
        }

        @Override
        public boolean own(@Nonnull String effectId) {
            return own.contains(effectId.trim().toLowerCase(Locale.ROOT));
        }
    }

    /** What a gate's factor is to the reading, besides the asked pick's own rank. */
    enum Scope {
        /** The same for every player now (a mod installed, a feature on): read once. */
        SERVER,
        /** A player's own, kept between moments (another pick, a level, a permission): must hold for every one. */
        PLAYER,
        /** Of the moment (what is held, a counter's stacks): some moment opens it. */
        MOMENT
    }

    /** How the reading sorts a gate's factors and reads a server-wide one: the live vocabulary, or a test's. */
    interface Vocabulary {

        @Nonnull
        Scope scope(@Nonnull String factorId);

        /** A server-wide factor's reading now, or null when it reads nothing. */
        @Nullable
        Double server(@Nonnull String factorId, @Nullable String param);
    }

    /** The live vocabulary: picks, then the factors' own {@code Factors} files and features. */
    static final Vocabulary LIVE = new Vocabulary() {

        @Nonnull
        @Override
        public Scope scope(@Nonnull String factorId) {
            if (TRACK_PICK.equalsIgnoreCase(factorId)) {
                return Scope.PLAYER;
            }
            if (ServerWideGates.sameForEveryone(factorId)) {
                return Scope.SERVER;
            }
            return FactorTraits.of(factorId).volatility() == Volatility.PLAYER ? Scope.PLAYER : Scope.MOMENT;
        }

        @Nullable
        @Override
        public Double server(@Nonnull String factorId, @Nullable String param) {
            return GateRuntime.vocabulary().resolve(factorId, FactorContext.builder().param(param).build());
        }
    };

    /** The factor a rank reads through. */
    static final String TRACK_PICK = "ziggfreedcommon:track_pick";

    /** The full prefix of a number's label. */
    static final String LABEL = "ziggfreedcommon.numbers.";

    /** The suffix of a label that reads a share as a percent. */
    static final String PERCENT = ".percent";

    /** The suffix of a label that reads a percent as the N of "1 in N". */
    static final String ONE_IN = ".one_in";

    /** The suffix of the label a 0 reads through. */
    static final String ZERO = ".zero";

    /** The suffix of the label a negative reads through. */
    static final String NEGATIVE = ".negative";

    /** What a number's name ends in where its object names the lang key it reads under ({@code DurationKey}). */
    static final String WORDS = "Key";

    /** The most readings the gates over one number are tried at; a gate past it shows nothing. */
    static final int MOST_TRIES = 4096;

    /**
     * The most a printed number may be, in its label's own unit (seconds, blocks, percent), and still be a file's inner
     * beat, nothing a player can tell apart from none. An amount of a stat has no such floor: a fifth of a point is
     * felt on a pool of ten.
     */
    static final double LEAST_FELT = 0.25;

    /** How long a build waits after what asked for it, so a run of store loads reads once, in milliseconds. */
    private static final long SETTLE_MS = 250L;

    /** The counters' own store, as a label's segment. */
    private static final String COUNTERS = store(ProcOwnerLayers.COUNTERS_BINDING);

    /** The senses' own store, as a label's segment. */
    private static final String SENSES = store(ProcOwnerLayers.SENSES_BINDING);

    private static final List<Source> SOURCES = new CopyOnWriteArrayList<>();

    /** One labelled store's file that names a pick: the store, the file's id there, and the file as it stands. */
    private record Entry(@Nonnull String store, @Nonnull String id, @Nonnull BsonDocument doc) {
    }

    /**
     * The files that name each pick, by the pick's lower-cased id, and the clocks it was read at: the stores'
     * generation, the count of bindings, and the language catalogue itself (the engine hands out the same map until a
     * load changes it, so its identity tells a reload).
     */
    private record Index(long generation, int bindings, @Nullable Map<String, String> labels,
            @Nonnull Map<String, List<Entry>> byPick) {
    }

    /** What a paint reads while no index stands for the stores as they are now. */
    private static final Index NOT_READY = new Index(-2L, -1, null, Map.of());

    @Nullable
    private static volatile Index index;

    /** Has the server booted? No index is built before every store has loaded. */
    private static volatile boolean booted;

    /** Is a reading asked for and not begun? */
    private static final AtomicBoolean ASKED = new AtomicBoolean();

    private PickNumbers() {
    }

    /** Add a {@link Source}; its lines follow the data's. */
    public static void register(@Nonnull Source source) {
        SOURCES.add(source);
    }

    /** What {@code pickId} gives taken {@code rank} times, as lines in order; empty for nothing or no rank. */
    @Nonnull
    public static List<Message> lines(@Nonnull String pickId, int rank) {
        List<Message> out = new ArrayList<>();
        if (rank <= 0 || pickId.isBlank()) {
            return out;
        }
        TrackPickAsset asset = TrackPageRead.LIVE.asset(pickId);
        if (asset != null) {
            out.addAll(TreeGrants.lines(asset.grants(), rank));
        }
        List<Line> read = new ArrayList<>();
        List<Entry> entries = index().byPick().getOrDefault(pickKey(pickId), List.of());
        Felt felt = new LiveFelt(putOn(entries));
        for (Entry entry : entries) {
            boolean tally = COUNTERS.equals(entry.store()) && !felt.stack(entry.id());
            for (Leaf leaf : leaves(entry.doc(), pickId, rank, LIVE, felt, tally)) {
                Message line = leaf.path().equals("seconds") && SENSES.equals(entry.store()) && !runsItsSeconds(entry.id())
                        ? null : label(entry.store(), leaf);
                if (line != null) {
                    read.add(new Line(line, leaf.moves()));
                }
            }
        }
        for (Source source : SOURCES) {
            try {
                for (Message line : source.lines(pickId, rank)) {
                    read.add(new Line(line, false));
                }
            } catch (RuntimeException e) {
                SafeLog.warn("[numbers] a source could not read " + pickId + ": " + e.getMessage());
            }
        }
        out.addAll(apart(read));
        return out;
    }

    /** Does the sense {@code id}, cast, show for its {@code Seconds} ({@link SenseAsset#runsItsSeconds()})? */
    private static boolean runsItsSeconds(@Nonnull String id) {
        SenseAsset sense = SenseConfig.getInstance().resolve(id);
        return sense != null && sense.runsItsSeconds();
    }

    /** Every effect {@code entries} put on (an {@code Effect} field, never a condition's), lower-cased. */
    @Nonnull
    private static Set<String> putOn(@Nonnull List<Entry> entries) {
        Set<String> out = new HashSet<>();
        for (Entry entry : entries) {
            putOn(entry.doc(), out);
        }
        return out;
    }

    private static void putOn(@Nonnull BsonValue node, @Nonnull Set<String> out) {
        if (node.isArray()) {
            for (BsonValue each : node.asArray()) {
                putOn(each, out);
            }
        } else if (node.isDocument()) {
            String effect = Reading.text(node.asDocument(), "Effect");
            if (effect != null) {
                out.add(effect.trim().toLowerCase(Locale.ROOT));
            }
            for (BsonValue value : node.asDocument().values()) {
                putOn(value, out);
            }
        }
    }

    /**
     * {@code lines} without the ones a player could not tell apart: of those that read the very same words, the same
     * number is one line; different numbers leave the one the pick's rank moves, and none when no rank moves any or it
     * moves them to different numbers (nothing on them says which file each is from).
     */
    @Nonnull
    static List<Message> apart(@Nonnull List<Line> lines) {
        Map<String, List<Line>> alike = new LinkedHashMap<>();
        for (Line line : lines) {
            alike.computeIfAbsent(spoken(line.message().getFormattedMessage(), false), k -> new ArrayList<>())
                    .add(line);
        }
        List<Message> out = new ArrayList<>();
        for (List<Line> group : alike.values()) {
            Message one = one(group);
            if (one == null) {
                one = one(group.stream().filter(Line::moves).toList());
            }
            if (one != null) {
                out.add(one);
            }
        }
        return out;
    }

    /** The one line {@code group} is when every line of it reads the same number, else null. */
    @Nullable
    private static Message one(@Nonnull List<Line> group) {
        Set<String> numbers = new HashSet<>();
        for (Line line : group) {
            numbers.add(spoken(line.message().getFormattedMessage(), true));
        }
        return numbers.size() == 1 ? group.get(0).message() : null;
    }

    /**
     * What a message says in the probe language, as one key two messages can be compared by: its text (a translation's
     * authored value, so two keys worded alike are alike), then its params in name order, the numbers only with
     * {@code numbers}.
     */
    @Nonnull
    private static String spoken(@Nonnull FormattedMessage message, boolean numbers) {
        StringBuilder out = new StringBuilder("(");
        if (message.rawText != null) {
            out.append(message.rawText);
        } else if (message.messageId != null) {
            String value = LangCatalog.value(message.messageId);
            out.append(value == null ? message.messageId : value);
        }
        if (message.params != null) {
            for (Map.Entry<String, ParamValue> param : new TreeMap<>(message.params).entrySet()) {
                if (param.getValue() instanceof StringParamValue text) {
                    out.append('|').append(text.value);
                } else if (numbers) {
                    out.append('|').append(number(param.getValue()));
                }
            }
        }
        if (message.messageParams != null) {
            for (FormattedMessage param : new TreeMap<>(message.messageParams).values()) {
                if (numbers || !Msg.isNumber(param)) {
                    out.append('|').append(spoken(param, numbers));
                }
            }
        }
        if (message.children != null) {
            for (FormattedMessage child : message.children) {
                out.append(spoken(child, numbers));
            }
        }
        return out.append(')').toString();
    }

    /** A number param's value, whatever width it was bound at. */
    @Nonnull
    private static String number(@Nonnull ParamValue param) {
        return switch (param) {
            case IntParamValue whole -> Integer.toString(whole.value);
            case LongParamValue whole -> Long.toString(whole.value);
            case DoubleParamValue decimal -> Double.toString(decimal.value);
            case BoolParamValue flag -> Boolean.toString(flag.value);
            default -> "";
        };
    }

    // ==================== the reading (pure) ====================

    /**
     * The numbers {@code doc} holds that are known to be {@code pickId}'s taken {@code rank} times (the class
     * javadoc's rules), in file order. A file or an object switched off ({@code "Enabled": false}) gives nothing; a
     * {@code Requires}, or a list of factor {@code Conditions}, is a gate, never a number. What is only the file's own bookkeeping by {@code felt} gives none
     * either, but a time its object words; {@code tally} says the whole file is about such a thing (a counter whose
     * stacks give nothing).
     */
    @Nonnull
    static List<Leaf> leaves(@Nonnull BsonDocument doc, @Nonnull String pickId, int rank,
            @Nonnull Vocabulary vocabulary, @Nonnull Felt felt, boolean tally) {
        List<Leaf> out = new ArrayList<>();
        if (rank > 0 && !pickId.isBlank()) {
            new Reading(pickKey(pickId), rank, vocabulary, felt, tally, out)
                    .walk(doc, "", true, List.of(), Standing.OPEN);
        }
        return out;
    }

    /** What the gates over a number say of it: whether they open at the rank, and whether only the pick opens them. */
    private record Standing(boolean runs, boolean mine) {

        static final Standing OPEN = new Standing(true, false);

        static final Standing SHUT = new Standing(false, false);
    }

    /** A number worked out at the rank, and whether the rank moves it. */
    private record Worked(double value, boolean moves) {
    }

    /** One walk of one file for one pick at one rank. */
    private record Reading(@Nonnull String pick, int rank, @Nonnull Vocabulary vocabulary, @Nonnull Felt felt,
            boolean tally, @Nonnull List<Leaf> out) {

        void walk(@Nonnull BsonDocument object, @Nonnull String path, boolean root, @Nonnull List<GateSpec> gates,
                @Nonnull Standing standing) {
            BsonValue enabled = object.get("Enabled");
            if (enabled != null && enabled.isBoolean() && !enabled.asBoolean().getValue()) {
                return;
            }
            BsonValue requires = object.get("Requires");
            boolean required = requires != null && requires.isDocument();
            boolean conditioned = asksFactors(object.get("Conditions"));
            if (required || conditioned) {
                List<GateSpec> above = new ArrayList<>(gates);
                if (required) {
                    above.add(decode(GateSpec.CODEC, requires.asDocument()));
                }
                if (conditioned) {
                    above.add(conditions(object.getArray("Conditions")));
                }
                if (above.contains(null)) {
                    return;
                }
                gates = above;
                standing = stand(gates);
                if (!standing.runs()) {
                    return;
                }
            }
            boolean quiet = tally || quiet(object, path);
            boolean idle = object.containsKey("Area") && idle(object, path);
            String stat = text(object, "Stat");
            String forms = root ? "" : forms(object);
            for (Map.Entry<String, BsonValue> field : object.entrySet()) {
                String key = field.getKey();
                if (key.startsWith("$") || key.equals("Requires") || conditioned && key.equals("Conditions")
                        || idle && key.equals("Area")) {
                    continue;
                }
                String at = (path.isEmpty() ? "" : path + ".") + key.toLowerCase(Locale.ROOT);
                BsonValue value = field.getValue();
                Worked worked = null;
                if (value.isNumber()) {
                    worked = standing.mine() ? new Worked(value.asNumber().doubleValue(), false) : null;
                } else if (value.isDocument()) {
                    if (isFormula(value.asDocument())) {
                        worked = formula(value.asDocument(), gates, standing);
                    } else {
                        walk(value.asDocument(), at, false, gates, standing);
                    }
                } else if (value.isArray()) {
                    for (BsonValue each : value.asArray()) {
                        if (each.isDocument()) {
                            walk(each.asDocument(), at, false, gates, standing);
                        }
                    }
                }
                String words = text(object, key + WORDS);
                if (worked != null && (!quiet || words != null)) {
                    String step = key.equals("Amount") && object.containsKey("Every") ? ".every" : "";
                    out.add(new Leaf(at + step + forms, worked.value(), stat, words, worked.moves()));
                }
            }
        }

        /**
         * Is {@code value} a list of factor conditions (a roll's or a pool entry's {@code Conditions}, all of which
         * must pass)? The engine's own entity conditions go by an {@code Id} and are no factor's, so a list of those
         * is not one.
         */
        private static boolean asksFactors(@Nullable BsonValue value) {
            if (value == null || !value.isArray() || value.asArray().isEmpty()) {
                return false;
            }
            for (BsonValue each : value.asArray()) {
                if (!each.isDocument() || text(each.asDocument(), "Factor") == null
                        || each.asDocument().containsKey("Id")) {
                    return false;
                }
            }
            return true;
        }

        /** {@code list} ({@link #asksFactors}) as the gate it is, or null when an entry cannot be read. */
        @Nullable
        private static GateSpec conditions(@Nonnull BsonArray list) {
            FactorCondition[] factors = new FactorCondition[list.size()];
            for (int i = 0; i < factors.length; i++) {
                factors[i] = decode(FactorCondition.CODEC, list.get(i).asDocument());
                if (factors[i] == null) {
                    return null;
                }
            }
            return GateSpec.of(factors, null, null, null, null, null, null);
        }

        /**
         * Is the group {@code object} about something a player never meets: a mark that shows and does nothing, a stack
         * that gives nothing, or taking off only what the pick's own files put on?
         */
        private boolean quiet(@Nonnull BsonDocument object, @Nonnull String path) {
            return switch (path.substring(path.lastIndexOf('.') + 1)) {
                case "counter" -> {
                    String of = text(object, "Of");
                    yield of != null && !felt.stack(of);
                }
                case "applyeffect" -> {
                    String effect = text(object, "Effect");
                    yield effect != null && !felt.effect(effect);
                }
                case "" -> {
                    String effect = text(object, "Effect");
                    yield effect != null && !felt.held(effect);
                }
                case "removeeffect" -> {
                    List<String> effects = texts(object, "Effects");
                    yield !effects.isEmpty() && texts(object, "Families").isEmpty()
                            && effects.stream().allMatch(felt::own);
                }
                default -> false;
            };
        }

        /** Does an entry with an {@code Area} do nothing to those it reaches but the file's own bookkeeping? */
        private boolean idle(@Nonnull BsonDocument entry, @Nonnull String path) {
            boolean some = false;
            for (Map.Entry<String, BsonValue> field : entry.entrySet()) {
                String key = field.getKey();
                BsonValue value = field.getValue();
                if (key.startsWith("$") || key.equals("Area") || key.equals("Requires")
                        || value.isBoolean() && !value.asBoolean().getValue()) {
                    continue;
                }
                if (!value.isDocument() || worded(value.asDocument())
                        || !quiet(value.asDocument(), path + "." + key.toLowerCase(Locale.ROOT))) {
                    return false;
                }
                some = true;
            }
            return some;
        }

        /** Does {@code object} word one of its own numbers ({@code Duration} by {@code DurationKey})? */
        private static boolean worded(@Nonnull BsonDocument object) {
            for (String key : object.keySet()) {
                if (text(object, key + WORDS) != null) {
                    return true;
                }
            }
            return false;
        }

        @Nullable
        private static String text(@Nonnull BsonDocument object, @Nonnull String field) {
            BsonValue value = object.get(field);
            return value != null && value.isString() && !value.asString().getValue().isBlank()
                    ? value.asString().getValue().trim() : null;
        }

        @Nonnull
        private static List<String> texts(@Nonnull BsonDocument object, @Nonnull String field) {
            BsonValue value = object.get(field);
            List<String> out = new ArrayList<>();
            if (value != null && value.isArray()) {
                for (BsonValue each : value.asArray()) {
                    if (each.isString() && !each.asString().getValue().isBlank()) {
                        out.add(each.asString().getValue().trim());
                    }
                }
            }
            return out;
        }

        /**
         * A formula at the rank, by the engine's own arithmetic: null when a term reads anything but this pick's
         * rank, or when no term reads it and the number is not the pick's alone. The rank moves it when a term reads
         * it, but not in a file that opens past the first rank: that number is new there, not one the ranks before it
         * moved.
         */
        @Nullable
        private Worked formula(@Nonnull BsonDocument document, @Nonnull List<GateSpec> gates,
                @Nonnull Standing standing) {
            FactorFormula formula = decode(FactorFormula.CODEC, document);
            if (formula == null) {
                return null;
            }
            boolean moves = false;
            for (FactorFormula.Term term : formula.termsOrEmpty()) {
                if (term == null || term.isBlank()) {
                    continue;
                }
                if (!isPick(term.getFactor(), term.getParam())) {
                    return null;
                }
                moves = true;
            }
            if (!moves && !standing.mine()) {
                return null;
            }
            double worked = formula.evaluate((factor, param) -> (double) rank);
            if (!Double.isFinite(worked)) {
                return null;
            }
            return new Worked(worked, moves
                    && (rank == 1 || new Reading(pick, 1, vocabulary, felt, tally, out).stand(gates).runs()));
        }

        /** Does a factor read this pick's rank? */
        boolean isPick(@Nullable String factorId, @Nullable String param) {
            return TRACK_PICK.equalsIgnoreCase(factorId) && namesPick(param, pick);
        }

        /**
         * What {@code gates} (all of which must pass) say at the rank: tried at every reading that can tell their
         * bounds apart, a player's own readings for all, a moment's for some.
         */
        @Nonnull
        Standing stand(@Nonnull List<GateSpec> gates) {
            Map<String, Slot> slots = new LinkedHashMap<>();
            for (GateSpec spec : gates) {
                collect(spec, slots);
                for (GateClause clause : spec.allOfOrEmpty()) {
                    collect(clause, slots);
                }
                for (GateClause clause : spec.anyOfOrEmpty()) {
                    collect(clause, slots);
                }
                for (GateClause clause : spec.notOrEmpty()) {
                    collect(clause, slots);
                }
            }
            Map<String, Double> reading = new HashMap<>();
            List<Slot> player = new ArrayList<>();
            List<Slot> moment = new ArrayList<>();
            List<Slot> own = new ArrayList<>();
            long tries = 1;
            for (Slot slot : slots.values()) {
                switch (slot.kind) {
                    case PICK -> own.add(slot);
                    case SERVER -> reading.put(slot.key, slot.server);
                    case PLAYER -> {
                        player.add(slot);
                        tries *= slot.values().length;
                    }
                    case MOMENT -> {
                        moment.add(slot);
                        tries *= slot.values().length;
                    }
                }
                if (tries > MOST_TRIES) {
                    return Standing.SHUT;
                }
            }
            BooleanSupplier passes = () -> passesAll(gates, reading);
            for (Slot slot : own) {
                reading.put(slot.key, (double) rank);
            }
            boolean runs = every(player, reading, () -> some(moment, reading, passes));
            if (!runs) {
                return Standing.SHUT;
            }
            for (Slot slot : own) {
                reading.put(slot.key, 0.0);
            }
            boolean opensUntaken = some(player, reading, () -> some(moment, reading, passes));
            return new Standing(true, !opensUntaken);
        }

        private void collect(@Nullable GateClause clause, @Nonnull Map<String, Slot> slots) {
            if (clause == null) {
                return;
            }
            for (FactorCondition condition : clause.factorsOrEmpty()) {
                if (condition == null || condition.isBlank()) {
                    continue;
                }
                Slot slot = slots.computeIfAbsent(key(condition), k -> slotFor(k, condition));
                slot.bound(condition.getMin());
                slot.bound(condition.getMax());
            }
            String permission = clause.getPermission();
            if (permission != null && !permission.isBlank()) {
                slots.computeIfAbsent(switchKey("permission", permission), Slot::player);
            }
            for (String quest : clause.questsOrEmpty()) {
                if (quest != null && !quest.isBlank()) {
                    slots.computeIfAbsent(switchKey("quest", quest), Slot::player);
                }
            }
            for (Map.Entry<String, Map<String, String>> custom : clause.customOrEmpty().entrySet()) {
                slots.computeIfAbsent(customKey(custom.getKey(), custom.getValue()), Slot::player);
            }
        }

        @Nonnull
        private Slot slotFor(@Nonnull String key, @Nonnull FactorCondition condition) {
            String factorId = condition.getFactor();
            if (isPick(factorId, condition.getParam())) {
                return new Slot(key, Kind.PICK, null);
            }
            return switch (vocabulary.scope(factorId)) {
                case SERVER -> new Slot(key, Kind.SERVER, read(factorId, condition.getParam()));
                case PLAYER -> new Slot(key, Kind.PLAYER, null);
                case MOMENT -> new Slot(key, Kind.MOMENT, null);
            };
        }

        @Nullable
        private Double read(@Nonnull String factorId, @Nullable String param) {
            try {
                return vocabulary.server(factorId, param);
            } catch (RuntimeException e) {
                return null;
            }
        }
    }

    /** What a gate's leaf is to one reading. */
    private enum Kind {
        PICK, SERVER, PLAYER, MOMENT
    }

    /** One leaf the gates ask (a factor and its param, a permission, a quest, a custom kind) and what it is tried at. */
    private static final class Slot {

        final String key;
        final Kind kind;
        @Nullable final Double server;
        private final TreeSet<Double> bounds = new TreeSet<>();
        private final boolean onOff;

        Slot(@Nonnull String key, @Nonnull Kind kind, @Nullable Double server) {
            this(key, kind, server, false);
        }

        private Slot(@Nonnull String key, @Nonnull Kind kind, @Nullable Double server, boolean onOff) {
            this.key = key;
            this.kind = kind;
            this.server = server;
            this.onOff = onOff;
        }

        /** A leaf that holds or not (a permission, a quest, a custom kind): a player's own. */
        @Nonnull
        static Slot player(@Nonnull String key) {
            return new Slot(key, Kind.PLAYER, null, true);
        }

        void bound(@Nullable Double bound) {
            if (bound != null && Double.isFinite(bound)) {
                bounds.add(bound);
            }
        }

        /** Every reading that tells its bounds apart: each bound, between each two, and past either end. */
        @Nonnull
        double[] values() {
            if (onOff) {
                return new double[] {0.0, 1.0};
            }
            if (bounds.isEmpty()) {
                return new double[] {0.0};
            }
            List<Double> out = new ArrayList<>();
            Double last = null;
            for (Double bound : bounds) {
                out.add(last == null ? bound - 1.0 : (last + bound) / 2.0);
                out.add(bound);
                last = bound;
            }
            out.add(last + 1.0);
            double[] values = new double[out.size()];
            for (int i = 0; i < values.length; i++) {
                values[i] = out.get(i);
            }
            return values;
        }
    }

    /** Does some reading of {@code slots} (the rest of {@code reading} held) pass {@code test}? */
    private static boolean some(@Nonnull List<Slot> slots, @Nonnull Map<String, Double> reading,
            @Nonnull BooleanSupplier test) {
        int count = slots.size();
        double[][] values = new double[count][];
        for (int i = 0; i < count; i++) {
            values[i] = slots.get(i).values();
        }
        int[] at = new int[count];
        while (true) {
            for (int i = 0; i < count; i++) {
                reading.put(slots.get(i).key, values[i][at[i]]);
            }
            if (test.getAsBoolean()) {
                return true;
            }
            int i = 0;
            while (i < count && ++at[i] == values[i].length) {
                at[i] = 0;
                i++;
            }
            if (i == count) {
                return false;
            }
        }
    }

    /** Does every reading of {@code slots} (the rest of {@code reading} held) pass {@code test}? */
    private static boolean every(@Nonnull List<Slot> slots, @Nonnull Map<String, Double> reading,
            @Nonnull BooleanSupplier test) {
        return !some(slots, reading, () -> !test.getAsBoolean());
    }

    /** Do all of {@code gates} pass at {@code reading}, by the walk every gate takes ({@link GateEvaluator})? */
    private static boolean passesAll(@Nonnull List<GateSpec> gates, @Nonnull Map<String, Double> reading) {
        GateEvaluator.Leaves leaves = new Tried(reading);
        for (GateSpec spec : gates) {
            if (!GateEvaluator.passes(spec, leaves)) {
                return false;
            }
        }
        return true;
    }

    /** A block's leaves answered by one set of tried readings: a leaf no slot stands for is not held. */
    private record Tried(@Nonnull Map<String, Double> reading) implements GateEvaluator.Leaves {

        @Override
        public boolean factor(@Nonnull FactorCondition condition) {
            return condition.accepts(reading.get(key(condition)));
        }

        @Override
        public boolean permission(@Nonnull String node) {
            return on(switchKey("permission", node));
        }

        @Override
        public boolean quest(@Nonnull String questId) {
            return on(switchKey("quest", questId));
        }

        @Override
        public boolean custom(@Nonnull String kindId, @Nullable Map<String, String> params) {
            return on(customKey(kindId, params));
        }

        private boolean on(@Nonnull String key) {
            Double value = reading.get(key);
            return value != null && value > 0.0;
        }
    }

    @Nonnull
    private static String key(@Nonnull FactorCondition condition) {
        String param = condition.getParam();
        return "factor|" + condition.getFactor().trim().toLowerCase(Locale.ROOT) + "|"
                + (param == null ? "" : param.trim().toLowerCase(Locale.ROOT));
    }

    @Nonnull
    private static String switchKey(@Nonnull String kind, @Nonnull String id) {
        return kind + "|" + id.trim().toLowerCase(Locale.ROOT);
    }

    @Nonnull
    private static String customKey(@Nullable String kind, @Nullable Map<String, String> params) {
        return "custom|" + (kind == null ? "" : kind.trim().toLowerCase(Locale.ROOT)) + "|"
                + (params == null ? "" : new TreeMap<>(params));
    }

    /** The switches {@code object} writes true, but {@code Enabled}, in name order, each as {@code .<name>}. */
    @Nonnull
    private static String forms(@Nonnull BsonDocument object) {
        Set<String> on = new TreeSet<>();
        for (Map.Entry<String, BsonValue> field : object.entrySet()) {
            BsonValue value = field.getValue();
            if (value.isBoolean() && value.asBoolean().getValue() && !field.getKey().equals("Enabled")) {
                on.add(field.getKey().toLowerCase(Locale.ROOT));
            }
        }
        StringBuilder out = new StringBuilder();
        for (String form : on) {
            out.append('.').append(form);
        }
        return out.toString();
    }

    /** Is {@code value} a formula: an object of only {@code Base}, {@code Factors} and {@code Clamp}? */
    private static boolean isFormula(@Nonnull BsonDocument value) {
        if (value.isEmpty()) {
            return false;
        }
        for (String key : value.keySet()) {
            if (!key.equals("Base") && !key.equals("Factors") && !key.equals("Clamp")) {
                return false;
            }
        }
        return value.containsKey("Base") || value.containsKey("Factors");
    }

    @Nullable
    private static <T> T decode(@Nonnull Codec<T> codec, @Nonnull BsonDocument document) {
        try {
            return codec.decode(document, new ExtraInfo());
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** A number's line: by its own words, else from its store's label; null when nobody words it so. */
    @Nullable
    static Message label(@Nonnull String store, @Nonnull Leaf leaf) {
        double value = leaf.value();
        if (!Double.isFinite(value)) {
            return null;
        }
        String key = leaf.words() != null ? leaf.words() : labelOf(store, leaf);
        if (value > 0.0 && 100.0 / value <= Integer.MAX_VALUE && LangCatalog.has(key + ONE_IN)) {
            return worded(key + ONE_IN, Long.valueOf(Math.max(1L, Math.round(100.0 / value))), leaf);
        }
        String signed = value < 0.0 ? key + NEGATIVE : key;
        boolean percent = LangCatalog.has(signed + PERCENT);
        // Everything below reads the number as printed, so a sum that misses 0 by a hair reads as the 0 it prints.
        Number shown = bound(Math.abs(value) * (percent ? 100.0 : 1.0));
        if (shown.doubleValue() == 0.0) {
            return worded(key + ZERO, shown, leaf);
        }
        if (leaf.stat() == null && shown.doubleValue() <= LEAST_FELT) {
            return null;
        }
        return worded(percent ? signed + PERCENT : signed, shown, leaf);
    }

    /** The label a number's store writes for it: the one for its object's own stat where shipped, else the plain one. */
    @Nonnull
    private static String labelOf(@Nonnull String store, @Nonnull Leaf leaf) {
        String key = LABEL + store + "." + leaf.path();
        if (leaf.stat() == null) {
            return key;
        }
        String own = key + "." + leaf.stat().toLowerCase(Locale.ROOT);
        String signed = leaf.value() < 0.0 ? own + NEGATIVE : own;
        return LangCatalog.has(signed) || LangCatalog.has(signed + PERCENT) ? own : key;
    }

    /**
     * The line {@code key} is over a number, or null when it is not shipped or names a stat nobody named. The number
     * binds typed, so the label's plural counts by it.
     */
    @Nullable
    private static Message worded(@Nonnull String key, @Nonnull Number shown, @Nonnull Leaf leaf) {
        String words = LangCatalog.value(key);
        if (words == null) {
            return null;
        }
        String stat = leaf.stat();
        if (stat == null) {
            return Msg.key(key, shown);
        }
        if (words.contains("{1}") && !TreeGrants.names(stat) || words.contains("{2}") && !TreeGrants.rows(stat)) {
            return null;
        }
        return Msg.key(key, shown, TreeGrants.statName(stat), TreeGrants.statRow(stat, leaf.value()));
    }

    /** A value as the number a label binds: whole as a whole number, else to the two places it needs at most. */
    @Nonnull
    static Number bound(double value) {
        double rounded = Math.round(value * 100.0) / 100.0;
        return rounded == Math.rint(rounded) ? (Number) Long.valueOf((long) rounded) : (Number) Double.valueOf(rounded);
    }

    /**
     * A store's segment of a label: an owner file's binding id in lower case, {@code .json} dropped, every other mark
     * an underscore ({@code ziggfreedcommon/held-effects.json} is {@code ziggfreedcommon_held_effects}).
     */
    @Nonnull
    static String store(@Nonnull String bindingId) {
        String folded = bindingId.trim().toLowerCase(Locale.ROOT);
        if (folded.endsWith(".json")) {
            folded = folded.substring(0, folded.length() - ".json".length());
        }
        return folded.replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
    }

    /**
     * Does {@code param} ({@code <Track>/<Pick>}, or the pick alone, as a {@code track_pick} factor or a mod's talent
     * writes it) name the pick {@code pickId} (either spelling), without regard to case?
     */
    public static boolean namesPick(@Nullable String param, @Nonnull String pickId) {
        if (param == null) {
            return false;
        }
        String folded = param.trim().toLowerCase(Locale.ROOT);
        String pick = pickKey(pickId);
        return folded.equals(pick) || folded.endsWith("/" + pick);
    }

    @Nonnull
    private static String pickKey(@Nonnull String pickId) {
        String folded = pickId.trim().toLowerCase(Locale.ROOT);
        int slash = folded.lastIndexOf('/');
        return slash >= 0 ? folded.substring(slash + 1) : folded;
    }

    // ==================== the index ====================

    /** The server has booted, every store loaded: read them. */
    public static void onBoot() {
        booted = true;
        refresh();
    }

    /**
     * A store or a text changed: ask for the index to be read again on the library's scheduler. Never reads one here,
     * so a store may call it from its own load; nothing before the server has booted.
     */
    public static void refresh() {
        if (!booted || !ASKED.compareAndSet(false, true)) {
            return;
        }
        try {
            ZigScheduler.schedule(PickNumbers::rebuild, SETTLE_MS, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            // No scheduler (the server is stopping, or a test): the files' numbers stay unread.
            ASKED.set(false);
        }
    }

    /** The index a paint reads: the one built last while it still stands, else none, and a new one asked for. */
    @Nonnull
    private static Index index() {
        Index held = index;
        if (held != null && held.generation() == AbstractKeyedAssetConfig.anyStoreGeneration()
                && held.bindings() == OwnerFileBindings.ids().size() && held.labels() == LangCatalog.catalogue()) {
            return held;
        }
        refresh();
        return NOT_READY;
    }

    /** Read every labelled store and swap the index in whole, or ask again when a store moved meanwhile. */
    private static void rebuild() {
        // Cleared first, so a change that lands while the stores are read asks for one more reading.
        ASKED.set(false);
        try {
            long generation = AbstractKeyedAssetConfig.anyStoreGeneration();
            int bindings = OwnerFileBindings.ids().size();
            Map<String, String> labels = LangCatalog.catalogue();
            Map<String, List<Entry>> byPick = generation < 0 ? Map.of() : read(labels);
            if (generation < 0 || AbstractKeyedAssetConfig.anyStoreGeneration() != generation) {
                refresh();
                return;
            }
            index = new Index(generation, bindings, labels, byPick);
        } catch (RuntimeException e) {
            SafeLog.warn("[numbers] the pick index could not be built: " + e.getMessage());
        }
    }

    /** Every file in a labelled, id-keyed store, by each pick a {@code track_pick} factor or term in it names. */
    @Nonnull
    private static Map<String, List<Entry>> read(@Nonnull Map<String, String> labels) {
        Set<String> labelled = new LinkedHashSet<>();
        for (String key : labels.keySet()) {
            if (key.startsWith(LABEL)) {
                int dot = key.indexOf('.', LABEL.length());
                if (dot > LABEL.length()) {
                    labelled.add(key.substring(LABEL.length(), dot));
                }
            }
        }
        Map<String, List<Entry>> byPick = new HashMap<>();
        for (String id : OwnerFileBindings.ids()) {
            String store = store(id);
            OwnerFileBinding binding = OwnerFileBindings.find(id);
            // A pick's own file asks for the picks before it: a prerequisite, never what that pick gives.
            if (binding == null || !binding.keyed() || !labelled.contains(store)
                    || id.equalsIgnoreCase(TrackPickOwnerLayers.BINDING)) {
                continue;
            }
            for (String entryId : binding.entryIds()) {
                BsonDocument doc = binding.entry(entryId);
                if (doc == null) {
                    continue;
                }
                Set<String> named = new LinkedHashSet<>();
                picksNamed(doc, named);
                for (String pick : named) {
                    byPick.computeIfAbsent(pick, k -> new ArrayList<>()).add(new Entry(store, entryId, doc));
                }
            }
        }
        return byPick;
    }

    /** Every pick a {@code track_pick} factor or term anywhere in {@code node} names, lower-cased, no track. */
    private static void picksNamed(@Nonnull BsonValue node, @Nonnull Set<String> out) {
        if (node.isArray()) {
            for (BsonValue each : node.asArray()) {
                picksNamed(each, out);
            }
        } else if (node.isDocument()) {
            BsonDocument object = node.asDocument();
            BsonValue factor = object.get("Factor");
            BsonValue param = object.get("Param");
            if (factor != null && factor.isString() && TRACK_PICK.equalsIgnoreCase(factor.asString().getValue())
                    && param != null && param.isString()) {
                out.add(pickKey(param.asString().getValue()));
            }
            for (BsonValue value : object.values()) {
                if (value.isDocument() || value.isArray()) {
                    picksNamed(value, out);
                }
            }
        }
    }
}
