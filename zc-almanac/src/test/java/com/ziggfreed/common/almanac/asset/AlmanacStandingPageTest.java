package com.ziggfreed.common.almanac.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.bson.BsonDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.schema.SchemaContext;
import com.hypixel.hytale.codec.schema.config.Schema;
import com.ziggfreed.common.almanac.AlmanacBootstrap;
import com.ziggfreed.common.almanac.AlmanacFixtures;
import com.ziggfreed.common.almanac.page.AlmanacDestinations;
import com.ziggfreed.common.ui.route.Destinations;
import com.ziggfreed.common.validation.Finding;

/**
 * The page file's standing kind and the four record parts as the codec reads them (a structural gate): a standing page
 * with its switch and its gate, each part's group, what a standing page says about the parts only a season reads, and
 * the schema the Asset Editor is offered.
 */
class AlmanacStandingPageTest {

    /** A standing page writing every record part, its switch and its gate. */
    private static final String HALL = """
            { "Standing": true, "Enabled": false,
              "Requires": { "Permission": "test.hall" },
              "Text": { "TitleKey": "almanac.test.hall", "FlavorKey": "almanac.test.hall.line" },
              "Icon": "Test_Plaque", "Order": 5,
              "Sections": [
                { "Roll": { "Text": { "TitleKey": "almanac.test.roll" },
                            "Titles": [ "Test_Title_II", "Test_Title_I", "test_title_ii", " " ],
                            "CountKey": "almanac.test.roll.count",
                            "Empty": { "TitleKey": "almanac.test.roll.empty", "FlavorKey": "almanac.test.roll.none" } } },
                { "Record": { "Source": "Test_Source", "Text": { "TitleKey": "almanac.test.record" } } },
                { "Note": { "Text": { "TitleKey": "almanac.test.note", "FlavorKey": "almanac.test.note.line" },
                            "Bullets": [ { "TitleKey": "almanac.test.bullet", "FlavorKey": "almanac.test.bullet.line" },
                                         { "FlavorKey": "almanac.test.nameless" } ] } },
                { "Actions": { "Buttons": [
                    { "Button": { "TextKey": "almanac.test.go", "Destination": { "Type": "Almanac", "Event": "Other" } },
                      "Requires": { "Permission": "test.go" } },
                    { "Button": { "Destination": "Almanac" } } ] } } ] }
            """;

    @BeforeEach
    void destinationsAndParts() {
        AlmanacDestinations.register();
        AlmanacBootstrap.registerParts();
    }

    @AfterEach
    void clear() {
        Destinations.clearForTests();
    }

    @Test
    void aStandingPageReadsItsKindItsSwitchAndItsGate() throws Exception {
        AlmanacEntryAsset hall = AlmanacFixtures.page(HALL, "Test_Hall");

        assertTrue(hall.standing());
        assertFalse(hall.isEnabled(), "Enabled false is the owner's switch, off");
        assertNotNull(hall.requires());
        assertNotNull(hall.liveRequires(), "a permission is asked of each player, not decided at the fold");
        assertEquals(5, hall.orderOrLast());

        AlmanacEntryAsset season = AlmanacFixtures.page(AlmanacFixtures.SEASON_PAGE, "Test_Season");
        assertFalse(season.standing(), "a page is a season's unless it says otherwise");
        assertTrue(season.isEnabled(), "and switched on");
        assertNull(season.requires());
        assertNull(season.liveRequires());
    }

    @Test
    void eachRecordPartReadsItsOwnGroup() throws Exception {
        List<AlmanacSectionAsset> sections = AlmanacFixtures.page(HALL, "Test_Hall").sections();
        assertNotNull(sections);
        assertEquals(List.of(AlmanacSectionAsset.ROLL, AlmanacSectionAsset.RECORD, AlmanacSectionAsset.NOTE,
                AlmanacSectionAsset.ACTIONS), sections.stream().map(AlmanacSectionAsset::part).toList());

        AlmanacRollAsset roll = sections.get(0).roll();
        assertNotNull(roll);
        assertEquals(List.of("Test_Title_II", "Test_Title_I"), roll.titles(),
                "each title once, any case, in the order written, a blank left out");
        assertTrue(roll.repeatsATitle());
        assertEquals("almanac.test.roll", roll.titleKey());
        assertEquals("almanac.test.roll.count", roll.countKey());
        assertEquals("almanac.test.roll.empty", roll.emptyTitleKey());
        assertEquals("almanac.test.roll.none", roll.emptyFlavorKey());
        assertNull(sections.get(0).record(), "only the drawn part's group is handed out");

        AlmanacRecordAsset record = sections.get(1).record();
        assertNotNull(record);
        assertEquals("Test_Source", record.source());
        assertEquals("almanac.test.record", record.titleKey());

        AlmanacNoteAsset note = sections.get(2).note();
        assertNotNull(note);
        assertEquals(List.of(new AlmanacNoteAsset.Bullet("almanac.test.bullet", "almanac.test.bullet.line")),
                note.bullets(), "a bullet with no name is left out");

        AlmanacActionsAsset actions = sections.get(3).actions();
        assertNotNull(actions);
        assertEquals(1, actions.entries().size(), "a button with no words is left out");
        assertEquals(1, actions.buttonsLeftOut());
        AlmanacActionsAsset.Entry go = actions.entries().get(0);
        assertEquals("almanac.test.go", go.button().textKey());
        assertNotNull(go.liveRequires(), "its own Requires is asked of the player looking");
    }

    @Test
    void aStandingPageSaysWhatOnlyASeasonReads() throws Exception {
        AlmanacEntryAsset page = AlmanacFixtures.page("""
                { "Standing": true, "Keepsake": "Test_Keepsake",
                  "Stats": { "Ghouls": { "Kind": "KILL_ENTITY", "Target": "Test_Ghoul" } },
                  "Sections": [ { "Tallies": {} }, { "Keepsakes": {} }, { "Achievements": {} }, { "Links": {} } ] }
                """, "Test_Hall");

        List<String> codes = page.findings().stream().map(Finding::code).toList();
        assertEquals(5, codes.stream().filter(AlmanacEntryAsset.FINDING_SEASON_ONLY::equals).count(),
                "its Stats, its Keepsake and each of the three season-only parts: " + codes);
        assertFalse(codes.contains(AlmanacEntryAsset.FINDING_SECTION_REPEATED));

        AlmanacEntryAsset season = AlmanacFixtures.page("""
                { "Sections": [ { "Tallies": {} }, { "Keepsakes": {} }, { "Achievements": {} } ] }
                """, "Test_Season");
        assertFalse(season.findings().stream().map(Finding::code).toList()
                .contains(AlmanacEntryAsset.FINDING_SEASON_ONLY), "a season's page reads them all");
    }

    @Test
    void aRecordPartWithNothingToShowIsSaidOnce() throws Exception {
        AlmanacEntryAsset page = AlmanacFixtures.page("""
                { "Standing": true, "Sections": [ { "Roll": { "Titles": [] } }, { "Record": {} }, { "Note": {} },
                                                 { "Actions": { "Buttons": [] } } ] }
                """, "Test_Hall");

        assertEquals(List.of(AlmanacEntryAsset.FINDING_ROLL_EMPTY, AlmanacEntryAsset.FINDING_RECORD_NO_SOURCE,
                AlmanacEntryAsset.FINDING_NOTE_EMPTY, AlmanacEntryAsset.FINDING_ACTIONS_EMPTY),
                page.findings().stream().map(Finding::code).toList());
    }

    @Test
    void theEditorIsOfferedTheStandingKeysAndEveryPart() {
        BsonDocument page = Schema.CODEC.encode(AlmanacEntryAsset.CODEC.toSchema(new SchemaContext()), new ExtraInfo())
                .asDocument().getDocument("properties");
        for (String leaf : List.of("Standing", "Enabled", "Requires")) {
            assertTrue(page.containsKey(leaf), "the page names its " + leaf + " leaf: " + page.keySet());
        }
        assertFalse(page.getDocument("Standing").getBoolean("default").getValue(), "a page is a season's by default");
        assertTrue(page.getDocument("Enabled").getBoolean("default").getValue(), "and switched on");

        BsonDocument entry = Schema.CODEC.encode(AlmanacSectionAsset.CODEC.toSchema(new SchemaContext()),
                new ExtraInfo()).asDocument().getDocument("properties");
        for (String part : List.of(AlmanacSectionAsset.ROLL, AlmanacSectionAsset.RECORD, AlmanacSectionAsset.NOTE,
                AlmanacSectionAsset.ACTIONS)) {
            assertTrue(entry.containsKey(part), "a Sections entry offers " + part + ": " + entry.keySet());
        }
    }
}
