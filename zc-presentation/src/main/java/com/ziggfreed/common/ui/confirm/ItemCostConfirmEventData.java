package com.ziggfreed.common.ui.confirm;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.util.Internal;

/** The press an item-cost confirm page round-trips: confirm, or close. */
@Internal
public class ItemCostConfirmEventData {

    public String action;

    public static final BuilderCodec<ItemCostConfirmEventData> CODEC =
            BuilderCodec.builder(ItemCostConfirmEventData.class, ItemCostConfirmEventData::new)
                    .append(new KeyedCodec<>("Action", Codec.STRING),
                            (data, value, info) -> data.action = value,
                            (data, info) -> data.action)
                    .add()
                    .build();
}
