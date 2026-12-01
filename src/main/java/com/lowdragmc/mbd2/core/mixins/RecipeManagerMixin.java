package com.lowdragmc.mbd2.core.mixins;

import com.lowdragmc.mbd2.api.registry.MBDRegistries;
import com.lowdragmc.mbd2.common.recipe.RecipeTablePublisher;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;

/** Installs the MBD recipe indexes after reload and synchronization. */
@Mixin(RecipeManager.class)
public abstract class RecipeManagerMixin {

    @Shadow private Map<RecipeType<?>, Map<ResourceLocation, Recipe<?>>> recipes;
    @Shadow private Map<ResourceLocation, Recipe<?>> byName;
    @Shadow private boolean hasErrors;

    @Inject(method = "apply(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)V",
            at = @At(value = "TAIL"))
    private void mbd2$publishReloadedRecipes(CallbackInfo ci) {
        var tables = RecipeTablePublisher.reload(recipes, MBDRegistries.RECIPE_TYPES.values());
        recipes = tables.recipes();
        byName = tables.byName();
    }

    @Inject(method = "replaceRecipes(Ljava/lang/Iterable;)V", at = @At("HEAD"), cancellable = true)
    private void mbd2$replaceRecipes(Iterable<Recipe<?>> loadedRecipes, CallbackInfo ci) {
        var tables = RecipeTablePublisher.replace(loadedRecipes);
        recipes = tables.recipes();
        byName = tables.byName();
        hasErrors = false;
        ci.cancel();
    }

    /** Return the immutable values view of the active MBD bucket, avoiding vanilla's list copy per search. */
    @Inject(method = "getAllRecipesFor", at = @At("HEAD"), cancellable = true)
    private <C extends Container, T extends Recipe<C>> void mbd2$getRecipeCandidates(
            RecipeType<T> type, CallbackInfoReturnable<List<T>> cir) {
        var candidates = RecipeTablePublisher.candidates(recipes, type);
        if (candidates != null) {
            cir.setReturnValue(candidates);
        }
    }
}
