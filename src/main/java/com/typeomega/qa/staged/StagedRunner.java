package com.typeomega.qa.staged;

import com.gregtechceu.gtceu.api.machine.MachineDefinition;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.TickEvent;

import com.google.gson.JsonParser;
import com.typeomega.qa.OmegaQA;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs a staged plan one step at a time on server ticks. Hand steps finish at once; machine steps get a site of their
 * own in a forced-loaded strip, then up to {@link #MAX_WAIT} ticks to give their output.
 * <p>
 * EN: Each machine gets a fresh 32-block cell so a structure never touches the previous one.
 * PT: Cada máquina ganha uma célula nova de 32 blocos, então uma estrutura nunca encosta na anterior.
 * ZH: 每台机器使用新的 32 格区域，结构之间互不接触。
 */
final class StagedRunner {

    /** 5 minutes of game time: a steam machine runs early recipes at half speed. */
    static final int MAX_WAIT = 6000;
    private static final int CELL = 32;
    private static StagedRunner active;

    private final ServerLevel level;
    private final List<StagedStep> steps;
    private final Path out;
    private final BlockPos origin;
    private int index;
    private int cell;
    private StagedMachine.Placed placed;
    private GTRecipe recipe;
    private int waited;

    private StagedRunner(ServerLevel level, List<StagedStep> steps, Path out, BlockPos origin) {
        this.level = level;
        this.steps = steps;
        this.out = out;
        this.origin = origin;
    }

    static String start(ServerLevel level, Path plan, Path out) throws IOException {
        if (active != null) return "a staged run is already going";
        List<StagedStep> steps = new ArrayList<>();
        for (String line : Files.readAllLines(plan)) {
            if (!line.isBlank()) steps.add(new StagedStep(JsonParser.parseString(line).getAsJsonObject()));
        }
        active = new StagedRunner(level, steps, out, new BlockPos(20_000, 100, 20_000));
        return "staged run started: " + steps.size() + " steps";
    }

    static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || active == null) return;
        try {
            if (!active.tick()) {
                active.write();
                active = null;
            }
        } catch (RuntimeException e) {
            OmegaQA.LOGGER.error("[omegaqa staged] step {} crashed", active.index, e);
            active.steps.get(active.index).fail("crash: " + e);
            active.placed = null;
            active.index++;
        }
    }

    /** One tick of work; false when every step is done. */
    private boolean tick() {
        if (index >= steps.size()) return false;
        StagedStep step = steps.get(index);
        if (placed != null) {
            StagedMachine.power(placed);
            if (++waited % 20 == 0 && StagedMachine.produced(placed, recipe)) {
                step.pass("output after " + waited + " ticks");
                next();
            } else if (waited >= MAX_WAIT) {
                step.fail("no output in " + MAX_WAIT + " ticks; " + StagedMachine.status(placed));
                next();
            }
            return true;
        }
        switch (step.kind) {
            case "craft" -> {
                StagedCraft.run(level, step);
                index++;
            }
            case "gt", "multiblock" -> begin(step);
            default -> {
                step.skip("unknown kind");
                index++;
            }
        }
        return true;
    }

    private void begin(StagedStep step) {
        MachineDefinition def = step.machine == null ? null : StagedMachine.definition(step.machine);
        if (def == null) {
            step.fail("machine not registered");
            index++;
            return;
        }
        BlockPos site = origin.offset((cell % 16) * CELL, 0, (cell / 16) * CELL);
        cell++;
        for (int cx = site.getX() >> 4; cx <= (site.getX() + CELL) >> 4; cx++) {
            for (int cz = site.getZ() >> 4; cz <= (site.getZ() + CELL) >> 4; cz++) level.setChunkForced(cx, cz, true);
        }
        StagedMachine.Placed made = StagedMachine.place(level, site, def, step);
        if (made == null) {
            index++;
            return;
        }
        if (step.kind.equals("multiblock")) {
            step.pass("formed");
            index++;
            return;
        }
        var found = level.getRecipeManager().byKey(new ResourceLocation(step.recipe)).orElse(null);
        if (!(found instanceof GTRecipe gt)) {
            step.fail("recipe not loaded on the server");
            index++;
            return;
        }
        String problem = StagedMachine.feed(made, gt);
        if (problem != null && problem.startsWith("no input slot")) {
            StagedMachine.Placed bigger = StagedMachine.biggerBuses(level, made, step);
            if (bigger != null) {
                made = bigger;
                problem = StagedMachine.feed(made, gt);
                if (problem != null) problem += " (with bigger input buses)";
            }
        }
        if (problem != null) {
            step.fail(problem);
            index++;
            return;
        }
        placed = made;
        recipe = gt;
        waited = 0;
    }

    private void next() {
        placed = null;
        recipe = null;
        index++;
    }

    private void write() {
        StringBuilder sb = new StringBuilder();
        int pass = 0, fail = 0, skip = 0;
        for (StagedStep s : steps) {
            sb.append(s.toJson()).append('\n');
            switch (s.result) {
                case "pass" -> pass++;
                case "fail" -> fail++;
                default -> skip++;
            }
        }
        try {
            Files.writeString(out, sb.toString());
        } catch (IOException e) {
            OmegaQA.LOGGER.error("[omegaqa staged] cannot write {}", out, e);
        }
        OmegaQA.LOGGER.info("[omegaqa staged] done: {} pass, {} fail, {} skip -> {}", pass, fail, skip, out);
    }
}
