package com.ziggfreed.common.quest.asset;

import java.io.IOException;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonValue;

import com.google.gson.JsonElement;
import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.schema.SchemaContext;
import com.hypixel.hytale.codec.schema.config.BooleanSchema;
import com.hypixel.hytale.codec.schema.config.Schema;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.asset.NestedAssetId;
import com.ziggfreed.common.asset.SeasonLeaf;
import com.ziggfreed.common.codec.InheritMapCodec;
import com.ziggfreed.common.progress.MatchMode;
import com.ziggfreed.common.progress.ObjectiveDef;
import com.ziggfreed.common.progress.asset.ContentListingAsset;
import com.ziggfreed.common.progress.asset.ContentMeta;
import com.ziggfreed.common.progress.asset.ContentRewardsAsset;
import com.ziggfreed.common.progress.asset.ObjectiveLeafAsset;
import com.ziggfreed.common.progress.gate.FeatureLift;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.quest.Quest;
import com.ziggfreed.common.quest.QuestTurnInSite;
import com.ziggfreed.common.season.SeasonGate;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.time.DurationGroup;
import com.ziggfreed.common.util.PeriodMath;
import com.ziggfreed.common.util.SafeLog;

/**
 * One authored quest, at {@code Server/ZiggfreedCommon/Quests/<id>.json}. The FILE NAME is the
 * quest id.
 *
 * <p>Pattern A: this codec IS the schema, and the engine decodes straight into typed fields. Every
 * leaf of every group is {@code appendInherited} and {@code Objectives} merges per objective id, so
 * a file that carries {@code "Parent": "<id>"} may retune one number and inherit everything it did
 * not mention - which is what makes "the same quest, but for iron" a five-line file.
 *
 * <pre>{@code
 * { "Parent": "gather_base",
 *   "Enabled": true,
 *   "Text":       { "TitleKey": "quest.gather_copper.title", "FlavorKey": "quest.gather_copper.flavor" },
 *   "Listing":    { "Category": "gathering", "SortOrder": 10, "Tags": ["daily"],
 *                   "Icon": "Copper_Ore", "Hidden": false, "RequirePrerequisites": true },
 *   "Flow":       { "AutoTrack": true, "Sequential": true },
 *   "Repeat":     { "Cooldown": { "Hours": 24 } },
 *   "Npc":        { "ViewId": "guide", "TurnInId": "giver" },
 *   "TurnInAt":   true,
 *   "CompletionDialogue": "guide_thanks",
 *   "Requires":   { "Factors": [ {"Factor": "yourmod:trade_rank", "Min": 5} ] },
 *   "Objectives": { "collect": { "Kind": "PICKUP_ITEM", "Target": "Copper_Ore", "Amount": 10 },
 *                   "hand_in": { "Kind": "TURN_IN", "Target": "Copper_Ore", "Amount": 10, "Order": 2 } },
 *   "Rewards":    { "Claim": [ { "Kind": "yourmod:currency", "Params": { "Id": "coin", "Amount": "50" } } ] },
 *   "Meta":       { "yourmod": { "Faction": "wardens" } } }
 * }</pre>
 *
 * <p><b>Display text is keys, never sentences.</b> {@code Text.TitleKey} and {@code Text.FlavorKey}
 * are localization keys the player's own client resolves in the player's own language.
 * {@code DisplayName} exists only as a fallback while a key is still being written, and anything
 * shipping to players should carry the key.
 *
 * <p><b>To retune a quest somebody else shipped</b>, override the file by id (a same-named file in a
 * later pack), or ship your own file with {@code Parent} set to theirs and author only what you
 * change. To take one out of circulation, set {@code Enabled} to false rather than deleting it, so
 * a player who already has it can still finish.
 */
public final class QuestAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, QuestAsset>> {

    /**
     * The {@code TurnInAt} value meaning "back to wherever this player took it from", whatever that
     * turned out to be. It starts with {@code @} so it can never collide with a character id.
     */
    public static final String ACCEPT_SITE_SENTINEL = "@accept";

    /**
     * The id of the report-back step a quest-level {@code Npc.TurnInId} adds when no authored step
     * is a hand-in (see {@link #toDefinition}). A player's saved progress files that step under
     * this id, so it never changes.
     */
    public static final String REPORT_BACK_ID = "turn_in";

    /**
     * The text key the report-back step carries when the hand-in place is NOT the giver, so its
     * line reads "go to" rather than "return to". A hand-in at the giver carries no key: the
     * convention sentence for a targetless hand-in is the "return to" wording already.
     */
    public static final String REPORT_BACK_FIND_KEY = "objective.text.turn_in.find";

    private String id;
    private AssetExtraInfo.Data data;
    /** Where the file was read from, for a finding that has to name it. Never authored. */
    @Nullable private String sourcePath;

    @Nullable private Boolean enabled;
    @Nullable private Boolean isAbstract;
    @Nullable private ContentTextAsset text;
    @Nullable private Listing listing;
    @Nullable private Flow flow;
    @Nullable private Repeat repeat;
    @Nullable private Npc npc;
    @Nullable private String turnInAt;
    @Nullable private String completionDialogue;
    @Nullable private GateSpec requires;
    @Nullable private String season;
    @Nullable private Map<String, QuestObjectiveAsset> objectives;
    @Nullable private ContentRewardsAsset rewards;
    @Nullable private QuestIndicatorSpec indicator;
    @Nullable private Map<String, JsonElement> meta;

    public static final AssetBuilderCodec<String, QuestAsset> CODEC = SeasonLeaf.append(AssetBuilderCodec.builder(
                    QuestAsset.class,
                    QuestAsset::new,
                    Codec.STRING,
                    // The engine's asset key is the verbatim filename while every consumer addresses
                    // a quest lower-cased; canonicalizing at the one decode authority keeps getId()
                    // the same string everywhere.
                    (a, id) -> a.id = id == null ? null : id.toLowerCase(Locale.ROOT),
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            // An optional human-readable echo of the asset key (the authoritative key is the
            // filename), consumed by a no-op setter and emitted on encode for round-trip.
            .append(new KeyedCodec<>("Name", Codec.STRING, false),
                    (a, name) -> { /* no-op: the id comes from the filename */ },
                    a -> a.id)
            .add()
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether the quest is in circulation; unauthored means true. Setting false stops it "
                    + "being offered while leaving a player who already holds it able to finish.")
            .add()
            // The ONE field that deliberately does NOT inherit: a child of a skeleton is a real
            // quest, so inheriting this would make every child of a base invisible too.
            .append(new KeyedCodec<>("Abstract", Codec.BOOLEAN, false),
                    (a, v) -> a.isAbstract = v, a -> a.isAbstract)
            .documentation("Mark a file that exists only to be inherited from. It stays available as a Parent "
                    + "target and is never offered to anybody, so a shared skeleton needs no objectives of its "
                    + "own. It never carries down to a child: inheriting from a skeleton makes a real quest.")
            .add()
            .appendInherited(new KeyedCodec<>("Text", ContentTextAsset.CODEC, false),
                    (a, v) -> a.text = v, a -> a.text, (a, p) -> a.text = p.text)
            .documentation("What the player reads, as localization keys.")
            .add()
            .appendInherited(new KeyedCodec<>("Listing", Listing.CODEC, false),
                    (a, v) -> a.listing = v, a -> a.listing, (a, p) -> a.listing = p.listing)
            .documentation("How the quest is grouped, ordered and illustrated wherever quests are listed, "
                    + "and who may SEE it before taking it (Hidden, RequirePrerequisites, ShowWhen). A quest "
                    + "already in progress ignores all three visibility knobs, because a player must always "
                    + "see what they are in the middle of.")
            .add()
            .appendInherited(new KeyedCodec<>("Flow", Flow.CODEC, false),
                    (a, v) -> a.flow = v, a -> a.flow, (a, p) -> a.flow = p.flow)
            .documentation("How much the player has to do by hand: take it, track it, and whether the steps "
                    + "run in order. Whether the reward is collected by hand is not a switch here; it follows "
                    + "from which Rewards bucket the payout is authored in.")
            .add()
            .appendInherited(new KeyedCodec<>("Repeat", Repeat.CODEC, false),
                    (a, v) -> a.repeat = v, a -> a.repeat, (a, p) -> a.repeat = p.repeat)
            .documentation("Whether the quest comes back around, how long the wait is, and what else it resets.")
            .add()
            .appendInherited(new KeyedCodec<>("Npc", Npc.CODEC, false),
                    (a, v) -> a.npc = v, a -> a.npc, (a, p) -> a.npc = p.npc)
            .documentation("Who offers the quest and where it is handed in.")
            .add()
            .appendInherited(new KeyedCodec<>("TurnInAt", BooleanOrStringCodec.INSTANCE, false),
                    (a, v) -> a.turnInAt = v, a -> a.turnInAt, (a, p) -> a.turnInAt = p.turnInAt)
            .documentation("Where the finished quest may be collected. Leave it out and it may be collected "
                    + "anywhere the game offers - a quest log, a book, a menu - which is what most quests want. "
                    + "Write true (or the word 'giver') to send the player back to whoever offers it, an npc id "
                    + "to send them to that character instead (who may be somebody they have never met, and "
                    + "need not be the giver), or '" + ACCEPT_SITE_SENTINEL + "' to send them back to whatever "
                    + "place they took it from, which is the one to reach for when the same quest is handed out "
                    + "at many identical fixtures. Author an empty string or false to collect anywhere again "
                    + "after a Parent set one. This is about collecting the REWARD; a single delivery step names "
                    + "its own place with Objectives.TurnInNpcId.")
            .add()
            .appendInherited(new KeyedCodec<>("CompletionDialogue", Codec.STRING, false),
                    (a, v) -> a.completionDialogue = v, a -> a.completionDialogue,
                    (a, p) -> a.completionDialogue = p.completionDialogue)
            .documentation("The conversation that follows this quest settling at a character, by dialogue id. "
                    + "Leave it out and finishing simply pays out. It only ever plays where there is somebody "
                    + "to play it: a quest log or a book has nobody in front of the player, so the beat is "
                    + "skipped there. Author an empty string to drop a conversation inherited from a Parent.")
            .add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation("What a player must already have or have done. An unauthored block asks for nothing; "
                    + "a requirement nothing can answer keeps the quest locked. A plain top-level condition on "
                    + "a mod's feature switch (<namespace>:feature) or on hytale:mod_installed is read as "
                    + "whether the quest EXISTS on this server rather than as a lock: where it reads off the "
                    + "quest vanishes from every listing instead of showing locked.")
            .add()
            .appendInherited(new KeyedCodec<>("Objectives",
                            new InheritMapCodec<>(ObjectiveLeafAsset.row(QuestObjectiveAsset.CODEC)), false),
                    (a, v) -> a.objectives = v, a -> a.objectives, (a, p) -> a.objectives = p.objectives)
            .documentation("The steps, keyed by objective id. The key is also what progress is stored under, so "
                    + "renaming one starts that step over. A child quest may retune one step by id and keeps every "
                    + "step it did not mention.")
            .add()
            .appendInherited(new KeyedCodec<>("Rewards", ContentRewardsAsset.CODEC, false),
                    (a, v) -> a.rewards = v, a -> a.rewards, (a, p) -> a.rewards = p.rewards)
            .documentation("What the player gets, split by the two moments a payout can land in. Anything in "
                    + "Claim waits to be collected, and having any is what makes the finished quest wait; a "
                    + "quest paying only Auto settles on the spot, its reward landing the instant the steps "
                    + "are done.")
            .add()
            .appendInherited(new KeyedCodec<>("Indicator", QuestIndicatorSpec.CODEC, false),
                    (a, v) -> a.indicator = v, a -> a.indicator, (a, p) -> a.indicator = p.indicator)
            .documentation("Whether this quest's situations at a character show over that character's head "
                    + "or on the map, and which state each shows, narrowing the server's global default per "
                    + "leaf. Leave it out to take the default whole. A step may narrow it further for the "
                    + "situation it raises.")
            .add()
            .appendInherited(new KeyedCodec<>(ContentMeta.KEY, ContentMeta.CODEC, false),
                    (a, v) -> a.meta = v, a -> a.meta, (a, p) -> a.meta = p.meta)
            .documentation(ContentMeta.DOCUMENTATION)
            .add(),
                    // The calendar event this quest belongs to: a hide that survives Parent.
                    (a, v) -> a.season = v, a -> a.season)
            // The engine names a quest after its FILE and ignores the folders above it. This folds
            // every _-marked folder back into the id, so an author can group quests into folders AND
            // keep the ids apart. See NestedAssetId.
            .afterDecode(QuestAsset::applyNestedId)
            .build();

    public QuestAsset() {
    }

    /** The store's content path, the root {@link NestedAssetId} measures folder depth from. */
    static final String TYPE_ROOT = "ZiggfreedCommon/Quests";

    /**
     * Fold the {@code _}-marked folders above this file into its id, and remember where it was read
     * from. Runs once per decode, off the path the asset store hands every codec.
     *
     * <p>A GENERATED quest is decoded from a string with no file behind it, so there is no path,
     * no prefix, and the generator's own id stands - which is what a generated id already means.
     */
    private static void applyNestedId(@Nonnull QuestAsset asset, @Nullable ExtraInfo extraInfo) {
        if (!(extraInfo instanceof AssetExtraInfo<?> assetInfo)) {
            return;
        }
        Path path = assetInfo.getAssetPath();
        if (path == null || asset.id == null) {
            return;
        }
        asset.sourcePath = path.toString();
        asset.id = NestedAssetId.effectiveId(path, TYPE_ROOT, asset.id);
    }

    @Override
    public String getId() {
        return id;
    }

    /** Where this quest's file was read from, or null for a generated one. */
    @Nullable
    public String getSourcePath() {
        return sourcePath;
    }

    /**
     * Remember where a file the engine did NOT load was read from - an owner folder entry - so a
     * finding names it exactly as it names a loaded file. The store's own path arrives through the
     * codec's extra info instead, and carries the marked-folder fold with it; an owner file has no
     * marked folders, so it takes the path alone.
     */
    void readFrom(@Nonnull Path path) {
        this.sourcePath = path.toString();
    }

    /** In circulation? Unauthored means true. */
    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    /** A skeleton that exists only to be inherited from, never offered to anybody. */
    public boolean isAbstract() {
        return isAbstract != null && isAbstract;
    }

    @Nullable
    public ContentTextAsset getText() {
        return text;
    }

    @Nullable
    public Listing getListing() {
        return listing;
    }

    @Nullable
    public Flow getFlow() {
        return flow;
    }

    @Nullable
    public Repeat getRepeat() {
        return repeat;
    }

    @Nullable
    public Npc getNpc() {
        return npc;
    }

    /**
     * The authored {@code TurnInAt} exactly as written, sentinels unresolved, or null when the quest
     * may be collected anywhere. {@code true} has already become the {@code giver} sentinel by the
     * time it lands here, so there is one spelling to read rather than two.
     */
    @Nullable
    public String getTurnInAt() {
        return turnInAt;
    }

    /**
     * The authored {@code TurnInAt} as the site the engine enforces, with both sentinels resolved:
     * {@code giver} against {@code giverId}, {@code @accept} into the accepted-at form. Null when
     * the quest names no place, so anywhere will do.
     */
    @Nullable
    public QuestTurnInSite turnInSite(@Nullable String giverId) {
        return resolveTurnInAt(turnInAt, giverId);
    }

    /**
     * The ONE reading of an authored {@code TurnInAt} value, for this asset and for any other
     * authoring format that carries the same leaf in the same spelling ({@code true} has already
     * become the {@code giver} word by the time it gets here, which is what
     * {@link BooleanOrStringCodec} is for).
     *
     * <ul>
     *   <li>null, blank or whitespace: no site, the quest may be collected anywhere;</li>
     *   <li>{@value #ACCEPT_SITE_SENTINEL}: wherever this player took it from;</li>
     *   <li>{@code giver}: the character {@code giverId} names. A quest nobody gives out cannot be
     *   returned to its giver, so the site stays unsatisfiable rather than falling back to
     *   anywhere, and the audit is what tells the author;</li>
     *   <li>anything else: that character, by id, whoever gave the quest out.</li>
     * </ul>
     *
     * <p>Both sentinel words match without regard to case.
     */
    @Nullable
    public static QuestTurnInSite resolveTurnInAt(@Nullable String authored, @Nullable String giverId) {
        if (authored == null) {
            return null;
        }
        String value = authored.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (ACCEPT_SITE_SENTINEL.equalsIgnoreCase(value)) {
            return QuestTurnInSite.ACCEPT_SITE;
        }
        if (QuestObjectiveAsset.GIVER_SENTINEL.equalsIgnoreCase(value)) {
            return QuestTurnInSite.character(giverId);
        }
        return QuestTurnInSite.character(value);
    }

    /**
     * The {@code Npc.Subject} the quest keeps, or null. A quest whose hand-in or collection is "the giver" binds that
     * place once, at load, to the authored giver, so a stand-in for the giver could not follow it there: such a
     * combination refuses the Subject (the authored giver stays the giver everywhere, one answer for every surface)
     * and says so once in the log.
     */
    @Nullable
    private String successionSubject(@Nonnull String questId) {
        String subject = npc == null ? null : npc.getSubject();
        if (subject == null) {
            return null;
        }
        boolean bindsGiver = npc.turnsInAtGiver()
                || (turnInAt != null && QuestObjectiveAsset.GIVER_SENTINEL.equalsIgnoreCase(turnInAt.trim()));
        for (QuestObjectiveAsset step : objectivesOrEmpty().values()) {
            bindsGiver |= step != null && step.turnsInAtGiver();
        }
        if (bindsGiver) {
            SafeLog.warn("[quest] '" + questId + "' writes Npc.Subject and also hands in or collects at the giver; "
                    + "the giver is bound at load, so the Subject is ignored and the authored giver stays");
            return null;
        }
        return subject;
    }

    /** The conversation that follows this quest settling, lower-cased, or null when it names none. */
    @Nullable
    public String getCompletionDialogue() {
        return completionDialogue == null || completionDialogue.isBlank()
                ? null : completionDialogue.trim().toLowerCase(Locale.ROOT);
    }

    /** The authored requirements, or null when the quest asks for nothing. */
    @Nullable
    public GateSpec getRequires() {
        return requires;
    }

    /** The calendar event this quest belongs to, trimmed, or null for a quest on all year. */
    @Nullable
    public String getSeason() {
        return SeasonGate.normalize(season);
    }

    /** The authored steps in authored order, keyed by objective id. */
    @Nonnull
    public Map<String, QuestObjectiveAsset> objectivesOrEmpty() {
        return objectives == null ? Map.of() : objectives;
    }

    /** The authored rewards group, or null when the quest pays nothing. */
    @Nullable
    public ContentRewardsAsset getRewards() {
        return rewards;
    }

    /** The quest's own indicator block, or null when it takes the global default whole. */
    @Nullable
    public QuestIndicatorSpec getIndicator() {
        return indicator;
    }

    /** The per-namespace extra facts, exactly as authored; empty when the file carried none. */
    @Nonnull
    public Map<String, JsonElement> metaOrEmpty() {
        return ContentMeta.orEmpty(meta);
    }

    /**
     * Fold this asset into the runtime {@link QuestDefinition}: the engine's {@link Quest} plus the
     * presentation and gate data the engine deliberately does not model.
     *
     * <p><b>The hide axis is folded here.</b> A plain top-level feature or mod-presence condition
     * in {@code Requires} is lifted out by {@link FeatureLift#liftKnown} (for every namespace that
     * has declared features, plus {@code hytale:mod_installed}), the rest of the block is what
     * {@link QuestDefinition#requires()} carries, and {@link Quest#available()} answers
     * {@code Enabled}, the {@code Season} ({@link FeatureLift#present}) AND every lifted condition LIVE
     * on each read, so a feature toggled while the server is up moves the quest on the next look with
     * no republish. Fold after every mod has declared its features; a namespace declared later is not
     * lifted until the next publish.
     *
     * <p>A step whose kind is a registered alias is built on the pair the alias runs as; see
     * {@code ObjectiveLeafAsset#toDefBuilder}.
     *
     * <p><b>The report-back step is added here.</b> A quest naming {@code Npc.TurnInId} and
     * authoring no {@code TURN_IN} step of its own gets one appended after everything else, under
     * {@link #REPORT_BACK_ID}: an empty target, an order one past the highest authored, locked to
     * the resolved hand-in place, so "and then tell them you are done" never has to be written out.
     * {@link #REPORT_BACK_FIND_KEY} rides it when that place is not the giver. An authored hand-in
     * leaves the quest exactly as written. A generated quest and a {@code Parent} child get the step
     * by construction, since both fold through here.
     *
     * @param generatedBy the generator that produced this quest, or null when it was authored by hand
     */
    @Nonnull
    public QuestDefinition toDefinition(@Nullable String generatedBy) {
        String questId = id == null ? "" : id;
        String giverId = npc == null ? null : npc.getViewId();
        String questTurnIn = npc == null ? null : npc.effectiveTurnInId(giverId);

        FeatureLift.Result lift = FeatureLift.liftKnown(requires);
        List<FeatureLift.Lifted> lifted = lift.lifted();
        GateSpec remaining = lifted.isEmpty() ? requires : lift.requires();
        boolean enabled = isEnabled();

        Quest.Builder quest = Quest.builder(questId)
                .sequential(flow != null && flow.isSequential())
                .hideLockedSteps(flow != null && flow.isHideLockedSteps())
                .autoAccept(flow != null && flow.isAutoAccept())
                .autoTrack(flow != null && flow.isAutoTrack())
                .repeat(repeat == null ? null : repeat.toRepeat())
                .visibility(listing == null ? Quest.Visibility.OPEN
                        : new Quest.Visibility(listing.isHidden(), listing.isRequirePrerequisites(),
                                listing.getShowWhen()))
                .turnInAt(turnInSite(giverId))
                .npcSubject(successionSubject(questId))
                .tags(listing == null ? List.of() : listing.tagList())
                .mainLine(listing != null && listing.isMainLine())
                .indicator(indicator);
        String seasonId = getSeason();
        if (FeatureLift.isLive(seasonId, lifted)) {
            BooleanSupplier live = () -> FeatureLift.present(enabled, seasonId, lifted);
            quest.available(live);
        } else {
            quest.available(enabled);
        }

        Map<String, String> objectiveText = new LinkedHashMap<>();
        boolean handInAuthored = false;
        int lastOrder = 0;
        for (Map.Entry<String, QuestObjectiveAsset> entry : objectivesOrEmpty().entrySet()) {
            QuestObjectiveAsset authored = entry.getValue();
            if (authored == null) {
                continue;
            }
            ObjectiveDef step = authored.toDef(entry.getKey(), giverId, questTurnIn);
            quest.objective(step);
            handInAuthored |= QuestObjectiveAsset.HAND_IN_KIND.equalsIgnoreCase(step.kind());
            lastOrder = Math.max(lastOrder, step.order());
            if (authored.getTextKey() != null && !authored.getTextKey().isBlank()) {
                objectiveText.put(entry.getKey(), authored.getTextKey());
            }
            quest.stepIndicator(entry.getKey(), authored.getIndicator());
            quest.stepDrop(entry.getKey(), authored.toDrop());
        }
        if (questTurnIn != null && !handInAuthored) {
            quest.objective(reportBackStep(questTurnIn, lastOrder + 1));
            if (!questTurnIn.equalsIgnoreCase(giverId)) {
                objectiveText.put(REPORT_BACK_ID, REPORT_BACK_FIND_KEY);
            }
        }

        ContentRewardsAsset pay = rewards;
        if (pay != null) {
            quest.autoRewards(pay.auto());
            quest.claimRewards(pay.claim());
        }

        return new QuestDefinition(questId, quest.build(),
                text == null ? null : text.getTitleKey(),
                text == null ? null : text.getFlavorKey(),
                text == null ? null : text.getDisplayName(),
                text == null ? List.of() : text.titleArgs(),
                text == null ? List.of() : text.flavorArgs(),
                text == null ? Map.of() : text.loreMap(),
                listing == null ? null : listing.getCategory(),
                listing == null ? 0 : listing.sortOrderOrZero(),
                listing == null ? List.of() : listing.chainList(),
                listing == null ? null : listing.getIcon(),
                giverId, questTurnIn, getCompletionDialogue(),
                remaining == null ? GateSpec.OPEN : remaining,
                lifted,
                objectiveText,
                repeat == null ? List.of() : repeat.resetsOnCompleteList(),
                generatedBy, metaOrEmpty());
    }

    /**
     * The report-back step {@link #toDefinition} appends: a hand-in of nothing (the target is
     * empty, so it completes on the interaction itself), locked to {@code handInId}, running once
     * every authored step is done.
     */
    @Nonnull
    private static ObjectiveDef reportBackStep(@Nonnull String handInId, int order) {
        return ObjectiveDef.builder(REPORT_BACK_ID, QuestObjectiveAsset.HAND_IN_KIND)
                .target("")
                .matchMode(MatchMode.EXACT)
                .order(order)
                .turnInLockId(handInId)
                .build();
    }

    // ==================== Listing ====================

    /**
     * How the quest is grouped and ordered wherever quests are listed, and the three independent
     * visibility knobs: the shared {@code Hidden} and {@code RequirePrerequisites} booleans, plus a
     * quest's own {@code ShowWhen} block.
     */
    public static final class Listing extends ContentListingAsset {

        @Nullable protected GateSpec showWhen;
        @Nullable protected Boolean mainLine;

        public static final BuilderCodec<Listing> CODEC =
                appendLeaves(BuilderCodec.builder(Listing.class, Listing::new))
                        .appendInherited(new KeyedCodec<>("ShowWhen", GateSpec.CODEC, false),
                                (o, v) -> o.showWhen = v, o -> o.showWhen, (o, p) -> o.showWhen = p.showWhen)
                        .documentation("Keep the quest out of sight until this block passes, in the same shape as "
                                + "Requires and read through the same vocabulary, independently of Requires: "
                                + "a quest can hide until a rank is reached and still list locked behind what "
                                + "Requires asks, or hide behind a permission Requires never mentions. A player "
                                + "already holding the quest always sees it. Taking the quest is decided by "
                                + "Requires alone; this block is never consulted on accept. Unauthored means "
                                + "nothing holds it back beyond Hidden and RequirePrerequisites.")
                        .add()
                        .appendInherited(new KeyedCodec<>("MainLine", Codec.BOOLEAN, false),
                                (o, v) -> o.mainLine = v, o -> o.mainLine, (o, p) -> o.mainLine = p.mainLine)
                        .metadata(EditorSchema.defaultValue(false))
                        .documentation("A main quest: a list shows it first in its section, with a gold bar and "
                                + "the main-quest mark. Pure presentation; the engine never reads it. A quest a "
                                + "board posts reads as the board's contract, and one whose Repeat has a "
                                + "periodic Reset or a Cooldown as a quest that comes round again, whatever this "
                                + "says. A main quest that repeats only once per event run (PerRun) stays a main "
                                + "quest. Unauthored means a side quest.")
                        .add()
                        .build();

        public Listing() {
        }

        @Nonnull
        public static Listing of(@Nullable String category, @Nullable Integer sortOrder, @Nullable String[] tags) {
            Listing l = new Listing();
            l.category = category;
            l.sortOrder = sortOrder;
            l.tags = tags == null ? null : tags.clone();
            return l;
        }

        /** The block the quest is shown only after, or null when nothing holds it back. */
        @Nullable
        public GateSpec getShowWhen() {
            return showWhen;
        }

        /** A main quest? Unauthored means a side quest. */
        public boolean isMainLine() {
            return mainLine != null && mainLine;
        }
    }

    // ==================== Flow ====================

    /**
     * How much of the quest the player drives by hand, whether its steps run in order, and whether
     * a step that has not unlocked yet is listed. Whether the reward is collected by hand is not
     * decided here: it follows from which {@code Rewards} bucket the payout is authored in.
     */
    public static final class Flow {

        @Nullable protected Boolean autoAccept;
        @Nullable protected Boolean autoTrack;
        @Nullable protected Boolean sequential;
        @Nullable protected Boolean hideLockedSteps;

        public static final BuilderCodec<Flow> CODEC = BuilderCodec.builder(Flow.class, Flow::new)
                .appendInherited(new KeyedCodec<>("AutoAccept", Codec.BOOLEAN, false),
                        (o, v) -> o.autoAccept = v, o -> o.autoAccept, (o, p) -> o.autoAccept = p.autoAccept)
                .documentation("Start the quest as soon as the player is eligible, with no action from them. "
                        + "Unauthored means false.").add()
                .appendInherited(new KeyedCodec<>("AutoTrack", Codec.BOOLEAN, false),
                        (o, v) -> o.autoTrack = v, o -> o.autoTrack, (o, p) -> o.autoTrack = p.autoTrack)
                .documentation("Pin it to the tracker on accept if there is room. It never displaces a pin the "
                        + "player chose. Unauthored means false.").add()
                .appendInherited(new KeyedCodec<>("Sequential", Codec.BOOLEAN, false),
                        (o, v) -> o.sequential = v, o -> o.sequential, (o, p) -> o.sequential = p.sequential)
                .documentation("Run the steps strictly one after another in authored order. Ignored the moment "
                        + "any objective authors its own Order, which is the finer-grained way to say the same.").add()
                .appendInherited(new KeyedCodec<>("HideLockedSteps", Codec.BOOLEAN, false),
                        (o, v) -> o.hideLockedSteps = v, o -> o.hideLockedSteps,
                        (o, p) -> o.hideLockedSteps = p.hideLockedSteps)
                .documentation("While the quest is being carried, leave a step the player cannot work on yet off "
                        + "the full step list: one that waits on an earlier Order, or on the step before it under "
                        + "Sequential. It shows up the moment it unlocks, and a finished step stays listed. It "
                        + "reaches the report-back step Npc.TurnInId adds, which is why it is set here for the "
                        + "whole quest rather than per step. Unauthored means false: every step is listed, the "
                        + "locked ones dimmed.").add()
                .build();

        public Flow() {
        }

        @Nonnull
        public static Flow of(@Nullable Boolean autoAccept, @Nullable Boolean autoTrack,
                @Nullable Boolean sequential) {
            return of(autoAccept, autoTrack, sequential, null);
        }

        @Nonnull
        public static Flow of(@Nullable Boolean autoAccept, @Nullable Boolean autoTrack,
                @Nullable Boolean sequential, @Nullable Boolean hideLockedSteps) {
            Flow f = new Flow();
            f.autoAccept = autoAccept;
            f.autoTrack = autoTrack;
            f.sequential = sequential;
            f.hideLockedSteps = hideLockedSteps;
            return f;
        }

        public boolean isAutoAccept() {
            return autoAccept != null && autoAccept;
        }

        public boolean isAutoTrack() {
            return autoTrack != null && autoTrack;
        }

        public boolean isSequential() {
            return sequential != null && sequential;
        }

        public boolean isHideLockedSteps() {
            return hideLockedSteps != null && hideLockedSteps;
        }
    }

    // ==================== Repeat ====================

    /**
     * Whether the quest comes back around, what holds it back, and what else it resets.
     *
     * <p><b>Authoring this block AT ALL is what makes a quest repeatable</b>, so the smallest
     * repeatable quest is {@code "Repeat": {}} - nothing holds it back, and whatever offers it
     * decides when it comes round. Everything inside is an independent constraint and they all have
     * to pass: a rolling {@code Cooldown} wait, a {@code Reset} calendar allowance, a lifetime
     * {@code MaxCompletions} cap, and a {@code PerRun} allowance over a calendar event's runs.
     */
    public static final class Repeat {

        /** {@code CooldownFrom} authored as the instant the reward is taken; the default. */
        public static final String FROM_CLAIM = "Claim";

        /** {@code CooldownFrom} authored as the instant the steps were finished. */
        public static final String FROM_COMPLETE = "Complete";

        @Nullable protected DurationGroup cooldown;
        @Nullable protected String cooldownFrom;
        @Nullable protected Reset reset;
        @Nullable protected Integer maxCompletions;
        @Nullable protected PerRun perRun;
        @Nullable protected String[] resetsOnComplete;

        public static final BuilderCodec<Repeat> CODEC = BuilderCodec.builder(Repeat.class, Repeat::new)
                .appendInherited(new KeyedCodec<>("Cooldown", DurationGroup.CODEC, false),
                        (o, v) -> o.cooldown = v, o -> o.cooldown, (o, p) -> o.cooldown = p.cooldown)
                .documentation("A rolling wait before the quest can be taken again, authored in whole units "
                        + "that add up: {\"Hours\": 24} for a day, {\"Days\": 7} for a week. Unauthored means no "
                        + "rolling wait at all.").add()
                .appendInherited(new KeyedCodec<>("CooldownFrom", Codec.STRING, false),
                        (o, v) -> o.cooldownFrom = v, o -> o.cooldownFrom,
                        (o, p) -> o.cooldownFrom = p.cooldownFrom)
                .metadata(EditorSchema.oneOfDocumented(
                        FROM_CLAIM, "Count from the reward being taken",
                        FROM_COMPLETE, "Count from the steps being finished"))
                .metadata(EditorSchema.defaultValue(FROM_CLAIM))
                .documentation("Which instant the rolling wait counts from: Claim (the reward being taken, the "
                        + "default) or Complete (the steps being finished). Choose Complete for a quest belonging "
                        + "to a rotating offer, so collecting late does not burn a slot in the next period.").add()
                .appendInherited(new KeyedCodec<>("Reset", Reset.CODEC, false),
                        (o, v) -> o.reset = v, o -> o.reset, (o, p) -> o.reset = p.reset)
                .documentation("A calendar allowance: how many times the quest may be finished inside one "
                        + "fixed window (a day, a week, eight hours, a fortnight), counted from a boundary on "
                        + "the clock rather than from the player's last go. Unauthored means no calendar "
                        + "limit.").add()
                .appendInherited(new KeyedCodec<>("MaxCompletions", Codec.INTEGER, false),
                        (o, v) -> o.maxCompletions = v, o -> o.maxCompletions,
                        (o, p) -> o.maxCompletions = p.maxCompletions)
                .documentation("A lifetime cap: how many times one player may ever finish it. 0 or unauthored "
                        + "means uncapped. A player who has spent the cap sees the quest as finished for good.").add()
                .appendInherited(new KeyedCodec<>("PerRun", PerRun.CODEC, false),
                        (o, v) -> o.perRun = v, o -> o.perRun, (o, p) -> o.perRun = p.perRun)
                .documentation("Once a run of a calendar event: the quest is offered only while a run of Event "
                        + "is going on, and at most Times finishes count in one run. A run forced on, or one whose "
                        + "days the server owner moved, is still the run it was. A quest left unfinished when its "
                        + "run ends keeps its progress for the next run unless Carry is false. Unauthored means no "
                        + "run allowance.").add()
                .appendInherited(new KeyedCodec<>("ResetsOnComplete", Codec.STRING_ARRAY, false),
                        (o, v) -> o.resetsOnComplete = v, o -> o.resetsOnComplete,
                        (o, p) -> o.resetsOnComplete = p.resetsOnComplete)
                .documentation("Quest ids whose progress is wiped when this one finishes, so a chain can come "
                        + "round again. Handy for a weekly that re-arms its dailies.").add()
                .build();

        public Repeat() {
        }

        @Nonnull
        public static Repeat of(@Nullable DurationGroup cooldown, @Nullable String cooldownFrom,
                @Nullable Reset reset, @Nullable Integer maxCompletions,
                @Nullable String[] resetsOnComplete) {
            Repeat r = new Repeat();
            r.cooldown = cooldown;
            r.cooldownFrom = cooldownFrom;
            r.reset = reset;
            r.maxCompletions = maxCompletions;
            r.resetsOnComplete = resetsOnComplete == null ? null : resetsOnComplete.clone();
            return r;
        }

        /** The authored rolling wait, or null when the quest authors none. */
        @Nullable
        public DurationGroup getCooldown() {
            return cooldown;
        }

        /** The rolling wait in milliseconds; 0 when unauthored. */
        public long cooldownMs() {
            return cooldown == null ? 0L : cooldown.totalMs();
        }

        /** The authored anchor exactly as written, unparsed; null when unauthored. */
        @Nullable
        public String getCooldownFrom() {
            return cooldownFrom;
        }

        /** The parsed anchor, or null when a value was authored that is not one of the two. */
        @Nullable
        public Quest.Repeat.CooldownFrom parsedCooldownFrom() {
            if (cooldownFrom == null || cooldownFrom.isBlank()) {
                return Quest.Repeat.CooldownFrom.CLAIM;
            }
            String value = cooldownFrom.trim();
            if (FROM_CLAIM.equalsIgnoreCase(value)) {
                return Quest.Repeat.CooldownFrom.CLAIM;
            }
            return FROM_COMPLETE.equalsIgnoreCase(value) ? Quest.Repeat.CooldownFrom.COMPLETE : null;
        }

        /** The anchor, falling back to the documented default when the authored value is unknown. */
        @Nonnull
        public Quest.Repeat.CooldownFrom effectiveCooldownFrom() {
            Quest.Repeat.CooldownFrom parsed = parsedCooldownFrom();
            return parsed == null ? Quest.Repeat.CooldownFrom.CLAIM : parsed;
        }

        /** The authored calendar allowance, or null when the quest authors none. */
        @Nullable
        public Reset getReset() {
            return reset;
        }

        /** The lifetime cap; 0 (uncapped) when unauthored or authored negative. */
        public int maxCompletions() {
            return maxCompletions == null ? 0 : Math.max(0, maxCompletions.intValue());
        }

        /** The authored lifetime cap exactly as written, for a validator that must see a bad one. */
        @Nullable
        public Integer getMaxCompletions() {
            return maxCompletions;
        }

        /** The authored once-a-run allowance, or null when the quest authors none. */
        @Nullable
        public PerRun getPerRun() {
            return perRun;
        }

        @Nullable
        public String[] getResetsOnComplete() {
            return resetsOnComplete == null ? null : resetsOnComplete.clone();
        }

        @Nonnull
        public List<String> resetsOnCompleteList() {
            if (resetsOnComplete == null) {
                return List.of();
            }
            List<String> out = new ArrayList<>(resetsOnComplete.length);
            for (String questId : resetsOnComplete) {
                if (questId != null && !questId.isBlank()) {
                    out.add(questId.trim().toLowerCase(Locale.ROOT));
                }
            }
            return out;
        }

        /**
         * The engine's repeat rule for these knobs. Never null: the block existing at all IS the
         * repeatable flag, so an empty block folds to the externally governed rule.
         */
        @Nonnull
        public Quest.Repeat toRepeat() {
            return new Quest.Repeat(cooldownMs(), effectiveCooldownFrom(),
                    reset == null ? null : reset.toReset(), maxCompletions(),
                    perRun == null ? null : perRun.toPerRun());
        }

        // ==================== Reset ====================

        /**
         * The calendar allowance: how many times the quest may be finished inside one fixed window.
         * Counted from a boundary on the server's own clock (UTC), not from the player's last go, so
         * everybody's daily rolls over at the same instant.
         *
         * <p>The window's LENGTH is {@code Every}, a duration group of whole units; {@code Period}
         * is the shorthand for the two commonest lengths and desugars to {@code Every {Days: 1}} or
         * {@code Every {Weeks: 1}}. When both are authored {@code Every} wins and the audit says so.
         */
        public static final class Reset {

            /** {@code Period} authored as a day; the default. */
            public static final String PERIOD_DAILY = "Daily";

            /** {@code Period} authored as a week. */
            public static final String PERIOD_WEEKLY = "Weekly";

            /** The two window lengths {@code Period} is shorthand for. */
            public enum Period {
                DAILY(PeriodMath.DAY_MS),
                WEEKLY(PeriodMath.WEEK_MS);

                private final long ms;

                Period(long ms) {
                    this.ms = ms;
                }

                /** The window length this word stands for. */
                public long ms() {
                    return ms;
                }
            }

            @Nullable protected DurationGroup every;
            @Nullable protected String period;
            @Nullable protected Integer atMinutes;
            @Nullable protected String weekday;
            @Nullable protected Integer times;

            public static final BuilderCodec<Reset> CODEC = BuilderCodec.builder(Reset.class, Reset::new)
                    .appendInherited(new KeyedCodec<>("Every", DurationGroup.CODEC, false),
                            (o, v) -> o.every = v, o -> o.every, (o, p) -> o.every = p.every)
                    .documentation("How long one window lasts, in whole units that add up: {\"Hours\": 8} for "
                            + "three windows a day, {\"Days\": 1} for a daily, {\"Weeks\": 2} for a fortnight. "
                            + "Boundaries fall on a fixed grid counted from 1 January 1970 UTC, shifted by "
                            + "AtMinutes and, for a window that is a whole number of weeks, by Weekday. "
                            + "Unauthored means whatever Period says, which is one day when that is unauthored "
                            + "too.").add()
                    .appendInherited(new KeyedCodec<>("Period", Codec.STRING, false),
                            (o, v) -> o.period = v, o -> o.period, (o, p) -> o.period = p.period)
                    .metadata(EditorSchema.oneOfDocumented(
                            PERIOD_DAILY, "The window is one day",
                            PERIOD_WEEKLY, "The window is one week"))
                    .metadata(EditorSchema.defaultValue(PERIOD_DAILY))
                    .documentation("Daily or Weekly: shorthand for Every {\"Days\": 1} or Every {\"Weeks\": 1}. "
                            + "Unauthored means Daily. When Every is authored as well, Every is the window "
                            + "and this is ignored.").add()
                    .appendInherited(new KeyedCodec<>("AtMinutes", Codec.INTEGER, false),
                            (o, v) -> o.atMinutes = v, o -> o.atMinutes, (o, p) -> o.atMinutes = p.atMinutes)
                    .documentation("How many minutes past the boundary the window rolls over, on the server "
                            + "clock in UTC. Unauthored means midnight UTC; 240 moves it to 04:00, which is how "
                            + "a server whose players are all in one part of the world stops a daily flipping "
                            + "over in the middle of their evening. On an eight-hour window it shifts every "
                            + "boundary of the day by the same amount.").add()
                    .appendInherited(new KeyedCodec<>("Weekday", Codec.STRING, false),
                            (o, v) -> o.weekday = v, o -> o.weekday, (o, p) -> o.weekday = p.weekday)
                    .metadata(EditorSchema.oneOf("Monday", "Tuesday", "Wednesday", "Thursday",
                            "Friday", "Saturday", "Sunday"))
                    .metadata(EditorSchema.defaultValue("Monday"))
                    .documentation("Which day the window starts on (Monday, Tuesday, ...), for a window that is "
                            + "a whole number of weeks: Weekly, or Every {\"Weeks\": 2}. Unauthored means "
                            + "Monday. It does nothing on any other length.").add()
                    .appendInherited(new KeyedCodec<>("Times", Codec.INTEGER, false),
                            (o, v) -> o.times = v, o -> o.times, (o, p) -> o.times = p.times)
                    .metadata(EditorSchema.defaultValue(1))
                    .documentation("How many FINISHES fit inside one window. Unauthored means 1. A run "
                            + "whose reward is still waiting to be collected has already spent its slot "
                            + "here.").add()
                    .build();

            public Reset() {
            }

            @Nonnull
            public static Reset of(@Nullable String period, @Nullable Integer atMinutes,
                    @Nullable String weekday, @Nullable Integer times) {
                return of(null, period, atMinutes, weekday, times);
            }

            @Nonnull
            public static Reset of(@Nullable DurationGroup every, @Nullable String period,
                    @Nullable Integer atMinutes, @Nullable String weekday, @Nullable Integer times) {
                Reset r = new Reset();
                r.every = every;
                r.period = period;
                r.atMinutes = atMinutes;
                r.weekday = weekday;
                r.times = times;
                return r;
            }

            /** The authored window length exactly as written; null when unauthored. */
            @Nullable
            public DurationGroup getEvery() {
                return every;
            }

            /** The authored period exactly as written, unparsed; null when unauthored. */
            @Nullable
            public String getPeriod() {
                return period;
            }

            /**
             * The parsed shorthand: {@code DAILY} when unauthored, or null when a value was authored
             * that is neither word. It says nothing about {@code Every}; ask {@link #periodMs()} for
             * the window that is actually used.
             */
            @Nullable
            public Period parsedPeriod() {
                if (period == null || period.isBlank()) {
                    return Period.DAILY;
                }
                String value = period.trim();
                if (PERIOD_DAILY.equalsIgnoreCase(value)) {
                    return Period.DAILY;
                }
                return PERIOD_WEEKLY.equalsIgnoreCase(value) ? Period.WEEKLY : null;
            }

            /**
             * The window length that is used: an authored {@code Every} that adds up to anything,
             * else what {@code Period} says, else one day. A validator is what tells the author
             * about an {@code Every} that adds up to nothing or a {@code Period} nobody understood;
             * falling back here keeps a typo from taking a whole quest out of circulation.
             */
            public long periodMs() {
                if (every != null && every.totalMs() > 0L) {
                    return every.totalMs();
                }
                Period parsedPeriod = parsedPeriod();
                return (parsedPeriod == null ? Period.DAILY : parsedPeriod).ms();
            }

            /** The authored weekday exactly as written, unparsed; null when unauthored. */
            @Nullable
            public String getWeekday() {
                return weekday;
            }

            /** The parsed weekday, or null when a value was authored that is not a day name. */
            @Nullable
            public DayOfWeek parsedWeekday() {
                if (weekday == null || weekday.isBlank()) {
                    return DayOfWeek.MONDAY;
                }
                try {
                    return DayOfWeek.valueOf(weekday.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException unknown) {
                    return null;
                }
            }

            /** The authored rollover offset exactly as written, for a validator. */
            @Nullable
            public Integer getAtMinutes() {
                return atMinutes;
            }

            /** The authored allowance exactly as written, for a validator. */
            @Nullable
            public Integer getTimes() {
                return times;
            }

            /**
             * The engine's calendar rule for these knobs, each unparseable value falling back to its
             * documented default. A validator is what tells the author about one; falling back
             * silently here keeps a typo from taking a whole quest out of circulation.
             */
            @Nonnull
            public Quest.Repeat.Reset toReset() {
                DayOfWeek parsedWeekday = parsedWeekday();
                return new Quest.Repeat.Reset(periodMs(),
                        atMinutes == null ? 0 : atMinutes.intValue(),
                        parsedWeekday == null ? DayOfWeek.MONDAY : parsedWeekday,
                        times == null ? 1 : times.intValue());
            }
        }

        // ==================== PerRun ====================

        /**
         * Once a run of a calendar event: the event whose runs the quest counts by, how many finishes one run
         * allows, and whether an unfinished quest carries its progress to the next run. The engine's form is
         * {@link Quest.Repeat.PerRun}.
         */
        public static final class PerRun {

            @Nullable protected String event;
            @Nullable protected Integer times;
            @Nullable protected Boolean carry;

            public static final BuilderCodec<PerRun> CODEC = BuilderCodec.builder(PerRun.class, PerRun::new)
                    .appendInherited(new KeyedCodec<>("Event", Codec.STRING, false),
                            (o, v) -> o.event = v, o -> o.event, (o, p) -> o.event = p.event)
                    .documentation("The calendar event whose runs the quest counts by, by its file name (a "
                            + "CalendarEvents id). Required: a PerRun naming none is ignored. Write @run as a "
                            + "reward parameter's whole value for the run the quest was finished in (its year, "
                            + "unless the event labels its runs another way), or @year for that run's year.").add()
                    .appendInherited(new KeyedCodec<>("Times", Codec.INTEGER, false),
                            (o, v) -> o.times = v, o -> o.times, (o, p) -> o.times = p.times)
                    .metadata(EditorSchema.defaultValue(1))
                    .documentation("How many FINISHES fit inside one run of the event. Unauthored means 1. A run "
                            + "whose reward is still waiting to be collected has already spent its slot.").add()
                    .appendInherited(new KeyedCodec<>("Carry", Codec.BOOLEAN, false),
                            (o, v) -> o.carry = v, o -> o.carry, (o, p) -> o.carry = p.carry)
                    .metadata(EditorSchema.defaultValue(true))
                    .documentation("Whether an unfinished quest carries its progress to the event's next run; "
                            + "unauthored means true, so it comes back where the player left it. False starts it "
                            + "afresh each run, for a quest of a weekly or monthly event.").add()
                    .build();

            public PerRun() {
            }

            /** The authored event exactly as written; null when unauthored. */
            @Nullable
            public String getEvent() {
                return event;
            }

            /** The authored allowance exactly as written, for a validator. */
            @Nullable
            public Integer getTimes() {
                return times;
            }

            /** The engine's rule, or null when no event is named; Times below 1 reads as 1, unauthored Carry as true. */
            @Nullable
            public Quest.Repeat.PerRun toPerRun() {
                return event == null || event.isBlank() ? null
                        : new Quest.Repeat.PerRun(event, times == null ? 1 : times.intValue(),
                                carry == null || carry);
            }
        }
    }

    // ==================== The dual-form leaf ====================

    /**
     * A leaf an author may write as a plain {@code true} or as a word: {@code true} is shorthand for
     * the {@code giver} sentinel, {@code false} reads as nothing authored, and any string is taken as
     * written. It exists so the commonest answer ("back to whoever gave it to me") is one word rather
     * than a spelling to remember, without turning the field into an object.
     *
     * <p>It always ENCODES as the string, so a file round-trips to one canonical spelling; the
     * exported schema still declares both authored forms so the in-game asset editor can mount
     * either.
     *
     * <p>Public so another authoring format carrying a {@code TurnInAt} leaf decodes the same four
     * spellings the same way and hands the word to {@link #resolveTurnInAt}; the rule exists once.
     */
    public static final class BooleanOrStringCodec implements Codec<String> {

        public static final BooleanOrStringCodec INSTANCE = new BooleanOrStringCodec();

        private BooleanOrStringCodec() {
        }

        @Override
        @Nullable
        public String decode(BsonValue value, ExtraInfo extraInfo) {
            if (value.isBoolean()) {
                return value.asBoolean().getValue() ? QuestObjectiveAsset.GIVER_SENTINEL : null;
            }
            return Codec.STRING.decode(value, extraInfo);
        }

        @Override
        @Nonnull
        public BsonValue encode(String value, ExtraInfo extraInfo) {
            return Codec.STRING.encode(value, extraInfo);
        }

        @Override
        @Nullable
        public String decodeJson(RawJsonReader reader, ExtraInfo extraInfo) throws IOException {
            int next = reader.peek();
            if (next == 't' || next == 'T' || next == 'f' || next == 'F') {
                return reader.readBooleanValue() ? QuestObjectiveAsset.GIVER_SENTINEL : null;
            }
            return Codec.STRING.decodeJson(reader, extraInfo);
        }

        @Override
        @Nonnull
        public Schema toSchema(@Nonnull SchemaContext context) {
            // The plain-true shorthand decodes too, and the in-game Asset Editor fails a property
            // pane over any authored value shape the exported schema omits, so the schema
            // declares both arms.
            return Schema.anyOf(new BooleanSchema(), Codec.STRING.toSchema(context));
        }
    }

    // ==================== Npc ====================

    /**
     * Who offers the quest and where it is handed in. Both are opaque ids this library only ever
     * compares: what an id points at is the reading mod's business.
     */
    public static final class Npc {

        @Nullable protected String viewId;
        @Nullable protected String turnInId;
        @Nullable protected String subject;

        public static final BuilderCodec<Npc> CODEC = BuilderCodec.builder(Npc.class, Npc::new)
                .appendInherited(new KeyedCodec<>("ViewId", Codec.STRING, false),
                        (o, v) -> o.viewId = v, o -> o.viewId, (o, p) -> o.viewId = p.viewId)
                .metadata(EditorSchema.suggest(EditorDataSets.NPC_IDS))
                .documentation("The id of whoever offers this quest, so a listing can show the right quests at "
                        + "the right character.").add()
                .appendInherited(new KeyedCodec<>("TurnInId", Codec.STRING, false),
                        (o, v) -> o.turnInId = v, o -> o.turnInId, (o, p) -> o.turnInId = p.turnInId)
                .metadata(EditorSchema.suggest(EditorDataSets.NPC_IDS))
                .documentation("Where the quest is handed in. The literal 'giver' means ViewId, so moving a quest "
                        + "giver needs one edit rather than two. When no objective is a TURN_IN step, naming a "
                        + "place here adds the report-back step for you: a hand-in of nothing under the id "
                        + "'turn_in', listed after every authored step and locked to this place. Unauthored means "
                        + "any hand-in surface will do, and an objective may still name its own.").add()
                .appendInherited(new KeyedCodec<>("Subject", Codec.STRING, false),
                        (o, v) -> o.subject = v, o -> o.subject, (o, p) -> o.subject = p.subject)
                .documentation("What this quest is about, by id (a track id), so a character the server says "
                        + "stands in for ViewId's character on that subject (a trainer taking a track over) gives "
                        + "it instead, and every line naming the giver names them. Unauthored, "
                        + "ViewId's character always gives it. Ignored (with a log line) on a quest that also hands in or "
                        + "collects at the giver, which binds that place when the quest loads.").add()
                .build();

        public Npc() {
        }

        @Nonnull
        public static Npc of(@Nullable String viewId, @Nullable String turnInId) {
            Npc n = new Npc();
            n.viewId = viewId;
            n.turnInId = turnInId;
            return n;
        }

        @Nullable
        public String getViewId() {
            return viewId == null || viewId.isBlank() ? null : viewId.trim();
        }

        /** The subject a standing-in character is matched on, or null when none is authored. */
        @Nullable
        public String getSubject() {
            return subject == null || subject.isBlank() ? null : subject.trim();
        }

        /** The authored hand-in id, sentinel unresolved. */
        @Nullable
        public String getTurnInId() {
            return turnInId;
        }

        /** True when the hand-in id is the "wherever this quest came from" sentinel. */
        public boolean turnsInAtGiver() {
            return turnInId != null && turnInId.trim().equalsIgnoreCase(QuestObjectiveAsset.GIVER_SENTINEL);
        }

        /** The hand-in id with the {@code giver} sentinel resolved against {@code giverId}. */
        @Nullable
        public String effectiveTurnInId(@Nullable String giverId) {
            if (turnInId == null || turnInId.isBlank()) {
                return null;
            }
            return turnsInAtGiver() ? giverId : turnInId.trim();
        }
    }
}
