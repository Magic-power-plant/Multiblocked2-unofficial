package com.lowdragmc.mbd2.api.recipe;

import com.lowdragmc.mbd2.common.recipe.PositionYCondition;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MBDRecipeConditionCopyTest {
    @Test
    void editingConditionsOnlyAffectsTheSelectedRecipeCopy() {
        var height = new PositionYCondition(10, 80);
        height.setReverse(true);
        var original = TestRecipes.builder("original").addCondition(height).buildRawRecipe();
        var firstCopy = original.deepCopied(ResourceLocation.parse("mbd2:first_copy"));
        var secondCopy = firstCopy.deepCopied(ResourceLocation.parse("mbd2:second_copy"));

        var copiedHeight = (PositionYCondition) firstCopy.conditions.get(0);
        assertEquals(10, copiedHeight.getMin());
        assertEquals(80, copiedHeight.getMax());
        assertTrue(copiedHeight.isReverse());
        copiedHeight.setMin(40);
        copiedHeight.setReverse(false);
        firstCopy.conditions.remove(0);
        firstCopy.conditions.add(new PositionYCondition(100, 120));

        for (var recipe : List.of(original, secondCopy)) {
            assertEquals(1, recipe.conditions.size());
            var retainedHeight = (PositionYCondition) recipe.conditions.get(0);
            assertEquals(10, retainedHeight.getMin());
            assertTrue(retainedHeight.isReverse());
        }
    }
}
