package com.typeomega.qa.perf.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Draws one item's tooltip as if hovered, for {@link SceneScript}'s {@code tooltip:} op. */
final class TooltipScreen extends Screen {

    private final ItemStack stack;

    TooltipScreen(ItemStack stack) {
        super(Component.literal("tooltip"));
        this.stack = stack;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.renderItem(stack, 8, 8);
        graphics.renderTooltip(font, stack, 12, 24);
    }
}
