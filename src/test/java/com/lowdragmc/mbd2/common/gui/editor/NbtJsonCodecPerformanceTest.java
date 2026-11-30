package com.lowdragmc.mbd2.common.gui.editor;

import com.lowdragmc.mbd2.XeiTestBootstrap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

@Tag("performance")
class NbtJsonCodecPerformanceTest {
    @BeforeAll
    static void bootstrap() {
        XeiTestBootstrap.init();
    }

    @Test
    void compressesAndVerifies262144Rows() throws IOException {
        CompoundTag pattern = uniformPattern(512, 512, 1);
        long started = System.nanoTime();

        var writer = new StringWriter();
        NbtJsonCodec.writePatternJson(writer, pattern);
        String json = writer.toString();
        CompoundTag decoded = NbtJsonCodec.readPatternJson(new StringReader(json));

        assertEquals(pattern, decoded);
        long elapsedMillis = (System.nanoTime() - started) / 1_000_000;
        System.out.printf("NBT JSON export: 262144 rows, %d JSON chars, write + verified read = %d ms%n",
                json.length(), elapsedMillis);
    }

    @Test
    void writesAndVerifiesMillionAdjacentDistinctCells() throws IOException {
        CompoundTag pattern = alternatingPattern(100, 100, 100);
        long started = System.nanoTime();

        var writer = new StringWriter();
        NbtJsonCodec.writePatternJson(writer, pattern);
        String json = writer.toString();
        CompoundTag decoded = NbtJsonCodec.readPatternJson(new StringReader(json));

        assertEquals(pattern, decoded);
        assertFalse(json.contains("\"rle\""), "adjacent-distinct rows must stay literal");
        long elapsedMillis = (System.nanoTime() - started) / 1_000_000;
        System.out.printf("NBT JSON literal export: 10000 rows, 1000000 adjacent-distinct cells, "
                        + "%d JSON chars, write + verified read = %d ms%n", json.length(), elapsedMillis);
    }

    private static CompoundTag alternatingPattern(int xSize, int ySize, int zSize) {
        var root = new CompoundTag();
        var placeholders = new CompoundTag();
        placeholders.putInt("x", xSize);
        placeholders.putInt("y", ySize);
        placeholders.putInt("z", zSize);
        var pattern = new ListTag();
        for (int x = 0; x < xSize; x++) {
            var slice = new ListTag();
            for (int y = 0; y < ySize; y++) {
                var row = new int[zSize];
                for (int z = 0; z < zSize; z++) {
                    row[z] = (x + y + z) & 1;
                }
                slice.add(new IntArrayTag(row));
            }
            pattern.add(slice);
        }
        placeholders.put("pattern", pattern);
        root.put("placeholders", placeholders);
        return root;
    }

    private static CompoundTag uniformPattern(int xSize, int ySize, int zSize) {
        var root = new CompoundTag();
        var placeholders = new CompoundTag();
        placeholders.putInt("x", xSize);
        placeholders.putInt("y", ySize);
        placeholders.putInt("z", zSize);
        var pattern = new ListTag();
        for (int x = 0; x < xSize; x++) {
            var slice = new ListTag();
            for (int y = 0; y < ySize; y++) {
                slice.add(new IntArrayTag(new int[zSize]));
            }
            pattern.add(slice);
        }
        placeholders.put("pattern", pattern);
        root.put("placeholders", placeholders);
        return root;
    }
}
