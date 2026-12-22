package com.ziggfreed.common.repair;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.event.events.BootEvent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * Registers the repair kit's page ({@link RepairKitPage}) at plugin {@code setup()} over the game's own {@code ItemRepair}
 * page id: the codec map replaces the id's entry, so every kit that names it (the game's four and any mod's) opens the
 * library's page, and the kit files stay the game's. Registration only.
 *
 * <p>What can go wrong, and what then happens. If the page class cannot link against the installed game (an update
 * changed {@code ItemRepairPage}), the id is left to the game's own page and one warning says so at boot; if it links at
 * boot but fails later, the supplier opens the game's own page and says so once. If another mod registers the same id
 * after this plugin, its page wins and the repair stats do nothing: a boot check ({@code BootEvent}) says so once, naming
 * the class that holds the id. With both stats at 0 the page lists, prices and repairs exactly as the game's own does
 * (the penalty times one, no kit handed back). A failed registration of the codec itself rethrows (R700).
 */
@Internal
public final class RepairBootstrap {

    private RepairBootstrap() {
    }

    /** Call once from plugin {@code setup()}, before any asset decodes. */
    public static void install(@Nonnull PluginBase plugin) {
        try {
            ClassLoader loader = RepairBootstrap.class.getClassLoader();
            Class.forName(RepairKitPage.class.getName(), true, loader);
            Class.forName(RepairKitPage.Supplier.class.getName(), true, loader);
        } catch (Throwable t) {
            SafeLog.warn("[repair] the library's repair page does not fit this game version, so repair kits keep the "
                    + "game's own page and RepairKeep and RepairSpare do nothing: " + t);
            return;
        }
        try {
            plugin.getCodecRegistry(OpenCustomUIInteraction.PAGE_CODEC).register(RepairKitPage.PAGE_ID,
                    RepairKitPage.Supplier.class, RepairKitPage.Supplier.CODEC);
            plugin.getEventRegistry().register(BootEvent.class, ev -> checkHolder());
        } catch (Throwable t) {
            throw new IllegalStateException("[repair] could not register the repair kit page", t);
        }
    }

    /** Warn once when another mod holds the page id after every plugin has set up. */
    private static void checkHolder() {
        Class<?> holder = OpenCustomUIInteraction.PAGE_CODEC.getClassFor(RepairKitPage.PAGE_ID);
        if (holder != null && holder != RepairKitPage.Supplier.class) {
            SafeLog.warn("[repair] another mod registered the " + RepairKitPage.PAGE_ID + " page (" + holder.getName()
                    + "), so its page opens and RepairKeep and RepairSpare do nothing");
        }
    }
}
