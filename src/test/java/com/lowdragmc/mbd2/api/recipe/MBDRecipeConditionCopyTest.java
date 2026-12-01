package com.lowdragmc.mbd2.api.recipe;

import com.lowdragmc.mbd2.common.recipe.PositionYCondition;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.api.recipe.content.ContentModifier;
import com.lowdragmc.mbd2.common.capability.recipe.ForgeEnergyRecipeCapability;
import com.lowdragmc.mbd2.common.machine.definition.config.RecipeModifier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MBDRecipeConditionCopyTest {
    @Test
    void durationOnlyModifierIsolatesTheRecipe() {
        var original = TestRecipes.builder("duration").addCondition(new PositionYCondition(10, 80)).buildRawRecipe();
        var modifiers = new RecipeModifier.RecipeModifiers();
        var modifier = new RecipeModifier();
        modifier.durationModifier.setMultiplier(2);
        modifiers.recipeModifiers.add(modifier);
        var copy = modifiers.applyModifiers(null, original);
        assertEquals(2 * original.duration, copy.duration);
        copy.conditions.clear();
        copy.data.putBoolean("edited", true);
        assertEquals(1, original.conditions.size());
        assertTrue(original.data.isEmpty());
    }

    @Test
    void scaledAndEditorCopiesOwnNestedDataAndUnscaledOutputs() {
        var cap = ForgeEnergyRecipeCapability.CAP;
        var original = TestRecipes.builder("scaled").inputs(cap, 2).outputs(cap, 3)
                .addCondition(new PositionYCondition(10, 80)).buildRawRecipe();
        original.data.put("state", new CompoundTag());
        var scaled = original.copy(ContentModifier.multiplier(4), false, IO.IN);
        assertEquals(8, scaled.getInputContents(cap).get(0).content);
        for (var copy : List.of(scaled, original.deepCopied(original.id))) {
            assertEquals(3, copy.getOutputContents(cap).get(0).content);
            copy.getOutputContents(cap).get(0).updateContent(20);
            ((PositionYCondition) copy.conditions.get(0)).setMin(30);
            copy.data.getCompound("state").putInt("uses", 1);
        }
        assertEquals(0, original.data.getCompound("state").getInt("uses"));
        assertEquals(10, ((PositionYCondition) original.conditions.get(0)).getMin());
        assertEquals(3, original.getOutputContents(cap).get(0).content);
    }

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
