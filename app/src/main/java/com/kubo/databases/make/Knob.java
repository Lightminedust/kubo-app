package com.kubo.databases.make;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Something it is started with, written in the command of its file. */
public enum Knob {
    /** How many may be connected at once. */
    CONNECTIONS("100"),
    /** How much of its data it keeps at hand, in megabytes. */
    CACHE("128"),
    /** How much a Redis may hold, in megabytes. */
    MOST(""),
    /** What a Redis does once it is full. */
    FULL("noeviction"),
    /** Whether a Redis writes each change down. */
    KEPT("yes");

    private final String usual;

    Knob(String usual) {
        this.usual = usual;
    }

    /** What it is when nothing is said of it, empty when nothing holds it back. */
    public String usual(Flavour flavour) {
        return this == CONNECTIONS && flavour != Flavour.POSTGRES ? flavour == Flavour.MONGO ? "" : "151" : this == CACHE && flavour == Flavour.MONGO
                ? "" : usual;
    }

    public static List<Knob> of(Flavour flavour) {
        return switch (flavour) {
            case REDIS, VALKEY -> List.of(MOST, FULL, KEPT);
            default -> List.of(CONNECTIONS, CACHE);
        };
    }

    private String flag(Flavour flavour) {
        return switch (this) {
            case CONNECTIONS -> flavour == Flavour.POSTGRES ? "max_connections" : flavour == Flavour.MONGO ? "--maxConns" : "--max-connections";
            case CACHE -> flavour == Flavour.POSTGRES ? "shared_buffers" : flavour == Flavour.MONGO ? "--wiredTigerCacheSizeGB"
                    : "--innodb-buffer-pool-size";
            case MOST -> "--maxmemory";
            case FULL -> "--maxmemory-policy";
            case KEPT -> "--appendonly";
        };
    }

    /** As its command says it. */
    String written(Flavour flavour, String value) {
        String flag = flag(flavour);
        return switch (flavour) {
            case POSTGRES -> "-c " + flag + "=" + value + (this == CACHE ? "MB" : "");
            case MYSQL, MARIADB -> flag + "=" + value + (this == CACHE ? "M" : "");
            case MONGO -> flag + " " + (this == CACHE ? figure(Long.parseLong(value) / 1024.0) : value);
            case REDIS, VALKEY -> flag + " " + value + (this == MOST ? "mb" : "");
        };
    }

    private static String figure(double value) {
        String its = String.format(java.util.Locale.ROOT, "%.2f", value);
        return its.contains(".") ? its.replaceFirst("\\.?0+$", "") : its;
    }

    /** What a command says of it, null when it says nothing. */
    String read(Flavour flavour, String command) {
        Matcher its = Pattern.compile("(?i)(?:^|\\s)(?:-c\\s*|--)?" + Pattern.quote(flag(flavour).replaceFirst("^--", ""))
                + "[=\\s]+['\"]?([\\w.-]+)").matcher(command);
        if (!its.find()) {
            return null;
        }
        String value = its.group(1);
        if (this != CACHE && this != MOST) {
            return value;
        }
        Matcher size = Pattern.compile("(?i)([\\d.]+)\\s*([kmgt]?)b?").matcher(value);
        if (!size.matches()) {
            return null;
        }
        double many = Double.parseDouble(size.group(1));
        String unit = flavour == Flavour.MONGO ? "g" : size.group(2).toLowerCase(java.util.Locale.ROOT);
        double mega = switch (unit) {
            case "k" -> many / 1024;
            case "m" -> many;
            case "g" -> many * 1024;
            case "t" -> many * 1024 * 1024;
            // PostgreSQL counts it in pages of 8 kB, the others in bytes.
            default -> flavour == Flavour.POSTGRES ? many / 128 : many / (1 << 20);
        };
        return String.valueOf(Math.max(1, Math.round(mega)));
    }
}
