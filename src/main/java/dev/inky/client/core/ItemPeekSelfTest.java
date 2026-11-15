package dev.inky.client.core;

import dev.inky.client.InkyClient;
import dev.inky.client.module.modules.render.ItemPeek;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;

/**
 * Development aid, off unless launched with {@code -Dinky.testPeek=true} onto a server as an
 * operator.
 *
 * <p>Another player is not at hand in a test, but what the server sends about a player's held
 * items is the same equipment packet it sends for any living thing, so an armour stand stands in:
 * one holding a lodestone compass linked to a spot in the Nether and a shulker box with things in
 * it, one holding a written book. Checks what reached this client. Logs with {@code [peektest]}
 * and closes the game.
 */
public final class ItemPeekSelfTest {

    private static final boolean ENABLED = Boolean.getBoolean("inky.testPeek");
    private static int ticks;

    private ItemPeekSelfTest() {}

    public static void tick(Minecraft mc) {
        if (!ENABLED || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        var connection = mc.getConnection();
        switch (++ticks) {
            case 20 -> {
                // The dev config has KillAura on, which breaks the stands before they can be read.
                var aura = InkyClient.MODULE_MANAGER.getByName("KillAura");
                if (aura != null && aura.isEnabled()) aura.disable();
                ItemPeek peek = ItemPeek.INSTANCE;
                peek.mobs.setValue(true);
                peek.enable();
                connection.sendCommand("summon armor_stand ~3 ~ ~ {CustomName:\"Compass Carrier\",ShowArms:1b,equipment:{"
                    + "mainhand:{id:\"minecraft:compass\",count:1,components:{\"minecraft:lodestone_tracker\":{target:{pos:[1234,70,-5678],dimension:\"minecraft:the_nether\"},tracked:true}}},"
                    + "offhand:{id:\"minecraft:shulker_box\",count:1,components:{\"minecraft:container\":["
                    + "{slot:0,item:{id:\"minecraft:diamond\",count:64}},{slot:1,item:{id:\"minecraft:elytra\",count:1}},{slot:5,item:{id:\"minecraft:totem_of_undying\",count:1}}]}}}}");
                connection.sendCommand("summon armor_stand ~-3 ~ ~ {CustomName:\"Book Carrier\",ShowArms:1b,equipment:{"
                    + "mainhand:{id:\"minecraft:written_book\",count:1,components:{\"minecraft:written_book_content\":{title:\"Base notes\",author:\"Steve\",pages:[\"Stash is under the big oak at 400 -900\"]}}}}}");
            }
            case 80 -> {
                ItemPeek peek = ItemPeek.INSTANCE;
                boolean compass = peek.sightings().stream().anyMatch(s ->
                    s.target().pos().getX() == 1234 && s.target().pos().getZ() == -5678
                        && s.target().dimension().identifier().getPath().equals("the_nether"));
                InkyClient.LOG.info("[peektest] compass targets seen: {}", peek.sightings());
                InkyClient.LOG.info("[peektest] {}", compass ? "PASS the compass target came through" : "FAIL no compass target");

                boolean shulker = false, book = false;
                for (var e : mc.level.entitiesForRendering()) {
                    if (!(e instanceof ArmorStand stand)) continue;
                    var contents = stand.getItemBySlot(EquipmentSlot.OFFHAND).get(DataComponents.CONTAINER);
                    if (contents != null) {
                        var items = contents.nonEmptyItemCopyStream().map(s -> s.getCount() + " " + s.getHoverName().getString()).toList();
                        InkyClient.LOG.info("[peektest] shulker held by {} contains {}", stand.getName().getString(), items);
                        shulker = items.size() == 3 && items.contains("64 Diamond");
                    }
                    var written = stand.getItemBySlot(EquipmentSlot.MAINHAND).get(DataComponents.WRITTEN_BOOK_CONTENT);
                    if (written != null) {
                        String page = written.pages().isEmpty() ? "" : written.pages().getFirst().raw().getString();
                        InkyClient.LOG.info("[peektest] book held by {}: \"{}\" by {}: {}", stand.getName().getString(),
                            written.title().raw(), written.author(), page);
                        book = page.contains("400 -900");
                    }
                }
                InkyClient.LOG.info("[peektest] {}", shulker ? "PASS the shulker's contents came through" : "FAIL no shulker contents");
                InkyClient.LOG.info("[peektest] {}", book ? "PASS the book's text came through" : "FAIL no book text");
                var wp = WaypointManager.INSTANCE.find("Compass Carrier's lodestone");
                InkyClient.LOG.info("[peektest] {}", wp != null && wp.dimension().equals("minecraft:the_nether") && wp.x() == 1234
                    ? "PASS a Nether waypoint was made at the compass target" : "FAIL no waypoint " + wp);
            }
            case 100 -> {
                connection.sendCommand("kill @e[type=armor_stand,distance=..10]");
                WaypointManager.INSTANCE.remove("Compass Carrier's lodestone");
                InkyClient.LOG.info("[peektest] done");
                mc.stop();
            }
            default -> { }
        }
    }
}
