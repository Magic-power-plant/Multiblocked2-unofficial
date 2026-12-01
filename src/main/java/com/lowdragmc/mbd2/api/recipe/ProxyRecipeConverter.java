package com.lowdragmc.mbd2.api.recipe;

import com.lowdragmc.mbd2.MBD2;
import com.lowdragmc.mbd2.api.capability.recipe.RecipeCapability;
import com.lowdragmc.mbd2.api.recipe.content.Content;
import com.lowdragmc.mbd2.api.registry.MBDRegistries;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;

/** Adapts an external recipe before the target posts its transfer event. */
public interface ProxyRecipeConverter {
    boolean supports(RecipeType<?> source);

    @Nullable
    MBDRecipe convert(MBDRecipeType target, RecipeType<?> source, ResourceLocation id, Recipe<?> recipe, int traversal);

    /** The first supporting registration owns the conversion, including a null result. */
    @Nullable
    static MBDRecipe convertRegistered(MBDRecipeType target, RecipeType<?> source, ResourceLocation id, Recipe<?> recipe, int traversal) {
        for (var converter : MBDRegistries.PROXY_RECIPE_CONVERTERS) {
            if (converter.supports(source)) return converter.convert(target, source, id, recipe, traversal);
        }
        return convertDefault(target, id, recipe);
    }

    @Nullable
    static MBDRecipe convertDefault(MBDRecipeType target, ResourceLocation id, Recipe<?> recipe) {
        if (recipe instanceof MBDRecipe mbdRecipe) {
            var copied = mbdRecipe.copy(target.getProxyRecipeId(id));
            copied.recipeType = target;
            return copied;
        }
        var newID = target.getProxyRecipeId(id);
        var builder = target.recipeBuilder(newID).recipeType(target);
        try {
            for (var ingredient : recipe.getIngredients()) {
                if (ingredient.isEmpty()) continue;
                builder.inputItems(ingredient);
            }
        } catch (RuntimeException e) {
            MBD2.LOGGER.warn("Failed to transfer item inputs while adapting proxy recipe {}", id, e);
        }
        try {
            var resultItem = recipe.getResultItem(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
            if (!resultItem.isEmpty()) {
                builder.outputItems(resultItem);
            }
        } catch (RuntimeException e) {
            MBD2.LOGGER.warn("Failed to transfer item outputs while adapting proxy recipe {}", id, e);
        }
        if (hasRecipeContent(builder.input) || hasRecipeContent(builder.output)) {
            if (recipe instanceof SmeltingRecipe smeltingRecipe) {
                builder.duration(smeltingRecipe.getCookingTime());
            }
            builder.isXEIHidden(!target.isProxyRecipeXEIVisible());
            return builder.buildRawRecipe();
        }
        return null;
    }

    private static boolean hasRecipeContent(Map<RecipeCapability<?>, List<Content>> contents) {
        return contents.values().stream().anyMatch(content -> content != null && !content.isEmpty());
    }
}
