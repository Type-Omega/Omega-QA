package com.typeomega.qa.perf.factory;

import com.gregtechceu.gtceu.api.GTValues;
import com.gregtechceu.gtceu.api.blockentity.MetaMachineBlockEntity;
import com.gregtechceu.gtceu.api.blockentity.PipeBlockEntity;
import com.gregtechceu.gtceu.api.capability.IControllable;
import com.gregtechceu.gtceu.api.capability.ICoverable;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.cover.CoverDefinition;
import com.gregtechceu.gtceu.api.data.chemical.material.Material;
import com.gregtechceu.gtceu.api.data.tag.TagPrefix;
import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.machine.SimpleTieredMachine;
import com.gregtechceu.gtceu.api.machine.WorkableTieredMachine;
import com.gregtechceu.gtceu.api.machine.feature.IVoidable;
import com.gregtechceu.gtceu.common.cover.ConveyorCover;
import com.gregtechceu.gtceu.common.cover.PumpCover;
import com.gregtechceu.gtceu.common.data.GTCovers;
import com.gregtechceu.gtceu.common.data.GTItems;
import com.gregtechceu.gtceu.common.data.GTMachines;
import com.gregtechceu.gtceu.common.data.GTMaterialBlocks;
import com.gregtechceu.gtceu.common.data.GTMaterials;
import com.gregtechceu.gtceu.common.item.IntCircuitBehaviour;
import com.gregtechceu.gtceu.common.machine.storage.CreativeChestMachine;
import com.gregtechceu.gtceu.common.machine.storage.CreativeEnergyContainerMachine;
import com.gregtechceu.gtceu.common.machine.storage.CreativeTankMachine;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;

import com.typeomega.qa.OmegaQA;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Configures placed GTCEu machines, creative sources, cables, pipes, and covers so the
 * benchmark factory runs purely via real in-world blocks and persists across world copies.
 */
public final class MachineSetupHelper {

    private static final Material[] CABLE_MATERIALS = {
            GTMaterials.Tin, // ULV
            GTMaterials.Tin, // LV
            GTMaterials.Copper, // MV
            GTMaterials.Gold, // HV
            GTMaterials.Aluminium, // EV
            GTMaterials.Platinum, // IV
            GTMaterials.NiobiumTitanium, // LuV
            GTMaterials.VanadiumGallium // ZPM
    };

    private static final Field FIELD_CREATIVE_ITEM_PER_CYCLE = field(CreativeChestMachine.class, "itemsPerCycle");
    private static final Field FIELD_CREATIVE_ITEM_TICKS = field(CreativeChestMachine.class, "ticksPerCycle");
    private static final Method METHOD_CREATIVE_ITEM_UPDATE = method(CreativeChestMachine.class, "updateStored",
            ItemStack.class);

    private static final Field FIELD_CREATIVE_FLUID_MB = field(CreativeTankMachine.class, "mBPerCycle");
    private static final Field FIELD_CREATIVE_FLUID_TICKS = field(CreativeTankMachine.class, "ticksPerCycle");
    private static final Method METHOD_CREATIVE_FLUID_UPDATE = method(CreativeTankMachine.class, "updateStored",
            FluidStack.class);

    private static final Field FIELD_CE_VOLTAGE = field(CreativeEnergyContainerMachine.class, "voltage");
    private static final Field FIELD_CE_AMPS = field(CreativeEnergyContainerMachine.class, "amps");
    private static final Field FIELD_CE_TIER = field(CreativeEnergyContainerMachine.class, "setTier");
    private static final Field FIELD_CE_ACTIVE = field(CreativeEnergyContainerMachine.class, "active");
    private static final Field FIELD_CE_SOURCE = field(CreativeEnergyContainerMachine.class, "source");

    private MachineSetupHelper() {}

    public static Block cableBlockForTier(int tier) {
        int idx = Math.max(GTValues.LV, Math.min(GTValues.ZPM, tier));
        var entry = GTMaterialBlocks.CABLE_BLOCKS.get(TagPrefix.cableGtOctal, CABLE_MATERIALS[idx]);
        if (entry == null) entry = GTMaterialBlocks.CABLE_BLOCKS.get(TagPrefix.cableGtQuadruple, CABLE_MATERIALS[idx]);
        if (entry == null) entry = GTMaterialBlocks.CABLE_BLOCKS.get(TagPrefix.cableGtSingle, GTMaterials.Tin);
        return entry.get();
    }

    public static Block itemPipeBlock(int tier) {
        Material mat = tier >= GTValues.EV ? GTMaterials.Cobalt : GTMaterials.Brass;
        var entry = GTMaterialBlocks.ITEM_PIPE_BLOCKS.get(TagPrefix.pipeNormalItem, mat);
        if (entry == null) entry = GTMaterialBlocks.ITEM_PIPE_BLOCKS.get(TagPrefix.pipeNormalItem, GTMaterials.Tin);
        return entry.get();
    }

    public static Block fluidPipeBlock(int tier) {
        Material mat = tier >= GTValues.EV ? GTMaterials.Titanium : GTMaterials.Steel;
        var entry = GTMaterialBlocks.FLUID_PIPE_BLOCKS.get(TagPrefix.pipeNormalFluid, mat);
        if (entry == null)
            entry = GTMaterialBlocks.FLUID_PIPE_BLOCKS.get(TagPrefix.pipeNormalFluid, GTMaterials.Bronze);
        return entry.get();
    }

    public static void setFreshBlock(ServerLevel level, BlockPos pos,
                                     net.minecraft.world.level.block.state.BlockState state) {
        if (!level.isEmptyBlock(pos)) {
            level.removeBlock(pos, false);
        }
        level.setBlockAndUpdate(pos, state);
    }

    public static void placePipeConnected(ServerLevel level, BlockPos pos, Block pipeBlock, Direction... dirs) {
        setFreshBlock(level, pos, pipeBlock.defaultBlockState());
        if (level.getBlockEntity(pos) instanceof PipeBlockEntity<?, ?> pipe) {
            for (Direction d : dirs) {
                pipe.setConnection(d, true, false);
                if (level.getBlockEntity(pos.relative(d)) instanceof PipeBlockEntity<?, ?> neighbor) {
                    neighbor.setConnection(d.getOpposite(), true, false);
                }
            }
        }
    }

    public static boolean attachConveyor(ICoverable coverable, Direction side, int tier, IO io, boolean robotArm) {
        CoverDefinition[] defs = robotArm ? GTCovers.ROBOT_ARMS : GTCovers.CONVEYORS;
        int idx = Math.max(0, Math.min(defs.length - 1, tier - 1));
        CoverDefinition def = defs[idx];
        if (def == null || !coverable.canPlaceCoverOnSide(def, side)) return false;
        ItemStack stack = (robotArm ? GTItems.ROBOT_ARM_LV : GTItems.CONVEYOR_MODULE_LV).asStack();
        boolean ok = coverable.placeCoverOnSide(side, stack, def, null);
        if (ok && coverable.getCoverAtSide(side) instanceof ConveyorCover cov) {
            cov.setIo(io);
            cov.setWorkingEnabled(true);
        }
        return ok;
    }

    public static boolean attachPump(ICoverable coverable, Direction side, int tier, IO io) {
        int idx = Math.max(0, Math.min(GTCovers.PUMPS.length - 1, tier - 1));
        CoverDefinition def = GTCovers.PUMPS[idx];
        if (def == null || !coverable.canPlaceCoverOnSide(def, side)) return false;
        boolean ok = coverable.placeCoverOnSide(side, GTItems.ELECTRIC_PUMP_LV.asStack(), def, null);
        if (ok && coverable.getCoverAtSide(side) instanceof PumpCover pump) {
            pump.setIo(io);
            pump.setWorkingEnabled(true);
        }
        return ok;
    }

    public static void placeCreativeEnergy(ServerLevel level, BlockPos pos, int tier, int amps) {
        setFreshBlock(level, pos, GTMachines.CREATIVE_ENERGY.getBlock().defaultBlockState());
        if (level.getBlockEntity(pos) instanceof IMachineBlockEntity be &&
                be.getMetaMachine() instanceof CreativeEnergyContainerMachine ce) {
            setField(FIELD_CE_VOLTAGE, ce, GTValues.V[tier]);
            setField(FIELD_CE_AMPS, ce, amps);
            setField(FIELD_CE_TIER, ce, tier);
            setField(FIELD_CE_ACTIVE, ce, true);
            setField(FIELD_CE_SOURCE, ce, true);
        }
    }

    public static void placeCreativeChest(ServerLevel level, BlockPos pos, Direction outDir, ItemStack stack,
                                          int itemsPerCycle) {
        setFreshBlock(level, pos, GTMachines.CREATIVE_ITEM.getBlock().defaultBlockState());
        if (level.getBlockEntity(pos) instanceof IMachineBlockEntity be &&
                be.getMetaMachine() instanceof CreativeChestMachine chest) {
            invoke(METHOD_CREATIVE_ITEM_UPDATE, chest, stack);
            setField(FIELD_CREATIVE_ITEM_PER_CYCLE, chest, itemsPerCycle);
            setField(FIELD_CREATIVE_ITEM_TICKS, chest, 1);
            chest.setOutputFacingItems(outDir);
            chest.setAutoOutputItems(true);
            chest.setWorkingEnabled(true);
        }
    }

    public static void placeCreativeTank(ServerLevel level, BlockPos pos, Direction outDir, FluidStack fluid,
                                         int mbPerCycle) {
        setFreshBlock(level, pos, GTMachines.CREATIVE_FLUID.getBlock().defaultBlockState());
        if (level.getBlockEntity(pos) instanceof IMachineBlockEntity be &&
                be.getMetaMachine() instanceof CreativeTankMachine tank) {
            invoke(METHOD_CREATIVE_FLUID_UPDATE, tank, fluid);
            setField(FIELD_CREATIVE_FLUID_MB, tank, mbPerCycle);
            setField(FIELD_CREATIVE_FLUID_TICKS, tank, 1);
            tank.setOutputFacingFluids(outDir);
            tank.setAutoOutputFluids(true);
            tank.setWorkingEnabled(true);
        }
    }

    public static void seedMachineInputs(MetaMachine machine, RecipeCatalog.Spec spec, boolean voidOutputs) {
        if (machine instanceof IVoidable voidable && voidOutputs) {
            voidable.setVoidingMode(IVoidable.VoidingMode.VOID_ITEMS_FLUIDS);
        }
        if (voidOutputs) {
            attachVoidingCovers(machine, !spec.itemOutputs().isEmpty(), !spec.fluidOutputs().isEmpty());
        }
        if (machine instanceof SimpleTieredMachine simple) {
            simple.setAllowInputFromOutputSideItems(true);
            simple.setAllowInputFromOutputSideFluids(true);
            if (spec.circuit() >= 0) {
                simple.getCircuitInventory().setStackInSlot(0, IntCircuitBehaviour.stack(spec.circuit()));
            }
        }
        if (machine instanceof WorkableTieredMachine workable) {
            int slot = 0;
            for (ItemStack cat : spec.nonConsumedItems()) {
                if (slot < workable.importItems.getSlots()) {
                    workable.importItems.setStackInSlot(slot++, cat.copy());
                }
            }
            for (ItemStack in : spec.itemInputs()) {
                if (slot < workable.importItems.getSlots()) {
                    ItemStack copy = in.copy();
                    copy.setCount(Math.max(copy.getCount(), Math.min(64, copy.getMaxStackSize())));
                    workable.importItems.setStackInSlot(slot++, copy);
                }
            }
            int tank = 0;
            for (FluidStack f : spec.fluidInputs()) {
                if (tank < workable.importFluids.getTanks()) {
                    FluidStack copy = f.copy();
                    copy.setAmount(Math.max(copy.getAmount(), 16_000));
                    workable.importFluids.getStorages()[tank++].fill(copy, IFluidHandler.FluidAction.EXECUTE);
                }
            }
            workable.energyContainer.setEnergyStored(workable.energyContainer.getEnergyCapacity());
        }
    }

    public static void attachVoidingCovers(MetaMachine machine, boolean needItemVoid, boolean needFluidVoid) {
        if (machine == null || (!needItemVoid && !needFluidVoid)) return;
        ICoverable coverable = machine.getCoverContainer();
        Direction front = machine.getFrontFacing();
        boolean placedItem = !needItemVoid;
        boolean placedFluid = !needFluidVoid;
        // EN: Prefer empty neighbor faces first so voiding covers never block CreativeChest/Tank/cable faces.
        // PT: Prefere faces vizinhas vazias para que covers de descarte nunca bloqueiem entradas ou cabos.
        // ZH: 优先选择相邻空气面安装销毁覆盖板，避免阻塞创意输入端或线缆。
        Direction[] order = { Direction.UP, Direction.DOWN, Direction.WEST, Direction.EAST, Direction.SOUTH,
                Direction.NORTH };
        for (int pass = 0; pass < 2 && (!placedItem || !placedFluid); pass++) {
            for (Direction side : order) {
                if (side == front || coverable.hasCover(side)) continue;
                if (pass == 0 && machine.getLevel() != null &&
                        !machine.getLevel().isEmptyBlock(machine.getPos().relative(side))) {
                    continue;
                }
                if (!placedItem && GTCovers.ITEM_VOIDING != null &&
                        coverable.canPlaceCoverOnSide(GTCovers.ITEM_VOIDING, side)) {
                    placedItem = coverable.placeCoverOnSide(side, GTItems.COVER_ITEM_VOIDING.asStack(),
                            GTCovers.ITEM_VOIDING, null);
                    if (placedItem && coverable.getCoverAtSide(side) instanceof IControllable ctrl) {
                        ctrl.setWorkingEnabled(true);
                    }
                    continue;
                }
                if (!placedFluid && GTCovers.FLUID_VOIDING != null &&
                        coverable.canPlaceCoverOnSide(GTCovers.FLUID_VOIDING, side)) {
                    placedFluid = coverable.placeCoverOnSide(side, GTItems.COVER_FLUID_VOIDING.asStack(),
                            GTCovers.FLUID_VOIDING, null);
                    if (placedFluid && coverable.getCoverAtSide(side) instanceof IControllable ctrl) {
                        ctrl.setWorkingEnabled(true);
                    }
                }
                if (placedItem && placedFluid) break;
            }
        }
    }

    public static MetaMachine getMetaMachine(ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof MetaMachineBlockEntity be) {
            return be.getMetaMachine();
        }
        return null;
    }

    private static Field field(Class<?> cls, String name) {
        Class<?> cur = cls;
        while (cur != null) {
            try {
                Field f = cur.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        OmegaQA.LOGGER.warn("Missing field {} on {}", name, cls.getName());
        return null;
    }

    private static Method method(Class<?> cls, String name, Class<?>... params) {
        Class<?> cur = cls;
        while (cur != null) {
            try {
                Method m = cur.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
                cur = cur.getSuperclass();
            }
        }
        OmegaQA.LOGGER.warn("Missing method {} on {}", name, cls.getName());
        return null;
    }

    private static void setField(Field f, Object target, Object val) {
        if (f == null || target == null) return;
        try {
            f.set(target, val);
        } catch (IllegalAccessException e) {
            OmegaQA.LOGGER.warn("Failed setting field {}: {}", f.getName(), e.getMessage());
        }
    }

    private static void invoke(Method m, Object target, Object... args) {
        if (m == null || target == null) return;
        try {
            m.invoke(target, args);
        } catch (Exception e) {
            OmegaQA.LOGGER.warn("Failed invoking {}: {}", m.getName(), e.getMessage());
        }
    }
}
