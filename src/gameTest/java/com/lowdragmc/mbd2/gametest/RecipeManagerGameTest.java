package com.lowdragmc.mbd2.gametest;

import com.google.gson.JsonObject;
import com.lowdragmc.mbd2.MBD2;
import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeBuilder;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeSerializer;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import com.lowdragmc.mbd2.api.registry.MBDRegistries;
import com.lowdragmc.mbd2.common.event.MBDRegistryEvent;
import com.lowdragmc.mbd2.core.mixins.RecipeManagerAccessor;
import com.lowdragmc.mbd2.integration.kubejs.events.MBDRecipeTypeRegistryEventJS;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GlobalTestReporter;
import net.minecraft.gametest.framework.JUnitLikeTestReporter;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraftforge.common.crafting.conditions.ICondition;
import net.minecraftforge.event.RegisterGameTestsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

import javax.xml.parsers.ParserConfigurationException;
import java.io.File;
import java.util.List;
import java.util.Map;

@GameTestHolder(MBD2.MOD_ID)
@PrefixGameTestTemplate(false)
@Mod.EventBusSubscriber(modid = MBD2.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public class RecipeManagerGameTest {
    private static final MBDRecipeType TYPE = new MBDRecipeType(MBD2.id("gametest_publication"));

    @SubscribeEvent
    public static void recordGameTestResults(RegisterGameTestsEvent event) throws ParserConfigurationException {
        GlobalTestReporter.replaceWith(new JUnitLikeTestReporter(new File("game-test-results.xml")));
    }

    @SubscribeEvent
    public static void registerType(MBDRegistryEvent.MBDRecipeType event) {
        var builtIn = recipe("builtin", 0);
        TYPE.getBuiltinRecipes().put(builtIn.id, builtIn);
        event.register(TYPE);
        var scriptEvent = new MBDRecipeTypeRegistryEventJS();
        scriptEvent.createRecipeType(MBD2.id("gametest_script_type"));
        var removed = MBD2.id("gametest_removed_type");
        event.register(new MBDRecipeType(removed));
        scriptEvent.removeRecipeType(removed);
    }

    @GameTest(template = "empty")
    public static void publishesFinalScriptTypes(GameTestHelper helper) {
        var id = MBD2.id("gametest_script_type");
        var type = MBDRegistries.RECIPE_TYPES.get(id);
        helper.assertTrue(type != null && ForgeRegistries.RECIPE_TYPES.getValue(id) == type, "Missing script type " + id);
        var serializer = ForgeRegistries.RECIPE_SERIALIZERS.getValue(id);
        helper.assertTrue(serializer instanceof MBDRecipeSerializer, "Missing script serializer " + id);
        var json = new JsonObject();
        json.addProperty("type", id.toString());
        helper.assertTrue(serializer.fromJson(MBD2.id("script_recipe"), json).getType() == type, "Incorrect decoded type");
        var removed = MBD2.id("gametest_removed_type");
        helper.assertTrue(!ForgeRegistries.RECIPE_TYPES.containsKey(removed) && !ForgeRegistries.RECIPE_SERIALIZERS.containsKey(removed),
                "Removed type was published to Forge");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void serverReloadPublishesRegisteredRecipe(GameTestHelper helper) {
        var typeId = TYPE.getRegistryName();
        helper.assertTrue(ForgeRegistries.RECIPE_TYPES.getValue(typeId) == TYPE, "Missing Forge recipe type " + typeId);
        helper.assertTrue(MBDRegistries.RECIPE_TYPES.get(typeId) == TYPE, "Missing MBD recipe type " + typeId);
        helper.assertTrue(ForgeRegistries.RECIPE_SERIALIZERS.getValue(typeId) instanceof MBDRecipeSerializer,
                "Missing serializer for " + typeId);

        var manager = helper.getLevel().getServer().getRecipeManager();
        helper.assertTrue(manager instanceof RecipeManagerAccessor, "RecipeManagerAccessor was not applied");
        var id = MBD2.id("gametest_publication/builtin");
        var expected = TYPE.getBuiltinRecipes().get(id);
        helper.assertTrue(expected != null && manager.byKey(id).orElse(null) == expected,
                "Server datapack reload did not publish " + id);
        var bucket = ((RecipeManagerAccessor) manager).getRawRecipes().get(TYPE);
        helper.assertTrue(bucket != null && bucket.get(id) == expected, "Server type index is missing " + id);
        helper.succeed();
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
        return MBDRecipeBuilder.of(MBD2.id("gametest_publication/" + name), TYPE)
                .duration(20).priority(priority).buildRawRecipe();
    }
}
