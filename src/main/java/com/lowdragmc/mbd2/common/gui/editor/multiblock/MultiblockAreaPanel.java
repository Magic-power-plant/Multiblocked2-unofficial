package com.lowdragmc.mbd2.common.gui.editor.multiblock;

import com.lowdragmc.lowdraglib.client.utils.RenderBufferUtils;
import com.lowdragmc.lowdraglib.gui.editor.ColorPattern;
import com.lowdragmc.lowdraglib.gui.editor.annotation.ConfigSelector;
import com.lowdragmc.lowdraglib.gui.editor.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib.gui.editor.annotation.Configurable;
import com.lowdragmc.lowdraglib.gui.editor.annotation.NumberRange;
import com.lowdragmc.lowdraglib.gui.editor.configurator.ConfiguratorGroup;
import com.lowdragmc.lowdraglib.gui.editor.configurator.IConfigurable;
import com.lowdragmc.lowdraglib.gui.editor.configurator.WrapperConfigurator;
import com.lowdragmc.lowdraglib.gui.editor.ui.ConfigPanel;
import com.lowdragmc.lowdraglib.gui.editor.ui.Editor;
import com.lowdragmc.lowdraglib.gui.editor.ui.MenuPanel;
import com.lowdragmc.lowdraglib.gui.editor.ui.sceneeditor.SceneEditorWidget;
import com.lowdragmc.lowdraglib.gui.texture.GuiTextureGroup;
import com.lowdragmc.lowdraglib.gui.texture.TextTexture;
import com.lowdragmc.lowdraglib.gui.widget.*;
import com.lowdragmc.lowdraglib.utils.BlockInfo;
import com.lowdragmc.lowdraglib.utils.ColorUtils;
import com.lowdragmc.lowdraglib.utils.Position;
import com.lowdragmc.lowdraglib.utils.Size;
import com.lowdragmc.mbd2.api.pattern.MultiblockShapeInfo;
import com.lowdragmc.mbd2.api.pattern.predicates.PredicateBlocks;
import com.lowdragmc.mbd2.api.pattern.predicates.PredicateFluids;
import com.lowdragmc.mbd2.api.pattern.predicates.PredicateStates;
import com.lowdragmc.mbd2.common.gui.editor.MachineEditor;
import com.lowdragmc.mbd2.common.gui.editor.MultiblockMachineProject;
import com.lowdragmc.mbd2.common.gui.editor.PatternLimits;
import com.lowdragmc.mbd2.utils.ControllerBlockInfo;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.datafixers.util.Either;
import lombok.Getter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraftforge.registries.ForgeRegistries;
import org.joml.Vector3i;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Optional;

/**
 * Editor panel that samples a real-world cuboid and converts it into multiblock data.
 *
 * <p>The panel renders nearby client-world blocks in a {@link SceneEditorWidget}, lets the
 * user choose opposite corners with shift-click, and then writes either pattern
 * placeholders or explicit {@link MultiblockShapeInfo} previews into the current
 * {@link MultiblockMachineProject}. It also creates missing built-in predicate resources
 * for sampled block states and fluids.</p>
 *
 * <p>This class is client-only editor UI. It reads {@link Minecraft#getInstance()} state,
 * mutates OpenGL/RenderSystem state while drawing overlays, and should only be used from
 * the render thread.</p>
 */
public class MultiblockAreaPanel extends WidgetGroup {
    @Getter
    protected final MultiblockMachineProject project;
    @Getter
    protected final SceneEditorWidget scene;
    @Getter
    protected final MultiblockPatternPanel patternPanel;
    protected final WidgetGroup buttonGroup;

    // runtime
    private final Runtime runtime = new Runtime();

    /**
     * Configurable scratch state for the capture session shown in the editor config panel.
     *
     * <p>Values here are not persisted directly. Generate actions consume them and write the
     * resulting pattern or shape data to {@link #project}.</p>
     */
    public class Runtime implements IConfigurable {
        @Configurable(name = "editor.machine.multiblock.area_panel.sceneRadius", tips = "editor.machine.multiblock.area_panel.sceneRadius.tips")
        @NumberRange(range = {1, 100})
        private int sceneRadius = 5;

        @Configurable(name = "editor.machine.multiblock.area_panel.area", tips = "editor.machine.multiblock.area_panel.area.tips", subConfigurable = true, canCollapse = false, collapse = false)
        private final Area area = new Area();

        /**
         * Selected cuboid bounds in world coordinates.
         *
         * <p>{@code from} and {@code to} may be supplied in either order. Generation methods
         * normalize them to inclusive min/max bounds before reading the world.</p>
         */
        public class Area implements IConfigurable {
            @Configurable(name = "editor.machine.multiblock.area_panel.from", tips = "editor.machine.multiblock.area_panel.from.tips")
            @NumberRange(range = {Integer.MIN_VALUE, Integer.MAX_VALUE}, wheel = 1)
            private BlockPos from = Minecraft.getInstance().player.getOnPos();

            @Configurable(name = "editor.machine.multiblock.area_panel.to", tips = "editor.machine.multiblock.area_panel.to.tips")
            @NumberRange(range = {Integer.MIN_VALUE, Integer.MAX_VALUE}, wheel = 1)
            private BlockPos to = Minecraft.getInstance().player.getOnPos();

            @Override
            public void buildConfigurator(ConfiguratorGroup father) {
                IConfigurable.super.buildConfigurator(father);
                father.addConfigurators(new WrapperConfigurator("", new WidgetGroup(0, 0, 150, 5)
                        .addWidget(new ImageWidget(0, -10, 150, 10,
                                new TextTexture("editor.machine.multiblock.area_panel.area.tips")))));
            }
        }

        @Configurable(name = "editor.machine.multiblock.area_panel.controllerOffset", tips = "editor.machine.multiblock.area_panel.controllerOffset.tips")
        @NumberRange(range = {0, Integer.MAX_VALUE}, wheel = 1)
        private Vector3i controllerOffset = new Vector3i(0, 0, 0);
        @Configurable(name = "editor.machine.multiblock.area_panel.controllerFace", tips = "editor.machine.multiblock.area_panel.controllerFace.tips")
        @ConfigSelector(candidate = {"north", "south", "west", "east"})
        private Direction controllerFace = Direction.NORTH;

        private boolean isFromClicked = false;

        /**
         * Updates how many blocks around the player are shown in the sampling scene.
         * <p>
         * The editor annotation constrains UI input to {@code 1..100}. Side effect: reloads the client-side scene core
         * immediately. Call from the editor/render thread because it reads Minecraft client world state.
         *
         * @param radius inclusive radius in blocks around the player
         */
        @ConfigSetter(field = "sceneRadius")
        public void setSceneRadius(int radius) {
            this.sceneRadius = radius;
            reloadScene();
        }

        /**
         * Updates the controller position within the currently selected cuboid.
         * <p>
         * The offset is clamped to the normalized inclusive bounds derived from {@link Area#from} and {@link Area#to}.
         * Negative coordinates become {@code 0}; values past the selected size clamp to the far edge. The supplied vector
         * is copied rather than retained.
         *
         * @param offset desired controller offset from the selected cuboid minimum corner
         */
        @ConfigSetter(field = "controllerOffset")
        public void setControllerOffset(Vector3i offset) {
            var minX = Math.min(runtime.area.from.getX(), runtime.area.to.getX());
            var minY = Math.min(runtime.area.from.getY(), runtime.area.to.getY());
            var minZ = Math.min(runtime.area.from.getZ(), runtime.area.to.getZ());
            var maxX = Math.max(runtime.area.from.getX(), runtime.area.to.getX());
            var maxY = Math.max(runtime.area.from.getY(), runtime.area.to.getY());
            var maxZ = Math.max(runtime.area.from.getZ(), runtime.area.to.getZ());
            this.controllerOffset = new Vector3i(
                    Mth.clamp(offset.x, 0, maxX - minX),
                    Mth.clamp(offset.y, 0, maxY - minY),
                    Mth.clamp(offset.z, 0, maxZ - minZ)
            );
        }

        /**
         * Updates one corner of the sampled cuboid.
         * <p>
         * Side effect: reclamps the controller offset to the new inclusive bounds. The two corners may be supplied in
         * either order; generation normalizes them before reading blocks.
         *
         * @param from first selected world position
         */
        @ConfigSetter(field = "from")
        public void setFrom(BlockPos from) {
            this.area.from = from;
            setControllerOffset(controllerOffset);
        }

        /**
         * Updates the opposite corner of the sampled cuboid.
         * <p>
         * Side effect: reclamps the controller offset to the new inclusive bounds. The two corners may be supplied in
         * either order; generation normalizes them before reading blocks.
         *
         * @param to second selected world position
         */
        @ConfigSetter(field = "to")
        public void setTo(BlockPos to) {
            this.area.to = to;
            setControllerOffset(controllerOffset);
        }

        @Override
        public void buildConfigurator(ConfiguratorGroup father) {
            IConfigurable.super.buildConfigurator(father);
            var buttonGroup = new WidgetGroup(0, 0, 100, 10);
            buttonGroup.addWidget(new ButtonWidget(0, 0, 100, 10,
                    new GuiTextureGroup(
                            ColorPattern.T_GRAY.rectTexture().setRadius(5),
                            new TextTexture("editor.machine.multiblock.area_panel.generatePattern.button.0")),
                    cd -> generatePattern())
                    .setHoverTooltips(Component.translatable("mbd2.multiblock_area.generate_pattern.tooltip"))
                    .setHoverTexture(
                            ColorPattern.WHITE.borderTexture(1).setRadius(5),
                            new TextTexture("editor.machine.multiblock.area_panel.generatePattern.button.0")));
            var wrapper = new WrapperConfigurator("editor.machine.multiblock.area_panel.generatePattern", buttonGroup);
            wrapper.setTips("editor.machine.multiblock.area_panel.generatePattern.tips");
            father.addConfigurators(wrapper);
        }

    }

    /**
     * Creates the area capture panel for the multiblock editor.
     * <p>
     * Side effects: creates a client scene from the current client level, installs an after-world render callback, enables
     * scene cache buffers, loads nearby blocks, and prepares toolbar buttons. Must be constructed on the client editor
     * thread with a loaded level and player.
     *
     * @param project      project that receives generated pattern and shape data
     * @param patternPanel pattern panel to refresh after generated data is applied
     */
    public MultiblockAreaPanel(MultiblockMachineProject project, MultiblockPatternPanel patternPanel) {
        super(0, MenuPanel.HEIGHT + 16, Editor.INSTANCE.getSize().getWidth() - ConfigPanel.WIDTH, Editor.INSTANCE.getSize().height - MenuPanel.HEIGHT - 16);
        this.project = project;
        this.patternPanel = patternPanel;
        addWidget(scene = new SceneEditorWidget(0, 0, this.getSize().width, this.getSize().height, null));
        addWidget(buttonGroup = new WidgetGroup(0, 0, this.getSize().width, this.getSize().height));
        scene.disableTransformGizmo();
        scene.setRenderFacing(false);
        scene.setRenderSelect(false);
        scene.createScene(Minecraft.getInstance().level);
        scene.setAfterWorldRender(this::renderAfterWorld);
        scene.useCacheBuffer();
        reloadScene();
        prepareButtonGroup();
        buttonGroup.setSize(new Size(Math.max(0, buttonGroup.widgets.size() * 25 - 5), 20));
        buttonGroup.setSelfPosition(new Position(this.getSize().width - buttonGroup.getSize().width - 25, 25));
    }

    /**
     * Reloads the live-world preview around the player.
     *
     * <p>The radius is read from {@link Runtime#sceneRadius}. Only loaded blocks are added
     * to the rendered core, so this method does not request chunk loads.</p>
     */
    public void reloadScene() {
        var pos = Minecraft.getInstance().player.getOnPos();
        var level = Minecraft.getInstance().level;
        var blocks = new HashSet<BlockPos>();
        var radius = runtime.sceneRadius;
        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    var blockPos = pos.offset(x, y, z).immutable();
                    if (level.isLoaded(blockPos)) {
                        blocks.add(pos.offset(x, y, z).immutable());
                    }
                }
            }
        }
        scene.setRenderedCore(blocks);
    }

    /**
     * Captures the selected cuboid as a concrete preview shape.
     *
     * <p>The method reads block states from the client level, replaces the configured
     * controller position with {@link ControllerBlockInfo}, and appends the result to
     * {@link MultiblockMachineProject#getMultiblockShapeInfos()}. It does not update the
     * pattern grid.</p>
     */
    public void generateShapeInfo() {
        if (!validateSelection()) return;
        var minX = Math.min(runtime.area.from.getX(), runtime.area.to.getX());
        var minY = Math.min(runtime.area.from.getY(), runtime.area.to.getY());
        var minZ = Math.min(runtime.area.from.getZ(), runtime.area.to.getZ());
        var maxX = Math.max(runtime.area.from.getX(), runtime.area.to.getX());
        var maxY = Math.max(runtime.area.from.getY(), runtime.area.to.getY());
        var maxZ = Math.max(runtime.area.from.getZ(), runtime.area.to.getZ());
        var controllerPos = new BlockPos(
                runtime.controllerOffset.x + minX,
                runtime.controllerOffset.y + minY,
                runtime.controllerOffset.z + minZ);
        var controllerFace = runtime.controllerFace;
        var blockInfos = new BlockInfo[maxX - minX + 1][maxY - minY + 1][maxZ - minZ + 1];
        var level = Minecraft.getInstance().level;
        assert level != null;
        for (int x = 0; x < blockInfos.length; x++) {
            for (int y = 0; y < blockInfos[x].length; y++) {
                for (int z = 0; z < blockInfos[x][y].length; z++) {
                    var pos = new BlockPos(minX + x, minY + y, minZ + z);
                    var blockInfo = BlockInfo.fromBlockState(level.getBlockState(pos));
                    if (pos.equals(controllerPos)) {
                        blockInfo = new ControllerBlockInfo(controllerFace);
                    }
                    blockInfos[x][y][z] = blockInfo;
                }
            }
        }
        project.getMultiblockShapeInfos().add(new MultiblockShapeInfo(blockInfos));
    }

    /**
     * Generates editable multiblock pattern placeholders from the selected world area.
     *
     * <p>Non-air blocks become built-in block, fluid, or exact-state predicates in the
     * project predicate resource table. Air maps to the existing {@code any} predicate.
     * The configured controller offset becomes a controller placeholder with the selected
     * facing. After generation this replaces the project's current block placeholder grid
     * and notifies the pattern panel.</p>
     */
    public void generatePattern() {
        if (!validateSelection()) return;
        var minX = Math.min(runtime.area.from.getX(), runtime.area.to.getX());
        var minY = Math.min(runtime.area.from.getY(), runtime.area.to.getY());
        var minZ = Math.min(runtime.area.from.getZ(), runtime.area.to.getZ());
        var maxX = Math.max(runtime.area.from.getX(), runtime.area.to.getX());
        var maxY = Math.max(runtime.area.from.getY(), runtime.area.to.getY());
        var maxZ = Math.max(runtime.area.from.getZ(), runtime.area.to.getZ());
        var controllerPos = new BlockPos(
                runtime.controllerOffset.x + minX,
                runtime.controllerOffset.y + minY,
                runtime.controllerOffset.z + minZ);
        var controllerFace = runtime.controllerFace;

        var blockPlaceholders = new BlockPlaceholder[maxX - minX + 1][maxY - minY + 1][maxZ - minZ + 1];
        var addNewResource = false;
        var level = Minecraft.getInstance().level;
        for (int x = 0; x < blockPlaceholders.length; x++) {
            for (int y = 0; y < blockPlaceholders[x].length; y++) {
                for (int z = 0; z < blockPlaceholders[x][y].length; z++) {
                    var blockPos = new BlockPos(minX + x, minY + y, minZ + z);
                    var predicateResource = project.getPredicateResource();
                    BlockPlaceholder holder;
                    if (blockPos.equals(controllerPos)) {
                        holder = BlockPlaceholder.controller(predicateResource).setFacing(controllerFace);
                    } else {
                        BlockState state = level.getBlockState(blockPos);
                        var block = state.getBlock();
                        String id;
                        if (block instanceof LiquidBlock liquidBlock) {
                            var fluid = liquidBlock.getFluid().getSource();
                            id = Optional.ofNullable(ForgeRegistries.FLUIDS.getKey(fluid)).map(ResourceLocation::toString).orElse("any");
                            if (!predicateResource.hasBuiltinResource(id)) {
                                predicateResource.addBuiltinResource(id, new PredicateFluids(fluid));
                                addNewResource = true;
                            }
                        } else if (block == Blocks.AIR) {
                            id = "any";
                        } else {
                            boolean isDefault = state.equals(block.defaultBlockState());
                            id = isDefault
                                    ? Optional.ofNullable(ForgeRegistries.BLOCKS.getKey(block)).map(ResourceLocation::toString).orElse("any")
                                    : toStateKey(state);
                            if (!predicateResource.hasBuiltinResource(id)) {
                                predicateResource.addBuiltinResource(id, isDefault ? new PredicateBlocks(block) : new PredicateStates(state));
                                addNewResource = true;
                            }
                        }

                        holder = BlockPlaceholder.create(predicateResource, Either.left(id));
                    }
                    blockPlaceholders[x][y][z] = holder;
                }
            }
        }
        if (addNewResource) {
            Editor.INSTANCE.getResourcePanel().rebuildResource(project.getPredicateResource().name());
        }
        project.setBlockPlaceholders(blockPlaceholders);
        patternPanel.onBlockPlaceholdersChanged();
        DialogWidget.showNotification(Editor.INSTANCE, "editor.machine.multiblock.area_panel.generatePattern.button.0.title",
                "editor.machine.multiblock.area_panel.generatePattern.button.0.info");
    }

    private boolean validateSelection() {
        if (PatternLimits.fitsSelection(runtime.area.from, runtime.area.to)) return true;
        DialogWidget.showNotification(Editor.INSTANCE, "editor.machine.multiblock.area_panel.generatePattern.button.0.title",
                "mbd2.multiblock_area.selection_too_large");
        return false;
    }

    private static String toStateKey(BlockState state) {
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        if (id == null) return "any";
        var values = state.getValues();
        if (values.isEmpty()) return id.toString();
        var props = new ArrayList<Property<?>>(values.keySet());
        props.sort(Comparator.comparing(Property::getName));
        StringBuilder sb = new StringBuilder(64);
        sb.append(id).append('[');
        for (int i = 0; i < props.size(); i++) {
            Property<?> p = props.get(i);
            sb.append(p.getName()).append('=').append(getValueName(state, p));
            if (i + 1 < props.size()) sb.append(',');
        }
        sb.append(']');
        return "state:" + sb;
    }

    private static <T extends Comparable<T>> String getValueName(BlockState state, Property<T> property) {
        property = java.util.Objects.requireNonNull(property);
        T v = state.getValue(property);
        return property.getName(java.util.Objects.requireNonNull(v));
    }

    /**
     * Adds extra toolbar controls for subclasses.
     *
     * <p>The base panel has no controls outside the config-panel generate action.</p>
     */
    protected void prepareButtonGroup() {
    }

    /**
     * Opens the runtime capture settings when the panel is selected.
     */
    public void onPanelSelected() {
        Editor.INSTANCE.getConfigPanel().openConfigurator(MachineEditor.BASIC, runtime);
    }

    /**
     * Clears capture settings when the panel is deselected.
     */
    public void onPanelDeselected() {
        Editor.INSTANCE.getConfigPanel().clearAllConfigurators();
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (isMouseOverElement(mouseX, mouseY)) {
            // select area by click
            var hoverPosFace = scene.getHoverPosFace();
            var clickPosFace = scene.getClickPosFace();
            if (isShiftDown() && hoverPosFace != null && hoverPosFace.equals(clickPosFace)) {
                var pos = hoverPosFace.pos;
                if (runtime.isFromClicked) {
                    runtime.setFrom(pos);
                } else {
                    runtime.setTo(pos);
                }
                runtime.isFromClicked = !runtime.isFromClicked;
            }
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    /**
     * Draws the selected cuboid, endpoints, and controller facing after world rendering.
     *
     * <p>This method changes blend, depth, cull, shader, and line-width state for the
     * preview overlay. It is registered as the scene post-world render callback and is
     * expected to run only on the client render thread.</p>
     */
    private void renderAfterWorld(SceneWidget sceneWidget) {
        PoseStack poseStack = new PoseStack();

        RenderSystem.enableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);

        var tessellator = Tesselator.getInstance();
        var buffer = tessellator.getBuilder();
        RenderSystem.disableCull();

        var minX = Math.min(runtime.area.from.getX(), runtime.area.to.getX());
        var minY = Math.min(runtime.area.from.getY(), runtime.area.to.getY());
        var minZ = Math.min(runtime.area.from.getZ(), runtime.area.to.getZ());
        var maxX = Math.max(runtime.area.from.getX(), runtime.area.to.getX()) + 1;
        var maxY = Math.max(runtime.area.from.getY(), runtime.area.to.getY()) + 1;
        var maxZ = Math.max(runtime.area.from.getZ(), runtime.area.to.getZ()) + 1;

        // draw corner blocks
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);

        var fromColor = 0x8f00ff00;
        var toColor = 0x8fff0000;
        RenderBufferUtils.drawCubeFace(poseStack, buffer,
                minX, minY, minZ,
                minX + 1, minY + 1, minZ + 1,
                ColorUtils.red(fromColor), ColorUtils.green(fromColor), ColorUtils.blue(fromColor), 0.2f,
                false);
        RenderBufferUtils.drawCubeFace(poseStack, buffer,
                maxX - 1, maxY - 1, maxZ - 1,
                maxX, maxY, maxZ,
                ColorUtils.red(toColor), ColorUtils.green(toColor), ColorUtils.blue(toColor), 0.2f,
                false);
        // draw controller front face
        var color = 0x2f0000ff;
        var r = ColorUtils.red(color);
        var g = ColorUtils.green(color);
        var b = ColorUtils.blue(color);
        var a = ColorUtils.alpha(color);
        var controllerPos = new BlockPos(
                runtime.controllerOffset.x + minX,
                runtime.controllerOffset.y + minY,
                runtime.controllerOffset.z + minZ);
        switch (runtime.controllerFace) {
            case UP -> RenderBufferUtils.drawCubeFace(poseStack, buffer,
                    controllerPos.getX(), controllerPos.getY() + 1, controllerPos.getZ(),
                    controllerPos.getX() + 1, controllerPos.getY() + 1, controllerPos.getZ() + 1, r, g, b, a, false);
            case DOWN -> RenderBufferUtils.drawCubeFace(poseStack, buffer,
                    controllerPos.getX(), controllerPos.getY(), controllerPos.getZ(),
                    controllerPos.getX() + 1, controllerPos.getY(), controllerPos.getZ() + 1
                    , r, g, b, a, false);
            case NORTH -> RenderBufferUtils.drawCubeFace(poseStack, buffer,
                    controllerPos.getX(), controllerPos.getY(), controllerPos.getZ(),
                    controllerPos.getX() + 1, controllerPos.getY() + 1, controllerPos.getZ()
                    , r, g, b, a, false);
            case SOUTH -> RenderBufferUtils.drawCubeFace(poseStack, buffer,
                    controllerPos.getX(), controllerPos.getY(), controllerPos.getZ() + 1,
                    controllerPos.getX() + 1, controllerPos.getY() + 1, controllerPos.getZ() + 1
                    , r, g, b, a, false);
            case WEST -> RenderBufferUtils.drawCubeFace(poseStack, buffer,
                    controllerPos.getX(), controllerPos.getY(), controllerPos.getZ(),
                    controllerPos.getX(), controllerPos.getY() + 1, controllerPos.getZ() + 1
                    , r, g, b, a, false);
            case EAST -> RenderBufferUtils.drawCubeFace(poseStack, buffer,
                    controllerPos.getX() + 1, controllerPos.getY(), controllerPos.getZ(),
                    controllerPos.getX() + 1, controllerPos.getY() + 1, controllerPos.getZ() + 1
                    , r, g, b, a, false);
        }
        tessellator.end();

        // draw the size box
        RenderSystem.setShader(GameRenderer::getRendertypeLinesShader);
        buffer.begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL);
        RenderSystem.lineWidth(10);

        color = 0xffffffff;
        RenderBufferUtils.drawCubeFrame(poseStack, buffer,
                minX, minY, minZ,
                maxX, maxY, maxZ,
                ColorUtils.red(color), ColorUtils.green(color), ColorUtils.blue(color), ColorUtils.alpha(color));

        // draw controller box
        color = 0xff00aaaa;
        RenderBufferUtils.drawCubeFrame(poseStack, buffer,
                controllerPos.getX(), controllerPos.getY(), controllerPos.getZ(),
                controllerPos.getX() + 1, controllerPos.getY() + 1, controllerPos.getZ() + 1,
                ColorUtils.red(color), ColorUtils.green(color), ColorUtils.blue(color), ColorUtils.alpha(color));

        tessellator.end();

        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
    }
}
