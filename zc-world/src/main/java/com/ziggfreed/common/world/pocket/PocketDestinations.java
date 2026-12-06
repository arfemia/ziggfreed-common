package com.ziggfreed.common.world.pocket;

import java.awt.Color;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.ui.route.DestinationContext;
import com.ziggfreed.common.ui.route.DestinationType;
import com.ziggfreed.common.ui.route.Destinations;

/**
 * The {@code Pocket} destination: open the player's own pocket of that id ({@link Pockets#open}), written wherever a
 * destination is ({@code ZigOpen} in a spell's or an item's chain, a conversation's answer, a placement's press-F, a
 * Claims page's button):
 *
 * <pre>{@code
 * { "Type": "ZigOpen", "Open": { "Type": "Pocket", "Pocket": "Yourpack_Deep_Pocket" } }
 * }</pre>
 *
 * A pocket that does not open says why in one line (nothing to take, no such pocket, the player's own bag put away for
 * a mode that took it); a refused window says nothing more than the engine does. A cast that opens a pocket asks {@link
 * PocketFactors#OPENS} in its own gate first, so it is refused before its price instead.
 */
public final class PocketDestinations {

    /** The owner the registration is attributed to. */
    public static final String OWNER = "ziggfreedcommon";

    /** The {@code Type} id content writes. */
    public static final String TYPE = "Pocket";

    private PocketDestinations() {
    }

    /** Seed the type into the shared vocabulary, at setup, before any asset decodes. */
    public static void register() {
        Destinations.register(OWNER, DestinationType.of(TYPE, Open.class, Open.CODEC, PocketDestinations::open));
    }

    /** The destination that opens pocket {@code pocketId}. */
    @Nonnull
    public static Open of(@Nonnull String pocketId) {
        Open open = new Open();
        open.pocket = pocketId;
        return open;
    }

    private static boolean open(@Nonnull Open destination, @Nonnull DestinationContext ctx) {
        String pocketId = destination.pocket();
        if (pocketId == null) {
            return false;
        }
        Pockets.Opened opened = Pockets.open(ctx.playerReference(), ctx.store(), pocketId);
        Message why = switch (opened) {
            case NOTHING_TO_TAKE -> PocketText.line("closed", PocketText.name(PocketConfig.getInstance().get(pocketId)));
            case UNKNOWN_POCKET -> PocketText.line("unknown");
            case HELD -> PocketText.line("held", PocketText.name(PocketConfig.getInstance().get(pocketId)));
            case IN_FIGHT -> PocketText.line("in_fight", PocketText.name(PocketConfig.getInstance().get(pocketId)));
            default -> null;
        };
        PlayerRef playerRef = ctx.playerRef();
        if (why != null && playerRef != null) {
            NotificationUtil.sendNotification(playerRef.getPacketHandler(), why.color(Color.ORANGE));
        }
        return opened != Pockets.Opened.FAILED;
    }

    /** Open one of the player's pockets. */
    public static final class Open extends Destination {

        @Nullable protected String pocket;

        public static final BuilderCodec<Open> CODEC = BuilderCodec.builder(Open.class, Open::new)
                .append(new KeyedCodec<>("Pocket", Codec.STRING, false), (d, v) -> d.pocket = v, d -> d.pocket)
                .metadata(EditorSchema.assetRef(PocketAsset.class))
                .documentation("The pocket to open, by id (a file under Server/ZiggfreedCommon/Pockets). The player "
                        + "who meets its Requires opens it whole; anyone else opens it only to take out what it "
                        + "holds.").add()
                .build();

        public Open() {
        }

        /** The pocket named, or null. */
        @Nullable
        public String pocket() {
            return pocket == null || pocket.isBlank() ? null : pocket.trim();
        }
    }
}
