package com.lowdragmc.mbd2.common.gui.editor;

import com.lowdragmc.lowdraglib.gui.editor.annotation.LDLRegister;
import com.lowdragmc.lowdraglib.gui.editor.data.IProject;
import com.lowdragmc.lowdraglib.gui.editor.data.Resources;
import com.lowdragmc.lowdraglib.gui.editor.data.resource.Resource;
import com.lowdragmc.lowdraglib.gui.editor.ui.Editor;
import com.lowdragmc.lowdraglib.gui.widget.WidgetGroup;
import com.lowdragmc.lowdraglib.utils.BlockInfo;
import com.lowdragmc.mbd2.MBD2;
import com.lowdragmc.mbd2.api.pattern.BlockPattern;
import com.lowdragmc.mbd2.api.pattern.MultiblockShapeInfo;
import com.lowdragmc.mbd2.api.pattern.TraceabilityPredicate;
import com.lowdragmc.mbd2.api.pattern.predicates.PredicateBlocks;
import com.lowdragmc.mbd2.api.pattern.predicates.SimplePredicate;
import com.lowdragmc.mbd2.api.pattern.util.RelativeDirection;
import com.lowdragmc.mbd2.api.registry.MBDRegistries;
import com.lowdragmc.mbd2.common.gui.editor.multiblock.BlockPlaceholder;
import com.lowdragmc.mbd2.common.gui.editor.multiblock.MultiblockAreaPanel;
import com.lowdragmc.mbd2.common.gui.editor.multiblock.MultiblockPatternPanel;
import com.lowdragmc.mbd2.common.machine.definition.MultiblockMachineDefinition;
import com.lowdragmc.mbd2.common.machine.definition.config.*;
import com.lowdragmc.mbd2.utils.ControllerBlockInfo;
import lombok.Getter;
import lombok.NoArgsConstructor;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.*;

/**
 * Editor project for multiblock machine definitions and pattern authoring.
 *
 * <p>The project extends the base machine project with predicate resources, 3D block placeholders, layer-axis and
 * aisle-repetition settings, shape previews, and multiple selectable patterns. Project saving writes a manifest
 * {@code .mb} file and splits pattern data into adjacent JSON files for easier inspection and version control; loading
 * expands those pattern references back into NBT before deserialization.</p>
 */
@Getter
@LDLRegister(name = "mb", group = "editor.machine")
@NoArgsConstructor
public class MultiblockMachineProject extends MachineProject {
    private static final int MAX_PATTERN_REPETITION = BlockPattern.MAX_AISLE_REPETITION;

    private transient File loadingFile;
    protected BlockPlaceholder[][][] blockPlaceholders;
    protected Direction.Axis layerAxis = Direction.Axis.Y;
    protected int[][] aisleRepetitions;
    protected PredicateResource predicateResource;
    protected List<MultiblockShapeInfo> multiblockShapeInfos = new ArrayList<>();
    protected List<PatternInfo> multiblockPatterns = new ArrayList<>();
    protected int selectedPatternIndex;

    /**
     * Immutable snapshot of one editable multiblock pattern.
     *
     * @param blockPlaceholders 3D placeholder grid
     * @param layerAxis         axis used by the pattern editor for layer slicing
     * @param aisleRepetitions  min/max repetition pairs for each layer along {@code layerAxis}
     * @param shapeInfos        explicit preview shape variants
     */
    protected record PatternInfo(BlockPlaceholder[][][] blockPlaceholders,
                                 Direction.Axis layerAxis,
                                 int[][] aisleRepetitions,
                                 List<MultiblockShapeInfo> shapeInfos) {
    }

    /**
     * Creates a multiblock project with explicit resources, definition, and UI.
     *
     * @param resources  project resource map; must include {@link PredicateResource}
     * @param definition multiblock definition to edit
     * @param ui         configurable machine UI root
     */
    public MultiblockMachineProject(Resources resources, MultiblockMachineDefinition definition, WidgetGroup ui) {
        super(resources, definition, ui);
        this.blockPlaceholders = new BlockPlaceholder[1][1][1];
        if (resources.resources.get(PredicateResource.RESOURCE_NAME) instanceof PredicateResource resource) {
            this.predicateResource = resource;
            this.blockPlaceholders[0][0][0] = BlockPlaceholder.controller(predicateResource);
            setBlockPlaceholders(blockPlaceholders);
        }
    }

    /**
     * Creates the base machine resources plus the multiblock predicate resource.
     *
     * @return ordered resource map for multiblock projects
     */
    @Override
    protected Map<String, Resource<?>> createResources() {
        var resources = super.createResources();
        // predicate
        var predicate = new PredicateResource();
        resources.put(PredicateResource.RESOURCE_NAME, predicate);
        return resources;
    }

    /**
     * Returns this project's definition as a multiblock definition.
     *
     * @return multiblock machine definition
     */
    @Override
    public MultiblockMachineDefinition getDefinition() {
        return (MultiblockMachineDefinition) super.getDefinition();
    }

    /**
     * Creates the default multiblock definition for a new project.
     *
     * @return definition with a multiblock-capable default state
     */
    protected MultiblockMachineDefinition createDefinition() {
        // use vanilla furnace model as an example
        var builder = MultiblockMachineDefinition.builder();
        builder.id(MBD2.id("new_machine"))
                .rootState(StateMachine.createMultiblockDefault(MachineState::builder, FURNACE_RENDERER));
        return builder.build();
    }

    /**
     * Changes the axis used to slice the editable placeholder grid.
     *
     * <p>The aisle repetition array is reset to {@code [1,1]} pairs for every layer on the new axis and the current
     * pattern snapshot is updated.</p>
     *
     * @param layerAxis axis used by multiblock pattern layers
     */
    public void setLayerAxis(Direction.Axis layerAxis) {
        this.layerAxis = layerAxis;
        var aisleLength = switch (layerAxis) {
            case X -> blockPlaceholders.length;
            case Y -> blockPlaceholders[0].length;
            case Z -> blockPlaceholders[0][0].length;
        };
        aisleRepetitions = new int[aisleLength][2];
        for (int[] aisleRepetition : aisleRepetitions) {
            aisleRepetition[0] = 1;
            aisleRepetition[1] = 1;
        }
        syncCurrentPattern();
    }

    /**
     * Replaces the editable placeholder grid and recalculates layer repetitions for the current axis.
     *
     * @param blockPlaceholders non-empty 3D placeholder grid
     */
    public void setBlockPlaceholders(BlockPlaceholder[][][] blockPlaceholders) {
        this.blockPlaceholders = blockPlaceholders;
        setLayerAxis(this.layerAxis);
    }

    /**
     * Returns the number of patterns after synchronizing the active editable fields.
     *
     * @return pattern count
     */
    public int getPatternCount() {
        syncCurrentPattern();
        return multiblockPatterns.size();
    }

    /**
     * Returns the selected pattern index after synchronizing the active editable fields.
     *
     * @return selected pattern index clamped to the pattern list
     */
    public int getSelectedPatternIndex() {
        syncCurrentPattern();
        return selectedPatternIndex;
    }

    /**
     * Selects a pattern by index and applies its snapshot to the editable fields.
     *
     * @param index requested pattern index; clamped to the valid range
     */
    public void selectPattern(int index) {
        syncCurrentPattern();
        if (multiblockPatterns.isEmpty()) return;
        selectedPatternIndex = Math.max(0, Math.min(index, multiblockPatterns.size() - 1));
        applyPattern(multiblockPatterns.get(selectedPatternIndex));
    }

    /**
     * Adds a new pattern and selects it.
     *
     * @param copyCurrent when {@code true}, copies the selected pattern; otherwise creates a default controller-only pattern
     */
    public void addPattern(boolean copyCurrent) {
        syncCurrentPattern();
        PatternInfo pattern = copyCurrent && !multiblockPatterns.isEmpty() ?
                copyPattern(multiblockPatterns.get(selectedPatternIndex)) :
                createDefaultPattern();
        multiblockPatterns.add(pattern);
        selectedPatternIndex = multiblockPatterns.size() - 1;
        applyPattern(pattern);
    }

    /**
     * Removes the selected pattern when more than one pattern exists.
     */
    public void removeCurrentPattern() {
        syncCurrentPattern();
        if (multiblockPatterns.size() <= 1) return;
        multiblockPatterns.remove(selectedPatternIndex);
        selectedPatternIndex = Math.min(selectedPatternIndex, multiblockPatterns.size() - 1);
        applyPattern(multiblockPatterns.get(selectedPatternIndex));
    }

    private void syncCurrentPattern() {
        if (blockPlaceholders == null || aisleRepetitions == null || multiblockShapeInfos == null) return;
        if (multiblockPatterns.isEmpty()) {
            selectedPatternIndex = 0;
            multiblockPatterns.add(new PatternInfo(blockPlaceholders, layerAxis, aisleRepetitions, multiblockShapeInfos));
            return;
        }
        selectedPatternIndex = Math.max(0, Math.min(selectedPatternIndex, multiblockPatterns.size() - 1));
        multiblockPatterns.set(selectedPatternIndex, new PatternInfo(blockPlaceholders, layerAxis, aisleRepetitions, multiblockShapeInfos));
    }

    private void applyPattern(PatternInfo pattern) {
        this.blockPlaceholders = pattern.blockPlaceholders();
        this.layerAxis = pattern.layerAxis();
        this.aisleRepetitions = pattern.aisleRepetitions();
        this.multiblockShapeInfos = pattern.shapeInfos();
    }

    private PatternInfo createDefaultPattern() {
        var placeholders = new BlockPlaceholder[1][1][1];
        placeholders[0][0][0] = BlockPlaceholder.controller(predicateResource);
        return new PatternInfo(placeholders, Direction.Axis.Y, new int[][]{{1, 1}}, new ArrayList<>());
    }

    private PatternInfo copyPattern(PatternInfo pattern) {
        return new PatternInfo(
                deserializeBlockPlaceholders(serializeBlockPlaceholders(pattern.blockPlaceholders()), predicateResource),
                pattern.layerAxis(),
                Arrays.stream(pattern.aisleRepetitions()).map(int[]::clone).toArray(int[][]::new),
                pattern.shapeInfos().stream().map(shapeInfo -> MultiblockShapeInfo.loadFromTag(shapeInfo.serializeNBT())).collect(ArrayList::new, ArrayList::add, ArrayList::addAll));
    }

    /**
     * Creates a runtime {@link BlockPattern} for normal structure matching.
     * <p>
     * This overload uses real controller matching rather than shape-preview fake controller data. Inputs must describe a
     * rectangular placeholder grid in editor x/y/z order, and {@code aisleRepetitions} must provide one min/max pair per
     * aisle along {@code layerAxis}. The method is pure with respect to project state but constructs new predicate
     * objects for the returned pattern.
     *
     * @param blockPlaceholders rectangular placeholder grid in editor x/y/z order
     * @param layerAxis         axis that determines aisle order
     * @param aisleRepetitions  min/max repetition pairs for each aisle; each bound should be at least {@code 1}
     * @param definition        multiblock definition whose controller and catalyst predicates are injected
     * @return runtime block pattern used by structure checks
     */
    public static BlockPattern createBlockPattern(BlockPlaceholder[][][] blockPlaceholders,
                                                  Direction.Axis layerAxis,
                                                  int[][] aisleRepetitions,
                                                  MultiblockMachineDefinition definition) {
        return createBlockPattern(blockPlaceholders, layerAxis, aisleRepetitions, definition, false);
    }

    /**
     * Creates a runtime {@link BlockPattern} from editor placeholders.
     *
     * <p>The method converts placeholder predicate references into traceability predicates, injects the controller
     * predicate, computes the structure-relative directions from the layer axis and controller facing, and stores the
     * base facing on the resulting pattern. If no placeholder is marked as controller, the first non-null placeholder is
     * promoted as a fallback.</p>
     *
     * @param blockPlaceholders placeholder grid in editor x/y/z order
     * @param layerAxis         axis that defines aisle order
     * @param aisleRepetitions  min/max repetition pairs for every aisle along {@code layerAxis}
     * @param definition        multiblock definition whose block and catalyst candidates are injected
     * @param shapeInfo         whether to create a fake-controller predicate for shape-preview generation
     * @return runtime block pattern
     */
    public static BlockPattern createBlockPattern(BlockPlaceholder[][][] blockPlaceholders,
                                                  Direction.Axis layerAxis,
                                                  int[][] aisleRepetitions,
                                                  MultiblockMachineDefinition definition,
                                                  boolean shapeInfo) {
        var aisleLength = switch (layerAxis) {
            case X -> blockPlaceholders.length;
            case Y -> blockPlaceholders[0].length;
            case Z -> blockPlaceholders[0][0].length;
        };
        var aisleHeight = switch (layerAxis) {
            case X -> blockPlaceholders[0].length;
            case Y -> blockPlaceholders.length;
            case Z -> blockPlaceholders.length;
        };
        var rowWidth = switch (layerAxis) {
            case X -> blockPlaceholders[0][0].length;
            case Y -> blockPlaceholders[0][0].length;
            case Z -> blockPlaceholders[0].length;
        };
        if (aisleRepetitions.length != aisleLength) {
            throw new IllegalArgumentException("Aisle repetition count does not match the " + layerAxis + " axis length");
        }
        for (int[] range : aisleRepetitions) {
            if (range == null || range.length < 2) {
                throw new IllegalArgumentException("Aisle repetition range is missing");
            }
            BlockPattern.validateAisleRepetitionRange(range[0], range[1]);
        }

        BlockPlaceholder controller = null;
        int controllerX = -1;
        int controllerY = -1;
        int controllerZ = -1;
        for (int x = 0; x < blockPlaceholders.length; x++) {
            for (int y = 0; y < blockPlaceholders[x].length; y++) {
                for (int z = 0; z < blockPlaceholders[x][y].length; z++) {
                    var placeholder = blockPlaceholders[x][y][z];
                    if (placeholder != null && placeholder.isController()) {
                        if (controller != null) {
                            throw new IllegalArgumentException("Multiblock pattern contains more than one controller placeholder");
                        }
                        controller = placeholder;
                        controllerX = x;
                        controllerY = y;
                        controllerZ = z;
                    }
                }
            }
        }
        if (controller == null) {
            controller = findControllerFallback(blockPlaceholders);
            outer:
            for (int x = 0; x < blockPlaceholders.length; x++) {
                for (int y = 0; y < blockPlaceholders[x].length; y++) {
                    for (int z = 0; z < blockPlaceholders[x][y].length; z++) {
                        if (blockPlaceholders[x][y][z] == controller) {
                            controllerX = x;
                            controllerY = y;
                            controllerZ = z;
                            break outer;
                        }
                    }
                }
            }
        }
        int controllerAisle = switch (layerAxis) {
            case X -> controllerX;
            case Y -> controllerY;
            case Z -> controllerZ;
        };
        if (aisleRepetitions[controllerAisle][0] != 1 || aisleRepetitions[controllerAisle][1] != 1) {
            throw new IllegalArgumentException("The aisle containing the controller cannot be repeated");
        }
        int minBeforeController = 0;
        int maxBeforeController = 0;
        for (int aisle = 0; aisle < controllerAisle; aisle++) {
            minBeforeController = Math.addExact(minBeforeController, aisleRepetitions[aisle][0]);
            maxBeforeController = Math.addExact(maxBeforeController, aisleRepetitions[aisle][1]);
        }
        var centerOffset = switch (layerAxis) {
            case X -> new int[]{controllerZ, controllerY, controllerX, minBeforeController, maxBeforeController};
            case Y -> new int[]{controllerZ, controllerX, controllerY, minBeforeController, maxBeforeController};
            case Z -> new int[]{controllerY, controllerX, controllerZ, minBeforeController, maxBeforeController};
        };

        var predicate = new TraceabilityPredicate[aisleLength][aisleHeight][rowWidth];
        var x = 0;
        for (BlockPlaceholder[][] xSlice : blockPlaceholders) {
            var y = 0;
            for (BlockPlaceholder[] ySlice : xSlice) {
                var z = 0;
                for (BlockPlaceholder placeholder : ySlice) {
                    var traceabilityPredicate = placeholder.getPredicates().stream()
                            .map(placeholder.getPredicateResource()::getResource)
                            .filter(Objects::nonNull)
                            .map(TraceabilityPredicate::new)
                            .reduce(TraceabilityPredicate::or)
                            .orElse(new TraceabilityPredicate());
                    if (placeholder == controller) {
                        if (shapeInfo) {
                            traceabilityPredicate = new TraceabilityPredicate(new SimplePredicate(state ->
                                    state.getBlockState().getBlock() == MBDRegistries.FAKE_MACHINE().block(), () -> new BlockInfo[]{new ControllerBlockInfo()}));
                        } else {
                            if (definition.multiblockSettings().catalyst().isEnable() && definition.multiblockSettings().catalyst().getCandidates().isEnable()) {
                                for (var block : definition.multiblockSettings().catalyst().getCandidates().getValue()) {
                                    traceabilityPredicate = new TraceabilityPredicate(new PredicateBlocks(block)).or(traceabilityPredicate);
                                }
                            }
                            traceabilityPredicate = new TraceabilityPredicate(new PredicateBlocks(definition.block())).or(traceabilityPredicate);
                        }
                        traceabilityPredicate.setController();
                    }
                    if (Direction.Axis.X == layerAxis) {
                        predicate[x][y][z] = traceabilityPredicate;
                    } else if (Direction.Axis.Y == layerAxis) {
                        predicate[y][x][z] = traceabilityPredicate;
                    } else {
                        predicate[z][x][y] = traceabilityPredicate;
                    }
                    z++;
                }
                y++;
            }
            x++;
        }
        var controllerFace = controller.getFacing().getAxis() == Direction.Axis.Y ? Direction.NORTH : controller.getFacing();
        var structureDir = new RelativeDirection[3];
        structureDir[0] = RelativeDirection.getSliceYDirection(layerAxis, controllerFace);
        structureDir[1] = RelativeDirection.getSliceXDirection(layerAxis, controllerFace);
        structureDir[2] = RelativeDirection.getAisleDirection(layerAxis, controllerFace);
        var pattern = new BlockPattern(predicate, structureDir, aisleRepetitions, centerOffset);
        pattern.mbd2$setBaseFacing(controllerFace);
        return pattern;
    }

    /**
     * Creates a new empty multiblock project.
     *
     * @return initialized multiblock project with default resources, definition, UI, and controller placeholder
     */
    @Override
    public MultiblockMachineProject newEmptyProject() {
        return new MultiblockMachineProject(new Resources(createResources()), createDefinition(), createDefaultUI());
    }

    /**
     * Returns the workspace directory for multiblock projects.
     *
     * @param editor owning editor
     * @return {@code multiblock} subdirectory under the editor workspace
     */
    @Override
    public File getProjectWorkSpace(Editor editor) {
        return new File(editor.getWorkSpace(), "multiblock");
    }

    /**
     * Saves the project using the split-pattern manifest format and reloads the runtime definition when registered.
     *
     * @param file requested project file or directory
     */
    @Override
    public void saveProject(File file) {
        saveProjectChecked(file);
    }

    /**
     * Saves the manifest and all pattern files, reporting the actual result to the editor.
     */
    public boolean saveProjectChecked(File file) {
        try {
            writeProjectFile(file, serializeNBT());
            try {
                reloadRuntimeDefinition(file);
            } catch (IOException | RuntimeException e) {
                MBD2.LOGGER.warn("Saved multiblock project {}, but runtime reload failed", file, e);
            }
            return true;
        } catch (IOException | RuntimeException e) {
            MBD2.LOGGER.error("Failed to save multiblock project {}", file, e);
            return false;
        }
    }

    private void reloadRuntimeDefinition(File file) throws IOException {
        if (!(MBDRegistries.MACHINE_DEFINITIONS.get(getDefinition().id()) instanceof MultiblockMachineDefinition definition)) {
            return;
        }
        var projectFile = existingProjectFile(file);
        var tag = NbtIo.read(projectFile);
        if (tag == null) {
            return;
        }
        synchronized (MultiblockMachineDefinition.CATALYST_CANDIDATES) {
            MultiblockMachineDefinition.CATALYST_CANDIDATES.values().forEach(candidates -> candidates.remove(definition));
            MultiblockMachineDefinition.CATALYST_CANDIDATES.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        }
        var postTask = new ArrayDeque<Runnable>();
        definition.loadProductiveTag(projectFile, tag, postTask);
        postTask.forEach(Runnable::run);
    }

    /**
     * Loads a multiblock project from disk.
     *
     * @param file flat legacy file, manifest file, or project directory
     * @return loaded project, or {@code null} when the project cannot be read
     */
    @Nullable
    @Override
    public IProject loadProject(File file) {
        try {
            var tag = readProjectFile(file);
            if (tag != null) {
                var proj = new MultiblockMachineProject();
                proj.loadingFile = existingProjectFile(file);
                proj.deserializeNBT(tag);
                proj.loadingFile = null;
                return proj;
            }
        } catch (IOException | RuntimeException e) {
            MBD2.LOGGER.error("Failed to load multiblock project {}", file, e);
        }
        return null;
    }

    /**
     * Serializes the base project plus selected multiblock pattern data.
     *
     * @return project NBT with top-level selected pattern mirror and full pattern list
     */
    public CompoundTag serializeNBT() {
        var tag = super.serializeNBT();
        syncCurrentPattern();
        if (!multiblockPatterns.isEmpty()) {
            serializePattern(tag, multiblockPatterns.get(selectedPatternIndex));
            var patternList = new ListTag();
            for (var pattern : multiblockPatterns) {
                var patternTag = new CompoundTag();
                serializePattern(patternTag, pattern);
                patternList.add(patternTag);
            }
            tag.put("patterns", patternList);
            tag.putInt("selected_pattern", selectedPatternIndex);
        }
        return tag;
    }

    private void serializePattern(CompoundTag tag, PatternInfo pattern) {
        tag.put("placeholders", serializeBlockPlaceholders(pattern.blockPlaceholders()));
        tag.putString("layer_axis", pattern.layerAxis().name());
        tag.putIntArray("aisle_repetitions", Arrays.stream(pattern.aisleRepetitions()).flatMapToInt(Arrays::stream).toArray());
        var shapeInfoList = new ListTag();
        for (var shapeInfo : pattern.shapeInfos()) {
            shapeInfoList.add(shapeInfo.serializeNBT());
        }
        tag.put("shape_infos", shapeInfoList);
    }

    /**
     * Writes a multiblock project, splitting pattern payloads into adjacent JSON files.
     *
     * @param file       requested output file or directory
     * @param projectTag fully expanded project tag
     * @throws IOException when the manifest or pattern files cannot be written
     */
    public static void writeProjectFile(File file, CompoundTag projectTag) throws IOException {
        PatternFileStore.writeProjectFile(file, projectTag);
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
        return PatternFileStore.readProjectFile(file);
    }

    /**
     * Resolves the existing project file for a requested path.
     *
     * @param file flat file, manifest file, or project directory
     * @return manifest file when present, otherwise {@code file}
     */
    public static File existingProjectFile(File file) {
        return PatternFileStore.existingProjectFile(file);
    }

    /**
     * Resolves the manifest path used by the split-pattern project format.
     *
     * @param file flat file, manifest file, or project directory
     * @return manifest path named after its containing directory
     */
    public static File projectManifestFile(File file) {
        return PatternFileStore.projectManifestFile(file);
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
        return PatternFileStore.appendPattern(projectTag, newPattern, existingFile, projectFile);
    }

    /**
     * Expands pattern JSON references in a project tag loaded from the filesystem.
     *
     * @param projectFile manifest or flat project file used as the pattern-reference base path
     * @param projectTag  mutable project tag to expand
     * @throws IOException when a referenced pattern file cannot be read
     */
    public static void expandPatternReferences(File projectFile, CompoundTag projectTag) throws IOException {
        PatternFileStore.expandPatternReferences(projectFile, projectTag);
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
        PatternFileStore.expandPatternReferences(source, projectFile, projectTag);
    }

    /**
     * Serializes the placeholder grid using indexed holders and predicate references.
     *
     * <p>Repeated placeholder instances and predicate references are stored once and addressed by integer indices in
     * the pattern grid, keeping large multiblock patterns compact.</p>
     *
     * @param blockPlaceholders non-empty 3D placeholder grid
     * @return placeholder compound containing dimensions, holder table, predicate table, and pattern indices
     */
    public static CompoundTag serializeBlockPlaceholders(BlockPlaceholder[][][] blockPlaceholders) {
        return PlaceholderCodec.serializeBlockPlaceholders(blockPlaceholders);
    }

    private static BlockPlaceholder findControllerFallback(BlockPlaceholder[][][] blockPlaceholders) {
        for (BlockPlaceholder[][] xSlice : blockPlaceholders) {
            for (BlockPlaceholder[] ySlice : xSlice) {
                for (BlockPlaceholder placeholder : ySlice) {
                    if (placeholder != null) {
                        return placeholder.setController(true);
                    }
                }
            }
        }
        throw new IllegalArgumentException("Multiblock pattern has no controller placeholder");
    }

    /**
     * Deserializes base project state and all multiblock pattern snapshots.
     *
     * <p>When {@link #loadingFile} is set, pattern references are expanded before the base project reads resources and
     * definitions. The selected pattern is clamped and applied to the mutable editor fields.</p>
     *
     * @param tag project NBT
     */
    @Override
    public void deserializeNBT(CompoundTag tag) {
        if (tag == null) {
            throw new IllegalArgumentException("Multiblock project data is missing");
        }
        if (loadingFile != null) {
            try {
                expandPatternReferences(loadingFile, tag);
            } catch (IOException e) {
                throw new IllegalArgumentException("Failed to load multiblock pattern JSON for " + loadingFile, e);
            }
        }
        super.deserializeNBT(tag);
        if (!(resources.resources.get(PredicateResource.RESOURCE_NAME) instanceof PredicateResource resource)) {
            throw new IllegalArgumentException("Multiblock project is missing its predicate resource");
        }
        this.predicateResource = resource;
        this.multiblockPatterns.clear();
        if (tag.contains("patterns")) {
            if (!(tag.get("patterns") instanceof ListTag patterns)) {
                throw new IllegalArgumentException("Multiblock project patterns must be a list");
            }
            for (int i = 0; i < patterns.size(); i++) {
                if (!(patterns.get(i) instanceof CompoundTag pattern)) {
                    throw new IllegalArgumentException("Multiblock pattern " + i + " is not a compound");
                }
                this.multiblockPatterns.add(deserializePattern(pattern));
            }
        }
        if (this.multiblockPatterns.isEmpty()) {
            if (!tag.contains("placeholders", Tag.TAG_COMPOUND)) {
                throw new IllegalArgumentException("Multiblock project contains no pattern data");
            }
            this.multiblockPatterns.add(deserializePattern(tag));
        }
        if (tag.contains("selected_pattern") && !(tag.get("selected_pattern") instanceof NumericTag)) {
            throw new IllegalArgumentException("Multiblock selected pattern index is not numeric");
        }
        this.selectedPatternIndex = Math.max(0, Math.min(tag.getInt("selected_pattern"), this.multiblockPatterns.size() - 1));
        applyPattern(this.multiblockPatterns.get(selectedPatternIndex));
    }

    private PatternInfo deserializePattern(CompoundTag tag) {
        if (PatternFileStore.isPatternReference(tag)) {
            throw new IllegalArgumentException("Unresolved multiblock pattern reference: " + tag.getString(PatternFileStore.PATTERN_FILE_KEY));
        }
        if (!tag.contains("placeholders", Tag.TAG_COMPOUND)) {
            throw new IllegalArgumentException("Multiblock pattern is missing its placeholders compound");
        }
        var placeHoldersTag = tag.getCompound("placeholders");
        var x = PlaceholderCodec.requireDimension(placeHoldersTag, "x", "placeholder");
        var y = PlaceholderCodec.requireDimension(placeHoldersTag, "y", "placeholder");
        var z = PlaceholderCodec.requireDimension(placeHoldersTag, "z", "placeholder");
        var blockPlaceholders = deserializeBlockPlaceholders(placeHoldersTag, predicateResource);
        var layerAxisName = tag.getString("layer_axis");
        Direction.Axis layerAxis;
        if (tag.contains("layer_axis") && !(tag.get("layer_axis") instanceof StringTag)) {
            throw new IllegalArgumentException("Multiblock layer axis must be a string");
        }
        if (layerAxisName.isBlank()) {
            layerAxis = Direction.Axis.Y;
        } else {
            try {
                layerAxis = Direction.Axis.valueOf(layerAxisName.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Invalid multiblock layer axis: " + layerAxisName, e);
            }
        }
        var aisleLength = switch (layerAxis) {
            case X -> x;
            case Y -> y;
            case Z -> z;
        };
        var repetitions = PlaceholderCodec.requireIntArray(tag, "aisle_repetitions", "aisle repetitions");
        if (repetitions.length != aisleLength * 2) {
            throw new IllegalArgumentException("Aisle repetition count does not match the " + layerAxis + " axis length");
        }
        var aisleRepetitions = new int[aisleLength][2];
        for (int i = 0; i < aisleLength; i++) {
            var min = repetitions[i * 2];
            var max = repetitions[i * 2 + 1];
            if (min < 1 || max < min || max > MAX_PATTERN_REPETITION) {
                throw new IllegalArgumentException("Invalid aisle repetition range at index " + i);
            }
            aisleRepetitions[i][0] = min;
            aisleRepetitions[i][1] = max;
        }
        var shapeInfos = new ArrayList<MultiblockShapeInfo>();
        if (tag.contains("shape_infos")) {
            if (!(tag.get("shape_infos") instanceof ListTag shapeInfoTags)) {
                throw new IllegalArgumentException("Multiblock shape_infos must be a list");
            }
            for (int i = 0; i < shapeInfoTags.size(); i++) {
                if (!(shapeInfoTags.get(i) instanceof CompoundTag shapeInfoTag)) {
                    throw new IllegalArgumentException("Multiblock shape info " + i + " is not a compound");
                }
                PlaceholderCodec.validateShapeInfo(shapeInfoTag, "shape_infos[" + i + "]");
                shapeInfos.add(MultiblockShapeInfo.loadFromTag(shapeInfoTag));
            }
        }
        return new PatternInfo(blockPlaceholders, layerAxis, aisleRepetitions, shapeInfos);
    }

    /**
     * Copies the legacy top-level pattern fields into a standalone pattern tag.
     *
     * @param projectTag project tag containing top-level pattern fields
     * @return new pattern tag
     */
    public static CompoundTag copyTopLevelPattern(CompoundTag projectTag) {
        return PatternFileStore.copyTopLevelPattern(projectTag);
    }

    /**
     * Mirrors a selected pattern into legacy top-level project fields.
     *
     * @param projectTag project tag to mutate
     * @param pattern    pattern tag whose fields should be mirrored
     */
    public static void mirrorPatternToTopLevel(CompoundTag projectTag, CompoundTag pattern) {
        PatternFileStore.mirrorPatternToTopLevel(projectTag, pattern);
    }

    /**
     * Deserializes a placeholder grid from the indexed placeholder format.
     *
     * @param placeHoldersTag   serialized placeholder compound
     * @param predicateResource predicate resource used to resolve placeholder references
     * @return reconstructed 3D placeholder grid
     */
    public static BlockPlaceholder[][][] deserializeBlockPlaceholders(CompoundTag placeHoldersTag, PredicateResource predicateResource) {
        return PlaceholderCodec.deserializeBlockPlaceholders(placeHoldersTag, predicateResource);
    }

    /**
     * Reads an integer array from a compound in either modern int-array or legacy numeric-list form.
     *
     * @param tag compound containing the value
     * @param key value key
     * @return decoded integers, or an empty array when absent or incompatible
     */
    public static int[] getIntArrayCompat(CompoundTag tag, String key) {
        return PlaceholderCodec.getIntArrayCompat(tag, key);
    }

    /**
     * Decodes an integer array from an NBT tag.
     *
     * @param tag int-array or numeric-list tag
     * @return decoded integers, or an empty array for unsupported tag types
     */
    public static int[] getIntArrayCompat(Tag tag) {
        return PlaceholderCodec.getIntArrayCompat(tag);
    }

    /**
     * Reads a boolean from either a normal boolean tag or a legacy numeric tag.
     *
     * @param tag compound containing the value
     * @param key value key
     * @return decoded boolean, defaulting to {@code false} when absent
     */
    public static boolean getBooleanCompat(CompoundTag tag, String key) {
        return PlaceholderCodec.getBooleanCompat(tag, key);
    }

    /**
     * Adds multiblock-specific editor tabs after the base machine tabs are loaded.
     *
     * @param editor editor receiving the multiblock area and pattern panels
     */
    @Override
    public void onLoad(Editor editor) {
        if (editor instanceof MachineEditor machineEditor) {
            super.onLoad(editor);
            var tabContainer = machineEditor.getTabPages();
            var multiblockPatternPanel = createMultiblockPatternPanel(machineEditor);
            var multiblockAreaPanel = createMultiblockAreaPanel(multiblockPatternPanel);
            tabContainer.addTab("editor.machine.multiblock_area", multiblockAreaPanel, multiblockAreaPanel::onPanelSelected, multiblockAreaPanel::onPanelDeselected);
            tabContainer.addTab("editor.machine.multiblock_pattern", multiblockPatternPanel, multiblockPatternPanel::onPanelSelected, multiblockPatternPanel::onPanelDeselected);
        }
    }

    /**
     * Creates the multiblock pattern editor panel.
     *
     * @param editor owning machine editor
     * @return pattern panel bound to this project
     */
    public MultiblockPatternPanel createMultiblockPatternPanel(MachineEditor editor) {
        return new MultiblockPatternPanel(editor, this);
    }

    /**
     * Creates the multiblock area panel paired with a pattern panel.
     *
     * @param multiblockPatternPanel pattern panel to coordinate with
     * @return multiblock area panel bound to this project
     */
    public MultiblockAreaPanel createMultiblockAreaPanel(MultiblockPatternPanel multiblockPatternPanel) {
        return new MultiblockAreaPanel(this, multiblockPatternPanel);
    }

}
