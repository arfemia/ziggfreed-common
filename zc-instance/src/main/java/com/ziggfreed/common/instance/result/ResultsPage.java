package com.ziggfreed.common.instance.result;

import java.util.ArrayList;
import java.util.List;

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

import com.ziggfreed.common.loot.reward.RewardChip;
import com.ziggfreed.common.ui.UiRetint;
import com.ziggfreed.common.ui.UiText;
import com.ziggfreed.common.ui.ZigRichButton;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.TilePainter;
import com.ziggfreed.common.ui.kit.ZigTokens;
import com.ziggfreed.common.ui.name.PlayerDisplayNames;
import com.ziggfreed.common.ui.toast.ToastKind;
import com.ziggfreed.common.ui.toast.ToastSpec;
import com.ziggfreed.common.ui.toast.ToastablePage;
import com.ziggfreed.common.util.NumberFormatter;

/**
 * The generic end-of-game results screen (the user's primary ask). Rendered from a
 * {@link MatchResult} snapshot the consumer builds at its resolve choke-point: an outcome
 * header (tinted by {@link ResultKind}), the team-grouped per-player score breakdown (the
 * viewer highlighted, MVP/medal tinted), the viewer's score-column breakdown, the granted
 * / pending rewards as the kit's reward cards ({@link TilePainter#rewardCards}), and footer CTAs (View Leaderboard /
 * Play Again / Close). Every colour it pushes is a kit token ({@link ZigTokens}).
 *
 * <p>Consumer policy (the chrome {@link ResultsMessages}, the {@link ResultsActions}
 * footer handlers) is supplied through {@link ResultsPageDeps}; the page is mod-agnostic.
 * Non-blocking by design - the player may dismiss it and the consumer's normal eject runs.
 * Every {@code handleDataEvent} exit path sends a response.
 */
public class ResultsPage extends ToastablePage<ResultsEventData> {

    private static final String PAGE_TEMPLATE = "Pages/ZigResultsPage.ui";
    private static final String ROW_TEMPLATE = "Pages/ZigResultRow.ui";

    private final MatchResult result;
    private final ResultsPageDeps deps;
    /** When set, the page is a forward-looking PREVIEW: this note replaces the reward strip (nothing granted yet). */
    @Nullable private final Message rewardsPreviewNote;
    /** Flipped once the viewer presses Claim: hides the claim button, shows the claimed/pending note on the repaint. */
    private boolean claimed = false;
    /** Whether the last claim delivered everything (false = some reward held for a later claim - full inventory). */
    private boolean claimAllSucceeded = false;
    /** True once a build appended the page's document, so an in-place repaint names only ids it holds. */
    private boolean built = false;

    public ResultsPage(@Nonnull PlayerRef playerRef, @Nonnull MatchResult result, @Nonnull ResultsPageDeps deps) {
        this(playerRef, result, deps, null);
    }

    /**
     * Preview overload: when {@code rewardsPreviewNote} is non-null the page renders that note in place of
     * the reward strip and skips the granted-rewards toast - the in-instance preview shown BEFORE the
     * consumer grants the rewards on its return path. A {@code null} note is the normal granted open.
     */
    public ResultsPage(@Nonnull PlayerRef playerRef, @Nonnull MatchResult result, @Nonnull ResultsPageDeps deps,
                       @Nullable Message rewardsPreviewNote) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, ResultsEventData.CODEC);
        this.result = result;
        this.deps = deps;
        this.rewardsPreviewNote = rewardsPreviewNote;
    }

    @Override
    protected void buildPage(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
                      @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        ResultsMessages t = deps.text();
        cmd.append(PAGE_TEMPLATE);
        built = true;
        events.addEventBinding(CustomUIEventBindingType.Activating, "#CloseButton", EventData.of("Action", "close"));

        // Every label goes on its .TextSpans, the sink that fills a consumer line's parameters (a .Text prints
        // "{0}" as written), and so does every button's #Label below: each button is a ZigRichButton.
        cmd.set("#OutcomeTitle.TextSpans", t.outcomeTitle(result.kind()));
        cmd.set("#OutcomeTitle.Style.TextColor", outcomeColor(result.kind()));
        cmd.set("#Duration.TextSpans", t.duration(result.durationSeconds()));

        // Team-grouped per-player rows: a team's line in the head ink, the MVP in gold, the viewer's own row on the
        // kit's warm selected row with the name white, everyone else in the strong ink (every one a kit token).
        boolean multiTeam = result.teams().size() > 1;
        int row = 0;
        PlayerResultRow viewerRow = null;
        for (TeamResult team : result.teams()) {
            if (multiTeam && team.teamLabel() != null) {
                appendRow(cmd, row++, team.teamLabel(), t.teamTotal(team.teamTotal()), ZigTokens.INK_SECTION);
            }
            for (PlayerResultRow pr : team.rows()) {
                if (pr.isViewer()) {
                    viewerRow = pr;
                }
                // The name is the library's display name (a Message, so setCell puts it on TextSpans);
                // the score is plain locale-neutral data.
                String color = pr.isMvp() ? ZigTokens.ACCENT
                        : (pr.isViewer() ? ZigTokens.INK_BRIGHT : ZigTokens.INK_STRONG);
                String sel = appendRow(cmd, row++, PlayerDisplayNames.displayName(pr.uuid(), null),
                        NumberFormatter.grouped(pr.primaryScore()), color);
                if (pr.isViewer()) {
                    UiRetint.fill(cmd, sel, ZigTokens.SURFACE_ROW_SELECTED);
                }
            }
        }

        // Viewer's point-breakdown (how the score was earned).
        cmd.set("#BreakdownTitle.TextSpans", t.breakdownTitle());
        if (viewerRow != null) {
            int b = 0;
            for (ScoreColumn col : viewerRow.columns()) {
                cmd.append("#BreakdownList", ROW_TEMPLATE);
                String sel = "#BreakdownList[" + b++ + "]";
                setCell(cmd, sel + " #Cell1", col.label());      // localized label -> TextSpans
                setCell(cmd, sel + " #Cell2", col.formatted());  // formatted number -> .Text
            }
        }

        // Viewer's run-stats breakdown (raw per-run activity, a second section below the points).
        cmd.set("#StatsTitle.TextSpans", t.statsTitle());
        if (viewerRow != null) {
            int s = 0;
            for (ScoreColumn col : viewerRow.statColumns()) {
                cmd.append("#StatsList", ROW_TEMPLATE);
                String sel = "#StatsList[" + s++ + "]";
                setCell(cmd, sel + " #Cell1", col.label());
                setCell(cmd, sel + " #Cell2", col.formatted());
            }
        }

        // Reward strip: a preview note (in-instance), the no-spoils line, or the claimable spoils as the kit's reward
        // cards (an item on its quality's slot art with its own tooltip, anything else the gold card), none of them
        // bound. Nothing is granted on render - the player presses Claim (a manual claim, full-inventory guarded).
        cmd.set("#RewardsTitle.TextSpans", t.rewardsTitle());
        List<RewardChip> chips = result.rewards();
        boolean cards = rewardsPreviewNote == null && !chips.isEmpty();
        cmd.set("#RewardScroll.Visible", cards);
        if (rewardsPreviewNote != null) {
            cmd.set("#NoRewards.Visible", true);
            cmd.set("#NoRewards.TextSpans", rewardsPreviewNote);
        } else if (chips.isEmpty()) {
            cmd.set("#NoRewards.Visible", true);
            cmd.set("#NoRewards.TextSpans", t.noRewards());
        } else {
            List<DetailLine> lines = new ArrayList<>(chips.size());
            for (RewardChip chip : chips) {
                lines.add(DetailLine.reward(chip, null)); // composite Message (name + amount) -> TextSpans
            }
            TilePainter.rewardCards(cmd, events, "#RewardList", lines, line -> null);
            if (claimed) {
                paintClaimedNote(cmd, t);
            }
        }

        // Claim button (overworld, unclaimed spoils only) + footer CTAs.
        ResultsActions actions = deps.actions();
        if (rewardsPreviewNote == null && actions != null && !claimed && !chips.isEmpty()) {
            cmd.set("#ClaimBtn.Visible", true);
            ZigRichButton.text(cmd, "#ClaimBtn", t.claimButton());
            events.addEventBinding(CustomUIEventBindingType.Activating, "#ClaimBtn", EventData.of("Action", "claim"));
        }
        if (actions != null && result.leaderboardBucket() != null) {
            cmd.set("#ViewLbBtn.Visible", true);
            ZigRichButton.text(cmd, "#ViewLbBtn", t.viewLeaderboardButton());
            events.addEventBinding(CustomUIEventBindingType.Activating, "#ViewLbBtn", EventData.of("Action", "leaderboard"));
        }
        if (actions != null && actions.offersPlayAgain()) {
            cmd.set("#PlayAgainBtn.Visible", true);
            ZigRichButton.text(cmd, "#PlayAgainBtn", t.playAgainButton());
            events.addEventBinding(CustomUIEventBindingType.Activating, "#PlayAgainBtn", EventData.of("Action", "again"));
        }

        renderToastInto(cmd); // LAST: the toast overlay draws on top of the page content.
    }

    /**
     * After a claim, the note in the (now-hidden) Claim button's place: the done tone = all delivered, the collect
     * tone = some held for a later claim (a full inventory at claim time).
     */
    private void paintClaimedNote(@Nonnull UICommandBuilder cmd, @Nonnull ResultsMessages t) {
        cmd.set("#PendingNote.Visible", true);
        cmd.set("#PendingNote.TextSpans", claimAllSucceeded ? t.claimedNote() : t.pendingNote());
        cmd.set("#PendingNote.Style.TextColor",
                claimAllSucceeded ? ZigTokens.TONE_DONE_TEXT : ZigTokens.TONE_COLLECT_TEXT);
    }

    /**
     * A claim repaints in place: the Claim button hides and the note takes its place, as a build in the claimed state
     * paints them, so every list on the page keeps its scroll. Reopens instead while no build has appended the
     * document.
     */
    @Override
    protected boolean repaintInPlace(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                                     @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        if (!built) {
            return false;
        }
        cmd.set("#ClaimBtn.Visible", false);
        if (claimed && rewardsPreviewNote == null && !result.rewards().isEmpty()) {
            paintClaimedNote(cmd, deps.text());
        }
        return true;
    }

    @Nonnull
    private String appendRow(@Nonnull UICommandBuilder cmd, int row, @Nonnull Object cell1,
                             @Nonnull Object cell2, @Nonnull String cell1Color) {
        cmd.append("#ResultsList", ROW_TEMPLATE);
        String sel = "#ResultsList[" + row + "]";
        setCell(cmd, sel + " #Cell1", cell1);
        cmd.set(sel + " #Cell1.Style.TextColor", cell1Color);
        setCell(cmd, sel + " #Cell2", cell2);
        return sel;
    }

    /**
     * Set a cell's text from a plain String (locale-neutral data -> {@code .Text}) or a Message
     * (localized -> {@code .TextSpans}). A Label's {@code .Text} is a client String property that
     * cannot construct from a raw/composite Message object (it aborts the whole CustomUI update);
     * {@code TextSpans} is the Message sink (the dialogue-page pattern).
     */
    private static void setCell(@Nonnull UICommandBuilder cmd, @Nonnull String elem, @Nonnull Object value) {
        if (value instanceof Message m) {
            cmd.set(elem + ".TextSpans", m);
        } else {
            UiText.setText(cmd, elem + ".Text", String.valueOf(value));
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                                @Nonnull ResultsEventData data) {
        Player player = (Player) store.getComponent(ref, Player.getComponentType());
        if (player == null) {
            // Nobody to answer for: still answer, so the client never waits on its click.
            sendUpdate(new UICommandBuilder(), new UIEventBuilder(), false);
            return;
        }
        ResultsActions actions = deps.actions();
        String action = data.action == null ? "" : data.action;
        if (actions != null && "claim".equals(action)) {
            ResultsActions.Claimed press = actions.claim(ref, store);
            claimed = true;
            claimAllSucceeded = press.allClaimed();
            // Repaint in the claimed state (button gone, note shown), in place. The press's own toast (what landed)
            // shows as the Claims tab's does; without one, prime the page's line so the repaint carries it.
            if (press.toast() != null) {
                showToast(press.toast());
            } else {
                primeToast(ToastSpec.of(ToastKind.REWARD,
                        press.allClaimed() ? deps.text().claimedNote() : deps.text().pendingNote()));
            }
            refresh(ref, store);
            return;
        }
        if (actions != null && "leaderboard".equals(action)) {
            actions.viewLeaderboard(ref, store, result.leaderboardBucket());
            return; // the handler owns the next page
        }
        if (actions != null && actions.offersPlayAgain() && "again".equals(action)) {
            actions.playAgain(ref, store);
            return;
        }
        player.getPageManager().setPage(ref, store, Page.None);
    }

    /**
     * The outcome's colour on the display title, off the kit's tokens: a win in the title's gold, a loss in the
     * danger tone, a draw in the body ink, an abort in the muted ink.
     */
    @Nonnull
    private static String outcomeColor(@Nonnull ResultKind kind) {
        return switch (kind) {
            case WIN -> ZigTokens.MARK_LIT;
            case LOSS -> ZigTokens.TONE_DANGER_TEXT;
            case DRAW -> ZigTokens.INK_BODY;
            case ABORT -> ZigTokens.INK_MUTED;
        };
    }
}
