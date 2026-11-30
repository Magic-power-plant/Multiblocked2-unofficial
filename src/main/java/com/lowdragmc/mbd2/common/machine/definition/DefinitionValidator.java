package com.lowdragmc.mbd2.common.machine.definition;

import com.lowdragmc.lowdraglib.LDLib;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import com.lowdragmc.mbd2.api.registry.MBDRegistries;
import com.lowdragmc.mbd2.api.validation.DefinitionValidationContext;
import com.lowdragmc.mbd2.api.validation.DefinitionValidationReport;
import com.lowdragmc.mbd2.common.data.MBDTraitDefinitionTypes;
import com.lowdragmc.mbd2.common.data.OptionalRecipeReferences;
import com.lowdragmc.mbd2.common.gui.editor.MultiblockMachineProject;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Checks source NBT before deserializers can replace defaults or discard unknown entries. */
public final class DefinitionValidator {
    private DefinitionValidator() {}

    /** Expands split patterns in the supplied project so publication consumes the exact snapshot checked here. */
    public static DefinitionValidationReport machine(MBDMachineDefinition definition, CompoundTag project, File file,
                                                      Set<ResourceLocation> recipeTypes, @Nullable Class<?> resourceOwner) {
        var context = root(project, file, "definition", "id");
        var tag = context.tag();
        var machine = context.compound("machineSettings");
        var legacy = !tag.contains("recipeLogicSettings");
        var logic = legacy ? machine : context.compound("recipeLogicSettings");
        validateRecipeTypes(logic, recipeTypes, legacy);
        validateModifiers(logic);
        validateModifiers(context.compound("partSettings"));
        var slots = validateTraits(machine);
        if (!slots.isEmpty()) validateWidgets(new DefinitionValidationContext(context.report(), "ui", project.getCompound("ui")), slots);
        if (definition instanceof MultiblockMachineDefinition multiblock) {
            var patterns = new DefinitionValidationContext(context.report(), "", project);
            try {
                if (resourceOwner != null) MultiblockMachineProject.expandPatternReferences(resourceOwner, file.getPath(), project);
                else if (file != null) MultiblockMachineProject.expandPatternReferences(file, project);
                multiblock.validatePatterns(patterns);
            } catch (IOException | RuntimeException e) {
                patterns.error("patterns", "invalid_pattern_reference", e.toString());
            }
        }
        try {
            definition.validate(context);
        } catch (RuntimeException e) {
            context.error("", "definition_validation_failed", e.toString());
        }
        return context.report();
    }

    public static DefinitionValidationReport recipeType(CompoundTag project, File file) {
        var context = root(project, file, "recipe_type", "registryName");
        var recipes = context.compound("builtinRecipes").tag();
        for (String id : recipes.getAllKeys()) {
            var recipe = context.child("builtinRecipes[" + id + "]", recipes.getCompound(id));
            if (!validId(id)) recipe.error("", "invalid_recipe_id", id);
            if (!recipes.contains(id, Tag.TAG_COMPOUND)) recipe.error("", "invalid_recipe", "Expected a compound");
            for (var direction : List.of("inputs", "outputs")) {
                var contents = recipe.compound(direction);
                for (String capability : contents.tag().getAllKeys()) {
                    contents.list(capability, Tag.TAG_COMPOUND);
                    if (!MBDRegistries.RECIPE_CAPABILITIES.containKey(capability)) {
                        reportMissing(contents, capability, "capability", capability, OptionalRecipeReferences.CAPABILITY);
                    }
                }
            }
            validateConditions(recipe);
        }
        return context.report();
    }

    private static DefinitionValidationContext root(CompoundTag project, File file, String section, String field) {
        var tag = project.getCompound(section);
        var id = tag.getString(field);
        var context = new DefinitionValidationContext(new DefinitionValidationReport(id, file), section, tag);
        if (!validId(id)) context.error(field, "invalid_definition_id", id);
        return context;
    }

    private static boolean validId(String text) {
        var id = ResourceLocation.tryParse(text);
        return id != null && !id.getPath().isEmpty();
    }

    private static void validateRecipeTypes(DefinitionValidationContext context, Set<ResourceLocation> types, boolean legacy) {
        var tag = context.tag();
        var enabled = legacy ? tag.getBoolean("hasRecipeLogic") : !tag.contains("enable") || tag.getBoolean("enable");
        var array = context.list("recipeTypes", Tag.TAG_COMPOUND);
        if (array.isEmpty() && tag.contains("recipeType")) {
            checkType(context, "recipeType", tag.getString("recipeType"), types, enabled);
        }
        for (int i = 0; i < array.size(); i++) {
            checkType(context, "recipeTypes[" + i + "]", array.getCompound(i).getString("p"), types, enabled);
        }
    }

    private static void checkType(DefinitionValidationContext context, String path, String value, Set<ResourceLocation> types, boolean enabled) {
        var id = ResourceLocation.tryParse(value);
        if (!validId(value)) context.error(path, "invalid_recipe_type", value);
        else if (!id.equals(MBDRecipeType.DUMMY.getRegistryName()) && !types.contains(id)) {
            if (enabled) context.error(path, "unknown_recipe_type", value);
            else context.warning(path, "unknown_recipe_type", value);
        }
    }

    private static void validateModifiers(DefinitionValidationContext settings) {
        var modifiers = settings.list("recipeModifiers", Tag.TAG_COMPOUND);
        for (int i = 0; i < modifiers.size(); i++) {
            validateConditions(settings.child("recipeModifiers[" + i + "]", modifiers.getCompound(i)));
        }
    }

    private static void validateConditions(DefinitionValidationContext context) {
        var conditions = context.list("recipeConditions", Tag.TAG_COMPOUND);
        for (int i = 0; i < conditions.size(); i++) {
            var type = conditions.getCompound(i).getString("type");
            if (!MBDRegistries.RECIPE_CONDITIONS.containKey(type)) {
                reportMissing(context, "recipeConditions[" + i + "].type", "condition", type, OptionalRecipeReferences.CONDITION);
            }
        }
    }

    private static void reportMissing(DefinitionValidationContext context, String field, String kind, String key, OptionalRecipeReferences references) {
        String mod = references.missingDependency(key);
        if (mod == null) context.error(field, "unknown_" + kind, key);
        else context.warning(field, "unavailable_" + kind, key + " requires " + mod + "; entry disabled");
    }

    private record SlotRange(String widgetType, int count) {}

    private static Map<String, SlotRange> validateTraits(DefinitionValidationContext machine) {
        var traits = machine.list("traitDefinitions", Tag.TAG_COMPOUND);
        var names = new HashSet<String>();
        var slots = new HashMap<String, SlotRange>();
        for (int i = 0; i < traits.size(); i++) {
            var tag = traits.getCompound(i);
            var context = machine.child("traitDefinitions[" + i + "]", tag);
            var type = tag.getString("_type");
            var wrapper = MBDRegistries.TRAIT_DEFINITION_TYPES.get(type);
            if (wrapper == null) {
                var mod = MBDTraitDefinitionTypes.unavailableDependency(type);
                var required = tag.getString("_requiredMod");
                if (mod == null && !type.isBlank() && !required.isBlank() && !LDLib.isModLoaded(required)) mod = required;
                if (mod == null) context.error("_type", "unknown_trait_type", type);
                else context.warning("_type", "unavailable_trait", type + " requires " + mod);
                continue;
            }
            var name = tag.contains("name") ? tag.getString("name") : type;
            if (name.isBlank()) context.error("name", "empty_trait_name", type);
            else if (!names.add(name)) context.error("name", "duplicate_trait_name", name);
            if (type.equals("item_slot")) slots.put("ui:" + name, new SlotRange("item_slot", tag.contains("slotSize") ? tag.getInt("slotSize") : 1));
            if (type.equals("fluid_tank")) slots.put("ui:" + name, new SlotRange("fluid_slot", tag.contains("tankSize") ? tag.getInt("tankSize") : 1));
            try {
                wrapper.creator().get().validate(context);
            } catch (RuntimeException e) {
                context.error("", "trait_validation_failed", e.toString());
            }
        }
        return slots;
    }

    private static void validateWidgets(DefinitionValidationContext group, Map<String, SlotRange> slots) {
        var children = group.tag().getList("children", Tag.TAG_COMPOUND);
        for (int i = 0; i < children.size(); i++) {
            var widget = children.getCompound(i);
            var data = group.child("children[" + i + "].data", widget.getCompound("data"));
            String id = data.tag().getString("id");
            int separator = id.lastIndexOf('_');
            if (separator >= 0) {
                var range = slots.get(id.substring(0, separator));
                var index = id.substring(separator + 1);
                if (range != null && range.widgetType.equals(widget.getString("type")) && index.matches("[0-9]+")) {
                    try {
                        if (Integer.parseInt(index) >= range.count) data.error("id", "slot_index_out_of_range", id);
                    } catch (NumberFormatException e) {
                        data.error("id", "slot_index_out_of_range", id);
                    }
                }
            }
            validateWidgets(data, slots);
        }
    }
}
