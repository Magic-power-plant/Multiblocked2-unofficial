package com.lowdragmc.mbd2.core;

import com.lowdragmc.lowdraglib.gui.editor.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib.gui.editor.annotation.Configurable;
import com.lowdragmc.lowdraglib.gui.editor.annotation.LDLRegister;
import com.lowdragmc.lowdraglib.gui.editor.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib.syncdata.annotation.DescSynced;
import com.lowdragmc.lowdraglib.syncdata.annotation.DropSaved;
import com.lowdragmc.lowdraglib.syncdata.annotation.Persisted;
import com.lowdragmc.mbd2.MBD2;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import com.lowdragmc.mbd2.client.renderer.ItemTextureRenderer;
import com.lowdragmc.mbd2.client.renderer.KubeJSRenderer;
import com.lowdragmc.mbd2.common.machine.definition.MBDMachineDefinition;
import com.lowdragmc.mbd2.common.trait.CapabilityIO;
import com.lowdragmc.mbd2.common.trait.RecipeCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.RecipeCapabilityTraitDefinition;
import com.lowdragmc.mbd2.common.trait.SimpleCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.forgeenergy.ForgeEnergyCapabilityTraitDefinition;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.util.Annotations;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MetadataContractTest {
    @Test
    void registrationsAreUniqueAndEditorStateIsPerInstance() throws Exception {
        // Scan bytecode so optional integrations and client types need not be loadable.
        var root = Path.of(MBD2.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var registrations = new HashMap<String, String>();
        try (var classes = Files.walk(root.resolve("com/lowdragmc/mbd2"))) {
            for (var file : classes.filter(path -> path.toString().endsWith(".class")).toList()) {
                var node = new ClassNode();
                new ClassReader(Files.readAllBytes(file)).accept(node,
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                for (var annotation : List.of(LDLRegister.class, LDLRegisterClient.class)) {
                    var registration = Annotations.getVisible(node, annotation);
                    if (registration == null) continue;
                    String group = Annotations.getValue(registration, "group", "");
                    String name = Annotations.getValue(registration, "name", "");
                    assertFalse(group.isBlank() || name.isBlank(), node.name);
                    var key = annotation.getSimpleName() + "/" + group + "/" + name;
                    assertNull(registrations.put(key, node.name), () -> "Duplicate " + key + " on " + node.name);
                }
                for (var field : node.fields) {
                    if (Annotations.getVisible(field, Configurable.class) != null || Annotations.getVisible(field, Persisted.class) != null) {
                        assertEquals(0, field.access & Opcodes.ACC_STATIC, node.name + "." + field.name);
                    }
                }
            }
        }
        assertEquals(Type.getInternalName(ItemTextureRenderer.class), registrations.get("LDLRegisterClient/renderer/item_texture"));
        assertEquals(Type.getInternalName(KubeJSRenderer.class), registrations.get("LDLRegisterClient/renderer/kubejs"));
        assertEquals(Type.getInternalName(ForgeEnergyCapabilityTraitDefinition.class), registrations.get("LDLRegister/trait/forge_energy_storage"));
    }

    @Test
    void displayNamesAndRecipeGroupRetainTheirEditorContracts() {
        for (var field : List.of(setting(MBDRecipeType.class, "recipe_type.display_name"),
                setting(MBDMachineDefinition.class, "config.definition.display_name"))) {
            assertEquals(String.class, field.getType(), field.toString());
            assertTrue(field.isAnnotationPresent(Persisted.class), field.toString());
        }
        var group = setting(RecipeCapabilityTraitDefinition.class, "config.definition.trait.recipe_group");
        assertFalse(group.getAnnotation(Configurable.class).forceUpdate(), group.toString());
    }

    private static Field setting(Class<?> owner, String editorKey) {
        var matches = Arrays.stream(owner.getDeclaredFields()).filter(field -> {
            var option = field.getAnnotation(Configurable.class);
            return option != null && option.name().equals(editorKey);
        }).toList();
        assertEquals(1, matches.size(), owner.getSimpleName() + " / " + editorKey);
        return matches.get(0);
    }

    @Test
    void textureSetterTargetsItsPersistedResourceLocation() throws ReflectiveOperationException {
        var setter = ItemTextureRenderer.class.getMethod("setTexture", ResourceLocation.class).getAnnotation(ConfigSetter.class);
        assertNotNull(setter);
        var field = ItemTextureRenderer.class.getDeclaredField(setter.field());
        assertEquals(ResourceLocation.class, field.getType());
        assertTrue(field.isAnnotationPresent(Persisted.class), field.toString());
    }

    @Test
    void runtimeTraitStateIsAvailableThroughTheManagedFieldHolder() {
        var definition = new ForgeEnergyCapabilityTraitDefinition();
        var recipe = new RecipeCapabilityTrait(null, definition) {};
        var simple = new SimpleCapabilityTrait(null, definition) {};
        checkManagedFields(recipe, RecipeCapabilityTrait.class, Set.of(IO.class, String.class));
        checkManagedFields(simple, SimpleCapabilityTrait.class, Set.of(CapabilityIO.class));
    }

    private static void checkManagedFields(RecipeCapabilityTrait trait, Class<?> owner, Set<Class<?>> requiredTypes) {
        var persistedTypes = new HashSet<Class<?>>();
        for (var field : owner.getDeclaredFields()) {
            if (!field.isAnnotationPresent(Persisted.class)) continue;
            persistedTypes.add(field.getType());
            var key = trait.getFieldHolder().getSyncedFieldIndex(field.getName());
            assertNotNull(key, field.toString());
            assertTrue(key.isPersist(), field.toString());
            assertEquals(field.isAnnotationPresent(DescSynced.class), key.isDestSync(), field.toString());
            assertEquals(field.isAnnotationPresent(DropSaved.class), key.isDrop(), field.toString());
            if (requiredTypes.contains(field.getType())) assertTrue(key.isDestSync(), field.toString());
            if (field.getType() == IO.class || field.getType() == CapabilityIO.class) assertTrue(key.isDrop(), field.toString());
        }
        assertTrue(persistedTypes.containsAll(requiredTypes), () -> owner + " missing persisted state, found " + persistedTypes);
    }
}
