package dev.veigapunk.afd;

import java.util.Locale;

/** One line of progress: how far, and the same in words. Percent is -1 while the size is unknown. */
record Progress(int percent, String detail) {
    static final String TEMPLATE = "download:@p\t%(progress.downloaded_bytes)s\t%(progress.total_bytes)s\t"
            + "%(progress.total_bytes_estimate)s\t%(progress.speed)s\t%(progress.eta)s\t%(info.vcodec)s";

    static Progress parse(String line) {
        String[] f = line.split("\t", -1);
        double done = number(f, 1), total = number(f, 2), speed = number(f, 4), left = number(f, 5);
        if (total <= 0) total = number(f, 3);
        StringBuilder s = new StringBuilder(f.length > 6 && f[6].equals("none") ? "Audio: " : "");
        s.append(total > 0 ? size(Math.max(done, 0)) + " of " + size(total) : size(Math.max(done, 0)));
        if (speed >= 1000) s.append(" · ").append(size(speed)).append("/s");
        if (left > 0 && left < 36_000) s.append(" · ").append(time((long) left)).append(" left");
        return new Progress(total > 0 && done >= 0 ? (int) Math.min(100, done * 100 / total) : -1, s.toString());
    }

    private static double number(String[] f, int i) {
        try {
            return i < f.length ? Double.parseDouble(f[i]) : -1;
        } catch (NumberFormatException e) {
            return -1; // "NA"
        }
    }

    static String size(double bytes) {
        if (bytes < 1e6) return Math.round(bytes / 1e3) + " kB";
        if (bytes < 1e9) return String.format(Locale.US, bytes < 1e7 ? "%.1f MB" : "%.0f MB", bytes / 1e6);
        return String.format(Locale.US, "%.2f GB", bytes / 1e9);
    }

    static String time(long s) {
        return s < 3600 ? String.format(Locale.US, "%d:%02d", s / 60, s % 60)
                : String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }
}
