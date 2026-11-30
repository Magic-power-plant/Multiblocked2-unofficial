package com.lowdragmc.mbd2.utils;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import com.lowdragmc.mbd2.MBD2;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.function.BiConsumer;

/**
 * File helpers for loading NBT-backed project resources from directories.
 */
public class FileUtils {
    public static void loadNBTFiles(File path, String extension, BiConsumer<File, CompoundTag> consumer) {
        if (path.exists() && path.isDirectory()) {
            // walk through all files under the directory, including subdirectory
            try {
                Files.walkFileTree(path.toPath(), new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) {
                        if (path.getFileName().toString().endsWith(extension)) {
                            CompoundTag tag;
                            try {
                                tag = NbtIo.read(path.toFile());
                            } catch (IOException | RuntimeException e) {
                                MBD2.LOGGER.error("Could not read project {}", path, e);
                                return FileVisitResult.CONTINUE;
                            }
                            if (tag != null) consumer.accept(path.toFile(), tag);
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) {
                MBD2.LOGGER.error("Could not scan project directory {}", path, e);
            }
        }
    }
}
