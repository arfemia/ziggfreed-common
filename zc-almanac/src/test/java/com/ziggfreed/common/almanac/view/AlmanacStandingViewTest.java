package com.ziggfreed.common.almanac.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.almanac.AlmanacCalendar;
import com.ziggfreed.common.almanac.AlmanacCalendar.SeasonState;
import com.ziggfreed.common.almanac.AlmanacFixtures;
import com.ziggfreed.common.almanac.AlmanacRecords;
import com.ziggfreed.common.almanac.asset.AlmanacEntryAsset;
import com.ziggfreed.common.almanac.page.AlmanacDestinations;
import com.ziggfreed.common.almanac.view.AlmanacView.ActionsSection;
import com.ziggfreed.common.almanac.view.AlmanacView.Choice;
import com.ziggfreed.common.almanac.view.AlmanacView.Readers;
import com.ziggfreed.common.almanac.view.AlmanacView.RecordSection;
import com.ziggfreed.common.almanac.view.AlmanacView.RollSection;
import com.ziggfreed.common.almanac.view.AlmanacView.Season;
import com.ziggfreed.common.almanac.view.AlmanacView.Section;
import com.ziggfreed.common.almanac.view.AlmanacView.Standing;
import com.ziggfreed.common.counter.CounterMap;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.ui.route.Destinations;

/**
 * The listing rule with standing pages, as pure logic: the seasons list as before, a standing page is listed after them
 * whatever the calendar says, an off or gated page is not listed, the page the Almanac opens on, and what a standing
 * page's body draws (no season-only part; a roll under the first title held; a record's buttons a row of their own).
 */
class AlmanacStandingViewTest {

    private static final UUID ALICE = new UUID(0, 1);
    private static final UUID BOB = new UUID(0, 2);
    private static final UUID CARA = new UUID(0, 3);

    /** Every gate shut but a null one. */
    private static final Predicate<GateSpec> SHUT = gate -> gate == null;

    @BeforeEach
    void destinations() {
        AlmanacDestinations.register();
    }

    @AfterEach
    void clear() {
        Destinations.clearForTests();
    }

    private static Map<String, AlmanacEntryAsset> pages() throws Exception {
        return Map.of(
                "spring", AlmanacFixtures.page("{ \"Order\": 10 }", "Spring"),
                "autumn", AlmanacFixtures.page("{ \"Order\": 20, \"Enabled\": false }", "Autumn"),
                "hall", AlmanacFixtures.page("{ \"Standing\": true, \"Order\": 20 }", "Hall"),
                "archive", AlmanacFixtures.page("{ \"Standing\": true, \"Order\": 10 }", "Archive"),
                "attic", AlmanacFixtures.page("{ \"Standing\": true, \"Enabled\": false }", "Attic"),
                "vault", AlmanacFixtures.page("{ \"Standing\": true, \"Requires\": { \"Permission\": \"test.vault\" } }",
                        "Vault"));
    }

    @Test
    void seasonsListAsBeforeAndAStandingPageIsNeverOne() throws Exception {
        AlmanacCalendar calendar = id -> SeasonState.BETWEEN;

        assertEquals(List.of("spring"), AlmanacView.seasons(pages(), calendar).stream().map(Season::eventId).toList(),
                "a standing page is no season even where the calendar answers for its id, and a page switched off "
                        + "is not listed");
    }

    @Test
    void standingPagesAreListedByOrderWhateverTheCalendarSays() throws Exception {
        assertEquals(List.of("archive", "hall", "vault"),
                AlmanacView.standing(pages()).stream().map(Standing::pageId).toList(),
                "by Order, then id; a page switched off is not listed; nobody is asked a gate");
        assertEquals(List.of("archive", "hall"),
                AlmanacView.standing(pages(), SHUT).stream().map(Standing::pageId).toList(),
                "a page whose Requires shuts the player out is not listed for them");
    }

    @Test
    void theAlmanacOpensOnTheStandingPageAskedForElseASeasonElseTheFirstStandingPage() throws Exception {
        Season spring = new Season("spring", null, null, null, false, 0);
        Season fair = new Season("fair", null, null, null, true, 2026);
        Standing hall = new Standing("hall", null, null, null);
        Standing archive = new Standing("archive", null, null, null);

        assertSame(hall, AlmanacView.choose(List.of(spring, fair), List.of(archive, hall), "Hall").standing(),
                "a standing page asked for, in any case");
        assertSame(spring, AlmanacView.choose(List.of(spring, fair), List.of(hall), "spring").season());
        assertSame(fair, AlmanacView.choose(List.of(spring, fair), List.of(hall), null).season(),
                "else the season on now");
        assertSame(fair, AlmanacView.choose(List.of(spring, fair), List.of(hall), "gone").season(),
                "an unknown ask falls back the same way");
        assertSame(archive, AlmanacView.choose(List.of(), List.of(archive, hall), null).standing(),
                "with no season listed, the first standing page");
        assertSame(Choice.NONE, AlmanacView.choose(List.of(), List.of(), "hall"));
        assertNull(Choice.NONE.pageId());
    }

    @Test
    void aStandingPageDrawsNoSeasonOnlyPart() throws Exception {
        AlmanacEntryAsset page = AlmanacFixtures.page("""
                { "Standing": true,
                  "Sections": [ { "Tallies": {} }, { "Keepsakes": {} }, { "Achievements": {} }, { "Links": {} } ] }
                """, "Hall");

        List<Section> sections = sections("hall", page, readers(null, Map.of(), null));
        assertEquals(1, sections.size(), "only the links: " + sections);
        assertInstanceOf(AlmanacView.LinksSection.class, sections.get(0));

        AlmanacEntryAsset bare = AlmanacFixtures.page("{ \"Standing\": true }", "Hall");
        assertEquals(List.of(new AlmanacView.LinksSection()), sections("hall", bare, readers(null, Map.of(), null)),
                "a standing page that writes no Sections draws its links alone");
    }

    @Test
    void aRollNamesEachHolderOnceUnderTheFirstTitleTheyHold() throws Exception {
        AlmanacEntryAsset page = AlmanacFixtures.page("""
                { "Standing": true, "Sections": [ { "Roll": { "Titles": [ "Title_High", "Title_Low", "Title_None" ] } } ] }
                """, "Hall");
        Map<String, List<UUID>> holders = Map.of("Title_High", List.of(CARA), "Title_Low", List.of(BOB, CARA, ALICE));

        List<Section> sections = sections("hall", page, readers(BOB, holders, null));
        RollSection roll = assertInstanceOf(RollSection.class, sections.get(0));
        assertEquals(List.of("Title_High", "Title_Low"), roll.groups().stream().map(AlmanacView.RollGroup::titleId)
                .toList(), "a title nobody holds shows no group");
        assertEquals(List.of(CARA), roll.groups().get(0).names().stream().map(AlmanacView.RollName::player).toList());
        assertEquals(List.of(ALICE, BOB), roll.groups().get(1).names().stream().map(AlmanacView.RollName::player)
                .toList(), "each holder once, under the highest, names in reading order");
        assertEquals(3, roll.count());
        assertEquals(BOB, roll.viewer(), "the player looking, whose row is marked");

        RollSection empty = assertInstanceOf(RollSection.class,
                sections("hall", page, readers(BOB, Map.of(), null)).get(0));
        assertTrue(empty.groups().isEmpty(), "a roll nobody is on still draws, saying it is empty");
    }

    @Test
    void aRecordDrawsWhatItsSourceAnswersAndItsButtonsAsARowUnderIt() throws Exception {
        AlmanacEntryAsset page = AlmanacFixtures.page("""
                { "Standing": true, "Sections": [ { "Record": { "Source": "Test_Source" } } ] }
                """, "Hall");
        AlmanacRecords.Record answer = new AlmanacRecords.Record(Message.raw("Yours"), null, null, List.of(), null,
                List.of(new AlmanacRecords.Action(Message.raw("Go"), AlmanacDestinations.ALMANAC)));

        List<Section> sections = sections("hall", page, readers(ALICE, Map.of(),
                (source, viewer) -> "Test_Source".equals(source) && "hall".equals(viewer.pageId()) ? answer : null));
        assertEquals(2, sections.size(), sections.toString());
        assertSame(answer, assertInstanceOf(RecordSection.class, sections.get(0)).record());
        assertEquals(1, assertInstanceOf(ActionsSection.class, sections.get(1)).buttons().size());

        assertTrue(sections("hall", page, readers(null, Map.of(), (source, viewer) -> answer)).isEmpty(),
                "with nobody looking, no record");
        assertTrue(sections("hall", page, readers(ALICE, Map.of(), (source, viewer) -> null)).isEmpty(),
                "a source answering nothing for them draws nothing");
    }

    @Test
    void aButtonShowsOnlyToAPlayerItsRequiresLetsThrough() throws Exception {
        AlmanacEntryAsset page = AlmanacFixtures.page("""
                { "Standing": true, "Sections": [ { "Actions": { "Buttons": [
                    { "Button": { "TextKey": "almanac.test.open", "Destination": "Almanac" } },
                    { "Button": { "TextKey": "almanac.test.staff", "Destination": "Almanac" },
                      "Requires": { "Permission": "test.staff" } } ] } } ] }
                """, "Hall");

        ActionsSection everyone = assertInstanceOf(ActionsSection.class,
                sections("hall", page, readers(ALICE, Map.of(), null)).get(0));
        assertEquals(1, everyone.buttons().size(), "the staff button is shut to this player");

        Readers staff = new Readers(ALICE, null, null, gate -> true, id -> List.of(), id -> id.toString(),
                id -> Message.raw(id.toString()), (source, viewer) -> null);
        assertEquals(2, assertInstanceOf(ActionsSection.class, sections("hall", page, staff).get(0)).buttons().size());
    }

    private static List<Section> sections(String pageId, AlmanacEntryAsset page, Readers readers) {
        return AlmanacView.sections(pageId, page, new CounterMap(), path -> false, id -> null, id -> null,
                AlmanacView.locksFor(null), readers);
    }

    /** Readers for {@code viewer} (null for nobody): every live gate shut, the holders and records given. */
    private static Readers readers(UUID viewer, Map<String, List<UUID>> holders,
            BiFunction<String, AlmanacRecords.Viewer, AlmanacRecords.Record> records) {
        Function<String, List<UUID>> held = id -> holders.getOrDefault(id, List.of());
        return new Readers(viewer, null, null, SHUT, held, id -> names().get(id), id -> Message.raw(names().get(id)),
                records == null ? (source, v) -> null : records);
    }

    private static Map<UUID, String> names() {
        return Map.of(ALICE, "Alice", BOB, "Bob", CARA, "Cara");
    }
}
