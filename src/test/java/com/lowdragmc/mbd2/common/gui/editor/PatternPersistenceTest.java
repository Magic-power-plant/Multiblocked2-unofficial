package com.lowdragmc.mbd2.common.gui.editor;

import com.lowdragmc.mbd2.XeiTestBootstrap;
import com.lowdragmc.mbd2.utils.FileUtils;
import com.lowdragmc.mbd2.common.gui.editor.multiblock.BlockPlaceholder;
import com.mojang.datafixers.util.Either;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraftforge.fml.loading.FMLPaths;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PatternPersistenceTest {
    @BeforeAll
    static void bootstrap() {
        XeiTestBootstrap.init();
    }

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
        var beforeWrite = loaded.copy();
        PatternFileStore.writeProjectFile(file, loaded);
        assertEquals(beforeWrite, loaded, "writing must not mutate the caller's expanded project");
        assertTrue(PatternFileStore.projectManifestFile(file).isFile());
        assertEquals(loaded, PatternFileStore.readProjectFile(file));
    }

    @Test
    void loadsLegacyFlatProjectWithInlineHolderPredicates(@TempDir Path directory) throws IOException {
        var file = directory.resolve("legacy.mb").toFile();
        var project = new CompoundTag();
        var placeholders = new CompoundTag();
        placeholders.putInt("x", 1);
        placeholders.putInt("y", 1);
        placeholders.putInt("z", 3);

        var stringPredicateHolder = new CompoundTag();
        var stringPredicates = new ListTag();
        stringPredicates.add(StringTag.valueOf("air"));
        stringPredicateHolder.put("predicates", stringPredicates);
        stringPredicateHolder.putBoolean("isController", true);
        stringPredicateHolder.putInt("facing", Direction.NORTH.get3DDataValue());

        var compoundPredicateHolder = new CompoundTag();
        var compoundPredicates = new ListTag();
        var projectPredicate = new CompoundTag();
        projectPredicate.putString("type", "project");
        projectPredicate.putString("key", "predicates/shared.json");
        compoundPredicates.add(projectPredicate);
        compoundPredicateHolder.put("predicates", compoundPredicates);
        compoundPredicateHolder.putBoolean("isController", false);
        compoundPredicateHolder.putInt("facing", Direction.EAST.get3DDataValue());

        var holders = new ListTag();
        holders.add(stringPredicateHolder);
        holders.add(compoundPredicateHolder);
        placeholders.put("holders", holders);
        placeholders.putIntArray("pattern", new int[]{0, -1, 1});
        project.put("placeholders", placeholders);
        project.putString("layer_axis", "Y");
        var repetitions = new ListTag();
        repetitions.add(IntTag.valueOf(1));
        repetitions.add(IntTag.valueOf(1));
        project.put("aisle_repetitions", repetitions);
        NbtIo.write(project, file);

        var loaded = PatternFileStore.readProjectFile(file);
        assertNotNull(loaded);
        FMLPaths.loadAbsolutePaths(directory);
        var grid = MultiblockMachineProject.deserializeBlockPlaceholders(
                loaded.getCompound("placeholders"), new PredicateResource());

        assertEquals(Set.of(Either.left("air")), grid[0][0][0].getPredicates());
        assertTrue(grid[0][0][0].isController());
        assertEquals(Direction.NORTH, grid[0][0][0].getFacing());
        assertEquals(Set.of(Either.left("any")), grid[0][0][1].getPredicates());
        assertEquals(Set.of(Either.right(new File("predicates/shared.json"))), grid[0][0][2].getPredicates());
        assertEquals(Direction.EAST, grid[0][0][2].getFacing());
        assertArrayEquals(new int[]{1, 1}, MultiblockMachineProject.getIntArrayCompat(loaded, "aisle_repetitions"));
    }

    @Test
    void coexistingFilesPreferManifestForDirectReadButAreBothVisitedByRuntimeScan(@TempDir Path directory) throws IOException {
        var legacyFile = directory.resolve("coexisting.mb").toFile();
        var splitProject = new CompoundTag();
        splitProject.putString("audit_marker", "split");
        splitProject.put("definition", definitionWithSameId());
        var pattern = new CompoundTag();
        pattern.putString("pattern_marker", "split-pattern");
        var patterns = new ListTag();
        patterns.add(pattern);
        splitProject.put("patterns", patterns);
        PatternFileStore.writeProjectFile(legacyFile, splitProject);

        var legacyProject = new CompoundTag();
        legacyProject.putString("audit_marker", "legacy");
        legacyProject.put("definition", definitionWithSameId());
        NbtIo.write(legacyProject, legacyFile);
        var manifestFile = PatternFileStore.projectManifestFile(legacyFile);
        assertTrue(legacyFile.isFile());
        assertTrue(manifestFile.isFile());

        var loaded = PatternFileStore.readProjectFile(legacyFile);
        assertNotNull(loaded);
        assertEquals("split", loaded.getString("audit_marker"));
        assertEquals("split-pattern", loaded.getList("patterns", Tag.TAG_COMPOUND).getCompound(0).getString("pattern_marker"));

        var visited = new HashSet<File>();
        FileUtils.loadNBTFiles(directory.toFile(), ".mb", (file, tag) -> visited.add(file.getAbsoluteFile()));
        assertEquals(Set.of(legacyFile.getAbsoluteFile(), manifestFile.getAbsoluteFile()), visited);
    }

    private static CompoundTag definitionWithSameId() {
        var definition = new CompoundTag();
        definition.putString("id", "mbd2:coexisting");
        return definition;
    }

    @Test
    void keepsIndexedHolderDecodingAndRejectsInvalidReferences(@TempDir Path directory) {
        FMLPaths.loadAbsolutePaths(directory);
        var predicateResource = new PredicateResource();
        var placeholders = new CompoundTag();
        placeholders.putInt("x", 1);
        placeholders.putInt("y", 1);
        placeholders.putInt("z", 1);

        var predicateReference = new CompoundTag();
        predicateReference.putString("type", "builtin");
        predicateReference.putString("key", "air");
        var predicateReferences = new ListTag();
        predicateReferences.add(predicateReference);
        placeholders.put("predicates", predicateReferences);

        var holder = new CompoundTag();
        holder.putIntArray("predicates", new int[]{0});
        holder.putBoolean("isController", true);
        holder.putInt("facing", Direction.SOUTH.get3DDataValue());
        var holders = new ListTag();
        holders.add(holder);
        placeholders.put("holders", holders);
        placeholders.putIntArray("pattern", new int[]{0});

        var grid = MultiblockMachineProject.deserializeBlockPlaceholders(placeholders, predicateResource);
        assertEquals(Set.of(Either.left("air")), grid[0][0][0].getPredicates());
        assertTrue(grid[0][0][0].isController());
        assertEquals(Direction.SOUTH, grid[0][0][0].getFacing());

        holder.putIntArray("predicates", new int[]{1});
        assertThrows(IllegalArgumentException.class,
                () -> MultiblockMachineProject.deserializeBlockPlaceholders(placeholders, predicateResource));
    }

    @Test
    void serializesRepeatedLargeGridWithoutChangingIndexedFormat(@TempDir Path directory) {
        FMLPaths.loadAbsolutePaths(directory);
        var predicateResource = new PredicateResource();
        var shared = BlockPlaceholder.create(predicateResource, Either.left("shared"));
        var grid = new BlockPlaceholder[64][64][16];
        for (BlockPlaceholder[][] slice : grid) {
            for (BlockPlaceholder[] row : slice) {
                Arrays.fill(row, shared);
            }
        }
        grid[0][0][0] = null;

        var encoded = MultiblockMachineProject.serializeBlockPlaceholders(grid);
        assertEquals(1, encoded.getList("holders", Tag.TAG_COMPOUND).size());
        assertEquals(1, encoded.getList("predicates", Tag.TAG_COMPOUND).size());
        var pattern = encoded.getList("pattern", Tag.TAG_LIST);
        assertEquals(64, pattern.size());
        var firstSlice = (ListTag) pattern.get(0);
        var firstRow = ((IntArrayTag) firstSlice.get(0)).getAsIntArray();
        assertEquals(-1, firstRow[0]);
        assertEquals(0, firstRow[1]);

        var decoded = MultiblockMachineProject.deserializeBlockPlaceholders(encoded, predicateResource);
        assertEquals(Set.of(Either.left("any")), decoded[0][0][0].getPredicates());
        assertEquals(Set.of(Either.left("shared")), decoded[1][1][1].getPredicates());
        assertNotSame(decoded[1][1][1], decoded[2][2][2],
                "deserialization must retain independent mutable cells for the editor");
    }
}
