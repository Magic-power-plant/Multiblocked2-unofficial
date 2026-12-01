package com.lowdragmc.mbd2.common.recipe;

import com.google.common.collect.ImmutableTable;
import com.google.common.collect.Table;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.api.capability.recipe.IRecipeCapabilityHolder;
import com.lowdragmc.mbd2.api.capability.recipe.IRecipeHandler;
import com.lowdragmc.mbd2.api.capability.recipe.RecipeCapability;
import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import com.lowdragmc.mbd2.api.recipe.TestRecipes;
import com.lowdragmc.mbd2.api.recipe.content.Content;
import com.lowdragmc.mbd2.common.capability.recipe.ForgeEnergyRecipeCapability;
import com.lowdragmc.mbd2.performance.StressTestSupport;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.crafting.conditions.ICondition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class RecipeTablePublisherTest {
    private static final ResourceLocation SOAK_ID = ResourceLocation.fromNamespaceAndPath("croparia", "soak/sculk_sensor");

    @Test
    void indexedSearchUsesLiveSignaturesAndRechecksEditedRecipes() {
        var cap = new ForgeEnergyRecipeCapability() {
            @Override public Object inputSignature(Object value) { return value; }
        };
        var type = new MBDRecipeType(ResourceLocation.fromNamespaceAndPath("mbd2", "index_test"));
        var first = mbdRecipe(type, ResourceLocation.fromNamespaceAndPath("mbd2", "first"));
        var second = mbdRecipe(type, ResourceLocation.fromNamespaceAndPath("mbd2", "second"));
        first.inputs.put(cap, List.of(new Content(1, false, 1, 0)));
        second.inputs.put(cap, List.of(new Content(2, true, 1, 0)));
        var manager = new PublishedManager(RecipeTablePublisher.replace(List.of(first, second)));
        int[] available = {1};
        boolean[] known = {true};
        var simulations = new ArrayList<Integer>();
        IRecipeHandler<Integer> handler = new IRecipeHandler<>() {
            public RecipeCapability<Integer> getRecipeCapability() { return cap; }
            public boolean collectInputSignatures(java.util.function.Consumer<Object> keys) {
                keys.accept(available[0]);
                return known[0];
            }
            public List<Integer> handleRecipeInner(IO io, MBDRecipe recipe, List<Integer> left, String slot, boolean simulate) {
                simulations.add(left.get(0));
                return left.get(0) == available[0] ? null : left;
            }
        };
        IRecipeCapabilityHolder holder = () -> ImmutableTable.of(IO.BOTH, cap, List.of(handler));
        assertEquals(List.of(first), type.searchRecipe(manager, holder));
        assertEquals(List.of(1), simulations);
        available[0] = 2;
        assertEquals(List.of(second), type.searchRecipe(manager, holder));
        first.inputs.get(cap).get(0).content = 2;
        assertEquals(List.of(first, second), type.searchRecipe(manager, holder));
        known[0] = false;
        available[0] = 1;
        simulations.clear();
        assertEquals(List.of(), type.searchRecipe(manager, holder));
        assertEquals(List.of(2, 2), simulations);
    }

    @Test
    @Tag("performance")
    void measuresExhaustiveRecipeSearch() {
        StressTestSupport.requireStressScale();
        var type = new MBDRecipeType(ResourceLocation.fromNamespaceAndPath("mbd2", "stress"));
        var loaded = new ArrayList<Recipe<?>>();
        for (int index = 0; index < 128; index++) {
            var recipe = mbdRecipe(type, ResourceLocation.fromNamespaceAndPath("mbd2", "stress/" + index));
            recipe.priority = 127 - index;
            loaded.add(recipe);
        }
        var tables = RecipeTablePublisher.replace(loaded);
        var manager = new PublishedManager(tables);
        for (int warmup = 0; warmup < 4096; warmup++) type.searchRecipe(manager, SEARCH_HOLDER);

        long[] visits = {0};
        long[] matches = {0};
        StressTestSupport.measureSearchAllocations("recipe-exhaustive-type-search", () -> {
            for (int search = 0; search < StressTestSupport.MACHINE_COUNT; search++) {
                matches[0] += type.searchRecipe(manager, SEARCH_HOLDER, recipe -> {
                    visits[0]++;
                    return true;
                }).size();
            }
        });
        assertEquals((long) StressTestSupport.MACHINE_COUNT * loaded.size(), visits[0]);
        assertEquals(visits[0], matches[0]);
    }

    private static final IRecipeCapabilityHolder SEARCH_HOLDER = new IRecipeCapabilityHolder() {
        @Override public boolean hasProxies() { return true; }
        @Override public Table<IO, RecipeCapability<?>, List<IRecipeHandler<?>>> getRecipeCapabilitiesProxy() {
            return ImmutableTable.of();
        }
    };

    // Adapt the publisher output to the RecipeManager lookup API used by searchRecipe.
    private static final class PublishedManager extends RecipeManager {
        private final RecipeTablePublisher.Tables tables;

        PublishedManager(RecipeTablePublisher.Tables tables) {
            super(ICondition.IContext.EMPTY);
            this.tables = tables;
        }

        @Override
        public <C extends Container, T extends Recipe<C>> List<T> getAllRecipesFor(RecipeType<T> type) {
            var candidates = RecipeTablePublisher.candidates(tables.recipes(), type);
            return candidates == null ? super.getAllRecipesFor(type) : candidates;
        }

        @Override
        public Optional<? extends Recipe<?>> byKey(ResourceLocation id) {
            return Optional.ofNullable(tables.byName().get(id));
        }
    }

    @Test
    void candidateLookupDefersToVanillaUntilAnMbdBucketHasBeenPublished() {
        var type = new MBDRecipeType(ResourceLocation.fromNamespaceAndPath("mbd2", "machine"));
        assertNull(RecipeTablePublisher.candidates(Map.of(), type));
        assertNull(RecipeTablePublisher.candidates(Map.of(type, new HashMap<>()), type));

        var published = RecipeTablePublisher.reload(Map.of(), List.of(type));
        assertEquals(List.of(), RecipeTablePublisher.candidates(published.recipes(), type));
    }

    @Test
    void sharesReloadedCandidatesAndHonorsLivePriorityAndFuelChanges() {
        var type = new MBDRecipeType(ResourceLocation.fromNamespaceAndPath("mbd2", "machine")).setRequireFuelForWorking(true);
        var first = mbdRecipe(type, ResourceLocation.fromNamespaceAndPath("aaa", "z"));
        var second = mbdRecipe(type, ResourceLocation.fromNamespaceAndPath("bbb", "a"));
        var fuel = mbdRecipe(type, ResourceLocation.fromNamespaceAndPath("bbb", "fuel"));
        fuel.isFuel = true;
        fuel.priority = -1;
        var tables = RecipeTablePublisher.replace(List.of(second, first, fuel));
        assertEquals(List.of(fuel, first, second), new PublishedManager(tables).getAllRecipesFor(type));
        tables = RecipeTablePublisher.reload(tables.recipes(), List.of());
        var manager = new PublishedManager(tables);
        var snapshot = manager.getAllRecipesFor(type);
        assertSame(snapshot, manager.getAllRecipesFor(type));
        assertEquals(List.of(fuel, first, second), snapshot);
        assertThrows(UnsupportedOperationException.class, snapshot::clear);
        var ids = new LinkedHashSet<>(List.of(second.id, fuel.id, first.id));
        assertEquals(List.of(first, second), type.searchRecipesById(manager, SEARCH_HOLDER, ids));
        second.priority = -2;
        assertEquals(List.of(second, first), type.searchRecipe(manager, SEARCH_HOLDER));
        second.isFuel = true;
        assertEquals(List.of(second, fuel), type.searchFuelRecipe(manager, SEARCH_HOLDER));
        assertEquals(List.of(first), type.searchRecipesById(manager, SEARCH_HOLDER, ids));

        tables = RecipeTablePublisher.replace(List.of(first));
        assertEquals(List.of(first), new PublishedManager(tables).getAllRecipesFor(type));
        assertEquals(List.of(fuel, first, second), snapshot);
    }

    @Test
    void reloadUsesDatapackKeyWhenMbdRecipesSharePriorityAndReportedId() {
        var type = new MBDRecipeType(ResourceLocation.fromNamespaceAndPath("mbd2", "machine"));
        var first = mbdRecipe(type, SOAK_ID);
        var second = mbdRecipe(type, SOAK_ID);
        var alias = ResourceLocation.fromNamespaceAndPath("croparia", "soak/z_alias");
        var tables = RecipeTablePublisher.reload(Map.of(type, Map.of(alias, second, SOAK_ID, first)), List.of());
        var manager = new PublishedManager(tables);
        assertEquals(List.of(first, second), manager.getAllRecipesFor(type));
        assertSame(second, manager.byKey(alias).orElseThrow());
        assertEquals(List.of(first, second), type.searchRecipesById(manager, SEARCH_HOLDER,
                new LinkedHashSet<>(List.of(alias, SOAK_ID))));
    }

    @Test
    void reloadedTypeAliasesDoNotConflict() {
        var soakType = externalType();
        var extraType = externalType();
        var soak = new ExternalRecipe(SOAK_ID, soakType);
        var unrelated = new ExternalRecipe(ResourceLocation.fromNamespaceAndPath("croparia", "soak/stone"), soakType);
        Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> original = new LinkedHashMap<>();
        original.put(soakType, Map.of(SOAK_ID, soak, unrelated.getId(), unrelated));
        original.put(extraType, Map.of(SOAK_ID, soak));
        var manager = RecipeTablePublisher.reload(original, List.of());

        assertEquals(original, manager.recipes());
        assertEquals(Map.of(SOAK_ID, soak, unrelated.getId(), unrelated), manager.byName());
        assertSame(soak, original.get(extraType).get(SOAK_ID));
        assertNotSame(original.get(extraType), manager.recipes().get(extraType));
        assertNull(RecipeTablePublisher.candidates(manager.recipes(), soakType));
    }

    @Test
    void reloadRetainsDatapackKeysWhenDistinctRecipesReportTheSameId() {
        var type = externalType();
        var first = new ExternalRecipe(SOAK_ID, type);
        var second = new ExternalRecipe(SOAK_ID, type);
        var calibratedId = ResourceLocation.fromNamespaceAndPath("croparia", "soak/calibrated_sculk_sensor");
        // Some serializers keep IDs outside their value objects. Equal recipe
        // values can then report one ID despite having distinct datapack keys.
        assertNotSame(first, second);
        assertEquals(first, second);
        Map<ResourceLocation, Recipe<?>> entries = Map.of(SOAK_ID, first, calibratedId, second);
        var manager = RecipeTablePublisher.reload(Map.of(type, entries), List.of());

        assertEquals(entries, manager.byName());
        assertSame(first, manager.byName().get(SOAK_ID));
        assertSame(second, manager.byName().get(calibratedId));
        assertEquals(Map.of(type, entries), manager.recipes());
    }

    @Test
    void reloadRetainsDifferentKeysForTheSameRecipeInstance() {
        var recipe = new ExternalRecipe(SOAK_ID, externalType());
        var aliasId = ResourceLocation.fromNamespaceAndPath("croparia", "soak/alias");
        Map<ResourceLocation, Recipe<?>> entries = Map.of(SOAK_ID, recipe, aliasId, recipe);
        var manager = RecipeTablePublisher.reload(Map.of(recipe.getType(), entries), List.of());

        assertEquals(entries, manager.byName());
        assertEquals(Map.of(recipe.getType(), entries), manager.recipes());
    }

    @Test
    void reloadPreservesEmptyTypeBucketsAndDropsStaleNames() {
        var recipe = new ExternalRecipe(SOAK_ID, externalType());
        var previous = RecipeTablePublisher.reload(Map.of(recipe.getType(), Map.of(SOAK_ID, recipe)), List.of());
        var manager = RecipeTablePublisher.reload(Map.of(recipe.getType(), Map.of()), List.of());

        assertSame(recipe, previous.byName().get(SOAK_ID));
        assertEquals(Map.of(recipe.getType(), Map.of()), manager.recipes());
        assertTrue(manager.byName().isEmpty());
    }

    @Test
    void reloadResolvesMbdCollisionsWithoutChangingExternalDatapackKeys() {
        var type = externalType();
        var external = new ExternalRecipe(SOAK_ID, type);
        var datapackId = ResourceLocation.fromNamespaceAndPath("croparia", "soak/calibrated_sculk_sensor");
        var proxyType = new MBDRecipeType(ResourceLocation.fromNamespaceAndPath("mbd2", "proxy"));
        var proxy = mbdRecipe(proxyType, datapackId);
        var unique = mbdRecipe(proxyType, ResourceLocation.fromNamespaceAndPath("mbd2", "proxy/unique"));
        for (var externalFirst : List.of(true, false)) {
            Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> tables = new LinkedHashMap<>();
            tables.put(type, Map.of(datapackId, external));
            tables.put(proxyType, Map.of(datapackId, proxy, unique.getId(), unique));
            if (!externalFirst) {
                tables.remove(type);
                tables.put(type, Map.of(datapackId, external));
            }
            var manager = RecipeTablePublisher.reload(tables, List.of());

            assertEquals(Map.of(datapackId, external, unique.getId(), unique), manager.byName());
            assertEquals(Map.of(type, Map.of(datapackId, external),
                    proxyType, Map.of(unique.getId(), unique)), manager.recipes());
            assertSame(proxy, tables.get(proxyType).get(datapackId));
        }
    }

    @Test
    void synchronizedRepeatedReferenceIsIdempotent() {
        var soak = new ExternalRecipe(SOAK_ID, externalType());
        var manager = RecipeTablePublisher.replace(List.of(soak, soak, soak));
        assertEquals(Map.of(soak.getType(), Map.of(SOAK_ID, soak)), manager.recipes());
        assertEquals(Map.of(SOAK_ID, soak), manager.byName());
    }

    @Test
    void distinctExternalRecipesWithSameTypeAndIdStillFail() {
        var type = externalType();
        var first = new ExternalRecipe(SOAK_ID, type);
        var second = new ExternalRecipe(SOAK_ID, type);
        // Equal values are still distinct recipes; identity, not equals(), defines an alias.
        assertEquals(first, second);
        var error = assertThrows(IllegalStateException.class,
                () -> RecipeTablePublisher.replace(List.of(first, first, second)));
        assertTrue(error.getMessage().contains(SOAK_ID.toString()));
    }

    @Test
    void distinctExternalRecipesWithSameIdAcrossTypesStillFail() {
        var first = new ExternalRecipe(SOAK_ID, externalType());
        var second = new ExternalRecipe(SOAK_ID, externalType());
        var error = assertThrows(IllegalArgumentException.class,
                () -> RecipeTablePublisher.replace(List.of(first, second)));
        assertTrue(error.getMessage().contains(SOAK_ID.toString()));
    }

    @Test
    void externalRecipeStillWinsAgainstMbdRecipeInEitherOrder() {
        var external = new ExternalRecipe(SOAK_ID, externalType());
        var mbd = mbdRecipe(new MBDRecipeType(ResourceLocation.fromNamespaceAndPath("mbd2", "proxy")), SOAK_ID);
        for (List<Recipe<?>> order : List.<List<Recipe<?>>>of(
                List.of(external, mbd, external), List.of(mbd, external, mbd))) {
            var manager = RecipeTablePublisher.replace(order);
            assertEquals(Map.of(SOAK_ID, external), manager.byName());
            assertEquals(Map.of(external.getType(), Map.of(SOAK_ID, external)), manager.recipes());
        }
    }

    @Test
    void mbdRecipeOwnedByItsTypeStillWinsInEitherOrder() {
        var id = ResourceLocation.fromNamespaceAndPath("mbd2", "owner/sculk_sensor");
        var owner = mbdRecipe(new MBDRecipeType(ResourceLocation.fromNamespaceAndPath("mbd2", "owner")), id);
        var proxy = mbdRecipe(new MBDRecipeType(ResourceLocation.fromNamespaceAndPath("mbd2", "proxy")), id);
        for (List<Recipe<?>> order : List.<List<Recipe<?>>>of(
                List.of(owner, proxy, owner), List.of(proxy, owner, proxy))) {
            var manager = RecipeTablePublisher.replace(order);
            assertEquals(Map.of(id, owner), manager.byName());
            assertEquals(Map.of(owner.getType(), Map.of(id, owner)), manager.recipes());
        }
    }

    @Test
    void repeatedAliasDoesNotRestoreAnOlderMbdRecipe() {
        var type = new MBDRecipeType(ResourceLocation.fromNamespaceAndPath("mbd2", "owner"));
        var id = ResourceLocation.fromNamespaceAndPath("mbd2", "owner/sculk_sensor");
        var first = mbdRecipe(type, id);
        var latest = mbdRecipe(type, id);
        var manager = RecipeTablePublisher.replace(List.of(first, latest, first));

        assertSame(latest, manager.byName().get(id));
        assertSame(latest, manager.recipes().get(type).get(id));
    }

    private static RecipeType<ExternalRecipe> externalType() {
        return new RecipeType<>() {};
    }

    private static MBDRecipe mbdRecipe(MBDRecipeType type, ResourceLocation id) {
        return TestRecipes.builder(id).recipeType(type).buildRawRecipe();
    }

    private record ExternalRecipe(ResourceLocation id, RecipeType<?> type) implements Recipe<Container> {
        @Override public ResourceLocation getId() { return id; }
        @Override public RecipeType<?> getType() { return type; }
        @Override public boolean matches(Container container, Level level) { return false; }
        @Override public ItemStack assemble(Container container, RegistryAccess registries) { return ItemStack.EMPTY; }
        @Override public boolean canCraftInDimensions(int width, int height) { return false; }
        @Override public ItemStack getResultItem(RegistryAccess registries) { return ItemStack.EMPTY; }
        @Override public RecipeSerializer<?> getSerializer() { throw new UnsupportedOperationException(); }
    }
}
