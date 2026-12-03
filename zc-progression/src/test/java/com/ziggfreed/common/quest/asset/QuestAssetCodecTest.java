package com.ziggfreed.common.quest.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.schema.SchemaContext;
import com.hypixel.hytale.codec.schema.config.ArraySchema;
import com.hypixel.hytale.codec.schema.config.Schema;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.factor.FeatureFlags;
import com.ziggfreed.common.giver.GiverSuccession;
import com.ziggfreed.common.progress.MatchMode;
import com.ziggfreed.common.progress.ObjectiveDef;
import com.ziggfreed.common.quest.Quest;
import com.ziggfreed.common.season.SeasonGate;
import com.ziggfreed.common.validation.Finding;
import com.ziggfreed.common.validation.Severity;

/**
 * {@link QuestAsset}'s decode contract, and above all what native {@code Parent} inheritance does to
 * it.
 *
 * <p>The load-bearing case is {@code Objectives}: it is a MAP rather than an array precisely so a
 * child quest can retune ONE step and keep its siblings. An array would be a single leaf as far as
 * inheritance goes, so authoring it at all would drop every inherited step - which is the whole
 * reason for the map, and is therefore proved here rather than assumed.
 */
class QuestAssetCodecTest {

    private static final long DAY_MS = 86_400_000L;

    static QuestAsset decode(String json, String id, String parentId, QuestAsset parent) throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(QuestAsset.class, id, parentId);
        return QuestAsset.CODEC.decodeAndInheritJsonAsset(
                RawJsonReader.fromJsonString(json), parent, new AssetExtraInfo<>(data));
    }

    static QuestAsset decodeRoot(String json, String id) throws IOException {
        return decode(json, id, null, null);
    }

    // ==================== Objectives: the map-vs-array decision, proved ====================

    @Nested
    class ObjectiveInheritance {

        @Test
        void aChildRetuningOneObjectiveKeepsItsSiblings() throws Exception {
            QuestAsset parent = decodeRoot("""
                    { "Objectives": { "collect": { "Kind": "PICKUP_ITEM", "Target": "Copper_Ore", "Amount": 10 },
                                      "hand_in": { "Kind": "TURN_IN", "Target": "Copper_Ore", "Amount": 10,
                                                   "Order": 2 } } }
                    """, "gather_base");

            QuestAsset child = decode("""
                    { "Objectives": { "collect": { "Amount": 25 } } }
                    """, "gather_copper", "gather_base", parent);

            QuestDefinition definition = child.toDefinition(null);
            ObjectiveDef collect = definition.quest().objective("collect");
            ObjectiveDef handIn = definition.quest().objective("hand_in");

            assertNotNull(collect);
            assertEquals(25L, collect.amount(), "the child's own number must win");
            assertEquals("Copper_Ore", collect.target(),
                    "a sibling leaf of the very step it touched must survive");
            assertNotNull(handIn, "a step the child never mentioned must survive - this is what the map buys");
            assertEquals(10L, handIn.amount());
            assertEquals(2, handIn.order());
        }

        @Test
        void aChildMayAddAnObjectiveTheParentNeverHad() throws Exception {
            QuestAsset parent = decodeRoot("""
                    { "Objectives": { "collect": { "Kind": "PICKUP_ITEM", "Target": "Copper_Ore" } } }
                    """, "gather_base");

            QuestAsset child = decode("""
                    { "Objectives": { "escort": { "Kind": "TALK_TO_NPC", "Target": "guide" } } }
                    """, "gather_plus", "gather_base", parent);

            Quest quest = child.toDefinition(null).quest();
            assertEquals(2, quest.objectives().size());
            assertNotNull(quest.objective("collect"));
            assertNotNull(quest.objective("escort"));
        }

        @Test
        void everyGroupInheritsLeafByLeaf() throws Exception {
            QuestAsset parent = decodeRoot("""
                    { "Text":       { "TitleKey": "quest.base.title", "FlavorKey": "quest.base.flavor" },
                      "Listing":    { "Category": "gathering", "SortOrder": 10, "Tags": ["daily"],
                                      "RequirePrerequisites": true },
                      "Flow":       { "AutoTrack": true },
                      "Repeat":     { "Cooldown": { "Hours": 24 } },
                      "Npc":        { "ViewId": "guide", "TurnInId": "giver" } }
                    """, "base");

            QuestDefinition child = decode("""
                    { "Text": { "TitleKey": "quest.child.title" } }
                    """, "child", "base", parent).toDefinition(null);

            assertEquals("quest.child.title", child.titleKey(), "the child's own leaf wins");
            assertEquals("quest.base.flavor", child.flavorKey(), "its untouched sibling survives");
            assertEquals("gathering", child.category(), "and so does every other group");
            assertEquals(10, child.sortOrder());
            assertEquals(List.of("daily"), child.quest().tags());
            assertTrue(child.quest().autoTrack());
            assertTrue(child.quest().repeatable());
            assertEquals(86_400_000L, child.quest().repeat().cooldownMs());
            assertTrue(child.quest().visibility().requirePrerequisites());
            assertEquals("guide", child.npcViewId());
        }

        @Test
        void eachRewardBucketIsOneLeafSoAuthoringItReplacesTheInheritedList() throws Exception {
            QuestAsset parent = decodeRoot("""
                    { "Rewards": { "Claim": [ { "Kind": "yourmod:currency", "Params": { "Amount": "50" } },
                                              { "Kind": "yourmod:item", "Params": { "Item": "Torch" } } ] } }
                    """, "base");

            assertEquals(2, decode("{ \"Enabled\": true }", "silent", "base", parent)
                            .toDefinition(null).quest().rewards().size(),
                    "a child that never mentions Rewards inherits the whole group");

            assertEquals(1, decode("""
                            { "Rewards": { "Claim": [ { "Kind": "yourmod:item", "Params": { "Item": "Lantern" } } ] } }
                            """, "loud", "base", parent).toDefinition(null).quest().rewards().size(),
                    "a bucket is ONE leaf, so authoring it replaces the inherited list rather than adding to it");

            assertTrue(decode("{ \"Rewards\": { \"Claim\": [] } }", "empty", "base", parent)
                            .toDefinition(null).quest().rewards().isEmpty(),
                    "an authored empty bucket is how a child inherits a quest and pays out nothing");
        }
    }

    // ==================== repeat ====================

    @Nested
    class RepeatRules {

        @Test
        void anEmptyBlockIsAnExternallyGovernedRepeatable() throws Exception {
            Quest quest = decodeRoot("{ \"Repeat\": { } }", "governed").toDefinition(null).quest();

            assertTrue(quest.repeatable(), "authoring the block at all is what makes it repeatable");
            assertEquals(Quest.Repeat.EXTERNALLY_GOVERNED, quest.repeat(),
                    "nothing inside means nothing holds it back");
        }

        @Test
        void aCalendarWindowNeedsNoCooldownBesideIt() throws Exception {
            Quest.Repeat repeat = decodeRoot("""
                    { "Repeat": { "Reset": { "Period": "Daily" } } }
                    """, "daily").toDefinition(null).quest().repeat();

            assertNotNull(repeat);
            assertEquals(0L, repeat.cooldownMs(), "no rolling wait was authored");
            assertNotNull(repeat.reset());
            assertEquals(DAY_MS, repeat.reset().periodMs());
            assertEquals(1, repeat.reset().times(), "unauthored Times means once per window");
        }

        @Test
        void dailyIsShorthandForEveryOneDayAndWeeklyForEveryOneWeek() throws Exception {
            assertEquals(reset("{ \"Period\": \"Daily\" }"), reset("{ \"Every\": { \"Days\": 1 } }"),
                    "the two spellings fold to the same runtime window");
            assertEquals(reset("{ \"Period\": \"Weekly\", \"Weekday\": \"Sunday\" }"),
                    reset("{ \"Every\": { \"Weeks\": 1 }, \"Weekday\": \"Sunday\" }"));
            assertEquals(reset("{ }"), reset("{ \"Period\": \"Daily\" }"),
                    "nothing authored is a day, exactly as the word is");
        }

        @Test
        void everyTakesAnyLength() throws Exception {
            assertEquals(8L * 3_600_000L, reset("{ \"Every\": { \"Hours\": 8 } }").periodMs());
            assertEquals(14L * DAY_MS, reset("{ \"Every\": { \"Weeks\": 2 } }").periodMs(),
                    "Weeks is a unit the duration group adds up like the others");
            assertEquals(reset("{ \"Every\": { \"Weeks\": 2 } }"),
                    reset("{ \"Every\": { \"Days\": 14 } }"), "a fortnight is a fortnight either way");
            assertTrue(reset("{ \"Every\": { \"Weeks\": 3 } }").weekAligned());
            assertFalse(reset("{ \"Every\": { \"Days\": 3 } }").weekAligned());
        }

        @Test
        void everyWinsOverPeriodAndTheAuditSaysSo() throws Exception {
            QuestAsset asset = decodeRoot("""
                    { "Repeat": { "Reset": { "Period": "Weekly", "Every": { "Hours": 8 } } } }
                    """, "both");

            assertEquals(8L * 3_600_000L, asset.toDefinition(null).quest().repeat().reset().periodMs(),
                    "the explicit length is the window; the shorthand beside it is ignored");
            assertTrue(codes(asset).contains("REPEAT_EVERY_AND_PERIOD"),
                    "the author is told the Period is redundant");
        }

        /**
         * The Quest Resets screen writes the owner's window ({@code Every}) over a pack that wrote only {@code Period}:
         * the owner's choice by design, so no "drop Period" for a leaf the owner cannot drop; a pack that wrote both
         * is still told.
         */
        @Test
        void anOwnersWindowOverThePacksPeriodIsNoWarningButOneFileWritingBothStillIs() throws Exception {
            QuestAsset composed = decodeRoot("""
                    { "Repeat": { "Reset": { "Period": "Daily", "Every": { "Minutes": 720 } } } }
                    """, "owner");
            QuestAsset packPeriodOnly = decodeRoot("""
                    { "Repeat": { "Reset": { "Period": "Daily" } } }
                    """, "pack");
            QuestAsset packBoth = decodeRoot("""
                    { "Repeat": { "Reset": { "Period": "Daily", "Every": { "Hours": 8 } } } }
                    """, "packboth");

            QuestAsset ownerPeriodToo = decodeRoot("""
                    { "Repeat": { "Reset": { "Period": "Weekly", "Every": { "Minutes": 720 } } } }
                    """, "ownerboth");

            assertFalse(QuestPoolValidator.repeatFindings(composed.getRepeat(), packPeriodOnly.getRepeat(), "r")
                    .stream().anyMatch(f -> "REPEAT_EVERY_AND_PERIOD".equals(f.code())),
                    "the owner's window over the pack's own Period");
            assertTrue(QuestPoolValidator.repeatFindings(composed.getRepeat(), packBoth.getRepeat(), "r")
                    .stream().anyMatch(f -> "REPEAT_EVERY_AND_PERIOD".equals(f.code())), "a pack that wrote both");
            assertTrue(QuestPoolValidator.repeatFindings(ownerPeriodToo.getRepeat(), packPeriodOnly.getRepeat(), "r")
                    .stream().anyMatch(f -> "REPEAT_EVERY_AND_PERIOD".equals(f.code())),
                    "an owner file writing a Period of its own beside its Every");
        }

        @Test
        void anEveryThatAddsUpToNothingFallsBackToADayAndTheAuditSaysSo() throws Exception {
            QuestAsset asset = decodeRoot("""
                    { "Repeat": { "Reset": { "Every": { "Hours": 0 } } } }
                    """, "empty");

            assertEquals(DAY_MS, asset.toDefinition(null).quest().repeat().reset().periodMs(),
                    "a window of no length would refuse every completion, so a day is used instead");
            assertTrue(codes(asset).contains("REPEAT_EVERY_EMPTY"));
        }

        @Test
        void aWeekdayOnAWindowThatIsNotWholeWeeksIsReported() throws Exception {
            QuestAsset eightHours = decodeRoot("""
                    { "Repeat": { "Reset": { "Every": { "Hours": 8 }, "Weekday": "Sunday" } } }
                    """, "eight");
            QuestAsset fortnight = decodeRoot("""
                    { "Repeat": { "Reset": { "Every": { "Weeks": 2 }, "Weekday": "Sunday" } } }
                    """, "fortnight");

            assertTrue(codes(eightHours).contains("REPEAT_WEEKDAY_ON_DAILY"));
            assertFalse(codes(fortnight).contains("REPEAT_WEEKDAY_ON_DAILY"),
                    "a two-week window starts on the authored weekday, so the knob is doing something");
        }

        private Quest.Repeat.Reset reset(String resetJson) throws Exception {
            Quest.Repeat repeat = decodeRoot("{ \"Repeat\": { \"Reset\": " + resetJson + " } }", "r")
                    .toDefinition(null).quest().repeat();
            assertNotNull(repeat);
            assertNotNull(repeat.reset());
            return repeat.reset();
        }

        private static List<String> codes(QuestAsset asset) {
            List<String> codes = new ArrayList<>();
            for (Finding finding : QuestPoolValidator.repeatFindings(asset.getRepeat(), "r")) {
                codes.add(finding.code());
            }
            return codes;
        }

        @Test
        void theDurationUnitsAddUp() throws Exception {
            Quest.Repeat repeat = decodeRoot("""
                    { "Repeat": { "Cooldown": { "Hours": 1, "Minutes": 30 } } }
                    """, "ninety").toDefinition(null).quest().repeat();

            assertNotNull(repeat);
            assertEquals(5_400_000L, repeat.cooldownMs());
        }

        @Test
        void everyLeafInheritsRightDownIntoTheNestedWindow() throws Exception {
            QuestAsset parent = decodeRoot("""
                    { "Repeat": { "Cooldown": { "Hours": 24 }, "CooldownFrom": "Complete",
                                  "Reset": { "Period": "Weekly", "Weekday": "Sunday", "Times": 3 } } }
                    """, "base");

            Quest.Repeat child = decode("""
                    { "Repeat": { "MaxCompletions": 5, "Reset": { "Period": "Daily" } } }
                    """, "child", "base", parent).toDefinition(null).quest().repeat();

            assertNotNull(child);
            assertEquals(86_400_000L, child.cooldownMs(), "an untouched leaf carries down");
            assertEquals(Quest.Repeat.CooldownFrom.COMPLETE, child.cooldownFrom());
            assertEquals(5, child.maxCompletions(), "the child's own leaf lands");
            assertNotNull(child.reset());
            assertEquals(DAY_MS, child.reset().periodMs(), "the child's own window leaf wins");
            assertEquals(3, child.reset().times(),
                    "inheritance reaches leaf by leaf right into the nested window, so a child that"
                            + " retunes one knob keeps the rest of the parent's - the same rule the"
                            + " whole schema keeps");
        }

        @Test
        void perRunCountsByACalendarEventsRunsAndDefaultsToOnce() throws Exception {
            Quest.Repeat repeat = decodeRoot("""
                    { "Repeat": { "PerRun": { "Event": "Spring_Fair" } } }
                    """, "fair").toDefinition(null).quest().repeat();

            assertNotNull(repeat);
            assertEquals(new Quest.Repeat.PerRun("Spring_Fair", 1), repeat.perRun(), "unauthored Times means once a run");
            assertEquals(0L, repeat.cooldownMs(), "no rolling wait comes with it");
            assertNull(repeat.reset(), "nor a calendar window");
        }

        @Test
        void aChildRetunesTimesAndKeepsTheParentsEvent() throws Exception {
            QuestAsset parent = decodeRoot("""
                    { "Repeat": { "PerRun": { "Event": "Spring_Fair" }, "MaxCompletions": 5 } }
                    """, "fair_base");
            QuestAsset child = decode("{ \"Repeat\": { \"PerRun\": { \"Times\": 2 } } }", "fair_child", "fair_base",
                    parent);

            Quest.Repeat repeat = child.toDefinition(null).quest().repeat();
            assertEquals(new Quest.Repeat.PerRun("Spring_Fair", 2), repeat.perRun());
            assertEquals(5, repeat.maxCompletions(), "the sibling leaves are inherited untouched");
        }

        @Test
        void perRunCarriesProgressOverUnlessItSaysNot() throws Exception {
            Quest.Repeat.PerRun carried = decodeRoot("{ \"Repeat\": { \"PerRun\": { \"Event\": \"Spring_Fair\" } } }",
                    "fair").toDefinition(null).quest().repeat().perRun();
            assertTrue(carried.carry(), "unauthored: an unfinished quest comes back where the player left it");
            QuestAsset weekly = decodeRoot(
                    "{ \"Repeat\": { \"PerRun\": { \"Event\": \"Fishing_Contest\", \"Carry\": false } } }", "weekly");
            assertFalse(weekly.toDefinition(null).quest().repeat().perRun().carry());
            QuestAsset child = decode("{ \"Repeat\": { \"PerRun\": { \"Times\": 2 } } }", "weekly_child", "weekly",
                    weekly);
            assertFalse(child.toDefinition(null).quest().repeat().perRun().carry(), "a child keeps its parent's Carry");
        }

        @Test
        void aPerRunWithNoEventIsIgnoredAndTheAuditSaysSo() throws Exception {
            QuestAsset asset = decodeRoot("{ \"Repeat\": { \"PerRun\": { \"Times\": 0 } } }", "no_event");

            assertNull(asset.toDefinition(null).quest().repeat().perRun());
            assertTrue(codes(asset).contains("REPEAT_PER_RUN_NO_EVENT"));
            assertTrue(codes(asset).contains("REPEAT_PER_RUN_TIMES_NON_POSITIVE"));
        }

        @Test
        void aPerRunNamingAnEventNoCalendarDeclaresIsAWarning() throws Exception {
            FeatureFlags.register(SeasonGate.NAMESPACE, SeasonGate.featureOf("Spring_Fair"), "test", () -> true);
            try {
                QuestAsset known = decodeRoot("{ \"Repeat\": { \"PerRun\": { \"Event\": \"Spring_Fair\" } } }", "fair");
                QuestAsset typo = decodeRoot("{ \"Repeat\": { \"PerRun\": { \"Event\": \"Spring_Fiar\" } } }", "fiar");

                assertTrue(codes(known).isEmpty(), "an event the calendar declares says nothing");
                List<Finding> knownFindings = new ArrayList<>();
                QuestPoolValidator.checkPerRunEvent(knownFindings, known.getRepeat(), "fair");
                assertTrue(knownFindings.isEmpty(), "an event the calendar declares says nothing at the fold either");
                List<Finding> findings = new ArrayList<>();
                QuestPoolValidator.checkPerRunEvent(findings, typo.getRepeat(), "fiar");
                assertEquals(List.of("REPEAT_PER_RUN_UNKNOWN_EVENT"), findings.stream().map(Finding::code).toList());
                assertEquals(Severity.WARNING, findings.get(0).severity(),
                        "an unknown id is a warning: the quest stays hidden, nothing breaks");
                assertTrue(codes(typo).isEmpty(),
                        "the block's own audit leaves the event to the fold, which asks once per authored file");
            } finally {
                FeatureFlags.reset();
            }
        }

        @Test
        void anUnknownEnumFallsBackAndTheValidatorSaysSo() throws Exception {
            QuestAsset asset = decodeRoot("""
                    { "Repeat": { "CooldownFrom": "Whenever",
                                  "Reset": { "Period": "Fortnightly", "Weekday": "Someday" } } }
                    """, "typo");

            Quest.Repeat folded = asset.toDefinition(null).quest().repeat();
            assertNotNull(folded);
            assertEquals(Quest.Repeat.CooldownFrom.CLAIM, folded.cooldownFrom(),
                    "a typo must not take a whole quest out of circulation");
            assertNotNull(folded.reset());
            assertEquals(DAY_MS, folded.reset().periodMs());

            List<String> codes = new ArrayList<>();
            for (Finding finding : QuestPoolValidator.repeatFindings(asset.getRepeat(), "typo")) {
                codes.add(finding.code());
            }
            assertTrue(codes.contains("REPEAT_UNKNOWN_COOLDOWN_FROM"));
            assertTrue(codes.contains("REPEAT_UNKNOWN_PERIOD"));
            assertTrue(codes.contains("REPEAT_UNKNOWN_WEEKDAY"));
        }
    }

    // ==================== flow ====================

    @Nested
    class FlowGroup {

        @Test
        void hidingLockedStepsIsAuthoredOnTheFlowGroupAndReachesTheQuest() throws Exception {
            Quest quest = decodeRoot("{ \"Flow\": { \"HideLockedSteps\": true } }", "reveal")
                    .toDefinition(null).quest();

            assertTrue(quest.hideLockedSteps());
            assertFalse(quest.sequential(), "its siblings stay unauthored");
        }

        @Test
        void hidingLockedStepsInheritsLeafByLeafLikeTheRestOfTheGroup() throws Exception {
            QuestAsset parent = decodeRoot(
                    "{ \"Flow\": { \"HideLockedSteps\": true, \"AutoTrack\": true } }", "base");

            Quest child = decode("{ \"Flow\": { \"AutoTrack\": false } }", "child", "base", parent)
                    .toDefinition(null).quest();

            assertTrue(child.hideLockedSteps(), "the leaf the child did not mention is inherited");
            assertFalse(child.autoTrack(), "and the one it did wins");
        }
    }

    // ==================== completion conversation ====================

    @Nested
    class CompletionConversation {

        @Test
        void theCompletionConversationInheritsFromAParent() throws Exception {
            QuestAsset parent = decodeRoot("{ \"CompletionDialogue\": \"guide_thanks\" }", "base");

            assertEquals("guide_thanks", decode("{ \"Enabled\": true }", "child", "base", parent)
                    .toDefinition(null).completionDialogue());
        }

        @Test
        void anEmptyCompletionConversationClearsTheInheritedOne() throws Exception {
            QuestAsset parent = decodeRoot("{ \"CompletionDialogue\": \"guide_thanks\" }", "base");

            assertNull(decode("{ \"CompletionDialogue\": \"\" }", "quiet", "base", parent)
                            .toDefinition(null).completionDialogue(),
                    "an authored empty string is how a child says it does not talk afterwards");
        }

        @Test
        void theCompletionConversationIsLowerCasedAndTrimmedAtOneAuthority() throws Exception {
            assertEquals("guide_thanks",
                    decodeRoot("{ \"CompletionDialogue\": \"  Guide_Thanks  \" }", "loud")
                            .toDefinition(null).completionDialogue());
        }

        @Test
        void namingNoConversationIsTheOrdinaryCase() throws Exception {
            assertNull(decodeRoot("{ }", "plain").toDefinition(null).completionDialogue());
        }
    }

    // ==================== defaults ====================

    @Nested
    class Defaults {

        @Test
        void anEmptyFileIsAnOpenOneShotQuestNobodyCanFinishYet() throws Exception {
            QuestDefinition definition = decodeRoot("{ }", "bare").toDefinition(null);

            assertTrue(definition.quest().available(), "unauthored Enabled means in circulation");
            assertFalse(definition.quest().requiresClaim(), "no Claim rewards means nothing waits to be collected");
            assertFalse(definition.quest().autoAccept());
            assertFalse(definition.quest().autoTrack());
            assertFalse(definition.quest().sequential());
            assertFalse(definition.quest().hideLockedSteps(), "unauthored means every step is listed");
            assertNull(definition.quest().repeat(), "no Repeat block at all is a one-shot");
            assertFalse(definition.quest().repeatable());
            assertEquals(Quest.Visibility.OPEN, definition.quest().visibility());
            assertTrue(definition.quest().objectives().isEmpty());
            assertTrue(definition.requires().isEmpty(), "an unauthored Requires block asks for nothing");
            assertEquals(0, definition.sortOrder());
            assertFalse(definition.isGenerated());
        }

        @Test
        void anObjectiveKeepsTheEnginesOwnParseDefaults() throws Exception {
            ObjectiveDef objective = decodeRoot("""
                    { "Objectives": { "collect": { "Kind": "PICKUP_ITEM", "Target": "Copper" } } }
                    """, "q").toDefinition(null).quest().objective("collect");

            assertNotNull(objective);
            assertEquals(MatchMode.CONTAINS, objective.matchMode(), "unauthored MatchMode is the forgiving one");
            assertEquals(1L, objective.amount(), "unauthored Amount is one");
            assertEquals(0, objective.order());
            assertNull(objective.zone());
            assertNull(objective.qualifier());
        }

        @Test
        void anAuthoredMatchModeIsParsedCaseInsensitivelyAndBadInputFallsBack() throws Exception {
            QuestAsset asset = decodeRoot("""
                    { "Objectives": { "a": { "Kind": "BREAK_BLOCK", "MatchMode": "exact" },
                                      "b": { "Kind": "BREAK_BLOCK", "MatchMode": "nonsense" } } }
                    """, "q");
            Quest quest = asset.toDefinition(null).quest();
            assertEquals(MatchMode.EXACT, quest.objective("a").matchMode());
            assertEquals(MatchMode.CONTAINS, quest.objective("b").matchMode(),
                    "an unreadable mode falls back rather than refusing to load the quest");
        }

        @Test
        void theQualifierHasItsOwnComparisonAndCompareWholeIsItsDefault() throws Exception {
            QuestAsset asset = decodeRoot("""
                    { "Objectives": { "a": { "Kind": "KILL_ENTITY", "Target": "Wolf", "MatchMode": "PREFIX",
                                             "Qualifier": "Elite_Pack", "QualifierMatchMode": "prefix" },
                                      "b": { "Kind": "KILL_ENTITY", "Qualifier": "Elite_Pack" },
                                      "c": { "Kind": "KILL_ENTITY", "Qualifier": "Elite_Pack",
                                             "QualifierMatchMode": "nonsense" } } }
                    """, "q");
            Quest quest = asset.toDefinition(null).quest();
            assertEquals(MatchMode.PREFIX, quest.objective("a").qualifierMatchMode());
            assertTrue(quest.objective("a").matches("Wolf_Grey", "Elite_Pack_Alpha"),
                    "one step counts a whole family of qualifiers by their shared prefix");
            assertEquals(MatchMode.EXACT, quest.objective("b").qualifierMatchMode(),
                    "unauthored, a qualifier is compared whole, so every older file keeps its meaning");
            assertFalse(quest.objective("b").matches("Wolf_Grey", "Elite_Pack_Alpha"));
            assertEquals(MatchMode.EXACT, quest.objective("c").qualifierMatchMode(),
                    "an unreadable qualifier mode falls back to compare-whole rather than to the target's default");
        }

        @Test
        void aStepNamesSeveralQualifiersUnderTheOneQualifierComparison() throws Exception {
            QuestAsset asset = decodeRoot("""
                    { "Objectives": { "a": { "Kind": "COMPLETE_QUEST", "Qualifiers": ["REPEATABLE", "SEASONAL"] },
                                      "b": { "Kind": "KILL_ENTITY", "Qualifier": "Elite",
                                             "Qualifiers": ["Boss"], "QualifierMatchMode": "PREFIX" } } }
                    """, "q");
            Quest quest = asset.toDefinition(null).quest();
            assertTrue(quest.objective("a").matches("Any_Quest", "seasonal"));
            assertTrue(quest.objective("a").matches("Any_Quest", "REPEATABLE"));
            assertFalse(quest.objective("a").matches("Any_Quest", "DAILY"));
            assertTrue(quest.objective("b").matches("Wolf", "Elite_Alpha"), "Qualifier joins the list");
            assertTrue(quest.objective("b").matches("Wolf", "Boss_Final"), "and PREFIX reads every entry");
            assertFalse(quest.objective("b").matches("Wolf", "Normal"));
        }

        @Test
        void theQuestStepSchemaDeclaresTheQualifiersArrayToo() {
            Schema qualifiers = QuestObjectiveAsset.CODEC.toSchema(new SchemaContext()).getProperties()
                    .get("Qualifiers");
            assertTrue(qualifiers instanceof ArraySchema, "a quest step gets the shared leaf through appendLeaves");
            assertNotNull(((ArraySchema) qualifiers).getItems());
        }

        /**
         * {@code Targets} round trip: the list decodes onto the step beside {@code Target}, a blank
         * entry is dropped, any entry counts under the step's one {@code MatchMode}, the step reads
         * as targeted, its line names the first entry, and the leaf's schema is a declared array.
         */
        @Test
        void aStepNamesSeveralTargetsUnderTheOneMatchMode() throws Exception {
            QuestAsset asset = decodeRoot("""
                    { "Objectives": { "a": { "Kind": "KILL_ENTITY", "MatchMode": "EXACT",
                                             "Targets": ["yourmod:Wolf_Grey", " ", "yourmod:Wolf_Black"] },
                                      "b": { "Kind": "KILL_ENTITY", "Target": "Boar",
                                             "Targets": ["Bear"], "MatchMode": "PREFIX" } } }
                    """, "q");
            Quest quest = asset.toDefinition(null).quest();
            ObjectiveDef a = quest.objective("a");
            assertEquals(List.of("yourmod:Wolf_Grey", "yourmod:Wolf_Black"), a.targets());
            assertTrue(a.matches("YOURMOD:wolf_black", null), "any entry counts, compared ignoring case");
            assertFalse(a.matches("yourmod:Wolf_Grey_Alpha", null), "EXACT reads every entry");
            assertTrue(a.hasTarget(), "a step naming only Targets is a targeted step");
            assertEquals("yourmod:Wolf_Grey", a.namedTarget(), "its line names the first entry");
            ObjectiveDef b = quest.objective("b");
            assertTrue(b.matches("Boar_Piglet", null), "Target joins the list");
            assertTrue(b.matches("Bear_Polar", null), "and PREFIX reads every entry");
            assertFalse(b.matches("Wolf", null));
            assertEquals("Boar", b.namedTarget());
            Schema targets = QuestObjectiveAsset.CODEC.toSchema(new SchemaContext()).getProperties().get("Targets");
            assertTrue(targets instanceof ArraySchema, "a quest step gets the shared leaf through appendLeaves");
            assertNotNull(((ArraySchema) targets).getItems());
        }

        @Test
        void abstractQuestsAreStillOrdinaryAssetsTheyAreJustNeverOffered() throws Exception {
            assertTrue(decodeRoot("{ \"Abstract\": true }", "base").isAbstract());
            assertFalse(decodeRoot("{ }", "base").isAbstract());
        }

        @Test
        void abstractIsTheOneFieldThatMustNotCarryDownToAChild() throws Exception {
            QuestAsset base = decodeRoot("""
                    { "Abstract": true, "Listing": { "Category": "gathering" },
                      "Objectives": { "collect": { "Kind": "PICKUP_ITEM", "Target": "Ore" } } }
                    """, "base");

            QuestAsset child = decode("{ \"Text\": { \"TitleKey\": \"q.title\" } }", "child", "base", base);

            assertFalse(child.isAbstract(),
                    "inheriting from a skeleton makes a real quest; if this carried down, every child of "
                            + "every base would silently vanish from the pool");
            assertEquals("gathering", child.toDefinition(null).category(),
                    "everything else still inherits");
        }

        @Test
        void anAuthoringCommentIsIgnoredAtEveryLevel() throws Exception {
            QuestDefinition definition = decodeRoot("""
                    { "$Comment": "the tier one gathering quest",
                      "Text": { "$Comment": "keys resolve on the player's own client",
                                "TitleKey": "quest.q.title" },
                      "Objectives": { "$Comment": "one step",
                                      "collect": { "Kind": "PICKUP_ITEM", "Target": "Copper" } } }
                    """, "q").toDefinition(null);

            assertEquals("quest.q.title", definition.titleKey());
            assertEquals(1, definition.quest().objectives().size(),
                    "a comment key inside the objective map must not become an objective");
        }
    }

    // ==================== hand-in resolution ====================

    @Nested
    class HandIn {

        @Test
        void theGiverSentinelResolvesToTheQuestsOwnNpc() throws Exception {
            Quest quest = decodeRoot("""
                    { "Npc": { "ViewId": "guide" },
                      "Objectives": { "hand_in": { "Kind": "TURN_IN", "Target": "Ore",
                                                   "TurnInNpcId": "GIVER" } } }
                    """, "q").toDefinition(null).quest();

            assertEquals("guide", quest.objective("hand_in").turnInLockId());
        }

        @Test
        void aSubjectDecodesAndIsDroppedWhereTheGiverIsBoundAtLoad() throws Exception {
            QuestAsset kept = decodeRoot("""
                    { "Npc": { "ViewId": "guide", "Subject": "Mining" } }
                    """, "q");
            assertEquals("Mining", kept.getNpc().getSubject());

            // A stand-in reader that takes every subject over, so a Subject left in place would move the giver.
            GiverSuccession.install(new GiverSuccession.Reader() {
                @Override
                public String standingIn(String npcId, String subject) {
                    return "stand_in";
                }

                @Override
                public Message nameOf(String npcId) {
                    return null;
                }
            });
            try {
                Quest followed = decodeRoot("""
                        { "Npc": { "ViewId": "guide", "Subject": "Mining" } }
                        """, "q3").toDefinition(null).quest();
                assertEquals("stand_in", followed.npcViewId(), "a quest naming its Subject follows who stands in");

                Quest bound = decodeRoot("""
                        { "Npc": { "ViewId": "guide", "Subject": "Mining", "TurnInId": "giver" } }
                        """, "q2").toDefinition(null).quest();
                assertEquals("guide", bound.npcViewId(), "the authored giver stays where the hand-in is bound to it");
            } finally {
                GiverSuccession.install(null);
            }
        }

        @Test
        void aStepWithNoHandInPlaceFallsBackToTheQuestsOwn() throws Exception {
            Quest quest = decodeRoot("""
                    { "Npc": { "ViewId": "guide", "TurnInId": "giver" },
                      "Objectives": { "hand_in": { "Kind": "TURN_IN", "Target": "Ore" },
                                      "elsewhere": { "Kind": "TURN_IN", "Target": "Ore",
                                                     "TurnInNpcId": "quartermaster" },
                                      "anywhere": { "Kind": "TURN_IN", "Target": "Ore",
                                                    "TurnInNpcId": "" } } }
                    """, "q").toDefinition(null).quest();

            assertEquals("guide", quest.objective("hand_in").turnInLockId(),
                    "the quest says where it is handed in once");
            assertEquals("quartermaster", quest.objective("elsewhere").turnInLockId(),
                    "a step may still send itself somewhere else");
            assertNull(quest.objective("anywhere").turnInLockId(),
                    "an explicitly empty place is how one step opts out of the quest-level surface");
        }

        @Test
        void theSentinelWithNoNpcLeavesTheStepOpenRatherThanLockedToNothing() throws Exception {
            Quest quest = decodeRoot("""
                    { "Objectives": { "hand_in": { "Kind": "TURN_IN", "Target": "Ore", "TurnInNpcId": "giver" } } }
                    """, "q").toDefinition(null).quest();

            assertNull(quest.objective("hand_in").turnInLockId());
        }
    }
}
