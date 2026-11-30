package com.lowdragmc.mbd2.core.mixins.kubejs;

import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import com.lowdragmc.mbd2.integration.kubejs.recipe.MBDRecipeSchema;
import dev.latvian.mods.rhino.util.RemapForJS;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = MBDRecipeType.class, remap = false)
public abstract class MBDRecipeTypeMixin {
    @RemapForJS("recipeBuilder")
    public Object kjs$recipeBuilder() {
        return new MBDRecipeSchema.MBDRecipeJS((MBDRecipeType) (Object) this);
    }
}
