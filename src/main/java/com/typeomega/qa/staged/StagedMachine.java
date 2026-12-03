package com.typeomega.qa.staged;

import com.gregtechceu.gtceu.api.capability.recipe.FluidRecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.capability.recipe.ItemRecipeCapability;
import com.gregtechceu.gtceu.api.machine.MachineDefinition;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.machine.MultiblockMachineDefinition;
import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.api.machine.feature.multiblock.IMultiController;
import com.gregtechceu.gtceu.api.machine.feature.multiblock.IMultiPart;
import com.gregtechceu.gtceu.api.machine.trait.MachineTrait;
import com.gregtechceu.gtceu.api.machine.trait.NotifiableEnergyContainer;
import com.gregtechceu.gtceu.api.machine.trait.NotifiableFluidTank;
import com.gregtechceu.gtceu.api.machine.trait.NotifiableItemStackHandler;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.content.Content;
import com.gregtechceu.gtceu.api.registry.GTRegistries;
import com.gregtechceu.gtceu.common.data.GTMaterials;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;

import com.typeomega.qa.perf.factory.MachineSetupHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Machine and multiblock steps on a real server: place the machine (or build its structure from the preview shape
 * and form it), feed the recipe's own inputs, steam or EU, and watch for the recipe's first output.
 */
final class StagedMachine {

    /** A placed machine and the handlers of it and of its parts. */
    record Placed(MetaMachine machine, List<NotifiableItemStackHandler> items, List<NotifiableFluidTank> fluids,
                  List<NotifiableEnergyContainer> energy) {}

    private StagedMachine() {}

    static MachineDefinition definition(String id) {
        return GTRegistries.MACHINES.get(new ResourceLocation(id));
    }

    /** Places the machine at {@code site}; for a multiblock builds and forms it. Null with the reason in the step. */
    static Placed place(ServerLevel level, BlockPos site, MachineDefinition def, StagedStep step) {
        MetaMachine machine;
        if (def instanceof MultiblockMachineDefinition multi) {
            machine = build(level, site, multi, step);
            if (machine == null) return null;
        } else {
            level.setBlockAndUpdate(site, def.getBlock().defaultBlockState());
            machine = MachineSetupHelper.getMetaMachine(level, site);
            if (machine == null) {
                step.fail("machine block placed but no machine entity");
                return null;
            }
        }
        return collect(machine);
    }

    private static Placed collect(MetaMachine machine) {
        List<MetaMachine> all = new ArrayList<>(List.of(machine));
        if (machine instanceof IMultiController controller) {
            for (IMultiPart part : controller.getParts()) all.add(part.self());
        }
        List<NotifiableItemStackHandler> items = new ArrayList<>();
        List<NotifiableFluidTank> fluids = new ArrayList<>();
        List<NotifiableEnergyContainer> energy = new ArrayList<>();
        for (MetaMachine m : all) {
            for (MachineTrait trait : m.getTraits()) {
                if (trait instanceof NotifiableItemStackHandler h) items.add(h);
                else if (trait instanceof NotifiableFluidTank t) fluids.add(t);
                else if (trait instanceof NotifiableEnergyContainer e) energy.add(e);
            }
        }
        return new Placed(machine, items, fluids, energy);
    }

    private static MetaMachine build(ServerLevel level, BlockPos site, MultiblockMachineDefinition def,
                                     StagedStep step) {
        var shapes = def.getMatchingShapes();
        if (shapes.isEmpty()) {
            step.fail("no preview shape to build");
            return null;
        }
        // EN: Buses and hatches are optional in many patterns, so the first preview shape may have none; the shape
        // with the most input and output handlers is the one a player could run a recipe in.
        // PT: Barramentos e hatches são opcionais em muitos padrões, então a primeira forma pode não ter nenhum; a
        // forma com mais entradas e saídas é a que o jogador usaria para rodar uma receita.
        // ZH: 许多结构中总线和仓口是可选的，第一个预览形状可能一个都没有；输入输出最多的形状才是玩家能运行配方的。
        int best = -1, bestScore = -1;
        for (int i = 0; i < shapes.size() && i < 24; i++) {
            MetaMachine m = buildShape(level, site, def, shapes.get(i).getBlocks(), step);
            if (m == null) continue;
            int score = handlers(collect(m));
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
            if (score >= 2) {
                step.result = "pending";
                return m;
            }
        }
        if (best < 0) return null;
        step.result = "pending";
        return buildShape(level, site, def, shapes.get(best).getBlocks(), step);
    }

    private static int handlers(Placed p) {
        boolean in = false, out = false;
        for (NotifiableItemStackHandler h : p.items()) {
            if (h.handlerIO == IO.IN && h.getSlots() > 1) in = true;
            if (h.handlerIO == IO.OUT) out = true;
        }
        for (NotifiableFluidTank t : p.fluids()) if (t.handlerIO == IO.OUT) out = true;
        return (in ? 1 : 0) + (out ? 1 : 0);
    }

    private static MetaMachine buildShape(ServerLevel level, BlockPos site, MultiblockMachineDefinition def,
                                          com.lowdragmc.lowdraglib.utils.BlockInfo[][][] shape, StagedStep step) {
        for (int x = -1; x <= shape.length; x++) {
            for (int y = 0; y <= (shape.length == 0 ? 0 : shape[0].length); y++) {
                for (int z = -1; z <= (shape.length == 0 || shape[0].length == 0 ? 0 : shape[0][0].length); z++) {
                    level.removeBlock(site.offset(x, y, z), false);
                }
            }
        }
        MetaMachine controller = null;
        for (int x = 0; x < shape.length; x++) {
            for (int y = 0; y < shape[x].length; y++) {
                for (int z = 0; z < shape[x][y].length; z++) {
                    var info = shape[x][y][z];
                    if (info == null || info.getBlockState().isAir()) continue;
                    BlockPos pos = site.offset(x, y, z);
                    level.setBlockAndUpdate(pos, info.getBlockState());
                    if (info.getBlockState().is(def.getBlock()))
                        controller = MachineSetupHelper.getMetaMachine(level, pos);
                }
            }
        }
        if (!(controller instanceof IMultiController multi)) {
            step.fail("structure built but no controller found");
            return null;
        }
        if (!multi.checkPatternWithLock()) {
            step.fail("structure from its own preview does not form: " +
                    multi.self().getMultiblockState().error);
            return null;
        }
        multi.onStructureFormed();
        return controller;
    }

    // EN: Preview shapes use the smallest bus a pattern accepts (a 1-slot ULV bus) or none at all when buses are
    // optional. A player places a bigger one: existing item buses are swapped for the largest the pattern takes, and
    // when the structure has no input or output bus one casing at a time is tried as a bus until it still forms.
    // PT: As formas da prévia usam o menor barramento que o padrão aceita (um ULV de 1 slot) ou nenhum, quando são
    // opcionais. O jogador coloca um maior: os barramentos existentes são trocados pelo maior que o padrão aceita, e
    // se a estrutura não tem barramento de entrada ou saída, cada casing é testado como barramento até ela formar.
    // ZH: 预览形状使用结构接受的最小总线（1 格 ULV 总线），总线可选时甚至没有。玩家会放置更大的：已有物品总线换成结构接受的
    // 最大总线；若结构没有输入或输出总线，则逐个尝试把外壳换成总线，直到结构仍能成型。
    private static final String[] IN_BUSES = { "gtna:huge_steam_input_bus", "gtceu:steam_input_bus",
            "gtceu:luv_input_bus", "gtceu:iv_input_bus", "gtceu:hv_input_bus", "gtceu:lv_input_bus" };
    private static final String[] OUT_BUSES = { "gtna:huge_steam_output_bus", "gtceu:steam_output_bus",
            "gtceu:luv_output_bus", "gtceu:iv_output_bus", "gtceu:hv_output_bus", "gtceu:lv_output_bus" };

    /** Gives a formed multiblock big item input and output buses; the new placement or null. */
    static Placed biggerBuses(ServerLevel level, Placed placed, StagedStep step) {
        if (!(placed.machine() instanceof IMultiController multi)) return null;
        List<BlockPos> ins = new ArrayList<>(), outs = new ArrayList<>();
        for (IMultiPart part : multi.getParts()) {
            // Only real item buses: a steam hatch also has a one-slot item handler, and swapping it breaks the steam.
            if (!(part.self() instanceof com.gregtechceu.gtceu.common.machine.multiblock.part.ItemBusPartMachine)) {
                continue;
            }
            for (MachineTrait t : part.self().getTraits()) {
                if (t instanceof NotifiableItemStackHandler h && h.getSlots() > 0) {
                    if (h.handlerIO == IO.IN) ins.add(part.self().getPos());
                    else if (h.handlerIO == IO.OUT) outs.add(part.self().getPos());
                    break;
                }
            }
        }
        List<BlockPos> casings = new ArrayList<>();
        for (BlockPos pos : multi.self().getMultiblockState().getCache()) {
            if (level.getBlockEntity(pos) == null && !level.getBlockState(pos).isAir()) casings.add(pos.immutable());
        }
        boolean ok = swap(level, multi, ins, IN_BUSES) | swap(level, multi, outs, OUT_BUSES);
        if (ins.isEmpty()) ok |= addOne(level, multi, casings, IN_BUSES);
        if (outs.isEmpty()) ok |= addOne(level, multi, casings, OUT_BUSES);
        multi.checkPatternWithLock();
        multi.onStructureFormed();
        return ok ? collect(placed.machine()) : null;
    }

    private static boolean swap(ServerLevel level, IMultiController multi, List<BlockPos> buses, String[] ids) {
        if (buses.isEmpty()) return false;
        for (String id : ids) {
            MachineDefinition bus = definition(id);
            if (bus == null) continue;
            var states = new ArrayList<net.minecraft.world.level.block.state.BlockState>();
            for (BlockPos pos : buses) {
                states.add(level.getBlockState(pos));
                level.setBlockAndUpdate(pos, bus.getBlock().defaultBlockState());
            }
            if (multi.checkPatternWithLock()) return true;
            for (int i = 0; i < buses.size(); i++) level.setBlockAndUpdate(buses.get(i), states.get(i));
        }
        return false;
    }

    private static boolean addOne(ServerLevel level, IMultiController multi, List<BlockPos> casings, String[] ids) {
        for (String id : ids) {
            MachineDefinition bus = definition(id);
            if (bus == null) continue;
            for (int i = 0; i < casings.size() && i < 400; i++) {
                BlockPos pos = casings.get(i);
                var old = level.getBlockState(pos);
                level.setBlockAndUpdate(pos, bus.getBlock().defaultBlockState());
                if (multi.checkPatternWithLock()) {
                    casings.remove(i);
                    return true;
                }
                level.setBlockAndUpdate(pos, old);
            }
        }
        return false;
    }

    /** Puts the recipe's inputs (64 of each item, 16 B of each fluid) into the machine's input handlers. */
    static String feed(Placed placed, GTRecipe recipe) {
        for (Content c : recipe.getInputContents(ItemRecipeCapability.CAP)) {
            Ingredient ing = ItemRecipeCapability.CAP.of(c.content);
            ItemStack[] options = ing.getItems();
            if (options.length == 0) return "an item input has no item (empty tag)";
            ItemStack stack = options[0].copy();
            stack.setCount(Math.min(stack.getMaxStackSize(), Math.max(stack.getCount(), 64)));
            if (!insert(placed.items(), stack))
                return "no input slot took " + stack.getItem() + "; " + describe(placed);
        }
        for (Content c : recipe.getInputContents(FluidRecipeCapability.CAP)) {
            FluidStack[] options = FluidRecipeCapability.CAP.of(c.content).getStacks();
            if (options.length == 0) return "a fluid input has no fluid";
            FluidStack fluid = options[0].copy();
            fluid.setAmount(Math.max(fluid.getAmount(), 16_000));
            if (!fill(placed.fluids(), fluid)) return "no input tank took " + fluid.getFluid();
        }
        return null;
    }

    /** Keeps the machine powered: tops up EU buffers and steam tanks. */
    static void power(Placed placed) {
        for (NotifiableEnergyContainer e : placed.energy()) e.setEnergyStored(e.getEnergyCapacity());
        FluidStack steam = GTMaterials.Steam.getFluid(16_000);
        for (NotifiableFluidTank t : placed.fluids()) {
            if (t.handlerIO == IO.IN) t.fill(steam, IFluidHandler.FluidAction.EXECUTE);
        }
    }

    /** True once an output handler holds the recipe's first item or fluid output. */
    static boolean produced(Placed placed, GTRecipe recipe) {
        List<ItemStack> outItems = com.gregtechceu.gtceu.api.recipe.RecipeHelper.getOutputItems(recipe);
        List<FluidStack> outFluids = com.gregtechceu.gtceu.api.recipe.RecipeHelper.getOutputFluids(recipe);
        for (NotifiableItemStackHandler h : placed.items()) {
            if (h.handlerIO != IO.OUT) continue;
            for (int i = 0; i < h.getSlots(); i++) {
                ItemStack in = h.getStackInSlot(i);
                if (!in.isEmpty() && outItems.stream().anyMatch(o -> ItemStack.isSameItem(o, in))) return true;
            }
        }
        for (NotifiableFluidTank t : placed.fluids()) {
            if (t.handlerIO != IO.OUT) continue;
            for (int i = 0; i < t.getTanks(); i++) {
                FluidStack in = t.getFluidInTank(i);
                if (!in.isEmpty() && outFluids.stream().anyMatch(o -> o.isFluidEqual(in))) return true;
            }
        }
        // A recipe with only chanced outputs may roll nothing: a finished run of it counts.
        if (outItems.isEmpty() && outFluids.isEmpty() && placed.machine() instanceof IRecipeLogicMachine rl) {
            var last = rl.getRecipeLogic().getLastRecipe();
            return last != null && last.getId().equals(recipe.getId());
        }
        return false;
    }

    static String describe(Placed placed) {
        StringBuilder sb = new StringBuilder("handlers:");
        for (NotifiableItemStackHandler h : placed.items()) {
            int used = 0;
            for (int i = 0; i < h.getSlots(); i++) if (!h.getStackInSlot(i).isEmpty()) used++;
            sb.append(' ').append(h.getMachine().getDefinition().getId().getPath()).append('/').append(h.handlerIO)
                    .append('/').append(used).append("of").append(h.getSlots());
        }
        return sb.toString();
    }

    static String status(Placed placed) {
        if (placed.machine() instanceof IRecipeLogicMachine rl) {
            var logic = rl.getRecipeLogic();
            var last = logic.getLastRecipe();
            return "status " + logic.getStatus() + ", last recipe " + (last == null ? "none" : last.getId());
        }
        return "no recipe logic";
    }

    private static boolean insert(List<NotifiableItemStackHandler> handlers, ItemStack stack) {
        for (NotifiableItemStackHandler h : handlers) {
            if (h.handlerIO != IO.IN) continue;
            for (int i = 0; i < h.getSlots(); i++) {
                if (h.insertItemInternal(i, stack.copy(), true).getCount() < stack.getCount()) {
                    h.insertItemInternal(i, stack.copy(), false);
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean fill(List<NotifiableFluidTank> tanks, FluidStack fluid) {
        for (NotifiableFluidTank t : tanks) {
            if (t.handlerIO != IO.IN) continue;
            if (t.fill(fluid.copy(), IFluidHandler.FluidAction.SIMULATE) > 0) {
                t.fill(fluid.copy(), IFluidHandler.FluidAction.EXECUTE);
                return true;
            }
        }
        return false;
    }
}
