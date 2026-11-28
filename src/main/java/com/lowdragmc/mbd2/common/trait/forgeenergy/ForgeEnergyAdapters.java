package com.lowdragmc.mbd2.common.trait.forgeenergy;

import com.lowdragmc.mbd2.api.capability.energy.ILongFeEnergyContainer;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import lombok.experimental.Delegate;
import net.minecraftforge.energy.IEnergyStorage;

import java.util.List;

public final class ForgeEnergyAdapters {
    private ForgeEnergyAdapters() {
    }

    static int forgeAmount(long amount) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, amount));
    }

    public static final class Wrapper extends EnergyStorageWrapper {
        public Wrapper(ILongFeEnergyContainer container, IO io) {
            super(new LongView(container), io, Integer.MAX_VALUE, Integer.MAX_VALUE);
        }
    }

    private record LongView(ILongFeEnergyContainer container) implements IEnergyStorage {
        @Override
        public int receiveEnergy(int amount, boolean simulate) {
            return forgeAmount(container.receiveEnergy(null, amount, simulate));
        }

        @Override
        public int extractEnergy(int amount, boolean simulate) {
            return forgeAmount(container.extractEnergy(null, amount, simulate));
        }

        @Override
        public int getEnergyStored() {
            return forgeAmount(container.getEnergyStored());
        }

        @Override
        public int getMaxEnergyStored() {
            return forgeAmount(container.getEnergyCapacity());
        }

        @Override
        public boolean canReceive() {
            return container.getMaxReceivePerTick() > 0 && container.canReceive(null);
        }

        @Override
        public boolean canExtract() {
            return container.getMaxExtractPerTick() > 0 && container.canExtract(null);
        }
    }

    public static final class Combined implements IEnergyStorage {
        @Delegate(types = IEnergyStorage.class)
        private final EnergyStorageList view;

        public Combined(List<IEnergyStorage> storages) {
            view = new EnergyStorageList(storages.toArray(IEnergyStorage[]::new));
        }
    }
}
