package com.lowdragmc.mbd2.core.mixins;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MixinRegistrationTest {
    private static final String MIXIN_ANNOTATION = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final List<String> CONFIG_SECTIONS = List.of("mixins", "client", "server");

    @Test
    void everyMixinClassIsRegisteredExactlyOnceAndEveryEntryExists() throws Exception {
        JsonObject config;
        try (var stream = MBDMixinPlugin.class.getResourceAsStream("/mixins.mbd2.json")) {
            assertNotNull(stream, "mixins.mbd2.json must be on the main runtime classpath");
            config = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }

        String mixinPackage = config.get("package").getAsString();
        Set<String> discovered = discoverMixinClasses(mixinPackage);
        List<String> configuredEntries = new ArrayList<>();
        Set<String> configured = new TreeSet<>();
        for (String section : CONFIG_SECTIONS) {
            if (!config.has(section)) continue;
            for (var element : config.getAsJsonArray(section)) {
                String entry = element.getAsString();
                assertFalse(entry.isBlank(), () -> "blank Mixin entry in " + section);
                configuredEntries.add(entry);
                assertTrue(configured.add(entry), () -> "duplicate Mixin entry: " + entry);
            }
        }

        assertEquals(discovered, configured, () -> registrationDifference(discovered, configured));
        assertEquals(discovered.size(), configuredEntries.size(),
                "the number of @Mixin classes must equal the number of configuration entries");
    }

    private static Set<String> discoverMixinClasses(String mixinPackage) throws Exception {
        var codeSource = MBDMixinPlugin.class.getProtectionDomain().getCodeSource();
        assertNotNull(codeSource, "the main Mixin classes must have a readable code source");
        Path packageRoot = Path.of(codeSource.getLocation().toURI()).resolve(mixinPackage.replace('.', '/'));
        String packagePrefix = mixinPackage + ".";
        Set<String> result = new TreeSet<>();
        try (var paths = Files.walk(packageRoot)) {
            for (Path classFile : paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".class"))
                    .toList()) {
                ClassReader reader;
                try (var input = Files.newInputStream(classFile)) {
                    reader = new ClassReader(input);
                }
                boolean[] mixin = {false};
                reader.accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                        if (MIXIN_ANNOTATION.equals(descriptor)) {
                            mixin[0] = true;
                        }
                        return super.visitAnnotation(descriptor, visible);
                    }
                }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                if (mixin[0]) {
                    String binaryName = reader.getClassName().replace('/', '.');
                    assertTrue(binaryName.startsWith(packagePrefix), binaryName);
                    result.add(binaryName.substring(packagePrefix.length()));
                }
            }
        }
        return result;
    }

    private static String registrationDifference(Set<String> discovered, Set<String> configured) {
        Set<String> unregistered = new TreeSet<>(discovered);
        unregistered.removeAll(configured);
        Set<String> stale = new TreeSet<>(configured);
        stale.removeAll(discovered);
        return "unregistered=" + unregistered + "; stale=" + stale;
    }
}
