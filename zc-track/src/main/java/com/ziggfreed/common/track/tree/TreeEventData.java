package com.ziggfreed.common.track.tree;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.ui.menu.ZigMenu;
import com.ziggfreed.common.util.Internal;

/**
 * The state a track's page ({@link TreePage}) round-trips on every binding: {@code action} ({@link TreeActions}: close,
 * a view, a talent, a road row, a decade, one of the panel's buttons, the respec, the way back, a consumer's button),
 * the {@code tab} a view's or a button's click names, the {@code row} a talent's, a road row's or a decade's click
 * names, and {@code menu}, the shared menu rail's row a rail click carries ({@link ZigMenu#EVENT_KEY}, with no action).
 * The stance page round-trips it too.
 */
@Internal
public class TreeEventData {

    public String action;
    public String tab;
    public String row;
    public String menu;

    public static final BuilderCodec<TreeEventData> CODEC =
            BuilderCodec.builder(TreeEventData.class, TreeEventData::new)
                    .append(new KeyedCodec<>("Action", Codec.STRING),
                            (data, value, info) -> data.action = value,
                            (data, info) -> data.action)
                    .add()
                    .append(new KeyedCodec<>("Tab", Codec.STRING),
                            (data, value, info) -> data.tab = value,
                            (data, info) -> data.tab)
                    .add()
                    .append(new KeyedCodec<>("Row", Codec.STRING),
                            (data, value, info) -> data.row = value,
                            (data, info) -> data.row)
                    .add()
                    .append(new KeyedCodec<>(ZigMenu.EVENT_KEY, Codec.STRING),
                            (data, value, info) -> data.menu = value,
                            (data, info) -> data.menu)
                    .add()
                    .build();
}
