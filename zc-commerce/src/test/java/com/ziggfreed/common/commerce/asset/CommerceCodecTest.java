package com.ziggfreed.common.commerce.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.schema.SchemaContext;
import com.hypixel.hytale.codec.schema.config.ArraySchema;
import com.hypixel.hytale.codec.schema.config.Schema;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.board.BoardSpec;
import com.ziggfreed.common.board.asset.BoardAsset;
import com.ziggfreed.common.board.asset.BoardGradeSpec;
import com.ziggfreed.common.board.asset.BoardSlotAsset;
import com.ziggfreed.common.board.asset.BountyAsset;
import com.ziggfreed.common.commerce.fold.BoardAssetSpec;
import com.ziggfreed.common.currency.asset.CurrencyAsset;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.quest.InMemoryQuestProgressStore;
import com.ziggfreed.common.quest.Quest;
import com.ziggfreed.common.quest.QuestEngine;
import com.ziggfreed.common.quest.QuestTurnInSite;
import com.ziggfreed.common.quest.asset.QuestDefinition;
import com.ziggfreed.common.shop.asset.StorefrontAsset;
import com.ziggfreed.common.shop.asset.ShopEntryAsset;
import com.ziggfreed.common.shop.asset.ShopPoolAsset;
import com.ziggfreed.common.shop.asset.ShopValidator;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.ui.kit.ZigTokens;
import com.ziggfreed.common.validation.Finding;

/**
 * The commerce types' decode contract, and above all what native {@code Parent} inheritance does to
 * it: which leaves an author may retune without losing the ones they did not mention, and which are
 * deliberately replaced whole.
 */
class CommerceCodecTest {

    static CurrencyAsset currency(String json, String id, String parentId, CurrencyAsset parent)
            throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(CurrencyAsset.class, id, parentId);
        return CurrencyAsset.CODEC.decodeAndInheritJsonAsset(
                RawJsonReader.fromJsonString(json), parent, new AssetExtraInfo<>(data));
    }

    static StorefrontAsset shop(String json, String id) throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(StorefrontAsset.class, id, null);
        return StorefrontAsset.CODEC.decodeAndInheritJsonAsset(
                RawJsonReader.fromJsonString(json), null, new AssetExtraInfo<>(data));
    }

    static StorefrontAsset shop(String json, String id, String parentId, StorefrontAsset parent) throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(StorefrontAsset.class, id, parentId);
        return StorefrontAsset.CODEC.decodeAndInheritJsonAsset(
                RawJsonReader.fromJsonString(json), parent, new AssetExtraInfo<>(data));
    }

    static ShopPoolAsset pool(String json, String id) throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(ShopPoolAsset.class, id, null);
        return ShopPoolAsset.CODEC.decodeAndInheritJsonAsset(
                RawJsonReader.fromJsonString(json), null, new AssetExtraInfo<>(data));
    }

    static ShopEntryAsset entry(String json, String id, String parentId, ShopEntryAsset parent)
            throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(ShopEntryAsset.class, id, parentId);
        return ShopEntryAsset.CODEC.decodeAndInheritJsonAsset(
                RawJsonReader.fromJsonString(json), parent, new AssetExtraInfo<>(data));
    }

    static BoardAsset board(String json, String id, String parentId, BoardAsset parent) throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(BoardAsset.class, id, parentId);
        return BoardAsset.CODEC.decodeAndInheritJsonAsset(
                RawJsonReader.fromJsonString(json), parent, new AssetExtraInfo<>(data));
    }

    static BountyAsset bounty(String json, String id, String parentId, BountyAsset parent)
            throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(BountyAsset.class, id, parentId);
        return BountyAsset.CODEC.decodeAndInheritJsonAsset(
                RawJsonReader.fromJsonString(json), parent, new AssetExtraInfo<>(data));
    }

    // ==================== the id is the filename, lower-cased ====================

    @Test
    void everyTypeCanonicalizesItsIdToLowerCase() throws Exception {
        assertEquals("bounty_token", currency("{}", "Bounty_Token", null, null).getId());
        assertEquals("general", shop("{}", "General").getId());
        assertEquals("featured", pool("{}", "Featured").getId());
        assertEquals("boost_mining", entry("{}", "Boost_Mining", null, null).getId());
        assertEquals("daily", board("{}", "Daily", null, null).getId());
        assertEquals("bounty_hunt_trork", bounty("{}", "Bounty_Hunt_Trork", null, null).getId());
    }

    // ==================== the price ====================

    @Nested
    class Price {

        @Test
        void aMultiWalletPriceKeepsEveryComponent() throws Exception {
            ShopEntryAsset offer = entry("""
                    { "Cost": { "Currencies": { "Bounty_Token": 150, "Life_Essence": 80 } } }
                    """, "cache", null, null);

            assertEquals(2, offer.costOrFree().currencyAmounts().size());
            assertEquals(150L, offer.costOrFree().currencyAmounts().get("bounty_token"));
            assertEquals(80L, offer.costOrFree().currencyAmounts().get("life_essence"));
            assertFalse(offer.costOrFree().combinesAny(), "an unauthored Combine charges every component");
        }

        @Test
        void anUnauthoredPriceIsFreeRatherThanNull() throws Exception {
            assertTrue(entry("{}", "starter", null, null).costOrFree().isFree());
        }

        @Test
        void aChildMayRetuneTheWalletsAndKeepTheItems() throws Exception {
            ShopEntryAsset base = entry("""
                    { "Cost": { "Currencies": { "Bounty_Token": 100 },
                                "Items": [ { "Item": "Ore_Iron", "Count": 16 } ] } }
                    """, "base", null, null);
            ShopEntryAsset child = entry("""
                    { "Cost": { "Currencies": { "Bounty_Token": 250 } } }
                    """, "child", "base", base);

            assertEquals(250L, child.costOrFree().currencyAmounts().get("bounty_token"));
            assertEquals(1, child.costOrFree().itemCosts().size(),
                    "the item half of an inherited price survives a currency-only retune");
            assertEquals(16, child.costOrFree().itemCosts().get(0).countOrOne());
        }

        @Test
        void anUnknownCombineIsVisibleToAnAudit() throws Exception {
            ShopEntryAsset offer = entry("""
                    { "Cost": { "Currencies": { "Bounty_Token": 1 }, "Combine": "Either" } }
                    """, "odd", null, null);
            assertTrue(offer.costOrFree().hasUnknownCombine());
            assertFalse(offer.costOrFree().combinesAny(), "an unreadable word must not become the Any route");
        }
    }

    // ==================== the days an offer is on sale ====================

    @Nested
    class OfferDates {

        private static long at(String instant) {
            return Instant.parse(instant).toEpochMilli();
        }

        @Test
        void aWindowCrossingTheNewYearHoldsBothOfItsDaysInUtc() throws Exception {
            ShopEntryAsset offer = entry("""
                    { "Dates": { "Start": "11-20", "End": "01-06" } }
                    """, "wreath", null, null);

            assertFalse(offer.inDates(at("2026-10-15T12:00:00Z")), "October is outside the window");
            assertFalse(offer.inDates(at("2026-11-19T23:59:59Z")));
            assertTrue(offer.inDates(at("2026-11-20T00:00:00Z")), "the Start day is in");
            assertTrue(offer.inDates(at("2026-12-25T12:00:00Z")));
            assertTrue(offer.inDates(at("2027-01-06T23:59:59Z")), "the End day is in, across the new year");
            assertFalse(offer.inDates(at("2027-01-07T00:00:00Z")));
            assertTrue(entry("{}", "plushie", null, null).inDates(at("2026-07-01T00:00:00Z")),
                    "no Dates means on sale all year");
        }

        @Test
        void aChildInheritsTheGroupWholeAndAWrittenGroupReplacesIt() throws Exception {
            ShopEntryAsset base = entry("""
                    { "Dates": { "Start": "11-20", "End": "01-06" } }
                    """, "base", null, null);
            ShopEntryAsset kept = entry("{}", "kept", "base", base);
            ShopEntryAsset halfWritten = entry("""
                    { "Dates": { "End": "01-10" } }
                    """, "half", "base", base);
            ShopEntryAsset cleared = entry("""
                    { "Dates": {} }
                    """, "cleared", "base", base);

            assertEquals("11-20", kept.getDates().getStart());
            assertFalse(kept.inDates(at("2026-10-15T12:00:00Z")), "an unwritten group carries the base's window");
            assertNull(halfWritten.getDates().getStart(), "a written group is replaced whole, never merged by day");
            assertFalse(halfWritten.inDates(at("2027-01-08T12:00:00Z")), "a window missing a day hides");
            assertTrue(cleared.inDates(at("2026-10-15T12:00:00Z")), "an empty group clears the inherited window");
        }

        @Test
        void anUnreadableDayHidesTheOfferAndIsReportedOnce() throws Exception {
            ShopEntryAsset offer = entry("""
                    { "Dates": { "Start": "02-30", "End": "03-10" } }
                    """, "odd", null, null);
            List<Finding> findings = new ArrayList<>();
            ShopValidator.checkDates(findings, offer, "odd");
            ShopValidator.checkDates(findings, entry("""
                    { "Dates": { "Start": "11-20", "End": "01-06" } }
                    """, "fine", null, null), "fine");

            assertFalse(offer.inDates(at("2026-03-01T12:00:00Z")), "a broken window hides rather than sells");
            assertEquals(1, findings.size(), "only the unreadable window is reported: " + findings);
            assertEquals("DATES_UNREADABLE", findings.get(0).code());
        }
    }

    // ==================== the schedule ====================

    @Nested
    class Schedule {

        @Test
        void aCalendarCadenceAndASpanCadenceAreTwoDistinctLeaves() throws Exception {
            RotationAsset calendar = board("""
                    { "Rotation": { "Period": "Daily" } }
                    """, "daily", null, null).getRotation();
            assertNotNull(calendar);
            assertTrue(calendar.isCalendar());
            assertNull(calendar.getEvery());

            RotationAsset span = board("""
                    { "Rotation": { "Every": { "Hours": 2 } } }
                    """, "bihourly", null, null).getRotation();
            assertNotNull(span);
            assertNull(span.getPeriod());
            assertNotNull(span.getEvery());
            assertEquals(2L * 60L * 60L * 1000L, span.getEvery().totalMs());
        }

        @Test
        void authoringBothCadencesIsVisibleRatherThanSilentlyResolved() throws Exception {
            RotationAsset both = board("""
                    { "Rotation": { "Period": "Daily", "Every": { "Hours": 2 } } }
                    """, "confused", null, null).getRotation();
            assertNotNull(both);
            assertTrue(both.hasBothCadences());
        }

        @Test
        void aChildMayMoveTheRolloverTimeAndKeepTheCadence() throws Exception {
            BoardAsset base = board("""
                    { "Rotation": { "Period": "Weekly", "Weekday": "Monday" } }
                    """, "weekly", null, null);
            BoardAsset child = board("""
                    { "Rotation": { "OffsetMinutes": 240 } }
                    """, "weekly_late", "weekly", base);

            RotationAsset rotation = child.getRotation();
            assertNotNull(rotation);
            assertEquals(240, rotation.offsetMinutes());
            assertTrue(rotation.isWeekly(), "the inherited cadence survives an offset-only retune");
        }
    }

    // ==================== slots ====================

    @Nested
    class Slots {

        @Test
        void aBoardSlotCarriesItsBandCountAndOptionality() throws Exception {
            BoardAsset daily = board("""
                    { "Slots": [ { "Difficulty": "Training", "Count": 2 },
                                 { "Difficulty": "Hard", "Optional": true } ] }
                    """, "daily", null, null);

            assertEquals(2, daily.slotsOrEmpty().length);
            assertEquals("training", daily.slotsOrEmpty()[0].label());
            assertEquals(2, daily.slotsOrEmpty()[0].countOrOne());
            assertFalse(daily.slotsOrEmpty()[0].isOptional());
            assertEquals("hard", daily.slotsOrEmpty()[1].label());
            assertEquals(1, daily.slotsOrEmpty()[1].countOrOne(), "an unauthored Count yields one");
            assertTrue(daily.slotsOrEmpty()[1].isOptional());
        }

        @Test
        void aSlotsRequiresDecodesAndReachesTheEngineViewInSlotOrder() throws Exception {
            BoardAsset daily = board("""
                    { "Slots": [ { "Difficulty": "Night" },
                                 { "Difficulty": "Night", "Optional": true,
                                   "Requires": { "Factors": [ { "Factor": "test:favor", "Param": "Jack/Friendly", "Min": 1 } ] } },
                                 { "Difficulty": "Skill", "Optional": true } ] }
                    """, "daily", null, null);

            assertNull(daily.slotsOrEmpty()[0].getRequires(), "unauthored asks for nothing");
            GateSpec favor = daily.slotsOrEmpty()[1].getRequires();
            assertNotNull(favor);
            assertEquals("test:favor", favor.factorsOrEmpty()[0].getFactor());
            assertEquals("Jack/Friendly", favor.factorsOrEmpty()[0].getParam());

            BoardAssetSpec spec = BoardAssetSpec.of(daily);
            assertNull(spec.slotRequires(0));
            assertSame(favor, spec.slotRequires(1), "the gate travels at its slot's position in slots()");
            assertNull(spec.slotRequires(2));
            assertNull(spec.slotRequires(-1));
            assertNull(spec.slotRequires(9));
        }

        @Test
        void aSlotsRequiresIsDocumentedForTheEditor() {
            Schema requires = BoardSlotAsset.CODEC.toSchema(new SchemaContext()).getProperties().get("Requires");
            assertNotNull(requires, "the slot declares its Requires leaf");
            assertNotNull(requires.getMarkdownDescription(), "and says what it does");
        }

        @Test
        void aShelfSlotSpellsItsLabelTierAndReadsThroughTheSameHandle() throws Exception {
            ShopPoolAsset shelf = pool("""
                    { "Slots": [ { "Tier": "Master" } ] }
                    """, "xpexchange");
            assertEquals("master", shelf.slotsOrEmpty()[0].label());
        }
    }

    // ==================== the wallet ====================

    @Nested
    class Wallet {

        @Test
        void anItemBackedWalletTakesItsIconFromTheBackingItem() throws Exception {
            CurrencyAsset essence = currency("""
                    { "Backing": { "Item": "Ingredient_Life_Essence" }, "Color": "#a7e0a7" }
                    """, "Life_Essence", null, null);

            assertTrue(essence.isItemBacked());
            assertEquals("Ingredient_Life_Essence", essence.backingItemId());
            assertEquals("Ingredient_Life_Essence", essence.effectiveIconItemId());
        }

        @Test
        void aCounterBackedWalletKeepsItsOwnIcon() throws Exception {
            CurrencyAsset token = currency("""
                    { "Icon": "Ingredient_Bar_Gold", "Color": "#ffcc44", "Cap": 0 }
                    """, "Bounty_Token", null, null);

            assertFalse(token.isItemBacked());
            assertNull(token.backingItemId());
            assertEquals("Ingredient_Bar_Gold", effectiveIcon(token));
            assertEquals(0L, token.cap(), "0 is uncapped");
        }

        @Test
        void theEconomyKnobsAreIndependentNullableGroups() throws Exception {
            CurrencyAsset plain = currency("{}", "plain", null, null);
            assertEquals(0.0, plain.lossOnDeath());
            assertEquals(0.0, plain.decayPerDay());

            CurrencyAsset harsh = currency("""
                    { "OnDeath": { "LossPercent": 0.25 } }
                    """, "harsh", null, null);
            assertEquals(0.25, harsh.lossOnDeath());
            assertEquals(0.0, harsh.decayPerDay(), "authoring one knob must not imply the other");
        }

        @Test
        void aShareOutsideItsRangeIsClampedRatherThanTrusted() throws Exception {
            CurrencyAsset overshoot = currency("""
                    { "OnDeath": { "LossPercent": 10 }, "Decay": { "PerDayPercent": -1 } }
                    """, "overshoot", null, null);
            assertEquals(1.0, overshoot.lossOnDeath());
            assertEquals(0.0, overshoot.decayPerDay());
        }

        private String effectiveIcon(CurrencyAsset asset) {
            return asset.effectiveIconItemId();
        }
    }

    // ==================== the contract ====================

    @Nested
    class Contract {

        @Test
        void aChildRetuningOneStepKeepsItsSiblings() throws Exception {
            BountyAsset base = bounty("""
                    { "Abstract": true,
                      "Objectives": { "main": { "Kind": "KILL_ENTITY", "Amount": 1, "MatchMode": "CONTAINS" },
                                      "report": { "Kind": "TURN_IN", "Amount": 1, "Order": 2 } } }
                    """, "Bounty_Kill", null, null);

            BountyAsset child = bounty("""
                    { "Objectives": { "main": { "Target": "Trork", "Amount": 8 } } }
                    """, "Bounty_Hunt_Trork", "bounty_kill", base);

            assertFalse(child.isAbstract(), "Abstract must never carry down to a child");
            assertEquals(2, child.objectivesOrEmpty().size(), "the step the child never mentioned survives");
            assertEquals("Trork", child.objectivesOrEmpty().get("main").getTarget());
            assertEquals(8L, child.objectivesOrEmpty().get("main").getAmount());
            assertEquals("KILL_ENTITY", child.objectivesOrEmpty().get("main").getKind(),
                    "a sibling leaf of the very step the child touched survives");
        }

        @Test
        void boardMembershipIsStructuredAndMayNameSeveralBoards() throws Exception {
            BountyAsset contract = bounty("""
                    { "Boards": [ { "Board": "Daily", "Difficulty": "Hard", "Weight": 1 },
                                  { "Board": "Weekly", "Difficulty": "Normal", "Weight": 3 } ] }
                    """, "Bounty_Hunt_Trork", null, null);

            assertEquals(2, contract.boardMemberships().size());
            assertEquals("hard", contract.membershipOn("daily").getDifficulty());
            assertEquals(3.0, contract.membershipOn("WEEKLY").weightOrOne(),
                    "board ids match however they are capitalized");
            assertNull(contract.membershipOn("bihourly"));
        }

        @Test
        void theTypeStampsThePolicySoNoFileCanGetItWrong() throws Exception {
            BountyAsset contract = bounty("""
                    { "Boards": [ { "Board": "Daily", "Difficulty": "Hard" } ],
                      "Objectives": { "main": { "Kind": "KILL_ENTITY", "Target": "Trork", "Amount": 8 } } }
                    """, "Bounty_Hunt_Trork", null, null);

            QuestDefinition folded = contract.toDefinition(null);

            assertNotNull(folded.quest().turnInAt(),
                    "a contract is collected AT its board, so a finished one parks there rather"
                            + " than settling in the field");
            assertTrue(folded.quest().visibility().hidden(),
                    "a contract is read at its board, never listed as an open quest");
            assertNotNull(folded.quest().repeat(), "a contract always comes round again");
            assertEquals(0L, folded.quest().repeat().cooldownMs(),
                    "nothing on the contract holds it back: whatever posts it decides");
            assertEquals(QuestTurnInSite.ACCEPT_SITE, folded.turnInAt(),
                    "a contract is collected wherever it was taken from");
            assertFalse(folded.quest().occupiesLog(),
                    "and it is carried BESIDE the quest log rather than inside it, so somebody"
                            + " working several contracts still has their whole log and is never"
                            + " refused the next one for a log they are not filling");
            assertFalse(folded.quest().autoAccept());
        }

        /**
         * A contract reads the quest schema's own Flow group rather than a switch of its own: AutoTrack,
         * Sequential and HideLockedSteps fold as a quest's do, unauthored meaning off, and a child keeps
         * the leaves its base wrote. AutoAccept stays off whatever the file says, since a contract is only
         * ever taken at a board.
         */
        @Test
        void aContractReadsTheQuestSchemasFlowGroup() throws Exception {
            Quest plain = bounty("{}", "plain", null, null).toDefinition(null).quest();
            assertFalse(plain.autoTrack(), "unauthored, a contract is not pinned");
            assertFalse(plain.sequential());
            assertFalse(plain.hideLockedSteps());

            BountyAsset base = bounty("""
                    { "Abstract": true,
                      "Flow": { "AutoTrack": true, "AutoAccept": true, "Sequential": true, "HideLockedSteps": true } }
                    """, "Contract_Base", null, null);
            BountyAsset child = bounty("""
                    { "Flow": { "Sequential": false } }
                    """, "Contract_Child", "contract_base", base);
            Quest folded = child.toDefinition(null).quest();

            assertTrue(folded.autoTrack(), "the child keeps the AutoTrack its base wrote");
            assertTrue(folded.hideLockedSteps());
            assertFalse(folded.sequential(), "and its own Sequential wins over the base's");
            assertFalse(folded.autoAccept(), "a contract is never taken on its own, whatever Flow says");
        }

        /** The engine pins a contract authored with AutoTrack when it is taken, and leaves one without it alone. */
        @Test
        void aContractAuthoredWithAutoTrackIsPinnedOnAccept() throws Exception {
            Quest tracked = bounty("""
                    { "Flow": { "AutoTrack": true },
                      "Objectives": { "main": { "Kind": "KILL_ENTITY", "Target": "Trork", "Amount": 8 } } }
                    """, "Contract_Tracked", null, null).toDefinition(null).quest();
            Quest untracked = bounty("""
                    { "Objectives": { "main": { "Kind": "KILL_ENTITY", "Target": "Trork", "Amount": 8 } } }
                    """, "Contract_Untracked", null, null).toDefinition(null).quest();
            QuestEngine engine = QuestEngine.builder()
                    .store(new InMemoryQuestProgressStore())
                    .clock(() -> 1_000_000L)
                    .nativeEvents(false)
                    .warn(message -> { })
                    .build();
            engine.setQuests(List.of(tracked, untracked));
            Subject player = Subject.of(UUID.randomUUID(), "tester");

            assertTrue(engine.accept(player, tracked, "test_board"));
            assertTrue(engine.accept(player, untracked, "test_board"));

            assertEquals(List.of("contract_tracked"), engine.tracked(player),
                    "only the contract that asked is on the tracker");
        }

        @Test
        void anUnauthoredRequiresFoldsToTheOpenGateRatherThanNull() throws Exception {
            assertEquals(GateSpec.OPEN, bounty("{}", "open", null, null).toDefinition(null).requires());
        }

        @Test
        void thePayRidesTheSharedRewardsGroupAndClaimParksAtTheBoard() throws Exception {
            BountyAsset contract = bounty("""
                    { "Objectives": { "main": { "Kind": "KILL_ENTITY", "Target": "Trork", "Amount": 8 } },
                      "Rewards": { "Claim": [ { "Kind": "Currency",
                                                "Params": { "Currency": "bounty_token", "Amount": "300" } } ] } }
                    """, "Bounty_Hunt_Trork", null, null);

            QuestDefinition folded = contract.toDefinition(null);

            assertEquals(1, folded.quest().claimRewards().size(),
                    "Claim is the bucket a contract's pay belongs in");
            assertTrue(folded.quest().autoRewards().isEmpty());
            assertTrue(folded.quest().requiresClaim(),
                    "a Claim payout is what makes the finished contract park at its board");
        }

        @Test
        void anAutoRewardLandsInTheFieldByTheAuthorsOwnChoice() throws Exception {
            BountyAsset contract = bounty("""
                    { "Objectives": { "main": { "Kind": "KILL_ENTITY", "Target": "Trork", "Amount": 8 } },
                      "Rewards": { "Auto": [ { "Kind": "Currency",
                                               "Params": { "Currency": "bounty_token", "Amount": "10" } } ],
                                   "Claim": [ { "Kind": "Currency",
                                                "Params": { "Currency": "bounty_token", "Amount": "300" } } ] } }
                    """, "Bounty_Hunt_Trork", null, null);

            QuestDefinition folded = contract.toDefinition(null);

            assertEquals(1, folded.quest().autoRewards().size(),
                    "Auto is the deliberate on-the-spot bucket, exactly as it is on a quest");
            assertEquals(1, folded.quest().claimRewards().size());
        }

        @Test
        void aContractsListingCarriesNoVisibilityLeaves() throws Exception {
            BountyAsset contract = bounty("""
                    { "Listing": { "Category": "bounty", "Hidden": false,
                                   "RequirePrerequisites": true } }
                    """, "Bounty_Hunt_Trork", null, null);

            assertFalse(contract.getListing().isHidden(),
                    "Hidden is not a leaf of a contract's Listing, so an authored value never"
                            + " decodes into anything");
            assertFalse(contract.getListing().isRequirePrerequisites(),
                    "nor is RequirePrerequisites: a contract's visibility is the TYPE's policy");
            assertTrue(contract.toDefinition(null).quest().visibility().hidden(),
                    "and the stamped policy stands whatever the file wrote");
        }

        @Test
        void theRequiresBlockIsTheSharedGateModel() throws Exception {
            BountyAsset contract = bounty("""
                    { "Requires": { "Factors": [ { "Factor": "bounty_veteran", "Min": 90 } ],
                                    "Quests": ["intro_bounty"] } }
                    """, "elite", null, null);

            GateSpec requires = contract.getRequires();
            assertNotNull(requires);
            assertEquals(1, requires.factorsOrEmpty().length);
            assertEquals("bounty_veteran", requires.factorsOrEmpty()[0].getFactor());
            assertEquals(1, requires.questsOrEmpty().length);
        }
    }

    // ==================== the board ====================

    @Nested
    class Board {

        @Test
        void perBandGatesAreOrdinaryRequiresBlocksKeyedByBand() throws Exception {
            BoardAsset daily = board("""
                    { "AcceptRequires": {
                        "Normal": { "Factors": [ { "Factor": "hytale:stat", "Param": "MMO_CombatLevel",
                                                   "Min": 25 } ] },
                        "Hard":   { "Factors": [ { "Factor": "hytale:stat", "Param": "MMO_CombatLevel",
                                                   "Min": 60 } ] } } }
                    """, "Daily", null, null);

            assertEquals(2, daily.acceptRequires().size());
            assertNotNull(daily.acceptRequiresFor("hard"));
            assertNotNull(daily.acceptRequiresFor("HARD"), "a band matches however it is capitalized");
            assertNull(daily.acceptRequiresFor("training"), "a band nobody gated is open to everybody");
            assertEquals(60.0, daily.acceptRequiresFor("Hard").factorsOrEmpty()[0].getMin());
        }

        @Test
        void aChildBoardMayRaiseOneBandAndKeepTheRest() throws Exception {
            BoardAsset base = board("""
                    { "AcceptRequires": {
                        "Normal": { "Factors": [ { "Factor": "hytale:stat", "Param": "MMO_CombatLevel",
                                                   "Min": 25 } ] },
                        "Hard":   { "Factors": [ { "Factor": "hytale:stat", "Param": "MMO_CombatLevel",
                                                   "Min": 60 } ] } } }
                    """, "Daily", null, null);

            BoardAsset strict = board("""
                    { "AcceptRequires": {
                        "Hard": { "Factors": [ { "Factor": "hytale:stat", "Param": "MMO_CombatLevel",
                                                 "Min": 80 } ] } } }
                    """, "Daily_Hardcore", "daily", base);

            assertEquals(80.0, strict.acceptRequiresFor("hard").factorsOrEmpty()[0].getMin());
            assertNotNull(strict.acceptRequiresFor("normal"),
                    "the band the child never mentioned survives: the map merges per band");
            assertEquals(25.0, strict.acceptRequiresFor("normal").factorsOrEmpty()[0].getMin());
        }

        @Test
        void aChildBoardMayRenameOneBandAndKeepTheRest() throws Exception {
            BoardAsset base = board("""
                    { "Grades": { "Skirmish": { "TitleKey": "board.grade.skirmish" },
                                  "Hard":     { "TitleKey": "board.grade.hard" } } }
                    """, "Daily", null, null);

            BoardAsset hardcore = board("""
                    { "Grades": { "Hard": { "TitleKey": "board.grade.hard.hardcore" } } }
                    """, "Daily_Hardcore", "daily", base);

            assertNotNull(hardcore.gradeText("hard"));
            assertEquals("board.grade.hard.hardcore", hardcore.gradeText("hard").getTitleKey());
            assertNotNull(hardcore.gradeText("skirmish"),
                    "the band the child never mentioned survives: the map merges per band");
            assertEquals("board.grade.skirmish", hardcore.gradeText("skirmish").getTitleKey());
        }

        @Test
        void theShippedGradeShapeDecodesUnchangedAndCarriesNoColour() throws Exception {
            // The two shipped Grades blocks, verbatim: the bounty pack's Daily and Hallow's Eve's Daily.
            BoardAsset daily = board("""
                    { "Grades": { "Seasonal": { "TitleKey": "board.grade.seasonal" } } }
                    """, "Daily", null, null);
            BoardAsset hallows = board("""
                    { "Grades": {
                        "Hallows_Eve_Night": { "TitleKey": "board.hallows_eve_daily.grade.night" },
                        "Hallows_Eve_Day": { "TitleKey": "board.hallows_eve_daily.grade.day" } } }
                    """, "Hallows_Eve_Daily", null, null);

            assertEquals("board.grade.seasonal", daily.gradeText("seasonal").getTitleKey());
            assertEquals("board.hallows_eve_daily.grade.night",
                    hallows.gradeText("HALLOWS_EVE_NIGHT").getTitleKey());
            assertEquals("board.hallows_eve_daily.grade.day", hallows.gradeText("hallows_eve_day").key(),
                    "key() is the TitleKey a band is called by");
            assertNull(daily.gradeColor("seasonal"), "an unauthored Color is no colour");
            assertNull(BoardAssetSpec.of(daily).gradeColor("seasonal"), "so every surface keeps its own");
            assertNull(BoardAssetSpec.of(hallows).gradeColor("hallows_eve_night"));
        }

        @Test
        void aGradesColourReachesTheEngineViewClampedForARow() throws Exception {
            BoardAsset harvest = board("""
                    { "Grades": {
                        "Harvest_Feast_Skill": { "TitleKey": "board.grade.seasonal", "Color": "#C08A3A" },
                        "Harvest_Feast_Dusk": { "Color": "#1f2a3a" },
                        "Harvest_Feast_Odd": { "Color": "orange" } } }
                    """, "Harvest_Feast_Daily", null, null);
            BoardSpec spec = BoardAssetSpec.of(harvest);

            assertEquals("#C08A3A", harvest.gradeColor("harvest_feast_skill"), "the asset keeps what was written");
            assertEquals("#c08a3a", spec.gradeColor("HARVEST_FEAST_SKILL"),
                    "a colour that reads at 3:1 on a row is kept, the band matched in any case");
            assertEquals(ZigTokens.ACCENT, spec.gradeColor("harvest_feast_dusk"),
                    "one too dark against a row is replaced by the shared accent, as every authored accent is");
            assertEquals(ZigTokens.ACCENT, spec.gradeColor("harvest_feast_odd"),
                    "a colour that is not #rrggbb paints in the shared accent too");
            assertNull(spec.gradeColor("hard"), "a band the board gives no colour has none");
        }

        @Test
        void aChildBoardMayRecolourOneBandAndKeepItsName() throws Exception {
            BoardAsset base = board("""
                    { "Grades": { "Hard": { "TitleKey": "board.grade.hard" } } }
                    """, "Daily", null, null);

            BoardAsset tinted = board("""
                    { "Grades": { "Hard": { "Color": "#ffaa4a" } } }
                    """, "Daily_Tinted", "daily", base);

            assertEquals("board.grade.hard", tinted.gradeText("hard").getTitleKey(),
                    "the name the child did not restate is kept: the entry merges leaf by leaf");
            assertEquals("#ffaa4a", tinted.gradeColor("hard"));
        }

        @Test
        void aGradeOffersEveryTextLeafAndADocumentedColour() {
            Map<String, Schema> leaves = BoardGradeSpec.CODEC.toSchema(new SchemaContext()).getProperties();
            assertNotNull(leaves.get("TitleKey"), "a grade still offers the shared text leaves");
            assertNotNull(leaves.get("DisplayName"));
            assertNotNull(leaves.get("Color"), "and its colour");
            assertNotNull(leaves.get("Color").getMarkdownDescription(), "which says what it does");
        }

        @Test
        void theHeaderWalletsAreLowerCasedAndKeepTheirAuthoredOrder() throws Exception {
            BoardAsset daily = board("""
                    { "Currencies": ["Bounty_Token", "Life_Essence"] }
                    """, "Daily", null, null);
            assertEquals(java.util.List.of("bounty_token", "life_essence"), daily.currencyIds());
        }
    }

    @Nested
    class Storefront {

        @Test
        void includesNameOtherStorefrontsLowerCasedOnceEachInAuthoredOrder() throws Exception {
            StorefrontAsset host = shop("""
                    { "Includes": [ "Test_Festival_Stall", " ", "Test_Extras", "test_festival_stall" ] }
                    """, "Test_Host");
            assertEquals(List.of("test_festival_stall", "test_extras"), host.includeIds());
            assertEquals(List.of(), shop("{}", "Test_Plain").includeIds(), "unauthored includes nothing");
        }

        @Test
        void aChildStorefrontsIncludesReplaceTheParentsWhole() throws Exception {
            StorefrontAsset base = shop("{ \"Includes\": [ \"Test_Festival_Stall\" ] }", "Test_Host", null, null);
            StorefrontAsset child = shop("{ \"Includes\": [ \"Test_Other_Stall\" ] }", "Test_Host_Child",
                    "test_host", base);
            StorefrontAsset quiet = shop("{ \"Order\": 5 }", "Test_Host_Quiet", "test_host", base);

            assertEquals(List.of("test_other_stall"), child.includeIds(), "Includes is one leaf, like Currencies");
            assertEquals(List.of("test_festival_stall"), quiet.includeIds(), "a child that leaves it out inherits it");
        }

        @Test
        void includesIsADocumentedArrayTheEditorCanFill() {
            Schema includes = StorefrontAsset.CODEC.toSchema(new SchemaContext()).getProperties().get("Includes");
            assertNotNull(includes, "the storefront declares its Includes leaf");
            assertNotNull(includes.getMarkdownDescription(), "and says what it does");
            assertNotNull(((ArraySchema) includes).getItems(), "an array declares what it holds");
        }

        @Test
        void lockedRowsReadTheirDefaultsAndInheritLeafByLeaf() throws Exception {
            StorefrontAsset plain = shop("{}", "Test_Plain");
            assertTrue(plain.lockedRowsOrDefault().show(), "unauthored lists the locked rows");
            assertTrue(plain.lockedRowsOrDefault().startOpen(), "under a head that starts open");
            assertEquals(StorefrontAsset.LockedRows.DEFAULT_PREVIEW, plain.lockedRowsOrDefault().preview());

            StorefrontAsset base = shop("{ \"LockedRows\": { \"StartOpen\": false, \"Preview\": 0 } }", "Test_Host",
                    null, null);
            StorefrontAsset child = shop("{ \"LockedRows\": { \"Show\": false } }", "Test_Host_Child", "test_host",
                    base);
            assertFalse(base.lockedRowsOrDefault().startOpen());
            assertEquals(0, base.lockedRowsOrDefault().preview(), "0 shows every group");
            assertFalse(child.lockedRowsOrDefault().show(), "the child's own leaf");
            assertFalse(child.lockedRowsOrDefault().startOpen(), "and the parent's other leaves, kept");
            assertEquals(0, child.lockedRowsOrDefault().preview());
            assertEquals(0, shop("{ \"LockedRows\": { \"Preview\": -3 } }", "Test_Neg").lockedRowsOrDefault()
                    .preview(), "a negative preview reads as every group");

            Schema rows = StorefrontAsset.CODEC.toSchema(new SchemaContext()).getProperties().get("LockedRows");
            assertNotNull(rows, "the storefront declares its LockedRows group");
            assertNotNull(rows.getMarkdownDescription(), "and says what it does");
        }
    }
}
