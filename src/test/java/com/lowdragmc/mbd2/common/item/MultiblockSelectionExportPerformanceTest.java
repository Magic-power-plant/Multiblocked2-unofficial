package com.lowdragmc.mbd2.common.item;

import com.lowdragmc.mbd2.XeiTestBootstrap;
import com.lowdragmc.mbd2.common.gui.editor.PredicateResource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.fml.loading.FMLPaths;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@Tag("performance")
class MultiblockSelectionExportPerformanceTest {
    private static final int DISTINCT_STATES = 4_096;
    private static final int CACHED_CELLS = 1_000_000;

    @BeforeAll
    static void bootstrap() {
        XeiTestBootstrap.init();
    }

    @Test
    void resolvesRichBlockStatesAndMillionCachedCells(@TempDir Path directory) {
        FMLPaths.loadAbsolutePaths(directory);
        List<BlockState> states = selectDistinctStates();
        PredicateResource resource = new PredicateResource();

        long coldStarted = System.nanoTime();
        var cache = new MultiblockSelectionExportToolItem.ExportPredicateCache(resource);
        long checksum = 0;
        for (BlockState state : states) {
            checksum += cache.findOrCreate(state).key().length();
        }
        long coldMillis = (System.nanoTime() - coldStarted) / 1_000_000;
        int created = cache.createdPredicates();
        assertTrue(created > DISTINCT_STATES / 4,
                "the benchmark must exercise substantial predicate creation, not only block-level reuse");
        assertEquals(created, resource.getBuiltinResources().size() - 2);

        long cachedStarted = System.nanoTime();
        for (int cell = 0; cell < CACHED_CELLS; cell++) {
            checksum += cache.findOrCreate(states.get((cell * 31) & (DISTINCT_STATES - 1))).key().length();
        }
        long cachedMillis = (System.nanoTime() - cachedStarted) / 1_000_000;

        assertEquals(created, cache.createdPredicates(), "cached cells must not create additional predicates");
        assertTrue(checksum > 0);
        System.out.printf("Predicate export: %d distinct BlockStates, %d created predicates, cold resolve = %d ms; "
                        + "%d cached cells = %d ms%n",
                states.size(), created, coldMillis, CACHED_CELLS, cachedMillis);
    }

    private static List<BlockState> selectDistinctStates() {
        List<BlockState> available = BuiltInRegistries.BLOCK.stream()
                .flatMap(block -> block.getStateDefinition().getPossibleStates().stream())
                .filter(state -> !state.isAir())
                .toList();
        assertTrue(available.size() >= DISTINCT_STATES,
                "the vanilla registry does not contain enough states for this benchmark");

        List<BlockState> selected = new ArrayList<>(DISTINCT_STATES);
        for (int index = 0; index < DISTINCT_STATES; index++) {
            selected.add(available.get((int) ((long) index * available.size() / DISTINCT_STATES)));
        }
        assertEquals(DISTINCT_STATES, new HashSet<>(selected).size(),
                "sampling must cover distinct states across the whole registry");
        return selected;
    }
}
