package dev.veigapunk.afd;

import java.util.Locale;

/** Turns what yt-dlp says when it fails into a sentence for a person. */
record Problem(String text, boolean updateMayHelp) {

    static Problem of(String log) {
        String last = "";
        for (String line : log.split("\n")) if (line.startsWith("ERROR:")) last = line.substring(6).trim();
        String s = last.toLowerCase(Locale.ROOT);
        if (has(s, "no space left")) return new Problem("The phone is out of storage.", false);
        if (has(s, "name resolution", "no address associated", "network is unreachable", "failed to resolve", "no route to host"))
            return new Problem("No connection. Check the internet and try again.", false);
        if (has(s, "drm")) return new Problem("This video is copy-protected, so it can't be saved.", false);
        if (has(s, "not a bot")) return new Problem("The site is asking for a login to prove you're not a bot. Try another network, or try later.", true);
        if (has(s, "private video", "video is private", "account is private", "protected tweet", "not authorized to view"))
            return new Problem("This video is private.", false);
        if (has(s, "nsfw", "age-restricted", "confirm your age"))
            return new Problem("The site only shows this video to people who are logged in.", false);
        if (has(s, "log in", "login", "logged-in", "logged in", "sign in", "cookies", "registered users", "empty media response"))
            return new Problem("The site only shows this video to people who are logged in.", true);
        if (has(s, "no video could be found", "no video in this", "there is no video", "no media found"))
            return new Problem("There is no video in this post.", false);
        if (has(s, "unsupported url", "no video formats found", "unable to extract"))
            return new Problem("No video was found on this page.", true);
        if (has(s, "not available in your country", "geo restrict", "geo-restrict", "from your location"))
            return new Problem("This video is not available in your country.", false);
        if (has(s, "timed out", "connection reset", "connection refused", "remote end closed", "incompleteread"))
            return new Problem("The connection broke. Try again.", false);
        if (has(s, "http error 404", "http error 410", "not exist", "been removed", "has been deleted", "video unavailable"))
            return new Problem("This video is gone, or the link is wrong.", false);
        if (last.isEmpty()) return new Problem("Something went wrong. Try again.", true);
        last = last.replaceFirst("^\\[[^]]*] (?:[\\w-]+: )?", "").replaceFirst("(?s)(; please report this issue|\\(caused by).*$", "").trim();
        return new Problem(last.length() > 200 ? last.substring(0, 200) + "…" : last, true);
    }

    private static boolean has(String s, String... any) {
        for (String a : any) if (s.contains(a)) return true;
        return false;
    }
}
