package com.lowdragmc.mbd2.common.gui.editor.multiblock.widget;

import com.lowdragmc.lowdraglib.gui.editor.ColorPattern;
import com.lowdragmc.lowdraglib.gui.editor.Icons;
import com.lowdragmc.lowdraglib.gui.texture.TextTexture;
import com.lowdragmc.lowdraglib.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib.gui.widget.DraggableScrollableWidgetGroup;
import com.lowdragmc.lowdraglib.gui.widget.ImageWidget;
import com.lowdragmc.lowdraglib.gui.widget.SceneWidget;
import com.lowdragmc.lowdraglib.gui.widget.SelectableWidgetGroup;
import com.lowdragmc.lowdraglib.utils.BlockInfo;
import com.lowdragmc.lowdraglib.utils.Size;
import com.lowdragmc.mbd2.api.pattern.MultiblockShapeInfo;
import com.lowdragmc.mbd2.api.registry.MBDRegistries;
import com.lowdragmc.mbd2.common.blockentity.MachineBlockEntity;
import com.lowdragmc.mbd2.common.gui.editor.MultiblockMachineProject;
import com.lowdragmc.mbd2.common.gui.editor.PatternLimits;
import com.lowdragmc.mbd2.common.gui.editor.multiblock.MultiblockShapeInfoPanel;
import com.lowdragmc.mbd2.utils.ControllerBlockInfo;
import lombok.Getter;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.util.ArrayList;

/**
 * Scrollable toolbox list for selecting and managing multiblock shape previews.
 *
 * <p>If the project has explicit shape infos, the list displays those entries and exposes a
 * right-click delete action for the selected one. If no explicit shape infos exist, it
 * builds preview variants from the project's pattern and aisle repetition ranges; those
 * auto-built entries are preview-only and are not exposed as editable configurables.</p>
 *
 * <p>The list shares one {@link com.lowdragmc.lowdraglib.utils.TrackedDummyWorld} from the
 * owning panel and offsets every preview far apart to avoid block overlap. It is
 * client-editor UI and is not thread-safe.</p>
 */
@Getter
public class ShapeInfoList extends DraggableScrollableWidgetGroup {
    private static final int MAX_AUTO_PREVIEWS = 16;
    private final MultiblockShapeInfoPanel panel;
    @Nullable
    private MultiblockShapeInfo selectedShapeInfo;

    /**
     * Creates the shape-info list for the editor tool panel.
     *
     * @param panel owning preview panel
     * @param size  available tool-panel size in pixels
     */
    public ShapeInfoList(MultiblockShapeInfoPanel panel, Size size) {
        super(0, 0, size.width, size.height);
        this.panel = panel;
        setYScrollBarWidth(4).setYBarStyle(null, ColorPattern.T_WHITE.rectTexture().setRadius(2).transform(-0.5f, 0));
        reloadShapeInfos();
    }

    /**
     * Rebuilds all preview entries from project data.
     *
     * <p>The method clears the shared dummy world before repopulating it. Controller markers
     * are converted to fake machine blocks with the correct facing, and their preview block
     * entities receive a machine instance so trait renderers can initialize.</p>
     */
    public void reloadShapeInfos() {
        clearAllWidgets();
        selectedShapeInfo = null;
        var level = panel.getLevel();
        level.clear();
        var offset = new BlockPos(0, 0, 0);
        var shapes = new ArrayList<>(panel.getProject().getMultiblockShapeInfos());
        var isBuiltin = shapes.isEmpty();
        long folded = 0;
        if (isBuiltin) {
            var blockPattern = MultiblockMachineProject.createBlockPattern(
                    panel.getProject().getBlockPlaceholders(),
                    panel.getProject().getLayerAxis(),
                    panel.getProject().getAisleRepetitions(),
                    panel.getProject().getDefinition(),
                    true);
            long remainingCells = PatternLimits.MAX_PATTERN_CELLS;
            for (int[] repetitions : blockPattern.getAisleRepetitionCombinations(MAX_AUTO_PREVIEWS)) {
                long cells = blockPattern.getPreviewCellCount(repetitions);
                if (cells <= remainingCells) {
                    shapes.add(new MultiblockShapeInfo(blockPattern.getPreview(repetitions)));
                    remainingCells -= cells;
                }
            }
            folded = blockPattern.getRepetitionCombinationCount() - shapes.size();
        }
        for (int i = 0; i < shapes.size(); i++) {
            var shapeInfo = shapes.get(i);
            int yOffset = 3 + widgets.size() * 82;
            var selectableWidgetGroup = new SelectableWidgetGroup(0, yOffset, getSizeWidth() - 2, 95);
            // scene
            var scene = new SceneWidget((selectableWidgetGroup.getSizeWidth() - 80) / 2, 0, 80, 80, null);
            scene.setRenderFacing(false);
            scene.setRenderSelect(false);
            scene.setIntractable(false);
            scene.createScene(level);
            scene.getRenderer().setOnLookingAt(null); // for better performance
            scene.useCacheBuffer();
            var renderPositions = new ArrayList<BlockPos>();
            var blocks = shapeInfo.getBlocks();
            for (int x = 0; x < blocks.length; x++) {
                for (int y = 0; y < blocks[x].length; y++) {
                    for (int z = 0; z < blocks[x][y].length; z++) {
                        var pos = offset.offset(x, y, z);
                        renderPositions.add(pos);
                        var blockInfo = blocks[x][y][z];
                        if (blockInfo instanceof ControllerBlockInfo controllerBlockInfo) {
                            blockInfo = new BlockInfo(MBDRegistries.FAKE_MACHINE().block().defaultBlockState()
                                    .setValue(MBDRegistries.FAKE_MACHINE().blockProperties().rotationState().property.orElseThrow(), controllerBlockInfo.getFacing()), blockEntity -> {
                                if (blockEntity instanceof MachineBlockEntity machineBlockEntity) {
                                    var controllerMachine = panel.getProject().getDefinition().createMachine(machineBlockEntity);
                                    machineBlockEntity.setMachine(controllerMachine);
                                    controllerMachine.loadAdditionalTraits();
                                }
                            });
                        }
                        level.addBlock(pos, blockInfo);
                    }
                }
            }
            scene.setRenderedCore(renderPositions);

            selectableWidgetGroup.setSelectedTexture(ColorPattern.T_GRAY.rectTexture());
            selectableWidgetGroup.setOnSelected(group -> {
                panel.loadShapeInfo(isBuiltin ? null : shapeInfo, renderPositions);
                selectedShapeInfo = shapeInfo;
            });
            selectableWidgetGroup.addWidget(scene);
            // label
            selectableWidgetGroup.addWidget(new ImageWidget(0, 80, selectableWidgetGroup.getSizeWidth(), 15,
                    new TextTexture(isBuiltin ? "auto-built" : "page: " + i)
                            .setColor(isBuiltin ? ColorPattern.GRAY.color : ColorPattern.WHITE.color)
                            .setType(TextTexture.TextType.ROLL)
                            .setWidth(selectableWidgetGroup.getSizeWidth())));
            offset = offset.offset(1000, 0, 1000);
            addWidget(selectableWidgetGroup);
        }
        if (folded > 0) {
            int width = getSizeWidth() - 4;
            addWidget(new ImageWidget(0, shapes.isEmpty() ? 3 : 16 + shapes.size() * 82, width, 16,
                    new TextTexture(Component.translatable("mbd2.multiblock_shape_info.folded", folded).getString())
                            .setWidth(width).setType(TextTexture.TextType.ROLL)));
        }
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 1 && selectedShapeInfo != null && isMouseOverElement(mouseX, mouseY) && !panel.getProject().getMultiblockShapeInfos().isEmpty()) {
            var menu = TreeBuilder.Menu.start().leaf(Icons.REMOVE, "editor.machine.multiblock.multiblock_shape_info.remove", () -> {
                panel.getProject().getMultiblockShapeInfos().remove(selectedShapeInfo);
                panel.clearShapeInfo();
                reloadShapeInfos();
            });
            panel.getEditor().openMenu(mouseX, mouseY, menu);
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }
}
