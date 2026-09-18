package moakiee.ae2oc.platform.forge;

import moakiee.Ae2Overclocked;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** AdvancedAE reaction chamber scenarios. Skipped when the optional mod is absent. */
@GameTestHolder(Ae2Overclocked.MODID)
@PrefixGameTestTemplate(false)
public final class ReactionChamberGameTests {
    @GameTest(template = "empty", timeoutTicks = 160)
    public static void reactionChamberUpgradePreservesPaidEnergy(GameTestHelper helper) {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("advanced_ae")) { helper.succeed(); return; }
        AdvancedReactionRecipes.paidEnergyTakeover(helper);
    }

    @GameTest(template = "empty")
    public static void reactionChamberRestoredBatchUpdatesProgress(GameTestHelper helper) {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("advanced_ae")) { helper.succeed(); return; }
        AdvancedReactionRecipes.progressSync(helper);
    }

    @GameTest(template = "empty")
    public static void reactionChamberRemovedRecipeCannotStartAnotherBatch(GameTestHelper helper) {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("advanced_ae")) { helper.succeed(); return; }
        AdvancedReactionRecipes.removedRecipeCannotStartAnotherBatch(helper);
    }

    @GameTest(template = "empty", timeoutTicks = 3000)
    public static void reactionChamberItemRecipeMatrix(GameTestHelper helper) {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("advanced_ae")) { helper.succeed(); return; }
        AdvancedReactionRecipes.itemRecipeMatrix(helper, 0);
    }

    @GameTest(template = "empty", timeoutTicks = 2000)
    public static void reactionChamberFluidRecipeConservesTank(GameTestHelper helper) {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("advanced_ae")) { helper.succeed(); return; }
        AdvancedReactionRecipes.fluidRecipeConservation(helper);
    }

    @GameTest(template = "empty", timeoutTicks = 2000)
    public static void reactionChamberAutoExportConservesOverflow(GameTestHelper helper) {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("advanced_ae")) { helper.succeed(); return; }
        AdvancedReactionRecipes.autoExportConservation(helper);
    }

    @GameTest(template = "empty")
    public static void downgradedReactionChamberAutoExportConservesOverflow(GameTestHelper helper) {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("advanced_ae")) { helper.succeed(); return; }
        AdvancedReactionRecipes.downgradedAutoExportConservation(helper);
    }

    @GameTest(template = "empty")
    public static void reactionChamberDestructionReturnsTankAndBatchResources(GameTestHelper helper) {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("advanced_ae")) { helper.succeed(); return; }
        AdvancedReactionRecipes.destructionDrops(helper);
    }

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void reactionChamberRealDestructionReturnsVisibleAndOverflowResources(GameTestHelper helper) {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("advanced_ae")) { helper.succeed(); return; }
        AdvancedReactionRecipes.realDestructionDrops(helper);
    }
}
