package com.lowdragmc.mbd2.common.trait.recipethread;

import com.lowdragmc.mbd2.XeiTestBootstrap;
import com.lowdragmc.lowdraglib.gui.editor.annotation.LDLRegister;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import com.lowdragmc.mbd2.common.blockentity.MachineBlockEntity;
import com.lowdragmc.mbd2.common.machine.MBDMultiblockMachine;
import com.lowdragmc.mbd2.common.machine.definition.MultiblockMachineDefinition;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigMachineSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.ModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class RecipeThreadLifecycleTest {

    @BeforeAll
    static void bootstrap() throws ReflectiveOperationException {
        XeiTestBootstrap.init();
        if (ModList.get() == null) {
            ModList modList = ModList.of(List.of(), List.of());
            var setLoadedMods = ModList.class.getDeclaredMethod("setLoadedMods", List.class);
            setLoadedMods.setAccessible(true);
            setLoadedMods.invoke(modList, List.of());
        }
    }

    @Test
    void structureInvalidationResetsBaseAndEveryExtraLane() {
        var machine = newMultiblockMachine(3);
        RecipeThreadTrait trait = Objects.requireNonNull(RecipeThreadTrait.get(machine));
        var probe = (CountingThreadedRecipeLogic) lane(trait, 2);
        machine.getRecipeLogic().setProgress(7);
        machine.getRecipeLogic().setDuration(14);
        lane(trait, 1).setProgress(11);
        lane(trait, 1).setDuration(22);
        lane(trait, 2).setProgress(13);
        lane(trait, 2).setDuration(26);

        RecipeThreadContext.runWith(machine, 1, () -> {
            machine.onStructureInvalid(true);
            assertSame(lane(trait, 1), machine.getCurrentRecipeLogic());
        });
        assertEquals(2, probe.resetThreadId);

        assertEquals(0, machine.getRecipeLogic().getProgress());
        assertEquals(0, machine.getRecipeLogic().getDuration());
        for (int threadId = 1; threadId <= 2; threadId++) {
            assertEquals(0, lane(trait, threadId).getProgress(), "lane " + threadId + " progress");
            assertEquals(0, lane(trait, threadId).getDuration(), "lane " + threadId + " duration");
        }
    }

    @Test
    void extraLanesTickOnlyWhenControllerIsFormedAndValid() {
        var machine = newMultiblockMachine(2);
        RecipeThreadTrait trait = Objects.requireNonNull(RecipeThreadTrait.get(machine));
        var probe = (CountingThreadedRecipeLogic) lane(trait, 1);

        trait.serverTick();
        assertEquals(0, probe.serverTicks, "an unformed controller must not tick extra lanes");

        machine.setFormed(true);
        trait.serverTick();
        assertEquals(0, probe.serverTicks, "a formed controller must wait for its parts to be validated");

        machine.onStructureFormed();
        trait.serverTick();
        assertEquals(1, probe.serverTicks, "a formed and valid controller must tick extra lanes");
    }

    private static MBDMultiblockMachine newMultiblockMachine(int maxThreads) {
        RecipeThreadTraitDefinition threads = new CountingThreadDefinition();
        threads.setMaxThreads(maxThreads);
        ConfigMachineSettings settings = ConfigMachineSettings.builder()
                .traitDefinition(threads)
                .build();
        var definitionBuilder = MultiblockMachineDefinition.builder();
        definitionBuilder.id(ResourceLocation.fromNamespaceAndPath("mbd2", "thread_lifecycle_test"));
        definitionBuilder.machineSettings(() -> settings);
        MultiblockMachineDefinition definition = definitionBuilder.build();
        definition.loadFactory();
        MachineBlockEntity holder = new MachineBlockEntity(null, BlockPos.ZERO, null,
                blockEntity -> new MBDMultiblockMachine(blockEntity, definition));
        return (MBDMultiblockMachine) holder.getMetaMachine();
    }

    private static ThreadedRecipeLogic lane(RecipeThreadTrait trait, int threadId) {
        return (ThreadedRecipeLogic) Objects.requireNonNull(trait.getRecipeLogic(threadId));
    }

    @LDLRegister(name = "counting_threads", group = "test")
    private static final class CountingThreadDefinition extends RecipeThreadTraitDefinition {
        @Override
        ThreadedRecipeLogic createLane(MBDMachine machine, int threadId) {
            return new CountingThreadedRecipeLogic(machine, threadId);
        }
    }

    private static final class CountingThreadedRecipeLogic extends ThreadedRecipeLogic {
        private int serverTicks;
        private int resetThreadId;

        private CountingThreadedRecipeLogic(MBDMachine machine, int threadId) {
            super(machine, threadId);
        }

        @Override
        public void serverTick() {
            serverTicks++;
        }

        @Override
        public void resetRecipeLogic() {
            resetThreadId = RecipeThreadContext.getThreadId();
            super.resetRecipeLogic();
        }
    }
}
