package com.typeomega.qa.perf.client;

import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.Widget;
import dev.emi.emi.api.widget.WidgetHolder;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** EMI side of {@link ClientBenchProbe}: reload state, a sorted recipe dump and multiblock page timings. */
final class EmiProbe {

    private EmiProbe() {}

    /** EMI's reload flag lives outside its API; read it by reflection so only the API is compiled against. */
    static boolean loaded() {
        try {
            return (boolean) Class.forName("dev.emi.emi.runtime.EmiReloadManager").getMethod("isLoaded").invoke(null);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    static Map<String, Object> dumpAndTime(Path dump) throws IOException {
        Map<String, Object> out = new LinkedHashMap<>();
        var manager = EmiApi.getRecipeManager();
        List<String> lines = new ArrayList<>();
        List<EmiRecipe> multiblocks = new ArrayList<>();
        int recipes = 0;
        for (EmiRecipeCategory category : manager.getCategories()) {
            for (EmiRecipe recipe : manager.getRecipes(category)) {
                recipes++;
                lines.add(category.getId() + " | " + recipe.getId() + " | in=" + list(recipe.getInputs()) +
                        " | out=" + list(recipe.getOutputs()) + " | cat=" + list(recipe.getCatalysts()));
                if (category.getId().getPath().contains("multiblock")) multiblocks.add(recipe);
            }
        }
        lines.sort(null);
        try (Writer w = Files.newBufferedWriter(dump)) {
            for (String line : lines) w.write(line + "\n");
        }
        out.put("emi_categories", manager.getCategories().size());
        out.put("emi_recipes", recipes);

        // First opening of each multiblock page: the work EMI does when the page is shown.
        List<Map.Entry<String, Double>> times = new ArrayList<>();
        double total = 0;
        // EN: A JFR recording of only this phase, when a jfr.flag file sits next to the output.
        // PT: Uma gravação JFR só desta fase, quando há um arquivo jfr.flag ao lado da saída.
        // ZH: 当输出旁存在 jfr.flag 文件时，仅录制此阶段的 JFR。
        jdk.jfr.Recording recording = null;
        if (Files.exists(dump.resolveSibling("jfr.flag"))) {
            try {
                recording = new jdk.jfr.Recording(jdk.jfr.Configuration.getConfiguration("profile"));
                recording.start();
            } catch (java.text.ParseException e) {
                recording = null;
            }
        }
        for (EmiRecipe recipe : multiblocks) {
            long t0 = System.nanoTime();
            recipe.addWidgets(new WidgetHolder() {

                @Override
                public int getWidth() {
                    return recipe.getDisplayWidth();
                }

                @Override
                public int getHeight() {
                    return recipe.getDisplayHeight();
                }

                @Override
                public <T extends Widget> T add(T widget) {
                    return widget;
                }
            });
            double ms = (System.nanoTime() - t0) / 1e6;
            total += ms;
            times.add(Map.entry(String.valueOf(recipe.getId()), ms));
        }
        if (recording != null) {
            recording.stop();
            recording.dump(Path.of(dump + ".jfr"));
            recording.close();
        }
        times.sort(Map.Entry.<String, Double>comparingByValue(Comparator.reverseOrder()));
        Map<String, Double> top = new LinkedHashMap<>();
        for (var e : times.subList(0, Math.min(15, times.size())))
            top.put(e.getKey(), Math.round(e.getValue() * 10) / 10.0);
        out.put("multiblock_pages", multiblocks.size());
        out.put("multiblock_first_open_total_ms", Math.round(total));
        out.put("multiblock_first_open_top_ms", top);
        return out;
    }

    private static String list(List<? extends EmiIngredient> ingredients) {
        StringBuilder sb = new StringBuilder("[");
        for (EmiIngredient ingredient : ingredients) {
            sb.append('{');
            for (EmiStack stack : ingredient.getEmiStacks()) {
                sb.append(stack.getId()).append('x').append(stack.getAmount()).append(';');
            }
            sb.append("n=").append(ingredient.getAmount()).append(",c=").append(ingredient.getChance()).append('}');
        }
        return sb.append(']').toString();
    }

    /** Opens the EMI page of {@code id}; the outcome as text. */
    static String open(String id) {
        for (var category : EmiApi.getRecipeManager().getCategories()) {
            for (EmiRecipe recipe : EmiApi.getRecipeManager().getRecipes(category)) {
                if (id.equals(String.valueOf(recipe.getId()))) {
                    EmiApi.displayRecipe(recipe);
                    return "opened in " + category.getId();
                }
            }
        }
        return "not found";
    }
}
