package com.typeomega.qa.perf.factory;

import com.gregtechceu.gtceu.api.GTValues;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity;
import com.gregtechceu.gtceu.api.machine.MachineDefinition;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.machine.MultiblockMachineDefinition;
import com.gregtechceu.gtceu.api.machine.feature.IVoidable;
import com.gregtechceu.gtceu.api.machine.feature.multiblock.IMaintenanceMachine;
import com.gregtechceu.gtceu.api.machine.feature.multiblock.IMultiPart;
import com.gregtechceu.gtceu.api.machine.multiblock.CoilWorkableElectricMultiblockMachine;
import com.gregtechceu.gtceu.api.machine.multiblock.WorkableElectricMultiblockMachine;
import com.gregtechceu.gtceu.api.recipe.ActionResult;
import com.gregtechceu.gtceu.api.recipe.RecipeHelper;
import com.gregtechceu.gtceu.api.registry.GTRegistries;
import com.gregtechceu.gtceu.common.data.GTMachines;
import com.gregtechceu.gtceu.common.item.IntCircuitBehaviour;
import com.gregtechceu.gtceu.common.machine.multiblock.part.EnergyHatchPartMachine;
import com.gregtechceu.gtceu.common.machine.multiblock.part.FluidHatchPartMachine;
import com.gregtechceu.gtceu.common.machine.multiblock.part.ItemBusPartMachine;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;

import com.typeomega.qa.OmegaQA;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Places and configures GTCEu, GTNA, and TypeOmegaCore multiblocks (including parallel/thread hatches
 * and multi-recipe inputs) for {@code /omegaqa bench factory}.
 */
public final class MultiblockFactorySection {

    private MultiblockFactorySection() {}

    public static List<MultiblockMachineDefinition> collectCandidates(RecipeCatalog catalog) {
        return MultiblockCandidates.collect(catalog);
    }

    public static int placeAll(ServerLevel level, BlockPos origin, int targetCount, RecipeCatalog catalog,
                               Random rng, FactorySavedData data, int[] logisticsCounter) {
        List<MultiblockMachineDefinition> candidates = collectCandidates(catalog);
        if (candidates.isEmpty()) return 0;

        // EN: Prefer EV (4x) parallel hatch so large multiblocks don't brown out EU on ZPM hatches.
        // PT: Preferir parallel hatch EV (4x) para evitar falta de energia nos multiblocos em hatches ZPM.
        // ZH: 优先使用 EV（4x）并行仓，避免大型多方块在 ZPM 能源仓下因功耗过高断电。
        MachineDefinition parallelHatch = firstMachine("gtceu:ev_parallel_hatch", "gtceu:iv_parallel_hatch",
                "gtna:ev_parallel_hatch", "gtna:iv_parallel_hatch");
        MachineDefinition threadHatch = firstMachine("gtna:iv_thread_hatch", "gtna:ev_thread_hatch",
                "gtna:zpm_thread_hatch");
        MachineDefinition autoMaint = GTMachines.AUTO_MAINTENANCE_HATCH;

        int placedCount = 0;
        int cols = 10;
        int cellStep = 22;
        int cursor = 0;
        int attempts = 0;
        int maxAttempts = targetCount * 4;

        while (placedCount < targetCount && attempts < maxAttempts) {
            MultiblockMachineDefinition def = candidates.get(cursor % candidates.size());
            cursor++;
            attempts++;

            int col = placedCount % cols;
            int row = placedCount / cols;
            BlockPos site = origin.offset(col * cellStep, 0, row * cellStep);

            if (placeOne(level, site, def, catalog, rng, parallelHatch, threadHatch, autoMaint, data,
                    logisticsCounter)) {
                placedCount++;
            }
        }
        OmegaQA.LOGGER.info("BENCH multiblocks placed={}/{} candidates={}", placedCount, targetCount,
                candidates.size());
        return placedCount;
    }

    private static boolean placeOne(ServerLevel level, BlockPos site, MultiblockMachineDefinition def,
                                    RecipeCatalog catalog, Random rng, MachineDefinition parallelHatch,
                                    MachineDefinition threadHatch, MachineDefinition autoMaint,
                                    FactorySavedData data, int[] logisticsCounter) {
        var shape = def.getMatchingShapes().get(0).getBlocks();
        forceChunksForBox(level, site, shape.length + 4, shape[0][0].length + 4);
        clearBox(level, site, shape.length, shape[0].length, shape[0][0].length);

        List<BlockPos> casingCandidates = new ArrayList<>();
        WorkableElectricMultiblockMachine controller = null;
        BlockPos controllerPos = null;

        for (int x = 0; x < shape.length; x++) {
            for (int y = 0; y < shape[x].length; y++) {
                for (int z = 0; z < shape[x][y].length; z++) {
                    var info = shape[x][y][z];
                    if (info == null || info.getBlockState().isAir()) continue;
                    BlockPos pos = site.offset(x, y, z);
                    BlockState state = info.getBlockState();
                    level.setBlockAndUpdate(pos, state);
                    if (state.is(def.getBlock()) &&
                            level.getBlockEntity(pos) instanceof IMachineBlockEntity be &&
                            be.getMetaMachine() instanceof WorkableElectricMultiblockMachine m) {
                        controller = m;
                        controllerPos = pos;
                    } else if (level.getBlockEntity(pos) == null) {
                        casingCandidates.add(pos);
                    }
                }
            }
        }
        if (controller == null || !controller.checkPatternWithLock()) {
            var err = controller == null ? "null controller" : String.valueOf(controller.getMultiblockState().error);
            OmegaQA.LOGGER.debug("Multiblock {} failed initial form: {}", def.getId(), err);
            clearBox(level, site, shape.length, shape[0].length, shape[0][0].length);
            return false;
        }
        // EN: checkPatternWithLock() validates blocks without populating parts; onStructureFormed() registers parts.
        // PT: checkPatternWithLock() valida os blocos sem popular parts; onStructureFormed() registra as partes.
        // ZH: checkPatternWithLock() 仅校验结构而不填充部件；onStructureFormed() 才会注册所有部件。
        controller.onStructureFormed();

        // Fix maintenance & optionally upgrade to auto maintenance
        for (IMultiPart part : sortedParts(controller)) {
            if (part instanceof IMaintenanceMachine maint) {
                maint.setMaintenanceProblems(IMaintenanceMachine.NO_PROBLEMS);
                maint.setTaped(true);
                if (autoMaint != null && maint instanceof MetaMachine mm) {
                    BlockPos mp = mm.getPos();
                    BlockState prev = level.getBlockState(mp);
                    level.setBlockAndUpdate(mp, autoMaint.getBlock().defaultBlockState());
                    if (!controller.checkPatternWithLock()) {
                        level.setBlockAndUpdate(mp, prev);
                        controller.checkPatternWithLock();
                    }
                    controller.onStructureFormed();
                }
            }
        }

        // Upgrade low-tier energy/item/fluid hatches so parallel recipes never brown out or lack input slots
        MachineDefinition[] energyTargets = new MachineDefinition[] {
                GTMachines.ENERGY_INPUT_HATCH_16A[GTValues.ZPM],
                GTMachines.ENERGY_INPUT_HATCH_4A[GTValues.ZPM],
                GTMachines.ENERGY_INPUT_HATCH[GTValues.ZPM],
                GTMachines.ENERGY_INPUT_HATCH[GTValues.IV]
        };
        MachineDefinition[] itemTargets = new MachineDefinition[] { GTMachines.ITEM_IMPORT_BUS[GTValues.IV] };
        MachineDefinition[] fluidTargets = new MachineDefinition[] { GTMachines.FLUID_IMPORT_HATCH[GTValues.IV] };
        for (IMultiPart part : sortedParts(controller)) {
            if (part instanceof EnergyHatchPartMachine eh && eh.energyContainer.getHandlerIO() == IO.IN) {
                tryUpgradePart(level, controller, eh.getPos(), energyTargets);
            } else if (part instanceof ItemBusPartMachine bus && bus.getInventory().getHandlerIO() == IO.IN &&
                    bus.getTier() < GTValues.IV) {
                        tryUpgradePart(level, controller, bus.getPos(), itemTargets);
                    } else
                if (part instanceof FluidHatchPartMachine fh && fh.tank.getHandlerIO() == IO.IN &&
                        fh.getTier() < GTValues.IV) {
                            tryUpgradePart(level, controller, fh.getPos(), fluidTargets);
                        }
        }
        if (controller.getParts().stream().noneMatch(p -> p instanceof EnergyHatchPartMachine eh &&
                eh.energyContainer.getHandlerIO() == IO.IN)) {
            MachineDefinition hatch = energyTargets[0] != null ? energyTargets[0] : energyTargets[3];
            tryInstallHatch(level, controller, casingCandidates, hatch);
        }
        if (controller.getParts().stream().noneMatch(p -> p instanceof ItemBusPartMachine b &&
                b.getInventory().getHandlerIO() == IO.IN)) {
            tryInstallHatch(level, controller, casingCandidates, GTMachines.ITEM_IMPORT_BUS[GTValues.IV]);
        }
        long fluidInCount = controller.getParts().stream().filter(p -> p instanceof FluidHatchPartMachine f &&
                f.tank.getHandlerIO() == IO.IN).count();
        while (fluidInCount < 2) {
            int before = controller.getParts().size();
            tryInstallHatch(level, controller, casingCandidates, GTMachines.FLUID_IMPORT_HATCH[GTValues.IV]);
            long after = controller.getParts().stream().filter(p -> p instanceof FluidHatchPartMachine f &&
                    f.tank.getHandlerIO() == IO.IN).count();
            if (after <= fluidInCount || controller.getParts().size() < before) break;
            fluidInCount = after;
        }

        // Try adding Parallel Hatch and Thread Hatch on casing slots
        if (parallelHatch != null) {
            tryInstallHatch(level, controller, casingCandidates, parallelHatch);
        }
        if (threadHatch != null) {
            tryInstallHatch(level, controller, casingCandidates, threadHatch);
        }

        // Determine coil temperature and available input buses/hatches
        int coilTemp = controller instanceof CoilWorkableElectricMultiblockMachine coil ?
                coil.getCoilType().getCoilTemperature() : 5400;
        List<ItemBusPartMachine> itemInBuses = new ArrayList<>();
        List<FluidHatchPartMachine> fluidInHatches = new ArrayList<>();
        List<EnergyHatchPartMachine> energyHatches = new ArrayList<>();
        for (IMultiPart part : sortedParts(controller)) {
            if (part instanceof ItemBusPartMachine bus && bus.getInventory().getHandlerIO() == IO.IN) {
                itemInBuses.add(bus);
            } else if (part instanceof FluidHatchPartMachine hatch && hatch.tank.getHandlerIO() == IO.IN) {
                fluidInHatches.add(hatch);
            } else if (part instanceof EnergyHatchPartMachine eh &&
                    eh.energyContainer.getHandlerIO() == IO.IN) {
                        energyHatches.add(eh);
                    }
        }

        // Power energy hatches with Creative Energy
        int maxTier = Math.max(GTValues.IV, Math.min(GTValues.ZPM, controller.getTier()));
        for (EnergyHatchPartMachine eh : energyHatches) {
            BlockPos hp = eh.getPos();
            Direction outDir = findOpenNeighbor(level, hp);
            if (outDir != null) {
                eh.setFrontFacing(outDir);
                MachineSetupHelper.placeCreativeEnergy(level, hp.relative(outDir),
                        Math.min(GTValues.ZPM, Math.max(eh.getTier(), maxTier)), 16);
                logisticsCounter[0]++;
            }
            eh.energyContainer.setEnergyStored(eh.energyContainer.getEnergyCapacity());
        }

        // Filter specs that fit the formed buses/hatches; prefer single-item-input specs to avoid bus slot locking.
        List<RecipeCatalog.Spec> allSpecs = catalog.specsForMultiblock(def, maxTier, coilTemp);
        List<RecipeCatalog.Spec> simpleMatching = new ArrayList<>();
        List<RecipeCatalog.Spec> matching = new ArrayList<>();
        for (RecipeCatalog.Spec s : allSpecs) {
            if (!s.itemInputs().isEmpty() && itemInBuses.isEmpty()) continue;
            if (!s.fluidInputs().isEmpty() && s.fluidInputs().size() > fluidInHatches.size()) continue;
            matching.add(s);
            if (s.itemInputs().size() <= 1 && s.nonConsumedItems().isEmpty()) {
                simpleMatching.add(s);
            }
        }
        if (!simpleMatching.isEmpty()) matching = simpleMatching;
        if (matching.isEmpty()) {
            var partNames = controller.getParts().stream()
                    .map(p -> p.getClass().getSimpleName() + "@" + ((MetaMachine) p).getPos())
                    .toList();
            OmegaQA.LOGGER.info(
                    "Skipping multiblock {} (allSpecs={}, itemBuses={}, fluidHatches={}, candidates={}, parts={})",
                    def.getId(), allSpecs.size(), itemInBuses.size(), fluidInHatches.size(), casingCandidates.size(),
                    partNames);
            clearBox(level, site, shape.length, shape[0].length, shape[0][0].length);
            return false;
        }

        controller.setVoidingMode(IVoidable.VoidingMode.VOID_ITEMS_FLUIDS);
        boolean multiRecipe = controller.getClass().getSimpleName().contains("MultipleRecipes");
        int recipeCount = multiRecipe ? Math.min(3, matching.size()) : 1;
        int baseIdx = rng.nextInt(matching.size());
        Set<String> attachedSources = new LinkedHashSet<>();

        for (int r = 0; r < recipeCount; r++) {
            RecipeCatalog.Spec spec = matching.get((baseIdx + r) % matching.size());
            seedMultiblockSpec(level, spec, itemInBuses, fluidInHatches, attachedSources, logisticsCounter);
        }

        // EN: Only keep a multiblock whose seeded recipe really matches its parts. Some types (implosion compressor,
        // material press, wiremill...) formed and were fed but never started, which made the share of working
        // machines swing between 89% and 98% once the factory had more than the first few multiblock types.
        // PT: Só fica o multibloco cuja receita semeada bate de verdade com as partes. Alguns tipos (implosion
        // compressor, material press, wiremill...) formavam e eram alimentados, mas nunca começavam, e a parcela de
        // máquinas trabalhando oscilava entre 89% e 98% quando a fábrica passava dos primeiros tipos de multibloco.
        // ZH: 只保留注入配方与其部件真正匹配的多方块。某些类型（聚爆压缩机、压模机、线材轧机等）能成型并已供料，
        // 却从未启动，导致多方块种类较多时工作比例在 89% 到 98% 之间波动。
        RecipeCatalog.Spec seeded = matching.get(baseIdx % matching.size());
        ActionResult match = RecipeHelper.matchRecipe(controller, seeded.recipe());
        if (!match.isSuccess()) {
            OmegaQA.LOGGER.info("BENCH multiblock_skip type={} recipe={} reason={}", def.getId(), seeded.recipe().id,
                    match.reason() == null ? "none" : match.reason().getString());
            clearBox(level, site, shape.length, shape[0].length, shape[0][0].length);
            return false;
        }

        data.addMachine(controllerPos, "multiblock", def.getId().toString());
        FactoryRefill.record(data, itemInBuses, fluidInHatches);
        return true;
    }

    // EN: getParts() has no fixed order, so the first bus (the one seeded and fed) changed between builds of the same
    // seed. Sorting by position makes every build of a seed the same.
    // PT: getParts() não tem ordem fixa, então o primeiro bus (o semeado e alimentado) mudava entre montagens da
    // mesma seed. Ordenar pela posição deixa toda montagem de uma seed igual.
    // ZH: getParts() 没有固定顺序，同一种子的不同搭建中第一个总线（被注入和供料的那个）会变化。
    // 按位置排序使同一种子的每次搭建都相同。
    private static List<IMultiPart> sortedParts(WorkableElectricMultiblockMachine controller) {
        List<IMultiPart> parts = new ArrayList<>(controller.getParts());
        parts.sort(java.util.Comparator.comparingLong(p -> ((MetaMachine) p).getPos().asLong()));
        return parts;
    }

    private static void seedMultiblockSpec(ServerLevel level, RecipeCatalog.Spec spec,
                                           List<ItemBusPartMachine> itemBuses, List<FluidHatchPartMachine> fluidHatches,
                                           Set<String> attachedSources, int[] logisticsCounter) {
        if (!itemBuses.isEmpty()) {
            ItemBusPartMachine bus = itemBuses.get(0);
            if (spec.circuit() >= 0) {
                bus.getCircuitInventory().setStackInSlot(0, IntCircuitBehaviour.stack(spec.circuit()));
            }
            int slot = 0;
            for (ItemStack cat : spec.nonConsumedItems()) {
                if (slot < bus.getInventory().getSlots()) {
                    bus.getInventory().setStackInSlot(slot++, cat.copy());
                }
            }
            List<ItemStack> toFeed = new ArrayList<>();
            for (ItemStack in : spec.itemInputs()) {
                while (slot < bus.getInventory().getSlots() && !bus.getInventory().getStackInSlot(slot).isEmpty()) {
                    slot++;
                }
                if (slot < bus.getInventory().getSlots()) {
                    ItemStack copy = in.copy();
                    copy.setCount(Math.max(copy.getCount(), 64));
                    bus.getInventory().setStackInSlot(slot++, copy);
                }
                String key = "item:" + net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(in.getItem());
                if (attachedSources.add(key)) toFeed.add(in);
            }
            attachItemFeeders(level, bus, toFeed, logisticsCounter);
        }
        if (!fluidHatches.isEmpty()) {
            FluidHatchPartMachine primaryHatch = fluidHatches.get(0);
            List<FluidStack> toFeed = new ArrayList<>();
            int hatchIdx = 0;
            for (FluidStack fluid : spec.fluidInputs()) {
                FluidHatchPartMachine hatch = fluidHatches.get(hatchIdx % fluidHatches.size());
                hatchIdx++;
                FluidStack copy = fluid.copy();
                copy.setAmount(Math.max(copy.getAmount(), 32_000));
                hatch.tank.fill(copy, IFluidHandler.FluidAction.EXECUTE);
                String key = "fluid:" + net.minecraftforge.registries.ForgeRegistries.FLUIDS.getKey(fluid.getFluid());
                if (attachedSources.add(key)) {
                    Direction open = findOpenNeighbor(level, hatch.getPos(), hatch);
                    if (open != null && fluidHatches.size() >= spec.fluidInputs().size()) {
                        if (hatch.isFacingValid(open)) hatch.setFrontFacing(open);
                        MachineSetupHelper.placeCreativeTank(level, hatch.getPos().relative(open), open.getOpposite(),
                                fluid, 100_000);
                        logisticsCounter[0]++;
                    } else {
                        toFeed.add(fluid);
                    }
                }
            }
            if (!toFeed.isEmpty()) {
                attachFluidFeeders(level, primaryHatch, toFeed, logisticsCounter);
            }
        }
    }

    private static void attachItemFeeders(ServerLevel level, ItemBusPartMachine bus, List<ItemStack> items,
                                          int[] counter) {
        if (items.isEmpty()) return;
        BlockPos busPos = bus.getPos();
        Direction open = findOpenNeighbor(level, busPos, bus);
        if (open == null) return;
        if (bus.isFacingValid(open)) bus.setFrontFacing(open);
        if (items.size() == 1) {
            MachineSetupHelper.placeCreativeChest(level, busPos.relative(open), open.getOpposite(), items.get(0), 64);
            counter[0]++;
            return;
        }
        BlockPos pipePos = busPos.relative(open);
        MachineSetupHelper.placePipeConnected(level, pipePos, MachineSetupHelper.itemPipeBlock(GTValues.IV),
                open.getOpposite());
        var pipeBe = level
                .getBlockEntity(pipePos) instanceof com.gregtechceu.gtceu.api.blockentity.PipeBlockEntity<?, ?> p ?
                        p : null;
        int idx = 0;
        for (Direction side : Direction.values()) {
            if (side == open.getOpposite() || idx >= items.size()) continue;
            BlockPos np = pipePos.relative(side);
            if (level.isEmptyBlock(np)) {
                MachineSetupHelper.placeCreativeChest(level, np, side.getOpposite(), items.get(idx++), 64);
                if (pipeBe != null) pipeBe.setConnection(side, true, false);
                counter[0]++;
            }
        }
    }

    private static void attachFluidFeeders(ServerLevel level, FluidHatchPartMachine hatch, List<FluidStack> fluids,
                                           int[] counter) {
        if (fluids.isEmpty()) return;
        BlockPos hatchPos = hatch.getPos();
        Direction open = findOpenNeighbor(level, hatchPos, hatch);
        if (open == null) return;
        if (hatch.isFacingValid(open)) hatch.setFrontFacing(open);
        if (fluids.size() == 1) {
            MachineSetupHelper.placeCreativeTank(level, hatchPos.relative(open), open.getOpposite(), fluids.get(0),
                    100_000);
            counter[0]++;
            return;
        }
        BlockPos pipePos = hatchPos.relative(open);
        MachineSetupHelper.placePipeConnected(level, pipePos, MachineSetupHelper.fluidPipeBlock(GTValues.IV),
                open.getOpposite());
        var pipeBe = level
                .getBlockEntity(pipePos) instanceof com.gregtechceu.gtceu.api.blockentity.PipeBlockEntity<?, ?> p ?
                        p : null;
        int idx = 0;
        for (Direction side : Direction.values()) {
            if (side == open.getOpposite() || idx >= fluids.size()) continue;
            BlockPos np = pipePos.relative(side);
            if (level.isEmptyBlock(np)) {
                MachineSetupHelper.placeCreativeTank(level, np, side.getOpposite(), fluids.get(idx++), 100_000);
                if (pipeBe != null) pipeBe.setConnection(side, true, false);
                counter[0]++;
            }
        }
    }

    private static void tryUpgradePart(ServerLevel level, WorkableElectricMultiblockMachine controller,
                                       BlockPos pos, MachineDefinition[] candidates) {
        BlockState prev = level.getBlockState(pos);
        for (MachineDefinition cand : candidates) {
            if (cand == null) continue;
            level.setBlockAndUpdate(pos, cand.getBlock().defaultBlockState());
            if (controller.checkPatternWithLock()) {
                controller.onStructureFormed();
                return;
            }
        }
        level.setBlockAndUpdate(pos, prev);
        controller.checkPatternWithLock();
        controller.onStructureFormed();
    }

    private static void tryInstallHatch(ServerLevel level, WorkableElectricMultiblockMachine controller,
                                        List<BlockPos> candidates, MachineDefinition hatchDef) {
        for (BlockPos pos : candidates) {
            BlockState prev = level.getBlockState(pos);
            level.setBlockAndUpdate(pos, hatchDef.getBlock().defaultBlockState());
            if (controller.checkPatternWithLock()) {
                controller.onStructureFormed();
                return;
            }
            level.setBlockAndUpdate(pos, prev);
        }
        if (controller.checkPatternWithLock()) {
            controller.onStructureFormed();
        }
    }

    private static Direction findOpenNeighbor(ServerLevel level, BlockPos pos) {
        return findOpenNeighbor(level, pos, null);
    }

    private static Direction findOpenNeighbor(ServerLevel level, BlockPos pos, MetaMachine mm) {
        for (Direction dir : new Direction[] { Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST,
                Direction.UP, Direction.DOWN }) {
            if (mm != null && !mm.isFacingValid(dir)) continue;
            if (level.isEmptyBlock(pos.relative(dir))) return dir;
        }
        return null;
    }

    private static MachineDefinition firstMachine(String... ids) {
        for (String id : ids) {
            MachineDefinition def = GTRegistries.MACHINES.get(new ResourceLocation(id));
            if (def != null) return def;
        }
        return null;
    }

    private static void forceChunksForBox(ServerLevel level, BlockPos origin, int sizeX, int sizeZ) {
        int minCx = origin.getX() >> 4;
        int maxCx = (origin.getX() + sizeX) >> 4;
        int minCz = origin.getZ() >> 4;
        int maxCz = (origin.getZ() + sizeZ) >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                level.setChunkForced(cx, cz, true);
            }
        }
    }

    private static void clearBox(ServerLevel level, BlockPos origin, int sx, int sy, int sz) {
        for (int x = 0; x < sx; x++) {
            for (int y = 0; y < sy; y++) {
                for (int z = 0; z < sz; z++) {
                    level.removeBlock(origin.offset(x, y, z), false);
                }
            }
        }
    }
}
