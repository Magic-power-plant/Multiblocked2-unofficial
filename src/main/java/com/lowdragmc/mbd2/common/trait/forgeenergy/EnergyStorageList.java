package com.lowdragmc.mbd2.common.trait.forgeenergy;

import net.minecraftforge.energy.IEnergyStorage;

import java.util.Arrays;

public record EnergyStorageList(IEnergyStorage[] storages) implements IEnergyStorage {
    @Override
    public int receiveEnergy(int amount, boolean simulate) {
        int received = 0;
        for (var storage : storages) {
            if (received >= amount) break;
            received += storage.receiveEnergy(amount - received, simulate);
        }
        return received;
    }

    @Override
    public int extractEnergy(int amount, boolean simulate) {
        int extracted = 0;
        for (var storage : storages) {
            if (extracted >= amount) break;
            extracted += storage.extractEnergy(amount - extracted, simulate);
        }
        return extracted;
    }

    @Override
    public int getEnergyStored() {
        return ForgeEnergyAdapters.forgeAmount(Arrays.stream(storages).mapToLong(IEnergyStorage::getEnergyStored).sum());
    }

    @Override
    public int getMaxEnergyStored() {
        return ForgeEnergyAdapters.forgeAmount(Arrays.stream(storages).mapToLong(IEnergyStorage::getMaxEnergyStored).sum());
    }

    @Override
    public boolean canExtract() {
        return Arrays.stream(storages).anyMatch(IEnergyStorage::canExtract);
    }

    @Override
    public boolean canReceive() {
        return Arrays.stream(storages).anyMatch(IEnergyStorage::canReceive);
    }
}
