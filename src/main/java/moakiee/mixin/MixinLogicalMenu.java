package moakiee.mixin;

import appeng.menu.AEBaseMenu;
import appeng.menu.slot.AppEngSlot;
import moakiee.ae2oc.client.LogicalMenuSlot;
import moakiee.ae2oc.client.LogicalMenuInteraction;
import moakiee.ae2oc.compat.ae2.ManagedItemStorages;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.Unique;

/** Routes only explicitly managed slots; other menus and slots retain upstream behavior. */
@Mixin(value = AEBaseMenu.class, remap = false)
public abstract class MixinLogicalMenu {
    @ModifyVariable(method = "addSlot(Lnet/minecraft/world/inventory/Slot;Lappeng/menu/SlotSemantic;)Lnet/minecraft/world/inventory/Slot;",
            at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private Slot ae2oc_projectSlot(Slot slot) {
        if (slot instanceof AppEngSlot aeSlot && !(slot instanceof LogicalMenuSlot)
                && ManagedItemStorages.isManaged(aeSlot.getInventory()))
            return new LogicalMenuSlot(aeSlot, ((AccessorAppEngSlot) aeSlot).ae2oc$inventorySlot());
        return slot;
    }
    @Inject(method = {"clicked", "m_150399_"}, at = @At("HEAD"), cancellable = true, require = 1)
    private void ae2oc_click(int index, int button, ClickType type, Player player, CallbackInfo ci) {
        var menu = (AEBaseMenu) (Object) this;
        if (LogicalMenuInteraction.click(menu, index, button, type, player)) { ci.cancel(); return; }
        if (type == ClickType.QUICK_MOVE && ae2oc_transferFromPlayer(menu, index, player)) ci.cancel();
    }

    // MOVE_REGION bypasses clicked and calls quickMoveStack directly. Both entry points must
    // transfer authoritative resources, never the GenericStack presentation returned by getItem().
    @Inject(method = {"quickMoveStack", "m_7648_"}, at = @At("HEAD"), cancellable = true, require = 1)
    private void ae2oc_quickMove(Player player, int index, CallbackInfoReturnable<ItemStack> cir) {
        var menu = (AEBaseMenu) (Object) this;
        if (LogicalMenuInteraction.click(menu, index, 0, ClickType.QUICK_MOVE, player)
                || ae2oc_transferFromPlayer(menu, index, player)) cir.setReturnValue(ItemStack.EMPTY);
    }

    @Unique private boolean ae2oc_transferFromPlayer(AEBaseMenu menu, int index, Player player) {
        if (index < 0 || index >= menu.slots.size()) return false;
        var source = menu.getSlot(index);
        if (source.container != player.getInventory() || !source.mayPickup(player)) return false;
        var stack = source.getItem().copy();
        if (stack.isEmpty()) return false;
        int before = stack.getCount();
        for (var destination : menu.slots) if (destination instanceof LogicalMenuSlot logical && logical.mayPlace(stack)) {
            if (menu.isClientSide()) return true;
            logical.safeInsert(stack, stack.getCount());
            if (stack.isEmpty()) break;
        }
        if (before != stack.getCount()) {
            source.set(stack);
            menu.broadcastChanges();
            return true;
        }
        return false;
    }
}
