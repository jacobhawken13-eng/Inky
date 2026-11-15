package dev.inky.client.core;

import com.mojang.blaze3d.platform.InputConstants;
import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.movement.Freecam;
import dev.inky.client.module.modules.render.CornerTool;
import dev.inky.client.schematic.WorldSaver;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Development aid, off unless launched with {@code -Dinky.testCornerTool=true} onto a flat server as
 * an operator. Drives the Corner Tool through the real mouse bindings with Freecam on: a ghost block
 * in the air, a corner on it, a corner on a real block (which must not break), a middle click that
 * removes a ghost, and a save of the box. Logs with {@code [cornertest]} and closes the game.
 */
public final class CornerToolSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testCornerTool");
    private static int ticks, failures;
    private static final int Y = Integer.getInteger("inky.testGroundY", -60);
    private static final BlockPos STONE = new BlockPos(5010, Y, 5006);
    private static final BlockPos GHOST = new BlockPos(5005, Y + 2, 5000);
    private static Vec3 playerAt;

    private CornerToolSelfTest() {}

    private static void log(String msg, Object... args) {
        InkyClient.LOG.info("[cornertest] " + msg, args);
    }

    private static void check(boolean ok, String what) {
        if (!ok) failures++;
        log("{} {}", ok ? "PASS" : "FAIL", what);
    }

    private static void click(KeyMapping key) {
        KeyMapping.click(key.getDefaultKey());
    }

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var c = mc.getConnection();
        CornerTool tool = CornerTool.INSTANCE;
        Freecam freecam = Freecam.INSTANCE;
        switch (++ticks) {
            case 20 -> {
                var aura = InkyClient.MODULE_MANAGER.getByName("KillAura");
                if (aura != null && aura.isEnabled()) aura.disable();
                c.sendCommand("tp @s 5000 " + Y + " 5000");
            }
            case 32 -> {
                c.sendCommand("fill 4995 " + Y + " 4995 5015 " + (Y + 12) + " 5015 air");
                c.sendCommand("setblock " + STONE.getX() + " " + STONE.getY() + " " + STONE.getZ() + " stone");
                // A block in hand: a right click that got through would place it.
                c.sendCommand("item replace entity @s hotbar.0 with oak_planks 64");
            }
            case 40 -> {
                mc.player.getInventory().setSelectedSlot(0);
                WorldSaver.clearSelection();
                tool.reset();
                tool.airDistance.setValue(8);
                if (!tool.isEnabled()) tool.enable();
                freecam.scrollSpeed.setValue(true);
                if (!freecam.isEnabled()) freecam.enable();
                playerAt = mc.player.position();
            }
            case 45 -> freecam.debugPlace(new Vec3(GHOST.getX() + 0.5, Y + 10.5, GHOST.getZ() + 0.5), 0, 90); // high up, looking down
            case 55 -> {
                CornerTool.Aim aim = tool.aim();
                log("aim from the Freecam camera: hit {} place {}", aim.hit(), aim.place());
                check(aim.hit() == null && GHOST.equals(aim.place()), "with nothing in reach, the ghost goes in the air 8 below the camera");
                click(mc.options.keyUse);
            }
            case 60 -> {
                check(tool.isGhost(GHOST) && tool.ghostCount() == 1, "right click placed one ghost block, in the air");
                check(mc.level.getBlockState(GHOST).isAir() && mc.level.getBlockState(GHOST.below()).isAir()
                    && mc.player.getInventory().getItem(0).getCount() == 64, "nothing real was placed");
                click(mc.options.keyAttack); // aimed at the ghost now: it becomes corner 1
            }
            case 65 -> check(GHOST.equals(WorldSaver.corner1()), "left click on the ghost made it corner 1 (" + WorldSaver.corner1() + ")");
            case 70 -> freecam.debugPlace(new Vec3(STONE.getX() + 0.5, Y + 5.5, STONE.getZ() + 0.5), 0, 90);
            case 80 -> {
                check(STONE.equals(tool.aim().hit()), "aiming at the real stone");
                click(mc.options.keyAttack);
                KeyMapping.set(mc.options.keyAttack.getDefaultKey(), true); // and hold it, as if breaking
            }
            case 100 -> {
                KeyMapping.set(mc.options.keyAttack.getDefaultKey(), false);
                check(STONE.equals(WorldSaver.corner2()), "left click on the stone made it corner 2");
                check(mc.level.getBlockState(STONE).is(Blocks.STONE), "the stone was not broken, even with the button held");
                check(WorldSaver.hasSelection() && WorldSaver.sizeText().equals("6x3x7"), "the box is " + (WorldSaver.hasSelection() ? WorldSaver.sizeText() : "missing"));
                check(mc.player.position().distanceTo(playerAt) < 0.01, "the player never moved");
                // Another ghost on top of the stone, then take it away with a middle click.
                click(mc.options.keyUse);
            }
            case 105 -> {
                check(tool.isGhost(STONE.above()), "right click on the stone put a ghost on top of it");
                tool.onScroll(1);
                tool.onScroll(1);
                check(tool.airDistance.asInt() == 10, "scrolling changed the distance to " + tool.airDistance.asInt());
            }
            case 115 -> net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                m -> log("screenshot: {}", m.getString()));
            case 120 -> click(mc.options.keyPickItem);
            case 125 -> {
                check(!tool.isGhost(STONE.above()) && tool.isGhost(GHOST), "middle click removed that ghost only");
                freecam.debugPlace(new Vec3(4999.5, Y + 8, 4994.5), -30, 35);
            }
            case 135 -> net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                m -> log("screenshot of the box: {}", m.getString()));
            case 140 -> {
                String error = WorldSaver.save("selftest-corners");
                check(error == null, "save started " + (error == null ? "" : error));
            }
            case 180 -> {
                var file = WorldSaver.lastSaved();
                try {
                    var s = dev.inky.client.schematic.SchematicReader.read(file);
                    check(s.sizeX() == 6 && s.sizeY() == 3 && s.sizeZ() == 7 && s.solidCount() == 1,
                        "saved " + s.sizeX() + "x" + s.sizeY() + "x" + s.sizeZ() + " with " + s.solidCount() + " block (the stone)");
                    java.nio.file.Files.deleteIfExists(file);
                } catch (Exception e) {
                    check(false, "reading the save: " + e);
                }
                freecam.disable();
                tool.disable();
            }
            case 190 -> {
                log("{}", failures == 0 ? "ALL PASSED" : failures + " FAILED");
                log("done");
                mc.stop();
            }
            default -> { }
        }
    }
}
