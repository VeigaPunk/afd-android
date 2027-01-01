package dev.veigapunk.afd;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds the link in whatever text another app shares. */
final class Links {
    private static final Pattern FULL = Pattern.compile("https?://[^\\s<>\"]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern BARE = Pattern.compile("^(?:[a-z0-9-]+\\.)+[a-z]{2,}/\\S+$", Pattern.CASE_INSENSITIVE);

    private Links() { }

    /** The last link in the text, as apps put it after the title, or null. */
    static String find(CharSequence text) {
        if (text == null) return null;
        String found = null;
        Matcher m = FULL.matcher(text);
        while (m.find()) found = m.group();
        if (found == null && BARE.matcher(text.toString().trim()).matches()) found = "https://" + text.toString().trim();
        return found == null ? null : trim(found);
    }

    private static String trim(String link) {
        int end = link.length();
        while (end > 0) {
            char c = link.charAt(end - 1);
            String s = link.substring(0, end);
            boolean opened = c == ')' && s.replace("(", "").length() <= s.replace(")", "").length(); // has its own (
            if (".,;:!?'”’»)]}".indexOf(c) < 0 || opened) break;
            end--;
        }
        return link.substring(0, end);
    }

    /** "https://www.x.com/a/b" becomes "x.com". */
    static String site(String link) {
        Matcher m = Pattern.compile("^https?://(?:[^/@]*@)?([^/:?#]+)", Pattern.CASE_INSENSITIVE).matcher(link);
        if (!m.find()) return link;
        return m.group(1).toLowerCase(Locale.ROOT).replaceFirst("^(www|m|mobile)\\.", "");
    }
}
