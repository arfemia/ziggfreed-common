package com.ziggfreed.common.progress;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.factor.FactorNames;
import com.ziggfreed.common.factor.FactorTraits;
import com.ziggfreed.common.factor.MomentParts;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.progress.gate.GateEvaluator;
import com.ziggfreed.common.progress.gate.GateKindRegistry;
import com.ziggfreed.common.progress.gate.GateRefusal;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateRuntime;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.GateValidator;
import com.ziggfreed.common.progress.runtime.MomentContext;
import com.ziggfreed.common.progress.runtime.MomentPayload;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.validation.Finding;

/**
 * A step's own condition, its {@code While} block ({@link ObjectiveDef#countsWhile()}): the ONE place every
 * surface crediting an authored objective asks whether a credit may land, so a quest step, an achievement
 * criterion and a native objective's task read one block the one way.
 *
 * <pre>{@code
 * "defeat_foes": { "Kind": "KILL_ENTITY", "Amount": 30,
 *                  "While": { "Factors": [ { "Factor": "yourmod:rank", "Param": "guild", "Min": 1 } ] } }
 * }</pre>
 *
 * <p>The block is the shared {@code Requires} shape, answered by the server's one evaluator
 * ({@link GateRuntime#evaluator()}) through the block's compiled form, so a reading whose Factors file declares
 * {@code Player} or {@code Server} volatility keeps its verdict between moments and a moment costs one look-up.
 * A step that writes no {@code While} asks nothing: {@link #holds} reads one field and answers yes.
 *
 * <p>A step credited by a moment is asked with that moment's own payload laid over the player's context
 * ({@link MomentContext}, as a bonus row is), so its condition may read what fired it: the creature slain and the blow
 * that killed it, the stack picked up, the block broken.
 *
 * <p>A refusal is not a loss: the moment still reaches every other step, every other piece of content and every
 * listener exactly as before; only this step's credit is skipped, and the next moment that comes while the block
 * holds counts as usual.
 */
public final class ObjectiveWhile {

    private static final String NS = "ziggfreedcommon.";

    /** The code a condition reading a part of the moment its step's kind never carries is reported under. */
    public static final String MOMENT_NOT_CARRIED = "MOMENT_NOT_CARRIED";

    private ObjectiveWhile() {
    }

    /**
     * May a credit land on {@code step} for {@code subject} right now? True when the step writes no condition
     * (and nothing is asked); otherwise the block's answer for the subject, and false with nobody to ask. Call it
     * where the subject is owned (the world thread), as any factor reading asks. For a credit no moment brings: a
     * hand-in, a standing value.
     */
    public static boolean holds(@Nullable Subject subject, @Nonnull ObjectiveDef step) {
        return holds(subject, step, null);
    }

    /**
     * {@link #holds(Subject, ObjectiveDef)} for the credit a moment brings: the condition is asked with what
     * {@code payload} knows laid over the subject's own context ({@link MomentContext}). Null, for a moment fired with
     * no record of its own, asks about the subject alone.
     */
    public static boolean holds(@Nullable Subject subject, @Nonnull ObjectiveDef step,
            @Nullable MomentPayload payload) {
        GateSpec condition = step.countsWhile();
        if (condition == null) {
            return true;
        }
        if (subject == null) {
            return false;
        }
        GateQuery question = payload == null ? GateQuery.of(subject)
                : GateQuery.builder().subject(subject).moment(base -> MomentContext.over(base, payload)).build();
        return GateRuntime.evaluator().check(condition, question).passed();
    }

    /**
     * What the shared gate audit ({@link GateValidator}) says of {@code step}'s condition, each finding under its
     * own code with its message prefixed by {@code where} (such as {@code "step 'defeat_foes'"}), so a condition
     * that can never hold or names a factor nothing answers is reported where it was written. Empty for a step
     * writing none. Unknown factors are asked of the server's vocabulary ({@link GateRuntime#vocabulary()}) and
     * the Factors files.
     *
     * <p>A factor that answers only from a part of the moment (its Factors file's {@code ReadsMoment}) on a kind whose
     * moments carry none of those parts ({@link ObjectiveKind#carries()}) is one {@link #MOMENT_NOT_CARRIED} finding
     * for the step, however many such factors it names. An error, so it is a warning line in the server log: nothing
     * a player does can give that factor something to read.
     *
     * @param noun        what a message calls the gated thing, the step itself ({@code "step"}, {@code "criterion"}),
     *                     since a condition that fails closed leaves the step uncountable, never its content locked
     * @param knownContent answers "is this a quest in the same pool?" for a {@code Quests} leaf, or null to skip
     */
    @Nonnull
    public static List<Finding> findings(@Nonnull ObjectiveDef step, @Nonnull String where, @Nonnull String domain,
            @Nonnull String sourceId, @Nonnull String noun, @Nullable GateKindRegistry gateKinds,
            @Nullable Predicate<String> knownContent) {
        GateSpec condition = step.countsWhile();
        if (condition == null) {
            return List.of();
        }
        List<Finding> out = new ArrayList<>();
        for (Finding finding : GateValidator.validate(condition, domain, sourceId, noun, gateKinds,
                GateRuntime.vocabulary()::isRegistered, knownContent)) {
            out.add(new Finding(finding.severity(), finding.code(), where + " While: " + finding.message(),
                    finding.sourceId(), finding.domain()));
        }
        String uncarried = uncarried(condition, step);
        if (uncarried != null) {
            out.add(Finding.error(domain, MOMENT_NOT_CARRIED, where + " While: " + uncarried, sourceId));
        }
        return out;
    }

    /**
     * What to say of the factors {@code condition} names that read a part of the moment {@code step}'s kind never
     * carries, all in one sentence; null when there are none, or when nothing registered the kind (reported as an
     * unknown kind already).
     */
    @Nullable
    private static String uncarried(@Nonnull GateSpec condition, @Nonnull ObjectiveDef step) {
        ObjectiveKind kind = ProgressionRuntime.objectiveKinds().kind(step.kind());
        if (kind == null) {
            return null;
        }
        Set<String> named = new LinkedHashSet<>();
        for (FactorCondition factor : GateValidator.factorsOf(condition)) {
            MomentParts reads = FactorTraits.of(factor.getFactor()).readsMoment();
            if (reads != null && !reads.anyIn(kind.carries())) {
                named.add("'" + factor.getFactor() + "' (needs " + reads.words() + ")");
            }
        }
        if (named.isEmpty()) {
            return null;
        }
        return "a " + kind.id() + " moment does not carry what " + String.join(", ", named) + " reads, so it always "
                + "reads as if nothing were there; use a Kind that carries it (a creature's death is KILL_ENTITY), or, "
                + "when the mod firing this kind does send it, say so in the Carries of its ObjectiveKinds file";
    }

    /**
     * What a player reads for {@code step}'s condition, as the end of a sentence ("while held in a stance"): each
     * factor the block asks for, named by the Factors files' own naming overlays ({@link FactorNames}, the names every
     * lock line and requirement line already read, so no objective types a word of its own), the routes of an
     * {@code AnyOf} joined with "or". A factor no file names, a permission, a quest and a negation say nothing here
     * (the generic requirements line is a lock's, not a step's). Null for a step writing no condition, or one with
     * nothing nameable; never a raw id.
     */
    @Nullable
    public static Message clause(@Nonnull ObjectiveDef step) {
        GateSpec condition = step.countsWhile();
        if (condition == null) {
            return null;
        }
        List<Message> names = new ArrayList<>();
        for (GateRefusal ask : GateEvaluator.asks(condition)) {
            Message named = nameOf(ask);
            if (named != null) {
                names.add(named);
            }
        }
        if (names.isEmpty()) {
            return null;
        }
        List<Message> parts = new ArrayList<>();
        for (Message name : names) {
            if (!parts.isEmpty()) {
                parts.add(Msg.raw(", "));
            }
            parts.add(name);
        }
        return Msg.tr("ziggfreedcommon.", "progress.objective.while", Msg.cat(parts.toArray(new Message[0])));
    }

    /** {@code sentence} with {@code step}'s {@link #clause} after it; {@code sentence} as it is when there is none. */
    @Nonnull
    public static Message withClause(@Nonnull ObjectiveDef step, @Nonnull Message sentence) {
        Message clause = clause(step);
        return clause == null ? sentence : Msg.cat(sentence, Msg.raw(" "), clause);
    }

    /**
     * The factor's own name with the bound the block writes: bare when the block only asks for it to be held (a Min of
     * 1 and no Max), else "at least", "at most" or "between" the numbers, typed so each client writes the digits.
     * Null when no file names the factor.
     */
    @Nullable
    private static Message boundedName(@Nonnull GateRefusal ask) {
        Message name = FactorNames.name(ask.factorId(), ask.param());
        if (name == null) {
            return null;
        }
        Double min = ask.min();
        Double max = ask.max();
        if (min != null && !Double.isFinite(min)) {
            min = null;
        }
        if (max != null && !Double.isFinite(max)) {
            max = null;
        }
        if ((min == null && max == null) || (min != null && min == 1.0 && max == null)) {
            return name;
        }
        // A number beside it reads the count's own name where the factor counts something ("Edge rank").
        Message counted = FactorNames.countedName(ask.factorId(), ask.param());
        Message shown = counted != null ? counted : name;
        if (min != null && max != null) {
            return Msg.tr(NS, "progress.objective.while.between", shown, min, max);
        }
        return min != null ? Msg.tr(NS, "progress.objective.while.min", shown, min)
                : Msg.tr(NS, "progress.objective.while.max", shown, max);
    }

    @Nullable
    private static Message nameOf(@Nonnull GateRefusal ask) {
        switch (ask.kind()) {
            case FACTOR:
                return boundedName(ask);
            case ANY_OF:
            case ALL_OF: {
                List<Message> parts = new ArrayList<>();
                for (GateRefusal child : ask.children()) {
                    Message named = nameOf(child);
                    if (named != null) {
                        if (!parts.isEmpty()) {
                            parts.add(ask.kind() == GateRefusal.Kind.ANY_OF
                                    ? Msg.cat(Msg.raw(" "), Msg.tr("ziggfreedcommon.", "progress.lock.any_of.join"),
                                            Msg.raw(" "))
                                    : Msg.raw(", "));
                        }
                        parts.add(named);
                    }
                }
                return parts.isEmpty() ? null : Msg.cat(parts.toArray(new Message[0]));
            }
            default:
                return null;
        }
    }
}
