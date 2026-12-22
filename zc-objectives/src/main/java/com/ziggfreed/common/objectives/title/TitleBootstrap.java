package com.ziggfreed.common.objectives.title;

import javax.annotation.Nonnull;

import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.loot.reward.RewardChips;
import com.ziggfreed.common.loot.reward.RewardKinds;
import com.ziggfreed.common.objectives.title.command.ZigMarkCommand;
import com.ziggfreed.common.objectives.title.command.ZigTitleCommand;
import com.ziggfreed.common.objectives.title.page.TitleDestinations;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.playerdata.ZigPlayerRecordsRestoredEvent;
import com.ziggfreed.common.track.event.ZigTrackChangedEvent;
import com.ziggfreed.common.ui.form.OwnerFormAudits;
import com.ziggfreed.common.ui.name.PlayerDisplayNames;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * Wires the title surface at plugin {@code setup()}, right after the entity module registers the
 * record: the {@code Titles} destination ({@link TitleDestinations}, before any asset decodes), the
 * {@code Title} reward kind, its chip reading and the {@code /zigtitle} family, the two
 * title factors ({@link TitleFactors}), the login payout of changes queued for offline players
 * ({@link TitleQueue}) one beat before the login pass that hands over the titles earned achievements
 * and collected quests owe ({@link TitleBackfill}), a title per prestige rank of each track landing with its prestige
 * and handed over again at each ready ({@link PrestigeTitles}), the titles' contribution to the display-name seam, so a menu shows a
 * player's title beside their name, and the chat listener ({@link TitleChat}), which shows it in chat
 * only while a server owner switches that on. This module hosts it because it sees every end being
 * joined (the record, the reward vocabulary, the notice engine). Registration only:
 * {@code RootRegistrationOnlyTest} scans every {@code *Bootstrap}.
 */
@Internal
public final class TitleBootstrap {

    private TitleBootstrap() {
    }

    /**
     * Seed the destination, register the kind, contribute its chip and the factors, register the command
     * family, the queue's payout and the login pass, contribute to the name seam and listen on chat.
     */
    public static void registerTitles(@Nonnull PluginBase plugin) {
        try {
            TitleDestinations.register();
        } catch (Throwable t) {
            SafeLog.warn("[title] could not seed the Titles destination; a file opening it fails to load this boot",
                    t);
        }
        try {
            TitleRewardKind.registerInto(RewardKinds.shared());
            RewardChips.contribute(TitleChipReading.source());
            plugin.getCommandRegistry().registerCommand(new ZigTitleCommand());
        } catch (Throwable t) {
            SafeLog.warn("[title] could not wire the Title reward kind and the /zigtitle family;"
                    + " a title reward reads as an unregistered kind this boot", t);
        }
        try {
            MarkRewardKind.registerInto(RewardKinds.shared());
            plugin.getCommandRegistry().registerCommand(new ZigMarkCommand());
            OwnerFileBindings.register(MarkOwnerLayers.binding());
            OwnerFormAudits.register(MarkValidator.FORM_AUDIT, MarkValidator::auditForcingBuild);
            plugin.getEventRegistry().registerGlobal(EventPriority.LATE, ZigPlayerRecordsRestoredEvent.class,
                    MarkUnlocks::onRecordsRestored);
        } catch (Throwable t) {
            SafeLog.warn("[mark] could not wire the Mark reward kind, the /zigmark family and the Marks screen;"
                    + " a mark reward reads as an unregistered kind this boot", t);
        }
        try {
            TitleFactors.contribute();
        } catch (Throwable t) {
            SafeLog.warn("[title] could not contribute the title factors; a condition on a title stays shut"
                    + " this boot", t);
        }
        try {
            plugin.getEventRegistry().registerGlobal(TitleQueue.READY_PRIORITY, PlayerReadyEvent.class,
                    TitleQueue::onPlayerReady);
        } catch (Throwable t) {
            SafeLog.warn("[title] could not register the payout of queued title changes; they wait for the"
                    + " next boot", t);
        }
        try {
            plugin.getEventRegistry().registerGlobal(EventPriority.LATE, PlayerReadyEvent.class,
                    TitleBackfill::onPlayerReady);
        } catch (Throwable t) {
            SafeLog.warn("[title] could not register the login title pass; a title an earned achievement"
                    + " owes waits for the next boot", t);
        }
        try {
            plugin.getEventRegistry().registerGlobal(EventPriority.LATE, PlayerReadyEvent.class,
                    PrestigeTitles::onPlayerReady);
            plugin.getEventRegistry().registerGlobal(ZigTrackChangedEvent.class, PrestigeTitles::onTrackChanged);
            plugin.getEventRegistry().registerGlobal(ZigPlayerRecordsRestoredEvent.class,
                    PrestigeTitles::onRecordsRestored);
        } catch (Throwable t) {
            SafeLog.warn("[title] could not register the prestige titles; a prestige pays its title at the next"
                    + " boot", t);
        }
        try {
            PlayerDisplayNames.contribute(TitleDisplay.OWNER, TitleDisplay.ORDER, TitleDisplay.contribution());
            PlayerDisplayNames.contribute(MarkDisplay.OWNER, MarkDisplay.ORDER, MarkDisplay.CONTRIBUTION);
        } catch (Throwable t) {
            SafeLog.warn("[title] could not contribute to the display-name seam, so menus show names without"
                    + " titles this boot", t);
        }
        try {
            TitleChat.register(plugin);
        } catch (Throwable t) {
            SafeLog.warn("[title] could not listen on chat, so a chat line shows no title this boot", t);
        }
    }
}
