package com.ziggfreed.common.ui.kit;

import java.util.Objects;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;

import com.ziggfreed.common.ui.UiText;
import com.ziggfreed.common.ui.ZigRichButton;
import com.ziggfreed.common.ui.icon.IconRenderer;
import com.ziggfreed.common.ui.icon.ItemQualityLook;

/** The painters' shared leaf pushes: text on {@code .TextSpans}, an optional line, a picture, a tooltip. */
final class KitPaint {

    private KitPaint() {
    }

    /** A message on a label's {@code .TextSpans}, the sink that substitutes params and renders markup. */
    static void text(@Nonnull UICommandBuilder cmd, @Nonnull String label, @Nonnull Message text) {
        cmd.set(label + ".TextSpans", text);
    }

    /** A label shown with {@code text}, or hidden when there is none. Both ways, so a repaint clears the last one. */
    static void optional(@Nonnull UICommandBuilder cmd, @Nonnull String label, @Nullable Message text) {
        if (text != null) {
            cmd.set(label + ".TextSpans", text);
        }
        cmd.set(label + ".Visible", text != null);
    }

    /**
     * A kit picture slot ({@code @ZigPicture}: a {@code Group} holding {@code AssetImage #IcoTex}) painted plain: the
     * item's own icon texture, else the texture, else the picture hides.
     *
     * @return whether anything was drawn
     */
    static boolean picture(@Nonnull UICommandBuilder cmd, @Nonnull String slot, @Nonnull Picture picture) {
        return IconRenderer.applyPlainIcon(cmd, slot, picture.itemId(), picture.texturePath());
    }

    /**
     * An element's tooltip, through {@link UiText#setTooltip}: a message with params or parts goes on the spans
     * sink, which fills them in the viewer's locale; a bare one on {@code TooltipText}, or on the spans sink when
     * it is long enough to take the writer's trailing line; none clears a tooltip an earlier paint left.
     */
    static void tooltip(@Nonnull UICommandBuilder cmd, @Nonnull String element, @Nullable Message tooltip) {
        UiText.setTooltip(cmd, element, tooltip);
    }

    /**
     * A section heading's words ({@code head}, a {@code @ZigSectionHeader} or a side heading, each holding
     * {@code #HeadLabel} and {@code #Meta}): the label, whole on hover too, since a long one meeting a wide meta ends
     * in an ellipsis; the meta at the end, hidden when there is none. Every titled run and detail block heads here.
     */
    static void heading(@Nonnull UICommandBuilder cmd, @Nonnull String head, @Nonnull Message label,
            @Nullable Message meta) {
        text(cmd, head + " #HeadLabel", label);
        tooltip(cmd, head + " #HeadLabel", label);
        optional(cmd, head + " #Meta", meta);
    }

    /** {@code list[index]}. */
    @Nonnull
    static String child(@Nonnull String list, int index) {
        return list + "[" + index + "]";
    }

    /**
     * Do two messages paint the same words? Compared by what the client is sent ({@code FormattedMessage}, which has its
     * own equality), since a {@code Message} compares only as the same instance; two absent ones are the same.
     */
    static boolean same(@Nullable Message a, @Nullable Message b) {
        if (a == null || b == null) {
            return a == b;
        }
        return a == b || Objects.equals(a.getFormattedMessage(), b.getFormattedMessage());
    }

    /**
     * A row's one action button at {@code button} (a kit Button holding {@code #Label}, shipped hidden): shown with its
     * label and its look ({@link DetailPainter#style}: a slot's own unless its look says otherwise), greyed in place
     * when it cannot be pressed now, its tooltip on the button; left hidden for none, so a row with none sends nothing.
     * A list row's and a road row's action are painted here alike.
     */
    static void action(@Nonnull UICommandBuilder cmd, @Nonnull String button, @Nullable DetailAction action,
            @Nullable PlayerRef viewer) {
        if (action == null) {
            return;
        }
        cmd.set(button + ".Visible", true);
        ZigRichButton.text(cmd, button, action.label());
        ZigStyles.apply(cmd, button + ".Style", DetailPainter.style(action.slot(), action.look()), viewer);
        cmd.set(button + ".Disabled", !action.enabled());
        tooltip(cmd, button, action.tooltip());
    }

    /**
     * An item slot's art for a pay slot: the quality it names, else for one item that item's own quality; null when
     * neither reads (a slot of choices naming none, a picture that is no item, a quality or an item the server does not
     * ship). A tier card's pay slots and a road row's read it alike.
     */
    @Nullable
    static String slotArt(@Nonnull PaySlot slot, @Nonnull Function<String, ItemQualityLook> looks,
            @Nonnull Function<String, ItemQualityLook> qualities) {
        ItemQualityLook look = null;
        if (slot.quality() != null) {
            look = qualities.apply(slot.quality());
        } else if (!slot.isChoice() && slot.picture().itemId() != null) {
            look = looks.apply(slot.picture().itemId());
        }
        return look == null ? null : look.slotTexture();
    }
}
