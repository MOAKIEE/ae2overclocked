package moakiee.ae2oc.platform.forge;

import java.util.List;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import moakiee.Ae2Overclocked;
import moakiee.ae2oc.api.ResourceAmount;
import moakiee.ae2oc.compat.ae2.ProcessingCodec;
import moakiee.ae2oc.core.execution.ProcessingState;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

@GameTestHolder(Ae2Overclocked.MODID)
@PrefixGameTestTemplate(false)
public final class RefactorGameTests {
    private static final int UNLOAD_CHUNK_X = 96;
    private static final int UNLOAD_CHUNK_Z = 96;

    @GameTest(template = "empty")
    public static void freshLoadPreservesExpandedAE2Energy(GameTestHelper helper) {
        verifyFreshEnergyLoad(helper, List.of("ae2:inscriber", "expatternprovider:ex_inscriber",
                "expatternprovider:circuit_cutter", "advanced_ae:reaction_chamber"));
    }

    @GameTest(template = "empty")
    public static void freshLoadPreservesExpandedComponentEnergy(GameTestHelper helper) {
        verifyFreshEnergyLoad(helper, List.of("ae2cs:crystal_pulverizer", "ae2cs:crystal_aggregator",
                "ae2cs:circuit_etcher", "ae2cs:entropy_variation_reaction_chamber"));
    }

    private static void verifyFreshEnergyLoad(GameTestHelper helper, List<String> machines) {
        var sourcePos = new BlockPos(1, 1, 1);
        var targetPos = new BlockPos(3, 1, 1);
        for (var id : machines) {
            var key = ResourceLocation.parse(id);
            if (!ForgeRegistries.BLOCKS.containsKey(key)) continue;
            helper.setBlock(sourcePos, net.minecraft.world.level.block.Blocks.AIR);
            helper.setBlock(targetPos, net.minecraft.world.level.block.Blocks.AIR);
            helper.setBlock(sourcePos, ForgeRegistries.BLOCKS.getValue(key));
            helper.setBlock(targetPos, ForgeRegistries.BLOCKS.getValue(key));
            var source = (appeng.blockentity.AEBaseBlockEntity) helper.getBlockEntity(sourcePos);
            var target = (appeng.blockentity.AEBaseBlockEntity) helper.getBlockEntity(targetPos);
            var sourceEnergy = (appeng.api.networking.energy.IAEPowerStorage) source;
            var targetEnergy = (appeng.api.networking.energy.IAEPowerStorage) target;
            var sourceUpgrades = ((appeng.api.upgrades.IUpgradeableObject) source).getUpgrades();
            var targetUpgrades = ((appeng.api.upgrades.IUpgradeableObject) target).getUpgrades();
            double base = sourceEnergy.getAEMaxPower();
            var empty = target.saveWithFullMetadata();
            sourceUpgrades.setItemDirect(0, new net.minecraft.world.item.ItemStack(moakiee.ModItems.SUPER_ENERGY_CARD.get()));
            sourceEnergy.injectAEPower(base * 10, appeng.api.config.Actionable.MODULATE);
            double expected = sourceEnergy.getAECurrentPower();
            helper.assertTrue(expected == base * 10, "Expanded buffer fixture did not charge: " + id);
            var saved = source.saveWithFullMetadata();
            target.load(saved);
            helper.assertTrue(targetUpgrades.isInstalled(moakiee.ModItems.SUPER_ENERGY_CARD.get())
                            && targetEnergy.getAECurrentPower() == expected,
                    "Fresh load truncated energy with its card still installed: " + id
                            + ", expected=" + expected + ", actual=" + targetEnergy.getAECurrentPower());
            target.load(saved);
            helper.assertTrue(targetEnergy.getAECurrentPower() == expected, "Repeated load added energy: " + id);
            targetEnergy.extractAEPower(7, appeng.api.config.Actionable.MODULATE, appeng.api.config.PowerMultiplier.ONE);
            target.load(source.getUpdateTag());
            helper.assertTrue(targetEnergy.getAECurrentPower() == expected - 7,
                    "Visual update replayed stored energy: " + id);
            targetUpgrades.setItemDirect(0, net.minecraft.world.item.ItemStack.EMPTY);
            helper.assertTrue(targetEnergy.getAECurrentPower() == base && targetEnergy.getAEMaxPower() == base,
                    "Removing a restored energy card did not clamp immediately: " + id);
            target.load(saved);
            // Upstream upgrade NBT overlays listed slots; clear the fixture before loading an empty save.
            targetUpgrades.clear();
            target.load(empty);
            helper.assertTrue(targetEnergy.getAECurrentPower() == 0 && targetEnergy.getAEMaxPower() == base
                            && !targetUpgrades.isInstalled(moakiee.ModItems.SUPER_ENERGY_CARD.get()),
                    "Empty save retained energy or expanded capacity: " + id);
            sourceUpgrades.setItemDirect(0, net.minecraft.world.item.ItemStack.EMPTY);
            target.load(source.saveWithFullMetadata());
            helper.assertTrue(targetEnergy.getAECurrentPower() == base, "Unupgraded energy load changed: " + id);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void parallelCardMutexRejectsSecondCardAndAllowsReplacement(GameTestHelper helper) {
        var pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, appeng.core.definitions.AEBlocks.INSCRIBER.block());
        var machine = (appeng.blockentity.misc.InscriberBlockEntity) helper.getBlockEntity(pos);
        var upgrades = machine.getUpgrades();
        var first = new net.minecraft.world.item.ItemStack(moakiee.ModItems.PARALLEL_CARD.get());
        helper.assertTrue(upgrades.insertItem(0, first, false).isEmpty(), "First parallel card was rejected");
        var second = new net.minecraft.world.item.ItemStack(moakiee.ModItems.PARALLEL_CARD_8X.get());
        var rejected = upgrades.insertItem(1, second, false);
        helper.assertTrue(rejected.is(moakiee.ModItems.PARALLEL_CARD_8X.get()) && rejected.getCount() == 1
                && upgrades.getStackInSlot(1).isEmpty(), "Second parallel card bypassed mutual exclusion");
        helper.assertTrue(upgrades.extractItem(0, 1, false).is(moakiee.ModItems.PARALLEL_CARD.get()),
                "Existing parallel card could not be removed");
        helper.assertTrue(upgrades.insertItem(1, second, false).isEmpty()
                && upgrades.getStackInSlot(1).is(moakiee.ModItems.PARALLEL_CARD_8X.get()),
                "Replacement parallel tier remained blocked after removal");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void breakProtectionIncludesHiddenAndReservedItems(GameTestHelper helper) {
        var pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, appeng.core.definitions.AEBlocks.INSCRIBER.block());
        var host = (appeng.blockentity.misc.InscriberBlockEntity) helper.getBlockEntity(pos);
        var ports = moakiee.ae2oc.compat.ae2.ManagedItemStorages.slots(host.getInternalInventory());
        ports.get(2).write(new ResourceAmount<AEKey>(AEItemKey.of(Items.IRON_INGOT), Integer.MAX_VALUE));
        var adapter = new moakiee.ae2oc.compat.ae2.MachineProcessorAdapter(host, host, host.getInternalInventory(), () -> null);
        var saved = new net.minecraft.nbt.CompoundTag();
        saved.put("ae2ocProcessing", ProcessingCodec.write(new ProcessingState<AEKey>("test:reserved",
                List.of(new ResourceAmount<>(AEItemKey.of(Items.GOLD_INGOT), 1024)),
                List.of(new ResourceAmount<>(AEItemKey.of(Items.DIAMOND), 2048)), 100, 50, 4)));
        adapter.load(saved);
        helper.assertTrue(moakiee.support.MachineBreakProtection.getInternalItemTotalCount(host) == (long) Integer.MAX_VALUE + 1024,
                "Protection missed hidden or reserved items, or overflowed int");
        ports.get(3).write(new ResourceAmount<AEKey>(AEItemKey.of(Items.DIAMOND), Long.MAX_VALUE));
        helper.assertTrue(moakiee.support.MachineBreakProtection.getInternalItemTotalCount(host) == Long.MAX_VALUE,
                "Protection count overflowed long");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void malformedStorageDoesNotPartiallyReplaceInventory(GameTestHelper helper) {
        var pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, appeng.core.definitions.AEBlocks.INSCRIBER.block());
        var machine = (appeng.blockentity.misc.InscriberBlockEntity) helper.getBlockEntity(pos);
        var inventory = new appeng.util.inv.AppEngInternalInventory(null, 2);
        moakiee.ae2oc.compat.ae2.ManagedItemStorages.attach(inventory, machine);
        var ports = moakiee.ae2oc.compat.ae2.ManagedItemStorages.slots(inventory);
        var expected = new ResourceAmount<AEKey>(AEItemKey.of(Items.IRON_INGOT), 1000000);
        ports.get(0).write(expected);
        var tag = new net.minecraft.nbt.CompoundTag();
        inventory.writeToNBT(tag, "items");
        var items = tag.getList("items", net.minecraft.nbt.Tag.TAG_COMPOUND);
        var invalid = items.getCompound(0).copy();
        invalid.putInt("Slot", 9);
        items.add(invalid);
        boolean rejected = false;
        try { inventory.readFromNBT(tag, "items"); }
        catch (IllegalArgumentException expectedFailure) { rejected = true; }
        helper.assertTrue(rejected && expected.equals(ports.get(0).read()), "Malformed slots partially replaced live storage");
        var logical = new net.minecraft.nbt.CompoundTag();
        moakiee.ae2oc.compat.ae2.ManagedItemStorages.save(inventory, logical, "logical");
        var entries = logical.getList("logical", net.minecraft.nbt.Tag.TAG_COMPOUND);
        entries.getCompound(0).putLong("amount", 7);
        entries.getCompound(1).put("key", AEItemKey.of(Items.GOLD_INGOT).toTagGeneric());
        entries.getCompound(1).putLong("amount", -1);
        rejected = false;
        try { moakiee.ae2oc.compat.ae2.ManagedItemStorages.load(inventory, logical, "logical"); }
        catch (IllegalArgumentException expectedFailure) { rejected = true; }
        helper.assertTrue(rejected && expected.equals(ports.get(0).read()), "Invalid quantity partially replaced live storage");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void upgradeChangesInvalidateProfileAndClampEnergy(GameTestHelper helper) {
        var pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, appeng.core.definitions.AEBlocks.INSCRIBER.block());
        var machine = (appeng.blockentity.misc.InscriberBlockEntity) helper.getBlockEntity(pos);
        double base = machine.getInternalMaxPower();
        var first = moakiee.ae2oc.compat.ae2.UpgradeProfileCache.of(machine);
        machine.getUpgrades().setItemDirect(0, new net.minecraft.world.item.ItemStack(moakiee.ModItems.SUPER_ENERGY_CARD.get()));
        var upgraded = moakiee.ae2oc.compat.ae2.UpgradeProfileCache.of(machine);
        helper.assertTrue(!first.energy() && upgraded.energy(), "Upgrade change did not invalidate profile");
        machine.injectAEPower(base * 10, appeng.api.config.Actionable.MODULATE);
        helper.assertTrue(machine.getInternalCurrentPower() > base, "Energy card did not expand internal buffer");
        machine.getUpgrades().setItemDirect(0, net.minecraft.world.item.ItemStack.EMPTY);
        helper.assertTrue(machine.getInternalCurrentPower() == base, "Energy removal did not immediately clamp to base capacity");
        helper.assertTrue(!moakiee.ae2oc.compat.ae2.UpgradeProfileCache.of(machine).energy(), "Removed energy card remained cached");
        for (String id : List.of("ae2cs:circuit_etcher", "ae2cs:crystal_pulverizer",
                "ae2cs:crystal_aggregator", "ae2cs:entropy_variation_reaction_chamber")) {
            var key = ResourceLocation.parse(id);
            if (!ForgeRegistries.BLOCKS.containsKey(key)) continue;
            helper.setBlock(pos, ForgeRegistries.BLOCKS.getValue(key));
            var host = helper.getBlockEntity(pos);
            var upgrades = ((appeng.api.upgrades.IUpgradeableObject) host).getUpgrades();
            var energy = (appeng.api.networking.energy.IAEPowerStorage) host;
            double original = energy.getAEMaxPower();
            upgrades.setItemDirect(0, new net.minecraft.world.item.ItemStack(moakiee.ModItems.SUPER_ENERGY_CARD.get()));
            energy.injectAEPower(original * 10, appeng.api.config.Actionable.MODULATE);
            helper.assertTrue(energy.getAECurrentPower() > original, "Energy buffer did not expand: " + id);
            upgrades.setItemDirect(0, net.minecraft.world.item.ItemStack.EMPTY);
            helper.assertTrue(energy.getAECurrentPower() == original, "Energy removal did not clamp immediately: " + id);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void menuProjectionCannotEscapeToCursor(GameTestHelper helper) {
        var pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, appeng.core.definitions.AEBlocks.INSCRIBER.block());
        var machine = (appeng.blockentity.misc.InscriberBlockEntity) helper.getBlockEntity(pos);
        var ports = moakiee.ae2oc.compat.ae2.ManagedItemStorages.slots(machine.getInternalInventory());
        ports.get(3).write(new ResourceAmount<>(AEItemKey.of(Items.IRON_INGOT), 1000000));
        var player = helper.makeMockPlayer();
        var menu = new appeng.menu.implementations.InscriberMenu(1, player.getInventory(), machine);
        int index = -1;
        for (var slot : menu.slots) if (slot instanceof moakiee.ae2oc.client.LogicalMenuSlot logical && logical.amount() == 1000000) index = slot.index;
        helper.assertTrue(index >= 0, "Large output slot was not bound to presentation proxy");
        var wrapped = appeng.api.stacks.GenericStack.unwrapItemStack(menu.getSlot(index).getItem());
        helper.assertTrue(wrapped != null && wrapped.amount() == 1000000, "Menu quantity projection is incorrect");
        menu.clicked(index, 40, net.minecraft.world.inventory.ClickType.SWAP, player);
        helper.assertTrue(menu.getCarried().isEmpty() && ports.get(3).read().amount() == 1000000, "Offhand swap bypassed large-slot guard");
        menu.clicked(index, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
        helper.assertTrue(menu.getCarried().getCount() == 64 && !appeng.api.stacks.GenericStack.isWrapped(menu.getCarried()), "Cursor received presentation wrapper or oversized stack");
        helper.assertTrue(ports.get(3).read().amount() == 1000000 - 64, "Menu pickup did not conserve resources");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void logicalMenuInteractionPolicyIsConservativeAndLossless(GameTestHelper helper) {
        var pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, appeng.core.definitions.AEBlocks.INSCRIBER.block());
        var machine = (appeng.blockentity.misc.InscriberBlockEntity) helper.getBlockEntity(pos);
        var ports = moakiee.ae2oc.compat.ae2.ManagedItemStorages.slots(machine.getInternalInventory());
        ports.get(2).write(new ResourceAmount<>(AEItemKey.of(Items.GOLD_INGOT), 5));
        ports.get(3).write(new ResourceAmount<>(AEItemKey.of(Items.IRON_INGOT), 10));
        var player = helper.makeMockPlayer();
        var menu = new appeng.menu.implementations.InscriberMenu(1, player.getInventory(), machine);
        int input = -1;
        int output = -1;
        for (var slot : menu.slots) if (slot instanceof moakiee.ae2oc.client.LogicalMenuSlot logical) {
            if (logical.backingItem().is(Items.GOLD_INGOT)) input = slot.index;
            if (logical.backingItem().is(Items.IRON_INGOT)) output = slot.index;
        }
        helper.assertTrue(input >= 0 && output >= 0, "Managed input/output slots were not projected");
        helper.assertTrue(menu.getSlot(input).mayPlace(new net.minecraft.world.item.ItemStack(Items.DIAMOND)),
                "Test premise changed: inscriber middle slot no longer accepts diamonds");

        menu.setCarried(new net.minecraft.world.item.ItemStack(Items.DIAMOND, 3));
        menu.clicked(input, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
        helper.assertTrue(menu.getCarried().is(Items.GOLD_INGOT) && menu.getCarried().getCount() == 5,
                "Different-item pickup did not return the previous legal stack");
        helper.assertTrue(ports.get(2).read().key().equals(AEItemKey.of(Items.DIAMOND))
                && ports.get(2).read().amount() == 3, "Different-item pickup did not atomically replace the input");

        ports.get(2).write(new ResourceAmount<>(AEItemKey.of(Items.DIAMOND), 1_000_000));
        menu.setCarried(new net.minecraft.world.item.ItemStack(Items.GOLD_INGOT, 2));
        menu.clicked(input, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
        helper.assertTrue(menu.getCarried().is(Items.GOLD_INGOT) && menu.getCarried().getCount() == 2
                && ports.get(2).read().amount() == 1_000_000,
                "Different-item exchange leaked an oversized logical stack to the cursor");
        ports.get(2).write(new ResourceAmount<>(AEItemKey.of(Items.DIAMOND), 3));

        menu.setCarried(new net.minecraft.world.item.ItemStack(Items.REDSTONE));
        menu.clicked(output, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
        helper.assertTrue(menu.getCarried().is(Items.REDSTONE) && ports.get(3).read().amount() == 10,
                "Output slot accepted a forbidden item or released data during a failed exchange");

        menu.clicked(input, 0, net.minecraft.world.inventory.ClickType.SWAP, player);
        menu.clicked(input, 0, net.minecraft.world.inventory.ClickType.QUICK_CRAFT, player);
        helper.assertTrue(ports.get(2).read().amount() == 3 && ports.get(2).read().key().equals(AEItemKey.of(Items.DIAMOND)),
                "Hotbar swap or drag changed a presentation slot despite the explicit deny policy");

        menu.setCarried(new net.minecraft.world.item.ItemStack(Items.IRON_INGOT));
        menu.clicked(output, 0, net.minecraft.world.inventory.ClickType.PICKUP_ALL, player);
        helper.assertTrue(menu.getCarried().getCount() == 11 && ports.get(3).read() == null,
                "Double-click collection did not conserve the bounded output stack");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void storedPackageCanBePickedUpAndReinserted(GameTestHelper helper) {
        var pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, appeng.core.definitions.AEBlocks.INSCRIBER.block());
        var machine = (appeng.blockentity.misc.InscriberBlockEntity) helper.getBlockEntity(pos);
        machine.getUpgrades().setItemDirect(0, new net.minecraft.world.item.ItemStack(moakiee.ModItems.CAPACITY_CARD.get()));

        var player = helper.makeMockPlayer();
        var packed = moakiee.item.StoredResourcesItem.pack(AEItemKey.of(Items.GOLD_INGOT), 130);
        var dropped = new net.minecraft.world.entity.item.ItemEntity(helper.getLevel(),
                player.getX(), player.getY(), player.getZ(), packed);
        dropped.setNoPickUpDelay();
        helper.getLevel().addFreshEntity(dropped);
        dropped.playerTouch(player);

        int packageSlot = -1;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (player.getInventory().getItem(i).is(moakiee.ModItems.STORED_RESOURCES.get())) packageSlot = i;
        }
        helper.assertTrue(packageSlot >= 0 && dropped.isRemoved(), "Player did not pick up the stored-resource package");
        player.getInventory().selected = packageSlot;
        for (int i = 0; i < 3; i++)
            moakiee.ModItems.STORED_RESOURCES.get().use(helper.getLevel(), player, net.minecraft.world.InteractionHand.MAIN_HAND);

        long unpacked = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            var stack = player.getInventory().getItem(i);
            if (stack.is(Items.GOLD_INGOT)) unpacked += stack.getCount();
        }
        helper.assertTrue(unpacked == 130, "Package unpacking did not conserve all 130 items: " + unpacked);
        helper.assertTrue(player.getInventory().getItem(packageSlot).isEmpty(), "Empty package remained after full recovery");

        var menu = new appeng.menu.implementations.InscriberMenu(1, player.getInventory(), machine);
        for (var slot : menu.slots) {
            if (slot.container == player.getInventory() && slot.getItem().is(Items.GOLD_INGOT))
                menu.clicked(slot.index, 0, net.minecraft.world.inventory.ClickType.QUICK_MOVE, player);
        }
        long inserted = moakiee.ae2oc.compat.ae2.ManagedItemStorages.slots(machine.getInternalInventory()).stream()
                .map(moakiee.ae2oc.compat.ae2.LocalResourceSlot::read)
                .filter(java.util.Objects::nonNull)
                .filter(value -> value.key().equals(AEItemKey.of(Items.GOLD_INGOT)))
                .mapToLong(ResourceAmount::amount).sum();
        helper.assertTrue(inserted == 130, "Recovered items did not re-enter the managed machine slot: " + inserted);
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void chunkUnloadReloadPreservesOwnedBatch(GameTestHelper helper) {
        var level = helper.getLevel();
        var remote = new BlockPos((UNLOAD_CHUNK_X << 4) + 8, 64, (UNLOAD_CHUNK_Z << 4) + 8);
        level.setChunkForced(UNLOAD_CHUNK_X, UNLOAD_CHUNK_Z, true);
        level.getChunk(UNLOAD_CHUNK_X, UNLOAD_CHUNK_Z);
        level.setBlock(remote, appeng.core.definitions.AEBlocks.INSCRIBER.block().defaultBlockState(), 3);
        var original = (appeng.blockentity.misc.InscriberBlockEntity) level.getBlockEntity(remote);
        helper.assertTrue(original != null, "Remote machine was not created in the forced chunk");

        var expected = new ProcessingState<AEKey>("ae2oc:test/chunk_unload",
                List.of(new ResourceAmount<>(AEItemKey.of(Items.GOLD_INGOT), 130)),
                List.of(new ResourceAmount<>(AEItemKey.of(Items.IRON_INGOT), 260)), 1000, 125, 40);
        var saved = original.saveWithFullMetadata();
        saved.put("ae2ocProcessing", ProcessingCodec.write(expected));
        original.load(saved);
        original.setChanged();
        level.getChunkSource().save(true);

        helper.runAfterDelay(5, () -> {
            level.setChunkForced(UNLOAD_CHUNK_X, UNLOAD_CHUNK_Z, false);
            awaitChunkUnload(helper, remote, original, expected, 0);
        });
    }

    private static void awaitChunkUnload(GameTestHelper helper, BlockPos remote,
            appeng.blockentity.misc.InscriberBlockEntity original, ProcessingState<AEKey> expected, int elapsed) {
        var level = helper.getLevel();
        if (level.getChunkSource().getChunkNow(UNLOAD_CHUNK_X, UNLOAD_CHUNK_Z) == null && original.isRemoved()) {
            level.setChunkForced(UNLOAD_CHUNK_X, UNLOAD_CHUNK_Z, true);
            level.getChunk(UNLOAD_CHUNK_X, UNLOAD_CHUNK_Z);
            helper.runAfterDelay(10, () -> {
                var restored = (appeng.blockentity.misc.InscriberBlockEntity) level.getBlockEntity(remote);
                helper.assertTrue(restored != null && restored != original,
                        "Chunk reload reused the old block entity or lost the machine");
                var restoredTag = restored.saveWithFullMetadata();
                helper.assertTrue(restoredTag.contains("ae2ocProcessing"), "Chunk reload lost the owned batch");
                helper.assertTrue(expected.equals(ProcessingCodec.read(restoredTag.getCompound("ae2ocProcessing"))),
                        "Chunk reload changed reserved inputs, outputs, payment, or remaining ticks");
                helper.assertTrue(moakiee.support.MachineBreakProtection.getInternalItemTotalCount(restored) == 130,
                        "Reloaded machine no longer reports its reserved input ownership");
                level.removeBlock(remote, false);
                level.setChunkForced(UNLOAD_CHUNK_X, UNLOAD_CHUNK_Z, false);
                helper.succeed();
            });
            return;
        }
        helper.assertTrue(elapsed < 240, "Forced-ticket removal never unloaded the remote chunk");
        helper.runAfterDelay(1, () -> awaitChunkUnload(helper, remote, original, expected, elapsed + 1));
    }

    @GameTest(template = "empty")
    public static void longItemProjectionAndSave(GameTestHelper helper) {
        var pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, appeng.core.definitions.AEBlocks.INSCRIBER.block());
        var machine = (appeng.blockentity.misc.InscriberBlockEntity) helper.getBlockEntity(pos);
        var ports = moakiee.ae2oc.compat.ae2.ManagedItemStorages.slots(machine.getInternalInventory());
        var resource = new ResourceAmount<AEKey>(AEItemKey.of(Items.IRON_INGOT), Integer.MAX_VALUE);
        ports.get(2).write(resource);
        helper.assertTrue(machine.getInternalInventory().getStackInSlot(2).getCount() == 64, "Projection is not a legal stack");
        var saved = machine.saveWithFullMetadata();
        machine.load(saved);
        helper.assertTrue(ports.get(2).read().equals(resource), "Save/load lost logical item quantity");
        var extracted = machine.getInternalInventory().extractItem(2, Integer.MAX_VALUE, false);
        helper.assertTrue(extracted.getCount() <= 64, "Extraction produced oversized carried stack");
        helper.assertTrue(ports.get(2).read().amount() + extracted.getCount() == Integer.MAX_VALUE, "Extraction lost resources");
        var oldTag = new net.minecraft.nbt.CompoundTag();
        var legacy = new net.minecraft.world.item.ItemStack(Items.IRON_INGOT).save(new net.minecraft.nbt.CompoundTag());
        legacy.putInt("ae2ocCount", 1234567);
        oldTag.getCompound("inv");
        var invTag = new net.minecraft.nbt.CompoundTag();
        invTag.put("item2", legacy);
        oldTag.put("inv", invTag);
        moakiee.ae2oc.compat.ae2.ManagedItemStorages.load(machine.getInternalInventory(), oldTag, "ae2ocLongSlots");
        helper.assertTrue(ports.get(2).read().amount() == 1234567, "Legacy quantity migration failed");
        helper.assertTrue(moakiee.ae2oc.compat.ae2.ManagedItemStorages.projectedConsumption(
                        Long.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE - 1) == 1,
                "Recipe projection consumed hidden logical inventory");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void managedFluidRemovalPreservesResources(GameTestHelper helper) {
        var ordinary = new appeng.helpers.externalstorage.GenericStackInv(null,
                appeng.helpers.externalstorage.GenericStackInv.Mode.STORAGE, 1);
        var ordinaryOwnership = (moakiee.ae2oc.compat.ae2.ManagedGenericInventory) ordinary;
        helper.assertTrue(!ordinaryOwnership.ae2oc$isManaged(), "Ordinary inventory acquired machine ownership");
        var tank = new appeng.helpers.externalstorage.GenericStackInv(null,
                appeng.helpers.externalstorage.GenericStackInv.Mode.STORAGE, 1);
        ((moakiee.ae2oc.compat.ae2.ManagedGenericInventory) tank).ae2oc$markManaged();
        var key = appeng.api.stacks.AEFluidKey.of(net.minecraft.world.level.material.Fluids.WATER);
        ordinary.setCapacity(key.getType(), 16000);
        ordinary.setStack(0, new appeng.api.stacks.GenericStack(key, 32000));
        helper.assertTrue(ordinary.getAmount(0) == 16000, "Ordinary inventory bypassed upstream capacity");
        helper.assertTrue(!ordinaryOwnership.ae2oc$isManaged(), "Ownership leaked between inventory instances");
        ((moakiee.ae2oc.compat.ae2.ManagedGenericInventory) tank).ae2oc$markManaged();
        tank.setCapacity(key.getType(), Long.MAX_VALUE);
        tank.setStack(0, new appeng.api.stacks.GenericStack(key, Long.MAX_VALUE));
        tank.setCapacity(key.getType(), 16000);
        helper.assertTrue(tank.getAmount(0) == Long.MAX_VALUE, "Capacity reduction destroyed fluid");
        helper.assertTrue(tank.insert(0, key, 1, appeng.api.config.Actionable.MODULATE) == 0, "Frozen tank accepted fluid");
        helper.assertTrue(tank.extract(0, key, Long.MAX_VALUE - 16000, appeng.api.config.Actionable.MODULATE) == Long.MAX_VALUE - 16000,
                "Frozen tank lost resources on extraction");
        helper.assertTrue(tank.getAmount(0) == 16000, "Wrong remaining fluid");
        tank.extract(0, key, 1, appeng.api.config.Actionable.MODULATE);
        helper.assertTrue(tank.insert(0, key, 2, appeng.api.config.Actionable.SIMULATE) == 1
                        && tank.getAmount(0) == 15999, "Insertion simulation changed recovered tank");
        helper.assertTrue(tank.insert(0, key, 2, appeng.api.config.Actionable.MODULATE) == 1
                        && tank.getAmount(0) == 16000, "Insertion did not resume at base capacity");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void processingNbtRoundTrip(GameTestHelper helper) {
        var state = new ProcessingState<AEKey>("ae2:inscriber/test",
                List.of(new ResourceAmount<>(AEItemKey.of(Items.IRON_INGOT), 4096)),
                List.of(new ResourceAmount<>(AEItemKey.of(Items.GOLD_INGOT), 8192)), 1000, 125, 4);
        helper.assertTrue(state.equals(ProcessingCodec.read(ProcessingCodec.write(state))), "Batch NBT changed owned resources or payments");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void machineSaveReload(GameTestHelper helper) {
        String[] ids = {"ae2:inscriber", "expatternprovider:ex_inscriber", "expatternprovider:circuit_cutter",
                "advanced_ae:reaction_chamber", "ae2cs:circuit_etcher", "ae2cs:crystal_pulverizer",
                "ae2cs:crystal_aggregator", "ae2cs:entropy_variation_reaction_chamber"};
        for (String id : ids) {
            var key = ResourceLocation.parse(id);
            if (!ForgeRegistries.BLOCKS.containsKey(key)) continue;
            var block = ForgeRegistries.BLOCKS.getValue(key);
            helper.setBlock(new BlockPos(1, 1, 1), block);
            var machine = helper.getBlockEntity(new BlockPos(1, 1, 1));
            helper.assertTrue(machine != null, "Missing machine entity: " + id);
            helper.assertTrue(moakiee.support.MachineBreakProtection.isProtectedMachine(machine), "Machine inventories were not registered: " + id);
            var saved = machine.saveWithFullMetadata();
            var empty = saved.copy();
            var batch = ProcessingCodec.write(new ProcessingState<AEKey>("test:reload",
                    List.of(new ResourceAmount<>(AEItemKey.of(Items.IRON_INGOT), 128)),
                    List.of(new ResourceAmount<>(AEItemKey.of(Items.GOLD_INGOT), 256)), 100, 25, 4));
            if (id.equals("expatternprovider:ex_inscriber")) {
                var thread = new net.minecraft.nbt.CompoundTag();
                thread.put("ae2ocProcessing", batch);
                saved.put("ae2ocThread0", thread);
            } else saved.put("ae2ocProcessing", batch);
            machine.load(saved);
            machine.load(saved);
            helper.assertTrue(moakiee.support.MachineBreakProtection.getInternalItemTotalCount(machine) == 128,
                    "Repeated loading duplicated or lost the owned batch: " + id);
            if (machine instanceof appeng.api.networking.ticking.IGridTickable ticking) {
                helper.assertTrue(!ticking.getTickingRequest(null).isSleeping(), "Reloaded owned batch was put to sleep");
            }
            machine.load(empty);
            helper.assertTrue(moakiee.support.MachineBreakProtection.getInternalItemTotalCount(machine) == 0,
                    "Loading an empty snapshot retained the previous batch: " + id);
            helper.assertTrue(machine.getType() == helper.getBlockEntity(new BlockPos(1, 1, 1)).getType(), "Machine type changed: " + id);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void menuReopenAndBroadcastChangesSyncStateAccurately(GameTestHelper helper) {
        var pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, appeng.core.definitions.AEBlocks.INSCRIBER.block());
        var machine = (appeng.blockentity.misc.InscriberBlockEntity) helper.getBlockEntity(pos);
        var ports = moakiee.ae2oc.compat.ae2.ManagedItemStorages.slots(machine.getInternalInventory());
        // A server player exercises vanilla's return-cursor-on-close branch. No real connection or login.
        var player = new net.minecraft.server.level.ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "menu-probe")) {
            @Override public boolean hasDisconnected() { return false; }
        };
        player.connection = new net.minecraft.server.network.ServerGamePacketListenerImpl(helper.getLevel().getServer(),
                new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND), player);

        var menu1 = new appeng.menu.implementations.InscriberMenu(1, player.getInventory(), machine);
        var wire1 = new MenuPacketProbe();
        menu1.setSynchronizer(wire1);
        int outputIndex = -1;
        for (var slot : menu1.slots) {
            if (slot instanceof moakiee.ae2oc.client.LogicalMenuSlot logical && logical.getSlotIndex() == 3) {
                outputIndex = slot.index;
            }
        }
        helper.assertTrue(outputIndex >= 0, "Managed output slot not projected in menu1");
        helper.assertTrue(wire1.initialPackets == 1 && wire1.slots.get(outputIndex).isEmpty(), "Initial packet should contain an empty slot");

        var namedGold = new net.minecraft.world.item.ItemStack(Items.GOLD_INGOT);
        namedGold.setHoverName(net.minecraft.network.chat.Component.literal("Packet identity"));
        var goldKey = AEItemKey.of(namedGold);
        ports.get(3).write(new ResourceAmount<>(goldKey, 5_000_000));
        helper.assertTrue(wire1.slots.get(outputIndex).isEmpty(), "Packet probe read through to live storage");
        int previousPackets = wire1.slotPackets;
        menu1.broadcastChanges();
        helper.assertTrue(wire1.slotPackets > previousPackets, "broadcastChanges emitted no slot update");
        var slotItem = wire1.slots.get(outputIndex);
        helper.assertTrue(appeng.api.stacks.GenericStack.isWrapped(slotItem), "Updated large slot was not wrapped");
        var unwrapped = appeng.api.stacks.GenericStack.unwrapItemStack(slotItem);
        helper.assertTrue(unwrapped != null && unwrapped.what().equals(goldKey) && unwrapped.amount() == 5_000_000,
                "broadcastChanges did not project accurate large amount: " + (unwrapped == null ? 0 : unwrapped.amount()));
        previousPackets = wire1.slotPackets;
        menu1.broadcastChanges();
        helper.assertTrue(wire1.slotPackets == previousPackets, "Unchanged slot generated redundant packets");

        menu1.clicked(outputIndex, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
        helper.assertTrue(menu1.getCarried().getCount() == 64 && menu1.getCarried().is(Items.GOLD_INGOT),
                "Pickup did not yield 64 gold ingots");
        helper.assertTrue(ports.get(3).read().amount() == 5_000_000 - 64, "Server storage not updated after pickup");
        helper.assertTrue(wire1.carried.getCount() == 64 && goldKey.matches(wire1.carried), "Cursor packet lost quantity or NBT");
        helper.assertTrue(appeng.api.stacks.GenericStack.unwrapItemStack(wire1.slots.get(outputIndex)).amount() == 5_000_000 - 64,
                "Pickup did not send the remaining logical amount");

        menu1.removed(player);
        helper.assertTrue(menu1.getCarried().isEmpty() && player.getInventory().countItem(Items.GOLD_INGOT) == 64,
                "Closing the menu lost or retained the carried stack");
        var menu2 = new appeng.menu.implementations.InscriberMenu(2, player.getInventory(), machine);
        var wire2 = new MenuPacketProbe();
        menu2.setSynchronizer(wire2);
        int outputIndex2 = -1;
        for (var slot : menu2.slots) {
            if (slot instanceof moakiee.ae2oc.client.LogicalMenuSlot logical && logical.getSlotIndex() == 3) {
                outputIndex2 = slot.index;
            }
        }
        helper.assertTrue(outputIndex2 >= 0, "Managed output slot not projected in menu2");
        helper.assertTrue(wire2.initialPackets == 1, "Reopened menu sent no initial packet");
        var slotItem2 = wire2.slots.get(outputIndex2);
        var unwrapped2 = appeng.api.stacks.GenericStack.unwrapItemStack(slotItem2);
        helper.assertTrue(unwrapped2 != null && unwrapped2.amount() == 5_000_000 - 64,
                "Reopened menu did not retain accurate large amount");

        menu2.clicked(outputIndex2, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
        helper.assertTrue(menu2.getCarried().getCount() == 64, "Reopened menu pickup failed");
        helper.assertTrue(ports.get(3).read().amount() == 5_000_000 - 128, "Reopened menu second pickup not conserved");
        menu2.removed(player);
        helper.assertTrue(menu2.getCarried().isEmpty()
                && ports.get(3).read().amount() + player.getInventory().countItem(Items.GOLD_INGOT) == 5_000_000,
                "Reopened menu lifecycle did not conserve machine plus player resources");
        helper.succeed();
    }
    @net.minecraft.gametest.framework.GameTest(template = "empty")
    public static void moveRegionPreservesLogicalOutput(net.minecraft.gametest.framework.GameTestHelper helper) {
        var pos = new net.minecraft.core.BlockPos(1, 1, 1);
        helper.setBlock(pos, appeng.core.definitions.AEBlocks.INSCRIBER.block());
        var machine = (appeng.blockentity.misc.InscriberBlockEntity) helper.getBlockEntity(pos);
        var ports = moakiee.ae2oc.compat.ae2.ManagedItemStorages.slots(machine.getInternalInventory());
        ports.get(3).write(new moakiee.ae2oc.api.ResourceAmount<>(appeng.api.stacks.AEItemKey.of(net.minecraft.world.item.Items.IRON_INGOT), 1000000));
        var player = new net.minecraft.server.level.ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "review-region"));
        player.connection = new net.minecraft.server.network.ServerGamePacketListenerImpl(helper.getLevel().getServer(),
                new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND), player);
        var menu = new appeng.menu.implementations.InscriberMenu(1, player.getInventory(), machine);
        int index = -1;
        for (var slot : menu.slots) if (slot instanceof moakiee.ae2oc.client.LogicalMenuSlot logical && logical.amount() == 1000000) index = slot.index;
        menu.doAction(player, appeng.helpers.InventoryAction.MOVE_REGION, index, 0);
        int actual = 0;
        int wrappers = 0;
        for (var stack : player.getInventory().items) {
            if (stack.is(net.minecraft.world.item.Items.IRON_INGOT)) actual += stack.getCount();
            if (appeng.api.stacks.GenericStack.isWrapped(stack)) wrappers++;
        }
        long remaining = ports.get(3).read() == null ? 0 : ports.get(3).read().amount();
        helper.assertTrue(wrappers == 0 && remaining + actual == 1000000,
                "MOVE_REGION ledger: remaining=" + remaining + ", realItems=" + actual + ", wrappers=" + wrappers);
        helper.assertTrue(actual == 64, "MOVE_REGION did not transfer a legal stack");
        for (int i = 0; i < player.getInventory().items.size(); i++)
            player.getInventory().items.set(i, new net.minecraft.world.item.ItemStack(Items.STONE, 64));
        player.getInventory().items.set(0, new net.minecraft.world.item.ItemStack(Items.IRON_INGOT, 63));
        menu.quickMoveStack(player, index);
        helper.assertTrue(ports.get(3).read().amount() == remaining - 1
                        && player.getInventory().items.get(0).getCount() == 64,
                "Partial direct quick-move did not restore rejected output");
        menu.doAction(player, appeng.helpers.InventoryAction.MOVE_REGION, index, 0);
        helper.assertTrue(ports.get(3).read().amount() == remaining - 1, "Full inventory lost output");
        player.getInventory().clearContent();
        var outputSlot = (moakiee.ae2oc.client.LogicalMenuSlot) menu.getSlot(index);
        outputSlot.setSlotEnabled(false);
        menu.doAction(player, appeng.helpers.InventoryAction.MOVE_REGION, index, 0);
        helper.assertTrue(ports.get(3).read().amount() == remaining - 1 && player.getInventory().isEmpty(),
                "MOVE_REGION extracted from a disabled slot");
        outputSlot.setSlotEnabled(true);
        player.getInventory().items.set(0, new net.minecraft.world.item.ItemStack(Items.GOLD_INGOT, 32));
        int playerIndex = -1;
        for (var slot : menu.slots) if (slot.container == player.getInventory() && slot.getSlotIndex() == 0) playerIndex = slot.index;
        helper.assertTrue(playerIndex >= 0, "Player source slot missing");
        menu.doAction(player, appeng.helpers.InventoryAction.MOVE_REGION, playerIndex, 0);
        helper.assertTrue(ports.get(2).read() != null && ports.get(2).read().amount() == 32 && player.getInventory().isEmpty(),
                "Player MOVE_REGION did not use logical insertion");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void benchmarkRejectsMissingProduction(GameTestHelper helper) {
        var processing = new MachinePerformanceBenchmark.ScenarioSpec("test", 2, MachinePerformanceBenchmark.LoadType.PROCESSING, 100);
        MachinePerformanceBenchmark.validateProduction(processing, new long[]{40, 40}, 5, 250);
        var idle = new MachinePerformanceBenchmark.ScenarioSpec("idle", 2, MachinePerformanceBenchmark.LoadType.IDLE, 100);
        MachinePerformanceBenchmark.validateProduction(idle, new long[]{0, 0}, -1, -1);
        var blocked = new MachinePerformanceBenchmark.ScenarioSpec("blocked", 2, MachinePerformanceBenchmark.LoadType.BLOCKED, 100);
        MachinePerformanceBenchmark.validateProduction(blocked, new long[]{0, 0}, -1, -1);
        var pos = new net.minecraft.core.BlockPos(1, 1, 1);
        helper.setBlock(pos, appeng.core.definitions.AEBlocks.INSCRIBER.block());
        var machine = (appeng.blockentity.misc.InscriberBlockEntity) helper.getBlockEntity(pos);
        var output = moakiee.ae2oc.compat.ae2.ManagedItemStorages.slots(machine.getInternalInventory()).get(3);
        MachinePerformanceBenchmark.observeOutput(idle, machine);
        output.write(new ResourceAmount<>(AEItemKey.of(Items.DIRT), 64));
        MachinePerformanceBenchmark.observeOutput(blocked, machine);
        output.write(new ResourceAmount<>(AEItemKey.of(Items.GOLD_INGOT), 1));
        var max = new MachinePerformanceBenchmark.ScenarioSpec("max", 2, MachinePerformanceBenchmark.LoadType.MAX_PARALLEL, 100);
        Runnable[] invalid = {
                () -> MachinePerformanceBenchmark.observeOutput(idle, machine),
                () -> MachinePerformanceBenchmark.observeOutput(blocked, machine),
                () -> MachinePerformanceBenchmark.observeOutput(processing, machine),
                () -> { output.write(null); MachinePerformanceBenchmark.observeOutput(blocked, machine); },
                () -> { output.write(new ResourceAmount<>(AEItemKey.of(Items.DIRT), 63));
                    MachinePerformanceBenchmark.observeOutput(blocked, machine); },
                () -> MachinePerformanceBenchmark.validateProduction(processing, new long[]{0, 0}, -1, -1),
                () -> MachinePerformanceBenchmark.validateProduction(processing, new long[]{40, 0}, 5, 250),
                () -> MachinePerformanceBenchmark.validateProduction(max, new long[]{40, 0}, 5, 250),
                () -> MachinePerformanceBenchmark.validateProduction(processing, new long[]{40}, 5, 250),
                () -> MachinePerformanceBenchmark.validateProduction(processing, new long[]{40, 40}, 0, 250),
                () -> MachinePerformanceBenchmark.validateProduction(processing, new long[]{40, 40}, 101, 250),
                () -> MachinePerformanceBenchmark.validateProduction(processing, new long[]{40, 40}, 5, Double.NaN),
                () -> MachinePerformanceBenchmark.validateProduction(idle, new long[]{1, 0}, -1, -1)
        };
        for (var check : invalid) {
            boolean rejected = false;
            try { check.run(); } catch (IllegalStateException expected) { rejected = true; }
            helper.assertTrue(rejected, "Benchmark accepted an incomplete or invalid production scenario");
        }
        helper.succeed();
    }
}
