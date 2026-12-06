package com.ziggfreed.common.almanac.page;

import java.util.List;
import java.util.Set;

import javax.annotation.Nonnull;

import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.ziggfreed.common.almanac.asset.AlmanacActionsAsset;
import com.ziggfreed.common.almanac.asset.AlmanacEntryAsset;
import com.ziggfreed.common.almanac.asset.AlmanacNoteAsset;
import com.ziggfreed.common.almanac.asset.AlmanacRecordAsset;
import com.ziggfreed.common.almanac.asset.AlmanacRollAsset;
import com.ziggfreed.common.almanac.asset.AlmanacSectionAsset;
import com.ziggfreed.common.almanac.page.AlmanacPagePlan.ActionsPlan;
import com.ziggfreed.common.almanac.page.AlmanacPagePlan.LinkButton;
import com.ziggfreed.common.almanac.page.AlmanacPagePlan.NotePlan;
import com.ziggfreed.common.almanac.page.AlmanacPagePlan.RecordPlan;
import com.ziggfreed.common.almanac.page.AlmanacPagePlan.RollPlan;
import com.ziggfreed.common.ui.ZigRichButton;
import com.ziggfreed.common.ui.kit.DetailBindings;
import com.ziggfreed.common.ui.kit.DetailBlock;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.DetailPainter;
import com.ziggfreed.common.ui.kit.DetailToggle;
import com.ziggfreed.common.ui.kit.EmptyStatePainter;
import com.ziggfreed.common.ui.kit.LedgerBindings;
import com.ziggfreed.common.ui.kit.LedgerPainter;
import com.ziggfreed.common.ui.kit.LedgerRow;
import com.ziggfreed.common.ui.kit.LedgerSection;
import com.ziggfreed.common.ui.kit.RowSize;
import com.ziggfreed.common.ui.page.PagePart;
import com.ziggfreed.common.ui.page.PartCanvas;

/**
 * The four parts that read records rather than a season's calendar run, drawn on any page, a standing one included: a
 * {@code Roll} of a title's holders, the reader's {@code Record} from a mod's source, a {@code Note} of plain words and
 * a row of {@code Actions}. Each is the group an author writes in a page's {@code Sections}, its codec, its template
 * (appended into the page's {@code #Sections}, addressed {@code #Sections[i] #Id}) and its painter here, through the
 * page kit's own painters ({@link LedgerPainter}, {@link DetailPainter}, {@link EmptyStatePainter}), so a part never
 * spells a kit template's child ids. A button binds {@code Action} {@code section} with its part's index and its place
 * in the row ({@code Link}), answered from the plan the last build painted. {@link AlmanacParts#ALL} registers them
 * after the season's six.
 */
public final class AlmanacRecordParts {

    /** A roll: its header and count, its line, the kit's list of names (a section per title), its empty state. */
    static final String ROLL_TEMPLATE = "Pages/ZigAlmanacRoll.ui";

    /** A record: its header and caption, its line, the kit's detail blocks, its hint. */
    static final String RECORD_TEMPLATE = "Pages/ZigAlmanacRecord.ui";

    /** A note: its header, its paragraph, the kit's bullet lines. */
    static final String NOTE_TEMPLATE = "Pages/ZigAlmanacNote.ui";

    /** A row of up to four buttons. */
    static final String ACTIONS_TEMPLATE = "Pages/ZigAlmanacActions.ui";

    /** Every template of these parts, in registration order. */
    static final List<String> TEMPLATES = List.of(ROLL_TEMPLATE, RECORD_TEMPLATE, NOTE_TEMPLATE, ACTIONS_TEMPLATE);

    /** No name on a roll opens anything, and no title's section folds. */
    private static final LedgerBindings NO_ROWS = new LedgerBindings() {
        @Override
        public EventData row(LedgerSection s, LedgerRow r) {
            return null;
        }

        @Override
        public EventData section(LedgerSection s) {
            return null;
        }

        @Override
        public EventData showMore(LedgerSection s) {
            return null;
        }
    };

    /** No line of a record or a note opens anything, and neither has a toggle. */
    private static final DetailBindings NO_LINES = new DetailBindings() {
        @Override
        public EventData line(DetailBlock b, DetailLine l) {
            return null;
        }

        @Override
        public EventData toggle(DetailToggle t) {
            return null;
        }
    };

    public static final PagePart<?, ?> ROLL = PagePart.named(AlmanacSectionAsset.ROLL, AlmanacRollAsset.CODEC)
            .documentation("Who holds a title: every holder of the Titles named, each under the first of them they "
                    + "hold, online or not.")
            .paints(RollPlan.class, ROLL_TEMPLATE, AlmanacRecordParts::paintRoll);

    public static final PagePart<?, ?> RECORD = PagePart.named(AlmanacSectionAsset.RECORD, AlmanacRecordAsset.CODEC)
            .documentation("The reader's own record, from the record source a mod registered under the Source named.")
            .paints(RecordPlan.class, RECORD_TEMPLATE, AlmanacRecordParts::paintRecord);

    public static final PagePart<?, ?> NOTE = PagePart.named(AlmanacSectionAsset.NOTE, AlmanacNoteAsset.CODEC)
            .documentation("Plain words: a heading, a paragraph and bullets.")
            .paints(NotePlan.class, NOTE_TEMPLATE, AlmanacRecordParts::paintNote);

    public static final PagePart<?, ?> ACTIONS = PagePart.named(AlmanacSectionAsset.ACTIONS,
                    AlmanacActionsAsset.CODEC)
            .documentation("A row of buttons, each opening a screen, each shown to whom its Requires lets through.")
            .paints(ActionsPlan.class, ACTIONS_TEMPLATE, AlmanacRecordParts::paintActions);

    /** The four, in registration order (after the season's six). */
    static final List<PagePart<?, ?>> ALL = List.of(ROLL, RECORD, NOTE, ACTIONS);

    private AlmanacRecordParts() {
    }

    /** A roll: its header and count, its line, then its names as the kit's list, or its empty state while none. */
    static void paintRoll(@Nonnull PartCanvas canvas, @Nonnull RollPlan roll) {
        UICommandBuilder cmd = canvas.cmd();
        AlmanacPage.header(cmd, canvas.at("#RollHeader"), roll.title(), roll.meta());
        AlmanacPage.optional(cmd, canvas.at("#RollLine"), roll.line());
        boolean empty = roll.names().isEmpty();
        String list = canvas.at("#RollList");
        String none = canvas.at("#RollEmpty");
        cmd.set(list + ".Visible", !empty);
        cmd.set(none + ".Visible", empty);
        if (empty) {
            EmptyStatePainter.paint(cmd, canvas.events(), none, roll.empty(), null);
        } else {
            LedgerPainter.paint(cmd, canvas.events(), list, roll.names(), Set.of(), roll.selected(), NO_ROWS,
                    RowSize.STANDARD, canvas.viewer());
        }
    }

    /** A record: its header (hidden with no heading), its line, its blocks through the kit, and its hint. */
    static void paintRecord(@Nonnull PartCanvas canvas, @Nonnull RecordPlan record) {
        UICommandBuilder cmd = canvas.cmd();
        String header = canvas.at("#RecHeader");
        cmd.set(header + ".Visible", record.title() != null);
        if (record.title() != null) {
            AlmanacPage.header(cmd, header, record.title(), record.meta());
        }
        AlmanacPage.optional(cmd, canvas.at("#RecLine"), record.line());
        DetailPainter.blocks(cmd, canvas.events(), canvas.at("#RecBlocks"), record.blocks(), NO_LINES);
        AlmanacPage.optional(cmd, canvas.at("#RecHint"), record.hint());
    }

    /** A note: its header (hidden with no heading), its paragraph, and its bullets as the kit's lines. */
    static void paintNote(@Nonnull PartCanvas canvas, @Nonnull NotePlan note) {
        UICommandBuilder cmd = canvas.cmd();
        String header = canvas.at("#NoteHeader");
        cmd.set(header + ".Visible", note.title() != null);
        if (note.title() != null) {
            AlmanacPage.header(cmd, header, note.title(), null);
        }
        AlmanacPage.optional(cmd, canvas.at("#NoteLine"), note.line());
        String lines = canvas.at("#NoteLines");
        cmd.set(lines + ".Visible", !note.bullets().isEmpty());
        DetailPainter.lines(cmd, canvas.events(), lines, note.bullets(), line -> null);
    }

    /**
     * A row of buttons, filled in order (the rest hidden); each click carries its part's index and its place in the
     * row, answered from the plan the last build painted.
     */
    static void paintActions(@Nonnull PartCanvas canvas, @Nonnull ActionsPlan actions) {
        List<LinkButton> buttons = actions.buttons();
        for (int i = 0; i < AlmanacEntryAsset.ACTIONS_MAX; i++) {
            String button = canvas.at("#Action" + (i + 1));
            boolean shown = i < buttons.size();
            canvas.cmd().set(button + ".Visible", shown);
            if (shown) {
                ZigRichButton.text(canvas.cmd(), button, buttons.get(i).label());
                canvas.events().addEventBinding(CustomUIEventBindingType.Activating, button,
                        EventData.of("Action", "section").append("Section", String.valueOf(canvas.index()))
                                .append("Link", String.valueOf(i)), false);
            }
        }
    }
}
