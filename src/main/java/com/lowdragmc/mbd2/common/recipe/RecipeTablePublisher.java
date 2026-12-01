package com.lowdragmc.mbd2.common.recipe;

import com.google.common.collect.ImmutableMap;
import com.lowdragmc.mbd2.MBD2;
import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Builds the two indexes installed together by the RecipeManager reload and synchronization hooks. */
public final class RecipeTablePublisher {
    private RecipeTablePublisher() {}

    public record Tables(Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> recipes,
                         Map<ResourceLocation, Recipe<?>> byName) {}

    /** Expands a copy of the datapack tables and refreshes the registered types' built-in and proxy caches. */
    public static Tables reload(Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> recipes,
                                Iterable<? extends MBDRecipeType> recipeTypes) {
        var expanded = new HashMap<RecipeType<?>, Map<ResourceLocation, Recipe<?>>>();
        recipes.forEach((type, entries) -> expanded.put(type, new HashMap<>(entries)));
        MBDRecipeType.onRecipeManagerLoaded(expanded, recipeTypes);
        return rebuildReloadedRecipeTables(expanded);
    }

    /** Returns the shared MBD list, or null when vanilla should perform the lookup. */
    @Nullable
    @SuppressWarnings("unchecked")
    public static <C extends Container, T extends Recipe<C>> List<T> candidates(
            Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> recipes, RecipeType<T> type) {
        if (type instanceof MBDRecipeType && recipes.get(type) instanceof ImmutableMap<?, ?> bucket) {
            return (List<T>) bucket.values().asList();
        }
        return null;
    }

    private static Tables rebuildReloadedRecipeTables(Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> expanded) {
        // apply() keys recipes by their datapack resource locations. Flattening
        // values and calling getId() can collapse distinct entries when a mod
        // reports the same ID for multiple recipe objects (e.g. Croparia soak
        // recipes). Keep both the resource keys and the original type buckets.
        var recipesByName = new LinkedHashMap<ResourceLocation, Recipe<?>>();
        expanded.values().forEach(entries -> entries.forEach((id, recipe) -> {
            var previous = recipesByName.putIfAbsent(id, recipe);
            if (previous != null && previous != recipe) {
                var selected = selectDuplicateRecipe(id, previous, recipe);
                if (selected == null) {
                    throw new IllegalArgumentException("Multiple entries with same key: " + id + "=" + recipe + " and " + previous);
                }
                recipesByName.put(id, selected);
            }
        }));

        var recipesByType = new HashMap<RecipeType<?>, Map<ResourceLocation, Recipe<?>>>();
        expanded.forEach((type, entries) -> {
            var selectedEntries = new HashMap<ResourceLocation, Recipe<?>>();
            entries.forEach((id, recipe) -> {
                if (recipesByName.get(id) == recipe) {
                    selectedEntries.put(id, recipe);
                }
            });
            recipesByType.put(type, selectedEntries);
        });
        return publishRecipeTables(recipesByType, recipesByName);
    }

    /** Builds fresh indexes from the recipes received during synchronization. */
    public static Tables replace(Iterable<? extends Recipe<?>> loadedRecipes) {
        var seenByType = new HashMap<RecipeType<?>, Map<ResourceLocation, Recipe<?>>>();
        var recipesByName = new LinkedHashMap<ResourceLocation, Recipe<?>>();
        var seenRecipes = Collections.newSetFromMap(new IdentityHashMap<Recipe<?>, Boolean>());

        for (var loadedRecipe : loadedRecipes) {
            // Type buckets can alias the same recipe instance. Shallow map copies
            // retain those references, so flattening must not turn them into ID
            // conflicts or let an old MBD alias override a newer recipe again.
            // Distinct objects still go through the normal duplicate-ID policy.
            if (!seenRecipes.add(loadedRecipe)) {
                continue;
            }
            var id = loadedRecipe.getId();
            var recipesForType = seenByType.computeIfAbsent(loadedRecipe.getType(), type -> new HashMap<>());
            var previousForType = recipesForType.put(id, loadedRecipe);
            if (previousForType != null) {
                loadedRecipe = selectDuplicateRecipe(id, previousForType, loadedRecipe);
                if (loadedRecipe == null) {
                    throw new IllegalStateException("Duplicate recipe ignored with ID " + id);
                }
                recipesForType.put(id, loadedRecipe);
            }

            var previousByName = recipesByName.putIfAbsent(id, loadedRecipe);
            if (previousByName != null) {
                var selectedRecipe = selectDuplicateRecipe(id, previousByName, loadedRecipe);
                if (selectedRecipe == null) {
                    throw new IllegalArgumentException("Multiple entries with same key: " + id + "=" + loadedRecipe + " and " + previousByName);
                }
                recipesByName.put(id, selectedRecipe);
            }
        }

        var recipesByType = new HashMap<RecipeType<?>, Map<ResourceLocation, Recipe<?>>>();
        recipesByName.values().forEach(recipe -> recipesByType.computeIfAbsent(recipe.getType(), type -> new HashMap<>()).put(recipe.getId(), recipe));
        return publishRecipeTables(recipesByType, recipesByName);
    }

    private static Tables publishRecipeTables(Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> byType,
                                              Map<ResourceLocation, Recipe<?>> names) {
        var buckets = ImmutableMap.<RecipeType<?>, Map<ResourceLocation, Recipe<?>>>builder();
        byType.forEach((type, entries) -> {
            if (type instanceof MBDRecipeType) {
                var bucket = ImmutableMap.<ResourceLocation, Recipe<?>>builder();
                // Distinct datapack entries can report the same object ID. Their keys break that last tie.
                entries.entrySet().stream().sorted((left, right) -> {
                    int order = MBDRecipe.SEARCH_ORDER.compare((MBDRecipe) left.getValue(), (MBDRecipe) right.getValue());
                    return order != 0 ? order : left.getKey().compareTo(right.getKey());
                }).forEachOrdered(bucket::put);
                buckets.put(type, bucket.buildOrThrow());
            } else {
                buckets.put(type, entries);
            }
        });
        return new Tables(buckets.buildOrThrow(), ImmutableMap.copyOf(names));
    }

    private static Recipe<?> selectDuplicateRecipe(ResourceLocation id, Recipe<?> previousRecipe, Recipe<?> newRecipe) {
        if (!(previousRecipe instanceof MBDRecipe) && !(newRecipe instanceof MBDRecipe)) {
            return null;
        }
        if (!(previousRecipe instanceof MBDRecipe)) {
            MBD2.LOGGER.warn("Ignoring duplicate MBD recipe {} because a non-MBD recipe already uses that id", id);
            return previousRecipe;
        }
        if (!(newRecipe instanceof MBDRecipe)) {
            MBD2.LOGGER.warn("Replacing duplicate MBD recipe {} with a non-MBD recipe that uses the same id", id);
            return newRecipe;
        }

        var previousOwnsId = ownsRecipeId((MBDRecipe) previousRecipe);
        var newOwnsId = ownsRecipeId((MBDRecipe) newRecipe);
        if (previousOwnsId != newOwnsId) {
            var selectedRecipe = previousOwnsId ? previousRecipe : newRecipe;
            MBD2.LOGGER.warn("Resolved duplicate MBD recipe id {} by keeping the recipe owned by its MBD recipe type", id);
            return selectedRecipe;
        }

        MBD2.LOGGER.warn("Resolved duplicate MBD recipe id {} by keeping the latest MBD recipe", id);
        return newRecipe;
    }

    private static boolean ownsRecipeId(MBDRecipe recipe) {
        if (recipe.recipeType == null || recipe.recipeType.getRegistryName() == null) {
            return false;
        }
        var recipeTypeId = recipe.recipeType.getRegistryName();
        var recipeId = recipe.getId();
        return recipeId.getNamespace().equals(recipeTypeId.getNamespace()) &&
                (recipeId.getPath().equals(recipeTypeId.getPath()) || recipeId.getPath().startsWith(recipeTypeId.getPath() + "/"));
    }
}
