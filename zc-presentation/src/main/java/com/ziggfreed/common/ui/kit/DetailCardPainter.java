package com.ziggfreed.common.ui.kit;

import java.util.List;
import java.util.function.IntFunction;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;

import com.ziggfreed.common.ui.ZigRichButton;
import com.ziggfreed.common.util.Internal;

/**
 * Paints {@link DetailView}s as cards ({@code Pages/ZigDetailCard.ui}) stacked in a list a page owns: what the kit's
 * reading page shows, made small enough that several read at once and each acts on its own (a skill's lessons at its
 * trainer, each with its own Learn). A card shows the view's picture, title, meta, pills, lead, blocks (each a
 * {@code Pages/ZigDetailBlock.ui}, painted by {@link DetailPainter#blocks} as a reading page's are), its Primary action
 * and its hint beside the button; it has no sub-meta, toggle, progress block or second button, so a view that needs
 * those is read on a whole {@code @ZigDetailPage}. A disabled action is greyed in place, as on the reading page.
 *
 * <p>The list is cleared first, so a repaint never doubles it, and each card's button is bound in the same update that
 * appended it, to {@code press}'s answer for the card's index (null leaves it unbound; a disabled one is never bound). A
 * card goes only into a list at least 360 wide, so its two-line hint never narrows under one ellipsis.
 *
 * <p>Selectors: a card {@code list[i] #Card}, its button {@code list[i] #Card #CardAction}.
 */
@Internal
public final class DetailCardPainter {

    /** One card. */
    public static final String TEMPLATE = "Pages/ZigDetailCard.ui";

    private DetailCardPainter() {
    }

    /** Clear {@code list} and append one card per view, in order, each bound to {@code press}'s answer for its index. */
    public static void paint(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String list,
            @Nonnull List<DetailView> cards, @Nonnull IntFunction<EventData> press, @Nonnull DetailBindings bindings,
            @Nullable PlayerRef viewer) {
        cmd.clear(list);
        for (int i = 0; i < cards.size(); i++) {
            DetailView view = cards.get(i);
            cmd.append(list, TEMPLATE);
            String c = KitPaint.child(list, i) + " #Card";
            // Appended just now, so each part still reads as the template draws it (the button hidden, the foot shown):
            // only a part that differs from that is written (PAGELAG).
            if (!KitPaint.picture(cmd, c + " #CardPic", view.picture())) {
                cmd.set(c + " #CardPic.Visible", false);
            }
            KitPaint.text(cmd, c + " #CardTitle", view.title());
            KitPaint.optional(cmd, c + " #CardMeta", view.meta());
            String badges = c + " #CardBadges";
            List<Pill> pills = view.badges();
            for (int p = 0; p < pills.size(); p++) {
                cmd.append(badges, DetailPainter.PILL_TEMPLATE);
                PillPainter.paint(cmd, KitPaint.child(badges, p) + " #Pill", pills.get(p));
            }
            KitPaint.optional(cmd, c + " #CardLead", view.lead());
            if (!view.blocks().isEmpty()) {
                DetailPainter.blocks(cmd, events, c + " #CardBlocks", view.blocks(), bindings);
            }
            DetailAction action = view.action(ActionSlot.PRIMARY);
            if (action != null) {
                String button = c + " #CardAction";
                cmd.set(button + ".Visible", true);
                ZigRichButton.text(cmd, button, action.label());
                ZigStyles.Name style = DetailPainter.style(ActionSlot.PRIMARY, action.look());
                if (style != ZigStyles.Name.BUTTON_PRIMARY) {
                    ZigStyles.apply(cmd, button + ".Style", style, viewer);
                }
                if (!action.enabled()) {
                    cmd.set(button + ".Disabled", true);
                }
                if (action.tooltip() != null) {
                    KitPaint.tooltip(cmd, button, action.tooltip());
                }
                EventData data = action.enabled() ? press.apply(i) : null;
                if (data != null) {
                    events.addEventBinding(CustomUIEventBindingType.Activating, button, data);
                }
            }
            KitPaint.optional(cmd, c + " #CardHint", view.hint());
            if (action == null && view.hint() == null) {
                cmd.set(c + " #CardFoot.Visible", false);
            }
        }
    }
}
