package com.ziggfreed.common.instance.hub;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.builtin.instances.config.InstanceWorldConfig;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.WorldConfig;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.instance.world.InstanceWorlds;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.util.ZigScheduler;

/**
 * An open hub copy at a season's edge. A copy is laid out once, so one that is never empty would keep a season's
 * dressing after it ends (or miss one that began). When the calendar changes, each open copy whose dressings are not
 * those a copy opening now would wear ({@link HubDressings}) is closed: everyone in it is told in one line, and
 * {@link #WARNING_SECONDS} later, if its dressings still differ, the engine removes it and sends each player back to
 * where they came in, so the next way in opens a fresh copy. A copy whose dressings are the same is left alone, and
 * one already told is not told again.
 *
 * <p>Only a real copy is ever closed ({@link #isCopy(World)}): a server owner may run a permanent world of their own on
 * the hub's generator, and that one stays.
 *
 * <p>The calendar's tick asks ({@code CalendarSweepBootstrap}, in the module that sees both), and a copy asks once for
 * itself as it starts, since one still being laid out at the tick may have read the season just gone; nothing here
 * polls. Someone who enters a copy waiting to close is told the same line.
 */
@Internal
public final class HubRefresh {

    /** The instance template every hub copy is spawned from. */
    static final String TEMPLATE = "ZiggfreedCommon_Hub";

    /** The line everyone in a copy about to close is told. */
    public static final String WARNING_KEY = "ziggfreedcommon.hub.redecorating";

    /** How long they have between the line and the close; the line says within a minute. */
    static final long WARNING_SECONDS = 60L;

    /** The copies told and waiting to close, each by its own plan (a copy's world name is reused by the next). */
    private static final Set<HubPlan> CLOSING = ConcurrentHashMap.newKeySet();

    private HubRefresh() {
    }

    /** A calendar event, a run or a condition, began or ended. Callable from any thread; never throws. */
    public static void onCalendarChange() {
        try {
            Universe universe = Universe.get();
            if (universe == null) {
                return;
            }
            for (World world : new ArrayList<>(universe.getWorlds().values())) {
                check(world);
            }
        } catch (Throwable t) {
            SafeLog.warn("[hub] the open hub copies could not be checked after a calendar change; one keeps its "
                    + "dressings until it empties", t);
        }
    }

    /** A world started: a hub copy whose season changed while it was being laid out is remade. Never throws. */
    public static void onWorldStart(@Nonnull StartWorldEvent event) {
        try {
            check(event.getWorld());
        } catch (Throwable t) {
            SafeLog.warn("[hub] a hub copy's dressings could not be checked as it started", t);
        }
    }

    /** A player is in: one who entered a copy waiting to close is told it will. Never throws. */
    public static void onPlayerReady(@Nonnull PlayerReadyEvent event) {
        if (CLOSING.isEmpty()) {
            return;
        }
        try {
            Ref<EntityStore> ref = event.getPlayerRef();
            World world = ref == null ? null : ref.getStore().getExternalData().getWorld();
            HubPlan plan = planOf(world);
            if (plan != null && CLOSING.contains(plan) && outdated(plan)) {
                world.execute(() -> {
                    PlayerRef player = ref.isValid() ? PlayerAccess.playerRef(ref.getStore(), ref) : null;
                    if (player != null) {
                        player.sendMessage(Msg.key(WARNING_KEY));
                    }
                });
            }
        } catch (Throwable t) {
            SafeLog.fine("[hub] a player entering a hub copy about to close could not be told: " + t.getMessage());
        }
    }

    /**
     * Is {@code world} a hub copy the engine spawned from the hub's template and deletes as it closes? A world an
     * owner made on the hub's generator, or the template opened for editing, is neither.
     */
    static boolean isCopy(@Nullable World world) {
        if (ZigHubWorldGenProvider.of(world) == null) {
            return false;
        }
        WorldConfig config = world.getWorldConfig();
        InstanceWorldConfig instance = InstanceWorldConfig.get(config);
        return isCopy(instance == null ? null : instance.getInstanceName(), config.isDeleteOnRemove());
    }

    /**
     * The pure core of {@link #isCopy(World)}.
     *
     * @param spawnedFrom    the template the engine recorded as it spawned the world, or null when it spawned none
     * @param deleteOnRemove whether the world's folder goes with it
     */
    static boolean isCopy(@Nullable String spawnedFrom, boolean deleteOnRemove) {
        return deleteOnRemove && TEMPLATE.equalsIgnoreCase(spawnedFrom);
    }

    /** Warn and close {@code world} when it is a laid-out copy wearing other dressings than a new one would. */
    private static void check(@Nullable World world) {
        HubPlan plan = planOf(world);
        if (plan != null && outdated(plan) && CLOSING.add(plan)) {
            warnThenClose(world, plan);
        }
    }

    /** The plan of a hub copy; null for any other world, or while the copy is still being laid out. */
    @Nullable
    private static HubPlan planOf(@Nullable World world) {
        ZigHubWorldGenProvider hub = isCopy(world) ? ZigHubWorldGenProvider.of(world) : null;
        return hub == null ? null : hub.laidOut();
    }

    private static boolean outdated(@Nonnull HubPlan plan) {
        return outdated(plan.isBare(), plan.dressings(), HubDressings.wornNow());
    }

    /**
     * Would a new copy wear other dressings ({@code now}) than this one ({@code worn})? Never for a {@code bare} copy:
     * its districts could not be read, so the next would open the same way and be closed again.
     */
    static boolean outdated(boolean bare, @Nonnull List<HubDressings.Dressing> worn,
            @Nonnull List<HubDressings.Dressing> now) {
        return !bare && HubDressings.differ(worn, now);
    }

    private static void warnThenClose(@Nonnull World world, @Nonnull HubPlan plan) {
        try {
            ZigScheduler.schedule(() -> closeIfOutdated(world, plan), WARNING_SECONDS, TimeUnit.SECONDS);
        } catch (RejectedExecutionException stopping) {
            // The library is shutting down, and the server closes every copy as it stops.
            CLOSING.remove(plan);
            return;
        }
        SafeLog.info("[hub] the hub's dressings changed: its open copy closes in " + WARNING_SECONDS + " seconds");
        try {
            world.execute(() -> tell(world));
        } catch (RuntimeException stopping) {
            SafeLog.fine("[hub] a hub copy about to close takes no more tasks: it is already stopping");
        }
    }

    private static void closeIfOutdated(@Nonnull World world, @Nonnull HubPlan plan) {
        CLOSING.remove(plan);
        if (outdated(plan)) {
            InstanceWorlds.removeOffThread(world);
        }
    }

    private static void tell(@Nonnull World world) {
        Message line = Msg.key(WARNING_KEY);
        for (PlayerRef player : world.getPlayerRefs()) {
            if (player != null) {
                player.sendMessage(line);
            }
        }
    }
}
