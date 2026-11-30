package com.lowdragmc.mbd2.common.data;

import com.lowdragmc.mbd2.MBD2;
import com.lowdragmc.mbd2.api.registry.MBDRegistries;
import com.lowdragmc.mbd2.common.event.MBDRegistryEvent;
import com.lowdragmc.mbd2.common.recipe.*;
import com.lowdragmc.mbd2.integration.create.CreateRotationCondition;
import com.lowdragmc.mbd2.integration.mekanism.MEKTemperatureCondition;
import com.lowdragmc.mbd2.integration.pneumaticcraft.trait.heat.PNCTemperatureCondition;
import com.lowdragmc.mbd2.integration.pneumaticcraft.trait.pressure.PNCPressureCondition;
import net.minecraftforge.fml.ModLoader;

/**
 * Registers built-in and integration-provided recipe condition types.
 *
 * <p>The business goal is to make condition ids available to recipe JSON/NBT/network deserialization before recipes
 * are loaded. The registry is temporarily unfrozen, populated with core conditions and optional integration conditions,
 * exposed through a Forge registry event for extensions, then frozen again.</p>
 */
public final class MBDRecipeConditions {

    /**
     * Utility class; not instantiable.
     */
    private MBDRecipeConditions() {
    }

    /**
     * Registers all recipe condition implementation classes.
     *
     * <p>Side effects: mutates {@link MBDRegistries#RECIPE_CONDITIONS}, conditionally registers Create, Mekanism, and
     * PneumaticCraft conditions when those integrations are loaded, posts {@link MBDRegistryEvent.RecipeCondition}, and
     * freezes the registry. Call during common data/bootstrap initialization before recipe condition instances are
     * deserialized.</p>
     */
    public static void init() {
        MBDRegistries.RECIPE_CONDITIONS.unfreeze();
        MBDRegistries.RECIPE_CONDITIONS.register(BiomeCondition.INSTANCE.getType(), BiomeCondition.class);
        MBDRegistries.RECIPE_CONDITIONS.register(DimensionCondition.INSTANCE.getType(), DimensionCondition.class);
        MBDRegistries.RECIPE_CONDITIONS.register(PositionYCondition.INSTANCE.getType(), PositionYCondition.class);
        MBDRegistries.RECIPE_CONDITIONS.register(RainingCondition.INSTANCE.getType(), RainingCondition.class);
        MBDRegistries.RECIPE_CONDITIONS.register(ThunderCondition.INSTANCE.getType(), ThunderCondition.class);
        MBDRegistries.RECIPE_CONDITIONS.register(MachineLevelCondition.INSTANCE.getType(), MachineLevelCondition.class);
        MBDRegistries.RECIPE_CONDITIONS.register(MachineNBTCondition.INSTANCE.getType(), MachineNBTCondition.class);
        MBDRegistries.RECIPE_CONDITIONS.register(BlockCondition.INSTANCE.getType(), BlockCondition.class);
        MBDRegistries.RECIPE_CONDITIONS.register(DayTimeCondition.INSTANCE.getType(), DayTimeCondition.class);
        MBDRegistries.RECIPE_CONDITIONS.register(LightCondition.INSTANCE.getType(), LightCondition.class);
        MBDRegistries.RECIPE_CONDITIONS.register(RedstoneSignalCondition.INSTANCE.getType(), RedstoneSignalCondition.class);
        if (MBD2.isCreateLoaded()) {
            MBDRegistries.RECIPE_CONDITIONS.register(CreateRotationCondition.INSTANCE.getType(), CreateRotationCondition.class);
        } else {
            OptionalRecipeReferences.CONDITION.unavailable("create", "create_rotation");
        }
        if (MBD2.isMekanismLoaded()) {
            MBDRegistries.RECIPE_CONDITIONS.register(MEKTemperatureCondition.INSTANCE.getType(), MEKTemperatureCondition.class);
        } else {
            OptionalRecipeReferences.CONDITION.unavailable("mekanism", "mekanism_heat");
        }
        if (MBD2.isPneumaticCraftLoaded()) {
            MBDRegistries.RECIPE_CONDITIONS.register(PNCTemperatureCondition.INSTANCE.getType(), PNCTemperatureCondition.class);
            MBDRegistries.RECIPE_CONDITIONS.register(PNCPressureCondition.INSTANCE.getType(), PNCPressureCondition.class);
        } else {
            OptionalRecipeReferences.CONDITION.unavailable("pneumaticcraft", "pneumatic_temperature", "pneumatic_pressure");
        }
        ModLoader.get().postEvent(new MBDRegistryEvent.RecipeCondition());
        MBDRegistries.RECIPE_CONDITIONS.freeze();
    }
}
