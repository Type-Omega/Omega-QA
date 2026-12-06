package com.typeomega.qa.perf.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * A scene script for {@link ClientBenchProbe}, one command per line, run in order on client ticks:
 * {@code cmd:<command without slash>}, {@code wait:<ticks>}, {@code look:<yaw>,<pitch>},
 * {@code emi:<recipe id>} (opens that EMI recipe page), {@code close} (closes the screen), {@code tooltip:<item id>}
 * (draws that item's tooltip) and
 * {@code fps:<name>} (records the frames per second the client shows), {@code tp:<x>,<y>,<z>} (puts the player
 * there), {@code shot:<name>} (saves {@code <name>.png} next to the probe output), {@code icons:ns,ns} and
 * {@code structures:ns,ns} (website pictures, see {@link SiteExport}). Lets a bench see a sky, a placed block or an
 * EMI page in the real client without a person at the keyboard.
 */
final class SceneScript {

    private static int wait;

    private SceneScript() {}

    /** Runs the next line; false once the script is finished. */
    static boolean step(Minecraft mc, List<String> script, Path dir, Map<String, Object> result) {
        if (wait-- > 0) return true;
        if (script.isEmpty()) return false;
        String line = script.remove(0);
        int colon = line.indexOf(':');
        String op = colon < 0 ? line : line.substring(0, colon);
        String arg = colon < 0 ? "" : line.substring(colon + 1);
        try {
            switch (op) {
                case "cmd" -> mc.player.connection.sendCommand(arg);
                case "wait" -> wait = Integer.parseInt(arg);
                case "look" -> {
                    String[] p = arg.split(",");
                    mc.player.setYRot(Float.parseFloat(p[0]));
                    mc.player.setXRot(Float.parseFloat(p[1]));
                }
                case "emi" -> result.put("emi_" + arg, EmiProbe.open(arg));
                case "close" -> mc.setScreen(null);
                case "fps" -> result.put("fps_" + arg, mc.getFps());
                case "tp" -> {
                    String[] p = arg.split(",");
                    mc.player.setPos(Double.parseDouble(p[0].trim()), Double.parseDouble(p[1].trim()),
                            Double.parseDouble(p[2].trim()));
                }
                case "click" -> {
                    // GUI-scaled coordinates, as a mouse click on the open screen.
                    String[] p = arg.split(",");
                    double cx = Double.parseDouble(p[0].trim()), cy = Double.parseDouble(p[1].trim());
                    if (mc.screen != null) {
                        mc.screen.mouseClicked(cx, cy, 0);
                        mc.screen.mouseReleased(cx, cy, 0);
                    }
                }
                case "drag" -> {
                    // x,y,dx,dy: one drag step on the open screen.
                    String[] p = arg.split(",");
                    double cx = Double.parseDouble(p[0].trim()), cy = Double.parseDouble(p[1].trim());
                    if (mc.screen != null) mc.screen.mouseDragged(cx, cy, 0, Double.parseDouble(p[2].trim()),
                            Double.parseDouble(p[3].trim()));
                }
                case "use" -> {
                    String[] p = arg.split(",");
                    var pos = new net.minecraft.core.BlockPos(Integer.parseInt(p[0].trim()),
                            Integer.parseInt(p[1].trim()),
                            Integer.parseInt(p[2].trim()));
                    var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos),
                            net.minecraft.core.Direction.UP, pos, false);
                    mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
                }
                case "tooltip" -> {
                    var item = net.minecraftforge.registries.ForgeRegistries.ITEMS
                            .getValue(new net.minecraft.resources.ResourceLocation(arg));
                    if (item == null) result.put("script_error_" + line, "no such item");
                    else mc.setScreen(new TooltipScreen(new net.minecraft.world.item.ItemStack(item)));
                }
                case "shot" -> {
                    Screenshot.grab(dir.toFile(), arg + ".png", mc.getMainRenderTarget(), msg -> {});
                    result.put("shot_" + arg, dir.resolve("screenshots").resolve(arg + ".png").toString());
                }
                case "icons" -> result.put("icons", SiteExport.icons(mc, dir, java.util.Set.of(arg.split(",")), 64));
                case "fluids" -> result.put("fluids", SiteExport.fluids(dir, java.util.Set.of(arg.split(","))));
                case "structures" -> result.put("structures",
                        SiteExport.structures(mc, dir, java.util.Set.of(arg.split(",")), 1024));
                default -> result.put("script_error_" + line, "unknown op");
            }
        } catch (Exception e) {
            result.put("script_error_" + line, e.toString());
        }
        return true;
    }
}
