package com.ziggfreed.common.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.ui.menu.MenuFrame;

/**
 * The one Back control's seam with the page documents ({@link PageBackDock}): the fragment declares every id the dock
 * addresses (a set on an id a document lacks disconnects the player) and its lane lets clicks through to the page under
 * it (the lane is as big as the frame, so a lane that took clicks would leave the whole page dead); and every framed page
 * document in the library gives the dock its frame's size, so the control sits over the frame's corner rather than
 * falling back to the screen's.
 */
class PageBackDockTest {

    private static final Path FRAGMENT = Path.of("src", "main", "resources", "Common", "UI", "Custom",
            PageBackDock.DOCUMENT);

    /** A page that never takes a Back: the conversation stands for the world ({@code DialoguePage.standsForWorld}). */
    private static final Set<String> WORLD_ONLY = Set.of("ZigDialoguePage.ui");

    private static final Pattern FRAMED = Pattern.compile(
            "\\$\\w+\\.@(ZigDecoratedFrame|ZigMenuFrame|ZigPanelFrame|Container|DecoratedContainer)\\b[^{;]*\\{");

    @Test
    void theFragmentDeclaresWhatTheDockAddressesAndItsLaneLetsClicksThrough() throws IOException {
        String text = Files.readString(FRAGMENT, StandardCharsets.UTF_8).replaceAll("//[^\\n]*", "");
        assertEquals(1, count(text, "Group " + PageBackDock.LANE + " {"), "the lane, declared once");
        assertEquals(1, count(text, "Button " + PageBackDock.BUTTON + " {"), "the button, declared once");
        assertEquals(1, count(text, "Label #Label {"), "the button's word, which ZigRichButton pushes");
        String lane = text.substring(text.indexOf("Group " + PageBackDock.LANE));
        String laneOwn = lane.substring(0, lane.indexOf("Button " + PageBackDock.BUTTON));
        assertTrue(laneOwn.contains("HitTestVisible: false;"),
                "the lane covers the frame, so it must take no click of its own");
        assertTrue(text.indexOf("Label #Label") > text.indexOf("Button " + PageBackDock.BUTTON),
                "the word sits inside the button");
    }

    @Test
    void aFrameIsReadFromItsOwnAnchorNeverAChildsOrACommentedOne() {
        String decorated = """
                // $F.@ZigPanelFrame { Anchor: (Width: 1, Height: 1); }
                $F.@ZigDecoratedFrame {
                  @CloseButton = true;
                  Group #Content { Anchor: (Width: 10, Height: 20); }
                  Anchor: (Width: 900, Height: 700);
                }
                """;
        assertEquals(new PageBackDock.Box(900, 700, ZigFrame.BAND_HEAD), PageBackDock.parse(decorated));
        assertEquals(new PageBackDock.Box(800, 640, PageBackDock.BUTTON_HEIGHT + 2 * PageBackDock.GAP),
                PageBackDock.parse("$C.@Container { Anchor: (Width: 800, Height: 640); }"));
        assertEquals(new PageBackDock.Box(MenuFrame.FRAME_WIDTH, MenuFrame.FRAME_HEIGHT, ZigFrame.BAND_HEAD),
                PageBackDock.parse("$ZF.@ZigMenuFrame { Group #Content { } }"), "the menu frame's fixed size");
        assertNull(PageBackDock.parse("Group #Row { Anchor: (Width: 10, Height: 20); }"), "no frame, no box");
        assertNull(PageBackDock.parse("$F.@ZigPanelFrame { Anchor: (Width: 560); }"), "no height, no box");
    }

    @Test
    void everyFramedPageDocumentInTheLibraryGivesTheDockItsFrame() throws IOException {
        List<String> unread = new ArrayList<>();
        int framed = 0;
        try (Stream<Path> modules = Files.list(Path.of(".."))) {
            for (Path module : modules.sorted().toList()) {
                Path pages = module.resolve(Path.of("src", "main", "resources", "Common", "UI", "Custom", "Pages"));
                if (!Files.isDirectory(pages)) {
                    continue;
                }
                try (Stream<Path> files = Files.list(pages)) {
                    for (Path file : files.filter(f -> f.toString().endsWith(".ui")).sorted().toList()) {
                        String name = file.getFileName().toString();
                        String text = Files.readString(file, StandardCharsets.UTF_8);
                        if (WORLD_ONLY.contains(name) || !FRAMED.matcher(text.replaceAll("//[^\\n]*", "")).find()) {
                            continue;
                        }
                        framed++;
                        if (PageBackDock.parse(text) == null) {
                            unread.add(module.getFileName() + "/" + name);
                        }
                    }
                }
            }
        }
        assertTrue(framed >= 20, "the library's framed pages were found (" + framed + ")");
        assertEquals(List.of(), unread, "a framed page whose frame size the dock cannot read: give its frame instance "
                + "an Anchor with a literal Width and Height, or its Back falls back to the screen's corner");
    }

    private static int count(String text, String needle) {
        Matcher m = Pattern.compile(Pattern.quote(needle)).matcher(text);
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }
}
