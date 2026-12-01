package com.lowdragmc.mbd2.integration.mekanism;

import com.lowdragmc.lowdraglib.gui.widget.WidgetGroup;
import com.lowdragmc.lowdraglib.jei.IngredientIO;
import com.lowdragmc.mbd2.XeiTestBootstrap;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.api.recipe.content.Content;
import com.lowdragmc.mbd2.integration.mekanism.trait.chemical.ChemicalTankCapabilityTrait;
import com.lowdragmc.mbd2.integration.mekanism.trait.chemical.ChemicalTankCapabilityTraitDefinition;
import mekanism.api.Action;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.attribute.ChemicalAttribute;
import mekanism.api.chemical.gas.Gas;
import mekanism.api.chemical.gas.GasBuilder;
import mekanism.api.chemical.gas.GasStack;
import mekanism.api.chemical.gas.attribute.GasAttributes;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.RegistryBuilder;
import net.minecraftforge.registries.IForgeRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@Tag("mekanism")
class GasTankRadiationTest {
    private static Gas radioactiveGas;
    private static Gas ordinaryGas;

    @BeforeAll
    static void bootstrap() throws ReflectiveOperationException {
        XeiTestBootstrap.init();
        var radiation = new GasAttributes.Radiation(0.01);
        assertTrue(radiation.needsValidation(), "Tests must exercise Mekanism with radiation enabled");
        radioactiveGas = new Gas(GasBuilder.builder().with(radiation));
        ordinaryGas = new Gas(GasBuilder.builder());
        var registry = MekanismAPI.gasRegistry();
        if (registry == null) {
            registry = createRegistry(MekanismAPI.GAS_REGISTRY_NAME.location(), MekanismAPI.EMPTY_GAS);
        }
        registry.register(ResourceLocation.fromNamespaceAndPath("mbd2_radiation_test", "radioactive"), radioactiveGas);
        registry.register(ResourceLocation.fromNamespaceAndPath("mbd2_radiation_test", "ordinary"), ordinaryGas);
        // Mekanism's ingredient serializers also initialize the other chemical stack types.
        if (MekanismAPI.infuseTypeRegistry() == null) {
            createRegistry(MekanismAPI.INFUSE_TYPE_REGISTRY_NAME.location(), MekanismAPI.EMPTY_INFUSE_TYPE);
        }
        if (MekanismAPI.pigmentRegistry() == null) {
            createRegistry(MekanismAPI.PIGMENT_REGISTRY_NAME.location(), MekanismAPI.EMPTY_PIGMENT);
        }
        if (MekanismAPI.slurryRegistry() == null) {
            createRegistry(MekanismAPI.SLURRY_REGISTRY_NAME.location(), MekanismAPI.EMPTY_SLURRY);
        }
    }

    @SuppressWarnings("unchecked")
    private static <C extends Chemical<C>> IForgeRegistry<C> createRegistry(ResourceLocation name, C empty) throws ReflectiveOperationException {
        // Forge normally creates chemical registries during NewRegistryEvent.
        var create = RegistryBuilder.class.getDeclaredMethod("create");
        create.setAccessible(true);
        var registry = (IForgeRegistry<C>) create.invoke(new RegistryBuilder<C>().setName(name).hasTags());
        registry.register(ResourceLocation.fromNamespaceAndPath("mekanism", "empty"), empty);
        return registry;
    }

    @Test
    void defaultTankRejectsRadiationAndStillAcceptsOrdinaryGas() {
        var definition = new ChemicalTankCapabilityTraitDefinition.Gas();
        assertFalse(definition.isAllowRadioactiveGases());
        var handler = trait(definition).getCapContent(IO.BOTH);
        assertEquals(100, handler.insertChemical(new GasStack(radioactiveGas, 100), Action.EXECUTE).getAmount());
        assertTrue(handler.getChemicalInTank(0).isEmpty());
        assertTrue(handler.insertChemical(new GasStack(ordinaryGas, 100), Action.EXECUTE).isEmpty());
        assertEquals(100, handler.getChemicalInTank(0).getAmount());
    }

    @Test
    void enabledTankTransfersRadiationThroughCapabilitiesWithSimulationAndSideRestrictions() {
        var trait = trait(true);
        var input = trait.getCapContent(IO.IN);
        var output = trait.getCapContent(IO.OUT);
        var stack = new GasStack(radioactiveGas, 100);
        assertTrue(input.isValid(0, stack));
        assertTrue(input.insertChemical(stack, Action.SIMULATE).isEmpty());
        assertTrue(trait.isEmpty());
        assertTrue(input.insertChemical(stack, Action.EXECUTE).isEmpty());
        assertFalse(trait.isEmpty());
        assertTrue(input.extractChemical(100, Action.EXECUTE).isEmpty());
        assertEquals(100, output.insertChemical(stack, Action.EXECUTE).getAmount());
        assertEquals(100, output.extractChemical(100, Action.SIMULATE).getAmount());
        assertEquals(100, trait.storages[0].getStored());
        assertEquals(100, output.extractChemical(100, Action.EXECUTE).getAmount());
        assertTrue(trait.isEmpty());
    }

    @Test
    void recipeInputAndOutputSupportRadiationWithoutSimulationMutatingLiveContents() {
        var trait = trait(true);
        var ingredient = MekanismChemicalRecipeCapability.CAP_GAS.createIngredient(radioactiveGas, 100);
        assertNull(trait.handleRecipeInner(IO.OUT, null, new ArrayList<>(List.of(ingredient)), null, true));
        assertTrue(trait.isEmpty());
        assertNull(trait.handleRecipeInner(IO.OUT, null, new ArrayList<>(List.of(ingredient)), null, false));
        assertEquals(100, trait.storages[0].getStored());
        assertNull(trait.handleRecipeInner(IO.IN, null, new ArrayList<>(List.of(ingredient)), null, true));
        assertEquals(100, trait.storages[0].getStored());
        assertNull(trait.handleRecipeInner(IO.IN, null, new ArrayList<>(List.of(ingredient)), null, false));
        assertTrue(trait.isEmpty());
    }

    @Test
    void disabledTankRejectsRecipeOutputInSimulationAndExecution() {
        var trait = trait(false);
        var ingredient = MekanismChemicalRecipeCapability.CAP_GAS.createIngredient(radioactiveGas, 100);
        assertNotNull(trait.handleRecipeInner(IO.OUT, null, new ArrayList<>(List.of(ingredient)), null, true));
        assertNotNull(trait.handleRecipeInner(IO.OUT, null, new ArrayList<>(List.of(ingredient)), null, false));
        assertTrue(trait.isEmpty());
    }

    @Test
    void allowingRadiationStillEnforcesChemicalFiltersAndCapacity() {
        var definition = definition(true);
        definition.setCapacity(80);
        var filter = definition.getChemicalFilterSettings();
        filter.setEnable(true);
        filter.setFilterChemicals(new ArrayList<>(List.of(ordinaryGas)));
        var handler = trait(definition).getCapContent(IO.BOTH);
        assertEquals(100, handler.insertChemical(new GasStack(radioactiveGas, 100), Action.EXECUTE).getAmount());
        assertTrue(handler.getChemicalInTank(0).isEmpty());
        filter.setFilterChemicals(new ArrayList<>(List.of(radioactiveGas)));
        assertEquals(20, handler.insertChemical(new GasStack(radioactiveGas, 100), Action.EXECUTE).getAmount());
        assertEquals(80, handler.getChemicalInTank(0).getAmount());
    }

    @Test
    void allowingRadiationDoesNotAllowOtherAttributesThatNeedValidation() {
        var otherAttribute = new ChemicalAttribute() {
            @Override
            public boolean needsValidation() {
                return true;
            }
        };
        var gas = new Gas(GasBuilder.builder().with(new GasAttributes.Radiation(0.01)).with(otherAttribute));
        MekanismAPI.gasRegistry().register(ResourceLocation.fromNamespaceAndPath("mbd2_radiation_test", "other_attribute"), gas);
        var handler = trait(true).getCapContent(IO.BOTH);
        assertFalse(handler.isValid(0, new GasStack(gas, 100)));
        assertEquals(100, handler.insertChemical(new GasStack(gas, 100), Action.EXECUTE).getAmount());
        assertTrue(handler.getChemicalInTank(0).isEmpty());
    }

    @Test
    void settingRoundTripsAndOlderDefinitionsKeepRadiationDisabled() {
        var original = definition(true);
        var saved = original.serializeNBT();
        var restored = new ChemicalTankCapabilityTraitDefinition.Gas();
        restored.deserializeNBT(saved);
        assertTrue(restored.isAllowRadioactiveGases());
        assertTrue(trait(restored).getCapContent(IO.IN).isValid(0, new GasStack(radioactiveGas, 100)));

        saved.remove("allowRadioactiveGases");
        var legacy = new ChemicalTankCapabilityTraitDefinition.Gas();
        legacy.deserializeNBT(saved);
        assertFalse(legacy.isAllowRadioactiveGases());
        assertFalse(trait(legacy).getCapContent(IO.IN).isValid(0, new GasStack(radioactiveGas, 100)));

        original.setAllowRadioactiveGases(false);
        restored.deserializeNBT(original.serializeNBT());
        assertFalse(restored.isAllowRadioactiveGases());
    }

    @Test
    void storedGasCanBeSimulatedAndRemovedAfterSupportIsDisabled() {
        var enabled = trait(true);
        enabled.getCapContent(IO.IN).insertChemical(new GasStack(radioactiveGas, 100), Action.EXECUTE);
        var trait = trait(false);
        trait.storages[0].deserializeNBT(enabled.storages[0].serializeNBT());
        var ingredient = MekanismChemicalRecipeCapability.CAP_GAS.createIngredient(radioactiveGas, 100);
        assertNull(trait.handleRecipeInner(IO.IN, null, new ArrayList<>(List.of(ingredient)), null, true));
        assertEquals(100, trait.storages[0].getStored());
        assertEquals(100, trait.getCapContent(IO.IN).insertChemical(new GasStack(radioactiveGas, 100), Action.EXECUTE).getAmount());
        assertEquals(100, trait.getCapContent(IO.OUT).extractChemical(100, Action.EXECUTE).getAmount());
        assertTrue(trait.isEmpty());
    }

    @Test
    void xeiPreviewAndBoundWidgetsRetainRadioactiveGas() {
        var ingredient = MekanismChemicalRecipeCapability.CAP_GAS.createIngredient(radioactiveGas, 100);

        var preview = assertInstanceOf(WidgetGroup.class,
                MekanismChemicalRecipeCapability.CAP_GAS.createPreviewWidget(ingredient));
        var previewTanks = preview.getWidgetsByType(ChemicalTankWidget.Gas.class);
        assertEquals(1, previewTanks.size());
        var previewTank = previewTanks.get(0);
        assertNotNull(previewTank.getChemicalHandler());
        assertEquals(radioactiveGas, previewTank.getChemicalHandler().getChemicalInTank(0).getType());
        assertEquals(100, previewTank.getChemicalHandler().getChemicalInTank(0).getAmount());

        var bound = assertInstanceOf(ChemicalTankWidget.Gas.class,
                MekanismChemicalRecipeCapability.CAP_GAS.createXEITemplate());
        var content = new Content(ingredient, false, 1f, 0f);
        MekanismChemicalRecipeCapability.CAP_GAS.bindXEIWidget(bound, content, IngredientIO.INPUT);
        assertNotNull(bound.getChemicalHandler());
        assertEquals(radioactiveGas, bound.getChemicalHandler().getChemicalInTank(0).getType());
        bound.setClientSideWidget();
        assertNotNull(bound.lastChemicalInTank);
        assertEquals(radioactiveGas, bound.lastChemicalInTank.getType());
        assertEquals(100, bound.lastChemicalInTank.getAmount());
    }

    private static ChemicalTankCapabilityTraitDefinition.Gas definition(boolean allowRadiation) {
        var definition = new ChemicalTankCapabilityTraitDefinition.Gas();
        definition.setAllowRadioactiveGases(allowRadiation);
        definition.setRecipeHandlerIO(IO.BOTH);
        return definition;
    }

    private static ChemicalTankCapabilityTrait.Gas trait(boolean allowRadiation) {
        return trait(definition(allowRadiation));
    }

    private static ChemicalTankCapabilityTrait.Gas trait(ChemicalTankCapabilityTraitDefinition.Gas definition) {
        return (ChemicalTankCapabilityTrait.Gas) definition.createTrait(null);
    }
}
