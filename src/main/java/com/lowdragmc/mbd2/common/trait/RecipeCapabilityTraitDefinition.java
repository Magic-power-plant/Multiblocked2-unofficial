package com.lowdragmc.mbd2.common.trait;

import com.lowdragmc.lowdraglib.gui.editor.annotation.Configurable;
import com.lowdragmc.lowdraglib.gui.editor.annotation.ConfigSetter;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.api.recipe.RecipeGroup;
import lombok.Getter;
import lombok.Setter;
import com.lowdragmc.mbd2.api.validation.DefinitionValidationContext;
import net.minecraft.nbt.Tag;

import java.util.HashSet;

/**
 * Editable definition for a trait that exposes recipe handlers.
 *
 * <p>The business goal is to configure how a trait participates in recipe
 * matching: input/output direction, distinct matching, slot-name routing, and
 * recipe-group isolation. Definition instances are mutable editor/configuration
 * state. Recipe IO and recipe group are copied into instance-owned runtime
 * values; later runtime API changes to those values do not mutate this definition.</p>
 */
@Getter
@Setter
public abstract class RecipeCapabilityTraitDefinition extends TraitDefinition {

    /**
     * Default recipe IO copied into newly created runtime trait instances.
     * Changing this definition does not change IO already assigned to a machine.
     */
    @Configurable(name = "config.definition.trait.recipe_handler", tips = "config.definition.trait.recipe_handler.tooltip")
    private IO recipeHandlerIO = IO.IN;

    @Configurable(name = "config.definition.trait.distinct", tips = {"config.definition.trait.distinct.tooltip.0", "config.definition.trait.distinct.tooltip.1"})
    private boolean isDistinct;

    @Configurable(name = "config.definition.trait.slot_names", tips = "config.definition.trait.slot_names.tooltip")
    private String[] slotNames = new String[0];

    @Override
    public void validate(DefinitionValidationContext context) {
        var slots = context.list("slotNames", Tag.TAG_COMPOUND);
        var names = new HashSet<String>();
        for (int i = 0; i < slots.size(); i++) {
            var name = slots.getCompound(i).getString("p");
            var path = "slotNames[" + i + "]";
            if (name.isBlank()) context.error(path, "empty_slot_binding", "Expected a named slot");
            else if (!names.add(name)) context.warning(path, "duplicate_slot_binding", name);
        }
    }

    /**
     * Default recipe group copied into newly created runtime trait instances.
     * The live value is stored by {@link RecipeCapabilityTrait} per machine.
     */
    // Recipe groups are entered one character at a time. Keep the text field's
    // intermediate value visible until a complete group is committed.
    @Configurable(name = "config.definition.trait.recipe_group", tips = "config.definition.trait.recipe_group.tooltip", forceUpdate = false)
    private String recipeGroup = RecipeGroup.DEFAULT;

    @ConfigSetter(field = "recipeGroup")
    public void setRecipeGroup(String recipeGroup) {
        this.recipeGroup = RecipeGroup.normalizeOrDefault(recipeGroup);
    }

    public String getRecipeGroup() {
        return RecipeGroup.normalizeOrDefault(recipeGroup);
    }
}
