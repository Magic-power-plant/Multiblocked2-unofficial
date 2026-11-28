package com.lowdragmc.mbd2.api.recipe;

import com.google.common.collect.ImmutableTable;
import com.google.common.collect.Table;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.api.capability.recipe.IRecipeHandler;
import com.lowdragmc.mbd2.api.capability.recipe.RecipeCapability;
import com.lowdragmc.mbd2.api.machine.IMachine;
import com.lowdragmc.mbd2.config.ConfigHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecipeLogicSearchRetryTest {

    @Test
    void consumesDetachedSearchResultsWithoutCallingLiveSearch() {
        boolean previous = ConfigHolder.asyncRecipeSearching;
        try {
            ConfigHolder.asyncRecipeSearching = true;
            var logic = new SearchProbeLogic(new ProbeMachine()) {
                @Override
                protected Supplier<List<MBDRecipe>> captureSearchTask() {
                    return List::of;
                }
            };
            logic.findAndHandleRecipe();
            assertTrue(logic.completableFuture.join().isEmpty());
            logic.findAndHandleRecipe();
            assertNull(logic.completableFuture);
            assertEquals(0, ((SearchProbeLogic) logic).searchCount);
        } finally {
            ConfigHolder.asyncRecipeSearching = previous;
        }
    }

    @Test
    void enablingAsyncOnExistingConfigsStillRunsLiveHandlerSearchInline() {
        boolean previous = ConfigHolder.asyncRecipeSearching;
        try {
            ConfigHolder.asyncRecipeSearching = true;
            var logic = new SearchProbeLogic(new ProbeMachine());
            logic.findAndHandleRecipe();
            assertEquals(1, logic.searchCount);
            assertNull(logic.completableFuture);
        } finally {
            ConfigHolder.asyncRecipeSearching = previous;
        }
    }

    @Test
    void resetDiscardsPendingSearchAndFuelState() {
        var logic = new SearchProbeLogic(new ProbeMachine());
        var pending = new CompletableFuture<List<MBDRecipe>>();
        logic.completableFuture = pending;
        logic.setFuelTime(7);
        logic.setFuelMaxTime(10);

        logic.resetRecipeLogic();

        assertTrue(pending.isCancelled());
        assertNull(logic.completableFuture);
        assertEquals(0, logic.getFuelTime());
        assertEquals(0, logic.getFuelMaxTime());
    }

    @Test
    void failedSearchWaitsTwentyTicksBeforeRetryingAndThenRestoresNormalPolling() {
        boolean previousAsyncSearching = ConfigHolder.asyncRecipeSearching;
        ConfigHolder.asyncRecipeSearching = false;
        try {
            var machine = new ProbeMachine();
            var logic = new SearchProbeLogic(machine);
            machine.recipeLogic = logic;
            logic.completableFuture = CompletableFuture.failedFuture(new IllegalStateException("expected test failure"));

            logic.findAndHandleRecipe();

            assertNull(logic.completableFuture, "a failed future must not be replaced immediately");
            assertEquals(0, logic.searchCount);

            for (int tick = 1; tick < 20; tick++) {
                machine.timer = tick;
                logic.serverTick();
            }
            assertEquals(0, logic.searchCount, "ticks 1 through 19 must remain in backoff");

            machine.timer = 20;
            logic.serverTick();
            assertEquals(1, logic.searchCount, "the first retry must run exactly when the 20-tick backoff expires");

            for (int tick = 21; tick < 25; tick++) {
                machine.timer = tick;
                logic.serverTick();
            }
            assertEquals(1, logic.searchCount);
            machine.timer = 25;
            logic.serverTick();
            assertEquals(2, logic.searchCount, "a successful retry must restore the normal five-tick polling cadence");
        } finally {
            ConfigHolder.asyncRecipeSearching = previousAsyncSearching;
        }
    }

    private static class SearchProbeLogic extends RecipeLogic {
        private int searchCount;

        private SearchProbeLogic(IMachine machine) {
            super(machine);
        }

        @Override
        protected List<MBDRecipe> searchRecipe() {
            searchCount++;
            return List.of();
        }
    }

    private static final class ProbeMachine implements IMachine {
        private RecipeLogic recipeLogic;
        private long timer;

        @Override
        public BlockEntity getHolder() {
            return null;
        }

        @Override
        public BlockPos getPos() {
            return BlockPos.ZERO;
        }

        @Override
        public long getOffset() {
            return 0;
        }

        @Override
        public long getOffsetTimer() {
            return timer;
        }

        @Override
        public Optional<Direction> getFrontFacing() {
            return Optional.empty();
        }

        @Override
        public boolean isFacingValid(Direction facing) {
            return false;
        }

        @Override
        public void setFrontFacing(Direction facing) {
        }

        @Override
        public MBDRecipeType getRecipeType() {
            return null;
        }

        @Override
        public RecipeLogic getRecipeLogic() {
            return recipeLogic;
        }

        @Override
        public Table<IO, RecipeCapability<?>, List<IRecipeHandler<?>>> getRecipeCapabilitiesProxy() {
            return ImmutableTable.of();
        }
    }
}
