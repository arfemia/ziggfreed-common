package com.ziggfreed.common.track;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;

import javax.annotation.Nullable;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.track.asset.TrackAsset;

/** A track's {@code Pooled} leaf: on unless written, inherited through {@code Parent}, a child may write it back. */
class TrackPooledTest {

    @Test
    void pooledIsOnUnlessWrittenAndFollowsTheParent() throws IOException {
        TrackAsset plain = decode("Plain", null, "{ \"Curve\": \"Yours_Curve\" }");
        TrackAsset apart = decode("Apart", null, "{ \"Curve\": \"Yours_Curve\", \"Pooled\": false }");
        TrackAsset child = decode("Child", apart, "{ }");
        TrackAsset back = decode("Back", apart, "{ \"Pooled\": true }");

        assertTrue(plain.pooled(), "unwritten reads on, so every shipped track keeps its lamps and bonuses");
        assertFalse(apart.pooled());
        assertFalse(child.pooled(), "a child takes its parent's word");
        assertTrue(back.pooled(), "a child may write it back on");
    }

    private static TrackAsset decode(String id, @Nullable TrackAsset parent, String json) throws IOException {
        return TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), parent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, id,
                        parent == null ? null : parent.getId())));
    }
}
