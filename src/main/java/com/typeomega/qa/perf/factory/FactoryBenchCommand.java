package com.typeomega.qa.perf.factory;

import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity;
import com.gregtechceu.gtceu.api.machine.MachineDefinition;
import com.gregtechceu.gtceu.api.machine.WorkableTieredMachine;
import com.gregtechceu.gtceu.api.registry.GTRegistries;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.ModList;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.typeomega.qa.OmegaQA;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Benchmark commands under {@code /omegaqa bench}:
 * <ul>
 * <li>{@code grid <machine> <count> [<input>]} places a force-loaded grid of one machine.</li>
 * <li>{@code factory <small|reference|stress> <seed>} builds a deterministic mixed factory.</li>
 * <li>{@code validate} checks active recipe percentage across the saved factory.</li>
 * <li>{@code mspt <ticks>} logs avg, median, p95, p99, worst MSPT and heap delta.</li>
 * </ul>
 */
public final class FactoryBenchCommand {

    private static final int ROW = 32;
    private static long tickStart = -1;
    private static int remaining;
    private static int measured;
    private static long totalNanos;
    private static long worstNanos;
    private static long[] tickSamples = new long[0];
    private static long heapStartBytes;
    /** Machines kept running by {@code grid ... <item>}: refilled with power and input, emptied of output. */
    private static final List<WorkableTieredMachine> WORKING = new ArrayList<>();
    private static ItemStack workingInput = ItemStack.EMPTY;

    private FactoryBenchCommand() {}

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(OmegaQA.MOD_ID).requires(s -> s.hasPermission(2))
                .then(Commands.literal("bench")
                        .then(Commands.literal("grid")
                                .then(Commands.argument("machine", ResourceLocationArgument.id())
                                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 100_000))
                                                .executes(ctx -> grid(ctx, ItemStack.EMPTY))
                                                .then(Commands
                                                        .argument("input", ItemArgument.item(event.getBuildContext()))
                                                        .executes(ctx -> grid(ctx, ItemArgument.getItem(ctx, "input")
                                                                .createItemStack(64, false)))))))
                        .then(Commands.literal("factory")
                                .then(Commands.argument("profile", StringArgumentType.word())
                                        .then(Commands.argument("seed", LongArgumentType.longArg())
                                                .executes(FactoryBenchCommand::factory))))
                        .then(Commands.literal("validate").executes(FactoryBenchCommand::validate))
                        .then(Commands.literal("mspt")
                                .then(Commands.argument("ticks", IntegerArgumentType.integer(20, 72_000))
                                        .executes(FactoryBenchCommand::mspt)))));
    }

    private static int grid(CommandContext<CommandSourceStack> ctx,
                            ItemStack input) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ResourceLocation id = ResourceLocationArgument.getId(ctx, "machine");
        int count = IntegerArgumentType.getInteger(ctx, "count");
        MachineDefinition def = GTRegistries.MACHINES.get(id);
        if (def == null) {
            ctx.getSource().sendFailure(Component.literal("unknown machine " + id));
            return 0;
        }
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos origin = new BlockPos(0, 200, 0);
        for (int i = 0; i < count; i++) {
            // Every other block, so each machine has free faces like in a real factory.
            BlockPos pos = origin.offset((i % ROW) * 2, (i / (ROW * ROW)) * 2, ((i / ROW) % ROW) * 2);
            ChunkPos chunk = new ChunkPos(pos);
            level.setChunkForced(chunk.x, chunk.z, true);
            level.setBlockAndUpdate(pos, def.getBlock().defaultBlockState());
            if (!input.isEmpty() && level.getBlockEntity(pos) instanceof IMachineBlockEntity be &&
                    be.getMetaMachine() instanceof WorkableTieredMachine machine)
                WORKING.add(machine);
        }
        workingInput = input;
        OmegaQA.LOGGER.info("BENCH grid {} x{}", id, count);
        ctx.getSource().sendSuccess(() -> Component.literal("placed " + count + " " + id), false);
        return count;
    }

    private static int factory(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "profile");
        long seed = LongArgumentType.getLong(ctx, "seed");
        FactoryProfile profile = FactoryProfile.parse(name);
        if (profile == null) {
            ctx.getSource().sendFailure(Component.literal("unknown profile " + name + " (small|reference|stress)"));
            return 0;
        }
        ServerLevel level = ctx.getSource().getLevel();
        String summary = FactoryBuilder.build(level, profile, seed);
        ctx.getSource().sendSuccess(() -> Component.literal(summary), false);
        return 1;
    }

    private static int validate(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        double pct = FactoryBuilder.validate(level);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "working=%.2f%%", pct)), false);
        return (int) Math.round(pct);
    }

    private static int mspt(CommandContext<CommandSourceStack> ctx) {
        int ticks = IntegerArgumentType.getInteger(ctx, "ticks");
        remaining = ticks;
        tickStart = -1;
        measured = 0;
        totalNanos = 0;
        worstNanos = 0;
        tickSamples = new long[ticks];
        Runtime rt = Runtime.getRuntime();
        heapStartBytes = rt.totalMemory() - rt.freeMemory();
        return 1;
    }

    private static void keepWorking() {
        for (WorkableTieredMachine machine : WORKING) {
            machine.energyContainer.setEnergyStored(machine.energyContainer.getEnergyCapacity());
            var in = machine.importItems.storage;
            if (in.getStackInSlot(0).getCount() < 16) in.setStackInSlot(0, workingInput.copy());
            var out = machine.exportItems.storage;
            for (int i = 0; i < out.getSlots(); i++) out.setStackInSlot(i, ItemStack.EMPTY);
        }
    }

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        handleTick(event);
        // After the measured part of the tick, so the refill is not counted in the bench numbers.
        if (event.phase == TickEvent.Phase.END) FactoryRefill.tick(event.getServer());
    }

    private static void handleTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && ModList.get().isLoaded("ae2")) {
            Ae2FactorySection.tickPending();
        }
        if (event.phase == TickEvent.Phase.END && !WORKING.isEmpty()) {
            if (remaining > 0 && tickStart >= 0) {
                // Measured before the refill, so the bench's own bookkeeping is not counted.
                long took = System.nanoTime() - tickStart;
                record(took);
                tickStart = -1;
            }
            keepWorking();
            return;
        }
        if (remaining <= 0) return;
        if (event.phase == TickEvent.Phase.START) {
            tickStart = System.nanoTime();
            return;
        }
        // EN: The command runs mid-tick, so the first END has no matching START; skip it.
        // PT: O comando roda no meio de um tick, então o primeiro END não tem START; ele é ignorado.
        // ZH: 命令在 tick 中途执行，第一个 END 没有对应的 START，予以跳过。
        if (tickStart < 0) return;
        record(System.nanoTime() - tickStart);
    }

    private static void record(long took) {
        if (measured < tickSamples.length) {
            tickSamples[measured] = took;
        }
        totalNanos += took;
        worstNanos = Math.max(worstNanos, took);
        measured++;
        if (--remaining == 0) {
            Runtime rt = Runtime.getRuntime();
            double heapDeltaMb = (rt.totalMemory() - rt.freeMemory() - heapStartBytes) / (1024.0 * 1024.0);
            long[] sorted = Arrays.copyOf(tickSamples, measured);
            Arrays.sort(sorted);
            double medianMs = percentile(sorted, 0.50) / 1e6;
            double p95Ms = percentile(sorted, 0.95) / 1e6;
            double p99Ms = percentile(sorted, 0.99) / 1e6;
            double avgMs = totalNanos / 1e6 / measured;
            double worstMs = worstNanos / 1e6;
            OmegaQA.LOGGER.info(String.format(Locale.ROOT,
                    "BENCH mspt=%.3f median=%.3f p95=%.3f p99=%.3f worst=%.3f heap_delta_mb=%.2f ticks=%d",
                    avgMs, medianMs, p95Ms, p99Ms, worstMs, heapDeltaMb, measured));
        }
    }

    private static long percentile(long[] sorted, double p) {
        if (sorted.length == 0) return 0;
        int idx = Math.min(sorted.length - 1, (int) Math.floor(sorted.length * p));
        return sorted[idx];
    }
}
