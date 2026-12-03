package com.typeomega.qa.staged;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.SingleItemRecipe;
import net.minecraftforge.common.crafting.IShapedRecipe;

import java.util.List;

/**
 * Hand and furnace steps: the recipe is filled with the first option of each of its own ingredients and must match
 * and give its result. A recipe that does not accept its own ingredients is a dead end for the player.
 */
final class StagedCraft {

    private static final AbstractContainerMenu NO_MENU = new AbstractContainerMenu(null, -1) {

        @Override
        public ItemStack quickMoveStack(net.minecraft.world.entity.player.Player player, int index) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean stillValid(net.minecraft.world.entity.player.Player player) {
            return false;
        }

        @Override
        public void slotsChanged(net.minecraft.world.Container container) {}
    };

    private StagedCraft() {}

    static void run(ServerLevel level, StagedStep step) {
        Recipe<?> recipe = level.getRecipeManager().byKey(new net.minecraft.resources.ResourceLocation(step.recipe))
                .orElse(null);
        if (recipe == null) {
            step.fail("recipe not loaded on the server");
            return;
        }
        if (recipe instanceof CraftingRecipe crafting) {
            craft(level, crafting, step);
        } else if (recipe instanceof AbstractCookingRecipe || recipe instanceof SingleItemRecipe) {
            single(level, recipe, step);
        } else {
            step.skip("recipe type " + recipe.getType() + " is not a hand or furnace recipe");
        }
    }

    private static void craft(ServerLevel level, CraftingRecipe recipe, StagedStep step) {
        TransientCraftingContainer grid = new TransientCraftingContainer(NO_MENU, 3, 3);
        List<Ingredient> ingredients = recipe.getIngredients();
        int width = recipe instanceof IShapedRecipe<?> shaped ? shaped.getRecipeWidth() : 3;
        int next = 0;
        for (int i = 0; i < ingredients.size(); i++) {
            Ingredient ingredient = ingredients.get(i);
            int slot = recipe instanceof IShapedRecipe<?> ? (i / width) * 3 + i % width : next++;
            if (ingredient.isEmpty()) continue;
            ItemStack[] options = ingredient.getItems();
            if (options.length == 0) {
                step.fail("ingredient " + i + " has no item (empty tag)");
                return;
            }
            if (slot >= 9) {
                step.fail("more than 9 ingredients");
                return;
            }
            grid.setItem(slot, options[0].copyWithCount(1));
        }
        if (!recipe.matches(grid, level) && width <= 2 && fitsTwoByTwo(grid)) {
            // A 2x2 strict recipe (GTCEu StrictShapedRecipe) is made in the inventory grid.
            TransientCraftingContainer small = new TransientCraftingContainer(NO_MENU, 2, 2);
            for (int r = 0; r < 2; r++) for (int c = 0; c < 2; c++) small.setItem(r * 2 + c, grid.getItem(r * 3 + c));
            if (recipe.matches(small, level)) {
                ItemStack out = recipe.assemble(small, level.registryAccess());
                if (!out.isEmpty()) {
                    step.pass("crafts " + out.getCount() + "x " + out.getItem() + " in the 2x2 grid");
                    return;
                }
            }
        }
        if (!recipe.matches(grid, level)) {
            StringBuilder g = new StringBuilder();
            for (int i = 0; i < 9; i++)
                g.append(grid.getItem(i).isEmpty() ? "-" : grid.getItem(i).getItem()).append(i % 3 == 2 ? "/" : ",");
            step.fail("does not match its own ingredients (" + recipe.getClass().getSimpleName() + ", width " + width +
                    ", " + ingredients.size() + " ingredients, grid " + g + ")");
            return;
        }
        ItemStack out = recipe.assemble(grid, level.registryAccess());
        if (out.isEmpty()) step.fail("matches but gives nothing");
        else step.pass("crafts " + out.getCount() + "x " + out.getItem());
    }

    private static boolean fitsTwoByTwo(TransientCraftingContainer grid) {
        for (int i = 0; i < 9; i++) if ((i % 3 == 2 || i >= 6) && !grid.getItem(i).isEmpty()) return false;
        return true;
    }

    private static void single(ServerLevel level, Recipe<?> recipe, StagedStep step) {
        Ingredient ingredient = recipe.getIngredients().isEmpty() ? Ingredient.EMPTY : recipe.getIngredients().get(0);
        ItemStack[] options = ingredient.getItems();
        if (options.length == 0) {
            step.fail("input has no item (empty tag)");
            return;
        }
        SimpleContainer container = new SimpleContainer(options[0].copyWithCount(1));
        @SuppressWarnings("unchecked")
        Recipe<SimpleContainer> typed = (Recipe<SimpleContainer>) recipe;
        if (!typed.matches(container, level)) {
            step.fail("does not match its own input");
            return;
        }
        ItemStack out = typed.assemble(container, level.registryAccess());
        if (out.isEmpty()) step.fail("matches but gives nothing");
        else step.pass("gives " + out.getCount() + "x " + out.getItem());
    }
}
