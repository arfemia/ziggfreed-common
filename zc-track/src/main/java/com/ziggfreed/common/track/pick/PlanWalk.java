package com.ziggfreed.common.track.pick;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;

import javax.annotation.Nonnull;

/**
 * The walk a plan's spend takes ({@link PickService#spendPlanPassing}), pure, so a unit JVM holds its order: each place
 * of the plan read in turn as one of four steps, taken, waited on, set aside behind its gate, or passed over.
 *
 * <p>A place the points or the level do not reach yet stops the walk, it and every later place kept. A place behind a
 * gate (a row's branch points, a pick it needs first) is set aside while the places after it are taken, and taken
 * the moment one of them opens it, so a plan laid in an order its gates do not allow still spends; one still shut once
 * the whole plan is walked cannot be taken as planned. A place that can never be taken here is passed over. Whatever
 * cannot be taken as planned is named, each pick once in the plan's order, so the page says what it skipped.
 */
final class PlanWalk {

    /** How one place of a plan reads now. */
    enum Step {
        /** It can be taken now. */
        TAKE,
        /** It waits for points or a level: the walk stops here. */
        WAIT,
        /** Its gate is not met yet: set aside while the places after it are taken. */
        GATED,
        /** It can never be taken here as planned: passed over. */
        PASS
    }

    /** What the walk did: the places taken, in order; what it passed over, each pick once; whether it stopped early. */
    record Outcome(@Nonnull List<String> taken, @Nonnull List<String> passedOver, boolean stopped) {

        Outcome {
            taken = List.copyOf(taken);
            passedOver = List.copyOf(passedOver);
        }
    }

    private PlanWalk() {
    }

    /**
     * How a place reads, from what a take would answer ({@code status}) and whether the pick now has a
     * {@code Cost.Price} (a walk never charges, so a priced pick is the player's to buy: passed over).
     */
    @Nonnull
    static Step stepOf(@Nonnull PickService.Status status, boolean priced) {
        if (priced) {
            return Step.PASS;
        }
        return switch (status) {
            case DONE -> Step.TAKE;
            case LOCKED, NEEDS_PREREQUISITE -> Step.GATED;
            case UNKNOWN, ELSEWHERE, TAUGHT_ONLY, MAXED, NODE_TAKEN, SPEND_CAP, CANNOT_PAY -> Step.PASS;
            // Points, a level, a player not live, anything else: stop, and lose nothing.
            default -> Step.WAIT;
        };
    }

    /**
     * Walk {@code places} (pick ids, a pick once per rank, in the plan's order): {@code step} reads a place against the
     * climb as it stands now, {@code take} takes it (false when the take could not be kept, which stops the walk).
     */
    @Nonnull
    static Outcome walk(@Nonnull List<String> places, @Nonnull Function<String, Step> step,
            @Nonnull Predicate<String> take) {
        List<String> taken = new ArrayList<>();
        TreeMap<Integer, String> passed = new TreeMap<>();
        TreeMap<Integer, String> aside = new TreeMap<>();
        boolean stopped = false;
        for (int i = 0; i < places.size() && !stopped; i++) {
            String place = places.get(i);
            switch (step.apply(place)) {
                case TAKE -> {
                    if (!take.test(place)) {
                        stopped = true;
                        break;
                    }
                    taken.add(place);
                    stopped = retryAside(aside, passed, taken, step, take);
                }
                case GATED -> aside.put(i, place);
                case PASS -> passed.put(i, place);
                default -> stopped = true;
            }
        }
        if (!stopped) {
            // The whole plan was walked and these gates are still shut: they cannot be taken as planned.
            passed.putAll(aside);
        }
        Set<String> named = new LinkedHashSet<>(passed.values());
        return new Outcome(taken, new ArrayList<>(named), stopped);
    }

    /**
     * After a take, every place set aside whose gate it opened is taken, in the plan's order, again until none moves;
     * one that now waits for points or a level stops the walk (it comes before the place just taken in the plan), and
     * one that can now never be taken is passed over.
     *
     * @return whether the walk stops
     */
    private static boolean retryAside(@Nonnull TreeMap<Integer, String> aside, @Nonnull TreeMap<Integer, String> passed,
            @Nonnull List<String> taken, @Nonnull Function<String, Step> step, @Nonnull Predicate<String> take) {
        boolean moved = true;
        while (moved && !aside.isEmpty()) {
            moved = false;
            Iterator<Map.Entry<Integer, String>> it = aside.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Integer, String> held = it.next();
                Step now = step.apply(held.getValue());
                if (now == Step.TAKE) {
                    if (!take.test(held.getValue())) {
                        return true;
                    }
                    taken.add(held.getValue());
                    it.remove();
                    moved = true;
                    break;
                }
                if (now == Step.WAIT) {
                    return true;
                }
                if (now == Step.PASS) {
                    passed.put(held.getKey(), held.getValue());
                    it.remove();
                }
            }
        }
        return false;
    }
}
