package com.lowdragmc.mbd2.common.gui.editor.multiblock.widget;

import net.minecraft.core.Direction;
import org.joml.Vector3i;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PatternTreeLayoutTest {
    private List<PatternTreeLayout.Row> rows(PatternTreeLayout tree, int top, int bottom) {
        var result = new ArrayList<PatternTreeLayout.Row>();
        tree.visitViewport(top, bottom, result::add);
        return result;
    }

    @Test
    void everyCellIsReachableOnEveryAxis() {
        for (var axis : Direction.Axis.values()) {
            var tree = new PatternTreeLayout(axis, 2, 3, 5);
            var headers = rows(tree, 0, tree.height());
            assertEquals(axis.choose(2, 3, 5), headers.size());
            headers.forEach(tree::toggle);
            rows(tree, 0, tree.height()).stream().filter(row -> row.line() >= 0).forEach(tree::toggle);
            var positions = new HashSet<Vector3i>();
            for (var row : rows(tree, 0, tree.height())) {
                if (row.cell() < 0) continue;
                var pos = tree.position(row);
                assertEquals(row.layer(), axis.choose(pos.x, pos.y, pos.z));
                assertEquals(row.line(), tree.lineAxis.choose(pos.x, pos.y, pos.z));
                assertEquals(row.cell(), tree.cellAxis.choose(pos.x, pos.y, pos.z));
                assertTrue(pos.x >= 0 && pos.x < 2 && pos.y >= 0 && pos.y < 3 && pos.z >= 0 && pos.z < 5);
                assertTrue(positions.add(pos));
            }
            assertEquals(30, positions.size());
        }
    }

    @Test
    void millionCellGridVisitsOnlyRowsIntersectingTheViewport() {
        var tree = new PatternTreeLayout(Direction.Axis.X, 100, 100, 100);
        var lastLayer = rows(tree, tree.height() - 1, tree.height()).get(0);
        tree.toggle(lastLayer);
        var lastLine = rows(tree, tree.height() - 1, tree.height()).get(0);
        tree.toggle(lastLine);
        var viewport = rows(tree, tree.height() - 161, tree.height());
        assertEquals(11, viewport.size());
        assertEquals(new Vector3i(99, 99, 89), tree.position(viewport.get(0)));
        assertEquals(new Vector3i(99, 99, 99), tree.position(viewport.get(10)));
        assertTrue(rows(tree, tree.height(), tree.height() + 32).isEmpty());
        tree.toggle(lastLine);
        assertEquals(lastLine, rows(tree, tree.height() - 1, tree.height()).get(0));
        tree.toggle(lastLayer);
        assertEquals(100 * PatternTreeLayout.LAYER_HEIGHT, tree.height());
        assertEquals(lastLayer, rows(tree, tree.height() - 1, tree.height()).get(0));
    }

    @Test
    void collapsingOneBranchPreservesSiblingExpansion() {
        var tree = new PatternTreeLayout(Direction.Axis.Z, 3, 5, 2);
        var layers = rows(tree, 0, tree.height());
        layers.forEach(tree::toggle);
        var lines = rows(tree, 0, tree.height()).stream().filter(row -> row.line() == 1).toList();
        lines.forEach(tree::toggle);
        tree.toggle(layers.get(0));
        var leaves = rows(tree, 0, tree.height()).stream().filter(row -> row.cell() >= 0).toList();
        assertEquals(5, leaves.size());
        assertTrue(leaves.stream().allMatch(row -> row.layer() == 1 && row.line() == 1));
        assertFalse(tree.isExpanded(layers.get(0)));
        assertTrue(tree.isExpanded(lines.get(1)));
    }
}
