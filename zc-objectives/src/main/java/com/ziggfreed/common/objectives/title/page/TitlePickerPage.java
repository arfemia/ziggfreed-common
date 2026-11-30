package com.ziggfreed.common.objectives.title.page;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.achievement.Achievement;
import com.ziggfreed.common.achievement.AchievementEngine;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.objectives.book.ObjectiveBookPage;
import com.ziggfreed.common.objectives.book.ObjectiveBookPages;
import com.ziggfreed.common.objectives.runtime.ProgressionDefaults;
import com.ziggfreed.common.objectives.title.MarkAsset;
import com.ziggfreed.common.objectives.title.MarkConfig;
import com.ziggfreed.common.objectives.title.MarkText;
import com.ziggfreed.common.objectives.title.MarkUnlocks;
import com.ziggfreed.common.objectives.title.TitleConfig;
import com.ziggfreed.common.objectives.title.TitleOwnerLayers;
import com.ziggfreed.common.objectives.title.TitleText;
import com.ziggfreed.common.objectives.title.TitleUnlocks;
import com.ziggfreed.common.objectives.title.page.TitlePickerRows.Line;
import com.ziggfreed.common.objectives.title.page.TitlePickerRows.MarkRows;
import com.ziggfreed.common.objectives.title.page.TitlePickerRows.Plan;
import com.ziggfreed.common.objectives.title.page.TitlePickerRows.Tile;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.progress.runtime.ProgressionSystem;
import com.ziggfreed.common.progress.runtime.ProgressionTexts;
import com.ziggfreed.common.quest.Quest;
import com.ziggfreed.common.quest.QuestEngine;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.ui.SettingsUiUtil;
import com.ziggfreed.common.ui.ZigRichButton;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.DetailPainter;
import com.ziggfreed.common.ui.kit.EmptyState;
import com.ziggfreed.common.ui.kit.EmptyStatePainter;
import com.ziggfreed.common.ui.kit.Hero;
import com.ziggfreed.common.ui.kit.HeroPainter;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.Progress;
import com.ziggfreed.common.ui.kit.Tick;
import com.ziggfreed.common.ui.kit.ZigStyles;
import com.ziggfreed.common.ui.kit.ZigTokens;
import com.ziggfreed.common.ui.name.PlayerDisplayNames;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.ui.route.DestinationContext;
import com.ziggfreed.common.ui.route.Destinations;
import com.ziggfreed.common.ui.toast.ToastKind;
import com.ziggfreed.common.ui.toast.ToastablePage;
import com.ziggfreed.common.util.SafeLog;

/**
 * The title picker: the preview bar saying how the player appears, the marks they hold (the signs beside a name) as
 * tiles with a Show button each (at most one shown), the titles they have earned as tiles with a Show
 * button each (at most one shown) under an "n of N" head, and every other title on offer they may see as a line
 * naming the achievement or quest that gives it and how far along they are (or that it waits on their collecting it);
 * a line opens the objective book on that achievement or quest. What it shows is the pure plan
 * {@link TitlePickerRows}; what gives a title is {@link TitleSources}.
 *
 * <p>Show shows that title, or takes it off when it is the one shown; Show none takes any off. Either writes through
 * {@code TitleUnlocks} and repaints only the tiles it moved and the preview, so the scroll position survives. Back
 * opens the destination this open was given, else goes where the consumer's {@link TitlePickerDeps} says (the
 * Settings tab by default). Every exit path sends an update or hands the screen to another page.
 */
public final class TitlePickerPage extends ToastablePage<TitlePickerEventData> {

    static final String PAGE_TEMPLATE = "Pages/ZigTitlePickerPage.ui";

    static final String TILE_TEMPLATE = "Pages/ZigTitleTile.ui";

    /** The wrapping host the earned tiles append into, flat: {@code #Earned[i]}. */
    private static final String EARNED = "#Earned";

    /** The host the not-earned lines append into. */
    private static final String NOT_EARNED = "#NotEarned";

    /** The column the held marks' tiles append into, flat: {@code #Marks[i]}. */
    private static final String MARKS = "#Marks";

    /** Between a title's name and where it comes from on a not-earned line: spacing, not words. */
    private static final String GAP = "   ";

    /** Between a mark's sign and its name on its tile: spacing, not words. */
    private static final String SPACE = " ";

    /** The earned tiles as last painted, so a press repaints only those whose state it moved. */
    private List<Tile> tiles = List.of();

    /** Title id to its tile's root. */
    private final Map<String, String> tileOf = new LinkedHashMap<>();

    /** The held marks' tiles as last painted. */
    private List<Tile> markTiles = List.of();

    /** Mark id to its tile's root. */
    private final Map<String, String> markTileOf = new LinkedHashMap<>();

    /** Where Back goes for this open, winning over the consumer's deps; null leaves Back to them. */
    @Nullable private final Destination back;

    TitlePickerPage(@Nonnull PlayerRef playerRef, @Nullable Destination back) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, TitlePickerEventData.CODEC);
        this.back = back;
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
            @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        appendTemplate(cmd);
        tileOf.clear();
        tiles = List.of();
        markTileOf.clear();
        markTiles = List.of();
        Plan plan = readPlan(ref);
        MarkRows marks = readMarks(ref);

        // The title and subtitle are the band frame's hero: the gold title, the line under the game's rule.
        HeroPainter.paint(cmd, new Hero(null, TitleText.picker("title"), null, TitleOwnerLayers.chat()
                ? TitleText.picker("subtitle_chat") : TitleText.picker("subtitle")));
        cmd.set("#Preview.TextSpans", preview());
        ZigRichButton.text(cmd, "#BackButton", TitleText.picker("back"));
        ZigRichButton.text(cmd, "#ShowNone", TitleText.picker("show_none"));
        SettingsUiUtil.bindNavigation(events);
        SettingsUiUtil.bindButton(events, "#ShowNone", "none");

        renderMarks(cmd, events, marks);
        render(cmd, events, plan, marks.shows());
        renderToastInto(cmd);
    }

    private void appendTemplate(@Nonnull UICommandBuilder cmd) {
        try {
            TitlePickerPages.resolvedDeps().theme().appendThemed(cmd, PAGE_TEMPLATE);
            return;
        } catch (Throwable t) {
            SafeLog.warn("[title] a page theme failed, so the picker renders plain: " + t.getMessage());
        }
        cmd.append(PAGE_TEMPLATE);
    }

    /** The player's titles and what gives the rest; a read that fails lists nothing rather than failing the page. */
    @Nonnull
    private Plan readPlan(@Nonnull Ref<EntityStore> ref) {
        try {
            Ref<EntityStore> own = playerEntityRef(ref);
            Store<EntityStore> ownStore = own.getStore();
            return TitlePickerRows.plan(TitleUnlocks.unlocked(ownStore, own), TitleUnlocks.active(ownStore, own),
                    TitleConfig.getInstance(), sources(ownStore, own));
        } catch (Throwable t) {
            SafeLog.warn("[title] the picker could not read the player's titles: " + t.getMessage());
            return new Plan(List.of(), List.of(), TitleConfig.Tally.NONE);
        }
    }

    /** The player's marks against what is on offer; a read that fails shows no marks rather than failing the page. */
    @Nonnull
    private MarkRows readMarks(@Nonnull Ref<EntityStore> ref) {
        try {
            Ref<EntityStore> own = playerEntityRef(ref);
            Store<EntityStore> ownStore = own.getStore();
            return TitlePickerRows.marks(MarkUnlocks.held(ownStore, own), MarkUnlocks.shown(ownStore, own),
                    MarkConfig.getInstance());
        } catch (Throwable t) {
            SafeLog.warn("[mark] the picker could not read the player's marks: " + t.getMessage());
            return new MarkRows(List.of(), TitleConfig.Tally.NONE);
        }
    }

    /**
     * What gives each title, as this player sees the achievement and quest catalogues ({@link TitleSources#first}
     * picks between the two); no source of a kind they have no record of or the owner switched off for them, since a
     * line could not open the book on it then.
     */
    @Nonnull
    private static Function<String, TitleSources.Source> sources(@Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref) {
        try {
            Subject achiever = enabled(ProgressionSystem.ACHIEVEMENT,
                    ProgressionRuntime.subjects().achievementSubject(store, ref));
            Subject quester = enabled(ProgressionSystem.QUEST, ProgressionRuntime.subjects().questSubject(store, ref));
            if (achiever == null && quester == null) {
                return titleId -> null;
            }
            AchievementEngine achievements = ProgressionRuntime.achievements();
            QuestEngine quests = ProgressionRuntime.quests();
            TitleSources index = TitleSources.of(achievements.achievements(), quests.quests());
            return titleId -> TitleSources.first(
                    achiever == null ? null : index.source(titleId, achievements, achiever),
                    quester == null ? null : index.source(titleId, quests, quester));
        } catch (Throwable t) {
            SafeLog.warn("[title] the picker could not read what gives each title: " + t.getMessage());
            return titleId -> null;
        }
    }

    /** {@code subject} while {@code system} is on for them; null when there is none or it is off. */
    @Nullable
    private static Subject enabled(@Nonnull ProgressionSystem system, @Nullable Subject subject) {
        return subject != null && ProgressionRuntime.systemEnabled(system, subject) ? subject : null;
    }

    /** "You appear as: ..." through the very seam every menu names the player by. */
    @Nonnull
    private Message preview() {
        return TitleText.picker("preview",
                PlayerDisplayNames.displayName(playerRef.getUuid(), playerRef.getUsername()));
    }

    /**
     * The marks part, above the titles: its head ("Marks (n of N)"), the line saying what a mark is, and the held marks
     * as tiles, each its sign and name with a Show button. Nothing shows on a server that offers no mark to a player
     * holding none.
     */
    private void renderMarks(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull MarkRows marks) {
        if (!marks.shows()) {
            return;
        }
        cmd.set("#MarksHead.Visible", true);
        cmd.set("#MarksHead.TextSpans", TitleText.picker("marks_count", marks.tally().earnedCount(),
                marks.tally().total()));
        cmd.set("#MarksNote.Visible", true);
        cmd.set("#MarksNote.TextSpans", marks.held().isEmpty() ? TitleText.picker("marks_none")
                : TitleText.picker("marks_note"));
        if (marks.held().isEmpty()) {
            return;
        }
        cmd.set(MARKS + ".Visible", true);
        for (int i = 0; i < marks.held().size(); i++) {
            Tile tile = marks.held().get(i);
            cmd.append(MARKS, TILE_TEMPLATE);
            String sel = MARKS + "[" + i + "]";
            markTileOf.put(tile.titleId(), sel);
            cmd.set(sel + " #Name.TextSpans", markName(tile.titleId()));
            Message flavor = MarkText.flavorOf(tile.titleId());
            if (flavor != null) {
                cmd.set(sel + " #Flavor.TextSpans", flavor);
                cmd.set(sel + " #Flavor.Visible", true);
            }
            paintTile(cmd, sel, tile.shown());
            SettingsUiUtil.bindButton(events, sel + " #Show", "mark", "Mark", tile.titleId());
        }
        markTiles = marks.held();
    }

    /** A mark's tile name: its sign, then its name ("¤ Gold Badge"). */
    @Nonnull
    private static Message markName(@Nonnull String markId) {
        MarkAsset mark = MarkConfig.getInstance().resolve(markId);
        Message sign = MarkText.sign(mark);
        Message name = MarkText.nameOf(markId, mark);
        return sign == null ? name : Msg.join(sign, Msg.raw(SPACE), name);
    }

    private void render(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull Plan plan,
            boolean marksShow) {
        if (marksShow && (plan.noneOnServer() || plan.secretsOnly())) {
            // Marks to show but no title in sight: the titles' part stays empty, the marks above it stand.
            cmd.set("#ShowNone.Visible", false);
            cmd.set("#EarnedHead.Visible", false);
            cmd.set(EARNED + ".Visible", false);
            cmd.set("#NotEarnedHead.Visible", false);
            cmd.set(NOT_EARNED + ".Visible", false);
            if (plan.secretsOnly()) {
                cmd.set("#NoneYet.Visible", true);
                cmd.set("#NoneYet.TextSpans", TitleText.picker("secret_only"));
            }
            return;
        }
        if (plan.noneOnServer() || plan.secretsOnly()) {
            // Nothing to show or earn in sight: the server offers no title, or only secret ones (R166).
            Message empty = plan.secretsOnly() ? TitleText.picker("secret_only") : TitleText.picker("none_on_server");
            cmd.set("#Body.Visible", false);
            cmd.set("#ShowNone.Visible", false);
            cmd.set("#Empty.Visible", true);
            EmptyStatePainter.paint(cmd, events, "#Empty", new EmptyState(Picture.NONE, empty, null, null), null);
            return;
        }

        boolean anyEarned = !plan.earned().isEmpty();
        cmd.set("#NoneYet.Visible", plan.noneYet());
        if (plan.noneYet()) {
            cmd.set("#NoneYet.TextSpans", TitleText.picker("none_yet"));
        }
        cmd.set("#EarnedHead.Visible", anyEarned);
        cmd.set(EARNED + ".Visible", anyEarned);
        cmd.set("#ShowNone.Visible", anyEarned);
        if (anyEarned) {
            cmd.set("#EarnedHead.TextSpans",
                    TitleText.picker("earned_count", plan.tally().earnedCount(), plan.tally().total()));
            renderTiles(cmd, events, plan.earned());
        }

        boolean anyToEarn = !plan.notEarned().isEmpty();
        // With nothing earned, the none_yet line already heads the lines.
        cmd.set("#NotEarnedHead.Visible", anyToEarn && !plan.noneYet());
        cmd.set(NOT_EARNED + ".Visible", anyToEarn);
        if (anyToEarn) {
            cmd.set("#NotEarnedHead.TextSpans", TitleText.picker("not_earned"));
            renderLines(cmd, events, plan.notEarned());
        }
    }

    private void renderTiles(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull List<Tile> earned) {
        for (int i = 0; i < earned.size(); i++) {
            Tile tile = earned.get(i);
            cmd.append(EARNED, TILE_TEMPLATE);
            String sel = EARNED + "[" + i + "]";
            tileOf.put(tile.titleId(), sel);
            cmd.set(sel + " #Name.TextSpans", TitleText.nameOf(tile.titleId()));
            Message flavor = TitleText.flavorOf(tile.titleId());
            if (flavor != null) {
                cmd.set(sel + " #Flavor.TextSpans", flavor);
                cmd.set(sel + " #Flavor.Visible", true);
            }
            paintTile(cmd, sel, tile.shown());
            SettingsUiUtil.bindButton(events, sel + " #Show", "press", "Title", tile.titleId());
        }
        tiles = earned;
    }

    /** A tile as shown or not: its Memories face (complete or default) and its button's word and look. */
    private void paintTile(@Nonnull UICommandBuilder cmd, @Nonnull String tile, boolean shown) {
        cmd.set(tile + " #FaceShown.Visible", shown);
        cmd.set(tile + " #FaceRest.Visible", !shown);
        ZigRichButton.text(cmd, tile + " #Show", shown ? TitleText.picker("on") : TitleText.picker("off"));
        ZigStyles.apply(cmd, tile + " #Show.Style",
                shown ? ZigStyles.Name.BUTTON_PRIMARY : ZigStyles.Name.BUTTON_SECONDARY, playerRef);
    }

    private static void renderLines(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull List<Line> notEarned) {
        AchievementEngine achievements = ProgressionRuntime.achievements();
        QuestEngine quests = ProgressionRuntime.quests();
        List<DetailLine> lines = new ArrayList<>(notEarned.size());
        Map<DetailLine, TitleSources.Source> opens = new IdentityHashMap<>();
        for (Line line : notEarned) {
            DetailLine detail = lineOf(line, achievements, quests);
            lines.add(detail);
            if (line.source() != null) {
                opens.put(detail, line.source());
            }
        }
        DetailPainter.lines(cmd, events, NOT_EARNED, lines, detail -> openOf(opens.get(detail)));
    }

    /** What a line's press sends: open the book on the achievement or quest it comes from; null opens nothing. */
    @Nullable
    private static EventData openOf(@Nullable TitleSources.Source source) {
        if (source == null) {
            return null;
        }
        return EventData.of("Action", "open")
                .append(source.kind() == TitleSources.Kind.QUEST ? "Quest" : "Achievement", source.id());
    }

    /**
     * A title still to earn: its name in bold, then the {@code picker.from} line (the achievement or quest that gives
     * it and the player's count toward it), or {@code picker.collect} when the title waits only on their collecting
     * it, over its picture, opening it; with no source, its name and flavor, opening nothing.
     */
    @Nonnull
    private static DetailLine lineOf(@Nonnull Line line, @Nonnull AchievementEngine achievements,
            @Nonnull QuestEngine quests) {
        Message name = Msg.bold(TitleText.nameOf(line.titleId()));
        TitleSources.Source source = line.source();
        if (source == null) {
            Message flavor = TitleText.flavorOf(line.titleId());
            return DetailLine.of(Picture.NONE, flavor == null ? name
                    : Msg.join(name, Msg.raw(GAP), Msg.color(flavor, ZigTokens.INK_MUTED)));
        }
        Message giver = ProgressionTexts.titleOrUntitled(source.id());
        Progress progress = source.progress();
        Message from = source.collect() ? TitleText.picker("collect", giver)
                : TitleText.picker("from", giver, progress.current(), progress.total());
        Picture picture = source.kind() == TitleSources.Kind.QUEST
                ? pictureOf(quests.quest(source.id())) : pictureOf(achievements.achievement(source.id()));
        return new DetailLine(picture, Msg.join(name, Msg.raw(GAP), Msg.color(from, ZigTokens.INK_MUTED)),
                null, null, Tick.NONE, source.id(), false);
    }

    /** The achievement's picture: its own, else the one its folded file names, else none. */
    @Nonnull
    private static Picture pictureOf(@Nullable Achievement achievement) {
        if (achievement == null) {
            return Picture.NONE;
        }
        String icon = achievement.icon();
        if (icon == null || icon.isBlank()) {
            icon = ProgressionDefaults.achievementIcon(achievement.id());
        }
        return Picture.item(icon);
    }

    /** The quest's own picture, else none. */
    @Nonnull
    private static Picture pictureOf(@Nullable Quest quest) {
        String icon = quest == null ? null : quest.icon();
        return icon == null || icon.isBlank() ? Picture.NONE : Picture.item(icon);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull TitlePickerEventData data) {
        try {
            Player player = store.getComponent(ref, Player.getComponentType());
            if (player == null) {
                answerNothing();
                return;
            }
            String action = data.action == null ? "" : data.action;
            switch (action) {
                case "press" -> handlePress(store, ref, data.title);
                case "mark" -> handleMark(store, ref, data.mark);
                case "none" -> handleNone(store, ref);
                case "open" -> {
                    if (data.quest != null && !data.quest.isBlank()) {
                        openBook(store, ref, player, ObjectiveBookPage.TAB_QUESTS, data.quest);
                    } else {
                        openBook(store, ref, player, ObjectiveBookPage.TAB_ACHIEVEMENTS, data.achievement);
                    }
                }
                case "back" -> {
                    if (!goBack(store, ref, player)) {
                        player.getPageManager().setPage(ref, store, Page.None);
                    }
                }
                case "close", "" -> player.getPageManager().setPage(ref, store, Page.None);
                default -> answerNothing();
            }
        } catch (Throwable t) {
            SafeLog.warn("[title] the picker could not answer '" + data.action + "': " + t.getMessage());
            answerNothing();
        }
    }

    /**
     * Follow Back: this open's own destination when it was given one, else the consumer's deps. True only when
     * something else took the screen.
     */
    private boolean goBack(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull Player player) {
        if (back != null) {
            return Destinations.open(back, DestinationContext.of(store, ref, player));
        }
        return TitlePickerPages.resolvedDeps().backGuarded(store, ref, player);
    }

    /** Show the pressed title, or take it off when it is the one shown. */
    private void handlePress(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nullable String titleId) {
        String id = key(titleId);
        if (id == null || !tileOf.containsKey(id)) {
            answerNothing();
            return;
        }
        boolean takingOff = id.equals(key(TitleUnlocks.active(store, ref)));
        TitleUnlocks.Outcome outcome = takingOff
                ? TitleUnlocks.deactivate(store, ref, playerRef)
                : TitleUnlocks.activate(store, ref, playerRef, id);
        answer(store, ref, outcome, takingOff ? TitleText.picker("cleared")
                : TitleText.picker("shown", TitleText.nameOf(id)));
    }

    /**
     * Show the pressed mark, or take it off when it is the one shown. A mark whose Requires the player does not meet
     * says so and changes nothing.
     */
    private void handleMark(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nullable String markId) {
        String id = key(markId);
        if (id == null || !markTileOf.containsKey(id)) {
            answerNothing();
            return;
        }
        boolean takingOff = id.equals(key(MarkUnlocks.shown(store, ref)));
        MarkUnlocks.Outcome outcome = takingOff
                ? MarkUnlocks.showNone(store, ref, playerRef)
                : MarkUnlocks.show(store, ref, playerRef, id);
        UICommandBuilder cmd = new UICommandBuilder();
        if (outcome.changed()) {
            List<Tile> next = TitlePickerRows.showing(markTiles, MarkUnlocks.shown(store, ref));
            for (int i = 0; i < next.size(); i++) {
                Tile tile = next.get(i);
                String sel = markTileOf.get(tile.titleId());
                if (sel != null && tile.shown() != markTiles.get(i).shown()) {
                    paintTile(cmd, sel, tile.shown());
                }
            }
            markTiles = next;
            cmd.set("#Preview.TextSpans", preview());
            showToast(ToastKind.SUCCESS, takingOff ? TitleText.picker("mark_cleared")
                    : TitleText.picker("mark_shown", MarkText.nameOf(id)));
        } else if (outcome == MarkUnlocks.Outcome.LOCKED) {
            showToast(ToastKind.ERROR, TitleText.picker("mark_locked", MarkText.nameOf(id)));
        } else if (outcome == MarkUnlocks.Outcome.NO_RECORD) {
            showToast(ToastKind.ERROR, TitleText.picker("not_kept"));
        }
        this.sendUpdate(cmd, new UIEventBuilder(), false);
    }

    /** Take off whatever title is shown; with none shown there is nothing to do. */
    private void handleNone(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        if (key(TitleUnlocks.active(store, ref)) == null) {
            answerNothing();
            return;
        }
        answer(store, ref, TitleUnlocks.deactivate(store, ref, playerRef), TitleText.picker("cleared"));
    }

    /**
     * Repaint what a write moved (the tiles whose state changed, by the single-choice rule over what is shown now,
     * and the preview) with {@code done} as its toast; a write with no record behind it says so instead.
     */
    private void answer(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull TitleUnlocks.Outcome outcome, @Nonnull Message done) {
        UICommandBuilder cmd = new UICommandBuilder();
        if (outcome.changed()) {
            List<Tile> next = TitlePickerRows.showing(tiles, TitleUnlocks.active(store, ref));
            for (int i = 0; i < next.size(); i++) {
                Tile tile = next.get(i);
                String sel = tileOf.get(tile.titleId());
                if (sel != null && tile.shown() != tiles.get(i).shown()) {
                    paintTile(cmd, sel, tile.shown());
                }
            }
            tiles = next;
            cmd.set("#Preview.TextSpans", preview());
            showToast(ToastKind.SUCCESS, done);
        } else if (outcome == TitleUnlocks.Outcome.NO_RECORD) {
            showToast(ToastKind.ERROR, TitleText.picker("not_kept"));
        }
        this.sendUpdate(cmd, new UIEventBuilder(), false);
    }

    /**
     * Open the objective book on {@code tab} at the achievement or quest a line comes from; a refusal leaves the
     * picker as it was.
     */
    private void openBook(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull Player player,
            @Nonnull String tab, @Nullable String contentId) {
        String id = contentId == null ? "" : contentId.trim();
        if (id.isEmpty() || !ObjectiveBookPages.open(tab, id, store, ref, player)) {
            answerNothing();
        }
    }

    private void answerNothing() {
        this.sendUpdate(new UICommandBuilder(), new UIEventBuilder(), false);
    }

    @Nullable
    private static String key(@Nullable String titleId) {
        return titleId == null || titleId.isBlank() ? null : titleId.trim().toLowerCase(Locale.ROOT);
    }
}
