package com.lowdragmc.mbd2.api.recipe;

import com.lowdragmc.mbd2.api.registry.MBDRegistries;
import com.lowdragmc.mbd2.XeiTestBootstrap;
import com.lowdragmc.mbd2.common.event.MBDRegistryEvent;
import com.lowdragmc.mbd2.common.recipe.PositionYCondition;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RecipeConditionFactoryTest {
    static final class Threshold extends PositionYCondition {
        Threshold(int min) { super(min, 256); }
    }

    @Test
    void parameterizedFactoryRetainsItsRegisteredIdAcrossCopiesAndSerialization() {
        var registry = MBDRegistries.RECIPE_CONDITIONS;
        var event = new MBDRegistryEvent.RecipeCondition();
        String id = "test_threshold";
        registry.unfreeze();
        try {
            event.register(id, 42, Threshold::new);
            event.register("legacy_y", PositionYCondition.class);
            assertEquals("legacy_y", registry.idFor(new PositionYCondition()));
            var condition = (Threshold) registry.create(id);
            assertEquals(42, condition.getMin());
            condition.setMin(64);
            var copy = (Threshold) condition.copy();
            assertNotSame(condition, copy);
            assertEquals(64, copy.getMin());
            assertEquals(id, registry.idFor(copy));
            var buf = new FriendlyByteBuf(Unpooled.buffer());
            try {
                MBDRecipeSerializer.conditionWriter(buf, copy);
                var received = (Threshold) MBDRecipeSerializer.conditionReader(buf);
                assertEquals(64, received.getMin());
                assertEquals(id, registry.idFor(received));
            } finally {
                buf.release();
            }
            var recipe = TestRecipes.builder(MBDRecipeType.DUMMY.getRegistryName()).recipeType(MBDRecipeType.DUMMY)
                    .addCondition(copy).buildRawRecipe();
            var serializer = MBDRecipeSerializer.SERIALIZER;
            XeiTestBootstrap.init();
            var json = serializer.toJson(recipe);
            var nbt = serializer.toNBT(recipe);
            assertEquals(id, json.getAsJsonArray("recipeConditions").get(0).getAsJsonObject().get("type").getAsString());
            assertEquals(id, nbt.getList("recipeConditions", Tag.TAG_COMPOUND).getCompound(0).getString("type"));
            assertEquals(64, ((Threshold) serializer.fromJson(recipe.id, json).conditions.get(0)).getMin());
            assertEquals(64, ((Threshold) serializer.fromNBT(recipe.id, nbt).conditions.get(0)).getMin());
        } finally {
            registry.remove(id);
            registry.remove("legacy_y");
            registry.freeze();
        }
    }
}
