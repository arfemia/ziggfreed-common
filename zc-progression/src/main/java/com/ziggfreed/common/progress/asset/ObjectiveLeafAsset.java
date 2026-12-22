package com.ziggfreed.common.progress.asset;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.schema.metadata.ui.UIEditor;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.asset.KindSelectorCodec;
import com.ziggfreed.common.progress.MatchMode;
import com.ziggfreed.common.progress.ObjectiveDef;
import com.ziggfreed.common.progress.ObjectiveKindRegistry;
import com.ziggfreed.common.progress.ObjectiveWhile;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.util.Internal;

/**
 * The leaves EVERY authored objective carries, whatever kind of content owns it: what counts, which
 * one specifically, how it is compared, a secondary filter (one value, several, or both) and how
 * that is compared, how many, where, what the player reads, and what must hold for it to count.
 *
 * <pre>{@code
 * { "Kind": "PICKUP_ITEM", "Target": "Copper_Ore", "MatchMode": "EXACT", "Amount": 10 }
 * { "Kind": "COMPLETE_QUEST", "Qualifiers": ["REPEATABLE", "SEASONAL"], "Amount": 10 }
 * { "Kind": "KILL_ENTITY", "Targets": ["yourmod:Wolf_Grey", "yourmod:Wolf_Black"], "MatchMode": "EXACT" }
 * { "Kind": "KILL_ENTITY", "Amount": 30,
 *   "While": { "Factors": [ { "Factor": "yourmod:rank", "Param": "guild", "Min": 1 } ] } }
 * }</pre>
 *
 * <p>The accepted qualifiers are {@code Qualifier} plus every {@code Qualifiers} entry, a union
 * compared under the one {@code QualifierMatchMode}: the second example counts a repeatable quest
 * and a seasonal one alike, and a daily not at all. Targets read the same way: {@code Target} plus
 * every {@code Targets} entry, each under the one {@code MatchMode}, so the third example counts
 * the two wolves it names and no other.
 *
 * <p>{@code While} is the step's own condition, the shared {@code Requires} shape asked of the player each
 * time the step would be credited ({@link ObjectiveWhile}): the fourth example counts a kill only while the
 * guild rank holds, never one made before or after.
 *
 * <p><b>Why a shared base rather than two similar codecs.</b> Two lifecycle engines author
 * objectives, and the moment their field names drift an author has to remember which spelling
 * belongs to which kind of content - and a shared renderer starts needing two branches. Declaring
 * the leaves ONCE here and appending them into both makes that drift impossible rather than merely
 * discouraged. An engine adds its own leaves on top ({@code Order} and a hand-in place mean nothing
 * to always-on criteria, so they belong to the engine that has them, not here).
 *
 * <p>Every leaf is {@code appendInherited}, so content with a {@code Parent} can retune one number
 * and keep the rest.
 */
@Internal
public class ObjectiveLeafAsset {

    @Nullable protected String kind;
    @Nullable protected String target;
    @Nullable protected String[] targets;
    @Nullable protected String matchMode;
    @Nullable protected String qualifier;
    @Nullable protected String[] qualifiers;
    @Nullable protected String qualifierMatchMode;
    @Nullable protected Long amount;
    @Nullable protected String zone;
    @Nullable protected String textKey;
    @Nullable protected GateSpec countsWhile;

    private static final String KIND_KEY = "Kind";
    private static final String TARGET_KEY = "Target";
    private static final String TARGETS_KEY = "Targets";

    public static final BuilderCodec<ObjectiveLeafAsset> CODEC =
            appendLeaves(BuilderCodec.builder(ObjectiveLeafAsset.class, ObjectiveLeafAsset::new)).build();

    /**
     * Register the eleven shared leaves on {@code builder}. Every engine's own objective codec starts
     * from this call, which is what keeps the field names from drifting apart.
     */
    @Nonnull
    protected static <T extends ObjectiveLeafAsset, S extends BuilderCodec.BuilderBase<T, S>> S appendLeaves(
            @Nonnull S builder) {
        return builder
                .appendInherited(new KeyedCodec<>("Kind", Codec.STRING, false),
                        (o, v) -> o.kind = v, o -> o.kind, (o, p) -> o.kind = p.kind)
                .metadata(new UIEditor(new UIEditor.Dropdown(ProgressEditorDataSets.OBJECTIVE_KINDS)))
                .documentation("Which kind of moment this listens for. It must be a kind some mod actually "
                        + "produces, or it can never progress.").add()
                .appendInherited(new KeyedCodec<>("Target", Codec.STRING, false),
                        (o, v) -> o.target = v, o -> o.target, (o, p) -> o.target = p.target)
                .documentation("Which one specifically (a block id, an entity id, a place id). Leave it out "
                        + "for 'any': an empty target matches everything, whatever MatchMode says.").add()
                .appendInherited(new KeyedCodec<>("Targets", Codec.STRING_ARRAY, false),
                        (o, v) -> o.targets = v, o -> o.targets, (o, p) -> o.targets = p.targets)
                .documentation("More targets that also count, beside Target: a moment counts when its target "
                        + "matches Target or any entry here, each compared by MatchMode. Use it to count a few "
                        + "named things toward one step, such as three kinds of bear with EXACT, without catching "
                        + "every id that shares a word. Only kinds that count moments read it: a kind whose Target "
                        + "is a place, such as TALK_TO_NPC or REACH_LOCATION, and a TURN_IN hand-in read Target "
                        + "alone, so name one target in Target there. A step's line names Target, or the first "
                        + "entry when Target is left out. A blank entry is ignored, and with neither this nor "
                        + "Target authored everything counts. This is ONE leaf: authoring it replaces an inherited "
                        + "list whole.").add()
                .appendInherited(new KeyedCodec<>("MatchMode", Codec.STRING, false),
                        (o, v) -> o.matchMode = v, o -> o.matchMode, (o, p) -> o.matchMode = p.matchMode)
                .metadata(EditorSchema.oneOfDocumented(
                        "EXACT", "The whole identifier must equal the target",
                        "CONTAINS", "The identifier must contain the target anywhere inside it",
                        "PREFIX", "The identifier must start with the target"))
                .metadata(EditorSchema.defaultValue("CONTAINS"))
                .documentation("How Target and each Targets entry are compared: EXACT, CONTAINS, or PREFIX. "
                        + "Unauthored means CONTAINS, so 'Copper' also counts Copper_Ore; author EXACT when only "
                        + "the ids you name may count.").add()
                .appendInherited(new KeyedCodec<>("Qualifier", Codec.STRING, false),
                        (o, v) -> o.qualifier = v, o -> o.qualifier, (o, p) -> o.qualifier = p.qualifier)
                .documentation("Optional secondary filter whose meaning belongs to the kind's producer (a tool, "
                        + "a difficulty, a variant). Unauthored means any.").add()
                .appendInherited(new KeyedCodec<>("Qualifiers", Codec.STRING_ARRAY, false),
                        (o, v) -> o.qualifiers = v, o -> o.qualifiers, (o, p) -> o.qualifiers = p.qualifiers)
                .documentation("More qualifiers that also count, beside Qualifier: a moment counts when its "
                        + "qualifier matches Qualifier or any entry here, each compared by QualifierMatchMode. Use "
                        + "it when several kinds of one moment should count toward the same step, such as a "
                        + "repeatable quest and a seasonal one. A blank entry is ignored, and with neither this "
                        + "nor Qualifier authored any qualifier counts. This is ONE leaf: authoring it replaces "
                        + "an inherited list whole.").add()
                .appendInherited(new KeyedCodec<>("QualifierMatchMode", Codec.STRING, false),
                        (o, v) -> o.qualifierMatchMode = v, o -> o.qualifierMatchMode,
                        (o, p) -> o.qualifierMatchMode = p.qualifierMatchMode)
                .metadata(EditorSchema.oneOfDocumented(
                        "EXACT", "The whole qualifier must equal the authored one",
                        "CONTAINS", "The qualifier must contain the authored one anywhere inside it",
                        "PREFIX", "The qualifier must start with the authored one"))
                .metadata(EditorSchema.defaultValue("EXACT"))
                .documentation("How Qualifier and each Qualifiers entry are compared: EXACT, CONTAINS, or PREFIX, "
                        + "the same words MatchMode offers the Target. Unauthored means EXACT, so a qualifier "
                        + "counts only the one value it names; author PREFIX to count a family of values by their "
                        + "shared start, such as one station and its greater tier.").add()
                .appendInherited(new KeyedCodec<>("Amount", Codec.LONG, false),
                        (o, v) -> o.amount = v, o -> o.amount, (o, p) -> o.amount = p.amount)
                .metadata(EditorSchema.defaultValue(1))
                .documentation("How many are needed. Unauthored means 1.").add()
                .appendInherited(new KeyedCodec<>("Zone", Codec.STRING, false),
                        (o, v) -> o.zone = v, o -> o.zone, (o, p) -> o.zone = p.zone)
                .documentation("Only count it inside this zone or region. Unauthored means anywhere.").add()
                .appendInherited(new KeyedCodec<>("TextKey", Codec.STRING, false),
                        (o, v) -> o.textKey = v, o -> o.textKey, (o, p) -> o.textKey = p.textKey)
                .documentation("Localization key for the line a player reads for this step. Unauthored leaves the "
                        + "wording to whatever renders it.").add()
                .appendInherited(new KeyedCodec<>("While", GateSpec.CODEC, false),
                        (o, v) -> o.countsWhile = v, o -> o.countsWhile, (o, p) -> o.countsWhile = p.countsWhile)
                .documentation("What must hold for this step to count, in the Requires shape (Factors, Permission, "
                        + "Quests, Custom, AllOf, AnyOf, Not), asked of the player each time a moment would be "
                        + "credited. A moment that comes while it does not hold counts nothing toward this step and "
                        + "is not saved for later; it still counts toward every other step and every other piece of "
                        + "content. A content file's own Requires is asked only when the content is taken: this one "
                        + "is asked at every moment. Quest steps, board contract steps, achievement criteria and a "
                        + "native objective's ZigMoment task read it, at each moment, at a hand-in and when a "
                        + "standing value is read. At a moment the condition may ask about the moment itself, the "
                        + "way a bonus row's Requires does: on a kill, a ziggfreedcommon:moment_damage_type factor "
                        + "with Param Fire and Min 1 counts only what a hit of fire killed. A statistic's From "
                        + "entry and an Almanac line count every match and never read it. The line a player reads "
                        + "gains the condition by itself, after the step's own words: each factor a Factors file "
                        + "names is added as while and that name (Defeat 30 foes while the killing blow deals fire "
                        + "damage), so never repeat it in the step's TextKey line. A permission, a quest, a Custom "
                        + "condition, a Not and a factor no file names add nothing: say those in the TextKey line. "
                        + "Write Min on every factor condition. Unauthored, or empty, the step counts whenever it "
                        + "matches.").add();
    }

    public ObjectiveLeafAsset() {
    }

    /**
     * {@code codec} as one objective row of a content file (a quest's {@code Objectives}, an achievement's
     * {@code Criteria}): it decodes, encodes and inherits exactly as {@code codec}, and in the in-game Asset
     * Editor its {@code Kind} is a dropdown of every kind content may author on the server that turns the
     * row's {@code Target} and {@code Targets} into that kind's own suggestions (the kind file's {@code Pick}:
     * the block ids for a block-breaking step, the NPC roles for a kill), each still free to take a name
     * pattern. A kind with no {@code Pick} keeps the plain text box, and a kind the list does not name the
     * row's own form ({@link ObjectiveKindPicks}).
     */
    @Nonnull
    public static <T extends ObjectiveLeafAsset> KindSelectorCodec<T> row(@Nonnull BuilderCodec<T> codec) {
        return ObjectiveKindPicks.selector(codec, KIND_KEY, ProgressEditorDataSets::objectiveKindIds,
                List.of(TARGET_KEY), List.of(TARGETS_KEY));
    }

    @Nullable
    public String getKind() {
        return kind;
    }

    @Nullable
    public String getTarget() {
        return target;
    }

    /** The authored {@code Targets} list as written (blanks included), or null when unauthored. */
    @Nullable
    public String[] getTargets() {
        return targets == null ? null : targets.clone();
    }

    /** The authored comparison name, unparsed; {@link #effectiveMatchMode()} is the read. */
    @Nullable
    public String getMatchMode() {
        return matchMode;
    }

    @Nullable
    public String getQualifier() {
        return qualifier;
    }

    /** The authored {@code Qualifiers} list as written (blanks included), or null when unauthored. */
    @Nullable
    public String[] getQualifiers() {
        return qualifiers == null ? null : qualifiers.clone();
    }

    /** The authored qualifier comparison name, unparsed; {@link #effectiveQualifierMatchMode()} is the read. */
    @Nullable
    public String getQualifierMatchMode() {
        return qualifierMatchMode;
    }

    @Nullable
    public Long getAmount() {
        return amount;
    }

    @Nullable
    public String getZone() {
        return zone;
    }

    @Nullable
    public String getTextKey() {
        return textKey;
    }

    /** The authored {@code While} block as written, or null when unauthored; {@link ObjectiveDef#countsWhile()} is the read. */
    @Nullable
    public GateSpec getWhile() {
        return countsWhile;
    }

    /** The authored comparison, defaulting to the forgiving one the engine parses to. */
    @Nonnull
    public MatchMode effectiveMatchMode() {
        return MatchMode.fromString(matchMode);
    }

    /**
     * The authored qualifier comparison, defaulting to {@link MatchMode#EXACT}: a qualifier is
     * compared whole unless the file asks for a looser shape, so every objective authored before
     * this leaf existed keeps its meaning.
     */
    @Nonnull
    public MatchMode effectiveQualifierMatchMode() {
        return MatchMode.fromString(qualifierMatchMode, MatchMode.EXACT);
    }

    /** True when no kind is authored, so nothing could ever progress this. */
    public boolean isBlank() {
        return kind == null || kind.isBlank();
    }

    /**
     * A builder for the engine's objective under {@code objectiveId}, with the shared leaves already
     * applied and any kind alias the ONE shared vocabulary ({@link ProgressionRuntime#objectiveKinds()})
     * registers for the authored kind already applied. An engine's own codec finishes it off with
     * whatever leaves it added.
     */
    @Nonnull
    public ObjectiveDef.Builder toDefBuilder(@Nonnull String objectiveId) {
        return toDefBuilder(objectiveId, ProgressionRuntime.objectiveKinds());
    }

    /**
     * As {@link #toDefBuilder(String)}, reading the alias table of {@code kinds} instead - for a
     * caller folding against a private vocabulary (a test, a round that dies with the match). A
     * null registry applies no alias.
     *
     * <p>This is the ONE place an alias is applied: the authored kind and target go onto the
     * objective as {@link ObjectiveDef#authoredKind()} / {@link ObjectiveDef#authoredTarget()} and
     * the alias's run kind and rewritten target become the pair the engine reads.
     */
    @Nonnull
    public ObjectiveDef.Builder toDefBuilder(@Nonnull String objectiveId,
            @Nullable ObjectiveKindRegistry kinds) {
        String authoredKind = kind == null ? "" : kind.trim();
        ObjectiveKindRegistry.Alias alias = kinds == null ? null : kinds.alias(authoredKind);
        String runKind = alias == null ? authoredKind : alias.runsAs();
        String runTarget = alias == null ? target : alias.rewriteTarget(target);
        List<String> authoredTargets = new ArrayList<>();
        List<String> runTargets = new ArrayList<>();
        if (targets != null) {
            for (String entry : targets) {
                // A blank entry names nothing, so it is dropped before the alias sees it: a rewrite
                // of "none named" could otherwise mint a real target out of a blank.
                if (entry != null && !entry.isBlank()) {
                    authoredTargets.add(entry);
                    runTargets.add(alias == null ? entry : alias.rewriteTarget(entry));
                }
            }
        }
        return ObjectiveDef.builder(objectiveId, runKind)
                .authored(authoredKind, target, authoredTargets)
                .target(runTarget)
                .targets(runTargets)
                .matchMode(effectiveMatchMode())
                .qualifier(qualifier)
                .qualifiers(qualifiers == null ? null : Arrays.asList(qualifiers))
                .qualifierMatchMode(effectiveQualifierMatchMode())
                .amount(amount == null ? 1L : amount)
                .zone(zone)
                .countsWhile(countsWhile);
    }
}
