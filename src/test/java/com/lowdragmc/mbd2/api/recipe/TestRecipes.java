package com.lowdragmc.mbd2.api.recipe;

import com.lowdragmc.mbd2.MBD2;
import net.minecraft.resources.ResourceLocation;

/** Raw recipes for isolated tests, with a one-second duration and no registry setup. */
public final class TestRecipes {
    private TestRecipes() {}

    public static MBDRecipeBuilder builder(String path) {
        return builder(MBD2.id(path));
    }

    public static MBDRecipeBuilder builder(ResourceLocation id) {
        return MBDRecipeBuilder.ofRaw().id(id).duration(20);
    }
}
