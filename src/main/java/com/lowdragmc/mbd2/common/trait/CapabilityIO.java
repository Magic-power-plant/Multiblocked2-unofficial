package com.lowdragmc.mbd2.common.trait;

import com.lowdragmc.lowdraglib.gui.editor.annotation.Configurable;
import com.lowdragmc.lowdraglib.syncdata.IContentChangeAware;
import com.lowdragmc.lowdraglib.syncdata.ITagSerializable;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.Tag;

import javax.annotation.Nullable;
import java.util.Objects;

/**
 * Per-side Forge capability access configuration.
 *
 * <p>A definition owns the defaults used for new traits. Each runtime trait owns
 * an independent copy, so changes made through the runtime API affect only one
 * machine. Mutations notify the LowDragLib persistence/sync storage through
 * {@link IContentChangeAware}.</p>
 */
@Getter
public class CapabilityIO implements ITagSerializable<CompoundTag>, IContentChangeAware {
    @Setter
    private Runnable onContentsChanged = () -> {
    };

    @Configurable(name = "config.definition.trait.capability_io.internal", tips = "config.definition.trait.capability_io.internal.tooltip")
    private IO internal = IO.BOTH;
    @Configurable(name = "config.definition.trait.capability_io.front")
    private IO frontIO = IO.BOTH;
    @Configurable(name = "config.definition.trait.capability_io.back")
    private IO backIO = IO.BOTH;
    @Configurable(name = "config.definition.trait.capability_io.left")
    private IO leftIO = IO.BOTH;
    @Configurable(name = "config.definition.trait.capability_io.right")
    private IO rightIO = IO.BOTH;
    @Configurable(name = "config.definition.trait.capability_io.top")
    private IO topIO = IO.BOTH;
    @Configurable(name = "config.definition.trait.capability_io.bottom")
    private IO bottomIO = IO.BOTH;

    public CapabilityIO() {
    }

    /**
     * Creates an independent configuration with the same side values.
     * Listeners are deliberately not copied.
     *
     * @param source configuration to copy
     */
    public CapabilityIO(CapabilityIO source) {
        copyFrom(source);
    }

    /**
     * Creates an independent copy suitable for a runtime trait instance.
     *
     * @return copied configuration without this instance's listeners
     */
    public CapabilityIO copy() {
        return new CapabilityIO(this);
    }

    /**
     * Replaces all side values without sharing the source object or its listeners.
     *
     * @param source source configuration
     */
    public void copyFrom(CapabilityIO source) {
        Objects.requireNonNull(source, "source");
        if (source == this || !hasDifferentValues(source)) return;
        this.internal = source.internal;
        this.frontIO = source.frontIO;
        this.backIO = source.backIO;
        this.leftIO = source.leftIO;
        this.rightIO = source.rightIO;
        this.topIO = source.topIO;
        this.bottomIO = source.bottomIO;
        onContentsChanged.run();
    }

    private boolean hasDifferentValues(CapabilityIO other) {
        return internal != other.internal || frontIO != other.frontIO || backIO != other.backIO ||
                leftIO != other.leftIO || rightIO != other.rightIO || topIO != other.topIO ||
                bottomIO != other.bottomIO;
    }

    public void setInternal(IO internal) {
        var newValue = Objects.requireNonNull(internal, "internal");
        if (this.internal == newValue) return;
        this.internal = newValue;
        onContentsChanged.run();
    }

    public void setFrontIO(IO frontIO) {
        var newValue = Objects.requireNonNull(frontIO, "frontIO");
        if (this.frontIO == newValue) return;
        this.frontIO = newValue;
        onContentsChanged.run();
    }

    public void setBackIO(IO backIO) {
        var newValue = Objects.requireNonNull(backIO, "backIO");
        if (this.backIO == newValue) return;
        this.backIO = newValue;
        onContentsChanged.run();
    }

    public void setLeftIO(IO leftIO) {
        var newValue = Objects.requireNonNull(leftIO, "leftIO");
        if (this.leftIO == newValue) return;
        this.leftIO = newValue;
        onContentsChanged.run();
    }

    public void setRightIO(IO rightIO) {
        var newValue = Objects.requireNonNull(rightIO, "rightIO");
        if (this.rightIO == newValue) return;
        this.rightIO = newValue;
        onContentsChanged.run();
    }

    public void setTopIO(IO topIO) {
        var newValue = Objects.requireNonNull(topIO, "topIO");
        if (this.topIO == newValue) return;
        this.topIO = newValue;
        onContentsChanged.run();
    }

    public void setBottomIO(IO bottomIO) {
        var newValue = Objects.requireNonNull(bottomIO, "bottomIO");
        if (this.bottomIO == newValue) return;
        this.bottomIO = newValue;
        onContentsChanged.run();
    }

    /**
     * Resolves capability IO for a queried world side.
     *
     * <p>{@code side == null} represents an internal/unsided capability query and
     * returns {@code internal} for non-vertical fronts. For vertical fronts, only
     * the front and back directions are directional; all other sides use
     * {@code internal}. Side effects: none.</p>
     *
     * @param front machine front direction
     * @param side  queried world side, or {@code null} for unsided access
     * @return configured capability IO for that query
     */
    public IO getIO(Direction front, @Nullable Direction side) {
        if (front.getAxis() == Direction.Axis.Y) {
            if (side == front) {
                return frontIO;
            } else if (side == front.getOpposite()) {
                return backIO;
            } else {
                return internal;
            }
        }
        if (side == null) {
            return internal;
        }
        if (side == Direction.UP) {
            return topIO;
        } else if (side == Direction.DOWN) {
            return bottomIO;
        } else if (side == front) {
            return frontIO;
        } else if (side == front.getOpposite()) {
            return backIO;
        } else if (side == front.getClockWise()) {
            return rightIO;
        } else if (side == front.getCounterClockWise()) {
            return leftIO;
        }
        return IO.NONE;
    }

    @Override
    public CompoundTag serializeNBT() {
        var tag = new CompoundTag();
        tag.putString("internal", internal.name());
        tag.putString("frontIO", frontIO.name());
        tag.putString("backIO", backIO.name());
        tag.putString("leftIO", leftIO.name());
        tag.putString("rightIO", rightIO.name());
        tag.putString("topIO", topIO.name());
        tag.putString("bottomIO", bottomIO.name());
        return tag;
    }

    @Override
    public void deserializeNBT(CompoundTag tag) {
        var newInternal = readIO(tag, "internal", internal);
        var newFrontIO = readIO(tag, "frontIO", frontIO);
        var newBackIO = readIO(tag, "backIO", backIO);
        var newLeftIO = readIO(tag, "leftIO", leftIO);
        var newRightIO = readIO(tag, "rightIO", rightIO);
        var newTopIO = readIO(tag, "topIO", topIO);
        var newBottomIO = readIO(tag, "bottomIO", bottomIO);
        if (newInternal == internal && newFrontIO == frontIO && newBackIO == backIO &&
                newLeftIO == leftIO && newRightIO == rightIO && newTopIO == topIO &&
                newBottomIO == bottomIO) {
            return;
        }
        internal = newInternal;
        frontIO = newFrontIO;
        backIO = newBackIO;
        leftIO = newLeftIO;
        rightIO = newRightIO;
        topIO = newTopIO;
        bottomIO = newBottomIO;
        onContentsChanged.run();
    }

    private static IO readIO(CompoundTag tag, String key, IO fallback) {
        if (!tag.contains(key)) return fallback;
        Tag value = tag.get(key);
        if (value instanceof IntTag intTag) {
            var values = IO.values();
            var ordinal = intTag.getAsInt();
            return ordinal >= 0 && ordinal < values.length ? values[ordinal] : fallback;
        }
        if (value == null) return fallback;
        try {
            return IO.valueOf(value.getAsString());
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }
}
