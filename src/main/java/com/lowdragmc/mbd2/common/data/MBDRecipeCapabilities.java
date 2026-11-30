package com.lowdragmc.mbd2.common.data;

import com.lowdragmc.mbd2.MBD2;
import com.lowdragmc.mbd2.api.registry.MBDRegistries;
import com.lowdragmc.mbd2.common.capability.recipe.*;
import com.lowdragmc.mbd2.integration.arsnouveau.ArsNouveauSourceRecipeCapability;
import com.lowdragmc.mbd2.integration.botania.BotaniaManaRecipeCapability;
import com.lowdragmc.mbd2.integration.bloodmagic.BloodMagicSoulNetworkRecipeCapability;
import com.lowdragmc.mbd2.integration.bloodmagic.BloodMagicWillRecipeCapability;
import com.lowdragmc.mbd2.common.event.MBDRegistryEvent;
import com.lowdragmc.mbd2.common.capability.recipe.LongFeRecipeCapability;
import com.lowdragmc.mbd2.integration.create.CreateRPMRecipeCapability;
import com.lowdragmc.mbd2.integration.create.CreateStressRecipeCapability;
import com.lowdragmc.mbd2.integration.embers.EmbersEmberRecipeCapability;
import com.lowdragmc.mbd2.integration.gtm.GTMEnergyRecipeCapability;
import com.lowdragmc.mbd2.integration.manaandartifice.ManaAndArtificeEldrinRecipeCapability;
import com.lowdragmc.mbd2.integration.mekanism.MekanismChemicalRecipeCapability;
import com.lowdragmc.mbd2.integration.mekanism.MekanismHeatRecipeCapability;
import com.lowdragmc.mbd2.integration.naturesaura.NaturesAuraRecipeCapability;
import com.lowdragmc.mbd2.integration.pneumaticcraft.PNCHeatRecipeCapability;
import com.lowdragmc.mbd2.integration.pneumaticcraft.PNCPressureAirRecipeCapability;
import net.minecraftforge.fml.ModLoader;

/**
 * Startup registrar for recipe capability channels.
 * <p>
 * Recipe capabilities define the typed input/output domains that recipes and
 * traits can exchange, such as items, fluids, energy, entities, redstone, and
 * optional integration resources. The registry is populated once during mod
 * loading and then treated as immutable by recipe serialization and runtime
 * recipe logic.
 */
public class MBDRecipeCapabilities {

    /**
     * Registers built-in, optional integration, and addon recipe capabilities.
     * <p>
     * Optional capabilities are skipped unless their integration mod is loaded.
     * Addons should register additional capabilities from
     * {@link MBDRegistryEvent.RecipeCapability}; direct runtime mutation is not
     * supported.
     */
    public static void init() {
        MBDRegistries.RECIPE_CAPABILITIES.unfreeze();
        MBDRegistries.RECIPE_CAPABILITIES.register(ItemRecipeCapability.CAP.name, ItemRecipeCapability.CAP);
        MBDRegistries.RECIPE_CAPABILITIES.register(ItemDurabilityRecipeCapability.CAP.name, ItemDurabilityRecipeCapability.CAP);
        MBDRegistries.RECIPE_CAPABILITIES.register(FluidRecipeCapability.CAP.name, FluidRecipeCapability.CAP);
        MBDRegistries.RECIPE_CAPABILITIES.register(EntityRecipeCapability.CAP.name, EntityRecipeCapability.CAP);
        MBDRegistries.RECIPE_CAPABILITIES.register(ForgeEnergyRecipeCapability.CAP.name, ForgeEnergyRecipeCapability.CAP);
        MBDRegistries.RECIPE_CAPABILITIES.register(LongFeRecipeCapability.CAP.name, LongFeRecipeCapability.CAP);
        MBDRegistries.RECIPE_CAPABILITIES.register(RedstoneSignalRecipeCapability.CAP.name, RedstoneSignalRecipeCapability.CAP);
        // Register the mod capabilities
        if (MBD2.isBotaniaLoaded()) {
            MBDRegistries.RECIPE_CAPABILITIES.register(BotaniaManaRecipeCapability.CAP.name, BotaniaManaRecipeCapability.CAP);
        } else {
            OptionalRecipeReferences.CAPABILITY.unavailable("botania", "botania_mana");
        }
        if (MBD2.isArsNouveauLoaded()) {
            MBDRegistries.RECIPE_CAPABILITIES.register(ArsNouveauSourceRecipeCapability.CAP.name, ArsNouveauSourceRecipeCapability.CAP);
        } else {
            OptionalRecipeReferences.CAPABILITY.unavailable("ars_nouveau", "ars_nouveau_source");
        }
        if (MBD2.isGTMLoaded()) {
            MBDRegistries.RECIPE_CAPABILITIES.register(GTMEnergyRecipeCapability.CAP.name, GTMEnergyRecipeCapability.CAP);
        } else {
            OptionalRecipeReferences.CAPABILITY.unavailable("gtceu", "gtm_energy");
        }
        if (MBD2.isMekanismLoaded()) {
            MBDRegistries.RECIPE_CAPABILITIES.register(MekanismChemicalRecipeCapability.CAP_SLURRY.name, MekanismChemicalRecipeCapability.CAP_SLURRY);
            MBDRegistries.RECIPE_CAPABILITIES.register(MekanismChemicalRecipeCapability.CAP_GAS.name, MekanismChemicalRecipeCapability.CAP_GAS);
            MBDRegistries.RECIPE_CAPABILITIES.register(MekanismChemicalRecipeCapability.CAP_INFUSE.name, MekanismChemicalRecipeCapability.CAP_INFUSE);
            MBDRegistries.RECIPE_CAPABILITIES.register(MekanismChemicalRecipeCapability.CAP_PIGMENT.name, MekanismChemicalRecipeCapability.CAP_PIGMENT);
            MBDRegistries.RECIPE_CAPABILITIES.register(MekanismHeatRecipeCapability.CAP.name, MekanismHeatRecipeCapability.CAP);
        } else {
            OptionalRecipeReferences.CAPABILITY.unavailable("mekanism", "mek_gas", "mek_infuse", "mek_pigment", "mek_slurry", "mek_heat");
        }
        if (MBD2.isCreateLoaded()) {
            MBDRegistries.RECIPE_CAPABILITIES.register(CreateStressRecipeCapability.CAP.name, CreateStressRecipeCapability.CAP);
            MBDRegistries.RECIPE_CAPABILITIES.register(CreateRPMRecipeCapability.CAP.name, CreateRPMRecipeCapability.CAP);
        } else {
            OptionalRecipeReferences.CAPABILITY.unavailable("create", "create_stress", "create_rpm");
        }
        if (MBD2.isNaturesAuraLoaded()) {
            MBDRegistries.RECIPE_CAPABILITIES.register(NaturesAuraRecipeCapability.CAP.name, NaturesAuraRecipeCapability.CAP);
        } else {
            OptionalRecipeReferences.CAPABILITY.unavailable("naturesaura", "natures_aura");
        }
        if (MBD2.isPneumaticCraftLoaded()) {
            MBDRegistries.RECIPE_CAPABILITIES.register(PNCPressureAirRecipeCapability.CAP.name, PNCPressureAirRecipeCapability.CAP);
            MBDRegistries.RECIPE_CAPABILITIES.register(PNCHeatRecipeCapability.CAP.name, PNCHeatRecipeCapability.CAP);
        } else {
            OptionalRecipeReferences.CAPABILITY.unavailable("pneumaticcraft", "pneumatic_pressure_air", "pneumatic_heat");
        }
        if (MBD2.isEmbersLoaded()) {
            MBDRegistries.RECIPE_CAPABILITIES.register(EmbersEmberRecipeCapability.CAP.name, EmbersEmberRecipeCapability.CAP);
        } else {
            OptionalRecipeReferences.CAPABILITY.unavailable("embers", "embers_ember");
        }
        if (MBD2.isBloodMagicLoaded()) {
            MBDRegistries.RECIPE_CAPABILITIES.register(BloodMagicWillRecipeCapability.CAP.name, BloodMagicWillRecipeCapability.CAP);
            MBDRegistries.RECIPE_CAPABILITIES.register(BloodMagicSoulNetworkRecipeCapability.CAP.name, BloodMagicSoulNetworkRecipeCapability.CAP);
        } else {
            OptionalRecipeReferences.CAPABILITY.unavailable("bloodmagic", "bloodmagic_will", "bloodmagic_soul_network");
        }
        if (MBD2.isManaAndArtificeLoaded()) {
            MBDRegistries.RECIPE_CAPABILITIES.register(ManaAndArtificeEldrinRecipeCapability.CAP.name, ManaAndArtificeEldrinRecipeCapability.CAP);
        } else {
            OptionalRecipeReferences.CAPABILITY.unavailable("mna", "mana_and_artifice_eldrin");
        }
        ModLoader.get().postEvent(new MBDRegistryEvent.RecipeCapability());
        MBDRegistries.RECIPE_CAPABILITIES.freeze();
    }
}
