package com.lowdragmc.mbd2.gametest;

import com.lowdragmc.mbd2.MBD2;
import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import com.lowdragmc.mbd2.common.event.MBDRegistryEvent;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraftforge.common.crafting.conditions.ICondition;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;

@GameTestHolder(MBD2.MOD_ID)
@PrefixGameTestTemplate(false)
@Mod.EventBusSubscriber(modid = MBD2.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public class RecipeManagerGameTest {
    private static final MBDRecipeType TYPE = new MBDRecipeType(MBD2.id("gametest_publication"));

    @SubscribeEvent
    public static void registerType(MBDRegistryEvent.MBDRecipeType event) {
        var builtIn = recipe("builtin", 0);
        TYPE.getBuiltinRecipes().put(builtIn.id, builtIn);
        event.register(TYPE);
    }

    @GameTest(template = "empty")
    public static void publishesReloadedAndSynchronizedTables(GameTestHelper helper) {
        var manager = new ReloadableManager();
        manager.reload(helper.getLevel().getServer().getResourceManager());
        var builtIn = TYPE.getBuiltinRecipes().get(MBD2.id("gametest_publication/builtin"));
        helper.assertTrue(manager.byKey(builtIn.id).orElseThrow() == builtIn, "Missing built-in after reload");
        helper.assertTrue(manager.getAllRecipesFor(TYPE).equals(List.of(builtIn)), "Missing built-in type bucket");

        var first = recipe("first", -1);
        manager.replaceRecipes(List.of(builtIn, first, builtIn));
        var candidates = manager.getAllRecipesFor(TYPE);
        helper.assertTrue(candidates.equals(List.of(first, builtIn)), "Incorrect synchronized candidate order");
        helper.assertTrue(candidates == manager.getAllRecipesFor(TYPE), "Candidate list was copied");
        helper.assertTrue(manager.byKey(first.id).orElseThrow() == first, "Name index disagrees with type bucket");
        manager.replaceRecipes(List.of(first));
        helper.assertTrue(manager.byKey(builtIn.id).isEmpty(), "Stale name survived replacement");
        helper.assertTrue(candidates.size() == 2, "Replacement changed the preceding snapshot");
        helper.succeed();
    }

    private static final class ReloadableManager extends RecipeManager {
        ReloadableManager() {
            super(ICondition.IContext.EMPTY);
        }

        void reload(ResourceManager resources) {
            apply(Map.of(), resources, InactiveProfiler.INSTANCE);
        }
    }

    private static MBDRecipe recipe(String name, int priority) {
        return new MBDRecipe(TYPE, MBD2.id("gametest_publication/" + name), Map.of(), Map.of(),
                List.of(), new CompoundTag(), 20, false, false, priority);
    }
}
