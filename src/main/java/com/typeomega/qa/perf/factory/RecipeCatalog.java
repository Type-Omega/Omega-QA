package com.typeomega.qa.perf.factory;

import com.gregtechceu.gtceu.api.GTValues;
import com.gregtechceu.gtceu.api.capability.recipe.FluidRecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.ItemRecipeCapability;
import com.gregtechceu.gtceu.api.machine.MachineDefinition;
import com.gregtechceu.gtceu.api.machine.MultiblockMachineDefinition;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.GTRecipeType;
import com.gregtechceu.gtceu.api.recipe.RecipeHelper;
import com.gregtechceu.gtceu.api.recipe.content.Content;
import com.gregtechceu.gtceu.api.recipe.ingredient.FluidIngredient;
import com.gregtechceu.gtceu.api.registry.GTRegistries;
import com.gregtechceu.gtceu.common.data.GTRecipeTypes;
import com.gregtechceu.gtceu.common.item.IntCircuitBehaviour;
import com.gregtechceu.gtceu.common.recipe.condition.DimensionCondition;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraftforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Deterministic catalog of real pack recipes for single-block machines, multi-step chains,
 * generators, and multiblocks. Filters out recipes with unsatisfied world conditions (cleanroom,
 * research, adjacent fluids) so machines stay continuously active.
 */
public final class RecipeCatalog {

    public record Spec(GTRecipe recipe, int baseTier, int circuit, List<ItemStack> itemInputs,
                       List<ItemStack> nonConsumedItems, List<FluidStack> fluidInputs, List<ItemStack> itemOutputs,
                       List<FluidStack> fluidOutputs) {}

    public record ChainStep(MachineDefinition machine, Spec spec) {}

    public record ChainTemplate(List<ChainStep> steps) {}

    private final Map<String, MachineDefinition[]> singleBlockFamilies = new TreeMap<>();
    private final Map<String, MachineDefinition[]> generatorFamilies = new TreeMap<>();
    private final Map<GTRecipeType, List<Spec>> specsByType = new LinkedHashMap<>();

    private RecipeCatalog() {}

    public static RecipeCatalog build(ServerLevel level) {
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.discoverMachines();
        catalog.discoverRecipes(level);
        return catalog;
    }

    private void discoverMachines() {
        List<MachineDefinition> all = new ArrayList<>();
        for (MachineDefinition def : GTRegistries.MACHINES) {
            if (def != null && !(def instanceof MultiblockMachineDefinition)) {
                all.add(def);
            }
        }
        all.sort(Comparator.comparing(d -> d.getId().toString()));
        for (MachineDefinition def : all) {
            int tier = def.getTier();
            if (tier < GTValues.LV || tier > GTValues.ZPM) continue;
            String path = def.getId().getPath();
            String ns = def.getId().getNamespace();
            if (!"gtceu".equals(ns) && !"gtna".equals(ns) && !"typeomega".equals(ns)) continue;
            if (isExcludedSingleBlock(path)) continue;
            String family = stripTierPrefix(path, tier);
            if (family == null) continue;
            GTRecipeType[] types = def.getRecipeTypes();
            if (types == null || types.length == 0 || types[0] == null) continue;
            if (path.endsWith("combustion") || path.endsWith("steam_turbine") || path.endsWith("gas_turbine") ||
                    path.endsWith("rocket_engine")) {
                generatorFamilies.computeIfAbsent(family, k -> new MachineDefinition[GTValues.TIER_COUNT])[tier] = def;
            } else {
                singleBlockFamilies.computeIfAbsent(family,
                        k -> new MachineDefinition[GTValues.TIER_COUNT])[tier] = def;
            }
        }
    }

    private static boolean isExcludedSingleBlock(String path) {
        return path.contains("scanner") || path.contains("world_accelerator") ||
                path.contains("miner") || path.contains("pump") || path.contains("fisher") ||
                path.contains("block_breaker") || path.contains("item_collector") || path.contains("buffer") ||
                path.contains("charger") || path.contains("transformer") || path.contains("diode") ||
                path.contains("converter") || path.contains("hatch") || path.contains("bus") ||
                path.contains("hull") || path.contains("chest") || path.contains("tank") ||
                path.contains("creative");
    }

    private static String stripTierPrefix(String path, int tier) {
        String prefix = GTValues.VN[tier].toLowerCase(java.util.Locale.ROOT) + "_";
        if (path.startsWith(prefix)) return path.substring(prefix.length());
        return null;
    }

    private void discoverRecipes(ServerLevel level) {
        List<GTRecipe> all = new ArrayList<>();
        for (var r : level.getRecipeManager().getRecipes()) {
            if (r instanceof GTRecipe gt && gt.recipeType != null) all.add(gt);
        }
        all.sort(Comparator.comparing(r -> r.id.toString()));
        ResourceLocation dimId = level.dimension().location();
        for (GTRecipe recipe : all) {
            Spec spec = extractSpec(recipe, dimId);
            if (spec != null) {
                specsByType.computeIfAbsent(recipe.recipeType, k -> new ArrayList<>()).add(spec);
            }
        }
        // EN: Electric Furnace wraps vanilla SmeltingRecipe via FURNACE_RECIPES proxy.
        // PT: A Electric Furnace encapsula SmeltingRecipe vanilla via proxy FURNACE_RECIPES.
        // ZH: 电力熔炉通过 FURNACE_RECIPES 代理封装原版 SmeltingRecipe。
        List<SmeltingRecipe> smelting = new ArrayList<>(level.getRecipeManager().getAllRecipesFor(RecipeType.SMELTING));
        smelting.sort(Comparator.comparing(r -> r.getId().toString()));
        for (SmeltingRecipe sr : smelting) {
            if (sr.getIngredients().isEmpty()) continue;
            ItemStack[] choices = sr.getIngredients().get(0).getItems();
            if (choices.length == 0 || choices[0].isEmpty()) continue;
            ItemStack out = sr.getResultItem(level.registryAccess());
            if (out.isEmpty()) continue;
            GTRecipe dummy = GTRecipeTypes.FURNACE_RECIPES
                    .recipeBuilder(sr.getId())
                    .inputItems(choices[0].copyWithCount(1))
                    .outputItems(out.copy())
                    .duration(Math.max(20, sr.getCookingTime()))
                    .EUt(4)
                    .buildRawRecipe();
            specsByType.computeIfAbsent(GTRecipeTypes.FURNACE_RECIPES, k -> new ArrayList<>())
                    .add(new Spec(dummy, GTValues.LV, -1, List.of(choices[0].copyWithCount(1)), List.of(), List.of(),
                            List.of(out.copy()), List.of()));
        }
    }

    private static Spec extractSpec(GTRecipe recipe, ResourceLocation dimId) {
        if (recipe.duration <= 0) return null;
        int baseTier = Math.max(GTValues.LV, RecipeHelper.getPreOCRecipeEuTier(recipe));
        if (baseTier > GTValues.ZPM) return null;
        for (var cond : recipe.conditions) {
            if (cond instanceof DimensionCondition dc) {
                if (!dc.getDimension().location().equals(dimId)) return null;
                continue;
            }
            String name = cond.getClass().getSimpleName();
            if (name.contains("Cleanroom") || name.contains("Research") ||
                    name.contains("Quest") || name.contains("Biome") ||
                    name.contains("Day") || name.contains("Raining") || name.contains("Thunder") ||
                    name.contains("Vent") || name.contains("Environmental")) {
                return null;
            }
            if (name.contains("Adjacent") && !"rock_crusher".equals(recipe.recipeType.registryName.getPath())) {
                return null;
            }
        }
        int circuit = -1;
        List<ItemStack> items = new ArrayList<>();
        List<ItemStack> catalysts = new ArrayList<>();
        for (Content c : recipe.getInputContents(ItemRecipeCapability.CAP)) {
            Ingredient ing = ItemRecipeCapability.CAP.of(c.content);
            ItemStack[] choices = ing.getItems();
            if (choices.length == 0 || choices[0].isEmpty()) return null;
            ItemStack stack = choices[0].copy();
            if (IntCircuitBehaviour.isIntegratedCircuit(stack)) {
                circuit = IntCircuitBehaviour.getCircuitConfiguration(stack);
                continue;
            }
            if (c.chance == 0) {
                catalysts.add(stack);
            } else {
                items.add(stack);
            }
        }
        List<FluidStack> fluids = new ArrayList<>();
        for (Content c : recipe.getInputContents(FluidRecipeCapability.CAP)) {
            FluidIngredient fing = FluidRecipeCapability.CAP.of(c.content);
            FluidStack[] stacks = fing.getStacks();
            if (stacks.length == 0 || stacks[0].isEmpty()) return null;
            fluids.add(stacks[0].copy());
        }
        if (items.isEmpty() && fluids.isEmpty() && circuit < 0) return null;
        if (items.size() + catalysts.size() > 6 || fluids.size() > 4) return null;
        List<ItemStack> outItems = RecipeHelper.getOutputItems(recipe);
        List<FluidStack> outFluids = RecipeHelper.getOutputFluids(recipe);
        return new Spec(recipe, baseTier, circuit, items, catalysts, fluids, outItems, outFluids);
    }

    public List<String> activeSingleBlockFamilies() {
        List<String> out = new ArrayList<>();
        for (var entry : singleBlockFamilies.entrySet()) {
            if (hasAnyMachineAndRecipe(entry.getValue())) out.add(entry.getKey());
        }
        return out;
    }

    public List<String> activeGeneratorFamilies() {
        List<String> out = new ArrayList<>();
        for (var entry : generatorFamilies.entrySet()) {
            if (hasAnyMachineAndRecipe(entry.getValue())) out.add(entry.getKey());
        }
        return out;
    }

    private boolean hasAnyMachineAndRecipe(MachineDefinition[] defs) {
        for (int t = GTValues.LV; t <= GTValues.ZPM; t++) {
            MachineDefinition def = defs[t];
            if (def != null && !specsForSingleBlock(def, t).isEmpty()) return true;
        }
        return false;
    }

    public MachineDefinition[] singleBlockFamily(String family) {
        return singleBlockFamilies.get(family);
    }

    public MachineDefinition[] generatorFamily(String family) {
        return generatorFamilies.get(family);
    }

    /** Returns recipes usable by a single-block of {@code machineTier} (fits in 4 adjacent creative faces). */
    public List<Spec> specsForSingleBlock(MachineDefinition def, int machineTier) {
        GTRecipeType[] types = def.getRecipeTypes();
        if (types == null || types.length == 0 || types[0] == null) return List.of();
        GTRecipeType type = types[0];
        List<Spec> all = specsByType.getOrDefault(type, List.of());
        int maxItemSlots = Math.max(1, type.getMaxInputs(ItemRecipeCapability.CAP));
        int maxFluidSlots = type.getMaxInputs(FluidRecipeCapability.CAP);
        int maxItemOut = Math.max(1, type.getMaxOutputs(ItemRecipeCapability.CAP));
        int maxFluidOut = type.getMaxOutputs(FluidRecipeCapability.CAP);
        List<Spec> fit = new ArrayList<>();
        for (Spec s : all) {
            if (s.baseTier > machineTier) continue;
            if (s.itemInputs.size() + s.nonConsumedItems.size() > maxItemSlots) continue;
            if (s.fluidInputs.size() > maxFluidSlots) continue;
            if (s.itemOutputs.size() > maxItemOut || s.fluidOutputs.size() > maxFluidOut) continue;
            if (s.itemInputs.size() + s.fluidInputs.size() > 3) continue;
            fit.add(s);
        }
        if (fit.isEmpty()) {
            // Allow up to 6 inputs (e.g. circuit_assembler) fed via pipe bridge if 3-input limit matched nothing.
            for (Spec s : all) {
                if (s.baseTier > machineTier) continue;
                if (s.itemInputs.size() + s.nonConsumedItems.size() > maxItemSlots) continue;
                if (s.fluidInputs.size() > maxFluidSlots) continue;
                if (s.itemOutputs.size() > maxItemOut || s.fluidOutputs.size() > maxFluidOut) continue;
                fit.add(s);
            }
        }
        return fit;
    }

    public List<Spec> specsForMultiblock(MultiblockMachineDefinition def, int maxTier, int maxCoilTemp) {
        List<Spec> fit = new ArrayList<>();
        GTRecipeType[] types = def.getRecipeTypes();
        if (types == null) return fit;
        for (GTRecipeType type : types) {
            if (type == null) continue;
            for (Spec s : specsByType.getOrDefault(type, List.of())) {
                if (s.baseTier > maxTier) continue;
                if (s.recipe.data.contains("ebf_temp") && s.recipe.data.getInt("ebf_temp") > maxCoilTemp) continue;
                fit.add(s);
            }
        }
        return fit;
    }

    /**
     * Finds deterministic 2-step or 3-step processing chains where step i's output item feeds
     * step i+1's sole consumed item input, with step i running at least as fast as step i+1.
     */
    public List<ChainTemplate> buildChainTemplates(int maxTemplates) {
        List<ChainTemplate> chains = new ArrayList<>();
        List<String> families = activeSingleBlockFamilies();
        // EN: Index 1-item-input recipes by item ID so we can link real producer -> consumer pairs.
        // PT: Indexa receitas de 1 entrada de item por ID para ligar pares reais produtor -> consumidor.
        // ZH: 按物品 ID 索引单输入配方，以连接真实的上游产出 -> 下游消耗链。
        Map<ResourceLocation, List<ChainStep>> consumersByItem = new LinkedHashMap<>();
        for (String fam : families) {
            MachineDefinition[] defs = singleBlockFamilies.get(fam);
            for (int t = GTValues.LV; t <= GTValues.HV; t++) {
                MachineDefinition def = defs[t];
                if (def == null) continue;
                for (Spec s : specsForSingleBlock(def, t)) {
                    if (s.itemInputs.size() == 1 && s.fluidInputs.isEmpty() && s.nonConsumedItems.isEmpty()) {
                        ItemStack in = s.itemInputs.get(0);
                        ResourceLocation itemId = net.minecraftforge.registries.ForgeRegistries.ITEMS
                                .getKey(in.getItem());
                        if (itemId != null) {
                            consumersByItem.computeIfAbsent(itemId, k -> new ArrayList<>())
                                    .add(new ChainStep(def, s));
                        }
                    }
                }
            }
        }
        for (String fam : families) {
            MachineDefinition[] defs = singleBlockFamilies.get(fam);
            for (int t = GTValues.LV; t <= GTValues.EV; t++) {
                MachineDefinition defA = defs[t];
                if (defA == null) continue;
                for (Spec specA : specsForSingleBlock(defA, t)) {
                    if (specA.itemOutputs.size() != 1 || !specA.fluidOutputs.isEmpty()) continue;
                    ItemStack outA = specA.itemOutputs.get(0);
                    ResourceLocation outId = net.minecraftforge.registries.ForgeRegistries.ITEMS
                            .getKey(outA.getItem());
                    List<ChainStep> nexts = outId == null ? null : consumersByItem.get(outId);
                    if (nexts == null || nexts.isEmpty()) continue;
                    for (ChainStep stepB : nexts) {
                        if (stepB.machine.equals(defA)) continue;
                        ItemStack inB = stepB.spec.itemInputs.get(0);
                        if (outA.getCount() < inB.getCount()) continue;
                        // EN: Require step A to run >= 2x faster than step B at equal voltage tier so buffers stay
                        // full.
                        // PT: Exige que a etapa A seja >= 2x mais rápida que B no mesmo tier para manter os buffers
                        // cheios.
                        // ZH: 要求上游在同等电压下至少比下游快 2 倍，保证串联产线不缺料。
                        if (specA.recipe.duration * inB.getCount() * 2L >
                                (long) stepB.spec.recipe.duration * outA.getCount()) {
                            continue;
                        }
                        // Try extending to a 3-step chain if possible.
                        ChainStep stepC = findStepC(stepB, consumersByItem, defA);
                        if (stepC != null) {
                            chains.add(new ChainTemplate(List.of(new ChainStep(defA, specA), stepB, stepC)));
                        } else {
                            chains.add(new ChainTemplate(List.of(new ChainStep(defA, specA), stepB)));
                        }
                        if (chains.size() >= maxTemplates) return chains;
                        break;
                    }
                }
            }
        }
        return chains;
    }

    private static ChainStep findStepC(ChainStep stepB, Map<ResourceLocation, List<ChainStep>> consumersByItem,
                                       MachineDefinition defA) {
        if (stepB.spec.itemOutputs.size() != 1 || !stepB.spec.fluidOutputs.isEmpty()) return null;
        ItemStack outB = stepB.spec.itemOutputs.get(0);
        ResourceLocation outId = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(outB.getItem());
        List<ChainStep> nexts = outId == null ? null : consumersByItem.get(outId);
        if (nexts == null) return null;
        for (ChainStep stepC : nexts) {
            if (stepC.machine.equals(defA) || stepC.machine.equals(stepB.machine)) continue;
            int inC = stepC.spec.itemInputs.get(0).getCount();
            if (outB.getCount() >= inC &&
                    stepB.spec.recipe.duration * inC <= stepC.spec.recipe.duration * outB.getCount()) {
                return stepC;
            }
        }
        return null;
    }
}
