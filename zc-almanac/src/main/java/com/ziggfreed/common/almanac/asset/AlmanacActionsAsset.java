package com.ziggfreed.common.almanac.asset;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.ui.page.LinkAsset;
import com.ziggfreed.common.util.Internal;

/**
 * A row of buttons in a page's {@code Sections}, each opening a screen in the shared destination vocabulary, each
 * shown only to a player its own {@code Requires} lets through (the block every store writes: a plain
 * {@code hytale:mod_installed} condition with {@code Min: 1} leaves the button off a server without that mod, and the
 * rest is asked of the player looking).
 *
 * <pre>{@code
 * { "Actions": { "Buttons": [
 *     { "Button": { "TextKey": "yourmod.hall.shop", "Destination": { "Type": "Shop", "Shop": "Yourmod_Hall" } } },
 *     { "Button": { "TextKey": "yourmod.hall.titles", "Destination": "Titles" },
 *       "Requires": { "Factors": [ { "Factor": "ziggfreedcommon:title_earned", "Param": "Yourmod_Champion",
 *                                    "Min": 1 } ] } } ] } }
 * }</pre>
 */
@Internal
public final class AlmanacActionsAsset {

    @Nullable private Entry[] buttons;

    public static final BuilderCodec<AlmanacActionsAsset> CODEC =
            BuilderCodec.builder(AlmanacActionsAsset.class, AlmanacActionsAsset::new)
                    .append(new KeyedCodec<>("Buttons", new ArrayCodec<>(Entry.CODEC, Entry[]::new), false),
                            (a, v) -> a.buttons = v, a -> a.buttons)
                    .documentation("The buttons, in the order written, at most four on one line: each its words and "
                            + "what it opens (Button), and who sees it (Requires). A button with no words, or one "
                            + "opening a screen no installed mod registers, is left out.").add()
                    .build();

    public AlmanacActionsAsset() {
    }

    /**
     * The buttons on this server that have words and somewhere to go, in the order written: one whose own
     * {@code Requires} names a missing mod is not among them.
     */
    @Nonnull
    public List<Entry> entries() {
        if (buttons == null) {
            return List.of();
        }
        List<Entry> out = new ArrayList<>();
        for (Entry entry : buttons) {
            if (entry != null && entry.button() != null && entry.passesModGate()) {
                out.add(entry);
            }
        }
        return List.copyOf(out);
    }

    /** Every button written that has no words or nowhere this server can open (one gated on a missing mod aside). */
    public int buttonsLeftOut() {
        if (buttons == null) {
            return 0;
        }
        int out = 0;
        for (Entry entry : buttons) {
            if (entry != null && entry.passesModGate() && entry.button() == null) {
                out++;
            }
        }
        return out;
    }

    /** One button: its words and where it goes, and who sees it. */
    public static final class Entry {

        @Nullable private LinkAsset button;
        @Nullable private GateSpec requires;

        /** The live part of {@link #requires}, lifted once ({@link #liveRequires}); null until first asked. */
        @Nullable private volatile GateSpec[] live;

        public static final BuilderCodec<Entry> CODEC = BuilderCodec.builder(Entry.class, Entry::new)
                .append(new KeyedCodec<>("Button", LinkAsset.CODEC, false), (e, v) -> e.button = v, e -> e.button)
                .documentation("The button's words (TextKey) and what it opens (Destination).").add()
                .append(new KeyedCodec<>("Requires", GateSpec.CODEC, false), (e, v) -> e.requires = v,
                        e -> e.requires)
                .documentation("Who sees the button, in the Requires shape quests use (Factors, Permission, "
                        + "Quests, Custom, AllOf, AnyOf, Not), every condition read. A plain { \"Factor\": "
                        + "\"hytale:mod_installed\", \"Param\": \"Group:Name\", \"Min\": 1 } leaves the button off a "
                        + "server without that mod; the rest is asked of the player looking, and a player it shuts "
                        + "out does not see the button.").add()
                .build();

        public Entry() {
        }

        /** The button, when it has words and somewhere this server can open; else null. */
        @Nullable
        public LinkAsset button() {
            return button != null && button.usable() ? button : null;
        }

        /** Is this button on this server? False only when its own {@code Requires} names a missing mod. */
        public boolean passesModGate() {
            return GateSpec.missingMod(requires) == null;
        }

        /** The part of its {@code Requires} asked of each player, lifted once; null when it asks nothing more. */
        @Nullable
        public GateSpec liveRequires() {
            GateSpec[] held = live;
            if (held == null) {
                held = new GateSpec[] {StoreGates.live(requires)};
                live = held;
            }
            return held[0];
        }
    }
}
