package com.typeomega.qa.perf.factory;

import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ForcedChunksSavedData;
import net.minecraftforge.fml.ModList;

import com.typeomega.qa.OmegaQA;

import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * Deterministic benchmark factory builder and validator for {@code /omegaqa bench factory <profile> <seed>}.
 * Target proportions: 40% standalone single-blocks, 15% chained single-blocks, 12% multiblocks,
 * 16% power generation/storage/transformers, 17% logistics (AE2, pipes, covers).
 */
public final class FactoryBuilder {

    private static final int BASE_Y = 140;

    private FactoryBuilder() {}

    public static String build(ServerLevel level, FactoryProfile profile, long seed) {
        Random rng = new Random(seed);
        RecipeCatalog catalog = RecipeCatalog.build(level);
        FactorySavedData data = FactorySavedData.get(level);
        BlockPos viewAnchor = new BlockPos(12, BASE_Y + 18, -28);
        data.reset(profile.id(), seed, viewAnchor);

        int[] logisticsCounter = { 0 };
        int[] powerCounter = { 0 };

        int ae2StoredTypes = 0;
        BlockPos ae2DrivePos = null;
        if (ModList.get().isLoaded("ae2")) {
            Ae2FactorySection.Result ae2 = Ae2FactorySection.build(level, new BlockPos(0, BASE_Y, -20), profile);
            logisticsCounter[0] += ae2.blocksPlaced();
            ae2StoredTypes = ae2.storedTypesTarget();
            ae2DrivePos = ae2.drivePos();
        }

        int singlePlaced = SingleBlockFactorySection.placeStandaloneSector(level, new BlockPos(0, BASE_Y, 16),
                profile, catalog, rng, data, powerCounter, logisticsCounter);
        int chainedPlaced = SingleBlockFactorySection.placeChainedSector(level, new BlockPos(0, BASE_Y, -140),
                profile, catalog, data, powerCounter, logisticsCounter);

        int[] multiLogistics = { 0 };
        int multiPlaced = MultiblockFactorySection.placeAll(level, new BlockPos(220, BASE_Y, 0),
                profile.multiblockCount(), catalog, rng, data, multiLogistics);
        logisticsCounter[0] += multiLogistics[0];

        SingleBlockFactorySection.fillRemainingPower(level, new BlockPos(-120, BASE_Y, 16),
                profile.powerCount() - powerCounter[0], catalog, powerCounter);
        SingleBlockFactorySection.fillRemainingLogistics(level, new BlockPos(-120, BASE_Y, -140),
                profile.logisticsCount() - logisticsCounter[0], logisticsCounter);

        data.setCounts(singlePlaced, chainedPlaced, multiPlaced, powerCounter[0], logisticsCounter[0], ae2StoredTypes);
        String summary = String.format(Locale.ROOT,
                "BENCH factory profile=%s seed=%d total=%d single=%d chained=%d multi=%d power=%d logistics=%d ae2_types=%d anchor=%d,%d,%d",
                profile.id(), seed, data.totalUnits(), singlePlaced, chainedPlaced, multiPlaced,
                powerCounter[0], logisticsCounter[0], ae2StoredTypes,
                viewAnchor.getX(), viewAnchor.getY(), viewAnchor.getZ());
        if (ae2DrivePos != null) {
            OmegaQA.LOGGER.info("BENCH ae2_drive={},{},{}", ae2DrivePos.getX(), ae2DrivePos.getY(),
                    ae2DrivePos.getZ());
        }
        // EN: Vanilla setChunkForced() calls setDirty(changed), so forcing an already forced chunk last clears the flag
        // and the whole forced list is not saved. The 600-multiblock reference world reloaded with no forced
        // chunks and 3.76% of its machines working; mark the list dirty once the factory is built.
        // PT: O setChunkForced() do vanilla chama setDirty(changed), então forçar por último um chunk já forçado limpa
        // a
        // marca e a lista inteira não é salva. O mundo de referência com 600 multiblocos recarregava sem chunks
        // forçados e com 3,76% das máquinas trabalhando; marcar a lista depois de montar a fábrica.
        // ZH: 原版 setChunkForced() 调用 setDirty(changed)，最后一次强制加载已强制的区块会清除脏标记，整个强制列表
        // 就不会被保存。600 个多方块的参考世界重新加载后没有强制区块，只有 3.76% 的机器在工作；
        // 因此在工厂搭建完成后标记该列表为脏。
        ForcedChunksSavedData forced = level.getDataStorage().get(ForcedChunksSavedData::load, "chunks");
        if (forced != null) forced.setDirty();
        OmegaQA.LOGGER.info(summary);
        return summary;
    }

    public static double validate(ServerLevel level) {
        FactorySavedData data = FactorySavedData.get(level);
        if (data.machines().isEmpty()) {
            OmegaQA.LOGGER.warn("BENCH validate total=0 working=0 pct=0.00 (no factory built)");
            return 0.0;
        }
        Map<String, int[]> byType = new TreeMap<>();
        int total = 0;
        int working = 0;
        java.util.Set<String> loggedSingles = new java.util.HashSet<>();
        java.util.Set<String> loggedMultis = new java.util.HashSet<>();
        for (FactorySavedData.MachineEntry entry : data.machines()) {
            BlockPos pos = entry.pos();
            level.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, true);
            level.getChunk(pos);
            total++;
            boolean active = false;
            MetaMachine mm = MachineSetupHelper.getMetaMachine(level, pos);
            if (mm instanceof IRecipeLogicMachine rlm) {
                RecipeLogic rl = rlm.getRecipeLogic();
                active = rl.isWorking() || rl.getStatus() == RecipeLogic.Status.WORKING || rlm.isActive();
                if (!active && rlm instanceof com.gregtechceu.gtceu.api.machine.WorkableTieredMachine wt &&
                        loggedSingles.size() < 10 && loggedSingles.add(entry.typeId())) {
                    var inItems = new java.util.ArrayList<String>();
                    for (int s = 0; s < wt.importItems.getSlots(); s++) {
                        var st = wt.importItems.getStackInSlot(s);
                        if (!st.isEmpty()) inItems.add(st.getCount() + "x" + st.getItem());
                    }
                    var inFluids = new java.util.ArrayList<String>();
                    for (int t = 0; t < wt.importFluids.getTanks(); t++) {
                        var fs = wt.importFluids.getFluidInTank(t);
                        if (!fs.isEmpty()) inFluids.add(fs.getAmount() + " " +
                                net.minecraftforge.registries.ForgeRegistries.FLUIDS.getKey(fs.getFluid()));
                    }
                    String circ = wt instanceof com.gregtechceu.gtceu.api.machine.SimpleTieredMachine st ?
                            st.getCircuitInventory().getStackInSlot(0).toString() : "n/a";
                    OmegaQA.LOGGER.info(
                            "BENCH non_working type={} cat={} pos={} status={} eu={} circ={} inItems={} inFluids={} last={} reasons={}",
                            entry.typeId(), entry.category(), pos, rl.getStatus(),
                            wt.energyContainer.getEnergyStored(), circ, inItems, inFluids,
                            rl.getLastRecipe() == null ? "null" : rl.getLastRecipe().id, rl.getFailureReasons());
                } else if (!active &&
                        rlm instanceof com.gregtechceu.gtceu.api.machine.multiblock.WorkableElectricMultiblockMachine mb &&
                        loggedMultis.size() < 15 && loggedMultis.add(entry.typeId())) {
                            long eu = mb.getEnergyContainer() == null ? -1 : mb.getEnergyContainer().getEnergyStored();
                            OmegaQA.LOGGER.info(
                                    "BENCH non_working_multi type={} pos={} formed={} status={} eu={} last={} reasons={}",
                                    entry.typeId(), pos, mb.isFormed(), rl.getStatus(), eu,
                                    rl.getLastRecipe() == null ? "null" : rl.getLastRecipe().id,
                                    rl.getFailureReasons());
                        }
            }
            if (active) working++;
            int[] pair = byType.computeIfAbsent(entry.typeId(), k -> new int[2]);
            pair[0]++;
            if (active) pair[1]++;
        }
        for (var e : byType.entrySet()) {
            int[] p = e.getValue();
            OmegaQA.LOGGER.info("BENCH validate_type type={} working={}/{}", e.getKey(), p[1], p[0]);
        }
        if (ModList.get().isLoaded("ae2")) {
            BlockPos drivePos = new BlockPos(0, BASE_Y + 2, -20);
            level.setChunkForced(drivePos.getX() >> 4, drivePos.getZ() >> 4, true);
            level.getChunk(drivePos);
            OmegaQA.LOGGER.info("BENCH {}", Ae2FactorySection.summary(level, drivePos));
        }
        double pct = total > 0 ? (working * 100.0 / total) : 0.0;
        OmegaQA.LOGGER.info(String.format(Locale.ROOT,
                "BENCH validate profile=%s seed=%d total=%d working=%d pct=%.2f units=%d",
                data.profile(), data.seed(), total, working, pct, data.totalUnits()));
        return pct;
    }
}
