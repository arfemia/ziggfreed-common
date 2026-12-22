package com.ziggfreed.common.track.tree;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.ui.route.DestinationContext;
import com.ziggfreed.common.ui.route.DestinationType;
import com.ziggfreed.common.ui.route.Destinations;
import com.ziggfreed.common.util.Internal;

/**
 * The {@code Track_Tree} destination, the library's because the tree page behind it is:
 *
 * <pre>{@code
 * "Open": { "Type": "Track_Tree", "Track": "Zc_Track_Example" }
 * }</pre>
 *
 * <p>A conversation's answer, a placement's {@code Interact}, a page's link or a contributed row's button (the Claims
 * tab's choices waiting) opens a track's tree this way, on the player. Registered at setup by
 * {@code TrackBootstrap}, before any asset decodes.
 */
@Internal
public final class TreeDestinations {

    /** The owner the registration is attributed to. */
    public static final String OWNER = "ziggfreedcommon";

    /** The {@code Type} id content writes. */
    public static final String TYPE = "Track_Tree";

    /** The field naming the track. */
    public static final String TRACK = "Track";

    private TreeDestinations() {
    }

    /** Seed the type into the shared vocabulary, at setup, before any asset decodes. */
    public static void register() {
        Destinations.register(OWNER, DestinationType.of(TYPE, Tree.class, Tree.CODEC, TreeDestinations::open));
    }

    /** The destination that opens {@code trackId}'s page on its own view. */
    @Nonnull
    public static Tree of(@Nonnull String trackId) {
        return of(trackId, null);
    }

    /** The destination that opens {@code trackId}'s page on {@code view} (null: its own). */
    @Nonnull
    public static Tree of(@Nonnull String trackId, @Nullable TreePages.View view) {
        Tree tree = new Tree();
        tree.track = trackId;
        tree.view = view == null ? null : view == TreePages.View.TREE ? "Tree" : "Road";
        return tree;
    }

    private static boolean open(@Nonnull Tree destination, @Nonnull DestinationContext ctx) {
        return TreePages.open(destination.track(), destination.view(), ctx.store(), ctx.playerReference(),
                ctx.player());
    }

    /** Open a track's page. */
    public static final class Tree extends Destination {

        @Nullable protected String track;
        @Nullable protected String view;

        public static final BuilderCodec<Tree> CODEC = BuilderCodec.builder(Tree.class, Tree::new)
                .append(new KeyedCodec<>(TRACK, Codec.STRING, false), (d, v) -> d.track = v, d -> d.track)
                .metadata(EditorSchema.assetRef(TrackAsset.class))
                .documentation("The track whose page to open, by id. A track with nothing to show opens nothing and "
                        + "says so.").add()
                .append(new KeyedCodec<>("View", Codec.STRING, false), (d, v) -> d.view = v, d -> d.view)
                .documentation("Which view to open on: Road (every level and what it paid) or Tree (the talent "
                        + "tree). Leave it out to open on the Road, or on the tree while points wait to be spent.")
                .add()
                .build();

        public Tree() {
        }

        /** The track named, or null. */
        @Nullable
        public String track() {
            return track == null || track.isBlank() ? null : track.trim();
        }

        /** The view named (any case), or null for none or a word that names none. */
        @Nullable
        public TreePages.View view() {
            if (view == null || view.isBlank()) {
                return null;
            }
            String word = view.trim();
            return word.equalsIgnoreCase("tree") ? TreePages.View.TREE
                    : word.equalsIgnoreCase("road") ? TreePages.View.ROAD : null;
        }
    }
}
