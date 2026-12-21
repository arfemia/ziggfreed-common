package com.ziggfreed.common.quest;

import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.giver.GiverSuccession;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.progress.ContentText;
import com.ziggfreed.common.progress.ObjectiveDef;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.quest.asset.QuestIndicatorSpec;
import com.ziggfreed.common.season.SeasonGate;
import com.ziggfreed.common.util.PeriodMath;

/**
 * A RESOLVED quest definition: the shape the engine runs, after any authoring layer has finished
 * inheriting, templating, and decoding. Immutable, built through {@link #builder}.
 *
 * <p>The knobs are deliberately independent rather than bundled into quest "types" - a consumer
 * composes daily, one-shot, hand-in-at-a-board, and auto-started behaviour out of the same handful
 * of switches instead of asking for a new type constant:
 * <ul>
 *   <li>{@link Repeat} - repeatable at all, how long the wait is, and WHEN the clock starts.
 *   <li>{@link Visibility} - hidden until offered, and whether a consumer gate has to pass first.
 *   <li>{@link QuestTurnInSite} - where it may be collected, when anywhere will not do.
 *   <li>{@link #sequential()} / per-objective {@link ObjectiveDef#order()} - the unlock order.
 *   <li>{@link #autoAccept()} / {@link #autoTrack()} - how much the player has to do by hand.
 *   Whether the finished quest waits to be COLLECTED is not a knob at all: a quest with anything
 *   in its {@link #claimRewards()} bucket parks for the player, one with only
 *   {@link #autoRewards()} (or nothing) settles on the spot.
 *   <li>{@link #tags()} - free classification the engine never interprets; it only carries them
 *   onto the outbound events so a listener can group, count, or filter by its own vocabulary.
 * </ul>
 */
public final class Quest {

    /**
     * How, and how often, a quest comes back around. Its PRESENCE is what makes a quest repeatable:
     * a quest with no {@code Repeat} at all is a one-shot, and there is deliberately no "repeatable"
     * boolean inside, because a flag saying false on an object that exists is the ambiguity this
     * shape removes.
     *
     * <p><b>Four independent constraints, ANDed, each with a neutral value:</b> a rolling
     * {@link #cooldownMs()} wait, a calendar {@link Reset} allowance, a lifetime
     * {@link #maxCompletions()} cap, and a once-a-run {@link PerRun} allowance over a calendar
     * event's runs. Author any of them, and {@link QuestLifecycle#repeatCheck} settles the lot.
     * Every one of them neutral - the EMPTY group - means the quest holds nothing back and is
     * offerable again the moment it settles, which is what an externally governed quest wants:
     * whatever rotating offer hands it out owns when it comes round.
     *
     * <p>{@link CooldownFrom} is an ANCHOR, not a mode: it bundles no switches and toggles nothing
     * else, it names the single instant one clock counts from. Nothing else changes with it.
     */
    public record Repeat(long cooldownMs,
                         @Nonnull CooldownFrom cooldownFrom,
                         @Nullable Reset reset,
                         int maxCompletions,
                         @Nullable PerRun perRun) {

        /** Where a rolling cooldown's clock starts. */
        public enum CooldownFrom {

            /** The instant the reward is TAKEN, which is the ordinary reading of "since last time". */
            CLAIM,

            /**
             * The instant the objectives were MET, whether or not the reward has been collected. What
             * a quest belonging to a rotating, period-based offer wants, so walking back to collect
             * late does not burn a slot in the next period.
             */
            COMPLETE
        }

        /**
         * The calendar window a completion consumes, independent of any rolling cooldown. Anchored to
         * the SERVER clock in UTC: a boundary that moved with an owner's timezone setting would move
         * every already-stamped completion with it.
         *
         * <p>A window is ONE LENGTH in milliseconds, whatever the author wrote it as: a day, a
         * week, eight hours, a fortnight. Boundaries fall on a fixed grid counted from the epoch,
         * shifted by {@code atMinutes} and, for a window that is a whole number of weeks, by which
         * weekday it starts on ({@link #weekAligned()}). There is deliberately no daily/weekly enum
         * beside the number: two readings of one window would be two things that can disagree.
         *
         * @param periodMs  how long one window lasts; a non-positive length reads as one day
         * @param atMinutes minutes past the period boundary the window rolls over, wrapped into one
         *                  period; the escape hatch for a day that should start at 04:00
         * @param weekStart which day a week-aligned window starts on; ignored for any other length
         * @param times     how many completions fit inside one window; at least 1
         */
        public record Reset(long periodMs, int atMinutes, @Nonnull DayOfWeek weekStart, int times) {

            public Reset {
                periodMs = periodMs <= 0L ? PeriodMath.DAY_MS : periodMs;
                weekStart = weekStart == null ? DayOfWeek.MONDAY : weekStart;
                times = Math.max(1, times);
                // A window shorter than a minute has no whole minute to wrap into; treat it as one.
                atMinutes = (int) Math.floorMod((long) atMinutes,
                        Math.max(1L, periodMs / PeriodMath.MINUTE_MS));
            }

            /** A window of this length with every other knob at its default. */
            @Nonnull
            public static Reset every(long periodMs) {
                return new Reset(periodMs, 0, DayOfWeek.MONDAY, 1);
            }

            /** One day, every other knob at its default. */
            @Nonnull
            public static Reset daily() {
                return every(PeriodMath.DAY_MS);
            }

            /** One week starting on Monday, every other knob at its default. */
            @Nonnull
            public static Reset weekly() {
                return every(PeriodMath.WEEK_MS);
            }

            /**
             * Whether the window is a whole number of weeks, which is when {@link #weekStart()}
             * takes part: a two- or three-week window starts on the authored weekday exactly as a
             * one-week window does, and a window of any other length has no weekday to start on.
             */
            public boolean weekAligned() {
                return periodMs % PeriodMath.WEEK_MS == 0L;
            }
        }

        /**
         * Once a run of a calendar event. The quest is offered only while a run of {@code event} is going
         * on, and at most {@code times} finishes count in one run. Runs are keyed (event, year, number), the
         * year a run STARTS in and the number its event's dates name it by, so an event that comes round
         * several times a year is that many runs, and a run forced on, a run whose days an owner moved and a
         * run crossing the new year each count as the one run they are ({@link PerRuns}).
         *
         * <p>{@code carry}: an unfinished quest keeps its progress to the next run (the default), or, false,
         * starts afresh each run: it is dropped on the first read after the run it was taken in is over
         * ({@code QuestEngine.dropIfRunEnded}).
         *
         * @param event the calendar event's id, as its file names it
         * @param times how many finishes one run allows; at least 1
         * @param carry whether an unfinished quest carries its progress to the event's next run
         */
        public record PerRun(@Nonnull String event, int times, boolean carry) {

            public PerRun {
                if (event == null || event.isBlank()) {
                    throw new IllegalArgumentException("a once-a-run rule names its calendar event");
                }
                event = event.trim();
                times = Math.max(1, times);
            }

            /** A rule that carries an unfinished quest's progress to the next run. */
            public PerRun(@Nonnull String event, int times) {
                this(event, times, true);
            }
        }

        public Repeat {
            cooldownMs = Math.max(0L, cooldownMs);
            cooldownFrom = cooldownFrom == null ? CooldownFrom.CLAIM : cooldownFrom;
            maxCompletions = Math.max(0, maxCompletions);
        }

        /** The four-knob form: no once-a-run allowance. */
        public Repeat(long cooldownMs, @Nonnull CooldownFrom cooldownFrom, @Nullable Reset reset, int maxCompletions) {
            this(cooldownMs, cooldownFrom, reset, maxCompletions, null);
        }

        /**
         * The window length a calendar allowance imposes, or 0 when there is none: the calendar
         * half of the two clocks {@link QuestCadence} weighs against each other.
         */
        public long periodMs() {
            return reset == null ? 0L : reset.periodMs();
        }

        /**
         * Whether the only thing that brings this quest round is a calendar event's next run: a
         * {@link PerRun} allowance with no rolling wait and no {@link Reset} window beside it. A
         * lifetime {@link #maxCompletions()} cap only limits, it does not bring the quest round, so it
         * does not count against this.
         */
        public boolean oncePerRunOnly() {
            return perRun != null && reset == null && cooldownMs == 0L;
        }

        /**
         * How often this quest comes round, in the ONE vocabulary every surface classifies with
         * ({@link QuestCadence#of}): a once-a-run allowance reads {@link QuestCadence#SEASONAL} whatever
         * else is authored, and otherwise the longer of the rolling wait and the calendar window decides.
         */
        @Nonnull
        public QuestCadence cadence() {
            return QuestCadence.of(this);
        }

        /**
         * Everything unconstrained: the quest itself holds nothing back, so whatever offers it decides
         * when it comes round again.
         */
        public static final Repeat EXTERNALLY_GOVERNED =
                new Repeat(0L, CooldownFrom.CLAIM, null, 0);

        /** A repeatable whose rolling wait starts when the reward is taken. */
        @Nonnull
        public static Repeat every(long cooldownMs) {
            return new Repeat(cooldownMs, CooldownFrom.CLAIM, null, 0);
        }
    }

    /**
     * Who gets to SEE a quest before accepting it, as three INDEPENDENT knobs. {@code hidden} keeps
     * it off open listings entirely (it is offered some other way); {@code requirePrerequisites}
     * asks the consumer's {@link QuestGates} whether the player is past the ACCEPT gate before
     * showing it; {@code showWhen} is a requirement block of its own that has to pass before the
     * quest is shown anywhere, evaluated through the same gate but never consulted on accept - so a
     * quest can hide until a rank is reached and still list locked, or hide behind a permission
     * that the accept gate never mentions. An already-started quest ignores all three - a player
     * must always be able to see what they are in the middle of.
     *
     * @param showWhen the block the quest is shown only after, or null when nothing holds it back;
     *                 an empty block reads as null
     */
    public record Visibility(boolean hidden, boolean requirePrerequisites, @Nullable GateSpec showWhen) {

        /** Listed to everybody. */
        public static final Visibility OPEN = new Visibility(false, false, null);

        public Visibility {
            showWhen = showWhen == null || showWhen.isEmpty() ? null : showWhen;
        }

        /** The two-knob form: nothing holds the quest back beyond the accept gate. */
        public Visibility(boolean hidden, boolean requirePrerequisites) {
            this(hidden, requirePrerequisites, null);
        }

        /** Does a block of its own have to pass before this quest is shown? */
        public boolean hasShowWhen() {
            return showWhen != null;
        }
    }

    private final String id;
    private final List<ObjectiveDef> objectives;
    private final List<RewardSpec> autoRewards;
    private final List<RewardSpec> claimRewards;
    @Nullable private final Repeat repeat;
    private final Visibility visibility;
    @Nullable private final QuestTurnInSite turnInAt;
    private final boolean sequential;
    private final boolean hideLockedSteps;
    private final boolean autoAccept;
    private final boolean autoTrack;
    private final boolean occupiesLog;
    private final BooleanSupplier available;
    private final List<String> tags;
    @Nullable private final GateSpec requires;
    private final ContentText text;
    @Nullable private final String npcViewId;
    @Nullable private final String npcSubject;
    private final int listOrder;
    @Nullable private final String category;
    @Nullable private final String icon;
    private final boolean mainLine;
    @Nullable private final QuestIndicatorSpec indicator;
    private final Map<String, QuestIndicatorSpec> stepIndicators;
    private final Map<String, QuestItemDrop> stepDrops;

    private Quest(@Nonnull Builder b) {
        this.id = b.id;
        this.objectives = List.copyOf(b.objectives);
        this.autoRewards = List.copyOf(b.autoRewards);
        this.claimRewards = List.copyOf(b.claimRewards);
        this.repeat = b.repeat;
        this.visibility = b.visibility;
        this.turnInAt = b.turnInAt;
        this.sequential = b.sequential;
        this.hideLockedSteps = b.hideLockedSteps;
        this.autoAccept = b.autoAccept;
        this.autoTrack = b.autoTrack;
        this.occupiesLog = b.occupiesLog;
        this.available = b.available;
        this.tags = List.copyOf(b.tags);
        this.requires = b.requires;
        this.text = b.text;
        this.npcViewId = b.npcViewId;
        this.npcSubject = b.npcSubject;
        this.listOrder = b.listOrder;
        this.category = b.category;
        this.icon = b.icon;
        this.mainLine = b.mainLine;
        this.indicator = b.indicator;
        this.stepIndicators = Map.copyOf(b.stepIndicators);
        this.stepDrops = Map.copyOf(b.stepDrops);
    }

    /**
     * This quest with a different hand-in site and everything else as it is - the one-line stamp for
     * a consumer whose content declares its site by policy rather than per file (every quest of one
     * family collected where it was taken, say). Copying lives here, beside the fields, so a field
     * added later cannot be silently dropped by a copy written somewhere else.
     */
    @Nonnull
    public Quest withTurnInAt(@Nullable QuestTurnInSite site) {
        return builder(id)
                .objectives(objectives)
                .autoRewards(autoRewards)
                .claimRewards(claimRewards)
                .tags(tags)
                .repeat(repeat)
                .visibility(visibility)
                .turnInAt(site)
                .sequential(sequential)
                .hideLockedSteps(hideLockedSteps)
                .autoAccept(autoAccept)
                .autoTrack(autoTrack)
                .occupiesLog(occupiesLog)
                .available(available)
                .requires(requires)
                .text(text)
                .npcViewId(npcViewId)
                .npcSubject(npcSubject)
                .listOrder(listOrder)
                .category(category)
                .icon(icon)
                .mainLine(mainLine)
                .indicator(indicator)
                .stepIndicators(stepIndicators)
                .stepDrops(stepDrops)
                .build();
    }

    /**
     * This quest with the AUTHORING facts an engine does not run but a shared surface needs: the
     * requirement block one gate answers, the words one text source reads, the character that
     * hands it out, and the item that illustrates it. Everything else carries over untouched.
     *
     * <p>It is a copy rather than a setter for the same reason {@link #withTurnInAt} is: a quest is
     * immutable, and keeping the copy here beside the fields means a leaf added later cannot be
     * silently dropped by a copy written somewhere else.
     */
    @Nonnull
    public Quest withAuthoring(@Nullable GateSpec requires, @Nullable ContentText text,
            @Nullable String npcViewId, int listOrder, @Nullable String category,
            @Nullable String icon) {
        return builder(id)
                .objectives(objectives)
                .autoRewards(autoRewards)
                .claimRewards(claimRewards)
                .tags(tags)
                .repeat(repeat)
                .visibility(visibility)
                .turnInAt(turnInAt)
                .sequential(sequential)
                .hideLockedSteps(hideLockedSteps)
                .autoAccept(autoAccept)
                .autoTrack(autoTrack)
                .occupiesLog(occupiesLog)
                .available(available)
                .requires(requires)
                .text(text)
                .npcViewId(npcViewId)
                .npcSubject(npcSubject)
                .listOrder(listOrder)
                .category(category)
                .icon(icon)
                .mainLine(mainLine)
                .indicator(indicator)
                .stepIndicators(stepIndicators)
                .stepDrops(stepDrops)
                .build();
    }

    @Nonnull
    public String id() {
        return id;
    }

    /** The objectives in authored order; that order is what {@link #sequential()} walks. */
    @Nonnull
    public List<ObjectiveDef> objectives() {
        return objectives;
    }

    /**
     * EVERYTHING the player gets, both buckets in authored order (auto first), interpreted by the
     * registered handler for each spec's kind. The view a listing or a grant of the whole payout
     * wants; the split is {@link #autoRewards()} / {@link #claimRewards()}.
     */
    @Nonnull
    public List<RewardSpec> rewards() {
        if (claimRewards.isEmpty()) {
            return autoRewards;
        }
        if (autoRewards.isEmpty()) {
            return claimRewards;
        }
        List<RewardSpec> combined = new ArrayList<>(autoRewards.size() + claimRewards.size());
        combined.addAll(autoRewards);
        combined.addAll(claimRewards);
        return List.copyOf(combined);
    }

    /** The rewards that land where the quest settles, needing nothing further from the player. */
    @Nonnull
    public List<RewardSpec> autoRewards() {
        return autoRewards;
    }

    /**
     * The rewards that wait to be COLLECTED. Authoring any is what makes a finished quest park in
     * {@link QuestStatus#COMPLETED_UNCLAIMED} for the player instead of settling on the spot.
     */
    @Nonnull
    public List<RewardSpec> claimRewards() {
        return claimRewards;
    }

    /**
     * True when something waits to be collected after the steps are done, which is what parks a
     * finished quest for the player. A quest with only {@link #autoRewards()} settles on the spot.
     */
    public boolean requiresClaim() {
        return !claimRewards.isEmpty();
    }

    /** The repeat rules, or null for a one-shot. Presence is the flag; see {@link Repeat}. */
    @Nullable
    public Repeat repeat() {
        return repeat;
    }

    /** Does this quest come back around at all? The one-line form of {@code repeat() != null}. */
    public boolean repeatable() {
        return repeat != null;
    }

    /** The once-a-run rule ({@link Repeat#perRun()}), or null for a quest with none or no repeat rules at all. */
    @Nullable
    public Repeat.PerRun perRun() {
        return repeat == null ? null : repeat.perRun();
    }

    @Nonnull
    public Visibility visibility() {
        return visibility;
    }

    /**
     * Where this quest may be completed and collected, or null - the default - for anywhere. Its
     * PRESENCE is the restriction, exactly as {@link #repeat()}'s presence is the repeatable flag;
     * see {@link QuestTurnInSite}. The engine enforces it inside the completion path itself, so no
     * surface has to remember to.
     */
    @Nullable
    public QuestTurnInSite turnInAt() {
        return turnInAt;
    }

    /**
     * When no objective authors an {@link ObjectiveDef#order()}, this makes the objectives run
     * strictly one after another in authored order. Ignored the moment any order is authored.
     */
    public boolean sequential() {
        return sequential;
    }

    /**
     * Whether a FULL list of this quest's steps leaves out the ones the player cannot work on yet
     * while the quest is being carried, so a step that unlocks later is not read as open beside the
     * one that is. The lock itself is what {@code QuestEngine.objectiveActive} decides; this only
     * says whether a locked step is drawn. Off by default, which lists everything.
     */
    public boolean hideLockedSteps() {
        return hideLockedSteps;
    }

    /** Accept itself as soon as the player is eligible, with no player action. */
    public boolean autoAccept() {
        return autoAccept;
    }

    /** Pin to the tracker on accept, capacity permitting (it never displaces a player's own pins). */
    public boolean autoTrack() {
        return autoTrack;
    }

    /**
     * Whether carrying this quest spends one of the player's quest-log slots, and so counts against
     * the cap a consumer registers with {@code maxActiveQuests}. True by default: an ordinary quest
     * is a quest log entry.
     *
     * <p>Turn it OFF for an errand a player picks up somewhere that keeps its own list - a board
     * contract above all. Those are read, taken and collected at that board, they are never listed
     * in a quest log, and a player working three of them would otherwise find three of their quest
     * slots gone with nothing on the log screen to explain it. It is an independent switch rather
     * than something inferred from {@link #turnInAt()}: an ordinary quest handed in at a specific
     * character is still a log entry.
     */
    public boolean occupiesLog() {
        return occupiesLog;
    }

    /**
     * A switch an owner can flip to take the quest out of circulation without deleting it, READ LIVE
     * every time the engine asks.
     *
     * <p>It is a predicate rather than a stored boolean because what answers it usually moves while
     * the server is up - a feature toggle, an owner file reloaded, a dependency that came back - and
     * the catalogue is only rebuilt when content reloads. A consumer supplies the predicate; the
     * decision to refuse an accept on it stays the engine's.
     *
     * <p>A once-a-run quest ({@link Repeat.PerRun}) is also available only while a run of its event is
     * going on: the event's running switch, read through zc-core's {@code SeasonGate} exactly as a
     * {@code Season} leaf reads it.
     */
    public boolean available() {
        return available.getAsBoolean() && inRun();
    }

    /** Is a run of this quest's once-a-run event going on? True for a quest with no such rule. */
    public boolean inRun() {
        Repeat.PerRun perRun = perRun();
        return perRun == null || SeasonGate.live(perRun.event());
    }

    /**
     * What must be true of a player before this quest may be taken or seen, or null when nothing is
     * asked. Every fold puts the authored {@code Requires} block here, so ONE gate answers for
     * content authored in any format rather than one gate per authoring layer.
     */
    @Nullable
    public GateSpec requires() {
        return requires;
    }

    /** What this quest is CALLED, for a surface with no catalogue of its own. Never null. */
    @Nonnull
    public ContentText text() {
        return text;
    }

    /**
     * The character that hands this quest out, or null when nothing does. It is the whole of what a
     * generic offer listing needs: which quests a place offers is an authoring-layer association,
     * and carrying it here is what lets the library answer "has this character anything for me"
     * without a per-mod provider.
     */
    @Nullable
    public String npcViewId() {
        return GiverSuccession.resolve(npcViewId, npcSubject);
    }

    /**
     * The character the quest's file names as its giver, whoever stands in for them now ({@link #npcViewId} answers
     * that): for an audit asking what content binds an id, never for a surface that shows or offers the quest.
     */
    @Nullable
    public String authoredNpcViewId() {
        return npcViewId;
    }

    /**
     * What the quest's giver block names as its subject ({@code Npc.Subject}: the track a trainer's task is about), or
     * null when it names none: where a trainer's page files the quest, beside that track's lessons.
     */
    @Nullable
    public String npcSubject() {
        return npcSubject;
    }


    /**
     * Where this quest reads among the others a listing shows, lower first; {@code 0} for content
     * that expressed no preference. It rides here because the one surface that needs it - a generic
     * listing of what a character is holding out - has nothing else to sort by, and a list whose
     * order changes between two mods' content is a list an author cannot arrange.
     */
    public int listOrder() {
        return listOrder;
    }

    /**
     * The listing category the quest was authored under ({@code Listing.Category}), lower-case by
     * the asset codec's own normalization, or null for content that expressed none. Pure display
     * grouping for a listing surface (the objective book's category filter); the engine never
     * reads it.
     */
    @Nullable
    public String category() {
        return category;
    }

    /**
     * The item id that illustrates this quest, or null when it carries none. Written by whoever
     * folded the catalogue (the shared schema's {@code Listing.Icon}); the engine never reads it -
     * it is what lets a shared surface paint a quest without a per-consumer definition lookup.
     */
    @Nullable
    public String icon() {
        return icon;
    }

    /**
     * Whether the author marked this a main quest ({@code Listing.MainLine}); false for a side quest.
     * Stamped by whoever folded the catalogue; the engine never reads it. A listing shows a main
     * quest first, marked as one, unless a board posts it or it repeats on a clock (a once-a-run quest still lists as main).
     */
    public boolean mainLine() {
        return mainLine;
    }

    /**
     * The quest's own word on whether, and how, each situation it puts a character in shows over
     * that character's head or on the map ({@link QuestIndicatorSpec}); null when the file said
     * nothing and the global default alone decides. Stamped by whichever layer folded the
     * catalogue; the engine never reads it.
     */
    @Nullable
    public QuestIndicatorSpec indicator() {
        return indicator;
    }

    /**
     * One step's own word on the situation IT raises at a character (a hand-in step's turn-in, a
     * carried step's in-progress), narrowing the quest's; null when that step said nothing.
     */
    @Nullable
    public QuestIndicatorSpec stepIndicator(@Nullable String objectiveId) {
        return objectiveId == null ? null : stepIndicators.get(objectiveId);
    }

    /** Every step that wrote its own {@code Indicator} block, by objective id. */
    @Nonnull
    public Map<String, QuestIndicatorSpec> stepIndicators() {
        return stepIndicators;
    }

    /**
     * Where the item one step asks for drops from ({@link QuestItemDrop}), or null when the step
     * names none. The engine never acts on it; {@link QuestEngine#itemDropsDue} reads it.
     */
    @Nullable
    public QuestItemDrop stepDrop(@Nullable String objectiveId) {
        return objectiveId == null ? null : stepDrops.get(objectiveId);
    }

    /** Every step that wrote a {@code Drop} block, by objective id; empty for most quests. */
    @Nonnull
    public Map<String, QuestItemDrop> stepDrops() {
        return stepDrops;
    }

    /** Free classification carried onto the outbound events; the engine never reads their meaning. */
    @Nonnull
    public List<String> tags() {
        return tags;
    }

    /** Does this quest carry {@code tag} (case-insensitive)? A convenience for a consumer's policy. */
    public boolean hasTag(@Nullable String tag) {
        if (tag == null || tag.isBlank()) {
            return false;
        }
        for (String t : tags) {
            if (t.equalsIgnoreCase(tag)) {
                return true;
            }
        }
        return false;
    }

    /** The objective with this id, or null when the quest has none. */
    @Nullable
    public ObjectiveDef objective(@Nullable String objectiveId) {
        if (objectiveId == null) {
            return null;
        }
        for (ObjectiveDef obj : objectives) {
            if (obj.id().equals(objectiveId)) {
                return obj;
            }
        }
        return null;
    }

    /** True when at least one objective authors a non-zero order, i.e. ordering is in play. */
    public boolean hasOrderedObjectives() {
        for (ObjectiveDef obj : objectives) {
            if (obj.order() > 0) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return "Quest[" + id + " x" + objectives.size() + "]";
    }

    /** Switched on, for the ordinary quest whose availability never moves. */
    private static final BooleanSupplier ALWAYS = () -> true;

    /** Switched off outright. */
    private static final BooleanSupplier NEVER = () -> false;

    @Nonnull
    public static Builder builder(@Nonnull String id) {
        return new Builder(id);
    }

    /** Assembles a {@link Quest}; only the id is required, everything else has a sane default. */
    public static final class Builder {

        private final String id;
        private final List<ObjectiveDef> objectives = new ArrayList<>();
        private final List<RewardSpec> autoRewards = new ArrayList<>();
        private final List<RewardSpec> claimRewards = new ArrayList<>();
        private final List<String> tags = new ArrayList<>();
        @Nullable private Repeat repeat;
        private Visibility visibility = Visibility.OPEN;
        @Nullable private QuestTurnInSite turnInAt;
        private boolean sequential;
        private boolean hideLockedSteps;
        private boolean autoAccept;
        private boolean autoTrack;
        private boolean occupiesLog = true;
        private BooleanSupplier available = ALWAYS;
        @Nullable private GateSpec requires;
        private ContentText text = ContentText.EMPTY;
        @Nullable private String npcViewId;
        @Nullable private String npcSubject;
        private int listOrder;
        @Nullable private String category;
        @Nullable private String icon;
        private boolean mainLine;
        @Nullable private QuestIndicatorSpec indicator;
        private final Map<String, QuestIndicatorSpec> stepIndicators = new LinkedHashMap<>();
        private final Map<String, QuestItemDrop> stepDrops = new LinkedHashMap<>();

        private Builder(@Nonnull String id) {
            this.id = id;
        }

        /** A main quest ({@link Quest#mainLine()}); false (the default) means a side quest. */
        @Nonnull
        public Builder mainLine(boolean mainLine) {
            this.mainLine = mainLine;
            return this;
        }

        /** The listing category ({@link Quest#category()}); null (the default) means none. */
        @Nonnull
        public Builder category(@Nullable String category) {
            this.category = category == null || category.isBlank() ? null : category.trim();
            return this;
        }

        /** The item that illustrates it ({@link Quest#icon()}); null (the default) means none. */
        @Nonnull
        public Builder icon(@Nullable String icon) {
            this.icon = icon == null || icon.isBlank() ? null : icon.trim();
            return this;
        }

        /** The quest's own indicator block ({@link Quest#indicator()}); null (the default) means none. */
        @Nonnull
        public Builder indicator(@Nullable QuestIndicatorSpec indicator) {
            this.indicator = indicator;
            return this;
        }

        /** One step's own indicator block ({@link Quest#stepIndicator}); a null spec forgets the step's. */
        @Nonnull
        public Builder stepIndicator(@Nonnull String objectiveId, @Nullable QuestIndicatorSpec indicator) {
            if (indicator == null) {
                stepIndicators.remove(objectiveId);
            } else {
                stepIndicators.put(objectiveId, indicator);
            }
            return this;
        }

        /** Every step's indicator block at once, replacing whatever was set. */
        @Nonnull
        public Builder stepIndicators(@Nonnull Map<String, QuestIndicatorSpec> indicators) {
            stepIndicators.clear();
            stepIndicators.putAll(indicators);
            return this;
        }

        /** Where one step's item drops from ({@link Quest#stepDrop}); a null drop forgets the step's. */
        @Nonnull
        public Builder stepDrop(@Nonnull String objectiveId, @Nullable QuestItemDrop drop) {
            if (drop == null) {
                stepDrops.remove(objectiveId);
            } else {
                stepDrops.put(objectiveId, drop);
            }
            return this;
        }

        /** Every step's item drop at once, replacing whatever was set. */
        @Nonnull
        public Builder stepDrops(@Nonnull Map<String, QuestItemDrop> drops) {
            stepDrops.clear();
            stepDrops.putAll(drops);
            return this;
        }

        @Nonnull
        public Builder objective(@Nonnull ObjectiveDef objective) {
            objectives.add(objective);
            return this;
        }

        @Nonnull
        public Builder objectives(@Nonnull List<ObjectiveDef> objectives) {
            this.objectives.addAll(objectives);
            return this;
        }

        /**
         * Append a reward to the CLAIM bucket - the default home of a reward: it waits to be
         * collected, which is also what parks the finished quest for the player. Use
         * {@link #autoReward} for one that should land on the spot instead.
         */
        @Nonnull
        public Builder reward(@Nonnull RewardSpec reward) {
            claimRewards.add(reward);
            return this;
        }

        /** Every entry through {@link #reward}: the CLAIM bucket, the default home of a reward. */
        @Nonnull
        public Builder rewards(@Nonnull List<RewardSpec> rewards) {
            claimRewards.addAll(rewards);
            return this;
        }

        /** Append a reward that lands where the quest settles, with nothing further to collect. */
        @Nonnull
        public Builder autoReward(@Nonnull RewardSpec reward) {
            autoRewards.add(reward);
            return this;
        }

        /** Every entry through {@link #autoReward}. */
        @Nonnull
        public Builder autoRewards(@Nonnull List<RewardSpec> rewards) {
            autoRewards.addAll(rewards);
            return this;
        }

        /** Every entry through {@link #reward}, named for symmetry with {@link #autoRewards}. */
        @Nonnull
        public Builder claimRewards(@Nonnull List<RewardSpec> rewards) {
            claimRewards.addAll(rewards);
            return this;
        }

        @Nonnull
        public Builder tag(@Nonnull String tag) {
            tags.add(tag);
            return this;
        }

        @Nonnull
        public Builder tags(@Nonnull List<String> tags) {
            this.tags.addAll(tags);
            return this;
        }

        /** The repeat rules; null (the default) leaves the quest a one-shot. */
        @Nonnull
        public Builder repeat(@Nullable Repeat repeat) {
            this.repeat = repeat;
            return this;
        }

        @Nonnull
        public Builder visibility(@Nonnull Visibility visibility) {
            this.visibility = visibility;
            return this;
        }

        /** Where it may be collected; null (the default) leaves it collectable anywhere. */
        @Nonnull
        public Builder turnInAt(@Nullable QuestTurnInSite turnInAt) {
            this.turnInAt = turnInAt;
            return this;
        }

        @Nonnull
        public Builder sequential(boolean sequential) {
            this.sequential = sequential;
            return this;
        }

        /** Leave locked steps off a full list while the quest is carried ({@link Quest#hideLockedSteps()}). */
        @Nonnull
        public Builder hideLockedSteps(boolean hideLockedSteps) {
            this.hideLockedSteps = hideLockedSteps;
            return this;
        }

        @Nonnull
        public Builder autoAccept(boolean autoAccept) {
            this.autoAccept = autoAccept;
            return this;
        }

        @Nonnull
        public Builder autoTrack(boolean autoTrack) {
            this.autoTrack = autoTrack;
            return this;
        }

        /**
         * Whether carrying it spends a quest-log slot, so it counts against the registered cap.
         * Leave it true for an ordinary quest; turn it OFF for an errand kept on a list of its own.
         */
        @Nonnull
        public Builder occupiesLog(boolean occupiesLog) {
            this.occupiesLog = occupiesLog;
            return this;
        }

        @Nonnull
        public Builder available(boolean available) {
            this.available = available ? ALWAYS : NEVER;
            return this;
        }

        /**
         * Availability as a LIVE predicate, re-asked every time the engine looks. What a consumer
         * supplies here is data - "is this switched on right now" - and the refusal built on it
         * stays the engine's own.
         */
        @Nonnull
        public Builder available(@Nullable BooleanSupplier available) {
            this.available = available == null ? ALWAYS : available;
            return this;
        }

        /** The authored requirement block; null (the default) leaves the quest open to everyone. */
        @Nonnull
        public Builder requires(@Nullable GateSpec requires) {
            this.requires = requires;
            return this;
        }

        /** What this quest is called; null resets to carrying no words at all. */
        @Nonnull
        public Builder text(@Nullable ContentText text) {
            this.text = text == null ? ContentText.EMPTY : text;
            return this;
        }

        /** The character that hands this quest out; null (the default) leaves it unattached. */
        @Nonnull
        public Builder npcViewId(@Nullable String npcViewId) {
            this.npcViewId = npcViewId == null || npcViewId.isBlank() ? null : npcViewId.trim();
            return this;
        }

        /**
         * What this quest is about (a track id), so a character standing in for its giver on that subject gives it
         * instead ({@link GiverSuccession}); null (the default) leaves the authored giver the giver.
         */
        @Nonnull
        public Builder npcSubject(@Nullable String npcSubject) {
            this.npcSubject = npcSubject == null || npcSubject.isBlank() ? null : npcSubject.trim();
            return this;
        }

        /** Where this quest reads among the others in a listing, lower first. */
        @Nonnull
        public Builder listOrder(int listOrder) {
            this.listOrder = listOrder;
            return this;
        }

        @Nonnull
        public Quest build() {
            return new Quest(this);
        }
    }
}
