package com.lowdragmc.mbd2.common.gui.editor.multiblock.widget;

import com.lowdragmc.lowdraglib.gui.editor.ColorPattern;
import com.lowdragmc.lowdraglib.gui.editor.Icons;
import com.lowdragmc.lowdraglib.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib.gui.texture.ItemStackTexture;
import com.lowdragmc.lowdraglib.gui.texture.TextTexture;
import com.lowdragmc.lowdraglib.gui.widget.*;
import com.lowdragmc.lowdraglib.utils.Size;
import com.lowdragmc.mbd2.api.pattern.predicates.SimplePredicate;
import com.lowdragmc.mbd2.api.pattern.BlockPattern;
import com.lowdragmc.mbd2.common.gui.editor.multiblock.MultiblockPatternPanel;
import lombok.Getter;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Side-panel widget for navigating pattern pages, layer axes, layer visibility, and aisle
 * repetition ranges.
 *
 * <p>The list is backed directly by the owning {@link MultiblockPatternPanel}'s project.
 * Pattern add/copy/remove buttons mutate project pattern storage, axis buttons change the
 * layer axis, and repetition fields write into the selected pattern's aisle repetition
 * table. Block rows mirror the scene selection and delegate selection changes back to the
 * panel.</p>
 *
 * <p>This widget is client-editor UI and is not thread-safe.</p>
 */
public class PatternLayerList extends WidgetGroup {
    @Getter
    private final MultiblockPatternPanel panel;
    @Getter
    private final DraggableScrollableWidgetGroup layerContainer;
    private final WidgetGroup content;
    private final Map<PatternTreeLayout.Row, WidgetGroup> mounted = new HashMap<>();
    private PatternTreeLayout tree;

    /**
     * Creates a layer navigator sized to the editor tool panel.
     *
     * @param panel pattern panel that owns selection and project mutations
     * @param size  available tool-panel size in pixels
     */
    public PatternLayerList(MultiblockPatternPanel panel, Size size) {
        super(0, 0, size.width, size.height);
        this.panel = panel;
        // init layer container
        layerContainer = new DraggableScrollableWidgetGroup(0, 34, size.width, size.height - 34);
        layerContainer.setYScrollBarWidth(4).setYBarStyle(null, ColorPattern.T_WHITE.rectTexture().setRadius(2).transform(-0.5f, 0));
        content = new WidgetGroup(0, 0, size.width - 4, 0);
        layerContainer.getMoveCallbacks().add((dx, dy) -> refreshViewport());
        addWidget(layerContainer);
        addWidget(new ImageWidget(2, 1, 42, 14,
                new TextTexture("Pattern").setWidth(42).setType(TextTexture.TextType.LEFT)));
        addWidget(new ImageWidget(44, 1, size.width - 112, 14,
                new TextTexture("").setSupplier(() -> (panel.getProject().getSelectedPatternIndex() + 1) + "/" + panel.getProject().getPatternCount())
                        .setWidth(size.width - 112).setType(TextTexture.TextType.LEFT)));
        addWidget(new ButtonWidget(size.width - 68, 1, 12, 12, Icons.LEFT.copy().scale(0.8f), cd -> {
            panel.getProject().selectPattern(panel.getProject().getSelectedPatternIndex() - 1);
            panel.onPatternSwitched();
            reloadLayers();
        }));
        addWidget(new ButtonWidget(size.width - 55, 1, 12, 12, Icons.RIGHT.copy().scale(0.8f), cd -> {
            panel.getProject().selectPattern(panel.getProject().getSelectedPatternIndex() + 1);
            panel.onPatternSwitched();
            reloadLayers();
        }));
        addWidget(new ButtonWidget(size.width - 42, 1, 12, 12, Icons.ADD.copy().scale(0.8f), cd -> {
            panel.getProject().addPattern(false);
            panel.onPatternSwitched();
            reloadLayers();
        }));
        addWidget(new ButtonWidget(size.width - 29, 1, 12, 12, Icons.COPY.copy().scale(0.8f), cd -> {
            panel.getProject().addPattern(true);
            panel.onPatternSwitched();
            reloadLayers();
        }));
        addWidget(new ButtonWidget(size.width - 16, 1, 12, 12, Icons.REMOVE.copy().scale(0.8f), cd -> {
            panel.getProject().removeCurrentPattern();
            panel.onPatternSwitched();
            reloadLayers();
        }));
        // init axis buttons
        addWidget(new ImageWidget(2, 21, size.width - 2 - 40, 14,
                new TextTexture("editor.machine.multiblock.multiblock_pattern.layer_direction")
                        .setWidth(size.width - 2 - 40)
                        .setType(TextTexture.TextType.LEFT)));
        addWidget(new ImageWidget(size.width - 40, 21, 12, 12, () -> panel.getProject().getLayerAxis() == Direction.Axis.X ?
                ColorPattern.T_GREEN.rectTexture().setRadius(2) : ColorPattern.T_GRAY.rectTexture().setRadius(2)));
        addWidget(new ButtonWidget(size.width - 40, 21, 12, 12, new TextTexture("x"), cd -> {
            changeAxis(Direction.Axis.X);
        }));
        addWidget(new ImageWidget(size.width - 40 + 13, 21, 12, 12, () -> panel.getProject().getLayerAxis() == Direction.Axis.Y ?
                ColorPattern.T_GREEN.rectTexture().setRadius(2) : ColorPattern.T_GRAY.rectTexture().setRadius(2)));
        addWidget(new ButtonWidget(size.width - 40 + 13, 21, 12, 12, new TextTexture("y"), cd -> {
            changeAxis(Direction.Axis.Y);
        }));
        addWidget(new ImageWidget(size.width - 40 + 26, 21, 12, 12, () -> panel.getProject().getLayerAxis() == Direction.Axis.Z ?
                ColorPattern.T_GREEN.rectTexture().setRadius(2) : ColorPattern.T_GRAY.rectTexture().setRadius(2)));
        addWidget(new ButtonWidget(size.width - 40 + 26, 21, 12, 12, new TextTexture("z"), cd -> {
            changeAxis(Direction.Axis.Z);
        }));
        reloadLayers();
    }

    private void changeAxis(Direction.Axis axis) {
        if (axis == panel.getProject().getLayerAxis()) return;
        panel.changeLayerAxis(axis);
        reloadLayers();
    }

    public void reloadLayers() {
        var placeholders = panel.getProject().getBlockPlaceholders();
        tree = new PatternTreeLayout(panel.getProject().getLayerAxis(), placeholders.length,
                placeholders[0].length, placeholders[0][0].length);
        rebuildViewport(0);
    }

    public void refreshLayerControls() {
        rebuildViewport(layerContainer.getScrollYOffset());
    }

    private void rebuildViewport(int offset) {
        layerContainer.clearAllWidgets();
        mounted.clear();
        content.clearAllWidgets();
        content.setSelfPosition(0, 0);
        content.setSizeHeight(tree.height());
        layerContainer.addWidget(content);
        layerContainer.setScrollYOffset(Math.min(offset, Math.max(0, tree.height() - layerContainer.getSizeHeight())));
        refreshViewport();
    }

    private void refreshViewport() {
        int top = layerContainer.getScrollYOffset();
        int bottom = top + layerContainer.getSizeHeight();
        mounted.entrySet().removeIf(entry -> {
            var widget = entry.getValue();
            if (entry.getKey().top() < bottom && entry.getKey().top() + widget.getSizeHeight() > top) return false;
            content.removeWidget(widget);
            return true;
        });
        tree.visitViewport(top, bottom, row -> mounted.computeIfAbsent(row, key -> {
            var widget = key.cell() < 0 ? createBranch(key) : createCell(key);
            content.addWidget(widget);
            return widget;
        }));
    }

    private ImageWidget coordinateLabel(Direction.Axis axis, int index, int left, int width) {
        return new ImageWidget(left, 1, width, 14, new TextTexture(axis.name() + ": " + index)
                .setWidth(width).setType(TextTexture.TextType.LEFT));
    }

    private WidgetGroup createBranch(PatternTreeLayout.Row row) {
        boolean layer = row.line() < 0;
        int left = layer ? 2 : 10;
        int width = content.getSizeWidth() - left;
        var group = new WidgetGroup(left, row.top(), width, layer ? PatternTreeLayout.LAYER_HEIGHT : PatternTreeLayout.CHILD_HEIGHT);
        var icon = tree.isExpanded(row) ? Icons.DOWN : Icons.RIGHT;
        group.addWidget(new ImageWidget(1, 1, 14, 14, icon.copy().scale(0.8f)));
        int headerWidth = layer ? width - 20 : width;
        group.addWidget(coordinateLabel(layer ? tree.layerAxis : tree.lineAxis, layer ? row.layer() : row.line(), 16, headerWidth - 16));
        group.addWidget(new ButtonWidget(0, 0, headerWidth, 14, click -> {
            tree.toggle(row);
            refreshLayerControls();
        }));
        if (layer) addLayerControls(group, row.layer());
        return group;
    }

    private WidgetGroup createCell(PatternTreeLayout.Row row) {
        var pos = tree.position(row);
        var placeholder = panel.getProject().getBlockPlaceholders()[pos.x][pos.y][pos.z];
        int width = content.getSizeWidth() - 18;
        var group = new WidgetGroup(18, row.top(), width, PatternTreeLayout.CHILD_HEIGHT);
        group.addWidget(coordinateLabel(tree.cellAxis, row.cell(), 16, width - 16));
        if (placeholder == null) return group;
        var selected = ColorPattern.T_GREEN.rectTexture();
        group.addWidget(new ImageWidget(0, 0, width, 14, () -> panel.isBlockSelected(pos) ? selected : IGuiTexture.EMPTY));
        group.addWidget(new ImageWidget(0, 0, 14, 14, () -> new ItemStackTexture(placeholder.getPredicates().stream()
                .map(panel.getProject().getPredicateResource()::getResource).filter(Objects::nonNull)
                .map(SimplePredicate::getCandidates).flatMap(List::stream).filter(stack -> !stack.isEmpty()).toArray(ItemStack[]::new))));
        group.addWidget(new ButtonWidget(0, 0, width, 14, click -> {
            if ((click.isCtrlClick || click.isShiftClick) && panel.isBlockSelected(pos)) {
                panel.removeSelectedBlock(pos);
            } else {
                panel.addSelectedBlock(pos, !click.isCtrlClick && !click.isShiftClick);
            }
        }));
        return group;
    }

    private void addLayerControls(WidgetGroup group, int index) {
        var visibleButton = new SwitchWidget(group.getSizeWidth() - 4 - 16, 1, 14, 14,
                (cd, pressed) -> panel.setVisibleLayer(pressed ? index : -1))
                .setTexture(Icons.EYE.copy().scale(0.8f), Icons.EYE.copy().scale(0.8f).setColor(ColorPattern.T_GREEN.color))
                .setSupplier(() -> panel.getVisibleLayer() == index);
        // prepare repetition button
        if (panel.getControllerLayer() == index) {
            group.addWidget(new ImageWidget(2, 14, group.getSizeWidth() - 4, 10,
                    new TextTexture("editor.machine.multiblock.multiblock_pattern.repetition_controller").setWidth(group.getSizeWidth() - 4).setType(TextTexture.TextType.ROLL)));
        } else {
            var repetition = panel.getProject().getAisleRepetitions()[index];
            group.addWidget(new ImageWidget(2, 14, 20, 10, new TextTexture("min")));
            group.addWidget(new ImageWidget(24, 14, 40, 10, ColorPattern.T_GRAY.rectTexture().setRadius(5)));
            group.addWidget(new TextFieldWidget(24 + 3, 14, 40 - 3, 10, () -> repetition[0] + "",
                    s -> {
                        repetition[0] = Integer.parseInt(s);
                        if (repetition[0] > repetition[1]) {
                            repetition[1] = repetition[0];
                        }
                    })
                    .setCurrentString(repetition[0] + "")
                    .setBordered(false)
                    .setNumbersOnly(1, BlockPattern.MAX_AISLE_REPETITION)
                    .setWheelDur(1));
            group.addWidget(new ImageWidget(66, 14, 20, 10, new TextTexture("max")));
            group.addWidget(new ImageWidget(88, 14, 40, 10, ColorPattern.T_GRAY.rectTexture().setRadius(5)));
            group.addWidget(new TextFieldWidget(88 + 3, 14, 40 - 3, 10, () -> repetition[1] + "",
                    s -> {
                        repetition[1] = Integer.parseInt(s);
                        if (repetition[0] > repetition[1]) {
                            repetition[0] = repetition[1];
                        }
                    })
                    .setCurrentString(repetition[1] + "")
                    .setBordered(false)
                    .setNumbersOnly(1, BlockPattern.MAX_AISLE_REPETITION)
                    .setWheelDur(1));
            group.addWidget(new ImageWidget(130, 13, 11, 11, Icons.HELP)
                    .setHoverTooltips("editor.machine.multiblock.multiblock_pattern.repetition"));
        }

        group.setBackground(ColorPattern.T_GRAY.borderTexture(-2));
        group.addWidget(visibleButton);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (isMouseOverElement(mouseX, mouseY) && button == 1) {
            panel.openMenu(mouseX, mouseY);
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }
}
