package com.lowdragmc.mbd2.common.trait.forgeenergy;

import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.api.recipe.RecipeConsumptionTracker;
import com.lowdragmc.mbd2.common.capability.recipe.ForgeEnergyRecipeCapability;
import com.lowdragmc.mbd2.common.capability.recipe.LongFeRecipeCapability;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class EnergyAdapterParityTest {
    @Test
    void intAndLongForgeViewsHonorTheSameTransferContract() {
        for (IO io : IO.values()) {
            var integer = new CopiableEnergyStorage(100, 50);
            var wide = new CopiableLongFeEnergyContainer(100, 12, 7);
            wide.setEnergyStored(50);
            var intChanges = new AtomicInteger();
            var longChanges = new AtomicInteger();
            integer.setOnContentsChanged(intChanges::incrementAndGet);
            wide.setOnContentsChanged(longChanges::incrementAndGet);
            var intView = new EnergyStorageWrapper(integer, io, 12, 7);
            var longView = new ForgeEnergyAdapters.Wrapper(wide, io);
            int received = io.support(IO.IN) ? 12 : 0;
            int extracted = io.support(IO.OUT) ? 7 : 0;
            for (var view : List.of(intView, longView)) {
                assertEquals(received > 0, view.canReceive());
                assertEquals(extracted > 0, view.canExtract());
                assertEquals(0, view.receiveEnergy(-1, false));
                assertEquals(0, view.extractEnergy(-1, false));
                assertEquals(received, view.receiveEnergy(100, true));
                assertEquals(extracted, view.extractEnergy(100, true));
                assertEquals(50, view.getEnergyStored());
                assertEquals(received, view.receiveEnergy(100, false));
                assertEquals(extracted, view.extractEnergy(100, false));
                assertEquals(50 + received - extracted, view.getEnergyStored());
            }
            assertEquals((received > 0 ? 1 : 0) + (extracted > 0 ? 1 : 0), intChanges.get());
            assertEquals(intChanges.get(), longChanges.get());
        }
    }

    @Test
    void bothRecipeBuffersReturnIdenticalRemaindersBeyondTheIntSumLimit() {
        var integer = new CopiableEnergyStorage(Integer.MAX_VALUE, Integer.MAX_VALUE);
        var wide = new CopiableLongFeEnergyContainer(Integer.MAX_VALUE, 1, 1);
        wide.setEnergyStored(Integer.MAX_VALUE);
        for (RecipeEnergyBuffer buffer : List.of(integer, wide)) {
            for (boolean simulate : List.of(true, false)) {
                try (var recording = RecipeConsumptionTracker.start()) {
                    var remainder = buffer.handleEnergyRecipe(IO.IN, List.of(Integer.MAX_VALUE, 8), simulate,
                            ForgeEnergyRecipeCapability.CAP, "power", Math::toIntExact);
                    assertEquals(List.of(8), remainder);
                    assertEquals(simulate ? Integer.MAX_VALUE : 0, buffer.availableForRecipe(IO.IN));
                    assertEquals(simulate ? List.of() : List.of(Integer.MAX_VALUE),
                            recording.snapshot().get(ForgeEnergyRecipeCapability.CAP));
                }
            }
        }
    }

    @Test
    void onlyForgeViewsClampToIntegerRange() {
        var wide = new CopiableLongFeEnergyContainer(Long.MAX_VALUE, 1, 1);
        assertEquals(List.of(5L), wide.handleEnergyRecipe(IO.OUT, List.of(Long.MAX_VALUE, 5L), false,
                LongFeRecipeCapability.CAP, null, Long::valueOf));
        assertEquals(Long.MAX_VALUE, wide.getEnergyStored());
        var forge = new ForgeEnergyAdapters.Wrapper(wide, IO.BOTH);
        var combined = new ForgeEnergyAdapters.Combined(List.of(forge, new CopiableEnergyStorage(4, 4)));
        assertEquals(Integer.MAX_VALUE, combined.getEnergyStored());
        assertEquals(Integer.MAX_VALUE, combined.getMaxEnergyStored());
    }
}
