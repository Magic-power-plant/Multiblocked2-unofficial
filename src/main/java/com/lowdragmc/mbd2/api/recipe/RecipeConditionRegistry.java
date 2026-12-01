package com.lowdragmc.mbd2.api.recipe;

import com.lowdragmc.mbd2.api.registry.MBDRegistry;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.function.Supplier;

/** Factories must return a fresh mutable condition on each invocation. */
public final class RecipeConditionRegistry extends MBDRegistry.String<Supplier<? extends RecipeCondition>> {
    public RecipeConditionRegistry(ResourceLocation name) {
        super(name);
    }

    private record ClassFactory(Class<? extends RecipeCondition> type) implements Supplier<RecipeCondition> {
        public RecipeCondition get() {
            return RecipeCondition.create(type);
        }
    }

    public void register(java.lang.String id, Class<? extends RecipeCondition> type) {
        register(id, new ClassFactory(type));
    }

    public <P> void register(java.lang.String id, P parameter, RecipeCondition.Factory<P> factory) {
        register(id, () -> factory.create(parameter));
    }

    @Nullable
    public RecipeCondition create(java.lang.String id) {
        var factory = get(id);
        if (factory == null) return null;
        var condition = factory.get();
        if (condition != null) condition.registrationId = id;
        return condition;
    }

    /** Legacy class registrations may use an id different from the condition's display type. */
    @Nullable
    public java.lang.String idFor(RecipeCondition condition) {
        if (condition.registrationId != null) return condition.registrationId;
        var legacyId = getKey(new ClassFactory(condition.getClass()));
        if (legacyId != null) return legacyId;
        return containKey(condition.getType()) ? condition.getType() : null;
    }
}
