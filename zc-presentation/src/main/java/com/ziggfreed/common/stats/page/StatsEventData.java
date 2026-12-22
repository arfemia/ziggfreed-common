package com.ziggfreed.common.stats.page;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.ui.menu.ZigMenu;

/**
 * What the Your Stats page round-trips on a binding: {@code action} is {@code pick} (read the entry {@code target}),
 * {@code group} (list the group {@code target}), {@code giver} (the painted row numbered {@code target}) or
 * {@code close}; or a rail click, which carries {@code menu}.
 */
public class StatsEventData {

    public String action;
    public String target;
    /** The rail row a click came from ({@code ZigMenu.EVENT_KEY}); null for every event of the page's own. */
    public String menu;

    public static final BuilderCodec<StatsEventData> CODEC =
            BuilderCodec.builder(StatsEventData.class, StatsEventData::new)
                    .append(new KeyedCodec<>("Action", Codec.STRING),
                            (data, value, info) -> data.action = value,
                            (data, info) -> data.action)
                    .add()
                    .append(new KeyedCodec<>("Target", Codec.STRING),
                            (data, value, info) -> data.target = value,
                            (data, info) -> data.target)
                    .add()
                    .append(new KeyedCodec<>(ZigMenu.EVENT_KEY, Codec.STRING),
                            (data, value, info) -> data.menu = value,
                            (data, info) -> data.menu)
                    .add()
                    .build();
}
