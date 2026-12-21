package com.ziggfreed.common.objectives.title.page;

import javax.annotation.Nonnull;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.ui.route.DestinationContext;
import com.ziggfreed.common.ui.route.DestinationKind;
import com.ziggfreed.common.ui.route.DestinationType;
import com.ziggfreed.common.ui.route.Destinations;

/**
 * The {@code Titles} destination, unprefixed because the library owns the title picker behind it:
 *
 * <pre>{@code
 * "Open": "Titles"                                       the title picker
 * }</pre>
 *
 * <p>A consumer's menu tile, a conversation line and a placement's press-F all open the picker through this one
 * value, on the player's own ref. It carries no fields: its Back is zc's own ({@code ZigPage}), back to the page whose
 * click opened it and none from the world. Registered at setup by {@code TitleBootstrap}, before any asset decodes.
 */
public final class TitleDestinations {

    /** The owner every registration here is attributed to. */
    public static final String OWNER = "ziggfreedcommon";

    /** The {@code Type} id content writes. */
    public static final String TYPE = "Titles";

    /** The destination: the picker, its Back the page's that opened it. */
    public static final Titles TITLES = new Titles();

    private TitleDestinations() {
    }

    /** Seed the type into the shared vocabulary, at setup, before any asset decodes. */
    public static void register() {
        Destinations.register(OWNER, DestinationType.of(TYPE, Titles.class, Titles.CODEC, TitleDestinations::open)
                .withKind(DestinationKind.TROPHY));
    }

    private static boolean open(@Nonnull Titles destination, @Nonnull DestinationContext ctx) {
        return TitlePickerPages.open(ctx.store(), ctx.playerReference(), ctx.player());
    }

    /** Open the title picker. */
    public static final class Titles extends Destination {

        /** No authored fields. */
        public static final BuilderCodec<Titles> CODEC = BuilderCodec.builder(Titles.class, Titles::new).build();

        public Titles() {
        }
    }
}
