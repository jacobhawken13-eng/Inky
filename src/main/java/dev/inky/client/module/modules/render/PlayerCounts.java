package dev.inky.client.module.modules.render;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads player counts and says what a difference between two of them means. Pure logic, unit tested.
 *
 * <p>A big network (Donut SMP shows 17k in the server list) runs many game servers behind one
 * address. The server list and the tab header count everyone on all of them, while the tab list
 * only holds the players on the server you are on. That gap is thousands of players who are
 * simply elsewhere, not hidden. A vanished player on your own server shows up as a gap of one or
 * two, on a server whose count and tab list otherwise agree.
 */
public final class PlayerCounts {

    public enum Kind {
        /** The counts agree: nobody hidden as far as counting can tell. */
        AGREE,
        /** A few more online than shown: probably vanished players on this server. */
        HIDDEN,
        /** Far more online than shown: a network, the rest are on its other servers. */
        NETWORK
    }

    public record Verdict(Kind kind, int online, int shown, int gap) {}

    /** Up to this many missing (and no more than a quarter of those shown) can be vanished staff. */
    static final int MAX_HIDDEN = 8;

    private PlayerCounts() {}

    public static Verdict compare(int online, int shown) {
        int gap = online - shown;
        if (gap <= 0) return new Verdict(Kind.AGREE, online, shown, 0);
        if (gap > MAX_HIDDEN || gap > Math.max(2, shown / 4)) return new Verdict(Kind.NETWORK, online, shown, gap);
        return new Verdict(Kind.HIDDEN, online, shown, gap);
    }

    private static final Pattern NUMBER_FIRST = Pattern.compile(
        "(?i)(\\d{1,3}(?:[,.\\s]\\d{3})+|\\d+(?:\\.\\d+)?)\\s*([km])?\\s*(?:players|online|playing)");
    private static final Pattern WORD_FIRST = Pattern.compile(
        "(?i)(?:online|players)[^0-9\\n]{0,12}(\\d{1,3}(?:[,.]\\d{3})+|\\d+(?:\\.\\d+)?)\\s*([km](?![a-z]))?");
    private static final Pattern SLASH = Pattern.compile("(\\d{1,6})\\s*/\\s*\\d{1,6}");

    /**
     * The biggest player count in a tab header or footer ("17.3K Players", "Online: 120",
     * "52/200"), or -1 when there is none.
     */
    public static int headerCount(String text) {
        int best = -1;
        for (Pattern p : new Pattern[] { NUMBER_FIRST, WORD_FIRST }) {
            Matcher m = p.matcher(text);
            while (m.find()) best = Math.max(best, number(m.group(1), m.group(2)));
        }
        Matcher m = SLASH.matcher(text);
        while (m.find()) best = Math.max(best, Integer.parseInt(m.group(1)));
        return best;
    }

    /** "17.3" with "k" is 17300; "17,267" is 17267. */
    static int number(String digits, String suffix) {
        String d = digits.replace(" ", "");
        double v;
        if (suffix != null && !suffix.isEmpty()) {
            v = Double.parseDouble(d.replace(",", ""));
            v *= suffix.toLowerCase(Locale.ROOT).equals("m") ? 1_000_000 : 1_000;
        } else if (d.matches("\\d{1,3}([,.]\\d{3})+")) {
            v = Double.parseDouble(d.replace(",", "").replace(".", ""));
        } else {
            v = Double.parseDouble(d.replace(",", ""));
        }
        return (int) Math.min(Integer.MAX_VALUE, Math.round(v));
    }

    /** 17267 as "17.3k", 950 as "950". */
    public static String shortCount(int n) {
        if (n >= 1_000_000) return String.format(Locale.ROOT, "%.1fm", n / 1_000_000.0);
        if (n >= 10_000) return String.format(Locale.ROOT, "%.1fk", n / 1000.0);
        return Integer.toString(n);
    }
}
