package com.ziggfreed.common.dialogue.page;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import com.ziggfreed.common.dialogue.DialoguePayloads;
import com.ziggfreed.common.dialogue.type.DialogueAction;
import com.ziggfreed.common.dialogue.type.DialogueActionExecutor;
import com.ziggfreed.common.dialogue.DialogueEngine;
import com.ziggfreed.common.dialogue.DialogueExecContext;
import com.ziggfreed.common.dialogue.DialogueQuestView;
import com.ziggfreed.common.dialogue.quest.DialogueQuests;
import com.ziggfreed.common.dialogue.quest.ParkedQuestWatch;
import com.ziggfreed.common.dialogue.schema.DialogueOption;
import com.ziggfreed.common.dialogue.style.DialogueOptionGlyphs;
import com.ziggfreed.common.dialogue.style.DialogueOptionStyle;
import com.ziggfreed.common.dialogue.style.DialogueOptionTheme;
import com.ziggfreed.common.dialogue.style.DialogueOptionThemeConfig;
import com.ziggfreed.common.dialogue.schema.DialogueNode;
import com.ziggfreed.common.dialogue.schema.NpcDialogue;
import com.ziggfreed.common.dialogue.schema.DialogueChrome;
import com.ziggfreed.common.dialogue.schema.DialogueHeaders;
import com.ziggfreed.common.dialogue.asset.DialogueAssetStore;
import com.ziggfreed.common.dialogue.i18n.DialogueMessages;
import com.ziggfreed.common.npc.NpcNames;
import com.ziggfreed.common.ui.UiRetint;
import com.ziggfreed.common.ui.ZigRichButton;
import com.ziggfreed.common.ui.icon.IconRenderer;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.ui.route.DestinationContext;
import com.ziggfreed.common.ui.route.DestinationKind;
import com.ziggfreed.common.ui.route.Destinations;
import com.ziggfreed.common.ui.toast.ToastablePage;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The generic branching NPC dialogue page, a panel in a side third of the screen so the character
 * stays in view (the side is one value in {@code Pages/ZigDialoguePage.ui}): the character's name
 * as its header, an optional one-line annotation, then the localized node text, scrolling in its
 * own area, over one button per option whose conditions pass, scrolling in theirs; and an
 * implicit "Farewell" close row when none of the rendered options
 * already closes the dialogue themselves (see {@link DialogueOption#anyCloses};
 * an option filtered out by its own conditions never reaches the rendered list,
 * so a currently-hidden Close option still yields the implicit row).
 * Conditions re-evaluate on EVERY render (state changes show immediately) and
 * AGAIN on click before actions run.
 *
 * <p><b>Nothing about this page belongs to one mod.</b> It reads the process-wide dialogue
 * vocabulary ({@link DialogueEngine#shared()}), the one conversation store, the header sources a
 * conversation names, and the name the character's own role authored. Authored keys resolve in the
 * namespace of whichever mod ships them and every mod's payload is reachable through
 * {@link DialoguePayloads}, so a conversation reads the same whoever
 * opened it - which is the whole point: a server running two talking mods has one dialogue system,
 * not one per mod with the last one to start up deciding for everybody.
 *
 * <p>Every handler exit path sends a response (openCustomPage / setPage) - the page
 * manager does not wrap build/handleDataEvent and the client spins forever
 * otherwise. The two {@code .ui} templates ship once in ziggfreed-common
 * ({@code Pages/ZigDialoguePage.ui}, {@code Pages/ZigDialogueOptionRow.ui}) and
 * resolve client-side across the merged asset tree.
 *
 * <p><b>The render reads the PLAYER, whatever ref it was opened on.</b> An NPC action opens a page
 * on the NPC's own ref, so {@code build}'s {@code ref} argument is not reliably the player;
 * {@code build} therefore resolves the player from the {@link PlayerRef} the page holds, the same
 * way first-party {@code BarterPage} does. Click renders come back through the player's ref already
 * (the client's page event names the player), so the two paths agree.
 *
 * <p>Extends {@link ToastablePage} so an in-menu toast can float over the conversation. The page
 * raises none of its own: a lifecycle notice is a feedback moment, and a moment draws into whatever
 * page is open, so finishing a quest mid-conversation shows its toast here without the page knowing
 * a quest exists.
 */
@Internal
public class DialoguePage extends ToastablePage<DialogueEventData> {

    private static final String PAGE_TEMPLATE = "Pages/ZigDialoguePage.ui";
    private static final String OPTION_ROW_TEMPLATE = "Pages/ZigDialogueOptionRow.ui";
    /** The panel's header, hidden until a name is painted into {@link #SPEAKER_NAME}. */
    private static final String SPEAKER = "#Speaker";
    private static final String SPEAKER_NAME = "#SpeakerName";

    private final String dialogueId;
    @Nullable private final String contextNpcId;
    @Nullable private final Ref<EntityStore> npcRef;
    @Nullable private final String placementId;
    @Nullable private String currentNodeId;

    /**
     * The entry-level {@code Once} this conversation is holding open, written only once the player
     * finishes the beat (chooses any option on the entry node, the implicit Farewell included).
     * Dismissing the page instead leaves it unwritten, so the beat shows again next time.
     */
    @Nullable private String pendingEntryOnceKey;

    /**
     * The earlier windows of {@link #pendingEntryOnceKey} when its beat turns over daily or weekly,
     * cleared as the key is spent so a player keeps one key per beat. Null for a beat spent for good.
     */
    @Nullable private String pendingEntryOnceFamily;

    /**
     * The pending beat's own {@code Actions}, run once at the spend (an option click or the implicit
     * Farewell), before the spend itself. Empty when the beat carries none or holds no claim.
     */
    @Nonnull private List<DialogueAction> pendingEntryActions = List.of();

    /**
     * The beat {@link DialogueOpener} already worked out, used for the FIRST render and dropped after
     * it. It is carried rather than re-derived so the ladder is walked once per open, which is what
     * keeps a {@code Pick} beat from drawing a different variant than the one the open decided on.
     */
    @Nullable private DialogueEngine.EntryResolution preResolved;

    public DialoguePage(@Nonnull PlayerRef playerRef, @Nonnull String dialogueId,
                        @Nullable String contextNpcId) {
        this(playerRef, dialogueId, contextNpcId, null, null);
    }

    /**
     * @param preResolved the entry {@link DialogueOpener} resolved for this open, or null to let the
     *        page work it out itself. Prefer opening through {@code DialogueOpener}: a conversation
     *        whose {@code Start} routes elsewhere cannot hand the screen over from inside a page.
     */
    public DialoguePage(@Nonnull PlayerRef playerRef, @Nonnull String dialogueId,
                        @Nullable String contextNpcId,
                        @Nullable DialogueEngine.EntryResolution preResolved) {
        this(playerRef, dialogueId, contextNpcId, null, preResolved);
    }

    /**
     * @param npcRef the live NPC entity the player is standing at, when there is one, so the
     *        header name can be answered from the live role ({@link NpcNames}'s
     *        live-entity form) instead of a static walk. Null for a conversation opened with no
     *        entity in hand (e.g. a Java call site that only has an id).
     * @param preResolved the entry {@link DialogueOpener} resolved for this open, or null to let the
     *        page work it out itself. Prefer opening through {@code DialogueOpener}: a conversation
     *        whose {@code Start} routes elsewhere cannot hand the screen over from inside a page.
     */
    public DialoguePage(@Nonnull PlayerRef playerRef, @Nonnull String dialogueId,
                        @Nullable String contextNpcId, @Nullable Ref<EntityStore> npcRef,
                        @Nullable DialogueEngine.EntryResolution preResolved) {
        this(playerRef, dialogueId, contextNpcId, npcRef, null, preResolved);
    }

    /**
     * @param placementId the placement that stood the character, when the conversation was opened at one, so a
     *        screen an option opens is told which placement the moment came from (a trainer shared by two
     *        placements of one character)
     */
    public DialoguePage(@Nonnull PlayerRef playerRef, @Nonnull String dialogueId,
                        @Nullable String contextNpcId, @Nullable Ref<EntityStore> npcRef,
                        @Nullable String placementId, @Nullable DialogueEngine.EntryResolution preResolved) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, DialogueEventData.CODEC);
        this.dialogueId = dialogueId;
        this.contextNpcId = (contextNpcId == null || contextNpcId.isBlank()) ? null : contextNpcId;
        this.npcRef = npcRef;
        this.placementId = (placementId == null || placementId.isBlank()) ? null : placementId;
        this.preResolved = preResolved;
    }

    /**
     * A conversation stands for the character: it shows no Back, and a page an answer opens (a shop, a quest board)
     * is opened from the character, so it shows none either.
     */
    @Override
    protected boolean standsForWorld() {
        return true;
    }

    @Override
    protected void buildPage(Ref<EntityStore> ref, UICommandBuilder commandBuilder, UIEventBuilder eventBuilder,
                      Store<EntityStore> store) {
        commandBuilder.append(PAGE_TEMPLATE);
        eventBuilder.addEventBinding(CustomUIEventBindingType.Activating, "#CloseButton",
                EventData.of("Action", "close"));

        DialogueEngine engine = DialogueEngine.shared();

        // WHO this render is about: the PLAYER, never whoever opened the page. The ref argument is
        // simply what the opener handed the page manager, and every NPC-action route hands it the
        // NPC (first-party ActionOpenBarterShop does exactly that). Reading player state off it
        // would evaluate this first render against an entity that has none of the player's
        // components - quest lines read as not started, factor gates fail closed - and the options
        // that should be there would appear only after a click re-rendered through the player's own
        // ref. So resolve the player from the PlayerRef this page was built with, which is what
        // first-party BarterPage.build does for the same reason.
        Ref<EntityStore> subject = playerRef.getReference();
        Player player = subject == null ? null
                : (Player) store.getComponent(subject, Player.getComponentType());
        if (player == null) {
            subject = ref;
            player = (Player) store.getComponent(ref, Player.getComponentType());
        }
        if (player == null) {
            // Nobody to read and nobody to talk to. Still SEND something: the page manager does not
            // wrap build(), so a silent return leaves the client loading forever.
            SafeLog.warn("[dialogue] '" + dialogueId + "' opened with no reachable player - showing nothing");
            commandBuilder.set("#NodeText.TextSpans", missingText(null));
            appendFarewellRow(commandBuilder, eventBuilder, null, 0, null);
            renderToastInto(commandBuilder);
            return;
        }

        // The name header + optional annotation, both consumer-supplied (default: none). The
        // three-arg form reaches the live-entity answer when this page was opened with an NPC ref
        // in hand (world thread: it reads a component); it falls back to the id-only static walk
        // on a provider that only implements the single-arg form, or when there is no live ref.
        Message name = NpcNames.nameFor(contextNpcId, npcRef, store);
        if (name != null) {
            // The name heads the panel, its headline under the game's gold gradient (on .TextSpans, so a
            // raw or composed Message reads whole). A character with no name leaves the header hidden.
            // The option rows below are rich buttons whose #Label takes TextSpans too (ZigRichButton).
            commandBuilder.set(SPEAKER + ".Visible", true);
            commandBuilder.set(SPEAKER_NAME + ".TextSpans", name);
        }
        NpcDialogue dialogue = DialogueAssetStore.getInstance().dialogue(dialogueId);
        if (dialogue != null) {
            // The note under the name comes from the sources the CONVERSATION names, so a character
            // who never talks about quests shows none and no mod decides that for another's screen.
            Message annotation = DialogueHeaders.lineFor(dialogue, contextNpcId, subject, store);
            if (annotation != null) {
                commandBuilder.set("#ActiveQuestHint.Visible", true);
                commandBuilder.set("#HintText.TextSpans", annotation);
            }
        }
        if (dialogue == null) {
            commandBuilder.set("#NodeText.TextSpans", missingText(dialogue));
            appendFarewellRow(commandBuilder, eventBuilder, dialogue, 0, null);
            renderToastInto(commandBuilder);
            return;
        }

        // One eval context for the whole render (conditions ignore node/option, so the placeholders are fine).
        DialogueExecContext ctx = context(dialogue, currentNodeId != null ? currentNodeId : "", -1,
                subject, store, player);

        if (currentNodeId == null || dialogue.getNode(currentNodeId) == null) {
            DialogueEngine.EntryResolution entry = preResolved != null ? preResolved
                    : engine.resolveEntry(dialogue, ctx);
            preResolved = null;
            if (entry.routes()) {
                // The conversation should never have opened: its Start routes somewhere else, and a
                // page cannot hand the screen over from inside its own build. Whoever opened it went
                // around DialogueOpener, so say which fix is wanted rather than showing a dead screen.
                SafeLog.warn("[dialogue] '" + dialogueId + "' routes elsewhere at Start, but it was opened"
                        + " as a page - open conversations through DialogueOpener so the routed screen"
                        + " can take over");
            }
            currentNodeId = entry.nodeId();
            pendingEntryOnceKey = entry.onceKey();
            pendingEntryOnceFamily = entry.onceFamily();
            pendingEntryActions = entry.actions();
        }
        String nodeId = currentNodeId;
        DialogueNode node = dialogue.getNode(nodeId);
        if (node == null || nodeId == null) {
            commandBuilder.set("#NodeText.TextSpans", missingText(dialogue));
            appendFarewellRow(commandBuilder, eventBuilder, dialogue, 0, null);
            renderToastInto(commandBuilder);
            return;
        }

        setNodeText(commandBuilder, dialogue, nodeId, node);

        List<DialogueOption> options = node.getOptions();
        int row = 0;
        List<DialogueOption> renderedOptions = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) {
            DialogueOption option = options.get(i);
            if (!engine.optionAvailable(dialogue, nodeId, option, ctx)) {
                continue;
            }
            commandBuilder.append("#OptionsList", OPTION_ROW_TEMPLATE);
            String sel = "#OptionsList[" + row + "]";
            ZigRichButton.text(commandBuilder, sel + " #OptionBtn",
                    resolveOptionLabel(dialogue, nodeId, i, option));
            DialogueOptionStyle style = engine.classifyOption(option);
            applyOptionLook(commandBuilder, sel, style, themeFor(style), option.getPresentation(),
                    glyphFor(engine, option));
            eventBuilder.addEventBinding(CustomUIEventBindingType.Activating, sel + " #OptionBtn",
                    EventData.of("Action", "choose")
                            .append("Node", nodeId)
                            .append("Option", Integer.toString(i)),
                    false);
            renderedOptions.add(option);
            row++;
        }
        if (!DialogueOption.anyCloses(renderedOptions)) {
            appendFarewellRow(commandBuilder, eventBuilder, dialogue, row, nodeId);
        }
        // LAST: the toast overlay draws over the dialogue; inert unless a completion toast is live.
        renderToastInto(commandBuilder);
    }

    /**
     * Append the implicit exit row. It reports {@code farewell} rather than {@code close} because
     * taking it is a CHOICE that finishes the beat (it spends a first-visit {@code Once}), while
     * the header close button and Escape are an abandon that spends nothing.
     */
    private void appendFarewellRow(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                                   @Nullable NpcDialogue dialogue, int row, @Nullable String nodeId) {
        cmd.append("#OptionsList", OPTION_ROW_TEMPLATE);
        String sel = "#OptionsList[" + row + "]";
        ZigRichButton.text(cmd, sel + " #OptionBtn", farewellText(dialogue));
        DialogueOptionTheme theme = themeFor(DialogueOptionStyle.FAREWELL);
        applyOptionLook(cmd, sel, DialogueOptionStyle.FAREWELL, theme, null,
                DialogueOptionGlyphs.resolve(DialogueOptionStyle.FAREWELL, null, theme, null));
        EventData data = EventData.of("Action", "farewell");
        if (nodeId != null) {
            data = data.append("Node", nodeId);
        }
        events.addEventBinding(CustomUIEventBindingType.Activating, sel + " #OptionBtn", data);
    }

    /**
     * The per-player context every render and click is evaluated in. It packs NO payload of its own:
     * each mod says how to build its own through
     * {@link DialoguePayloads}, and the context asks for one by class
     * when an action or condition reaches for it. So a line belonging to any mod on the server
     * answers correctly here, whoever's character the player happens to be standing at.
     */
    @Nonnull
    private DialogueExecContext context(@Nonnull NpcDialogue dialogue, @Nonnull String nodeId,
                                        int optionIndex, @Nonnull Ref<EntityStore> ref,
                                        @Nonnull Store<EntityStore> store, @Nonnull Player player) {
        return new SimpleDialogueExecContext(store, ref, player, contextNpcId, placementId, null,
                dialogue, nodeId, optionIndex);
    }

    /** The exit row's words: this conversation's own when it authored some, else the library's. */
    @Nonnull
    private static Message farewellText(@Nullable NpcDialogue dialogue) {
        DialogueChrome chrome = dialogue == null ? null : dialogue.getChrome();
        return DialogueMessages.page(chrome == null ? null : chrome.getFarewellKey(), "farewell");
    }

    /** The nothing-to-say line, same precedence as {@link #farewellText}. */
    @Nonnull
    private static Message missingText(@Nullable NpcDialogue dialogue) {
        DialogueChrome chrome = dialogue == null ? null : dialogue.getChrome();
        return DialogueMessages.page(chrome == null ? null : chrome.getMissingKey(), "missing");
    }

    /** The data-driven {@link DialogueOptionTheme} for a style kind, or null when no layer authored it. */
    @Nullable
    private static DialogueOptionTheme themeFor(@Nonnull DialogueOptionStyle style) {
        return DialogueOptionThemeConfig.getInstance().forStyle(style);
    }

    /**
     * What leads an option's row: what the option DOES (its decisive action, never its authored
     * {@code Style}), and for an option that opens a screen, the kind of screen its destination
     * declared. {@link DialogueOptionGlyphs} holds the order.
     */
    @Nonnull
    private static DialogueOptionGlyphs.Glyph glyphFor(@Nonnull DialogueEngine engine,
                                                       @Nonnull DialogueOption option) {
        DialogueOptionStyle does = engine.actionStyle(option);
        DestinationKind kind = engine.decisiveAction(option) instanceof DialogueAction.OpenPage open
                ? Destinations.kindOf(open.getTarget()) : null;
        return DialogueOptionGlyphs.resolve(does, kind, themeFor(does), option.getPresentation());
    }

    /**
     * Paint an appended option row: its colour from its semantic {@link DialogueOptionStyle} (an
     * authored {@code Style}, else what the option does), resolved through the data-driven
     * {@link DialogueOptionTheme} (authored in {@code DialogueOptionTheme/*.json}, folded
     * {@code defaults < pack < owner}), with an explicit per-option {@link DialogueOption.Presentation}
     * colour over it; and its leading picture from {@code glyph}. The {@code style} enum is only the
     * per-leaf fail-closed fallback (used when a theme leaf, or the whole kind, is absent).
     *
     * <p>Colour precedence per state: {@code Presentation.Color} (hover/press derived) &gt; the
     * theme's {@code Color}/{@code HoverColor}/{@code PressColor} (a missing hover/press derives from
     * {@code Color}) &gt; the enum tints. Picture: an item draws as its own icon texture in
     * {@code #OptPic} (the kit's plain picture, so it shows no item tooltip and no rarity square);
     * else, or when the item has no picture, the glyph element is revealed. Glyph TEXTURES live in
     * markup - Java only flips {@code Visible}.
     */
    private static void applyOptionLook(@Nonnull UICommandBuilder cmd, @Nonnull String sel,
                                        @Nonnull DialogueOptionStyle style,
                                        @Nullable DialogueOptionTheme theme,
                                        @Nullable DialogueOption.Presentation presentation,
                                        @Nonnull DialogueOptionGlyphs.Glyph glyph) {
        // Base colours from the theme per leaf, falling back to the enum. A theme that authors only
        // Color derives hover/press from it; a theme with no Color at all uses the enum tints.
        String themeColor = theme != null ? theme.color() : null;
        String def = themeColor != null ? themeColor : style.tintDefault();
        String hov = theme != null && theme.hover() != null ? theme.hover()
                : (themeColor != null ? shade(themeColor, 0.18, true) : style.tintHovered());
        String prs = theme != null && theme.press() != null ? theme.press()
                : (themeColor != null ? shade(themeColor, 0.15, false) : style.tintPressed());

        // A per-option Presentation.Color wins over the kind theme (hover/press re-derived from it).
        String color = presentation != null ? presentation.getColor() : null;
        if (color != null && UiRetint.isSixDigitHex(color)) {
            def = color;
            hov = shade(color, 0.18, true);
            prs = shade(color, 0.15, false);
        }
        UiRetint.retintButtonStates(cmd, sel + " #OptionBtn", def, hov, prs);

        // An item's own picture, drawn plain: an item slot would show the item's tooltip and rarity
        // square, and the answer is not offering that item. One with no picture falls back to the glyph.
        if (glyph.itemId() != null
                && IconRenderer.applyPlainIcon(cmd, sel + " #OptIcon #OptPic", glyph.itemId(), null)) {
            return;
        }
        if (glyph.elementId() != null) {
            cmd.set(sel + " #OptIcon " + glyph.elementId() + ".Visible", true);
        }
    }

    /** Lighten (toward white) or darken (toward black) a {@code #rrggbb} hex by a factor in [0,1]. */
    @Nonnull
    private static String shade(@Nonnull String hex, double factor, boolean lighten) {
        try {
            int r = Integer.parseInt(hex.substring(1, 3), 16);
            int g = Integer.parseInt(hex.substring(3, 5), 16);
            int b = Integer.parseInt(hex.substring(5, 7), 16);
            r = shadeChannel(r, factor, lighten);
            g = shadeChannel(g, factor, lighten);
            b = shadeChannel(b, factor, lighten);
            return String.format(Locale.ROOT, "#%02x%02x%02x", r, g, b);
        } catch (RuntimeException e) {
            return hex;
        }
    }

    private static int shadeChannel(int c, double factor, boolean lighten) {
        double v = lighten ? c + (255 - c) * factor : c * (1 - factor);
        return Math.max(0, Math.min(255, (int) Math.round(v)));
    }

    /**
     * Set the node-text Label via {@code TextSpans} (NOT {@code .Text}). The resolved
     * translation may carry Hytale's native inline markup ({@code <color is="#hex">},
     * {@code <b>}, {@code <i>}), which the client parses PER-LOCALE on a Label's
     * {@code TextSpans} - the same mechanism vanilla item descriptions / customUI strings
     * use. Plain (markup-free) text renders unchanged. An option row's words go on its
     * {@code #OptionBtn #Label}'s {@code TextSpans} too ({@code ZigRichButton}); the row's own
     * colour comes from {@link DialogueOptionStyle} or its {@code Presentation}, never markup.
     */
    private static void setNodeText(@Nonnull UICommandBuilder cmd,
                                    @Nonnull NpcDialogue dialogue, @Nonnull String nodeId, @Nonnull DialogueNode node) {
        String conventionKey = "dialogue." + dialogue.getId() + "." + nodeId + ".text";
        Message text = DialogueMessages.resolve(node.getTextKey(), conventionKey, node.getText(),
                node.getTextArgs());
        cmd.set("#NodeText.TextSpans", text != null ? text : DialogueMessages.raw(conventionKey));
    }

    @Nonnull
    private static Message resolveOptionLabel(@Nonnull NpcDialogue dialogue,
                                              @Nonnull String nodeId, int optionIndex, @Nonnull DialogueOption option) {
        String conventionKey = "dialogue." + dialogue.getId() + "." + nodeId + ".opt." + optionIndex;
        Message label = DialogueMessages.resolve(option.getLabelKey(), conventionKey, option.getLabel());
        return label != null ? label : DialogueMessages.raw(conventionKey);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                                @Nonnull DialogueEventData data) {
        Player player = (Player) store.getComponent(ref, Player.getComponentType());

        boolean farewell = "farewell".equals(data.action);
        if (farewell) {
            // The implicit exit row: a deliberate end to the beat, so it finishes any first-visit
            // Once the same way an authored option does before closing.
            consumeFarewell(ref, store, player, data.node);
            player.getPageManager().setPage(ref, store, Page.None);
            return;
        }
        if (!"choose".equals(data.action) || data.node == null || data.option == null) {
            player.getPageManager().setPage(ref, store, Page.None);
            return;
        }

        NpcDialogue dialogue = DialogueAssetStore.getInstance().dialogue(dialogueId);
        DialogueNode node = dialogue != null ? dialogue.getNode(data.node) : null;
        int optionIndex = parseIndex(data.option);
        if (dialogue == null || node == null
                || optionIndex < 0 || optionIndex >= node.getOptions().size()) {
            player.getPageManager().setPage(ref, store, Page.None);
            return;
        }

        DialogueOption option = node.getOptions().get(optionIndex);
        DialogueExecContext ctx = context(dialogue, data.node, optionIndex, ref, store, player);

        // Re-check availability on click: state may have moved since the render, and a spent
        // one-time option must never run twice.
        if (!DialogueEngine.shared().optionAvailable(dialogue, data.node, option, ctx)) {
            // REOPEN-OK: the replies moved since the render, so the dialogue node is drawn again from its conditions, at its top
            player.getPageManager().openCustomPage(ref, store, this);
            return;
        }

        DialogueQuests quests = DialogueEngine.shared().quests();
        ParkedQuestWatch parked = ParkedQuestWatch.begin(quests, ctx);
        // The beat is done: its own Actions run first, once, then the chosen line's, then the spend.
        DialogueEngine.shared().runBeatActions(pendingEntryOnceKey, pendingEntryActions, ctx);
        DialogueActionExecutor.Outcome outcome =
                DialogueEngine.shared().executor().execute(option.getActions(), ctx);
        // Spend the entry's first-visit Once and the option's own.
        DialogueEngine.shared().consumeOnce(pendingEntryOnceKey, pendingEntryOnceFamily, dialogue,
                data.node, option, ctx);
        pendingEntryOnceKey = null;
        pendingEntryOnceFamily = null;
        pendingEntryActions = List.of();

        // A quest the actions just parked for collection is the bigger moment, and it takes the
        // screen over whatever the option itself opened, jumped to or closed: the player lands on
        // that quest with its Collect button in front of them, instead of back in a menu with no
        // sign anything happened. A quest that pays out on the spot never parks, so it never routes,
        // and a quest parked before the click is not routed to again.
        String justParked = parked.newlyParked(quests, ctx);
        if (justParked != null && openQuest(justParked, ref, store, player)) {
            return;
        }
        if (outcome.openedOtherPage()) {
            return;
        }
        if (outcome.close()) {
            player.getPageManager().setPage(ref, store, Page.None);
            return;
        }
        if (outcome.gotoNode() != null && dialogue.getNode(outcome.gotoNode()) != null) {
            currentNodeId = outcome.gotoNode();
        }
        // Nothing to raise here: whatever just finished announced its own feedback moment, and a
        // moment draws into the page that is open, so its toast is already on its way to this screen.
        // REOPEN-OK: a dialogue node, the option's next one or its own drawn again after its actions, a new view at its top
        player.getPageManager().openCustomPage(ref, store, this);
    }

    /**
     * Take the player to one quest: this character's list opened on it, through the same seam a
     * {@code Start} quest row routes by, so the two agree on what "show me this quest" opens. With
     * nothing installed to route through nothing opens and the option's own outcome stands. Guarded
     * whole for the same reason the completion hand-off is: this sits inside a click handler, and a
     * throw here would cost the player their screen over a jump.
     *
     * <p>It deliberately opens the quest LIST and not the quest's closing conversation: that beat is
     * for the moment the reward is collected, and it plays from the Collect button this lands on.
     */
    private boolean openQuest(@Nonnull String questId, @Nonnull Ref<EntityStore> ref,
                              @Nonnull Store<EntityStore> store, @Nonnull Player player) {
        try {
            Destination destination = DialogueQuestView.route(null, questId);
            if (destination == null) {
                return false;
            }
            // Opened on the PLAYER, as every page an option opens is: the click came back on their
            // own ref, and the character's entity is not something this page still holds by now.
            return Destinations.open(destination,
                    new DestinationContext(store, ref, player, null, contextNpcId, null));
        } catch (Throwable t) {
            SafeLog.warn("[dialogue] taking the player to quest '" + questId + "' failed: "
                    + t.getMessage());
            return false;
        }
    }

    /**
     * Spend a pending first-visit {@code Once} when the player leaves through the implicit
     * Farewell row. No option ran, so only the entry's own key and the beat's own actions are at stake.
     */
    private void consumeFarewell(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                                 @Nonnull Player player, @Nullable String nodeId) {
        if (pendingEntryOnceKey == null || nodeId == null) {
            pendingEntryOnceKey = null;
            pendingEntryOnceFamily = null;
            pendingEntryActions = List.of();
            return;
        }
        NpcDialogue dialogue = DialogueAssetStore.getInstance().dialogue(dialogueId);
        if (dialogue != null) {
            DialogueExecContext ctx = context(dialogue, nodeId, -1, ref, store, player);
            DialogueEngine.shared().runBeatActions(pendingEntryOnceKey, pendingEntryActions, ctx);
            DialogueEngine.shared().consumeOnce(pendingEntryOnceKey, pendingEntryOnceFamily, dialogue,
                    nodeId, null, ctx);
        }
        pendingEntryOnceKey = null;
        pendingEntryOnceFamily = null;
        pendingEntryActions = List.of();
    }

    private static int parseIndex(@Nullable String raw) {
        if (raw == null) {
            return -1;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
