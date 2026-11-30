package com.lowdragmc.mbd2.common.machine.definition;

import com.lowdragmc.mbd2.XeiTestBootstrap;
import com.lowdragmc.mbd2.api.registry.MBDRegistries;
import com.lowdragmc.mbd2.api.validation.DefinitionValidationReport;
import com.lowdragmc.mbd2.common.data.MBDTraitDefinitionTypes;
import com.lowdragmc.mbd2.common.data.OptionalRecipeReferences;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import com.lowdragmc.mbd2.common.machine.definition.config.RecipeModifier;
import com.lowdragmc.mbd2.common.event.MBDRegistryEvent;
import com.lowdragmc.mbd2.common.gui.editor.RecipeTypeProject;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigMachineSettings;
import com.lowdragmc.mbd2.common.trait.item.ItemSlotCapabilityTraitDefinition;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DefinitionValidatorTest {
    @BeforeAll static void bootstrap() { XeiTestBootstrap.init(); }

    @Test void keepsUnavailableTraitPayloadAndRejectsUnknownSpelling() throws Exception {
        MBDTraitDefinitionTypes.unavailable("example", "validation_optional");
        var project = TagParser.parseTag("{definition:{id:'test:machine',machineSettings:{traitDefinitions:[{_type:validation_optional,addon:{value:37}}]}}}");
        var settings = project.getCompound("definition").getCompound("machineSettings");
        var machine = MBDMachineDefinition.createDefault();
        var report = DefinitionValidator.machine(machine, project, null, Set.of(), null);
        assertFalse(report.hasErrors());
        assertEquals("unavailable_trait", report.issues().get(0).code());
        var loaded = ConfigMachineSettings.builder().build();
        loaded.deserializeNBT(settings);
        assertTrue(loaded.traitDefinitions().isEmpty());
        assertEquals(settings.get("traitDefinitions"), loaded.serializeNBT().get("traitDefinitions"));

        settings.getList("traitDefinitions", 10).getCompound(0).putString("_type", "validation_optionla");
        assertTrue(DefinitionValidator.machine(machine, project, null, Set.of(), null).hasErrors());
    }

    @Test void accumulatesTraitAndModifierIssuesBeforeRegistration() throws Exception {
        MBDRegistries.TRAIT_DEFINITION_TYPES.unfreeze();
        try {
            MBDTraitDefinitionTypes.register(ItemSlotCapabilityTraitDefinition.class);
            var project = TagParser.parseTag("""
                    {definition:{id:'test:rejected',machineSettings:{traitDefinitions:[
                        {_type:item_slot,name:shared,slotNames:[{p:ore},{p:ore}]},
                        {_type:item_slot,name:shared,slotNames:[{p:''}]}]},
                     recipeLogicSettings:{enable:1b,recipeTypes:[{p:'test:missing'}],
                        recipeModifiers:[{recipeConditions:[{type:missing}]}]}},
                     ui:{children:[{type:item_slot,data:{id:'ui:shared_9'}}]}}
                    """);
            var file = new File("test.sm");
            var report = new MBDRegistryEvent.Machine().registerProject(MBDMachineDefinition.createDefault(), file, project, null);
            assertEquals(file, report.projectFile());
            assertEquals("test:rejected", report.definitionId());
            var codes = report.issues().stream().map(DefinitionValidationReport.Issue::code).toList();
            assertTrue(codes.containsAll(Set.of("unknown_recipe_type", "unknown_condition", "duplicate_trait_name",
                    "empty_slot_binding", "duplicate_slot_binding", "slot_index_out_of_range")), report::describe);
            assertFalse(MBDRegistries.MACHINE_DEFINITIONS.containKey(ResourceLocation.parse("test:rejected")));
            assertEquals("definition.recipeLogicSettings.recipeTypes[0]", report.issues().get(0).path());
        } finally {
            MBDRegistries.TRAIT_DEFINITION_TYPES.remove("item_slot");
            MBDRegistries.TRAIT_DEFINITION_TYPES.freeze();
        }
    }

    @Test void supportsLegacyAndDisabledRecipeLogic() throws Exception {
        var project = TagParser.parseTag("{definition:{id:'test:old',machineSettings:{hasRecipeLogic:1b,recipeType:'test:custom'}}}");
        var machine = MBDMachineDefinition.createDefault();
        assertFalse(DefinitionValidator.machine(machine, project, null, Set.of(ResourceLocation.parse("test:custom")), null).hasErrors());
        assertTrue(DefinitionValidator.machine(machine, project, null, Set.of(), null).hasErrors());
        project.getCompound("definition").getCompound("machineSettings").putBoolean("hasRecipeLogic", false);
        assertFalse(DefinitionValidator.machine(machine, project, null, Set.of(), null).hasErrors());
    }

    @Test void optionalRecipeDependenciesDisableWholeEntryAndSurviveResave() throws Exception {
        OptionalRecipeReferences.CAPABILITY.unavailable("example", "validation_magic");
        OptionalRecipeReferences.CONDITION.unavailable("example", "validation_rain");
        var project = TagParser.parseTag("{recipe_type:{registryName:'test:type',builtinRecipes:{'test:free':{inputs:{validation_magic:[]}}}}}");
        var report = DefinitionValidator.recipeType(project, null);
        assertFalse(report.hasErrors());
        assertEquals("unavailable_capability", report.issues().get(0).code());
        var type = MBDRecipeType.createDefault();
        type.deserializeNBT(project.getCompound("recipe_type"));
        assertTrue(type.getBuiltinRecipes().isEmpty());
        assertEquals(project.getCompound("recipe_type").get("builtinRecipes"), type.serializeNBT().get("builtinRecipes"));

        var raw = TagParser.parseTag("{modifiers:[{recipeConditions:[{type:validation_rain}]}]}").getList("modifiers", 10);
        var modifiers = new RecipeModifier.RecipeModifiers();
        modifiers.deserializeNBT(raw);
        assertTrue(modifiers.recipeModifiers.isEmpty());
        assertEquals(raw, modifiers.serializeNBT());
    }

    @Test void missingPatternStopsMultiblockBeforeDeferredLoading(@TempDir Path directory) throws Exception {
        var project = TagParser.parseTag("{definition:{id:'test:tower'},patterns:[{file:'missing.json'}]}");
        var report = new MBDRegistryEvent.Machine().registerProject(MultiblockMachineDefinition.createDefault(), directory.resolve("tower.mb").toFile(), project, null);
        assertTrue(report.hasErrors());
        assertEquals("invalid_pattern_reference", report.issues().get(0).code());
        assertFalse(MBDRegistries.MACHINE_DEFINITIONS.containKey(ResourceLocation.parse("test:tower")));
    }

    @Test void failedSavePreservesFileAndReportsBuiltinRecipeLocation(@TempDir Path directory) throws Exception {
        var invalid = TagParser.parseTag("{recipe_type:{registryName:'test:recipes',builtinRecipes:{'test:ore':{inputs:{absent:[]},recipeConditions:[{type:no_such_condition}]}}}}");
        var project = new RecipeTypeProject() {
            @Override public CompoundTag serializeNBT() { return invalid; }
        };
        var file = directory.resolve("recipes.rt").toFile();
        var original = TagParser.parseTag("{sentinel:1}");
        NbtIo.write(original, file);
        assertFalse(project.saveProjectChecked(file));
        assertEquals(original, NbtIo.read(file));
        assertEquals("recipe_type.builtinRecipes[test:ore].inputs.absent", project.getLastValidation().issues().get(0).path());
        assertEquals(2, project.getLastValidation().issues().size());
        NbtIo.write(invalid, file);
        var importer = new RecipeTypeProject();
        assertNull(importer.loadProject(file));
        assertEquals(project.getLastValidation().issues(), importer.getLastValidation().issues());
    }
}
