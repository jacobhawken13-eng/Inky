package dev.inky.client.module.modules.misc;

import dev.inky.client.InkyClient;
import dev.inky.client.core.ModuleManager;
import dev.inky.client.core.WaypointManager;
import dev.inky.client.core.setting.BooleanSetting;
import dev.inky.client.core.setting.ColorSetting;
import dev.inky.client.core.setting.NumberSetting;
import dev.inky.client.event.events.RenderWorldEvent;
import dev.inky.client.event.events.TickEvent;
import dev.inky.client.module.Category;
import dev.inky.client.module.Module;
import dev.inky.client.module.modules.misc.AuctionPrices.Listing;
import dev.inky.client.module.modules.render.Search;
import dev.inky.client.ui.WorldTags;
import dev.inky.client.util.RenderUtil;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads the auction house (/ah on Donut SMP style servers) as you flip its pages, and shows what
 * sells for the most and what you could gather yourself for the most money.
 *
 * <p>A page counts as an auction when its title says so, when you opened it within a few seconds
 * of typing /ah, or when several of its items carry a price in their lore. Each listing is read
 * once (item, count, price, seller) and kept for this server until you leave. Nothing is clicked
 * or bought: the pages are only read.
 *
 * <p>For an item in the easy-money list, Find outlines where to get it: its blocks through Search
 * (added for you, removed when you stop) and its creatures here, with a label each.
 */
public class AuctionLooker extends Module {

    public static AuctionLooker INSTANCE;

    public final BooleanSetting panel = register(new BooleanSetting("Side Panel",
        "Show the best listings next to the auction screen while it is open", true));
    public final NumberSetting<Integer> entityRange = register(new NumberSetting<>("Find Range",
        "How far away creatures are outlined when finding an item", 64, 16, 128));
    public final ColorSetting color = register(new ColorSetting("Colour", "Outline colour for creatures to find", 0xFF5CE68C));

    /** Listings per server, by listing key; insertion order is the order they were seen. */
    private final Map<String, Map<String, Listing>> byServer = new LinkedHashMap<>();
    /** Pages read per server, by their content, so a server hop keeps the count. */
    private final Map<String, Set<String>> pagesByServer = new HashMap<>();
    private long lastAhCommand;
    private int ticks;

    /** What Find is showing: the guide, the blocks it added to Search, the creature ids it outlines. */
    private ObtainGuide.Guide finding;
    private final List<Block> addedBlocks = new ArrayList<>();
    private final Set<String> findEntities = new HashSet<>();
    private boolean enabledSearch;

    public AuctionLooker() {
        super("AuctionLooker", "Reads /ah pages: priciest items and the easiest money, with where to get it", Category.MISC);
        INSTANCE = this;
        // Typing /ah marks the next container screen as an auction even if its title does not say so.
        net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.COMMAND.register(command -> {
            String c = command.trim().toLowerCase(java.util.Locale.ROOT);
            if (c.equals("ah") || c.startsWith("ah ") || c.startsWith("auction") || c.startsWith("auctionhouse")) {
                lastAhCommand = System.currentTimeMillis();
            }
        });
    }

    @Override
    protected void onDisable() {
        stopFinding();
    }

    @Override
    public void onWorldChanged() {
        stopFinding();
    }

    // -- Reading pages ---------------------------------------------------------------------------

    public void onEvent(TickEvent event) {
        if (mc.player == null || ++ticks % 5 != 0) return;
        if (mc.gui.screen() instanceof AbstractContainerScreen<?> cs && isAuction(cs)) read(cs);
    }

    /** True when this container screen is an auction page. */
    public boolean isAuction(Screen screen) {
        if (!(screen instanceof AbstractContainerScreen<?> cs)) return false;
        if (AuctionPrices.isAuctionTitle(cs.getTitle().getString())) return true;
        if (System.currentTimeMillis() - lastAhCommand < 8000) return true;
        int priced = 0;
        for (Slot slot : cs.getMenu().slots) {
            if (slot.container instanceof Inventory || !slot.hasItem()) continue;
            if (AuctionPrices.price(lore(slot.getItem())) > 0 && ++priced >= 3) return true;
        }
        return false;
    }

    /** Reads every priced item on the page. Returns how many new listings it found. */
    public int read(AbstractContainerScreen<?> cs) {
        Map<String, Listing> listings = listingsMap();
        int fresh = 0, priced = 0;
        String sample = null;
        StringBuilder page = new StringBuilder(cs.getTitle().getString());
        for (Slot slot : cs.getMenu().slots) {
            if (slot.container instanceof Inventory || !slot.hasItem()) continue;
            ItemStack stack = slot.getItem();
            List<String> lines = lore(stack);
            double price = AuctionPrices.price(lines);
            if (price <= 0) continue;
            priced++;
            String source = AuctionPrices.priceSource(lines);
            if (sample == null) sample = source;
            Listing l = new Listing(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),
                stack.getHoverName().getString(), stack.getCount(), price, AuctionPrices.seller(lines), source);
            page.append('|').append(l.key());
            if (listings.putIfAbsent(l.key(), l) == null) fresh++;
        }
        if (priced > 0 && pages().add(page.toString())) {
            InkyClient.LOG.info("[AuctionLooker] page '{}': {} priced, {} new, {} known; price read from lines like '{}'",
                cs.getTitle().getString(), priced, fresh, listings.size(), sample);
        }
        // Keep memory bounded on a huge auction house: the oldest go first.
        if (listings.size() > 20_000) {
            var it = listings.keySet().iterator();
            for (int i = listings.size() - 20_000; i > 0 && it.hasNext(); i--) { it.next(); it.remove(); }
        }
        return fresh;
    }

    static List<String> lore(ItemStack stack) {
        List<String> out = new ArrayList<>();
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore != null) for (Component c : lore.lines()) out.add(c.getString());
        return out;
    }

    private Map<String, Listing> listingsMap() {
        return byServer.computeIfAbsent(WaypointManager.worldKey(), k -> new LinkedHashMap<>());
    }

    /** Every listing seen on this server. */
    public List<Listing> listings() {
        return List.copyOf(listingsMap().values());
    }

    private Set<String> pages() {
        return pagesByServer.computeIfAbsent(WaypointManager.worldKey(), k -> new HashSet<>());
    }

    public int pagesSeen() {
        return pages().size();
    }

    /** For the self-test and screenshots: adds listings as if read from a page. */
    public void debugAdd(List<Listing> list) {
        Map<String, Listing> map = listingsMap();
        for (Listing l : list) map.putIfAbsent(l.key(), l);
        pages().add("debug" + pages().size());
    }

    // -- Finding ---------------------------------------------------------------------------------

    public ObtainGuide.Guide finding() {
        return finding;
    }

    /** Outlines where to get this item: its blocks through Search, its creatures here. Again to stop. */
    public void toggleFind(ObtainGuide.Guide guide) {
        boolean same = finding != null && finding.item().equals(guide.item());
        stopFinding();
        if (same) return;
        finding = guide;
        if (!isEnabled()) enable();
        Search search = Search.INSTANCE;
        if (search != null) {
            for (String id : guide.blocks()) {
                Block b = BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(id));
                if (b != null && b != Blocks.AIR && search.addCustom(b)) addedBlocks.add(b);
            }
            if (!guide.blocks().isEmpty() && !search.isEnabled()) {
                search.enable();
                enabledSearch = true;
            }
        }
        findEntities.addAll(guide.entities());
        InkyClient.NOTIFICATIONS.push("Finding " + guide.item().replace('_', ' ') + ": " + guide.how(), true);
    }

    public void stopFinding() {
        Search search = Search.INSTANCE;
        if (search != null) {
            for (Block b : addedBlocks) search.removeCustom(b);
            if (enabledSearch && search.isEnabled()) search.disable();
        }
        addedBlocks.clear();
        findEntities.clear();
        enabledSearch = false;
        finding = null;
    }

    private List<Entity> targets() {
        List<Entity> out = new ArrayList<>();
        if (findEntities.isEmpty() || mc.player == null || mc.level == null) return out;
        double r = entityRange.asInt();
        for (Entity e : mc.level.getEntities(mc.player, mc.player.getBoundingBox().inflate(r))) {
            if (findEntities.contains(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath())) out.add(e);
        }
        return out;
    }

    public void onEvent(RenderWorldEvent event) {
        List<Entity> list = targets();
        if (list.isEmpty()) return;
        Vec3 cam = ModuleManager.cameraPos();
        List<AABB> boxes = new ArrayList<>();
        for (Entity e : list) boxes.add(e.getBoundingBox().move(-cam.x, -cam.y, -cam.z));
        float[] c = RenderUtil.rgba(color.argb(), 1f);
        RenderUtil.boxes(event.getCollector(), event.getPoseStack(), boxes, c[0], c[1], c[2], c[3]);
    }

    /** A label on each creature being found; called from the HUD layer. */
    public void renderLabels(GuiGraphicsExtractor g) {
        if (!isEnabled() || finding == null) return;
        List<WorldTags.Tag> tags = new ArrayList<>();
        for (Entity e : targets()) {
            Vec3 top = e.position().add(0, e.getBbHeight() + 0.5, 0);
            tags.add(new WorldTags.Tag(top, null, 0, e.getName().getString(), "drops " + finding.item().replace('_', ' '),
                color.argb(), -mc.player.distanceTo(e)));
        }
        WorldTags.draw(g, tags, 6);
    }

    @Override
    public String getInfo() {
        int n = listingsMap().size();
        return n == 0 ? null : Integer.toString(n);
    }
}
