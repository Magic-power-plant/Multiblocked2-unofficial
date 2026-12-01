package com.lowdragmc.mbd2.api.recipe;

import com.google.common.collect.HashBasedTable;
import com.google.common.collect.Table;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.api.capability.recipe.IRecipeHandler;
import com.lowdragmc.mbd2.api.capability.recipe.RecipeCapability;
import com.lowdragmc.mbd2.api.recipe.content.Content;
import com.lowdragmc.mbd2.common.capability.recipe.ForgeEnergyRecipeCapability;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MBDRecipeTransferTest {
    private final RecipeCapability<Integer> first = ForgeEnergyRecipeCapability.CAP;
    private final RecipeCapability<Integer> second = new ForgeEnergyRecipeCapability() {};
    private final Table<IO, RecipeCapability<?>, List<IRecipeHandler<?>>> handlers = HashBasedTable.create();
    private final MBDRecipe recipe = TestRecipes.builder("transfer").buildRawRecipe();

    @Test
    void laterCapabilityRejectsBeforeAnyCommit() {
        var accepting = new Handler(first, 10);
        var blocked = new Handler(second, 0);
        handlers.put(IO.OUT, first, List.of(accepting));
        handlers.put(IO.BOTH, second, List.of(blocked));
        Map<RecipeCapability<?>, List<Content>> outputs = new LinkedHashMap<>();
        outputs.put(first, List.of(new Content(1, true, 1, 0)));
        outputs.put(second, List.of(new Content(1, true, 1, 0)));
        assertFalse(recipe.handleRecipe(true, IO.OUT, () -> handlers, outputs));
        assertEquals(List.of(1), accepting.simulated);
        assertTrue(accepting.committed.isEmpty());
        assertTrue(blocked.committed.isEmpty());
    }

    @Test
    void namedSlotsPassOnlyTheRolledRemainderToSharedHandlers() {
        var direct = new Handler(first, 1);
        var shared = new Handler(first, 10);
        handlers.put(IO.OUT, first, List.of(direct));
        handlers.put(IO.BOTH, first, List.of(shared));
        recipe.outputs.put(first, List.of(new Content(1, false, 1, 0, 2, 8, "named", "")));
        assertTrue(recipe.handleRecipeIO(IO.OUT, () -> handlers));
        assertEquals(1, direct.simulated.size());
        assertTrue(direct.simulated.get(0) >= 2 && direct.simulated.get(0) <= 8);
        assertEquals(direct.simulated, direct.committed);
        assertEquals(List.of(direct.committed.get(0) - 1), shared.committed);
        assertEquals(shared.simulated, shared.committed);
    }

    @Test
    void distinctNamedHandlerReportsCommitFailure() {
        var handler = new Handler(first, 10) {
            @Override public boolean isDistinct() { return true; }

            @Override public List<Integer> handleRecipeInner(IO io, MBDRecipe recipe, List<Integer> left, String slot, boolean simulate) {
                assertEquals("named", slot);
                return simulate ? null : left;
            }
        };
        handlers.put(IO.IN, first, List.of(handler));
        recipe.inputs.put(first, List.of(new Content(2, false, 1, 0, "named", "")));
        assertFalse(recipe.handleRecipeIOWithResult(IO.IN, () -> handlers).success());
    }

    private static class Handler implements IRecipeHandler<Integer> {
        private final RecipeCapability<Integer> capability;
        private final int capacity;
        final List<Integer> simulated = new ArrayList<>();
        final List<Integer> committed = new ArrayList<>();

        Handler(RecipeCapability<Integer> capability, int capacity) {
            this.capability = capability;
            this.capacity = capacity;
        }

        @Override public RecipeCapability<Integer> getRecipeCapability() { return capability; }
        @Override public Set<String> getSlotNames() { return Set.of("named"); }

        @Override
        public List<Integer> handleRecipeInner(IO io, MBDRecipe recipe, List<Integer> left, String slot, boolean simulate) {
            int amount = left.get(0);
            (simulate ? simulated : committed).add(amount);
            return amount <= capacity ? null : List.of(amount - capacity);
        }
    }
}
