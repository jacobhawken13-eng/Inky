package dev.inky.client.ui;

import dev.inky.client.module.modules.misc.AuctionLooker;
import dev.inky.client.module.modules.misc.AuctionPrices;
import dev.inky.client.module.modules.misc.AuctionPrices.Listing;
import dev.inky.client.module.modules.misc.ObtainGuide;
import dev.inky.client.ui.core.Anim;
import dev.inky.client.ui.core.Draw;
import dev.inky.client.ui.core.Palette;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The auction looker: what the auction pages you opened sell for. Two views, in the Redline look:
 * <ul>
 *   <li><b>Most expensive</b>: every listing by price, with its seller.</li>
 *   <li><b>Easy money</b>: items you can gather yourself, by money per hour, each with how to get
 *       it and a Find button that outlines its blocks or creatures in the world.</li>
 * </ul>
 * Red marks only state: the open view and the item being found. Opened with {@code .ah}, or from
 * the side panel next to an auction page.
 */
public class AuctionScreen extends Screen {

    private static final int ROW_EXP = 22, ROW_EASY = 32, HEAD = 58, FOOT = 26;

    private record Rect(int x, int y, int w, int h) {
        boolean has(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private int view; // 0 most expensive, 1 easy money
    private double scroll, scrollTarget;
    private final List<Rect> tabRects = new ArrayList<>();
    private final List<Rect> findRects = new ArrayList<>();
    private final List<ObtainGuide.Guide> findGuides = new ArrayList<>();
    private Rect stopRect, closeRect;
    /** What the footer says about the row under the mouse, or null. */
    private String hoverNote;
    private final Object tabKey = new Object();

    public AuctionScreen() {
        super(Component.literal("Auction looker"));
    }

    /** For screenshots: open on this view. */
    public AuctionScreen view(int v) {
        view = v;
        return this;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        g = dev.inky.client.core.streamproof.StreamProofOverlay.redirect(g, mouseX, mouseY);
        g.fillGradient(0, 0, this.width, this.height, 0x99060609, 0xC0060609);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float a) {
        g = dev.inky.client.core.streamproof.StreamProofOverlay.redirect(g, mx, my);
        Anim.beginFrame();
        float prev = Draw.currentPixelScale() / Draw.guiScale();
        Draw.setUiScale(1f);
        try {
            draw(g, mx, my);
        } finally {
            Draw.setUiScale(prev);
        }
    }

    private void draw(GuiGraphicsExtractor g, int mx, int my) {
        Font font = this.font;
        AuctionLooker looker = AuctionLooker.INSTANCE;
        List<Listing> listings = looker == null ? List.of() : looker.listings();
        int w = Math.min(width - 24, 560), h = Math.min(height - 24, 380);
        int x = (width - w) / 2, y = (height - h) / 2;
        tabRects.clear();
        hoverNote = null;
        findRects.clear();
        findGuides.clear();
        stopRect = null;

        Draw.shadow(g, x, y, w, h, 14, 10, Palette.WINDOW_SHADOW);
        Draw.round(g, x, y, w, h, 14, Palette.BORDER);
        Draw.round(g, x + 1, y + 1, w - 2, h - 2, 13, Palette.WINDOW | 0xFF000000);

        // Header: title, what it is built from, the two views.
        Draw.str(g, font, "Auction looker", x + 16, y + 14, Palette.TEXT_HI, Draw.Face.BOLD_LG);
        String sub = listings.isEmpty() ? "Nothing read yet"
            : listings.size() + " listings from " + Math.max(1, looker.pagesSeen()) + (looker.pagesSeen() == 1 ? " page" : " pages");
        if (!listings.isEmpty()) {
            AuctionPrices.Cleaned c = AuctionPrices.clean(listings);
            if (c.atCap() + c.outliers() > 0) {
                StringBuilder left = new StringBuilder("  ·  left out: ");
                if (c.atCap() > 0) left.append(c.atCap()).append(" at the ").append(AuctionPrices.money(c.cap())).append(" cap");
                if (c.atCap() > 0 && c.outliers() > 0) left.append(", ");
                if (c.outliers() > 0) left.append(c.outliers()).append(" far above their item's going rate");
                sub += left;
            }
        }
        Draw.str(g, font, sub, x + 16, y + 30, Palette.TEXT_LO, Draw.Face.SM);
        closeRect = new Rect(x + w - 28, y + 10, 18, 18);
        boolean overClose = closeRect.has(mx, my);
        if (overClose) Draw.round(g, closeRect.x(), closeRect.y(), 18, 18, 5, Palette.HOVER);
        Draw.str(g, font, "×", closeRect.x() + 6, closeRect.y() + 5, overClose ? Palette.TEXT_HI : Palette.TEXT_LO);

        String[] tabs = { "Most expensive", "Easy money" };
        int tx = x + w - 40;
        int[] tabXs = new int[2], tabWs = new int[2];
        for (int i = tabs.length - 1; i >= 0; i--) {
            int tw = Draw.width(font, tabs[i], Draw.Face.BOLD) + 16;
            tx -= tw;
            tabXs[i] = tx;
            tabWs[i] = tw;
            tx -= 4;
        }
        for (int i = 0; i < tabs.length; i++) {
            Rect r = new Rect(tabXs[i], y + 12, tabWs[i], 20);
            tabRects.add(r);
            boolean on = view == i;
            if (!on && r.has(mx, my)) Draw.round(g, r.x(), r.y(), r.w(), r.h(), 5, Palette.SURFACE_2);
            Draw.str(g, font, tabs[i], r.x() + 8, r.y() + 6, on ? Palette.TEXT_HI : Palette.TEXT_MID, on ? Draw.Face.BOLD : Draw.Face.BASE);
        }
        // The red underline slides to the open view.
        float ux = Anim.to(tabKey, tabXs[view], Anim.MEDIUM);
        Draw.pill(g, Math.round(ux) + 8, y + 33, tabWs[view] - 16, 2, Palette.accent);
        Draw.hairline(g, x + 1, x + w - 1, y + HEAD - 8, Palette.BORDER);

        // Body.
        int bodyY = y + HEAD, bodyH = h - HEAD - FOOT;
        if (listings.isEmpty()) {
            Draw.strCentered(g, font, "No auction pages read yet", x + w / 2, bodyY + bodyH / 2 - 14, Palette.TEXT_HI);
            Draw.strCentered(g, font, "Open /ah and flip through a few pages; prices are read as you go.",
                x + w / 2, bodyY + bodyH / 2 + 2, Palette.TEXT_LO);
        } else {
            scroll += (scrollTarget - scroll) * 0.35;
            g.enableScissor(x + 1, bodyY, x + w - 1, bodyY + bodyH);
            int content = view == 0 ? drawExpensive(g, font, listings, x + 10, bodyY - (int) scroll, w - 20, mx, my, bodyY, bodyH)
                : drawEasy(g, font, listings, looker, x + 10, bodyY - (int) scroll, w - 20, mx, my, bodyY, bodyH);
            g.disableScissor();
            scrollTarget = Math.max(0, Math.min(scrollTarget, content - bodyH + 8));
        }

        // Footer.
        int fy = y + h - FOOT;
        Draw.hairline(g, x + 1, x + w - 1, fy, Palette.BORDER);
        String hint = hoverNote != null ? hoverNote : "Flip /ah pages to read more  ·  Hover a row to see where its price came from  ·  Esc to close";
        int stopW = looker != null && looker.finding() != null
            ? Draw.width(font, "Stop finding " + looker.finding().item().replace('_', ' '), Draw.Face.SM) + 28 : 0;
        Draw.str(g, font, clip(font, hint, w - 32 - stopW), x + 16, fy + 9, hoverNote != null ? Palette.TEXT_MID : Palette.TEXT_LO, Draw.Face.SM);
        if (looker != null && looker.finding() != null) {
            String label = "Stop finding " + looker.finding().item().replace('_', ' ');
            int bw = Draw.width(font, label, Draw.Face.SM) + 16;
            stopRect = new Rect(x + w - bw - 12, fy + 4, bw, 17);
            boolean over = stopRect.has(mx, my);
            Draw.round(g, stopRect.x(), stopRect.y(), bw, 17, 5, over ? Palette.accent2 : Palette.accent);
            Draw.str(g, font, label, stopRect.x() + 8, stopRect.y() + 5, Palette.on(Palette.accent), Draw.Face.SM);
        }
    }

    private int drawExpensive(GuiGraphicsExtractor g, Font font, List<Listing> listings, int x, int y, int w,
                              int mx, int my, int clipY, int clipH) {
        List<Listing> top = AuctionPrices.mostExpensive(listings, 200);
        int startY = y;
        int rank = 1;
        for (Listing l : top) {
            if (y + ROW_EXP >= clipY && y <= clipY + clipH) {
                Rect row = new Rect(x, y, w, ROW_EXP - 2);
                if (row.has(mx, my) && my >= clipY && my < clipY + clipH) {
                    Draw.round(g, x, y, w, ROW_EXP - 2, 6, Palette.SURFACE_2);
                    hoverNote = l.source().isEmpty() ? null : "Price read from: \"" + l.source() + "\"";
                }
                Draw.strRight(g, font, Integer.toString(rank), x + 20, y + 7, Palette.TEXT_LO, Draw.Face.SM);
                icon(g, l.itemId(), x + 26, y + 3);
                String name = l.name() + (l.count() > 1 ? "  ×" + l.count() : "");
                Draw.str(g, font, name, x + 46, y + 6, Palette.TEXT_HI);
                if (!l.seller().isEmpty()) {
                    Draw.str(g, font, l.seller(), x + 46 + Draw.width(font, name) + 8, y + 7, Palette.TEXT_LO, Draw.Face.SM);
                }
                String price = AuctionPrices.money(l.price());
                Draw.strRight(g, font, price, x + w - 10, y + 6, Palette.TEXT_HI, Draw.Face.BOLD);
                if (l.count() > 1) {
                    String each = AuctionPrices.money(l.unitPrice()) + " each";
                    Draw.strRight(g, font, each, x + w - 18 - Draw.width(font, price, Draw.Face.BOLD), y + 7, Palette.TEXT_LO, Draw.Face.SM);
                }
            }
            y += ROW_EXP;
            rank++;
        }
        return y - startY;
    }

    private int drawEasy(GuiGraphicsExtractor g, Font font, List<Listing> listings, AuctionLooker looker, int x, int y, int w,
                         int mx, int my, int clipY, int clipH) {
        List<AuctionPrices.EasyMoney> list = AuctionPrices.easyMoney(listings, 100);
        int startY = y;
        if (list.isEmpty()) {
            Draw.str(g, font, "None of the items read so far can be gathered by hand. Read more pages.", x + 6, y + 10, Palette.TEXT_LO);
            return 30;
        }
        for (AuctionPrices.EasyMoney e : list) {
            if (y + ROW_EASY >= clipY && y <= clipY + clipH) {
                ObtainGuide.Guide guide = e.guide();
                boolean active = looker.finding() != null && looker.finding().item().equals(guide.item());
                Rect row = new Rect(x, y, w, ROW_EASY - 2);
                boolean over = row.has(mx, my) && my >= clipY && my < clipY + clipH;
                if (active) Draw.round(g, x, y, w, ROW_EASY - 2, 6, Palette.alpha(Palette.accent, 0.12f));
                else if (over) Draw.round(g, x, y, w, ROW_EASY - 2, 6, Palette.SURFACE_2);
                if (over) {
                    hoverNote = "Going rate " + AuctionPrices.money(e.stats().rate()) + " each (the cheap end of " + e.stats().listings()
                        + " listings, highest " + AuctionPrices.money(e.stats().maxUnit()) + ")  ·  about " + guide.perHour() + " an hour by hand";
                }
                if (active) Draw.round(g, x, y + 4, 2, ROW_EASY - 10, 1, Palette.accent);
                icon(g, e.stats().itemId(), x + 8, y + 7);
                Draw.str(g, font, e.stats().name(), x + 28, y + 6, Palette.TEXT_HI, Draw.Face.BOLD);
                int nx = x + 28 + Draw.width(font, e.stats().name(), Draw.Face.BOLD) + 8;
                String diff = guide.difficulty() <= 2 ? "easy" : guide.difficulty() <= 5 ? "medium" : "hard";
                int dw = Draw.width(font, diff, Draw.Face.SM) + 10;
                Draw.round(g, nx, y + 5, dw, 11, 5, Palette.SURFACE_3);
                Draw.str(g, font, diff, nx + 5, y + 7, Palette.TEXT_MID, Draw.Face.SM);
                int right = x + w - 8;
                if (guide.findable()) {
                    String label = active ? "Finding" : "Find";
                    int bw = Draw.width(font, label, Draw.Face.BOLD_SM) + 16;
                    Rect find = new Rect(right - bw, y + 7, bw, 16);
                    findRects.add(find);
                    findGuides.add(guide);
                    boolean overFind = find.has(mx, my) && my >= clipY && my < clipY + clipH;
                    int bg = active ? (overFind ? Palette.accent2 : Palette.accent) : overFind ? Palette.HOVER : Palette.SURFACE_3;
                    Draw.round(g, find.x(), find.y(), bw, 16, 5, bg);
                    Draw.str(g, font, label, find.x() + 8, find.y() + 5, active ? Palette.on(Palette.accent) : Palette.TEXT_HI, Draw.Face.BOLD_SM);
                    right -= bw + 12;
                }
                String hour = "about " + AuctionPrices.money(e.score()) + "/h";
                Draw.strRight(g, font, hour, right, y + 6, Palette.TEXT_HI, Draw.Face.BOLD);
                String each = AuctionPrices.money(e.stats().rate()) + " each  ·  " + e.stats().listings()
                    + (e.stats().listings() == 1 ? " listing" : " listings");
                Draw.strRight(g, font, each, right, y + 19, Palette.TEXT_LO, Draw.Face.SM);
                // How to get it, cut short before it runs into the price column.
                int room = right - Math.max(Draw.width(font, each, Draw.Face.SM), Draw.width(font, hour, Draw.Face.BOLD)) - 16 - (x + 28);
                Draw.str(g, font, clip(font, guide.how(), room), x + 28, y + 19, Palette.TEXT_MID, Draw.Face.SM);
            }
            y += ROW_EASY;
        }
        return y - startY;
    }

    static String clip(Font font, String s, int max) {
        if (Draw.width(font, s, Draw.Face.SM) <= max) return s;
        while (s.length() > 1 && Draw.width(font, s + "…", Draw.Face.SM) > max) s = s.substring(0, s.length() - 1);
        return s.stripTrailing() + "…";
    }

    static void icon(GuiGraphicsExtractor g, String itemId, int x, int y) {
        Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(itemId));
        ItemStack stack = new ItemStack(item);
        if (stack.isEmpty()) {
            Draw.round(g, x + 2, y + 2, 10, 10, 2, Palette.SURFACE_3);
            return;
        }
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(14f / 16f, 14f / 16f);
        g.item(stack, 0, 0);
        g.pose().popMatrix();
    }

    // -- Input -----------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        if (event.button() == 0) {
            if (closeRect != null && closeRect.has(mx, my)) { onClose(); return true; }
            for (int i = 0; i < tabRects.size(); i++) {
                if (tabRects.get(i).has(mx, my)) {
                    if (view != i) { view = i; scroll = scrollTarget = 0; }
                    return true;
                }
            }
            AuctionLooker looker = AuctionLooker.INSTANCE;
            if (looker != null) {
                if (stopRect != null && stopRect.has(mx, my)) { looker.stopFinding(); return true; }
                for (int i = 0; i < findRects.size(); i++) {
                    if (findRects.get(i).has(mx, my)) { looker.toggleFind(findGuides.get(i)); return true; }
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        scrollTarget = Math.max(0, scrollTarget - scrollY * 30);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_TAB) {
            view = 1 - view;
            scroll = scrollTarget = 0;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** A one-line summary for logs. */
    public static String describe(AuctionLooker looker) {
        List<Listing> l = looker.listings();
        List<AuctionPrices.EasyMoney> easy = AuctionPrices.easyMoney(l, 3);
        StringBuilder b = new StringBuilder(String.format(Locale.ROOT, "%d listings", l.size()));
        for (AuctionPrices.EasyMoney e : easy) b.append("; ").append(e.stats().itemId()).append(' ').append(AuctionPrices.money(e.score())).append("/h");
        return b.toString();
    }
}
