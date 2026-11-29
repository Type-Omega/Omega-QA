package com.typeomega.qa.perf.factory;

import com.gregtechceu.gtceu.api.blockentity.MetaMachineBlockEntity;
import com.gregtechceu.gtceu.api.capability.IControllable;
import com.gregtechceu.gtceu.api.cover.CoverDefinition;
import com.gregtechceu.gtceu.common.data.GTCovers;
import com.gregtechceu.gtceu.common.data.GTItems;
import com.gregtechceu.gtceu.common.data.GTMachines;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.registries.ForgeRegistries;

import appeng.api.config.Actionable;
import appeng.api.config.Settings;
import appeng.api.config.YesNo;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.parts.IPartHost;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.util.AEColor;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.core.definitions.AEParts;
import com.typeomega.qa.OmegaQA;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Optional AE2 network section for {@code /omegaqa bench factory}: places ME Controllers,
 * Drives holding ~500 distinct item types, Pattern Providers + Molecular Assemblers, Crafting CPUs,
 * ME Interfaces fed by Creative Chests, and Export Buses with Crafting Cards so continuous
 * autocrafting jobs run during the benchmark window.
 * Only loaded when AE2 is present at runtime.
 */
public final class Ae2FactorySection {

    public record Result(int blocksPlaced, int storedTypesTarget, BlockPos drivePos) {}

    private static ServerLevel pendingLevel;
    private static BlockPos pendingDrivePos;
    private static int pendingDelayTicks;
    private static int pendingTargetTypes;
    private static final List<ItemStack> PENDING_BULK = new ArrayList<>();

    private Ae2FactorySection() {}

    public static Result build(ServerLevel level, BlockPos origin, FactoryProfile profile) {
        for (int cx = (origin.getX() - 4) >> 4; cx <= (origin.getX() + 40) >> 4; cx++) {
            for (int cz = (origin.getZ() - 10) >> 4; cz <= (origin.getZ() + 10) >> 4; cz++) {
                level.setChunkForced(cx, cz, true);
            }
        }
        int placed = 0;
        // 2x2x2 ME Controller core + Creative Energy Cell
        for (int dx = 0; dx < 2; dx++) {
            for (int dy = 0; dy < 2; dy++) {
                for (int dz = 0; dz < 2; dz++) {
                    level.setBlockAndUpdate(origin.offset(dx, dy, dz), AEBlocks.CONTROLLER.block().defaultBlockState());
                    placed++;
                }
            }
        }
        level.setBlockAndUpdate(origin.offset(-1, 0, 0), AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
        level.setBlockAndUpdate(origin.offset(-1, 1, 0), AEBlocks.DENSE_ENERGY_CELL.block().defaultBlockState());
        placed += 2;

        // 2 ME Drives on top of controller (20 * 63 = 1260 type slots for ~500 types)
        BlockPos drivePos = origin.offset(0, 2, 0);
        for (int i = 0; i < 2; i++) {
            BlockPos dp = origin.offset(0, 2, i);
            level.setBlockAndUpdate(dp, AEBlocks.DRIVE.block().defaultBlockState());
            placed++;
            if (level.getBlockEntity(dp) instanceof DriveBlockEntity drive) {
                for (int slot = 0; slot < 10; slot++) {
                    drive.getInternalInventory().setItemDirect(slot, AEItems.ITEM_CELL_256K.stack());
                }
            }
        }

        // Two dense smart cable spines extending along +X from controller (z=1 for CPUs/Providers, z=0 for
        // Buses/Interfaces)
        int cpuCount = profile == FactoryProfile.SMALL ? 2 : (profile == FactoryProfile.REFERENCE ? 8 : 16);
        int pairCount = profile == FactoryProfile.SMALL ? 4 : (profile == FactoryProfile.REFERENCE ? 14 : 16);
        int spineLen = Math.max(cpuCount * 3, pairCount + 4);
        for (int x = 0; x < spineLen; x++) {
            placeCable(level, origin.offset(2 + x, 0, 1), true);
            placeCable(level, origin.offset(2 + x, 0, 0), true);
            placed += 2;
        }

        // Crafting CPUs (spaced 1 block apart so each 2x2x2 forms its own CPU)
        // EN: 1-block X spacing prevents adjacent AE2 crafting units from merging into a single CPU.
        // PT: O espaçamento de 1 bloco em X evita que CPUs AE2 adjacentes se fundam numa única CPU.
        // ZH: X 方向间隔 1 格可防止相邻 AE2 合成单元合并成同一台 CPU。
        for (int c = 0; c < cpuCount; c++) {
            int bx = 2 + c * 3;
            for (int dx = 0; dx < 2; dx++) {
                for (int dz = 0; dz < 2; dz++) {
                    BlockPos p0 = origin.offset(bx + dx, 0, 2 + dz);
                    BlockPos p1 = origin.offset(bx + dx, 1, 2 + dz);
                    level.setBlockAndUpdate(p0, AEBlocks.CRAFTING_STORAGE_64K.block().defaultBlockState());
                    level.setBlockAndUpdate(p1, AEBlocks.CRAFTING_ACCELERATOR.block().defaultBlockState());
                    placed += 2;
                }
            }
        }

        // Collect real 1-ingredient crafting recipes for continuous molecular assembler crafting
        List<CraftingJobSpec> craftJobs = findSimpleCraftingRecipes(level, pairCount);
        PENDING_BULK.clear();

        // Pattern Providers + Molecular Assemblers + Export Buses (with Crafting Card) + ME Interfaces
        for (int i = 0; i < pairCount; i++) {
            int x = 2 + i;
            BlockPos providerPos = origin.offset(x, 1, 1);
            BlockPos assemblerPos = origin.offset(x, 2, 1);
            level.setBlockAndUpdate(providerPos, AEBlocks.PATTERN_PROVIDER.block().defaultBlockState());
            level.setBlockAndUpdate(assemblerPos, AEBlocks.MOLECULAR_ASSEMBLER.block().defaultBlockState());
            placed += 2;

            if (i < craftJobs.size() &&
                    level.getBlockEntity(providerPos) instanceof PatternProviderBlockEntity provider) {
                CraftingJobSpec job = craftJobs.get(i);
                ItemStack pattern = PatternDetailsHelper.encodeCraftingPattern(job.recipe, job.inputs9, job.output,
                        false, true);
                if (!pattern.isEmpty()) {
                    provider.getLogic().getPatternInv().addItems(pattern);
                }

                // Export Bus on cable facing NORTH into a Wooden Crate with Item Voiding cover
                BlockPos busPos = origin.offset(x, 0, -1);
                BlockPos cratePos = origin.offset(x, 0, -2);
                level.setBlockAndUpdate(cratePos, GTMachines.WOODEN_CRATE.getBlock().defaultBlockState());
                if (level.getBlockEntity(cratePos) instanceof MetaMachineBlockEntity mbe) {
                    CoverDefinition voidDef = GTCovers.ITEM_VOIDING;
                    if (voidDef != null && mbe.getMetaMachine().getCoverContainer()
                            .canPlaceCoverOnSide(voidDef, Direction.UP)) {
                        if (mbe.getMetaMachine().getCoverContainer().placeCoverOnSide(Direction.UP,
                                GTItems.COVER_ITEM_VOIDING.asStack(), voidDef, null) &&
                                mbe.getMetaMachine().getCoverContainer()
                                        .getCoverAtSide(Direction.UP) instanceof IControllable ctrl) {
                            ctrl.setWorkingEnabled(true);
                        }
                    }
                }
                level.setBlockAndUpdate(busPos, AEBlocks.CABLE_BUS.block().defaultBlockState());
                if (level.getBlockEntity(busPos) instanceof IPartHost host) {
                    host.addPart(AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT), null, null);
                    var part = host.addPart(AEParts.EXPORT_BUS.asItem(), Direction.NORTH, null);
                    if (part != null) {
                        part.getUpgrades().addItems(AEItems.CRAFTING_CARD.stack());
                        for (int sc = 0; sc < 3; sc++) {
                            part.getUpgrades().addItems(AEItems.SPEED_CARD.stack());
                        }
                        part.getConfigManager().putSetting(Settings.CRAFT_ONLY, YesNo.YES);
                        part.getConfig().setStack(0, new GenericStack(AEItemKey.of(job.output), 1));
                    }
                }
                placed += 3;

                // ME Interface + Creative Chest supplying raw input
                BlockPos ifacePos = origin.offset(x, 1, -1);
                BlockPos chestPos = origin.offset(x, 2, -1);
                level.setBlockAndUpdate(ifacePos, AEBlocks.INTERFACE.block().defaultBlockState());
                MachineSetupHelper.placeCreativeChest(level, chestPos, Direction.DOWN, job.rawInput, 64);
                placed += 2;
                PENDING_BULK.add(job.rawInput);
            }
        }

        int targetTypes = profile == FactoryProfile.SMALL ? 200 : 500;
        pendingLevel = level;
        pendingDrivePos = drivePos;
        pendingTargetTypes = targetTypes;
        pendingDelayTicks = 25;
        return new Result(placed, targetTypes, drivePos);
    }

    public static void tickPending() {
        if (pendingLevel == null || pendingDrivePos == null) return;
        if (--pendingDelayTicks > 0) return;
        ServerLevel level = pendingLevel;
        BlockPos dp = pendingDrivePos;
        int target = pendingTargetTypes;
        pendingLevel = null;
        pendingDrivePos = null;
        if (!(level.getBlockEntity(dp) instanceof DriveBlockEntity drive)) return;
        IGrid grid = drive.getMainNode().getGrid();
        if (grid == null) return;
        var inv = grid.getStorageService().getInventory();
        int inserted = 0;
        List<Item> items = new ArrayList<>(ForgeRegistries.ITEMS.getValues());
        items.sort(Comparator.comparing(i -> String.valueOf(ForgeRegistries.ITEMS.getKey(i))));
        for (Item item : items) {
            if (inserted >= target) break;
            if (item == Items.AIR) continue;
            AEItemKey key = AEItemKey.of(item);
            if (key == null) continue;
            long put = inv.insert(key, 1024, Actionable.MODULATE, IActionSource.empty());
            if (put > 0) inserted++;
        }
        for (ItemStack bulk : PENDING_BULK) {
            AEItemKey key = AEItemKey.of(bulk);
            if (key != null) {
                inv.insert(key, 65_536, Actionable.MODULATE, IActionSource.empty());
            }
        }
        int busyCpus = (int) grid.getCraftingService().getCpus().stream().filter(c -> c.isBusy()).count();
        OmegaQA.LOGGER.info("BENCH ae2 populated_types={} cpus={} busy_cpus={}",
                inserted, grid.getCraftingService().getCpus().size(), busyCpus);
    }

    public static String summary(ServerLevel level, BlockPos drivePos) {
        if (!(level.getBlockEntity(drivePos) instanceof DriveBlockEntity drive)) return "ae2=missing";
        IGrid grid = drive.getMainNode().getGrid();
        if (grid == null) return "ae2=offline";
        int types = grid.getStorageService().getInventory().getAvailableStacks().size();
        int cpus = grid.getCraftingService().getCpus().size();
        int busy = (int) grid.getCraftingService().getCpus().stream().filter(c -> c.isBusy()).count();
        return String.format(java.util.Locale.ROOT, "ae2_types=%d ae2_cpus=%d ae2_busy_cpus=%d", types, cpus, busy);
    }

    private static void placeCable(ServerLevel level, BlockPos pos, boolean dense) {
        level.setBlockAndUpdate(pos, AEBlocks.CABLE_BUS.block().defaultBlockState());
        if (level.getBlockEntity(pos) instanceof IPartHost host) {
            var item = dense ? AEParts.SMART_DENSE_CABLE.item(AEColor.TRANSPARENT) :
                    AEParts.SMART_CABLE.item(AEColor.TRANSPARENT);
            host.addPart(item, null, null);
        }
    }

    private record CraftingJobSpec(CraftingRecipe recipe, ItemStack[] inputs9, ItemStack output, ItemStack rawInput) {}

    private static List<CraftingJobSpec> findSimpleCraftingRecipes(ServerLevel level, int max) {
        List<CraftingJobSpec> list = new ArrayList<>();
        List<CraftingRecipe> recipes = new ArrayList<>(level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING));
        recipes.sort(Comparator.comparing(r -> r.getId().toString()));
        for (CraftingRecipe recipe : recipes) {
            ItemStack out = recipe.getResultItem(level.registryAccess());
            if (out.isEmpty()) continue;
            NonNullList<Ingredient> ings = recipe.getIngredients();
            if (ings.isEmpty() || ings.size() > 9) continue;
            ItemStack[] grid = new ItemStack[9];
            Item firstItem = null;
            boolean uniformSingle = true;
            for (int i = 0; i < 9; i++) {
                if (i < ings.size() && !ings.get(i).isEmpty()) {
                    ItemStack[] choices = ings.get(i).getItems();
                    if (choices.length == 0 || choices[0].isEmpty()) {
                        uniformSingle = false;
                        break;
                    }
                    grid[i] = choices[0].copyWithCount(1);
                    if (firstItem == null) firstItem = grid[i].getItem();
                    else if (firstItem != grid[i].getItem()) {
                        uniformSingle = false;
                        break;
                    }
                } else {
                    grid[i] = ItemStack.EMPTY;
                }
            }
            if (!uniformSingle || firstItem == null) continue;
            if (out.getItem() == firstItem) continue;
            list.add(new CraftingJobSpec(recipe, grid, out.copy(), new ItemStack(firstItem, 64)));
            if (list.size() >= max) break;
        }
        return list;
    }
}
