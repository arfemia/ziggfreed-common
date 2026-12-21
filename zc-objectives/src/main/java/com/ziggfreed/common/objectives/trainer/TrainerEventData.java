package com.ziggfreed.common.objectives.trainer;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;

/**
 * The state {@link TrainerPage} round-trips on every binding: {@code action} is {@code close}, {@code tile} (read the
 * skill whose tile key is {@code tile}), {@code filter} (show {@code filter}: {@code all}, {@code ready} or
 * {@code category}, that one being {@code category}) or {@code press} (the button of the card for the entry {@code row}
 * of the part {@code part} on the skill being read).
 */
public class TrainerEventData {

    public String action;
    public String tile;
    public String filter;
    public String category;
    public String part;
    public String row;

    public static final BuilderCodec<TrainerEventData> CODEC =
            BuilderCodec.builder(TrainerEventData.class, TrainerEventData::new)
                    .append(new KeyedCodec<>("Action", Codec.STRING),
                            (data, value, info) -> data.action = value,
                            (data, info) -> data.action)
                    .add()
                    .append(new KeyedCodec<>("Tile", Codec.STRING),
                            (data, value, info) -> data.tile = value,
                            (data, info) -> data.tile)
                    .add()
                    .append(new KeyedCodec<>("Filter", Codec.STRING),
                            (data, value, info) -> data.filter = value,
                            (data, info) -> data.filter)
                    .add()
                    .append(new KeyedCodec<>("Category", Codec.STRING),
                            (data, value, info) -> data.category = value,
                            (data, info) -> data.category)
                    .add()
                    .append(new KeyedCodec<>("Part", Codec.STRING),
                            (data, value, info) -> data.part = value,
                            (data, info) -> data.part)
                    .add()
                    .append(new KeyedCodec<>("Row", Codec.STRING),
                            (data, value, info) -> data.row = value,
                            (data, info) -> data.row)
                    .add()
                    .build();
}
