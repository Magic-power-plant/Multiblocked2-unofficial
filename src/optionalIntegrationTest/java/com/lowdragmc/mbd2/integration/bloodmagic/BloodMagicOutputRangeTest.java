package com.lowdragmc.mbd2.integration.bloodmagic;

import com.lowdragmc.mbd2.api.capability.recipe.RecipeCapability;
import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.api.recipe.content.Content;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import wayoftime.bloodmagic.api.compat.EnumDemonWillType;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("bloodmagic")
class BloodMagicOutputRangeTest {
    @Test
    void outputMultiplierOnlyScalesThePrimaryCapabilityAmount() throws Exception {
        BloodMagicWill original = new BloodMagicWill(EnumDemonWillType.DEFAULT, 10, 100);
        Content content = new Content(original, false, 1, 0, 3, 3);

        Method copy = MBDRecipe.class.getDeclaredMethod("copyOutputContent", RecipeCapability.class, Content.class, boolean.class);
        copy.setAccessible(true);
        BloodMagicWill rolled = (BloodMagicWill) copy.invoke(null, BloodMagicWillRecipeCapability.CAP, content, false);

        assertEquals(30, rolled.amount());
        assertEquals(100, rolled.maxOutput());
    }
}
