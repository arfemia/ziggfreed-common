package com.ziggfreed.common.almanac.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBinding;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.ziggfreed.common.almanac.AlmanacRecords;
import com.ziggfreed.common.almanac.asset.AlmanacNoteAsset;
import com.ziggfreed.common.almanac.page.AlmanacDestinations.Almanac;
import com.ziggfreed.common.almanac.view.AlmanacView.ActionsSection;
import com.ziggfreed.common.almanac.view.AlmanacView.Hero;
import com.ziggfreed.common.almanac.view.AlmanacView.MonthMarks;
import com.ziggfreed.common.almanac.view.AlmanacView.NoteSection;
import com.ziggfreed.common.almanac.view.AlmanacView.Record;
import com.ziggfreed.common.almanac.view.AlmanacView.RecordSection;
import com.ziggfreed.common.almanac.view.AlmanacView.RollGroup;
import com.ziggfreed.common.almanac.view.AlmanacView.RollName;
import com.ziggfreed.common.almanac.view.AlmanacView.RollSection;
import com.ziggfreed.common.almanac.view.AlmanacView.Section;
import com.ziggfreed.common.almanac.view.AlmanacView.Standing;
import com.ziggfreed.common.almanac.view.AlmanacView.StandingPage;
import com.ziggfreed.common.ui.kit.DetailBlock;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.Tick;

/**
 * The record parts' documents against the Java that paints them, beside {@code AlmanacPageDocumentTest}'s hold on the
 * season's six: each template is rooted at one group named after its file, declares every id its painter addresses
 * (the first id after a part's index; what follows is a kit template's, which the kit's own tests pin), sizes its text
 * on {@code Common/ZigType.ui} steps and names its colours as tokens; and a standing page's plan paints into them, a
 * button carrying its part's index and its place in the row, the year at a glance and the record card hidden while no
 * season is listed.
 */
class AlmanacRecordPartsDocumentTest {

    private static final Pattern PART = Pattern.compile(Pattern.quote(AlmanacPage.SECTIONS) + "\\[(\\d+)]\\s+#(\\w+)");
    private static final Pattern FONT_SIZE = Pattern.compile("(?:MinShrinkTextToFitFontSize|FontSize)\\s*:\\s*([^,;)]+)");
    private static final Pattern COLOUR_LITERAL = Pattern.compile("#(?:[0-9a-fA-F]{8}|[0-9a-fA-F]{6}|[0-9a-fA-F]{3})\\b");

    /** Every template, spelt from the parts' string constants (no class init that reaches the engine). */
    private static final List<String> TEMPLATES = List.of(AlmanacRecordParts.ROLL_TEMPLATE,
            AlmanacRecordParts.RECORD_TEMPLATE, AlmanacRecordParts.NOTE_TEMPLATE, AlmanacRecordParts.ACTIONS_TEMPLATE);

    /** The ids each painter addresses first under its part's index. */
    private static final Map<String, List<String>> PAINTED = Map.of(
            AlmanacRecordParts.ROLL_TEMPLATE, List.of("RollHeader", "RollLine", "RollList", "RollEmpty"),
            AlmanacRecordParts.RECORD_TEMPLATE, List.of("RecHeader", "RecLine", "RecBlocks", "RecHint"),
            AlmanacRecordParts.NOTE_TEMPLATE, List.of("NoteHeader", "NoteLine", "NoteLines"),
            AlmanacRecordParts.ACTIONS_TEMPLATE, List.of("Action1", "Action2", "Action3", "Action4"));

    @Test
    void eachTemplateIsRootedAtItsNamedGroupAndDeclaresWhatItsPainterAddresses() throws IOException {
        assertEquals(TEMPLATES, AlmanacRecordParts.TEMPLATES, "the templates the checks read");
        for (String template : TEMPLATES) {
            String ui = document(template);
            String name = template.substring(template.lastIndexOf('/') + 1, template.length() - ".ui".length());
            assertTrue(template.startsWith("Pages/ZigAlmanac"), template);
            assertTrue(Pattern.compile("(?m)^Group #" + name + " \\{").matcher(ui).find(),
                    template + " is rooted at one group named after its file");
            for (String id : PAINTED.get(template)) {
                assertTrue(declares(ui, id), template + " declares #" + id);
            }
        }
    }

    @Test
    void everyTextSizeIsATypeStepAndEveryColourAToken() throws IOException {
        for (String template : TEMPLATES) {
            String ui = document(template);
            Matcher size = FONT_SIZE.matcher(ui);
            while (size.find()) {
                assertTrue(size.group(1).trim().startsWith("$ZT.@ZigFont"), template + ": " + size.group(1));
            }
            Matcher colour = COLOUR_LITERAL.matcher(ui);
            assertFalse(colour.find(), template + " spells a colour instead of naming a token");
        }
    }

    /**
     * A standing page's parts paint into their own templates, in the order written, every first id after a part's
     * index declared in the template appended there.
     *
     * <p>Tagged {@code engine-items}: a {@link UICommandBuilder}'s static init reaches the engine's item codec.
     */
    @Test
    @Tag("engine-items")
    void aStandingPagesPartsPaintIntoTheirOwnTemplates() throws IOException {
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        AlmanacPage.paint(cmd, events, standingPlan(), null);

        List<String> parts = new ArrayList<>();
        Map<String, String> sent = new HashMap<>();
        for (CustomUICommand command : cmd.getCommands()) {
            if (command.type == CustomUICommandType.Append && AlmanacPage.SECTIONS.equals(command.selector)) {
                parts.add(command.text);
            }
            if (command.selector != null) {
                sent.put(command.selector, String.valueOf(command.data));
            }
        }
        assertEquals(List.of(AlmanacRecordParts.RECORD_TEMPLATE, AlmanacRecordParts.ACTIONS_TEMPLATE,
                AlmanacRecordParts.ROLL_TEMPLATE, AlmanacRecordParts.NOTE_TEMPLATE), parts,
                "the record, its buttons as a row under it, the roll, the note");

        List<String> selectors = new ArrayList<>(sent.keySet());
        for (CustomUIEventBinding binding : events.getEvents()) {
            if (binding.selector != null) {
                selectors.add(binding.selector);
            }
        }
        List<String> missing = new ArrayList<>();
        for (String selector : selectors) {
            Matcher part = PART.matcher(selector);
            if (part.lookingAt()) {
                String template = parts.get(Integer.parseInt(part.group(1)));
                if (!declares(document(template), part.group(2))) {
                    missing.add(selector + " (#" + part.group(2) + " is not in " + template + ")");
                }
            }
        }
        assertTrue(missing.isEmpty(), "the parts send commands to ids their templates lack: " + missing);

        assertTrue(sent.get("#Glance.Visible").contains("false"), "no season listed: no year at a glance");
        assertTrue(sent.get("#RecordCard.Visible").contains("false"), "and no record card");
        assertTrue(sent.get(AlmanacPage.SECTIONS + "[2] #RollList.Visible").contains("true"), "the roll has names");
    }

    /**
     * A row's button carries its part's index and its place in the row, and the plan answers it from both.
     *
     * <p>Tagged {@code engine-items}: a {@link UICommandBuilder}'s static init reaches the engine's item codec.
     */
    @Test
    @Tag("engine-items")
    void aRowsButtonCarriesItsPartAndItsPlace() {
        UIEventBuilder events = new UIEventBuilder();
        AlmanacPagePlan plan = standingPlan();
        AlmanacPage.paint(new UICommandBuilder(), events, plan, null);
        String data = null;
        for (CustomUIEventBinding binding : events.getEvents()) {
            if ((AlmanacPage.SECTIONS + "[1] #Action1").equals(binding.selector)) {
                data = binding.data;
            }
        }
        assertNotNull(data, "the row's first button is bound");
        JsonObject json = JsonParser.parseString(data).getAsJsonObject();
        assertEquals("section", json.get("Action").getAsString());
        assertEquals("1", json.get("Section").getAsString());
        assertEquals("0", json.get("Link").getAsString());
        assertNotNull(plan.body().sectionButton("1", "0"), "the plan answers the press");
        assertEquals(null, plan.body().sectionButton("1", "4"), "a place past the row answers nothing");
    }

    /** A standing page, alone in the list, writing a record (with one button), a roll and a note. */
    @Nonnull
    private static AlmanacPagePlan standingPlan() {
        UUID alice = new UUID(0, 1);
        Standing hall = new Standing("test_hall", "almanac.test.hall", "almanac.test.hall.line", "Test_Plaque");
        DetailLine line = new DetailLine(Picture.NONE, Message.raw("Points"), Message.raw("12"), null, Tick.NONE, null,
                false);
        AlmanacRecords.Record record = new AlmanacRecords.Record(Message.raw("Your record"), Message.raw("12"),
                Message.raw("How it reads"), List.of(new DetailBlock("one", Message.raw("Block"), null, List.of(line))),
                Message.raw("A hint"), List.of(new AlmanacRecords.Action(Message.raw("Go"), Almanac.of("other"))));
        List<Section> sections = List.of(new RecordSection(null, null, record),
                new ActionsSection(record.actions()),
                new RollSection(null, null, null, null, null, List.of(new RollGroup("Test_Title",
                        List.of(new RollName(alice, Message.raw("Alice"))))), alice),
                new NoteSection("almanac.test.note", null, List.of(new AlmanacNoteAsset.Bullet("almanac.test.bullet",
                        null))));
        StandingPage page = new StandingPage(hall, new Hero(null, null, "Icons/ItemsGenerated/X.png"), "#C9A45C",
                List.of(), sections);
        List<MonthMarks> months = new ArrayList<>();
        for (int m = 1; m <= 12; m++) {
            months.add(new MonthMarks(m, List.of()));
        }
        return AlmanacPagePlan.of(List.of(), List.of(hall), Map.of(), null, page, new Record(0L, 0L), months,
                Map.of(), 10, null, null);
    }

    /** Does {@code ui} declare an element {@code #id} (any type, or the type-less form)? */
    private static boolean declares(@Nonnull String ui, @Nonnull String id) {
        return Pattern.compile("#" + Pattern.quote(id) + "\\s*\\{").matcher(ui).find();
    }

    /** The shipped document with every {@code //} comment removed, so a sentence never satisfies a check. */
    @Nonnull
    private static String document(@Nonnull String template) throws IOException {
        try (InputStream in = AlmanacRecordPartsDocumentTest.class.getResourceAsStream("/Common/UI/Custom/" + template)) {
            assertNotNull(in, "the classpath ships " + template);
            StringBuilder out = new StringBuilder();
            for (String text : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                int at = text.indexOf("//");
                out.append(at < 0 ? text : text.substring(0, at)).append('\n');
            }
            return out.toString();
        }
    }
}
