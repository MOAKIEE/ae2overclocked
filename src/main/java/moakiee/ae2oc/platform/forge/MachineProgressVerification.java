package moakiee.ae2oc.platform.forge;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.ticking.IGridTickable;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.blockentity.AEBaseBlockEntity;
import moakiee.ae2oc.api.ResourceAmount;
import moakiee.ae2oc.compat.ae2.ProcessingCodec;
import moakiee.ae2oc.core.execution.ProcessingState;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;

/** Saved batches exercise display state independently of recipe lookup and live grid scheduling. */
final class MachineProgressVerification {
    /** Real upstream payment, upgrade handoff, then a second recipe owned by the shared processor. */
    static void paidEnergyTakeover(GameTestHelper helper, appeng.blockentity.grid.AENetworkPowerBlockEntity host,
            String childTag, IntSupplier progress, Runnable fillInputs, Runnable assertConsumed,
            moakiee.ae2oc.compat.ae2.LocalResourceSlot output, AEItemKey outputKey,
            long outputCount, double recipeEnergy) {
        helper.runAfterDelay(40, () -> {
            helper.assertTrue(host.getMainNode().isActive(), "Takeover fixture grid is inactive");
            var upgrades = ((appeng.api.upgrades.IUpgradeableObject) host).getUpgrades();
            var energy = (appeng.api.networking.energy.IAEPowerStorage) host;
            var ticker = (IGridTickable) host;
            Runnable tick = () -> ticker.tickingRequest(host.getMainNode().getNode(), 1);
            upgrades.setItemDirect(0, new net.minecraft.world.item.ItemStack(moakiee.ModItems.SUPER_ENERGY_CARD.get()));
            var clean = host.saveWithFullMetadata();
            net.minecraft.world.item.Item[] cards = {null, moakiee.ModItems.PARALLEL_CARD.get(), moakiee.ModItems.OVERCLOCK_CARD.get()};
            for (var card : cards) {
                // Upstream upgrade NBT only overlays listed slots, so reset the previous scenario's cards.
                upgrades.clear();
                host.load(clean);
                energy.extractAEPower(Double.MAX_VALUE, appeng.api.config.Actionable.MODULATE, appeng.api.config.PowerMultiplier.ONE);
                energy.injectAEPower(1_000_000, appeng.api.config.Actionable.MODULATE);
                double initial = energy.getAECurrentPower();
                fillInputs.run();
                for (int i = 0; i < 50; i++) tick.run();
                double paid = initial - energy.getAECurrentPower();
                helper.assertTrue(progress.getAsInt() > 0 && paid > 0 && paid < recipeEnergy && output.read() == null,
                        "Fixture did not stop during upstream payment: card=" + card + ", progress=" + progress.getAsInt() + ", paid=" + paid);
                if (card != null) upgrades.setItemDirect(1, new net.minecraft.world.item.ItemStack(card));
                for (int i = 0; i < 400 && output.read() == null; i++) tick.run();
                // Finish the upstream smash and prove that idle calls cannot settle the same inputs twice.
                for (int i = 0; i < 20; i++) tick.run();
                var actual = output.read();
                helper.assertTrue(actual != null && actual.key().equals(outputKey) && actual.amount() == outputCount,
                        "Takeover lost or duplicated outputs: card=" + card + ", output=" + actual);
                assertConsumed.run();
                helper.assertTrue(Math.abs(initial - energy.getAECurrentPower() - recipeEnergy) < 0.001,
                        "Takeover charged already-paid energy again: card=" + card + ", paidBefore=" + paid
                                + ", totalSpent=" + (initial - energy.getAECurrentPower()) + ", expected=" + recipeEnergy);
                helper.assertTrue(progress.getAsInt() == 0, "Completed upstream progress never cleared");
                if (card == null) continue;
                // Collect the first batch: ExtendedAE may configure its output slot to hold only one item.
                output.write(null);
                // Reset the empty-input retry delay before checking immediate subsequent shared ownership.
                host.load(host.saveWithFullMetadata());
                fillInputs.run();
                tick.run();
                var saved = host.saveWithFullMetadata();
                var owner = childTag == null ? saved : saved.getCompound(childTag);
                helper.assertTrue(owner.contains("ae2ocProcessing"), "Upgrade never took over the following recipe");
                for (int i = 0; i < 400 && output.read() == null; i++) tick.run();
                helper.assertTrue(output.read() != null && output.read().key().equals(outputKey)
                                && output.read().amount() == outputCount
                                && Math.abs(initial - energy.getAECurrentPower() - 2 * recipeEnergy) < 0.001,
                        "Subsequent shared recipe changed the item/energy ledger: card=" + card
                                + ", output=" + output.read() + ", spent=" + (initial - energy.getAECurrentPower()));
                assertConsumed.run();
            }
            helper.succeed();
        });
    }

    static void run(GameTestHelper helper, AEBaseBlockEntity host, String childTag,
            IntSupplier progress, int maximum, BooleanSupplier working, InternalInventory output, int outputSlot) {
        var ticker = (IGridTickable) host;
        var saved = host.saveWithFullMetadata();
        var batchOwner = childTag == null ? saved : saved.getCompound(childTag);
        var partial = new ProcessingState<AEKey>("test:progress",
                List.of(new ResourceAmount<>(AEItemKey.of(Items.IRON_INGOT), 1)),
                List.of(new ResourceAmount<>(AEItemKey.of(Items.GOLD_INGOT), 1)), 100, 25, 3);
        batchOwner.put("ae2ocProcessing", ProcessingCodec.write(partial));
        if (childTag != null) saved.put(childTag, batchOwner);
        host.load(saved);
        ticker.tickingRequest(null, 1);
        helper.assertTrue(progress.getAsInt() == maximum / 4, "Partial batch did not update upstream progress");
        if (working != null) helper.assertTrue(working.getAsBoolean(), "Owned batch did not set working state");
        helper.assertTrue(output.getStackInSlot(outputSlot).isEmpty(), "Unpaid batch produced items");
        var unpaid = host.saveWithFullMetadata();
        if (childTag != null) unpaid = unpaid.getCompound(childTag);
        helper.assertTrue(unpaid.getCompound("ae2ocProcessing").equals(ProcessingCodec.write(partial)),
                "Display sync changed unpaid batch ownership or energy");

        batchOwner.put("ae2ocProcessing", ProcessingCodec.write(new ProcessingState<>(partial.recipe(),
                partial.inputs(), partial.outputs(), 100, 100, 3)));
        host.load(saved);
        ticker.tickingRequest(null, 1);
        helper.assertTrue(progress.getAsInt() == maximum, "Paid batch did not display full progress");
        ticker.tickingRequest(null, 1);
        ticker.tickingRequest(null, 1);
        helper.assertTrue(progress.getAsInt() == 0, "Completed batch retained stale progress");
        if (working != null) helper.assertTrue(!working.getAsBoolean(), "Completed batch retained working state");
        var result = output.getStackInSlot(outputSlot);
        helper.assertTrue(result.is(Items.GOLD_INGOT) && result.getCount() == 1, "Display sync changed output conservation");
        var complete = host.saveWithFullMetadata();
        if (childTag != null) complete = complete.getCompound(childTag);
        helper.assertTrue(!complete.contains("ae2ocProcessing"), "Completed display test retained batch");
        // With no cards or batch left, the next calls return to upstream without a second settlement.
        for (int i = 0; i < 20; i++) ticker.tickingRequest(null, 1);
        helper.assertTrue(output.getStackInSlot(outputSlot).getCount() == 1, "Upstream handoff repeated output");
        helper.succeed();
    }
}
