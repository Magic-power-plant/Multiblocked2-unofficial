package com.lowdragmc.mbd2.common.trait.forgeenergy;

import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.api.capability.recipe.RecipeCapability;
import com.lowdragmc.mbd2.api.recipe.RecipeConsumptionTracker;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongFunction;

interface RecipeEnergyBuffer {
    long availableForRecipe(IO io);

    void applyRecipeChange(long delta);

    @Nullable
    default <Amount extends Number> List<Amount> handleEnergyRecipe(IO io, List<Amount> requested,
            boolean simulate, RecipeCapability<Amount> capability, @Nullable String slotName, LongFunction<Amount> convert) {
        if (io != IO.IN && io != IO.OUT) return requested;
        long available = availableForRecipe(io);
        long transferred = 0;
        List<Amount> remaining = null;
        for (Amount entry : requested) {
            long amount = entry.longValue();
            if (amount <= 0) continue;
            long matched = Math.min(amount, available - transferred);
            transferred += matched;
            if (amount > matched) {
                if (remaining == null) remaining = new ArrayList<>();
                remaining.add(convert.apply(amount - matched));
            }
            if (io == IO.IN && !simulate && matched > 0 && RecipeConsumptionTracker.isRecording()) {
                RecipeConsumptionTracker.record(capability, convert.apply(matched), slotName);
            }
        }
        if (!simulate && transferred > 0) applyRecipeChange(io == IO.IN ? -transferred : transferred);
        return remaining;
    }
}
