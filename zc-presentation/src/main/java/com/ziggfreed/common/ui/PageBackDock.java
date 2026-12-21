package com.ziggfreed.common.ui;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.ziggfreed.common.ui.menu.MenuFrame;

/**
 * The family's one Back control: {@code Pages/ZigBack.ui}, appended by {@link ZigPage#build} as the last root sibling
 * of any page that has a way back, the way the toast is, so no page document declares it and none can lack it.
 *
 * <p><b>Where it sits.</b> Just above the page's top left corner, mirroring the X on its top right: in the band's head
 * on a band frame ({@code @ZigDecoratedFrame}, {@code @ZigMenuFrame}), a gap above the box on a boxed one
 * ({@code @ZigPanelFrame}, vanilla's {@code @Container}). It never covers the page, the X or a control, and it lies
 * wholly inside its own box (the client's hit test reaches a child only through a point inside every ancestor's box).
 * The fragment's lane is a box centred on the screen exactly as the page's frame is (an anchor of Width and Height
 * alone centres an element, as vanilla's own container and the toast rely on), as wide as the frame and reaching
 * past it above and below, so the button at the lane's top left sits over the frame's corner. The frame's size is
 * read once from the page's own document (its frame instance's Anchor; the menu frame's fixed size), cached per
 * document. A document whose frame size cannot be read gets the control at the screen's top left corner instead,
 * where vanilla puts its own corner Back ({@code Common.ui}'s {@code @BackButton}, 50 in).
 *
 * <p>The control is the kit's secondary action button with the kit's one word for it,
 * {@code ziggfreedcommon.ui.page.back}; its click carries {@link PageBack#EVENT_KEY}, which {@link ZigPage} answers.
 */
final class PageBackDock {

    /** The fragment, appended as the last root sibling. */
    static final String DOCUMENT = "Pages/ZigBack.ui";

    /** The lane centred over the page's frame. */
    static final String LANE = "#ZigBackLane";

    /** The button in the lane's top left corner. */
    static final String BUTTON = "#ZigBackButton";

    /** The kit's one word for it. */
    static final String WORD_KEY = "ziggfreedcommon.ui.page.back";

    /** The button: the kit's action button width beside the frames' own Back buttons, and {@code @ZigActionHeight}. */
    static final int BUTTON_WIDTH = 140;
    static final int BUTTON_HEIGHT = 40;

    /** The gap between a boxed frame's top edge and the button above it. */
    static final int GAP = 8;

    /** Vanilla's corner inset for its own Back ({@code Common.ui @BackButton}): the fallback place. */
    static final int CORNER = 50;

    /** The frames this reads a size from: their template name and how far above the box the button gets room. */
    private static final Map<String, Integer> FRAME_REACH = Map.of(
            "ZigDecoratedFrame", ZigFrame.BAND_HEAD,
            "ZigMenuFrame", ZigFrame.BAND_HEAD,
            "ZigPanelFrame", BUTTON_HEIGHT + 2 * GAP,
            "Container", BUTTON_HEIGHT + 2 * GAP,
            "DecoratedContainer", BUTTON_HEIGHT + 2 * GAP);

    private static final Pattern FRAME = Pattern.compile(
            "\\$\\w+\\.@(ZigDecoratedFrame|ZigMenuFrame|ZigPanelFrame|Container|DecoratedContainer)\\b[^{;]*\\{");
    private static final Pattern ANCHOR = Pattern.compile("Anchor\\s*:\\s*\\(([^)]*)\\)");
    private static final Pattern WIDTH = Pattern.compile("(?<![A-Za-z])Width\\s*:\\s*(\\d+)\\s*(?:,|$)");
    private static final Pattern HEIGHT = Pattern.compile("(?<![A-Za-z])Height\\s*:\\s*(\\d+)\\s*(?:,|$)");

    private static final Map<String, Optional<Box>> BOXES = new ConcurrentHashMap<>();

    private PageBackDock() {
    }

    /** Append the control to a page whose build wrote {@code cmd}, placed over its frame, and bind it. */
    static void paint(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull Class<?> pageClass) {
        Box box = boxOf(rootDocument(cmd), pageClass);
        cmd.append(DOCUMENT);
        if (box != null) {
            cmd.setObject(LANE + ".Anchor", centred(box.width(), box.height() + 2 * box.reach()));
            cmd.setObject(BUTTON + ".Anchor", corner(Math.max(0, (box.reach() - BUTTON_HEIGHT) / 2)));
        }
        ZigRichButton.text(cmd, BUTTON, Message.translation(WORD_KEY));
        events.addEventBinding(CustomUIEventBindingType.Activating, BUTTON, PageBack.event());
    }

    /** The document a build appended at the root first: the page's own. Null when it appended none. */
    @Nullable
    static String rootDocument(@Nonnull UICommandBuilder cmd) {
        for (CustomUICommand command : cmd.getCommands()) {
            if (command.type == CustomUICommandType.Append && command.selector == null && command.text != null) {
                return command.text;
            }
        }
        return null;
    }

    /** The frame box {@code document} declares, read once per document; null when it cannot be read. */
    @Nullable
    static Box boxOf(@Nullable String document, @Nonnull Class<?> pageClass) {
        if (document == null || document.isBlank()) {
            return null;
        }
        return BOXES.computeIfAbsent(document, path -> Optional.ofNullable(parse(read(path, pageClass))))
                .orElse(null);
    }

    /** The frame box a page document's text declares: its first frame instance's own Anchor, or null. */
    @Nullable
    static Box parse(@Nullable String text) {
        if (text == null) {
            return null;
        }
        String document = text.replaceAll("//[^\\n]*", "");
        Matcher frame = FRAME.matcher(document);
        if (!frame.find()) {
            return null;
        }
        String name = frame.group(1);
        int reach = FRAME_REACH.get(name);
        String own = ownText(document, frame.end());
        Matcher anchor = ANCHOR.matcher(own);
        if (!anchor.find()) {
            return "ZigMenuFrame".equals(name)
                    ? new Box(MenuFrame.FRAME_WIDTH, MenuFrame.FRAME_HEIGHT, reach) : null;
        }
        String leaves = anchor.group(1);
        Integer width = number(WIDTH, leaves);
        Integer height = number(HEIGHT, leaves);
        return width == null || height == null ? null : new Box(width, height, reach);
    }

    /** A frame instance's own text (its properties), without any child block's, from just inside its brace. */
    @Nonnull
    private static String ownText(@Nonnull String document, int start) {
        StringBuilder own = new StringBuilder();
        int depth = 0;
        int parens = 0;
        for (int i = start; i < document.length(); i++) {
            char c = document.charAt(i);
            if (c == '(') {
                parens++;
            } else if (c == ')') {
                parens--;
            } else if (c == '{' && parens == 0) {
                depth++;
                continue;
            } else if (c == '}' && parens == 0) {
                if (depth == 0) {
                    break;
                }
                depth--;
                continue;
            }
            if (depth == 0) {
                own.append(c);
            }
        }
        return own.toString();
    }

    @Nullable
    private static Integer number(@Nonnull Pattern leaf, @Nonnull String leaves) {
        for (String part : leaves.split(",")) {
            Matcher m = leaf.matcher(part.trim() + ",");
            if (m.find()) {
                return Integer.parseInt(m.group(1));
            }
        }
        return null;
    }

    /** A page document's text, from the page's own plugin first, then this library's; null when neither ships it. */
    @Nullable
    private static String read(@Nonnull String path, @Nonnull Class<?> pageClass) {
        String resource = "Common/UI/Custom/" + path;
        for (ClassLoader loader : new ClassLoader[] {pageClass.getClassLoader(), PageBackDock.class.getClassLoader()}) {
            if (loader == null) {
                continue;
            }
            try (InputStream in = loader.getResourceAsStream(resource)) {
                if (in != null) {
                    return new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
            } catch (IOException ignored) {
                // An unreadable document reads as unknown, so the control takes the corner.
            }
        }
        return null;
    }

    /** Width and Height alone: centred on the screen, as the frame is. */
    @Nonnull
    private static Anchor centred(int width, int height) {
        Anchor a = new Anchor();
        a.setWidth(Value.of(width));
        a.setHeight(Value.of(height));
        return a;
    }

    /** The button in its lane's top left corner, {@code top} down. */
    @Nonnull
    private static Anchor corner(int top) {
        Anchor a = new Anchor();
        a.setLeft(Value.of(0));
        a.setTop(Value.of(top));
        a.setWidth(Value.of(BUTTON_WIDTH));
        a.setHeight(Value.of(BUTTON_HEIGHT));
        return a;
    }

    /** A frame's box and how far above it the control gets room. */
    record Box(int width, int height, int reach) {
    }
}
