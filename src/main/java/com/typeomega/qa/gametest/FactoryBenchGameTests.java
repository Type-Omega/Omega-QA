package com.typeomega.qa.gametest;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import com.typeomega.qa.OmegaQA;
import com.typeomega.qa.perf.factory.FactoryBuilder;
import com.typeomega.qa.perf.factory.FactoryProfile;
import com.typeomega.qa.perf.factory.FactorySavedData;
import com.typeomega.qa.perf.factory.MultiblockFactorySection;
import com.typeomega.qa.perf.factory.RecipeCatalog;
import com.typeomega.qa.report.GameTestTimings;

/**
 * Checks {@code /omegaqa bench factory}, recipe/multiblock discovery, and active machine validation.
 */
@PrefixGameTestTemplate(false)
@GameTestHolder(OmegaQA.MOD_ID)
public final class FactoryBenchGameTests {

    private FactoryBenchGameTests() {}

    @GameTest(template = "qa_empty_5x5", timeoutTicks = 40)
    public static void factoryCatalogCoversGtceuMachinesAndMultiblocks(GameTestHelper h) {
        RecipeCatalog catalog = RecipeCatalog.build(h.getLevel());
        int families = catalog.activeSingleBlockFamilies().size() + catalog.activeGeneratorFamilies().size();
        OmegaQA.LOGGER.info("Catalog families ({}): single={}, gen={}", families,
                catalog.activeSingleBlockFamilies(), catalog.activeGeneratorFamilies());
        h.assertTrue(families >= 34, "expected >= 34 active single-block+generator families, got " + families);
        h.assertTrue(!catalog.buildChainTemplates(10).isEmpty(), "expected at least 1 real recipe chain template");

        var multis = MultiblockFactorySection.collectCandidates(catalog);
        var ids = multis.stream().map(m -> m.getId().toString()).toList();
        h.assertTrue(ids.contains("gtceu:electric_blast_furnace"), "EBF missing from multiblock candidates");
        h.assertTrue(ids.contains("gtceu:distillation_tower"), "DT missing from multiblock candidates");
        h.assertTrue(ids.contains("gtceu:large_chemical_reactor"), "LCR missing from multiblock candidates");
        h.assertTrue(ids.contains("gtceu:pyrolyse_oven"), "Pyrolyse Oven missing from multiblock candidates");
        h.succeed();
    }

    @GameTest(template = "qa_empty_5x5", batch = GameTestTimings.HEAVY_BATCH, timeoutTicks = 400)
    public static void factoryCommandBuildsSmallProfileAndReachesWorkingThreshold(GameTestHelper h) {
        var server = h.getLevel().getServer();
        var src = server.createCommandSourceStack();
        int built = server.getCommands().performPrefixedCommand(src, "omegaqa bench factory small 4242");
        h.assertTrue(built == 1, "bench factory small command failed");

        FactorySavedData data = FactorySavedData.get(h.getLevel());
        h.assertTrue(data.profile().equals("small") && data.seed() == 4242L, "SavedData did not record profile/seed");
        h.assertTrue(data.singleBlockCount() == FactoryProfile.SMALL.singleBlockCount(),
                "single-block count mismatch: " + data.singleBlockCount());
        h.assertTrue(data.chainedCount() == FactoryProfile.SMALL.chainedCount(),
                "chained count mismatch: " + data.chainedCount());
        h.assertTrue(data.multiblockCount() == FactoryProfile.SMALL.multiblockCount(),
                "multiblock count mismatch: " + data.multiblockCount());

        h.runAfterDelay(40, () -> {
            double pct = FactoryBuilder.validate(h.getLevel());
            h.assertTrue(pct >= 95.0, "expected >= 95% working machines, got " + pct + "%");
            h.succeed();
        });
    }
}
