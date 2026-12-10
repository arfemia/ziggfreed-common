package com.ziggfreed.common.objectives.title.page;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;

/**
 * What the picker round-trips on every binding: {@code Action} ({@code press}, {@code mark}, {@code look},
 * {@code none}, {@code open}, {@code back}, {@code close}); for a press, {@code Title}, the tile's title id; for a
 * mark, {@code Mark}, the mark tile's mark id; for a look, {@code Look}, the look tile's look id; for an open,
 * {@code Achievement} or {@code Quest}, the id of the achievement or quest a not-earned line comes from.
 */
public final class TitlePickerEventData {

    public String action;
    public String title;
    public String mark;
    public String look;
    public String achievement;
    public String quest;

    public static final BuilderCodec<TitlePickerEventData> CODEC =
            BuilderCodec.builder(TitlePickerEventData.class, TitlePickerEventData::new)
                    .append(new KeyedCodec<>("Action", Codec.STRING),
                            (data, v, info) -> data.action = v,
                            (data, info) -> data.action)
                    .add()
                    .append(new KeyedCodec<>("Title", Codec.STRING),
                            (data, v, info) -> data.title = v,
                            (data, info) -> data.title)
                    .add()
                    .append(new KeyedCodec<>("Mark", Codec.STRING),
                            (data, v, info) -> data.mark = v,
                            (data, info) -> data.mark)
                    .add()
                    .append(new KeyedCodec<>("Look", Codec.STRING),
                            (data, v, info) -> data.look = v,
                            (data, info) -> data.look)
                    .add()
                    .append(new KeyedCodec<>("Achievement", Codec.STRING),
                            (data, v, info) -> data.achievement = v,
                            (data, info) -> data.achievement)
                    .add()
                    .append(new KeyedCodec<>("Quest", Codec.STRING),
                            (data, v, info) -> data.quest = v,
                            (data, info) -> data.quest)
                    .add()
                    .build();
}
