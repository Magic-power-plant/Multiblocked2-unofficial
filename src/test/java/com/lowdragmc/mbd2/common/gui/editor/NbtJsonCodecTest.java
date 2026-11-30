package com.lowdragmc.mbd2.common.gui.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.lowdragmc.mbd2.XeiTestBootstrap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.ShortTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;

class NbtJsonCodecTest {
    @BeforeAll
    static void bootstrap() {
        XeiTestBootstrap.init();
    }

    @Test
    void choosesShortestRepresentationPerRowAndRoundTripsExactNbt() throws IOException {
        var pattern = patternWithRows(new int[][]{
                {7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7},
                {0, 0, 0, 0, 3, 3, 3, 3, 3, 3, -1, -1},
                {1, 2, 1, 2, 1, 2, 1, 2, 1, 2, 1, 2},
                {1, 1, 1, 2, 2, 2, 3, 4, 5, 6, 7, 8}
        });
        pattern.putLong("long/~", 42L);
        pattern.putByteArray("bytes", new byte[]{1, 2});

        String json = writePatternJson(pattern);
        var rows = jsonRows(json);
        assertEquals(7, rows.get(0).getAsInt(), "constant rows should retain the legacy scalar form");

        var rleRow = rows.get(1).getAsJsonObject();
        assertEquals(1, rleRow.size(), "an RLE row must have an unambiguous single marker");
        assertEquals("[0,4,3,6,-1,2]", rleRow.getAsJsonArray("rle").toString());
        assertTrue(rows.get(2).isJsonArray(), "alternating rows should remain literal");
        assertTrue(rows.get(3).isJsonArray(), "RLE with too many short runs should remain literal");

        var root = JsonParser.parseString(json).getAsJsonObject();
        var types = root.getAsJsonObject("__mbd2_nbt_types");
        assertFalse(types.has("/placeholders/pattern/0/0"));
        assertFalse(types.has("/placeholders/pattern/0/1"));
        assertEquals("int_array", types.get("/placeholders/pattern/0/2").getAsString());
        assertEquals("int_array", types.get("/placeholders/pattern/0/3").getAsString());

        assertEquals(pattern, readPatternJson(json), "compression must preserve the complete original NBT and numeric types");
    }

    @Test
    void comparesActualDigitLengthsWhenChoosingRle() throws IOException {
        var pattern = patternWithRows(new int[][]{{1_000_000_000, 1_000_000_000, 2, 2}});
        String json = writePatternJson(pattern);
        assertTrue(jsonRows(json).get(0).isJsonObject(),
                "large placeholder indices can make RLE shorter even with two integers per cell");
        assertEquals(pattern, readPatternJson(json));
    }

    @Test
    void removesLegacyNumericListMetadataThroughCompatibilityFallback() throws IOException {
        var pattern = patternWithRows(new int[][]{{7, 7, 7, 7}});
        var legacyRow = new ListTag();
        for (int i = 0; i < 4; i++) {
            legacyRow.add(ShortTag.valueOf((short) 7));
        }
        var slice = new ListTag();
        slice.add(legacyRow);
        var patternList = new ListTag();
        patternList.add(slice);
        pattern.getCompound("placeholders").put("pattern", patternList);

        String json = writePatternJson(pattern);
        assertEquals(7, jsonRows(json).get(0).getAsInt());
        var types = JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("__mbd2_nbt_types");
        String rowPath = "/placeholders/pattern/0/0";
        assertTrue(types.keySet().stream().noneMatch(key -> key.equals(rowPath) || key.startsWith(rowPath + "/")));
        assertArrayEquals(new int[]{7, 7, 7, 7}, readRow(json));
    }

    @Test
    void decodesOnlyExplicitlyMarkedRleRows() throws IOException {
        assertArrayEquals(new int[]{4, 4, -1, -1},
                readRow(patternJson("{\"rle\":[4,2,-1,2]}")));
        assertArrayEquals(new int[]{1, 2, 1, 2},
                readRow(patternJson("[1,2,1,2]")), "an unmarked numeric array is always literal");
        assertArrayEquals(new int[]{3, 3, 3, 3},
                readRow(patternJson("3")), "legacy scalar rows retain their constant-row meaning");
    }

    @Test
    void rejectsMalformedRleRows() {
        var malformedRows = new String[]{
                "{\"rle\":[]}",
                "{\"rle\":[1,2,3]}",
                "{\"rle\":[1,0,1,4]}",
                "{\"rle\":[1,-4]}",
                "{\"rle\":[1,5]}",
                "{\"rle\":[1,3]}",
                "{\"rle\":[1.5,4]}",
                "{\"rle\":[1,2147483648]}",
                "{\"rle\":[1,1,1,1,1,1,1,1,1,1]}",
                "{\"rle\":[1,4],\"extra\":0}",
                "{\"other\":[1,4]}",
                "{\"rle\":\"not-an-array\"}"
        };
        for (String row : malformedRows) {
            assertThrows(IOException.class, () -> readPatternJson(patternJson(row)), row);
        }
    }

    private static CompoundTag patternWithRows(int[][] rows) {
        var root = new CompoundTag();
        var placeholders = new CompoundTag();
        placeholders.putInt("x", 1);
        placeholders.putInt("y", rows.length);
        placeholders.putInt("z", rows[0].length);
        var pattern = new ListTag();
        var slice = new ListTag();
        for (int[] row : rows) {
            slice.add(new IntArrayTag(row));
        }
        pattern.add(slice);
        placeholders.put("pattern", pattern);
        root.put("placeholders", placeholders);
        return root;
    }

    private static String patternJson(String row) {
        return "{\"placeholders\":{\"x\":1,\"y\":1,\"z\":4,\"pattern\":[[" + row + "]]}}";
    }

    private static JsonArray jsonRows(String json) {
        return JsonParser.parseString(json).getAsJsonObject()
                .getAsJsonObject("placeholders")
                .getAsJsonArray("pattern")
                .get(0).getAsJsonArray();
    }

    private static int[] readRow(String json) throws IOException {
        var root = readPatternJson(json);
        var pattern = (ListTag) root.getCompound("placeholders").get("pattern");
        var slice = (ListTag) pattern.get(0);
        return ((IntArrayTag) slice.get(0)).getAsIntArray();
    }

    private static String writePatternJson(CompoundTag pattern) throws IOException {
        var writer = new StringWriter();
        NbtJsonCodec.writePatternJson(writer, pattern);
        return writer.toString();
    }

    private static CompoundTag readPatternJson(String json) throws IOException {
        return NbtJsonCodec.readPatternJson(new StringReader(json));
    }
}
