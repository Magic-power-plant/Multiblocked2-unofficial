package com.lowdragmc.mbd2.common.machine;

import com.lowdragmc.mbd2.XeiTestBootstrap;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.common.blockentity.MachineBlockEntity;
import com.lowdragmc.mbd2.common.capability.recipe.ForgeEnergyRecipeCapability;
import com.lowdragmc.mbd2.common.capability.recipe.LongFeRecipeCapability;
import com.lowdragmc.mbd2.common.machine.definition.MBDMachineDefinition;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigMachineSettings;
import com.lowdragmc.mbd2.common.trait.forgeenergy.ForgeEnergyCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.forgeenergy.ForgeEnergyCapabilityTraitDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RecipeCapabilitySnapshotTest {
    @Test
    void rebuildPublishesFrozenIndexesIncludingFallbackHandlers() {
        XeiTestBootstrap.init();
        var energy = new ForgeEnergyCapabilityTraitDefinition();
        var settings = ConfigMachineSettings.builder().traitDefinition(energy).build();
        var definition = MBDMachineDefinition.builder()
                .id(ResourceLocation.fromNamespaceAndPath("mbd2", "snapshot_test"))
                .machineSettings(() -> settings).build();
        definition.loadFactory();
        var holder = new MachineBlockEntity(null, BlockPos.ZERO, null, blockEntity -> new MBDMachine(blockEntity, definition));
        var machine = (MBDMachine) holder.getMetaMachine();
        var trait = (ForgeEnergyCapabilityTrait) machine.getAdditionalTraits().get(0);
        var originalIO = trait.getHandlerIO();
        var oldTable = machine.getRecipeCapabilitiesProxy();
        var newIO = originalIO == IO.IN ? IO.OUT : IO.IN;
        trait.setHandlerIO(newIO);
        var newTable = machine.getRecipeCapabilitiesProxy();
        assertNotSame(oldTable, newTable);
        assertFalse(newTable.contains(originalIO, ForgeEnergyRecipeCapability.CAP));
        assertTrue(newTable.contains(newIO, LongFeRecipeCapability.CAP));
        assertTrue(oldTable.contains(originalIO, LongFeRecipeCapability.CAP));
        assertFalse(oldTable.contains(newIO, ForgeEnergyRecipeCapability.CAP));
        assertThrows(UnsupportedOperationException.class, newTable::clear);
        assertThrows(UnsupportedOperationException.class, () -> oldTable.get(originalIO, ForgeEnergyRecipeCapability.CAP).clear());
    }
}
