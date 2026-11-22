package com.lowdragmc.mbd2.core.mixins.lowdraglib;

import com.lowdragmc.lowdraglib.gui.modular.ModularUI;
import com.lowdragmc.lowdraglib.gui.modular.ModularUIContainer;
import com.lowdragmc.lowdraglib.gui.util.PerTickIntCounter;
import com.lowdragmc.lowdraglib.gui.widget.SlotWidget;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Adjusts LDLib modular-container item movement for oversized widget stacks.
 *
 * <p>MBD storage widgets may expose stacks larger than a vanilla item can hold. This mixin blocks
 * unsafe cursor swaps and limits shift-click extraction to one native stack per action, preserving
 * the backing machine storage while still letting players move usable stack-sized chunks.</p>
 */
@Mixin(ModularUIContainer.class)
public abstract class ModularUIContainerMixin extends AbstractContainerMenu {
    @Shadow(remap = false)
    @Final
    private ModularUI modularUI;

    protected ModularUIContainerMixin() {
        super(null, -1);
    }

    /**
     * Uses the visual order of machine-side slots when shift-clicking from the player inventory.
     * LowDragLib sorts these slots by {@link Slot#index}, which is replaced with the global menu
     * index when the slot is registered and therefore is not a reliable UI-order key.
     *
     * @param itemStack stack being transferred
     * @param fromContainer whether the source is a machine-side slot
     * @param simulate whether to only test the transfer
     * @param cir callback return value
     */
    @Inject(method = "attemptMergeStack", at = @At("HEAD"), cancellable = true, remap = false)
    private void mbd2$mergeStackInUiOrder(ItemStack itemStack, boolean fromContainer, boolean simulate,
                                           CallbackInfoReturnable<Boolean> cir) {
        Comparator<SlotWidget> order = fromContainer
                ? Comparator.comparingInt(widget -> -mbd2$getHandlerIndex(widget))
                : Comparator.comparingInt((SlotWidget widget) -> widget.getPosition().y)
                .thenComparingInt(widget -> widget.getPosition().x)
                .thenComparingInt(this::mbd2$getHandlerIndex);
        List<Slot> targetSlots = modularUI.getSlotMap().values().stream()
                .filter(widget -> widget.canMergeSlot(itemStack))
                .filter(widget -> widget.isPlayerContainer == fromContainer)
                .filter(widget -> widget.getHandler() != null)
                .sorted(order)
                .map(SlotWidget::getHandler)
                .collect(Collectors.toList());
        cir.setReturnValue(ModularUIContainer.mergeItemStack(itemStack, targetSlots, simulate));
    }

    @Unique
    private int mbd2$getHandlerIndex(SlotWidget widget) {
        Slot handler = widget.getHandler();
        return handler == null ? Integer.MAX_VALUE : handler.index;
    }

    /**
     * Prevent swapping an oversized widget slot stack directly onto the carried cursor stack.
     *
     * @param slotId      clicked slot index
     * @param dragType    vanilla drag/click subtype
     * @param clickTypeIn vanilla click type
     * @param player      player interacting with the container
     * @param ci          callback cancelled when the swap would be unsafe
     */
    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void mbd2$blockOversizedCursorSwap(int slotId, int dragType, ClickType clickTypeIn, Player player, CallbackInfo ci) {
        if (slotId < 0) {
            return;
        }

        Slot slot = getSlot(slotId);
        if (mbd2$shouldBlockOversizedSwap(slot, clickTypeIn)) {
            ci.cancel();
        }
    }

    @Redirect(method = "quickMoveStack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/Slot;getItem()Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack mbd2$readQuickMoveBatch(Slot slot) {
        ItemStack source = slot.getItem();
        return source.copyWithCount(Math.min(source.getCount(), Math.max(1, source.getMaxStackSize())));
    }

    @Redirect(method = "quickMoveStack", at = @At(value = "INVOKE", remap = false,
            target = "Lcom/lowdragmc/lowdraglib/gui/util/PerTickIntCounter;get(Lnet/minecraft/world/level/Level;)I"))
    private int mbd2$startEachQuickMoveWithFullAllowance(PerTickIntCounter counter, Level level) {
        return 0;
    }

    @Redirect(method = "quickMoveStack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;split(I)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack mbd2$takeQuickMoveBatch(ItemStack snapshot, int count, Player player, int index) {
        return count > 0 ? getSlot(index).safeTake(count, Integer.MAX_VALUE, player) : ItemStack.EMPTY;
    }

    /** The snapshot is never split; safeTake has already notified the actual slot on success. */
    @Redirect(method = "quickMoveStack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/Slot;setChanged()V"))
    private void mbd2$skipDuplicateQuickMoveNotification(Slot slot) {
    }

    /**
     * Checks whether a pickup click would swap an oversized slot stack onto an incompatible cursor
     * stack.
     *
     * @param slot        clicked slot
     * @param clickTypeIn vanilla click type
     * @return {@code true} when the click should be blocked
     */
    @Unique
    private boolean mbd2$shouldBlockOversizedSwap(Slot slot, ClickType clickTypeIn) {
        if (clickTypeIn != ClickType.PICKUP) {
            return false;
        }
        if (!mbd2$isWidgetTransferSlot(slot)) {
            return false;
        }

        ItemStack carried = getCarried();
        if (carried.isEmpty() || !slot.hasItem()) {
            return false;
        }

        ItemStack slotStack = slot.getItem();
        return slotStack.getCount() > slotStack.getMaxStackSize() && !ItemStack.isSameItemSameTags(slotStack, carried);
    }

    /**
     * Identifies LDLib widget transfer slots by implementation class name.
     *
     * @param slot slot instance to test
     * @return {@code true} for LDLib widget item-transfer slots
     */
    @Unique
    private boolean mbd2$isWidgetTransferSlot(Slot slot) {
        return slot.getClass().getName().equals("com.lowdragmc.lowdraglib.gui.widget.SlotWidget$WidgetSlotItemTransfer");
    }
}
