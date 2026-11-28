package com.lowdragmc.mbd2.common.trait;

import com.lowdragmc.lowdraglib.syncdata.annotation.DescSynced;
import com.lowdragmc.lowdraglib.syncdata.annotation.DropSaved;
import com.lowdragmc.lowdraglib.syncdata.annotation.Persisted;
import com.lowdragmc.lowdraglib.syncdata.field.ManagedFieldHolder;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import net.minecraft.core.Direction;
import org.jetbrains.annotations.Nullable;

/**
 * Base recipe trait for simple side-aware Forge capabilities.
 *
 * <p>Recipe IO and side-aware capability IO are copied from the definition when
 * the trait is created and then owned by this machine instance. Runtime changes
 * are persisted and synced without mutating the shared definition.</p>
 */
public abstract class SimpleCapabilityTrait extends RecipeCapabilityTrait {
    public static final ManagedFieldHolder MANAGED_FIELD_HOLDER =
            new ManagedFieldHolder(SimpleCapabilityTrait.class, RecipeCapabilityTrait.MANAGED_FIELD_HOLDER);

    /** Independent side-aware IO configuration owned by this machine's trait. */
    @DropSaved
    @Persisted
    @DescSynced
    private final CapabilityIO capabilityIO;

    /**
     * Creates a simple capability trait bound to a machine.
     *
     * @param machine    machine that owns this trait
     * @param definition side and recipe IO definition for the trait
     */
    public SimpleCapabilityTrait(MBDMachine machine, SimpleCapabilityTraitDefinition definition) {
        super(machine, definition);
        this.capabilityIO = definition.getCapabilityIO().copy();
        this.capabilityIO.setOnContentsChanged(this::onCapabilityIOChanged);
    }

    @Override
    public ManagedFieldHolder getFieldHolder() {
        return MANAGED_FIELD_HOLDER;
    }

    /**
     * Returns this trait's concrete definition type.
     *
     * @return simple capability definition that created this trait
     */
    @Override
    public SimpleCapabilityTraitDefinition getDefinition() {
        return (SimpleCapabilityTraitDefinition) super.getDefinition();
    }

    /**
     * Returns the live capability IO configuration owned by this machine.
     *
     * <p>Callers may use the configuration's setters, for example
     * {@code getCapabilityIO().setFrontIO(IO.IN)}. Those setters notify the
     * machine's persistence and sync storage. The returned object is never
     * shared with the trait definition or another machine.</p>
     *
     * @return mutable per-instance capability IO configuration
     */
    public CapabilityIO getCapabilityIO() {
        return capabilityIO;
    }

    /**
     * Copies a complete capability IO configuration into this machine instance.
     * The supplied object is not retained, so later changes to it have no effect.
     *
     * @param capabilityIO source configuration
     */
    public void setCapabilityIO(CapabilityIO capabilityIO) {
        this.capabilityIO.copyFrom(capabilityIO);
    }

    /**
     * Restores all capability sides from the definition defaults.
     */
    public void resetCapabilityIO() {
        setCapabilityIO(getDefinition().getCapabilityIO());
    }

    /**
     * Compatibility entry point for the former transient runtime override.
     * Passing {@code null} restores the definition defaults.
     *
     * @param capabilityIOOverride source configuration, or {@code null} to reset
     */
    @Deprecated(forRemoval = false)
    public void setCapabilityIOOverride(@Nullable CapabilityIO capabilityIOOverride) {
        if (capabilityIOOverride == null) {
            resetCapabilityIO();
        } else {
            setCapabilityIO(capabilityIOOverride);
        }
    }

    private void onCapabilityIOChanged() {
        if (getMachine() != null) {
            getMachine().onChanged();
        }
    }

    /**
     * Resolves capability IO for a queried world side.
     *
     * <p>Preconditions: {@code side == null} means an internal or unsided
     * capability query. The machine front defaults to north when the machine is
     * not directional. Side effects: none.</p>
     *
     * @param side queried block side, or {@code null} for unsided access
     * @return effective instance IO for the queried side
     */
    public IO getCapabilityIO(@Nullable Direction side) {
        var front = getMachine().getFrontFacing().orElse(Direction.NORTH);
        return capabilityIO.getIO(front, side);
    }
}
