package com.lowdragmc.mbd2.api.recipe;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class MBDRecipeTypeProxyExpansionTest {

    @Test
    void registeredConverterReceivesTargetAndTraversalWithoutSubclassing() {
        var source = type("converter_source");
        var target = type("converter_target");
        var sourceId = id("converter_recipe");
        var original = recipe(source, sourceId);
        var registry = com.lowdragmc.mbd2.api.registry.MBDRegistries.PROXY_RECIPE_CONVERTERS;
        registry.unfreeze();
        try {
            registry.register(sourceId, new ProxyRecipeConverter() {
                public boolean supports(RecipeType<?> type) { return type == source; }
                public MBDRecipe convert(MBDRecipeType receiver, RecipeType<?> type, ResourceLocation id, Recipe<?> recipe, int traversal) {
                    assertEquals(target, receiver);
                    assertEquals(sourceId, id);
                    assertEquals(original, recipe);
                    return receiver.recipeBuilder(receiver.getProxyRecipeId(id)).priority(traversal).buildRawRecipe();
                }
            });
            var converted = ProxyRecipeConverter.convertRegistered(target, source, sourceId, original, 3);
            assertEquals(3, converted.priority);
            assertEquals(id("converter_target/converter_recipe"), converted.id);
            assertEquals(target, converted.recipeType);
        } finally {
            registry.remove(sourceId);
            registry.freeze();
        }
    }

    @Test
    void normalRecipeTablesExpandChainedProxiesRegardlessOfOrder() {
        var sourceType = type("source");
        var first = new ProxyTestRecipeType(id("first"), sourceType);
        var second = new ProxyTestRecipeType(id("second"), first);
        var sourceId = id("source_recipe");
        var sourceRecipe = recipe(sourceType, sourceId);

        Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> recipes = new LinkedHashMap<>();
        recipes.put(sourceType, new LinkedHashMap<>(Map.of(sourceId, sourceRecipe)));

        MBDRecipeType.onRecipeManagerLoaded(recipes, List.of(second, first));

        var firstId = id("first/source_recipe");
        var secondId = id("second/first/source_recipe");
        assertNotNull(recipes.get(first).get(firstId));
        assertNotNull(recipes.get(second).get(secondId));
        assertEquals(first, ((MBDRecipe) recipes.get(first).get(firstId)).recipeType);
        assertEquals(second, ((MBDRecipe) recipes.get(second).get(secondId)).recipeType);
    }

    @Test
    void kubeJsRecipeTablesExpandChainedProxiesRegardlessOfOrder() {
        var sourceType = type("kjs_source");
        var first = new ProxyTestRecipeType(id("kjs_first"), sourceType);
        var second = new ProxyTestRecipeType(id("kjs_second"), first);
        var sourceId = id("kjs_recipe");
        var sourceRecipe = recipe(sourceType, sourceId);
        Map<ResourceLocation, Recipe<?>> recipes = new LinkedHashMap<>();
        recipes.put(sourceId, sourceRecipe);

        MBDRecipeType.onRecipeManagerLoadedKjs(recipes, List.of(second, first));

        assertNotNull(recipes.get(id("kjs_first/kjs_recipe")));
        assertNotNull(recipes.get(id("kjs_second/kjs_first/kjs_recipe")));
    }

    @Test
    void normalRecipeTablesTraverseEachProxySourceByPolicy() {
        var sourceType = type("traversal_source");
        var target = new ProxyTestRecipeType(id("traversal_target"), sourceType);
        var sourceId = id("traversal_recipe");
        Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> recipes = new LinkedHashMap<>();
        recipes.put(sourceType, new LinkedHashMap<>(Map.of(sourceId, recipe(sourceType, sourceId))));

        MBDRecipeType.onRecipeManagerLoaded(recipes, List.of(target), (receivingType, source) -> 2);

        assertEquals(List.of(1, 2), target.traversals);
        assertEquals(2, ((MBDRecipe) recipes.get(target).get(id("traversal_target/traversal_recipe"))).priority);
    }

    @Test
    void kubeJsRecipeTablesTraverseEachProxySourceByPolicy() {
        var sourceType = type("kjs_traversal_source");
        var target = new ProxyTestRecipeType(id("kjs_traversal_target"), sourceType);
        var sourceId = id("kjs_traversal_recipe");
        Map<ResourceLocation, Recipe<?>> recipes = new LinkedHashMap<>();
        recipes.put(sourceId, recipe(sourceType, sourceId));

        MBDRecipeType.onRecipeManagerLoadedKjs(recipes, List.of(target), (receivingType, source) -> 2);

        assertEquals(List.of(1, 2), target.traversals);
        assertEquals(2, ((MBDRecipe) recipes.get(id("kjs_traversal_target/kjs_traversal_recipe"))).priority);
    }

    @Test
    void cyclicProxyConfigurationTerminatesWithFiniteEntries() {
        var sourceType = type("cycle_source");
        var first = new ProxyTestRecipeType(id("cycle_first"), sourceType);
        var second = new ProxyTestRecipeType(id("cycle_second"), first);
        // Add the back edge after construction so the two types form a cycle.
        first.addProxyRecipeType(second);
        var sourceId = id("cycle_recipe");
        var recipes = new LinkedHashMap<RecipeType<?>, Map<ResourceLocation, Recipe<?>>>();
        recipes.put(sourceType, new LinkedHashMap<>(Map.of(sourceId, recipe(sourceType, sourceId))));

        MBDRecipeType.onRecipeManagerLoaded(recipes, List.of(second, first));

        // The source, first-level, and second-level recipes are retained; no
        // path can repeat a type after the cycle guard has seen it.
        assertEquals(3, recipes.values().stream().mapToInt(Map::size).sum());
    }

    @Test
    void traversalPolicyIsScopedToReceivingRecipeType() {
        var sourceType = type("target_scoped_source");
        var first = new ProxyTestRecipeType(id("target_scoped_first"), sourceType);
        var second = new ProxyTestRecipeType(id("target_scoped_second"), sourceType);
        var sourceId = id("target_scoped_recipe");
        Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> recipes = new LinkedHashMap<>();
        recipes.put(sourceType, new LinkedHashMap<>(Map.of(sourceId, recipe(sourceType, sourceId))));

        MBDRecipeType.onRecipeManagerLoaded(recipes, List.of(first, second),
                (receivingType, source) -> receivingType == first ? 2 : 1);

        assertEquals(List.of(1, 2), first.traversals);
        assertEquals(List.of(1), second.traversals);
    }

    @Test
    void duplicateBuiltinIdsAreScopedToTheirRecipeTypes() {
        var gasType = type("builtin_gas");
        var testType = type("builtin_test");
        var sharedId = ResourceLocation.fromNamespaceAndPath("minecraft", "unique_id");
        var gasRecipe = recipe(gasType, sharedId);
        var testRecipe = recipe(testType, sharedId);
        gasType.getBuiltinRecipes().put(sharedId, gasRecipe);
        testType.getBuiltinRecipes().put(sharedId, testRecipe);

        Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> recipes = new LinkedHashMap<>();
        MBDRecipeType.onRecipeManagerLoaded(recipes, List.of(gasType, testType));

        var gasRuntimeId = id("builtin_gas/unique_id");
        var testRuntimeId = id("builtin_test/unique_id");
        assertNotNull(recipes.get(gasType).get(gasRuntimeId));
        assertNotNull(recipes.get(testType).get(testRuntimeId));
        assertEquals(gasType, ((MBDRecipe) recipes.get(gasType).get(gasRuntimeId)).recipeType);
        assertEquals(testType, ((MBDRecipe) recipes.get(testType).get(testRuntimeId)).recipeType);
        assertEquals(sharedId, gasRecipe.getId());
        assertEquals(sharedId, testRecipe.getId());
        assertEquals(1, gasType.getBuiltinRecipes().size());
        assertEquals(1, testType.getBuiltinRecipes().size());
        assertNotNull(gasType.getBuiltinRecipes().get(gasRuntimeId));
        assertNotNull(testType.getBuiltinRecipes().get(testRuntimeId));

        // Reload passes can observe their own generated ids; scoping must stay stable.
        MBDRecipeType.onRecipeManagerLoaded(recipes, List.of(gasType, testType));
        assertNotNull(recipes.get(gasType).get(gasRuntimeId));
        assertNotNull(recipes.get(testType).get(testRuntimeId));
        assertNotNull(gasType.getBuiltinRecipes().get(gasRuntimeId));
        assertNotNull(testType.getBuiltinRecipes().get(testRuntimeId));
    }

    @Test
    void duplicateBuiltinIdsAreScopedInKubeJsTable() {
        var gasType = type("kjs_builtin_gas");
        var testType = type("kjs_builtin_test");
        var sharedId = ResourceLocation.fromNamespaceAndPath("minecraft", "unique_id");
        gasType.getBuiltinRecipes().put(sharedId, recipe(gasType, sharedId));
        testType.getBuiltinRecipes().put(sharedId, recipe(testType, sharedId));
        Map<ResourceLocation, Recipe<?>> recipes = new LinkedHashMap<>();

        MBDRecipeType.onRecipeManagerLoadedKjs(recipes, List.of(gasType, testType));

        assertNotNull(recipes.get(id("kjs_builtin_gas/unique_id")));
        assertNotNull(recipes.get(id("kjs_builtin_test/unique_id")));
    }

    @Test
    void kubeJsTraversalPolicyIsScopedToReceivingRecipeType() {
        var sourceType = type("kjs_target_scoped_source");
        var first = new ProxyTestRecipeType(id("kjs_target_scoped_first"), sourceType);
        var second = new ProxyTestRecipeType(id("kjs_target_scoped_second"), sourceType);
        var sourceId = id("kjs_target_scoped_recipe");
        Map<ResourceLocation, Recipe<?>> recipes = new LinkedHashMap<>();
        recipes.put(sourceId, recipe(sourceType, sourceId));

        MBDRecipeType.onRecipeManagerLoadedKjs(recipes, List.of(first, second),
                (receivingType, source) -> receivingType == first ? 2 : 1);

        assertEquals(List.of(1, 2), first.traversals);
        assertEquals(List.of(1), second.traversals);
    }

    private static MBDRecipeType type(String path) {
        return new ProxyTestRecipeType(id(path));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("mbd2", path);
    }

    private static MBDRecipe recipe(MBDRecipeType type, ResourceLocation id) {
        return TestRecipes.builder(id).recipeType(type).buildRawRecipe();
    }

    /**
     * Unit tests do not bootstrap Forge registries, while production conversion
     * emits a Forge event when its source type is registered. This test variant
     * preserves the MBD-to-MBD conversion behavior without requiring that
     * runtime registry bootstrap.
     */
    private static final class ProxyTestRecipeType extends MBDRecipeType {
        private final List<Integer> traversals = new java.util.ArrayList<>();

        private ProxyTestRecipeType(ResourceLocation registryName, RecipeType<?>... proxyRecipes) {
            super(registryName, proxyRecipes);
        }

        @Override
        public MBDRecipe toMBDrecipe(RecipeType<?> recipeType, ResourceLocation sourceId, Recipe<?> sourceRecipe, int traversal) {
            traversals.add(traversal);
            if (!(sourceRecipe instanceof MBDRecipe source)
                    || source.recipeType == this
                    || sourceRecipe.getType() == this) {
                return null;
            }
            var targetId = ResourceLocation.fromNamespaceAndPath(
                    getRegistryName().getNamespace(),
                    getRegistryName().getPath() + "/" + sourceId.getPath());
            var converted = source.copy(targetId);
            converted.recipeType = this;
            converted.priority = traversal;
            return converted;
        }
    }
}
