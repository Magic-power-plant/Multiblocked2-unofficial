package com.lowdragmc.mbd2.common.item;

import com.lowdragmc.mbd2.XeiTestBootstrap;
import com.lowdragmc.mbd2.api.pattern.predicates.PredicateBlocks;
import com.lowdragmc.mbd2.common.gui.editor.PredicateResource;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.fml.loading.FMLPaths;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class MultiblockSelectionExportToolItemTest {
    @BeforeAll
    static void bootstrap() {
        XeiTestBootstrap.init();
    }

    @Test
    void reusesFirstEquivalentResourceAndCachesRepeatedStates(@TempDir Path directory) {
        PredicateResource resource = resource(directory);
        resource.addBuiltinResource("stone.first", new PredicateBlocks(Blocks.STONE));
        resource.addBuiltinResource("stone.duplicate", new PredicateBlocks(Blocks.STONE));
        var cache = new MultiblockSelectionExportToolItem.ExportPredicateCache(resource);

        var stone = Blocks.STONE.defaultBlockState();
        var first = cache.findOrCreate(stone);
        assertEquals("stone.first", first.key(), "duplicate resources must retain first-match semantics");
        assertFalse(first.created());
        for (int i = 0; i < 10_000; i++) {
            first = cache.findOrCreate(stone);
        }
        assertSame(first, cache.findOrCreate(stone), "a repeated state should hit the export-local cache");
        assertEquals(0, cache.createdPredicates());
        assertEquals(4, resource.getBuiltinResources().size());

        assertEquals("any", cache.findOrCreate(Blocks.AIR.defaultBlockState()).key());
        assertEquals("any", cache.findOrCreate(Blocks.VOID_AIR.defaultBlockState()).key());
        assertEquals(0, cache.createdPredicates());
    }

    @Test
    void handlesKeyCollisionsAndCountsEachNewPredicateOnlyOnce(@TempDir Path directory) {
        PredicateResource resource = resource(directory);
        resource.addBuiltinResource("minecraft:dirt", new PredicateBlocks(Blocks.STONE));
        var cache = new MultiblockSelectionExportToolItem.ExportPredicateCache(resource);

        var dirt = Blocks.DIRT.defaultBlockState();
        var dirtKey = cache.findOrCreate(dirt);
        assertEquals("minecraft:dirt_1", dirtKey.key(), "a different predicate must not reuse a colliding key");
        assertTrue(dirtKey.created());
        assertSame(dirtKey, cache.findOrCreate(dirt));
        assertEquals(1, cache.createdPredicates());

        BlockState southFurnace = Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, Direction.SOUTH);
        BlockState litSouthFurnace = southFurnace.setValue(FurnaceBlock.LIT, true);
        var furnaceKey = cache.findOrCreate(southFurnace);
        assertTrue(furnaceKey.created());
        assertSame(furnaceKey, cache.findOrCreate(southFurnace));
        assertEquals(2, cache.createdPredicates());

        assertNotEquals(furnaceKey.key(), cache.findOrCreate(litSouthFurnace).key());
        assertEquals(3, cache.createdPredicates());
        assertSame(dirtKey, cache.findOrCreate(dirt));
        assertEquals(3, cache.createdPredicates(), "cache hits must not inflate the export's created-resource count");
    }

    private static PredicateResource resource(Path directory) {
        FMLPaths.loadAbsolutePaths(directory);
        return new PredicateResource();
    }
}
