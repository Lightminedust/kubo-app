package com.kubo.model.services;

import java.time.Duration;

/** How long something lasts, as systemd writes it: a run of pieces such as {@code 1min 2.345s}, {@code 512ms} or {@code 45us}. */
public final class Lasting {

    private Lasting() {
    }

    /** Null for what is no time: anything systemd could not measure is left out rather than counted as nothing. */
    public static Duration parse(String text) {
        double millis = 0;
        boolean found = false;
        for (String piece : (text == null ? "" : text).trim().split("\\s+")) {
            int end = 0;
            while (end < piece.length() && (Character.isDigit(piece.charAt(end)) || piece.charAt(end) == '.')) {
                end++;
            }
            if (end == 0) {
                continue;
            }
            double value;
            try {
                value = Double.parseDouble(piece.substring(0, end));
            } catch (NumberFormatException e) {
                continue;
            }
            double scale = switch (piece.substring(end)) {
                case "w" -> 604_800_000;
                case "d" -> 86_400_000;
                case "h" -> 3_600_000;
                case "min" -> 60_000;
                case "s" -> 1_000;
                case "ms" -> 1;
                case "us" -> 0.001;
                default -> -1;
            };
            // "0" is the only one written without its unit.
            if (scale > 0 || value == 0) {
                millis += value * Math.max(0, scale);
                found = true;
            }
        }
        return found ? Duration.ofNanos(Math.round(millis * 1_000_000)) : null;
    }
}
