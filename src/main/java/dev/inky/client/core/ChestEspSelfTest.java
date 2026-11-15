package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.ChestESP;
import net.minecraft.client.Minecraft;

/**
 * Development aid, off unless launched with {@code -Dinky.testChestEsp=true} onto a server with
 * anti-xray and a chest buried in stone. Logs how many containers ChestESP found hidden and
 * remembered, with {@code [cesptest]}, then closes the game.
 */
public final class ChestEspSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testChestEsp");
    private static int ticks;
    private static boolean animalsBefore;

    private ChestEspSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null) return;
        switch (++ticks) {
            case 20 -> {
                InkyClient.MODULE_MANAGER.getByName("ChestESP").enable();
                var esp = (dev.inky.client.module.modules.render.ESP) InkyClient.MODULE_MANAGER.getByName("ESP");
                animalsBefore = esp.animals.get();
                esp.animals.setValue(true);
                esp.enable();
            }
            case 200 -> {
                ChestESP esp = ChestESP.INSTANCE;
                InkyClient.LOG.info("[cesptest] hidden {}, remembered {}, block at the buried chest: {}", esp.hiddenCount(),
                    esp.rememberedCount(), mc.level.getBlockState(new net.minecraft.core.BlockPos(2, 30, 2)));
            }
            case 520 -> {
                var esp = (dev.inky.client.module.modules.render.ESP) InkyClient.MODULE_MANAGER.getByName("ESP");
                InkyClient.LOG.info("[cesptest] ESP last-seen boxes: {}, pigs sent: {}", esp.lastSeenCount(),
                    mc.level.getEntitiesOfClass(net.minecraft.world.entity.animal.pig.Pig.class, mc.player.getBoundingBox().inflate(200)).size());
                net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                    msg -> InkyClient.LOG.info("[cesptest] {}", msg.getString()));
            }
            case 560 -> {
                ((dev.inky.client.module.modules.render.ESP) InkyClient.MODULE_MANAGER.getByName("ESP")).animals.setValue(animalsBefore);
                InkyClient.LOG.info("[cesptest] done");
                mc.stop();
            }
            default -> { }
        }
    }
}
