package dev.inky.client.util;

import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads a staff rank out of the text a server puts around a player's name. */
public final class RankText {

    /** Staff ranks, as servers write them. */
    private static final Pattern STAFF = Pattern.compile(
        "(?i)(?<![a-z])(owner|co-?owner|founder|admin|administrator|manager|staff|mod|moderator|t-?mod|trial[ -]?mod|jr[. -]?mod|sr[. -]?mod|"
        + "helper|support|dev|developer|trainee|headmod|head[ -]?mod|head[ -]?admin)(?![a-z])");

    /** Small capital letters a to z, which Unicode does not fold to plain letters. */
    private static final String SMALL_CAPS = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ";

    private RankText() {}

    /**
     * Text as plain letters. Servers write ranks in fancy letters (small capitals, full-width,
     * bold maths letters) and with colour codes; this undoes both, so a rank still reads "admin".
     */
    public static String plain(String text) {
        String s = Normalizer.normalize(text, Normalizer.Form.NFKC).replaceAll("§.", "");
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int small = SMALL_CAPS.indexOf(c);
            out.append(small >= 0 ? (char) ('a' + small) : c);
        }
        return out.toString();
    }

    /**
     * The staff rank in {@code text} ("Admin", "T-mod"), or null. The player's own name is left out
     * first: "Modern_Steve" is not a moderator.
     */
    public static String rank(String text, String playerName) {
        String cleaned = plain(text);
        if (playerName != null && !playerName.isEmpty()) cleaned = cleaned.replace(playerName, " ");
        Matcher m = STAFF.matcher(cleaned);
        if (!m.find()) return null;
        String rank = m.group(1).toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(rank.charAt(0)) + rank.substring(1);
    }
}
