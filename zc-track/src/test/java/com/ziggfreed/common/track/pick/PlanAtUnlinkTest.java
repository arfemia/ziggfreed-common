package com.ziggfreed.common.track.pick;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.track.PickState;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.asset.PrestigeBuild;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.pick.PickService.Status;

/**
 * The plan stays in view after a respec or a prestige (R1255): at the unlink the build in use's plan is copied to the
 * plan held while no build is in use, the saved build keeping its own, and a swap never copies one. And a plan's
 * spend walks its places in order, a gated place waiting for the places after it, a place that can never be taken
 * passed over and named, each take made once.
 */
class PlanAtUnlinkTest {

    private static final List<String> PLAN = List.of("your_flow", "your_flow", "your_lunge");

    /** Two ranks of Keen taken, saved as build 1 and in use, build 1's plan in view and a stale one under slot 0. */
    private static PickState inBuildOne() {
        return PickState.EMPTY.withTakes("Your_Keen", 2)
                .withLoadout(1, new PickState.Loadout(Map.of(), List.of("your_keen", "your_keen")))
                .withPlanAt(0, List.of("Your_Stale"))
                .withPlanAt(1, PLAN)
                .withActiveLoadout(1);
    }

    @Test
    void aRespecKeepsThePlanInViewAndTheSavedBuildItsOwnCopy() throws IOException {
        PickState after = PickService.respecced(def(), inBuildOne());
        assertEquals(0, after.activeLoadout(), "a respec unlinks the build in use");
        assertEquals(PLAN, after.plan(), "the plan in view stays in view, so Spend my plan works at once");
        assertEquals(PLAN, after.planLeft(), "every place left to take again");
        assertEquals(PLAN, after.plans().get(1), "the saved build keeps its own copy");
    }

    @Test
    void aPrestigeThatUnlinksKeepsThePlanAndKeepMovesNothing() {
        for (PrestigeBuild build : List.of(PrestigeBuild.REMEMBER, PrestigeBuild.CLEAR)) {
            PickState after = inBuildOne().afterPrestige(build, id -> false);
            assertEquals(0, after.activeLoadout(), build + " unlinks the build in use");
            assertEquals(PLAN, after.plan(), build + ": the plan stays in view");
            assertEquals(PLAN, after.plans().get(1), build + ": the saved build keeps its own copy");
        }
        assertEquals(inBuildOne(), inBuildOne().afterPrestige(PrestigeBuild.KEEP, id -> false),
                "Keep unlinks nothing and copies nothing");
    }

    @Test
    void anUnlinkCopiesThePlanExactlyAndASwapNeverCopiesOne() {
        PickState noPlan = PickState.EMPTY.withPlanAt(0, List.of("Your_Stale")).withActiveLoadout(1).unlinked();
        assertEquals(List.of(), noPlan.plan(), "the build in use had no plan: a plan from before it never comes back");
        PickState none = PickState.EMPTY.withPlanAt(0, List.of("Your_Own"));
        assertEquals(none, none.unlinked(), "no build in use: nothing to unlink");
        // What a swap writes (PickService.swapLoadout): the kept picks, then another build in use with its own plan.
        PickState swapped = inBuildOne().keptOnly(id -> false).withActiveLoadout(2);
        assertEquals(List.of(), swapped.plan(), "build 2 has no plan, so none shows");
        assertEquals(List.of("your_stale"), swapped.plans().get(0), "a swap leaves the plan under no build alone");
        assertEquals(PLAN, swapped.plans().get(1));
    }

    @Test
    void aPlansSpendTakesInOrderLetsAGateWaitAndNamesWhatItPassedOver() {
        List<String> made = new ArrayList<>();
        int[] points = {3};
        Function<String, PlanWalk.Step> step = id -> {
            if (id.equals("off")) {
                return PlanWalk.stepOf(Status.UNKNOWN, false);
            }
            if (id.equals("row2") && Collections.frequency(made, "row1") < 2) {
                return PlanWalk.stepOf(Status.LOCKED, false);
            }
            return points[0] > 0 ? PlanWalk.stepOf(Status.DONE, false) : PlanWalk.stepOf(Status.NO_POINTS, false);
        };
        PlanWalk.Outcome out = PlanWalk.walk(List.of("row2", "off", "row1", "row1", "last"), step, id -> {
            points[0]--;
            made.add(id);
            return true;
        });
        assertEquals(List.of("row1", "row1", "row2"), out.taken(),
                "the gated place is taken the moment the places after it open it");
        assertEquals(List.of("row1", "row1", "row2"), made, "each place taken once: no point spent twice");
        assertEquals(List.of("off"), out.passedOver(), "a talent switched off is passed over and named");
        assertTrue(out.stopped(), "the last place waits for a point");

        PlanWalk.Outcome shut = PlanWalk.walk(List.of("gated", "a", "off", "off"),
                id -> id.equals("gated") ? PlanWalk.Step.GATED
                        : id.equals("off") ? PlanWalk.Step.PASS : PlanWalk.Step.TAKE, id -> true);
        assertEquals(List.of("a"), shut.taken());
        assertEquals(List.of("gated", "off"), shut.passedOver(),
                "a gate the whole plan never opens cannot be taken as planned; each pick named once, in order");
        assertFalse(shut.stopped());

        PlanWalk.Outcome waits = PlanWalk.walk(List.of("gated", "poor"),
                id -> id.equals("gated") ? PlanWalk.Step.GATED : PlanWalk.Step.WAIT, id -> true);
        assertEquals(List.of(), waits.passedOver(), "a walk stopped for points names no gate: it may still open");
    }

    @Test
    void eachTakeAnswerReadsAsOneStep() {
        assertEquals(PlanWalk.Step.TAKE, PlanWalk.stepOf(Status.DONE, false));
        assertEquals(PlanWalk.Step.PASS, PlanWalk.stepOf(Status.DONE, true), "a walk never charges a price");
        assertEquals(PlanWalk.Step.WAIT, PlanWalk.stepOf(Status.NO_POINTS, false));
        assertEquals(PlanWalk.Step.WAIT, PlanWalk.stepOf(Status.NOT_OPEN, false));
        assertEquals(PlanWalk.Step.GATED, PlanWalk.stepOf(Status.NEEDS_PREREQUISITE, false));
        for (Status gone : List.of(Status.UNKNOWN, Status.ELSEWHERE, Status.TAUGHT_ONLY, Status.MAXED,
                Status.NODE_TAKEN, Status.SPEND_CAP)) {
            assertEquals(PlanWalk.Step.PASS, PlanWalk.stepOf(gone, false), gone.name());
        }
    }

    private static TrackDef def() throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(TrackAsset.class, "Your_Swords", null);
        TrackAsset asset = TrackAsset.CODEC.decodeJsonAsset(RawJsonReader.fromJsonString("{ \"Cap\": 100 }"),
                new AssetExtraInfo<>(data));
        return new TrackDef(asset, null);
    }
}
