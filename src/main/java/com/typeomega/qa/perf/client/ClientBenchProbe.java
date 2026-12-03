package com.typeomega.qa.perf.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.DataPackConfig;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

import com.google.gson.GsonBuilder;
import com.typeomega.qa.OmegaQA;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Client benchmark probe, only active when armed (see {@link #outPath()}): records the time to the title
 * screen, creates a new world with a fixed seed, records the join and the EMI reload, dumps every EMI recipe (for
 * ON/OFF parity) and times the first opening of every multiblock page, then the live heap, and quits.
 * <p>
 * EN: Times are seconds since JVM start, so the launcher is not counted. The world name carries the launch time, so
 * each run generates a fresh world.
 * PT: Os tempos são segundos desde o início da JVM, então o launcher não conta. O nome do mundo leva a hora do
 * lançamento, então cada execução gera um mundo novo.
 * ZH: 时间为自 JVM 启动起的秒数，不计启动器。世界名包含启动时间，因此每次运行都会生成新世界。
 */
public final class ClientBenchProbe {

    /**
     * Output path from {@code -Domegaqa.clientBench} or, for launchers that fix the JVM flags, the first line of
     * {@code config/omegaqa-clientbench.txt} (deleted when read, so it arms one run).
     */
    static final java.util.List<String> SCRIPT = new java.util.ArrayList<>();
    private static final String OUT = outPath();
    private static final long SEED = 4242L;
    private static final Map<String, Object> RESULT = new LinkedHashMap<>();
    private static int state;
    private static int wait;

    private ClientBenchProbe() {}

    private static String outPath() {
        String prop = System.getProperty("omegaqa.clientBench", "");
        if (!prop.isEmpty()) return prop;
        Path flag = net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get().resolve("omegaqa-clientbench.txt");
        try {
            if (!Files.exists(flag)) return "";
            var lines = Files.readAllLines(flag);
            Files.delete(flag);
            // Lines after the first are a scene script (see SceneScript), run once the world and EMI are ready.
            for (String l : lines.subList(1, lines.size())) if (!l.isBlank()) SCRIPT.add(l.strip());
            return lines.get(0).strip();
        } catch (IOException | IndexOutOfBoundsException e) {
            return "";
        }
    }

    public static void init() {
        if (OUT.isEmpty()) return;
        MinecraftForge.EVENT_BUS.addListener(ClientBenchProbe::onTick);
        OmegaQA.LOGGER.info("[omegaqa bench] client probe active, writing {}", OUT);
    }

    static double since() {
        return (System.currentTimeMillis() - ManagementFactory.getRuntimeMXBean().getStartTime()) / 1000.0;
    }

    private static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        try {
            switch (state) {
                case 0 -> {
                    // EN: Startup prompts (mod update notices, the accessibility welcome) wait for a click that never
                    // EN: comes in a headless bench; send them to the title screen.
                    // PT: Avisos da inicialização (atualização de mods, boas-vindas de acessibilidade) esperam um
                    // clique
                    // PT: que nunca vem numa bancada sem tela; manda para o menu principal.
                    // ZH: 启动时的提示（模组更新提醒、无障碍欢迎页）在无头测试中等不到点击；直接转到标题界面。
                    if (mc.getOverlay() == null &&
                            (mc.screen instanceof net.minecraft.client.gui.screens.ConfirmScreen ||
                                    mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen)) {
                        mc.setScreen(new TitleScreen());
                    }
                    if (mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
                        RESULT.put("title_s", since());
                        state = 1;
                        wait = 20;
                    }
                }
                case 1 -> {
                    if (--wait > 0) return;
                    RESULT.put("create_start_s", since());
                    createWorld(mc);
                    state = 2;
                }
                case 2 -> {
                    if (mc.player != null && mc.level != null && mc.screen == null) {
                        RESULT.put("joined_s", since());
                        state = 3;
                    }
                }
                case 3 -> {
                    if (EmiProbe.loaded()) {
                        RESULT.put("emi_loaded_s", since());
                        state = 4;
                        wait = 40;
                    }
                }
                case 4 -> {
                    if (--wait > 0) return;
                    if (!SCRIPT.isEmpty()) {
                        state = 6;
                        return;
                    }
                    RESULT.putAll(EmiProbe.dumpAndTime(Path.of(OUT + ".recipes.txt")));
                    RESULT.putAll(heap());
                    write();
                    state = 5;
                    mc.stop();
                }
                case 6 -> {
                    if (SceneScript.step(mc, SCRIPT, Path.of(OUT).getParent(), RESULT)) return;
                    write();
                    state = 5;
                    mc.stop();
                }
                default -> {}
            }
        } catch (Throwable t) {
            OmegaQA.LOGGER.error("[omegaqa bench] probe failed at state {}", state, t);
            RESULT.put("error", t.toString());
            write();
            state = 5;
            mc.stop();
        }
    }

    private static void createWorld(Minecraft mc) {
        String name = "bench-" + ManagementFactory.getRuntimeMXBean().getStartTime();
        LevelSettings settings = new LevelSettings(name, GameType.CREATIVE, false, Difficulty.NORMAL, true,
                new GameRules(), new WorldDataConfiguration(DataPackConfig.DEFAULT,
                        net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));
        mc.createWorldOpenFlows().createFreshLevel(name, settings, new WorldOptions(SEED, true, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.NORMAL)
                        .value().createWorldDimensions());
    }

    private static Map<String, Object> heap() {
        for (int i = 0; i < 3; i++) System.gc();
        Runtime rt = Runtime.getRuntime();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("live_heap_mb", (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024));
        out.put("max_heap_mb", rt.maxMemory() / (1024 * 1024));
        return out;
    }

    private static void write() {
        try {
            Files.writeString(Path.of(OUT), new GsonBuilder().setPrettyPrinting().create().toJson(RESULT));
        } catch (IOException e) {
            OmegaQA.LOGGER.error("[omegaqa bench] cannot write {}", OUT, e);
        }
    }
}
