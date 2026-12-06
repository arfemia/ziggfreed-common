package com.ziggfreed.common.almanac.page;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.almanac.AlmanacCalendar;
import com.ziggfreed.common.almanac.AlmanacKeys;
import com.ziggfreed.common.almanac.AlmanacSwitch;
import com.ziggfreed.common.almanac.OccurrenceAlmanacCalendar;
import com.ziggfreed.common.almanac.asset.AlmanacEntryAsset;
import com.ziggfreed.common.almanac.asset.AlmanacEntryConfig;
import com.ziggfreed.common.almanac.view.AlmanacLines;
import com.ziggfreed.common.almanac.view.AlmanacView;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.util.SafeLog;

/**
 * The way in to {@link AlmanacPage}, for the command, the destination and a consumer's own menu, the
 * answer a menu tile asks first (is there an Almanac to offer at all), and the line it may show while a
 * season runs. World thread.
 */
public final class AlmanacPages {

    private AlmanacPages() {
    }

    /** True while the Almanac is switched on and at least one page is listed: a season, or a standing page. */
    public static boolean available() {
        return available(OccurrenceAlmanacCalendar.INSTANCE);
    }

    static boolean available(@Nonnull AlmanacCalendar calendar) {
        if (!AlmanacSwitch.isOn()) {
            return false;
        }
        Map<String, AlmanacEntryAsset> pages = AlmanacEntryConfig.getInstance().all();
        return !AlmanacView.seasons(pages, calendar).isEmpty() || !AlmanacView.standing(pages).isEmpty();
    }

    /**
     * Does the Almanac list the page {@code pageId} (a season's calendar event id, or a standing page's own id), any
     * case: switched on, the page there and switched on, and a season's event answered for by the calendar? Its
     * {@code Requires} is not asked of anybody, so a page listed here may still be shut to one player. For a consumer
     * that opens the Almanac on its own page and would rather say so than open another one: a block whose page an owner
     * switched off. False when the read fails.
     */
    public static boolean lists(@Nullable String pageId) {
        try {
            return lists(pageId, OccurrenceAlmanacCalendar.INSTANCE);
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean lists(@Nullable String pageId, @Nonnull AlmanacCalendar calendar) {
        if (pageId == null || pageId.isBlank() || !AlmanacSwitch.isOn()) {
            return false;
        }
        Map<String, AlmanacEntryAsset> pages = AlmanacEntryConfig.getInstance().all();
        String wanted = AlmanacKeys.normalize(pageId);
        for (AlmanacView.Standing standing : AlmanacView.standing(pages)) {
            if (standing.pageId().equals(wanted)) {
                return true;
            }
        }
        for (AlmanacView.Season season : AlmanacView.seasons(pages, calendar)) {
            if (season.eventId().equals(wanted)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Is {@code pageId} a page the Almanac would list but for its rolls: there, switched on, written
     * {@code OnlyWithNames}, and naming nobody yet? For a consumer's own way in (a plaque) to say why it opens nothing,
     * apart from a page an owner switched off. False when the Almanac is off, or the read fails.
     */
    public static boolean waitsForNames(@Nullable String pageId) {
        if (pageId == null || pageId.isBlank() || !AlmanacSwitch.isOn()) {
            return false;
        }
        try {
            String wanted = AlmanacKeys.normalize(pageId);
            for (Map.Entry<String, AlmanacEntryAsset> entry : AlmanacEntryConfig.getInstance().all().entrySet()) {
                AlmanacEntryAsset page = entry.getValue();
                if (page != null && AlmanacKeys.normalize(entry.getKey()).equals(wanted)) {
                    return page.isEnabled() && !AlmanacView.namesSomebodyIfAsked(page);
                }
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * The one rule a menu tab or a hub tile asks: the Almanac is on and lists a season, the owner shows
     * the tab, and, when it is shown only while a season runs, one is running. A failing read hides it.
     */
    public static boolean menuTabVisible() {
        try {
            return menuTabVisible(OccurrenceAlmanacCalendar.INSTANCE);
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean menuTabVisible(@Nonnull AlmanacCalendar calendar) {
        boolean listed = available(calendar);
        boolean live = listed && AlmanacView.anySeasonLive(AlmanacEntryConfig.getInstance().all(), calendar);
        return AlmanacMenuTab.visible(listed, AlmanacMenuTab.knobs(), live);
    }

    /**
     * The line a consumer's tile shows while a season runs, "Hallow's Eve is on now": it names every season on
     * now, in list order (one, two, or the first and how many more). Null while none runs, while the Almanac is
     * off, or when the read fails: the tile then keeps its own line.
     */
    @Nullable
    public static Message headline() {
        try {
            return headline(OccurrenceAlmanacCalendar.INSTANCE);
        } catch (Throwable t) {
            return null;
        }
    }

    @Nullable
    static Message headline(@Nonnull AlmanacCalendar calendar) {
        if (!AlmanacSwitch.isOn()) {
            return null;
        }
        List<AlmanacView.Season> live = new ArrayList<>();
        for (AlmanacView.Season season : AlmanacView.seasons(AlmanacEntryConfig.getInstance().all(), calendar)) {
            if (season.live()) {
                live.add(season);
            }
        }
        return AlmanacLines.headline(live);
    }

    /**
     * The season on now that a consumer's tile and the menu tab's second line name: the first one on, in the
     * order the Almanac lists them (the one it opens on). Null while none runs, and while the Almanac is off.
     */
    @Nullable
    static AlmanacView.Season seasonOnNow(@Nonnull AlmanacCalendar calendar) {
        if (!AlmanacSwitch.isOn()) {
            return null;
        }
        for (AlmanacView.Season season : AlmanacView.seasons(AlmanacEntryConfig.getInstance().all(), calendar)) {
            if (season.live()) {
                return season;
            }
        }
        return null;
    }

    /**
     * Open the Almanac for {@code player}, on {@code eventId}'s season when it is listed (else the one
     * on now, else the first). Opened on the PLAYER's own ref, since the page reads their record. False
     * when it is switched off, when a handle is missing, or when the page manager refused.
     */
    public static boolean open(@Nullable String eventId, @Nullable Store<EntityStore> store,
            @Nullable Ref<EntityStore> ref, @Nullable Player player) {
        if (!AlmanacSwitch.isOn() || store == null || ref == null || player == null) {
            return false;
        }
        PlayerRef playerRef = PlayerAccess.playerRef(store, ref);
        if (playerRef == null) {
            SafeLog.fine("[almanac] the Almanac was asked for by an entity that is not a player");
            return false;
        }
        try {
            player.getPageManager().openCustomPage(ref, store, new AlmanacPage(playerRef, eventId));
            return true;
        } catch (Throwable t) {
            SafeLog.warn("[almanac] the Almanac failed to open", t);
            return false;
        }
    }
}
