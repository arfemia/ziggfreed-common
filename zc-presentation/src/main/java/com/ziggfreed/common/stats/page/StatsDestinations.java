package com.ziggfreed.common.stats.page;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.icon.IconSpec;
import com.ziggfreed.common.ui.menu.MenuEntry;
import com.ziggfreed.common.ui.menu.MenuSlot;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.ui.route.DestinationContext;
import com.ziggfreed.common.ui.route.DestinationType;
import com.ziggfreed.common.ui.route.Destinations;

/**
 * The Your Stats page as a destination, for the menu's tab and any file:
 *
 * <pre>{@code
 * "Open": "Your_Stats"
 * "Open": { "Type": "Your_Stats", "Stat": "CritChance" }   read on that stat
 * }</pre>
 *
 * <p>Registered at setup by {@link StatsPageBootstrap}, before any asset decodes.
 */
public final class StatsDestinations {

    public static final String OWNER = "ziggfreedcommon";
    public static final String TYPE = "Your_Stats";

    /** The tab's picture on the rail: the game's own target dummy. */
    public static final String TAB_ICON = "Tinkering_Target_Dummy";

    private StatsDestinations() {
    }

    /** Claim the type in the shared vocabulary. Once, at setup. */
    public static void register() {
        Destinations.register(OWNER, DestinationType.of(TYPE, YourStats.class, YourStats.CODEC,
                StatsDestinations::open));
    }

    /** The menu's tab: every player's, always shown. */
    @Nonnull
    public static MenuEntry entry() {
        return MenuSlot.STATS.entry(StatPageText.line("menu.tab"), IconSpec.ofItem(TAB_ICON), new YourStats(),
                viewer -> true);
    }

    private static boolean open(@Nonnull YourStats destination, @Nonnull DestinationContext ctx) {
        String stat = destination.stat();
        return StatPages.open(ctx.store(), ctx.playerReference(), ctx.player(),
                stat == null ? List.of() : List.of(stat));
    }

    /** Open the Your Stats page. */
    public static final class YourStats extends Destination {

        @Nullable protected String stat;

        public static final BuilderCodec<YourStats> CODEC = BuilderCodec.builder(YourStats.class, YourStats::new)
                .append(new KeyedCodec<>("Stat", Codec.STRING, false), (d, v) -> d.stat = v, d -> d.stat)
                .metadata(EditorSchema.assetRef(EntityStatType.class))
                .documentation("The stat to read first, by id. Leave it out to open on Health.").add()
                .build();

        public YourStats() {
        }

        /** The stat named, or null. */
        @Nullable
        public String stat() {
            return stat == null || stat.isBlank() ? null : stat.trim();
        }
    }
}
