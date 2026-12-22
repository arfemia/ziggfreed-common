package com.ziggfreed.common.codec;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.function.IntFunction;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;
import org.bson.BsonValue;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.InheritCodec;
import com.hypixel.hytale.codec.WrappedCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.codec.schema.SchemaContext;
import com.hypixel.hytale.codec.schema.config.Schema;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.util.Internal;

/**
 * An array codec whose rows overlay by KEY under native asset {@code Parent} inheritance, where the engine's own
 * {@link ArrayCodec} (not an {@link InheritCodec}) replaces a child's array whole. Each row knows its own key (a
 * function of the decoded row, such as an {@code Id} with a fallback built from its other leaves); a child that
 * authors the field gets:
 * <ul>
 *   <li>every parent row, in the parent's order, each replaced in place by the child row of the same key merged over
 *       it ({@code over.apply(child, parent)}: typically the child's written leaves over the parent's);</li>
 *   <li>then every child row whose key no parent row has, in the child's order, a null row or a row whose key is
 *       null among them (it never matches); of two child rows sharing a key, the later one.</li>
 * </ul>
 * A child that does not author the field inherits the parent's array through its field's own inherit function, as
 * before. So one row on a parent file serves every child, a child retunes one row by naming its key alone, and an
 * owner layer decoded over the shipped asset (its parent) does the same.
 *
 * <p>Plain decode, encode and the exported schema are the wrapped {@link ArrayCodec}'s exactly (an array declaring
 * its {@code items}), so the Asset Editor and a schema document read the field as before. The merge runs on the JSON
 * path, the one asset stores and owner layers decode through; the BSON form of {@code decodeAndInherit} takes a
 * document, which an array never is, so it decodes as a plain array merged over the parent. Generic and mod-agnostic:
 * reuse for any list field whose rows must stay overridable one at a time.
 */
@Internal
public final class InheritKeyedArrayCodec<V> implements Codec<V[]>, InheritCodec<V[]>, WrappedCodec<V> {

    private final ArrayCodec<V> plain;
    private final IntFunction<V[]> arrayConstructor;
    private final Function<V, String> key;
    private final BinaryOperator<V> over;

    /**
     * @param rowCodec         one row's codec
     * @param arrayConstructor makes an array of rows
     * @param key              a decoded row's key; null for a row that never matches
     * @param over             a child row merged over the parent row of the same key: {@code (child, parent)}
     */
    public InheritKeyedArrayCodec(@Nonnull Codec<V> rowCodec, @Nonnull IntFunction<V[]> arrayConstructor,
            @Nonnull Function<V, String> key, @Nonnull BinaryOperator<V> over) {
        this.plain = new ArrayCodec<>(rowCodec, arrayConstructor);
        this.arrayConstructor = arrayConstructor;
        this.key = key;
        this.over = over;
    }

    @Override
    public Codec<V> getChildCodec() {
        return plain.getChildCodec();
    }

    // ==================== plain (no parent) ====================

    @Override
    public V[] decode(@Nonnull BsonValue bsonValue, @Nonnull ExtraInfo extraInfo) {
        return plain.decode(bsonValue, extraInfo);
    }

    @Override
    public V[] decodeJson(@Nonnull RawJsonReader reader, @Nonnull ExtraInfo extraInfo) throws IOException {
        return plain.decodeJson(reader, extraInfo);
    }

    @Nonnull
    @Override
    public BsonValue encode(@Nonnull V[] rows, ExtraInfo extraInfo) {
        return plain.encode(rows, extraInfo);
    }

    @Nonnull
    @Override
    public Schema toSchema(@Nonnull SchemaContext context) {
        return plain.toSchema(context);
    }

    // ==================== inherit ====================

    @Nullable
    @Override
    public V[] decodeAndInherit(BsonDocument document, V[] parent, ExtraInfo extraInfo) {
        return merge(parent, plain.decode(document, extraInfo));
    }

    /** An array cannot be filled in place; the engine decodes a field through the returning form. */
    @Override
    public void decodeAndInherit(BsonDocument document, V[] rows, V[] parent, ExtraInfo extraInfo) {
        throw new UnsupportedOperationException("an array field is decoded through its returning form");
    }

    @Nullable
    @Override
    public V[] decodeAndInheritJson(RawJsonReader reader, V[] parent, ExtraInfo extraInfo) throws IOException {
        return merge(parent, plain.decodeJson(reader, extraInfo));
    }

    /** An array cannot be filled in place; the engine decodes a field through the returning form. */
    @Override
    public void decodeAndInheritJson(RawJsonReader reader, V[] rows, V[] parent, ExtraInfo extraInfo) {
        throw new UnsupportedOperationException("an array field is decoded through its returning form");
    }

    /**
     * {@code child} over {@code parent}: the parent's rows in order, each replaced by the child row of its key merged
     * over it, then the child's rows no parent row has. Pure; null for a null child with no parent.
     */
    @Nullable
    public V[] merge(@Nullable V[] parent, @Nullable V[] child) {
        if (parent == null || parent.length == 0) {
            return child;
        }
        if (child == null) {
            return parent.clone();
        }
        // A later child row of the same key wins, as a later key of a JSON object would.
        Map<String, V> byKey = new LinkedHashMap<>();
        for (V row : child) {
            String k = keyOf(row);
            if (k != null) {
                byKey.put(k, row);
            }
        }
        List<V> out = new ArrayList<>(parent.length + child.length);
        for (V row : parent) {
            String k = keyOf(row);
            V mine = k == null ? null : byKey.remove(k);
            out.add(mine == null ? row : over.apply(mine, row));
        }
        for (V row : child) {
            String k = keyOf(row);
            if (k == null) {
                out.add(row);
            } else if (byKey.get(k) == row) {
                out.add(row);
                byKey.remove(k);
            }
        }
        return out.toArray(arrayConstructor.apply(out.size()));
    }

    @Nullable
    private String keyOf(@Nullable V row) {
        return row == null ? null : key.apply(row);
    }
}
