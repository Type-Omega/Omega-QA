package com.typeomega.qa.perf.factory;

import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.common.machine.multiblock.part.FluidHatchPartMachine;
import com.gregtechceu.gtceu.common.machine.multiblock.part.ItemBusPartMachine;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the seeded multiblock inputs of the bench factory topped up.
 * <p>
 * EN: The feeders (creative chests and tanks next to each bus or hatch) only fit when a free side was found, so some
 * multiblocks ran out of their first stack and stopped. How many depended on the surroundings and on how long the
 * build server ran: 75% to 96% of the machines working on the same seed. The factory now records what it seeded and
 * refills it once a second, outside the measured part of the tick; the feeders stay in the world for their tick cost.
 * <p>
 * PT: Os alimentadores (baús e tanques criativos ao lado de cada bus ou hatch) só cabiam quando havia um lado livre,
 * então alguns multiblocos gastavam a primeira pilha e paravam. Quantos dependia da vizinhança e de quanto tempo o
 * servidor da montagem rodava: de 75% a 96% das máquinas trabalhando na mesma seed. A fábrica agora guarda o que
 * semeou e repõe uma vez por segundo, fora da parte medida do tick; os alimentadores continuam no mundo pelo custo
 * de tick deles.
 * <p>
 * ZH: 供料器（总线或仓旁的创造箱子和储罐）只有找到空闲面时才能放置，因此部分多方块耗尽第一组材料后停机。
 * 停机数量取决于周边布局和搭建服务器运行的时长：同一种子下工作比例在 75% 到 96% 之间。工厂现在记录注入的
 * 内容并每秒补充一次，补充在 tick 的计时部分之外；供料器仍保留在世界中以计入其 tick 开销。
 */
public final class FactoryRefill {

    private static final int PERIOD_TICKS = 20;

    public record Template(BlockPos pos, List<ItemStack> slots, FluidStack fluid) {}

    private FactoryRefill() {}

    public static void record(FactorySavedData data, List<ItemBusPartMachine> buses,
                              List<FluidHatchPartMachine> hatches) {
        for (ItemBusPartMachine bus : buses) {
            var inv = bus.getInventory();
            List<ItemStack> slots = new ArrayList<>();
            boolean any = false;
            for (int s = 0; s < inv.getSlots(); s++) {
                ItemStack st = inv.getStackInSlot(s).copy();
                any |= !st.isEmpty();
                slots.add(st);
            }
            if (any) data.addTemplate(new Template(bus.getPos().immutable(), slots, FluidStack.EMPTY));
        }
        for (FluidHatchPartMachine hatch : hatches) {
            FluidStack fs = hatch.tank.getFluidInTank(0);
            if (!fs.isEmpty()) data.addTemplate(new Template(hatch.getPos().immutable(), List.of(), fs.copy()));
        }
    }

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % PERIOD_TICKS != 0) return;
        ServerLevel level = server.overworld();
        FactorySavedData data = FactorySavedData.get(level);
        for (Template t : data.templates()) {
            if (!level.isLoaded(t.pos())) continue;
            MetaMachine mm = MachineSetupHelper.getMetaMachine(level, t.pos());
            if (mm instanceof ItemBusPartMachine bus) {
                var inv = bus.getInventory();
                for (int s = 0; s < t.slots().size() && s < inv.getSlots(); s++) {
                    ItemStack want = t.slots().get(s);
                    if (want.isEmpty()) continue;
                    ItemStack have = inv.getStackInSlot(s);
                    if (have.isEmpty() || (ItemStack.isSameItemSameTags(have, want) &&
                            have.getCount() < want.getCount() / 2))
                        inv.setStackInSlot(s, want.copy());
                }
            } else if (mm instanceof FluidHatchPartMachine hatch) {
                FluidStack have = hatch.tank.getFluidInTank(0);
                if (have.isEmpty() || (have.isFluidEqual(t.fluid()) && have.getAmount() < t.fluid().getAmount() / 2))
                    hatch.tank.setFluidInTank(0, t.fluid().copy());
            }
        }
    }

    static CompoundTag save(Template t) {
        CompoundTag tag = new CompoundTag();
        tag.putLong("pos", t.pos().asLong());
        ListTag slots = new ListTag();
        for (ItemStack st : t.slots()) slots.add(st.save(new CompoundTag()));
        tag.put("slots", slots);
        if (!t.fluid().isEmpty()) tag.put("fluid", t.fluid().writeToNBT(new CompoundTag()));
        return tag;
    }

    static Template load(CompoundTag tag) {
        List<ItemStack> slots = new ArrayList<>();
        ListTag list = tag.getList("slots", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) slots.add(ItemStack.of(list.getCompound(i)));
        FluidStack fluid = tag.contains("fluid") ? FluidStack.loadFluidStackFromNBT(tag.getCompound("fluid")) :
                FluidStack.EMPTY;
        return new Template(BlockPos.of(tag.getLong("pos")), slots, fluid);
    }
}
