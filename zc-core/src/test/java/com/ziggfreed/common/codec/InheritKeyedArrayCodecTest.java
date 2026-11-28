package com.ziggfreed.common.codec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nullable;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.schema.SchemaContext;
import com.hypixel.hytale.codec.schema.config.ArraySchema;
import com.hypixel.hytale.codec.util.RawJsonReader;

/**
 * {@link InheritKeyedArrayCodec}, the gate for a list field whose rows overlay by key under {@code Parent}: a child
 * keeps every parent row in the parent's order, a row of the same key changes only the leaves it writes, a new key
 * is appended in the child's order, a later child row of one key wins, and plain decode and the exported schema stay
 * the plain array's.
 */
class InheritKeyedArrayCodecTest {

    /** A row: a name it is known by, and two independently written leaves. */
    static final class Row {
        @Nullable String id;
        @Nullable Integer a;
        @Nullable String b;

        static final BuilderCodec<Row> CODEC = BuilderCodec.builder(Row.class, Row::new)
                .append(new KeyedCodec<>("Id", Codec.STRING, false), (r, v) -> r.id = v, r -> r.id).add()
                .append(new KeyedCodec<>("A", Codec.INTEGER, false), (r, v) -> r.a = v, r -> r.a).add()
                .append(new KeyedCodec<>("B", Codec.STRING, false), (r, v) -> r.b = v, r -> r.b).add()
                .build();

        Row over(Row parent) {
            Row out = new Row();
            out.id = id != null ? id : parent.id;
            out.a = a != null ? a : parent.a;
            out.b = b != null ? b : parent.b;
            return out;
        }
    }

    private static final InheritKeyedArrayCodec<Row> CODEC = new InheritKeyedArrayCodec<>(Row.CODEC, Row[]::new,
            r -> r.id == null ? null : r.id.toLowerCase(Locale.ROOT), Row::over);

    private static Row[] plain(String json) throws IOException {
        return CODEC.decodeJson(RawJsonReader.fromJsonString(json), new ExtraInfo());
    }

    private static Row[] over(String json, Row[] parent) throws IOException {
        return CODEC.decodeAndInheritJson(RawJsonReader.fromJsonString(json), parent, new ExtraInfo());
    }

    private static List<String> ids(Row[] rows) {
        List<String> out = new ArrayList<>();
        for (Row row : rows) {
            out.add(row.id);
        }
        return out;
    }

    @Test
    void aChildRowOfTheSameKeyChangesOnlyTheLeavesItWrites() throws IOException {
        Row[] parent = plain("[ { \"Id\": \"one\", \"A\": 1, \"B\": \"x\" }, { \"Id\": \"two\", \"A\": 2, \"B\": \"y\" } ]");

        Row[] merged = over("[ { \"Id\": \"TWO\", \"B\": \"z\" }, { \"Id\": \"three\", \"A\": 3 } ]", parent);

        assertEquals(List.of("one", "TWO", "three"), ids(merged), "parent order kept, the new key appended");
        assertEquals(1, merged[0].a, "a row the child does not name is the parent's");
        assertEquals(2, merged[1].a, "a leaf the child leaves out is the parent row's");
        assertEquals("z", merged[1].b, "a leaf the child writes wins");
        assertEquals(3, merged[2].a);
    }

    @Test
    void newRowsKeepTheChildsOrderAndALaterRowOfOneKeyWins() throws IOException {
        Row[] parent = plain("[ { \"Id\": \"one\", \"A\": 1 } ]");

        Row[] merged = over("[ { \"Id\": \"b\", \"A\": 5 }, { \"A\": 9 }, { \"Id\": \"a\", \"A\": 6 },"
                + " { \"Id\": \"b\", \"A\": 7 } ]", parent);

        assertEquals(4, merged.length);
        assertEquals("one", merged[0].id);
        assertNull(merged[1].id, "a row with no key never matches, and keeps its place among the new rows");
        assertEquals(9, merged[1].a);
        assertEquals("a", merged[2].id);
        assertEquals("b", merged[3].id);
        assertEquals(7, merged[3].a, "of two child rows sharing a key, the later one");
    }

    @Test
    void withNoParentItDecodesAsThePlainArray() throws IOException {
        Row[] rows = over("[ { \"Id\": \"one\", \"A\": 1 } ]", null);
        assertEquals(List.of("one"), ids(rows));
        Row[] parent = plain("[ { \"Id\": \"one\", \"A\": 1 } ]");
        assertSame(parent[0], CODEC.merge(parent, null)[0], "a child writing nothing keeps the parent's rows");
    }

    @Test
    void theExportedSchemaIsThePlainArraysWithItsItems() {
        assertTrue(CODEC.toSchema(new SchemaContext()) instanceof ArraySchema,
                "the Asset Editor reads the field as an array declaring its items");
        assertSame(Row.CODEC, CODEC.getChildCodec());
    }
}
