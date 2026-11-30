package com.lowdragmc.mbd2.common.data;

import com.lowdragmc.mbd2.api.registry.MBDRegistries;
import com.lowdragmc.mbd2.api.registry.MBDRegistry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Records the exact entries skipped by integration registrars without resolving their implementation classes. */
public enum OptionalRecipeReferences {
    CONDITION(MBDRegistries.RECIPE_CONDITIONS), CAPABILITY(MBDRegistries.RECIPE_CAPABILITIES);

    private final MBDRegistry.String<?> registry;
    private final Map<String, String> unavailable = new HashMap<>();

    OptionalRecipeReferences(MBDRegistry.String<?> registry) { this.registry = registry; }

    public void unavailable(String mod, String... keys) {
        for (var key : keys) unavailable.put(key, mod);
    }

    public String missingDependency(String key) {
        return registry.containKey(key) ? null : unavailable.get(key);
    }

    public static boolean requiresMissingCondition(CompoundTag tag) {
        for (var entry : tag.getList("recipeConditions", Tag.TAG_COMPOUND)) {
            if (CONDITION.missingDependency(((CompoundTag) entry).getString("type")) != null) return true;
        }
        return false;
    }

    public static boolean requiresMissingIntegration(CompoundTag recipe) {
        for (var direction : List.of("inputs", "outputs")) {
            for (var key : recipe.getCompound(direction).getAllKeys()) {
                if (CAPABILITY.missingDependency(key) != null) return true;
            }
        }
        return requiresMissingCondition(recipe);
    }
}
