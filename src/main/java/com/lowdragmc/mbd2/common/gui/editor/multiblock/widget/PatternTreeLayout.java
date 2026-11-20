package com.lowdragmc.mbd2.common.gui.editor.multiblock.widget;

import net.minecraft.core.Direction;
import org.joml.Vector3i;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;

final class PatternTreeLayout {
    static final int LAYER_HEIGHT = 28;
    static final int CHILD_HEIGHT = 16;

    record Row(int layer, int line, int cell, int top) {}

    private record Run(int layer, int line, int first, int top, int bottom, int stride) {
        Row rowAt(int offset) {
            int index = first + offset;
            int rowTop = top + stride * offset;
            if (layer < 0) return new Row(index, -1, -1, rowTop);
            if (line < 0) return new Row(layer, index, -1, rowTop);
            return new Row(layer, line, index, rowTop);
        }
    }

    final Direction.Axis layerAxis;
    final Direction.Axis lineAxis;
    final Direction.Axis cellAxis;
    private final int layers;
    private final int lines;
    private final int cells;
    private final TreeMap<Integer, TreeSet<Integer>> expanded = new TreeMap<>();
    private final List<Run> runs = new ArrayList<>();
    private int height;

    PatternTreeLayout(Direction.Axis layerAxis, int sizeX, int sizeY, int sizeZ) {
        this.layerAxis = layerAxis;
        lineAxis = layerAxis == Direction.Axis.X ? Direction.Axis.Y : Direction.Axis.X;
        cellAxis = layerAxis == Direction.Axis.Z ? Direction.Axis.Y : Direction.Axis.Z;
        layers = layerAxis.choose(sizeX, sizeY, sizeZ);
        lines = lineAxis.choose(sizeX, sizeY, sizeZ);
        cells = cellAxis.choose(sizeX, sizeY, sizeZ);
        rebuild();
    }

    Vector3i position(Row row) {
        return switch (layerAxis) {
            case X -> new Vector3i(row.layer, row.line, row.cell);
            case Y -> new Vector3i(row.line, row.layer, row.cell);
            case Z -> new Vector3i(row.line, row.cell, row.layer);
        };
    }

    boolean isExpanded(Row row) {
        var branch = expanded.get(row.layer);
        return branch != null && (row.line < 0 || branch.contains(row.line));
    }

    void toggle(Row row) {
        if (row.line < 0) {
            if (expanded.remove(row.layer) == null) expanded.put(row.layer, new TreeSet<>());
        } else {
            var branch = expanded.get(row.layer);
            if (!branch.add(row.line)) branch.remove(row.line);
        }
        rebuild();
    }

    int height() {
        return height;
    }

    private void rebuild() {
        runs.clear();
        height = 0;
        int firstLayer = 0;
        for (var branch : expanded.entrySet()) {
            int layer = branch.getKey();
            append(-1, -1, firstLayer, layer + 1);
            int firstLine = 0;
            for (int line : branch.getValue()) {
                append(layer, -1, firstLine, line + 1);
                append(layer, line, 0, cells);
                firstLine = line + 1;
            }
            append(layer, -1, firstLine, lines);
            firstLayer = layer + 1;
        }
        append(-1, -1, firstLayer, layers);
    }

    private void append(int layer, int line, int first, int end) {
        if (first == end) return;
        int top = height;
        int stride = layer < 0 ? LAYER_HEIGHT : CHILD_HEIGHT;
        height += (end - first) * stride;
        runs.add(new Run(layer, line, first, top, height, stride));
    }

    void visitViewport(int top, int bottom, Consumer<Row> visitor) {
        if (bottom <= top) return;
        int low = 0;
        int high = runs.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (runs.get(middle).bottom <= top) low = middle + 1;
            else high = middle;
        }
        for (int index = low; index < runs.size(); index++) {
            var run = runs.get(index);
            if (run.top >= bottom) break;
            int first = (Math.max(top, run.top) - run.top) / run.stride;
            int last = (Math.min(bottom, run.bottom) - 1 - run.top) / run.stride;
            for (int offset = first; offset <= last; offset++) visitor.accept(run.rowAt(offset));
        }
    }
}
