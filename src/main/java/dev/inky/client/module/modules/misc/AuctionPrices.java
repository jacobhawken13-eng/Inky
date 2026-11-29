package dev.inky.client.module.modules.misc;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads auction house pages: which screens are auctions, what each listing costs and who sells it,
 * and which items are worth the most for the least effort. Pure logic, unit tested.
 *
 * <p>Auction plugins write the price into the item's lore ("Price: $1.5K", "Buy it now: 250,000",
 * "ᴘʀɪᴄᴇ: $40ᴋ" in the small capitals Donut SMP uses). Text is first folded to plain letters, then
 * a labelled price wins over any other dollar amount.
 */
public final class AuctionPrices {

    /**
     * One listing on a page: item id ("minecraft:diamond"), its shown name, stack size, price,
     * seller, and the lore line the price was read from.
     */
    public record Listing(String itemId, String name, int count, double price, String seller, String source) {
        public Listing(String itemId, String name, int count, double price, String seller) {
            this(itemId, name, count, price, seller, "");
        }
        public double unitPrice() { return count <= 0 ? price : price / count; }
        public String key() { return itemId + "|" + name + "|" + count + "|" + price + "|" + seller; }
    }

    /**
     * One item across its believable listings: how many, the going rate per item (the cheaper end,
     * the price a seller has to beat) and the top unit price.
     */
    public record ItemStats(String itemId, String name, int listings, double rate, double maxUnit, double maxTotal) {}

    /**
     * The listings worth ranking, and what was left out: listings at the server's price cap
     * (junk listed at the maximum so nobody buys it), and listings priced far above what the
     * same item usually goes for.
     */
    public record Cleaned(List<Listing> kept, double cap, int atCap, int outliers) {}

    /** At least this many listings at exactly the top price make it the server's price cap. */
    static final int CAP_SHARED = 3;
    /** A listing more than this many times an item's going rate is not a real price. */
    static final double OUTLIER = 10;

    /** An item ranked for easy money: its stats, how to get it, and the score it was ranked by. */
    public record EasyMoney(ItemStats stats, ObtainGuide.Guide guide, double score) {}

    /** The hardest an item may be (on the guide's 1 to 10) to count as easy money. */
    public static final int MAX_EASY = 6;

    private AuctionPrices() {}

    // -- Text ----------------------------------------------------------------------------------

    private static final String SMALL = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ";

    /** Small capitals and fancy digits folded to plain lower-case text. */
    public static String fold(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int k = SMALL.indexOf(c);
            if (k >= 0) b.append((char) ('a' + k));
            else if (c == 'ꜱ' || c == 'ѕ') b.append('s');
            else if (c >= '０' && c <= '９') b.append((char) ('0' + (c - '０')));
            else if (c == '＄') b.append('$');
            else b.append(Character.toLowerCase(c));
        }
        return b.toString();
    }

    /** True when a container title names an auction house. */
    public static boolean isAuctionTitle(String title) {
        String t = fold(title).replaceAll("[^a-z0-9/ ]", " ").trim().replaceAll("\\s+", " ");
        return t.contains("auction") || t.contains("/ah") || t.equals("ah") || t.startsWith("ah ")
            || t.contains(" ah ") || t.endsWith(" ah") || t.contains("marketplace") || t.contains("market place")
            || t.contains("black market");
    }

    private static final String AMOUNT = "([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*(k|m|b|t|mil|bil)?(?![a-z])";
    private static final Pattern LABELLED = Pattern.compile(
        "(?:price|cost|buy it now|buy now|bin|current bid|starting bid|bid|for)\\s*[:\\-»>]*\\s*\\$?\\s*" + AMOUNT);
    private static final Pattern DOLLAR = Pattern.compile("\\$\\s*" + AMOUNT);
    private static final Pattern SELLER = Pattern.compile("(?:seller|sold by|owner|listed by|by)\\s*[:\\-»>]*\\s*([a-z0-9_.]{3,16})");

    /** The price in lore lines, or -1 when they carry none. A labelled price beats a bare dollar amount. */
    public static double price(List<String> lines) {
        double bare = -1;
        for (String raw : lines) {
            String line = fold(raw);
            Matcher m = LABELLED.matcher(line);
            if (m.find()) return amount(m.group(1), m.group(2));
            Matcher d = DOLLAR.matcher(line);
            if (bare < 0 && d.find()) bare = amount(d.group(1), d.group(2));
        }
        return bare;
    }

    /** The lore line the price was read from (as {@link #price} picks it), or "". */
    public static String priceSource(List<String> lines) {
        String bare = "";
        for (String raw : lines) {
            String line = fold(raw);
            if (LABELLED.matcher(line).find()) return raw.strip();
            if (bare.isEmpty() && DOLLAR.matcher(line).find()) bare = raw.strip();
        }
        return bare;
    }

    /** The seller's name in lore lines, or "". Kept in its original case. */
    public static String seller(List<String> lines) {
        for (String raw : lines) {
            String line = fold(raw);
            Matcher m = SELLER.matcher(line);
            if (m.find()) {
                // Find the same name in the original text to keep its case (folding keeps positions).
                int start = m.start(1), end = m.end(1);
                return raw.length() >= end ? raw.substring(start, end) : m.group(1);
            }
        }
        return "";
    }

    static double amount(String digits, String suffix) {
        double v;
        try {
            v = Double.parseDouble(digits.replace(",", ""));
        } catch (NumberFormatException e) {
            return -1;
        }
        if (suffix == null) return v;
        return switch (suffix) {
            case "k" -> v * 1e3;
            case "m", "mil" -> v * 1e6;
            case "b", "bil" -> v * 1e9;
            case "t" -> v * 1e12;
            default -> v;
        };
    }

    /** "$1.5M", "$250K", "$900". */
    public static String money(double v) {
        if (v >= 1e12) return String.format(Locale.ROOT, "$%.1fT", v / 1e12);
        if (v >= 1e9) return String.format(Locale.ROOT, "$%.1fB", v / 1e9);
        if (v >= 1e6) return String.format(Locale.ROOT, "$%.1fM", v / 1e6);
        if (v >= 1e4) return String.format(Locale.ROOT, "$%.0fK", v / 1e3);
        if (v >= 1e3) return String.format(Locale.ROOT, "$%.1fK", v / 1e3);
        return String.format(Locale.ROOT, "$%.0f", v);
    }

    // -- Ranking -------------------------------------------------------------------------------

    public static Cleaned clean(List<Listing> listings) {
        double top = 0;
        for (Listing l : listings) top = Math.max(top, l.price());
        int shared = 0;
        for (Listing l : listings) if (l.price() == top) shared++;
        double cap = shared >= CAP_SHARED ? top : -1;
        Map<String, List<Listing>> groups = new HashMap<>();
        int atCap = 0;
        for (Listing l : listings) {
            if (cap > 0 && l.price() >= cap) { atCap++; continue; }
            groups.computeIfAbsent(l.itemId(), k -> new ArrayList<>()).add(l);
        }
        List<Listing> kept = new ArrayList<>();
        int outliers = 0;
        for (List<Listing> g : groups.values()) {
            if (g.size() < 3) { kept.addAll(g); continue; }
            double rate = goingRate(g);
            for (Listing l : g) {
                if (l.unitPrice() > rate * OUTLIER) outliers++;
                else kept.add(l);
            }
        }
        return new Cleaned(kept, cap, atCap, outliers);
    }

    /** The lower quartile of unit prices: what the item sells for once sellers undercut each other. */
    static double goingRate(List<Listing> g) {
        List<Double> units = new ArrayList<>();
        for (Listing l : g) units.add(l.unitPrice());
        units.sort(null);
        return units.get((units.size() - 1) / 4);
    }

    /** Believable listings by price, highest first. */
    public static List<Listing> mostExpensive(List<Listing> listings, int max) {
        List<Listing> out = new ArrayList<>(clean(listings).kept());
        out.sort(Comparator.comparingDouble(Listing::price).reversed());
        return out.subList(0, Math.min(max, out.size()));
    }

    /** Each item once, with its going rate and highest unit price, from the listings given. */
    public static List<ItemStats> byItem(List<Listing> listings) {
        Map<String, List<Listing>> groups = new HashMap<>();
        for (Listing l : listings) groups.computeIfAbsent(l.itemId(), k -> new ArrayList<>()).add(l);
        List<ItemStats> out = new ArrayList<>();
        for (List<Listing> g : groups.values()) {
            double maxUnit = 0, maxTotal = 0;
            for (Listing l : g) {
                maxUnit = Math.max(maxUnit, l.unitPrice());
                maxTotal = Math.max(maxTotal, l.price());
            }
            out.add(new ItemStats(g.get(0).itemId(), g.get(0).name(), g.size(), goingRate(g), maxUnit, maxTotal));
        }
        return out;
    }

    /**
     * Items you can get yourself, ranked by money per hour: the going rate (the cheap end of the
     * believable listings, so one hopeful or joke price cannot carry an item) times how many a
     * player typically gathers in an hour by the guide's method. An item needs two listings to
     * count, and items harder than {@link #MAX_EASY} (elytra, tridents, golden apples) are left out.
     */
    public static List<EasyMoney> easyMoney(List<Listing> listings, int max) {
        List<EasyMoney> out = new ArrayList<>();
        for (ItemStats s : byItem(clean(listings).kept())) {
            ObtainGuide.Guide g = ObtainGuide.of(s.itemId());
            if (g == null || g.difficulty() > MAX_EASY || s.listings() < 2) continue;
            out.add(new EasyMoney(s, g, s.rate() * g.perHour()));
        }
        out.sort(Comparator.comparingDouble(EasyMoney::score).reversed());
        return out.subList(0, Math.min(max, out.size()));
    }
}
