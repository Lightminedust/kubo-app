package com.kubo.ui.scope;

import java.util.Locale;

/**
 * Short, uppercase renderings of numbers for the editorial layout.
 */
public final class Format {

    private static final String[] UNITS = {"B", "KB", "MB", "GB", "TB"};
    /** Octets, as French writes sizes: 8,0 Go. */
    private static final String[] FRENCH_UNITS = {"o", "Ko", "Mo", "Go", "To"};
    // Network full scale: 100 Mbit/s.

    private Format() {
    }

    public static String bytes(long bytes) {
        double value = bytes;
        int unit = 0;
        while (value >= 1024 && unit < UNITS.length - 1) {
            value /= 1024;
            unit++;
        }
        String number = unit == 0 || value >= 100
                ? String.format(Locale.ROOT, "%.0f", value)
                : String.format(Locale.ROOT, "%.1f", value).replace(".0", "");
        boolean french = com.kubo.i18n.Words.french();
        return (french ? number.replace('.', ',') : number) + " " + (french ? FRENCH_UNITS : UNITS)[unit];
    }

    /** A count with its thousands apart, as both languages read them in a terminal: 12 400. */
    public static String count(long value) {
        return String.format(Locale.ROOT, "%,d", value).replace(',', ' ');
    }

    public static String rate(long bytesPerSecond) {
        return bytes(bytesPerSecond) + "/s";
    }

    public static String percent(double value) {
        String said = String.format(Locale.ROOT, value >= 10 ? "%.0f %%" : "%.1f %%", value);
        return com.kubo.i18n.Words.french() ? said.replace('.', ',') : said;
    }

    static String uptime(long seconds) {
        long days = seconds / 86_400;
        long hours = seconds % 86_400 / 3_600;
        long minutes = seconds % 3_600 / 60;
        if (days > 0) {
            return days + (com.kubo.i18n.Words.french() ? "j " : "d ") + hours + "h";
        }
        if (hours > 0) {
            return hours + "h " + minutes + "m";
        }
        return minutes + "m";
    }

}
