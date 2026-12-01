package com.lowdragmc.mbd2.api.recipe;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class MBDRecipeTypeDisplayNameTest {

    @Test
    void usesConfiguredNameOnlyWhenTranslationIsMissing() {
        var recipeType = new MBDRecipeType(ResourceLocation.fromNamespaceAndPath("mbd2", "test_recipe_type"));
        Component localized = Component.literal("Localized recipe type");

        assertSame(localized, recipeType.getDisplayName(localized, "recipe.mbd2.test_recipe_type"));

        recipeType.setDisplayName("Fallback recipe type");
        assertEquals("Fallback recipe type", recipeType.getDisplayName(
                localized, "recipe.mbd2.test_recipe_type").getString());
    }
}
