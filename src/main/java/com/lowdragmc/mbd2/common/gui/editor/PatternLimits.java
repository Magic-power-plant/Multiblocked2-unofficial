package com.lowdragmc.mbd2.common.gui.editor;

import net.minecraft.core.BlockPos;

public final class PatternLimits {
    public static final int MAX_PATTERN_AXIS_SIZE = 512;
    public static final long MAX_PATTERN_CELLS = 1_000_000L;

    private PatternLimits() {
    }

    public static boolean fits(long width, long height, long depth) {
        return width > 0 && width <= MAX_PATTERN_AXIS_SIZE
                && height > 0 && height <= MAX_PATTERN_AXIS_SIZE
                && depth > 0 && depth <= MAX_PATTERN_AXIS_SIZE
                && width * height * depth <= MAX_PATTERN_CELLS;
    }

    public static boolean fitsSelection(BlockPos first, BlockPos second) {
        return fits(Math.abs((long) first.getX() - second.getX()) + 1,
                Math.abs((long) first.getY() - second.getY()) + 1,
                Math.abs((long) first.getZ() - second.getZ()) + 1);
    }
}
