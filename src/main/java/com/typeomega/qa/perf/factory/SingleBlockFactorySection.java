package com.typeomega.qa.perf.factory;

import com.gregtechceu.gtceu.api.GTValues;
import com.gregtechceu.gtceu.api.blockentity.PipeBlockEntity;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.machine.MachineDefinition;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.machine.SimpleTieredMachine;
import com.gregtechceu.gtceu.common.data.GTItems;
import com.gregtechceu.gtceu.common.data.GTMachines;
import com.gregtechceu.gtceu.common.machine.electric.BatteryBufferMachine;
import com.gregtechceu.gtceu.common.machine.electric.TransformerMachine;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Places standalone single-blocks (LV-ZPM across all active families), multi-step machine chains,
 * and transformer/generator/battery/pipe bays for {@code /omegaqa bench factory}.
 */
public final class SingleBlockFactorySection {

    private SingleBlockFactorySection() {}

    public static int placeStandaloneSector(ServerLevel level, BlockPos origin, FactoryProfile profile,
                                            RecipeCatalog catalog, Random rng, FactorySavedData data,
                                            int[] powerCounter, int[] logisticsCounter) {
        List<String> families = catalog.activeSingleBlockFamilies();
        if (families.isEmpty()) return 0;

        int target = profile.singleBlockCount();
        int placed = 0;
        int bayIdx = 0;
        int cols = 24;
        // EN: 4 machines cluster around 1 central cable block (UP, NORTH, SOUTH, EAST) so bay draw stays
        // <= 4A and IV/LuV/ZPM machines never brown out.
        // PT: 4 maquinas orbitam 1 cabo central (UP, NORTH, SOUTH, EAST) para manter o consumo <= 4A
        // e evitar falta de energia em IV/LuV/ZPM.
        // ZH: 4 台机器环绕 1 个中心线缆方块（上/北/南/东），使每组电流 <= 4A，防止 IV/LuV/ZPM 欠压。
        BlockPos[] offsets = {
                new BlockPos(0, 2, 0),
                new BlockPos(0, 1, -1),
                new BlockPos(0, 1, 1),
                new BlockPos(1, 1, 0)
        };
        Direction[][] inputDirs = {
                { Direction.UP, Direction.NORTH, Direction.SOUTH },
                { Direction.NORTH, Direction.DOWN, Direction.WEST },
                { Direction.SOUTH, Direction.DOWN, Direction.WEST },
                { Direction.EAST, Direction.NORTH, Direction.DOWN }
        };
        Direction[] frontDirs = { Direction.WEST, Direction.EAST, Direction.EAST, Direction.SOUTH };

        while (placed < target) {
            int bayCount = Math.min(4, target - placed);
            int bx = origin.getX() + (bayIdx % cols) * 8;
            int bz = origin.getZ() + (bayIdx / cols) * 8;
            BlockPos bayPos = new BlockPos(bx, origin.getY(), bz);
            forceChunks(level, bayPos, 6, 6);

            int tier = GTValues.LV + (bayIdx % 7);
            boolean useTransformerBay = (bayIdx % 4 == 0);
            boolean useGenerators = useTransformerBay && (bayIdx % 8 == 0) && tier <= GTValues.HV &&
                    powerCounter[0] + 3 <= profile.powerCount();

            BlockPos cablePos = bayPos.offset(0, 1, 0);
            if (useTransformerBay) {
                placeBayPower(level, bayPos, tier, useGenerators, catalog, powerCounter);
                Block cable = MachineSetupHelper.cableBlockForTier(tier);
                MachineSetupHelper.placePipeConnected(level, cablePos, cable,
                        Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST);
                logisticsCounter[0]++;
            } else {
                MachineSetupHelper.placeCreativeEnergy(level, cablePos, tier, 8);
                powerCounter[0]++;
            }

            for (int i = 0; i < bayCount; i++) {
                MachineDefinition def = null;
                for (int offset = 0; offset < families.size(); offset++) {
                    String family = families.get((placed + offset) % families.size());
                    MachineDefinition[] defs = catalog.singleBlockFamily(family);
                    if (defs != null && defs[tier] != null &&
                            !catalog.specsForSingleBlock(defs[tier], tier).isEmpty()) {
                        def = defs[tier];
                        break;
                    }
                }
                if (def == null) {
                    int famIdx = (placed + rng.nextInt(families.size())) % families.size();
                    def = pickTieredDef(catalog.singleBlockFamily(families.get(famIdx)), tier);
                }
                if (def == null) continue;

                int actualTier = def.getTier();
                List<RecipeCatalog.Spec> specs = catalog.specsForSingleBlock(def, actualTier);
                if (specs.isEmpty()) continue;

                boolean wantOc = (placed % 10) < 3 && actualTier >= GTValues.MV;
                RecipeCatalog.Spec spec = pickRecipe(specs, actualTier, wantOc, placed);

                BlockPos mPos = bayPos.offset(offsets[i]);
                if (actualTier != tier) {
                    mPos = bayPos.offset(i * 2 - 2, 4, 0);
                    MachineSetupHelper.placeCreativeEnergy(level, mPos.below(), actualTier, 4);
                }
                MachineSetupHelper.setFreshBlock(level, mPos, def.getBlock().defaultBlockState());
                MetaMachine mm = MachineSetupHelper.getMetaMachine(level, mPos);
                if (mm != null) {
                    if (mm instanceof SimpleTieredMachine st) {
                        st.setFrontFacing(frontDirs[i]);
                    }
                    if (def.getId().getPath().contains("rock_crusher")) {
                        MachineSetupHelper.setFreshBlock(level, mPos.relative(inputDirs[i][0]),
                                Blocks.WATER.defaultBlockState());
                        MachineSetupHelper.setFreshBlock(level, mPos.relative(inputDirs[i][1]),
                                Blocks.LAVA.defaultBlockState());
                    } else {
                        attachCreativeInputs(level, mPos, spec, inputDirs[i]);
                    }
                    MachineSetupHelper.seedMachineInputs(mm, spec, true);
                    data.addMachine(mPos, "singleblock", def.getId().toString());
                    placed++;
                }
            }
            bayIdx++;
        }
        return placed;
    }

    public static int placeChainedSector(ServerLevel level, BlockPos origin, FactoryProfile profile,
                                         RecipeCatalog catalog, FactorySavedData data,
                                         int[] powerCounter, int[] logisticsCounter) {
        List<RecipeCatalog.ChainTemplate> chains = catalog.buildChainTemplates(120);
        if (chains.isEmpty()) return 0;

        int target = profile.chainedCount();
        int placed = 0;
        int chainIdx = 0;
        int cols = 12;

        while (placed < target) {
            RecipeCatalog.ChainTemplate tpl = chains.get(chainIdx % chains.size());
            int stepCount = Math.min(tpl.steps().size(), target - placed);
            int cx = origin.getX() + (chainIdx % cols) * 10;
            int cz = origin.getZ() - (chainIdx / cols) * 6;
            BlockPos base = new BlockPos(cx, origin.getY(), cz);
            forceChunks(level, base, 8, 5);

            int maxStepTier = GTValues.LV;
            for (int s = 0; s < stepCount; s++) {
                maxStepTier = Math.max(maxStepTier, tpl.steps().get(s).machine().getTier());
            }
            int chainPowerTier = Math.min(GTValues.ZPM, maxStepTier + 1);
            MachineSetupHelper.placeCreativeEnergy(level, base.offset(-1, 1, 0), chainPowerTier, 16);
            powerCounter[0]++;
            Block chainCable = MachineSetupHelper.cableBlockForTier(chainPowerTier);

            for (int s = 0; s < stepCount; s++) {
                RecipeCatalog.ChainStep step = tpl.steps().get(s);
                int tier = step.machine().getTier();
                MachineDefinition def = step.machine();
                String path = def.getId().getPath();
                String fam = path.substring(GTValues.VN[tier].toLowerCase(Locale.ROOT).length() + 1);
                MachineDefinition[] famDefs = catalog.singleBlockFamily(fam);
                if (famDefs != null && famDefs[chainPowerTier] != null) {
                    def = famDefs[chainPowerTier];
                }
                int mTier = def.getTier();
                BlockPos mPos = base.offset(s * 2, 2, 0);
                // EN: Supply exact machine tier if family lacked chainPowerTier, else share chain cable trunk.
                // PT: Usa energia dedicada se faltar o tier na família; senão compartilha o cabo da cadeia.
                // ZH: 若该家族缺对应等级则单独供电，否则共用产线线缆主干。
                if (mTier != chainPowerTier) {
                    MachineSetupHelper.placeCreativeEnergy(level, mPos.below(), mTier, 4);
                    powerCounter[0]++;
                } else {
                    MachineSetupHelper.placePipeConnected(level, base.offset(s * 2, 1, 0), chainCable,
                            Direction.UP, Direction.WEST, Direction.EAST);
                    if (s * 2 > 0) {
                        MachineSetupHelper.placePipeConnected(level, base.offset(s * 2 - 1, 1, 0), chainCable,
                                Direction.WEST, Direction.EAST);
                    }
                    logisticsCounter[0]++;
                }

                MachineSetupHelper.setFreshBlock(level, mPos, def.getBlock().defaultBlockState());
                MetaMachine mm = MachineSetupHelper.getMetaMachine(level, mPos);
                if (mm instanceof SimpleTieredMachine simple) {
                    simple.setFrontFacing(Direction.NORTH);
                    if (s == 0) {
                        attachCreativeInputs(level, mPos, step.spec(),
                                new Direction[] { Direction.UP, Direction.NORTH, Direction.SOUTH });
                    }
                    boolean isLast = (s == stepCount - 1);
                    MachineSetupHelper.seedMachineInputs(simple, step.spec(), true);
                    if (!isLast) {
                        simple.setOutputFacingItems(Direction.EAST);
                        simple.setAutoOutputItems(true);
                        MachineSetupHelper.attachConveyor(simple.getCoverContainer(), Direction.EAST, mTier,
                                IO.OUT, (s + chainIdx) % 2 == 1);
                        BlockPos pipePos = mPos.east();
                        MachineSetupHelper.placePipeConnected(level, pipePos,
                                MachineSetupHelper.itemPipeBlock(mTier), Direction.WEST, Direction.EAST);
                        logisticsCounter[0] += 2;
                    }
                    data.addMachine(mPos, "chained", def.getId().toString());
                    placed++;
                }
            }
            chainIdx++;
        }
        return placed;
    }

    public static void fillRemainingPower(ServerLevel level, BlockPos origin, int missing, RecipeCatalog catalog,
                                          int[] powerCounter) {
        if (missing <= 0) return;
        List<String> genFams = catalog.activeGeneratorFamilies();
        for (int idx = 0; idx < missing; idx++) {
            int gx = origin.getX() - (idx % 16) * 3;
            int gz = origin.getZ() + (idx / 16) * 3;
            BlockPos pos = new BlockPos(gx, origin.getY(), gz);
            forceChunks(level, pos, 3, 3);
            if (!genFams.isEmpty() && idx % 3 == 0) {
                String fam = genFams.get(idx % genFams.size());
                MachineDefinition genDef = catalog.generatorFamily(fam)[GTValues.MV];
                if (genDef != null) {
                    List<RecipeCatalog.Spec> specs = catalog.specsForSingleBlock(genDef, GTValues.MV);
                    if (!specs.isEmpty() && !specs.get(0).fluidInputs().isEmpty()) {
                        MachineSetupHelper.setFreshBlock(level, pos, genDef.getBlock().defaultBlockState());
                        MachineSetupHelper.seedMachineInputs(MachineSetupHelper.getMetaMachine(level, pos),
                                specs.get(0), false);
                        MachineSetupHelper.placeCreativeTank(level, pos.south(), Direction.NORTH,
                                specs.get(0).fluidInputs().get(0), 10_000);
                        powerCounter[0]++;
                        continue;
                    }
                }
            }
            MachineDefinition txDef = GTMachines.TRANSFORMER[GTValues.HV];
            if (txDef != null) {
                MachineSetupHelper.setFreshBlock(level, pos, txDef.getBlock().defaultBlockState());
            } else {
                MachineSetupHelper.placeCreativeEnergy(level, pos, GTValues.HV, 4);
            }
            powerCounter[0]++;
        }
    }

    public static void fillRemainingLogistics(ServerLevel level, BlockPos origin, int missing,
                                              int[] logisticsCounter) {
        if (missing <= 0) return;
        Block itemPipe = MachineSetupHelper.itemPipeBlock(GTValues.HV);
        Block fluidPipe = MachineSetupHelper.fluidPipeBlock(GTValues.HV);
        for (int i = 0; i < missing; i++) {
            int lx = origin.getX() - (i % 32) * 2;
            int lz = origin.getZ() - (i / 32) * 2;
            BlockPos pos = new BlockPos(lx, origin.getY(), lz);
            forceChunks(level, pos, 2, 2);
            Block pipe = (i % 2 == 0) ? itemPipe : fluidPipe;
            MachineSetupHelper.placePipeConnected(level, pos, pipe, Direction.NORTH, Direction.SOUTH);
            logisticsCounter[0]++;
        }
    }

    private static void placeBayPower(ServerLevel level, BlockPos bayPos, int tier, boolean useGenerators,
                                      RecipeCatalog catalog, int[] powerCounter) {
        int hvTier = Math.min(GTValues.UV, tier + 1);
        MachineDefinition txDef = GTMachines.TRANSFORMER[tier];
        BlockPos txPos = bayPos;
        BlockPos srcPos = bayPos.below();
        if (useGenerators && txDef != null && tier < GTValues.ZPM) {
            for (String fam : catalog.activeGeneratorFamilies()) {
                MachineDefinition[] defs = catalog.generatorFamily(fam);
                MachineDefinition genDef = defs != null ? defs[hvTier] : null;
                if (genDef == null) continue;
                List<RecipeCatalog.Spec> specs = catalog.specsForSingleBlock(genDef, hvTier);
                if (specs.isEmpty() || specs.get(0).fluidInputs().isEmpty()) continue;
                RecipeCatalog.Spec fuelSpec = specs.get(0);

                MachineSetupHelper.setFreshBlock(level, txPos, txDef.getBlock().defaultBlockState());
                if (MachineSetupHelper.getMetaMachine(level, txPos) instanceof TransformerMachine tx) {
                    tx.setFrontFacing(Direction.DOWN);
                    tx.setTransformUp(false);
                }
                MachineSetupHelper.setFreshBlock(level, srcPos, genDef.getBlock().defaultBlockState());
                MetaMachine gm = MachineSetupHelper.getMetaMachine(level, srcPos);
                if (gm != null) {
                    gm.setFrontFacing(Direction.UP);
                    MachineSetupHelper.seedMachineInputs(gm, fuelSpec, false);
                    MachineSetupHelper.placeCreativeTank(level, srcPos.south(), Direction.NORTH,
                            fuelSpec.fluidInputs().get(0), 20_000);
                }
                // EN: Add a second generator at cable tier to cover cable voltage loss across 4 machines.
                // PT: Adiciona um segundo gerador no tier do cabo para cobrir perda no cabo entre 4 máquinas.
                // ZH: 在线缆电压等级再加一台发电机，以弥补 4 台机器的线损。
                MachineDefinition sideGen = defs[tier];
                if (sideGen != null) {
                    BlockPos sidePos = bayPos.offset(-1, 1, 0);
                    MachineSetupHelper.setFreshBlock(level, sidePos, sideGen.getBlock().defaultBlockState());
                    MetaMachine sgm = MachineSetupHelper.getMetaMachine(level, sidePos);
                    if (sgm != null) {
                        sgm.setFrontFacing(Direction.EAST);
                        MachineSetupHelper.seedMachineInputs(sgm, fuelSpec, false);
                        MachineSetupHelper.placeCreativeTank(level, sidePos.west(), Direction.EAST,
                                fuelSpec.fluidInputs().get(0), 20_000);
                    }
                    powerCounter[0]++;
                }
                MachineDefinition bufDef = GTMachines.BATTERY_BUFFER_4[tier];
                if (bufDef != null) {
                    BlockPos bufPos = bayPos.offset(-1, 0, 1);
                    MachineSetupHelper.setFreshBlock(level, bufPos, bufDef.getBlock().defaultBlockState());
                    if (MachineSetupHelper.getMetaMachine(level, bufPos) instanceof BatteryBufferMachine buf) {
                        ItemStack bat = batteryForTier(tier);
                        for (int s = 0; s < 4; s++) buf.getBatteryInventory().setStackInSlot(s, bat.copy());
                        buf.setFrontFacing(Direction.WEST);
                    }
                    powerCounter[0] += 3;
                } else {
                    powerCounter[0] += 2;
                }
                return;
            }
        }
        if (txDef != null) {
            MachineSetupHelper.setFreshBlock(level, txPos, txDef.getBlock().defaultBlockState());
            if (MachineSetupHelper.getMetaMachine(level, txPos) instanceof TransformerMachine tx) {
                tx.setFrontFacing(Direction.DOWN);
                tx.setTransformUp(false);
            }
            MachineSetupHelper.placeCreativeEnergy(level, srcPos, hvTier, 4);
            powerCounter[0] += 2;
        } else {
            MachineSetupHelper.placeCreativeEnergy(level, txPos, tier, 4);
            powerCounter[0]++;
        }
    }

    private static void attachCreativeInputs(ServerLevel level, BlockPos mPos, RecipeCatalog.Spec spec,
                                             Direction[] faces) {
        if (spec.itemInputs().size() + spec.fluidInputs().size() <= faces.length) {
            int faceIdx = 0;
            for (ItemStack in : spec.itemInputs()) {
                Direction d = faces[faceIdx++];
                MachineSetupHelper.placeCreativeChest(level, mPos.relative(d), d.getOpposite(), in, 64);
            }
            for (FluidStack fl : spec.fluidInputs()) {
                Direction d = faces[faceIdx++];
                MachineSetupHelper.placeCreativeTank(level, mPos.relative(d), d.getOpposite(), fl, 16_000);
            }
            return;
        }
        int faceIdx = 0;
        for (FluidStack fl : spec.fluidInputs()) {
            if (faceIdx >= faces.length - 1) break;
            Direction d = faces[faceIdx++];
            MachineSetupHelper.placeCreativeTank(level, mPos.relative(d), d.getOpposite(), fl, 16_000);
        }
        if (faceIdx < faces.length && !spec.itemInputs().isEmpty()) {
            Direction d = faces[faceIdx];
            BlockPos pipe1 = mPos.relative(d);
            BlockPos pipe2 = pipe1.relative(d);
            Block pipeBlock = MachineSetupHelper.itemPipeBlock(GTValues.HV);
            MachineSetupHelper.placePipeConnected(level, pipe1, pipeBlock, d.getOpposite(), d);
            MachineSetupHelper.placePipeConnected(level, pipe2, pipeBlock, d.getOpposite());
            PipeBlockEntity<?, ?> p1 = level.getBlockEntity(pipe1) instanceof PipeBlockEntity<?, ?> a ? a : null;
            PipeBlockEntity<?, ?> p2 = level.getBlockEntity(pipe2) instanceof PipeBlockEntity<?, ?> b ? b : null;
            int idx = 0;
            for (BlockPos pp : new BlockPos[] { pipe1, pipe2 }) {
                PipeBlockEntity<?, ?> pb = (pp == pipe1) ? p1 : p2;
                for (Direction side : Direction.values()) {
                    if (idx >= spec.itemInputs().size()) break;
                    BlockPos np = pp.relative(side);
                    if (level.isEmptyBlock(np)) {
                        MachineSetupHelper.placeCreativeChest(level, np, side.getOpposite(),
                                spec.itemInputs().get(idx++), 64);
                        if (pb != null) pb.setConnection(side, true, false);
                    }
                }
            }
        }
    }

    private static MachineDefinition pickTieredDef(MachineDefinition[] defs, int preferredTier) {
        if (defs == null) return null;
        if (defs[preferredTier] != null) return defs[preferredTier];
        for (int t = GTValues.LV; t <= GTValues.ZPM; t++) {
            if (defs[t] != null) return defs[t];
        }
        return null;
    }

    private static RecipeCatalog.Spec pickRecipe(List<RecipeCatalog.Spec> specs, int machineTier, boolean wantOc,
                                                 int seedIdx) {
        List<RecipeCatalog.Spec> safe = new ArrayList<>();
        List<RecipeCatalog.Spec> singleItem = new ArrayList<>();
        for (RecipeCatalog.Spec s : specs) {
            if (s.itemInputs().size() <= 1) {
                singleItem.add(s);
                if (s.nonConsumedItems().isEmpty()) safe.add(s);
            }
        }
        List<RecipeCatalog.Spec> pool = !safe.isEmpty() ? safe : (!singleItem.isEmpty() ? singleItem : specs);
        if (wantOc) {
            List<RecipeCatalog.Spec> oc = new ArrayList<>();
            for (RecipeCatalog.Spec s : pool) {
                int diff = machineTier - s.baseTier();
                if (diff >= 1 && diff <= 2) oc.add(s);
            }
            if (!oc.isEmpty()) return oc.get(seedIdx % oc.size());
        }
        return pool.get(seedIdx % pool.size());
    }

    private static ItemStack batteryForTier(int tier) {
        return switch (tier) {
            case GTValues.LV -> GTItems.BATTERY_LV_LITHIUM.asStack();
            case GTValues.MV -> GTItems.BATTERY_MV_LITHIUM.asStack();
            case GTValues.HV -> GTItems.BATTERY_HV_LITHIUM.asStack();
            case GTValues.EV -> GTItems.BATTERY_EV_VANADIUM.asStack();
            case GTValues.IV -> GTItems.BATTERY_IV_VANADIUM.asStack();
            case GTValues.LuV -> GTItems.BATTERY_LuV_VANADIUM.asStack();
            default -> GTItems.BATTERY_ZPM_NAQUADRIA.asStack();
        };
    }

    private static void forceChunks(ServerLevel level, BlockPos origin, int sizeX, int sizeZ) {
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
}
