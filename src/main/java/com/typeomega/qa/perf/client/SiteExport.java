package com.typeomega.qa.perf.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import org.joml.Matrix4f;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

/**
 * Pictures for the organisation website (D-482), drawn by the game itself so they match what players see: every item
 * icon of some mods ({@code icons:ns,ns}) and a static view of every multiblock ({@code structures:ns,ns}), as PNG
 * files under {@code <probe dir>/site/}.
 */
final class SiteExport {

    private SiteExport() {}

    /** Draws each item of the namespaces at {@code size} pixels with a transparent background. */
    static int icons(Minecraft mc, Path dir, Set<String> namespaces, int size) throws Exception {
        var target = new TextureTarget(size, size, true, Minecraft.ON_OSX);
        target.setClearColor(0, 0, 0, 0);
        int n = 0;
        var oldProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        var oldSort = RenderSystem.getVertexSorting();
        try {
            for (var item : BuiltInRegistries.ITEM) {
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
                if (!namespaces.contains(id.getNamespace())) continue;
                target.clear(Minecraft.ON_OSX);
                target.bindWrite(true);
                RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, 16, 16, 0, -1000, 3000),
                        VertexSorting.ORTHOGRAPHIC_Z);
                com.mojang.blaze3d.platform.Lighting.setupFor3DItems();
                var g = new GuiGraphics(mc, mc.renderBuffers().bufferSource());
                g.renderItem(new ItemStack(item), 0, 0);
                g.flush();
                // Screenshot.takeScreenshot forces alpha to 255; read the texture with its alpha.
                var img = new com.mojang.blaze3d.platform.NativeImage(size, size, false);
                RenderSystem.bindTexture(target.getColorTextureId());
                img.downloadTexture(0, false);
                img.flipY();
                Path file = dir.resolve("site/icons").resolve(id.getNamespace()).resolve(id.getPath() + ".png");
                Files.createDirectories(file.getParent());
                img.writeToFile(file);
                img.close();
                n++;
            }
        } finally {
            RenderSystem.setProjectionMatrix(oldProj, oldSort);
            mc.getMainRenderTarget().bindWrite(true);
            target.destroyBuffers();
        }
        return n;
    }

    /** A static view of each multiblock of the namespaces, through TypeOmega Lib's structure renderer. */
    static int structures(Minecraft mc, Path dir, Set<String> namespaces, int size) throws Exception {
        var capture = Class.forName("com.typeomega.lib.ui.terminal.StructureViewRenderer")
                .getMethod("capture", ResourceLocation.class, int.class, float.class, float.class);
        var registry = Class.forName("com.gregtechceu.gtceu.api.registry.GTRegistries").getField("MACHINES").get(null);
        var multi = Class.forName("com.gregtechceu.gtceu.api.machine.MultiblockMachineDefinition");
        int n = 0;
        for (Object def : (Iterable<?>) registry) {
            if (!multi.isInstance(def)) continue;
            var id = (ResourceLocation) def.getClass().getMethod("getId").invoke(def);
            if (!namespaces.contains(id.getNamespace())) continue;
            try {
                var img = (com.mojang.blaze3d.platform.NativeImage) capture.invoke(null, id, size, 225f, 28f);
                if (img == null) continue;
                Path file = dir.resolve("site/structures").resolve(id.getNamespace()).resolve(id.getPath() + ".png");
                Files.createDirectories(file.getParent());
                img.writeToFile(file);
                img.close();
                n++;
            } catch (ReflectiveOperationException | RuntimeException e) {
                com.mojang.logging.LogUtils.getLogger().warn("[site export] {} failed: {}", id, e.toString());
            }
        }
        mc.getMainRenderTarget().bindWrite(true);
        return n;
    }
}
