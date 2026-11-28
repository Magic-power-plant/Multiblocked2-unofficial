package com.lowdragmc.mbd2.common.gui.editor;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class PatternPersistenceTest {
    @Test
    void checksInclusiveVolumeBeforeNarrowingToInts() {
        assertTrue(PatternLimits.fitsSelection(new BlockPos(99, 99, 99), BlockPos.ZERO));
        assertFalse(PatternLimits.fits(101, 100, 100));
        assertTrue(PatternLimits.fits(512, 1, 1));
        assertFalse(PatternLimits.fits(513, 1, 1));
        assertFalse(PatternLimits.fitsSelection(new BlockPos(Integer.MIN_VALUE, 0, 0), new BlockPos(Integer.MAX_VALUE, 0, 0)));
    }

    @Test
    void migratesFlatFileAndRoundTripsSelectedPatternAndNumericTypes(@TempDir Path directory) throws IOException {
        var file = directory.resolve("tower.mb").toFile();
        var project = new CompoundTag();
        var placeholders = new CompoundTag();
        placeholders.putInt("x", 1);
        placeholders.putInt("y", 1);
        placeholders.putInt("z", 3);
        var slice = new ListTag();
        slice.add(new IntArrayTag(new int[]{-1, -1, -1}));
        var pattern = new ListTag();
        pattern.add(slice);
        placeholders.put("pattern", pattern);
        project.put("placeholders", placeholders);
        project.putIntArray("aisle_repetitions", new int[]{1, 1});
        NbtIo.write(project, file);
        var loaded = PatternFileStore.readProjectFile(file);
        assertEquals(project, loaded);
        var second = project.copy();
        second.putLong("long/~", 42L);
        second.putByteArray("bytes", new byte[]{1, 2});
        assertEquals(1, PatternFileStore.appendPattern(loaded, second, true, file));
        PatternFileStore.writeProjectFile(file, loaded);
        assertTrue(PatternFileStore.projectManifestFile(file).isFile());
        assertEquals(loaded, PatternFileStore.readProjectFile(file));
    }
}
