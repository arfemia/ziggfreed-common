package com.ziggfreed.common.instance.leaderboard;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.ui.menu.ZigMenu;
import com.ziggfreed.common.util.Internal;

/**
 * The state event the leaderboard page round-trips. {@code action} is one of
 * {@code group} (primary/difficulty switch, value in {@code group}), {@code tab}
 * (secondary/size switch, value in {@code bucket}), {@code sort} (rank metric, value in
 * {@code sort}), {@code statsort} (Stats-view column metric, value in {@code statSort}),
 * {@code view} (rankings/stats, value in {@code view}), or {@code close}. The Rankings sort
 * ({@code sort}) and the Stats sort ({@code statSort}) are carried independently on every
 * binding so both views' sort states survive a round-trip. On a tab with a split ({@link LeaderboardSplit}),
 * {@code split} (a choice's segment, value in {@code split}), {@code pick} (the picker, value in {@code pick}) and
 * {@code variant} (a picked thing's variant segment, value in {@code variant}) carry the split's state on every
 * binding too. On the shared menu's rail, a rail click carries {@code menu} and no action.
 */
@Internal
public class LeaderboardEventData {

    public String action;
    public String bucket;
    public String group;
    public String sort;
    public String statSort;
    public String view;
    /** The split's chosen choice; empty or null for its first, the tab's own columns. */
    public String split;
    /** The split's picked thing; empty or null for none. */
    public String pick;
    /** The picked thing's variant; empty or null for none, the thing's own columns. */
    public String variant;
    /** The rail row a click came from ({@code ZigMenu.EVENT_KEY}); null for every event of the page's own. */
    public String menu;

    public static final BuilderCodec<LeaderboardEventData> CODEC =
            BuilderCodec.builder(LeaderboardEventData.class, LeaderboardEventData::new)
                    .append(new KeyedCodec<>("Action", Codec.STRING),
                            (data, value, info) -> data.action = value,
                            (data, info) -> data.action)
                    .add()
                    .append(new KeyedCodec<>("Bucket", Codec.STRING),
                            (data, value, info) -> data.bucket = value,
                            (data, info) -> data.bucket)
                    .add()
                    .append(new KeyedCodec<>("Group", Codec.STRING),
                            (data, value, info) -> data.group = value,
                            (data, info) -> data.group)
                    .add()
                    .append(new KeyedCodec<>("Sort", Codec.STRING),
                            (data, value, info) -> data.sort = value,
                            (data, info) -> data.sort)
                    .add()
                    .append(new KeyedCodec<>("StatSort", Codec.STRING),
                            (data, value, info) -> data.statSort = value,
                            (data, info) -> data.statSort)
                    .add()
                    .append(new KeyedCodec<>("View", Codec.STRING),
                            (data, value, info) -> data.view = value,
                            (data, info) -> data.view)
                    .add()
                    .append(new KeyedCodec<>("Split", Codec.STRING),
                            (data, value, info) -> data.split = value,
                            (data, info) -> data.split)
                    .add()
                    // The picker's binding appends its live value under an @-directive, and the client echoes it
                    // back under that same @-prefixed key: both spellings fill the one field, so the pick is
                    // heard whichever key arrives (a page declaring only the bare name hears nothing).
                    .append(new KeyedCodec<>("Pick", Codec.STRING),
                            (data, value, info) -> data.pick = value,
                            (data, info) -> data.pick)
                    .add()
                    .append(new KeyedCodec<>(LeaderboardPage.PICK_ECHO, Codec.STRING),
                            (data, value, info) -> data.pick = value,
                            (data, info) -> data.pick)
                    .add()
                    .append(new KeyedCodec<>("Variant", Codec.STRING),
                            (data, value, info) -> data.variant = value,
                            (data, info) -> data.variant)
                    .add()
                    .append(new KeyedCodec<>(ZigMenu.EVENT_KEY, Codec.STRING),
                            (data, value, info) -> data.menu = value,
                            (data, info) -> data.menu)
                    .add()
                    .build();
}
