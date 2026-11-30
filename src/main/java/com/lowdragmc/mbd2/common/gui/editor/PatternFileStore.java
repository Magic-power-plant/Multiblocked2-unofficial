package com.lowdragmc.mbd2.common.gui.editor;

import com.lowdragmc.mbd2.MBD2;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;

final class PatternFileStore {
    private PatternFileStore() {
    }

    static final String PATTERN_FILE_KEY = "file";
    private static final String PATTERN_FILES_KEY = "pattern_files";

    private record PendingFile(Path temporary, Path target) {
    }

    static void moveAtomically(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Writes a multiblock project, splitting pattern payloads into adjacent JSON files.
     *
     * @param file       requested output file or directory
     * @param projectTag fully expanded project tag
     * @throws IOException when the manifest or pattern files cannot be written
     */
    public static void writeProjectFile(File file, CompoundTag projectTag) throws IOException {
        File manifestFile = projectManifestFile(file).getAbsoluteFile();
        var splitSourceTag = projectTag.copy();
        expandPatternReferences(manifestFile, splitSourceTag);
        var splitProject = splitPatterns(manifestFile, splitSourceTag);
        Path parent = manifestFile.toPath().getParent();
        if (parent == null) {
            throw new IOException("Project manifest has no parent directory: " + manifestFile);
        }
        Files.createDirectories(parent);
        if (Files.isDirectory(manifestFile.toPath())) {
            throw new IOException("Project manifest target is a directory: " + manifestFile);
        }

        var pendingFiles = new ArrayList<PendingFile>();
        try {
            for (var entry : splitProject.patternFiles().entrySet()) {
                var target = patternFile(manifestFile, entry.getKey()).toPath();
                pendingFiles.add(new PendingFile(writePatternTemp(parent, entry.getValue()), target));
            }
            var manifestTemp = writeManifestTemp(parent, splitProject.manifest());
            pendingFiles.add(new PendingFile(manifestTemp, manifestFile.toPath()));
            commitPendingFiles(pendingFiles);
        } finally {
            for (var pending : pendingFiles) {
                deleteQuietly(pending.temporary());
            }
        }

        File requestedFile = file.getAbsoluteFile();
        if (isFlatProjectFile(requestedFile) && !requestedFile.equals(manifestFile) && requestedFile.isFile()) {
            try {
                Files.deleteIfExists(requestedFile.toPath());
            } catch (IOException e) {
                MBD2.LOGGER.warn("Saved multiblock manifest {}, but could not remove legacy flat file {}", manifestFile, requestedFile, e);
            }
        }
    }

    private static Path writePatternTemp(Path parent, CompoundTag patternTag) throws IOException {
        Path temporary = Files.createTempFile(parent, ".mbd2-pattern.", ".tmp");
        boolean verified = false;
        try {
            writePatternJson(temporary.toFile(), patternTag);
            var written = readPatternFile(temporary.toFile());
            if (!written.equals(patternTag)) {
                throw new IOException("Written multiblock pattern did not pass verification");
            }
            verified = true;
            return temporary;
        } finally {
            if (!verified) {
                deleteQuietly(temporary);
            }
        }
    }

    private static Path writeManifestTemp(Path parent, CompoundTag manifestTag) throws IOException {
        Path temporary = Files.createTempFile(parent, ".mbd2-manifest.", ".tmp");
        boolean verified = false;
        try {
            NbtIo.write(manifestTag, temporary.toFile());
            var written = NbtIo.read(temporary.toFile());
            if (written == null || !written.equals(manifestTag)) {
                throw new IOException("Written multiblock manifest did not pass verification");
            }
            verified = true;
            return temporary;
        } finally {
            if (!verified) {
                deleteQuietly(temporary);
            }
        }
    }

    private static void commitPendingFiles(List<PendingFile> pendingFiles) throws IOException {
        var backups = new LinkedHashMap<Path, Path>();
        var originalTargets = new HashSet<Path>();
        var touched = new ArrayList<Path>();
        try {
            for (var pending : pendingFiles) {
                var target = pending.target();
                if (Files.isDirectory(target)) {
                    throw new IOException("Project output target is a directory: " + target);
                }
                touched.add(target);
                if (Files.exists(target)) {
                    originalTargets.add(target);
                    var backup = Files.createTempFile(target.getParent(), ".mbd2-backup.", ".tmp");
                    Files.deleteIfExists(backup);
                    backups.put(target, backup);
                    moveAtomically(target, backup);
                }
                moveAtomically(pending.temporary(), target);
            }
        } catch (IOException e) {
            for (int i = touched.size() - 1; i >= 0; i--) {
                var target = touched.get(i);
                if (!originalTargets.contains(target) || backups.containsKey(target) && !Files.exists(target)) {
                    deleteQuietly(target);
                }
            }
            var backupEntries = new ArrayList<>(backups.entrySet());
            for (int i = backupEntries.size() - 1; i >= 0; i--) {
                var entry = backupEntries.get(i);
                if (Files.exists(entry.getValue())) {
                    moveAtomically(entry.getValue(), entry.getKey());
                }
            }
            throw e;
        } finally {
            for (var backup : backups.values()) {
                deleteQuietly(backup);
            }
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            MBD2.LOGGER.warn("Could not remove temporary multiblock file {}", path, e);
        }
    }

    /**
     * Reads a multiblock project and expands any referenced pattern JSON files.
     *
     * @param file flat legacy file, manifest file, or project directory
     * @return expanded project tag, or {@code null} when the NBT file is empty
     * @throws IOException when the manifest or a referenced pattern file cannot be read
     */
    @Nullable
    public static CompoundTag readProjectFile(File file) throws IOException {
        var projectFile = existingProjectFile(file);
        var tag = NbtIo.read(projectFile);
        if (tag != null) {
            expandPatternReferences(projectFile, tag);
        }
        return tag;
    }

    /**
     * Resolves the existing project file for a requested path.
     *
     * @param file flat file, manifest file, or project directory
     * @return manifest file when present, otherwise {@code file}
     */
    public static File existingProjectFile(File file) {
        File manifestFile = projectManifestFile(file);
        if (manifestFile.isFile()) {
            return manifestFile;
        }
        return file;
    }

    /**
     * Resolves the manifest path used by the split-pattern project format.
     *
     * @param file flat file, manifest file, or project directory
     * @return manifest path named after its containing directory
     */
    public static File projectManifestFile(File file) {
        if (isManifestPath(file)) {
            return file;
        }
        File directory = projectDirectory(file);
        return new File(directory, directory.getName() + ".mb");
    }

    private static File projectDirectory(File file) {
        if (file.isDirectory()) {
            return file;
        }
        File parent = file.getParentFile();
        String name = stripExtension(file.getName());
        return parent == null ? new File(name) : new File(parent, name);
    }

    private static boolean isManifestPath(File file) {
        File parent = file.getParentFile();
        return parent != null && file.getName().endsWith(".mb") && stripExtension(file.getName()).equals(parent.getName());
    }

    private static boolean isFlatProjectFile(File file) {
        return file.getName().endsWith(".mb") && !isManifestPath(file);
    }

    /**
     * Appends a pattern to a project tag and mirrors it as the selected top-level pattern.
     *
     * @param projectTag   mutable project tag to update
     * @param newPattern   expanded pattern tag to append
     * @param existingFile whether {@code projectTag} came from an existing project file and may contain references
     * @param projectFile  project file used to resolve references when {@code existingFile} is true
     * @return selected index of the appended pattern
     * @throws IOException when existing pattern references cannot be expanded
     */
    public static int appendPattern(CompoundTag projectTag, CompoundTag newPattern, boolean existingFile, File projectFile) throws IOException {
        if (existingFile) {
            expandPatternReferences(projectFile, projectTag);
        }
        ListTag patterns = new ListTag();
        if (projectTag.contains("patterns")) {
            if (!(projectTag.get("patterns") instanceof ListTag existingPatterns) || !PlaceholderCodec.allCompounds(existingPatterns)) {
                throw new IOException("Multiblock patterns must be a compound list");
            }
            patterns.addAll(existingPatterns);
        } else if (existingFile && projectTag.contains("placeholders", Tag.TAG_COMPOUND)) {
            patterns.add(copyTopLevelPattern(projectTag));
        }
        patterns.add(newPattern);
        projectTag.put("patterns", patterns);
        int index = patterns.size() - 1;
        projectTag.putInt("selected_pattern", index);
        mirrorPatternToTopLevel(projectTag, newPattern);
        return index;
    }

    private record SplitProject(CompoundTag manifest, LinkedHashMap<String, CompoundTag> patternFiles) {
    }

    private static SplitProject splitPatterns(File projectFile, CompoundTag projectTag) throws IOException {
        // The caller already supplied a private working copy; do not deep-copy a million-cell pattern a second time.
        var tag = projectTag;
        ListTag patternRefs = new ListTag();
        var patternFiles = new LinkedHashMap<String, CompoundTag>();
        if (tag.contains("patterns")) {
            if (!(tag.get("patterns") instanceof ListTag patterns) || !PlaceholderCodec.allCompounds(patterns)) {
                throw new IOException("Multiblock patterns must be a compound list");
            }
            for (int i = 0; i < patterns.size(); i++) {
                var pattern = patterns.getCompound(i);
                if (isPatternReference(pattern)) {
                    pattern = readPatternFile(patternFile(projectFile, pattern.getString(PATTERN_FILE_KEY)));
                }
                var fileName = patternFileName(projectFile, i, patterns.size());
                patternFiles.put(fileName, pattern);
                var ref = new CompoundTag();
                ref.putString(PATTERN_FILE_KEY, fileName);
                patternRefs.add(ref);
            }
        } else if (tag.contains("placeholders", Tag.TAG_COMPOUND)) {
            var pattern = copyTopLevelPattern(tag);
            var fileName = patternFileName(projectFile, 0, 1);
            patternFiles.put(fileName, pattern);
            var ref = new CompoundTag();
            ref.putString(PATTERN_FILE_KEY, fileName);
            patternRefs.add(ref);
        }
        if (!patternRefs.isEmpty()) {
            tag.put("patterns", patternRefs);
            tag.remove(PATTERN_FILES_KEY);
            removePatternValues(tag);
        }
        return new SplitProject(tag, patternFiles);
    }

    /**
     * Expands pattern JSON references in a project tag loaded from the filesystem.
     *
     * @param projectFile manifest or flat project file used as the pattern-reference base path
     * @param projectTag  mutable project tag to expand
     * @throws IOException when a referenced pattern file cannot be read
     */
    public static void expandPatternReferences(File projectFile, CompoundTag projectTag) throws IOException {
        String key = getPatternReferenceKey(projectTag);
        if (key == null) {
            return;
        }
        if (!projectTag.contains(key, Tag.TAG_LIST) || !(projectTag.get(key) instanceof ListTag patterns) || !PlaceholderCodec.allCompounds(patterns)) {
            throw new IOException("Multiblock pattern references must be a compound list");
        }
        var expandedPatterns = new ListTag();
        boolean expanded = false;
        for (int i = 0; i < patterns.size(); i++) {
            var pattern = patterns.getCompound(i);
            if (isPatternReference(pattern)) {
                expandedPatterns.add(readPatternFile(patternFile(projectFile, pattern.getString(PATTERN_FILE_KEY))));
                expanded = true;
            } else {
                expandedPatterns.add(pattern.copy());
            }
        }
        if (expanded) {
            projectTag.put("patterns", expandedPatterns);
            projectTag.remove(PATTERN_FILES_KEY);
            if (!expandedPatterns.isEmpty()) {
                var selected = Math.max(0, Math.min(projectTag.getInt("selected_pattern"), expandedPatterns.size() - 1));
                mirrorPatternToTopLevel(projectTag, expandedPatterns.getCompound(selected));
            }
        }
    }

    /**
     * Expands pattern JSON references in a project tag loaded from mod resources.
     *
     * @param source      class whose classloader provides the asset resource
     * @param projectFile asset-relative project file path
     * @param projectTag  mutable project tag to expand
     * @throws IOException when a referenced pattern resource cannot be read
     */
    public static void expandPatternReferences(Class<?> source, String projectFile, CompoundTag projectTag) throws IOException {
        String key = getPatternReferenceKey(projectTag);
        if (key == null) {
            return;
        }
        if (!projectTag.contains(key, Tag.TAG_LIST) || !(projectTag.get(key) instanceof ListTag patterns) || !PlaceholderCodec.allCompounds(patterns)) {
            throw new IOException("Multiblock pattern references must be a compound list");
        }
        var expandedPatterns = new ListTag();
        boolean expanded = false;
        for (int i = 0; i < patterns.size(); i++) {
            var pattern = patterns.getCompound(i);
            if (isPatternReference(pattern)) {
                expandedPatterns.add(readPatternResource(source, projectFile, pattern.getString(PATTERN_FILE_KEY)));
                expanded = true;
            } else {
                expandedPatterns.add(pattern.copy());
            }
        }
        if (expanded) {
            projectTag.put("patterns", expandedPatterns);
            projectTag.remove(PATTERN_FILES_KEY);
            if (!expandedPatterns.isEmpty()) {
                var selected = Math.max(0, Math.min(projectTag.getInt("selected_pattern"), expandedPatterns.size() - 1));
                mirrorPatternToTopLevel(projectTag, expandedPatterns.getCompound(selected));
            }
        }
    }

    @Nullable
    private static String getPatternReferenceKey(CompoundTag projectTag) {
        if (projectTag.contains(PATTERN_FILES_KEY, Tag.TAG_LIST)) {
            return PATTERN_FILES_KEY;
        }
        if (projectTag.contains("patterns", Tag.TAG_LIST)) {
            var patterns = projectTag.getList("patterns", Tag.TAG_COMPOUND);
            if (patterns.isEmpty()) {
                return null;
            }
            return patterns.stream().allMatch(CompoundTag.class::isInstance) &&
                    patterns.stream().map(CompoundTag.class::cast).anyMatch(PatternFileStore::isPatternReference) ?
                    "patterns" : null;
        }
        return projectTag.contains(PATTERN_FILES_KEY, Tag.TAG_LIST) ? PATTERN_FILES_KEY : null;
    }

    static boolean isPatternReference(CompoundTag tag) {
        return tag.contains(PATTERN_FILE_KEY, Tag.TAG_STRING) && !tag.contains("placeholders", Tag.TAG_COMPOUND);
    }

    private static void writePatternJson(File file, CompoundTag patternTag) throws IOException {
        try (var writer = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8)) {
            NbtJsonCodec.writePatternJson(writer, patternTag);
        }
    }

    private static CompoundTag readPatternFile(File file) throws IOException {
        try (var reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            return NbtJsonCodec.readPatternJson(reader);
        }
    }

    private static CompoundTag readPatternResource(Class<?> source, String projectFile, String fileName) throws IOException {
        String resourcePath = resourcePatternPath(projectFile, fileName);
        try (InputStream inputStream = source.getResourceAsStream("/assets/" + resourcePath)) {
            if (inputStream == null) {
                throw new IOException("Missing multiblock pattern json resource: " + resourcePath);
            }
            try (var reader = new InputStreamReader(inputStream, StandardCharsets.UTF_8)) {
                return NbtJsonCodec.readPatternJson(reader);
            }
        }
    }

    private static String resourcePatternPath(String projectFile, String fileName) throws IOException {
        var normalized = projectFile.replace('\\', '/');
        Path projectPath = Path.of(normalized);
        Path parent = projectPath.getParent();
        Path base = parent == null ? Path.of("") : parent;
        Path candidate = base.resolve(fileName).normalize();
        if (candidate.isAbsolute() || candidate.startsWith("..")) {
            throw new IOException("Pattern resource path escapes its project directory: " + fileName);
        }
        return candidate.toString().replace('\\', '/');
    }

    private static File patternFile(File projectFile, String fileName) throws IOException {
        Path base = patternDirectory(projectFile).getAbsoluteFile().toPath().normalize();
        Path candidate = base.resolve(fileName).normalize();
        if (candidate.equals(base) || !candidate.startsWith(base)) {
            throw new IOException("Pattern path escapes its project directory: " + fileName);
        }
        return candidate.toFile();
    }

    private static File patternDirectory(File projectFile) {
        File parent = projectFile.getParentFile();
        return parent == null ? new File(".") : parent;
    }

    private static String patternFileName(File projectFile, int index, int count) {
        var baseName = sanitizeFileName(stripExtension(projectFile.getName()));
        if (count <= 1) {
            return baseName + ".json";
        }
        return baseName + "_" + (index + 1) + ".json";
    }

    private static String sanitizeFileName(String name) {
        var sanitized = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
        return sanitized.isBlank() ? "multiblock" : sanitized;
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot <= 0 ? name : name.substring(0, dot);
    }

    private static void removePatternValues(CompoundTag tag) {
        tag.remove("placeholders");
        tag.remove("layer_axis");
        tag.remove("aisle_repetitions");
        tag.remove("shape_infos");
    }

    /**
     * Copies the legacy top-level pattern fields into a standalone pattern tag.
     *
     * @param projectTag project tag containing top-level pattern fields
     * @return new pattern tag
     */
    public static CompoundTag copyTopLevelPattern(CompoundTag projectTag) {
        CompoundTag pattern = new CompoundTag();
        copyPatternValue(projectTag, pattern, "placeholders");
        copyPatternValue(projectTag, pattern, "layer_axis");
        copyPatternValue(projectTag, pattern, "aisle_repetitions");
        copyPatternValue(projectTag, pattern, "shape_infos");
        return pattern;
    }

    /**
     * Mirrors a selected pattern into legacy top-level project fields.
     *
     * @param projectTag project tag to mutate
     * @param pattern    pattern tag whose fields should be mirrored
     */
    public static void mirrorPatternToTopLevel(CompoundTag projectTag, CompoundTag pattern) {
        copyPatternValue(pattern, projectTag, "placeholders");
        copyPatternValue(pattern, projectTag, "layer_axis");
        copyPatternValue(pattern, projectTag, "aisle_repetitions");
        copyPatternValue(pattern, projectTag, "shape_infos");
    }

    private static void copyPatternValue(CompoundTag from, CompoundTag to, String key) {
        if (from.contains(key)) {
            to.put(key, from.get(key).copy());
        }
    }
}
