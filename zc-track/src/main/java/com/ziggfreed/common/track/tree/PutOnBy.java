package com.ziggfreed.common.track.tree;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;
import org.bson.BsonValue;

import com.ziggfreed.common.progress.gate.GateClause;
import com.ziggfreed.common.progress.gate.GateSpec;

/**
 * {@link PickNumbers}' files read the other way: which pick puts each effect on, and which raises each counter, so an
 * effect or a counter whose own file names nobody reads as the talent behind it. Filled as the index is, from every
 * file of the same stores, one that names no pick included, so no file is edited and no second list is kept.
 *
 * <p><b>Known, never guessed.</b> Everywhere a file writes an {@code Effect}, or a {@code Counter} it adds to, the
 * picks that must be taken for it to happen are the ones its gates above ask for ({@link PickNumbers#gatesOn}), each
 * {@code AnyOf} branch a way of its own. Of the picks one way asks for, the one that stands on all the others (its
 * prerequisites, what it improves) is the one that brings the effect. Where several picks each bring it, it is the one
 * the others stand on; where none is, or some file puts it on with no pick asked, it belongs to nobody.
 *
 * <p>Built on one thread, then settled into an answer that never changes.
 */
final class PutOnBy {

    /** The most ways the gates over one place may open it; a place past it belongs to nobody. */
    private static final int MOST_WAYS = 64;

    /** Which pick is behind each effect and each counter, all ids lower-cased, a pick's with no track. */
    record Found(@Nonnull Map<String, String> effects, @Nonnull Map<String, String> counters) {

        static final Found NONE = new Found(Map.of(), Map.of());
    }

    /** The one way that asks for no pick. */
    private static final List<Set<String>> FREE = List.of(Set.of());

    private final Map<String, Set<Set<String>>> effects = new HashMap<>();

    /** The picks each counter's own file asks for: whose it is, whoever else adds to it. */
    private final Map<String, Set<Set<String>>> counters = new HashMap<>();

    private final Map<String, Set<Set<String>>> raised = new HashMap<>();

    /**
     * Read {@code file}, a counter's own where {@code counterId} names it, else any other's (null). A skeleton
     * ({@code Abstract}) does nothing itself, so it is passed over.
     */
    void read(@Nonnull BsonDocument file, @Nullable String counterId) {
        if (is(file, "Abstract", true)) {
            return;
        }
        if (counterId != null) {
            List<Set<String>> ways = through(file, FREE);
            if (!ways.equals(FREE)) {
                add(counters, counterId, ways);
            }
        }
        walk(file, FREE);
    }

    /** Whose each effect and counter is; {@code standsOn} answers every pick a pick stands on, itself left out. */
    @Nonnull
    Found settle(@Nonnull Function<String, Set<String>> standsOn) {
        Map<String, String> byCounter = settled(raised, standsOn);
        byCounter.putAll(settled(counters, standsOn));
        return new Found(Map.copyOf(settled(effects, standsOn)), Map.copyOf(byCounter));
    }

    private void walk(@Nonnull BsonValue node, @Nonnull List<Set<String>> above) {
        if (node.isArray()) {
            node.asArray().forEach(each -> walk(each, above));
            return;
        }
        if (!node.isDocument()) {
            return;
        }
        BsonDocument object = node.asDocument();
        if (is(object, "Enabled", false)) {
            return;
        }
        List<Set<String>> ways = through(object, above);
        add(effects, text(object.get("Effect")), ways);
        BsonValue counter = object.get("Counter");
        if (counter != null && counter.isDocument() && counter.asDocument().containsKey("Add")) {
            add(raised, text(counter.asDocument().get("Of")), ways);
        }
        object.values().forEach(value -> walk(value, ways));
    }

    /** {@code above} with what {@code object}'s own gates ask for; empty (no known way) where they cannot be read. */
    @Nonnull
    private static List<Set<String>> through(@Nonnull BsonDocument object, @Nonnull List<Set<String>> above) {
        List<GateSpec> gates = PickNumbers.gatesOn(object);
        if (gates == null) {
            return List.of();
        }
        List<Set<String>> ways = above;
        for (GateSpec gate : gates) {
            List<String> always = new ArrayList<>();
            PickNumbers.asked(gate, always);
            for (GateClause clause : gate.allOfOrEmpty()) {
                PickNumbers.asked(clause, always);
            }
            ways = with(ways, List.of(always));
            GateClause[] either = gate.anyOfOrEmpty();
            if (either.length > 0) {
                List<List<String>> branches = new ArrayList<>();
                for (GateClause clause : either) {
                    List<String> branch = new ArrayList<>();
                    PickNumbers.asked(clause, branch);
                    branches.add(branch);
                }
                ways = with(ways, branches);
            }
        }
        return ways;
    }

    /** Every way of {@code ways} with every one of {@code branches} asked beside it. */
    @Nonnull
    private static List<Set<String>> with(@Nonnull List<Set<String>> ways, @Nonnull List<List<String>> branches) {
        Set<Set<String>> out = new LinkedHashSet<>();
        for (Set<String> way : ways) {
            for (List<String> branch : branches) {
                Set<String> both = new TreeSet<>(way);
                branch.forEach(pick -> both.add(PickNumbers.pickKey(pick)));
                out.add(both);
            }
        }
        return out.size() > MOST_WAYS ? List.of() : List.copyOf(out);
    }

    /** {@code ways} beside those {@code id} has; no known way is one that asks for nobody. */
    private static void add(@Nonnull Map<String, Set<Set<String>>> to, @Nullable String id,
            @Nonnull List<Set<String>> ways) {
        if (id != null) {
            to.computeIfAbsent(id.trim().toLowerCase(Locale.ROOT), k -> new LinkedHashSet<>())
                    .addAll(ways.isEmpty() ? FREE : ways);
        }
    }

    @Nonnull
    private static Map<String, String> settled(@Nonnull Map<String, Set<Set<String>>> from,
            @Nonnull Function<String, Set<String>> standsOn) {
        Map<String, String> out = new HashMap<>();
        from.forEach((id, ways) -> {
            String pick = behind(ways, standsOn);
            if (pick != null) {
                out.put(id, pick);
            }
        });
        return out;
    }

    /** The one pick behind {@code ways}, or null when it is not known to be one. */
    @Nullable
    private static String behind(@Nonnull Set<Set<String>> ways, @Nonnull Function<String, Set<String>> standsOn) {
        Set<String> brings = new TreeSet<>();
        for (Set<String> way : ways) {
            // A way that asks for everything another does, and more, says nothing the other does not.
            if (ways.stream().anyMatch(other -> other.size() < way.size() && way.containsAll(other))) {
                continue;
            }
            String top = first(way, pick -> standsOn.apply(pick).containsAll(without(way, pick)));
            if (top == null) {
                return null;
            }
            brings.add(top);
        }
        return first(brings, pick -> without(brings, pick).stream()
                .allMatch(other -> standsOn.apply(other).contains(pick)));
    }

    @Nullable
    private static String first(@Nonnull Collection<String> picks, @Nonnull Function<String, Boolean> fits) {
        for (String pick : picks) {
            if (fits.apply(pick)) {
                return pick;
            }
        }
        return null;
    }

    @Nonnull
    private static Set<String> without(@Nonnull Set<String> picks, @Nonnull String pick) {
        Set<String> out = new TreeSet<>(picks);
        out.remove(pick);
        return out;
    }

    /** Does {@code object} write the switch {@code field} as {@code wanted}? */
    private static boolean is(@Nonnull BsonDocument object, @Nonnull String field, boolean wanted) {
        BsonValue value = object.get(field);
        return value != null && value.isBoolean() && value.asBoolean().getValue() == wanted;
    }

    @Nullable
    private static String text(@Nullable BsonValue value) {
        return value != null && value.isString() && !value.asString().getValue().isBlank()
                ? value.asString().getValue() : null;
    }
}
