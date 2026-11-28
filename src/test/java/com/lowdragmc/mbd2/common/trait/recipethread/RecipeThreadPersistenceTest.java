package com.lowdragmc.mbd2.common.trait.recipethread;

import com.lowdragmc.lowdraglib.utils.TagUtils;
import com.lowdragmc.mbd2.XeiTestBootstrap;
import com.lowdragmc.mbd2.common.blockentity.MachineBlockEntity;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import com.lowdragmc.mbd2.common.machine.definition.MBDMachineDefinition;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigMachineSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecipeThreadPersistenceTest {

    @BeforeAll
    static void bootstrap() {
        XeiTestBootstrap.init();
    }

    @Test
    void changesToAnExtraLaneMarkTheOwningMachineDirty() {
        var dirtyCount = new AtomicInteger();
        var holder = newHolder(dirtyCount);
        var trait = Objects.requireNonNull(RecipeThreadTrait.get(holder.getMetaMachine()));
        trait.serverTick();
        dirtyCount.set(0);

        lane(trait, 1).setProgress(5);
        trait.serverTick();

        assertTrue(dirtyCount.get() > 0);
    }

    @Test
    void extraLaneStateSurvivesManagedSaveAndReload() {
        MachineBlockEntity originalHolder = newHolder();
        MBDMachine originalMachine = (MBDMachine) originalHolder.getMetaMachine();
        RecipeThreadTrait originalTrait = Objects.requireNonNull(RecipeThreadTrait.get(originalMachine));

        ThreadedRecipeLogic one = lane(originalTrait, 1);
        one.setProgress(17);
        one.setDuration(40);
        one.setIdleText("lane.one.idle");
        one.getWhitelist().add("mbd2:alpha");

        ThreadedRecipeLogic two = lane(originalTrait, 2);
        two.setProgress(29);
        two.setDuration(80);
        two.setRunningText("lane.two.running");
        two.getBlacklist().add("mbd2:beta");

        CompoundTag saved = new CompoundTag();
        originalHolder.saveManagedPersistentData(saved, false);

        assertNotNull(TagUtils.getTagExtended(saved, "trait.recipe_thread.extraThreads"),
                "the trait storage must be attached to the machine root storage");

        MachineBlockEntity reloadedHolder = newHolder();
        reloadedHolder.loadManagedPersistentData(saved.copy());

        MBDMachine reloadedMachine = (MBDMachine) reloadedHolder.getMetaMachine();
        RecipeThreadTrait reloadedTrait = Objects.requireNonNull(RecipeThreadTrait.get(reloadedMachine));
        ThreadedRecipeLogic restoredOne = lane(reloadedTrait, 1);
        ThreadedRecipeLogic restoredTwo = lane(reloadedTrait, 2);

        assertEquals(17, restoredOne.getProgress(), "parent RecipeLogic progress must be restored");
        assertEquals(40, restoredOne.getDuration(), "parent RecipeLogic duration must be restored");
        assertEquals("lane.one.idle", restoredOne.getIdleText());
        assertEquals(Set.of("mbd2:alpha"), restoredOne.getWhitelist());

        assertEquals(29, restoredTwo.getProgress());
        assertEquals(80, restoredTwo.getDuration());
        assertEquals("lane.two.running", restoredTwo.getRunningText());
        assertEquals(Set.of("mbd2:beta"), restoredTwo.getBlacklist());

        assertEquals(1, restoredOne.getThreadId());
        assertEquals(2, restoredTwo.getThreadId());
        assertSame(reloadedMachine, restoredOne.getMachine(), "lane 1 must remain bound to the reloaded machine");
        assertSame(reloadedMachine, restoredTwo.getMachine(), "lane 2 must remain bound to the reloaded machine");
    }

    private static MachineBlockEntity newHolder() {
        return newHolder(new AtomicInteger());
    }

    private static MachineBlockEntity newHolder(AtomicInteger dirtyCount) {
        RecipeThreadTraitDefinition threads = new RecipeThreadTraitDefinition();
        threads.setMaxThreads(3);
        ConfigMachineSettings settings = ConfigMachineSettings.builder()
                .traitDefinition(threads)
                .build();
        MBDMachineDefinition definition = MBDMachineDefinition.builder()
                .id(ResourceLocation.fromNamespaceAndPath("mbd2", "persistence_test"))
                .machineSettings(() -> settings)
                .build();
        definition.loadFactory();
        return new MachineBlockEntity(null, BlockPos.ZERO, null,
                holder -> new MBDMachine(holder, definition) {
                    @Override
                    public void markDirty() {
                        dirtyCount.incrementAndGet();
                    }
                });
    }

    private static ThreadedRecipeLogic lane(RecipeThreadTrait trait, int threadId) {
        return (ThreadedRecipeLogic) Objects.requireNonNull(trait.getRecipeLogic(threadId));
    }
}
