package com.kubo.hardware;

import static com.kubo.i18n.Words.t;

import com.kubo.tasks.TaskWords;

import java.time.Instant;
import java.time.ZoneId;

/** What the machine says of itself, in a few words, the same on every screen. */
public final class HardwareWords {

    private HardwareWords() {
    }

    /** Why a disk is not well. */
    public static String sign(Smart.Sign sign) {
        long count = sign.count();
        return switch (sign.clue()) {
            case SAYS_SO -> t("it says itself that it is failing");
            case LOCKED -> t("it put itself in read only");
            case SPARE -> t("{0} % of its spare room left", count);
            case UNREADABLE -> count == 1 ? t("1 sector unreadable") : t("{0} sectors unreadable", count);
            case REPLACED -> count == 1 ? t("1 sector replaced") : t("{0} sectors replaced", count);
            case UNREPAIRED -> count == 1 ? t("1 read not repaired") : t("{0} reads not repaired", count);
            case WORN -> t("{0} % of its life used", count);
            case CABLE -> t("{0} errors on its cable", count);
            case TEST -> t("its last test failed");
            case KERNEL -> {
                if (sign.since() == null) {
                    yield count == 1 ? t("1 error since the start") : t("{0} errors since the start", count);
                }
                String since = TaskWords.moment(sign.since(), Instant.now(), ZoneId.systemDefault());
                yield count == 1 ? t("1 error since {0}", since) : t("{0} errors since {1}", count, since);
            }
        };
    }

    /** What a sensor is called in a sentence. */
    public static String part(Hardware.Sensor sensor) {
        return switch (sensor.part()) {
            case PROCESSOR -> t("the processor");
            case GRAPHICS -> t("the graphics card");
            case MEMORY -> t("the memory");
            case DISK -> sensor.disk().isEmpty() ? t("a disk") : sensor.disk();
            case BOARD -> t("the board");
            case NETWORK -> t("the network card");
            case OTHER -> sensor.chip();
        };
    }

    public static String degrees(double celsius) {
        return Math.round(celsius) + "°";
    }

    /** How long a battery still holds. */
    public static String holds(long seconds) {
        long minutes = Math.max(1, seconds / 60);
        return minutes < 60 ? minutes + " min" : minutes / 60 + " h" + (minutes % 60 == 0 ? ""
                : " " + minutes % 60 + " min");
    }

    /** How long a disk has been on in its life. */
    public static String life(long hours) {
        long days = hours / 24;
        if (days < 60) {
            return days < 2 ? t("{0} hours", hours) : t("{0} days", days);
        }
        if (days < 730) {
            return t("{0} months", Math.round(days / 30.4));
        }
        String years = String.format(java.util.Locale.ROOT, "%.1f", days / 365.25).replace(".0", "");
        return t("{0} years", com.kubo.i18n.Words.french() ? years.replace('.', ',') : years);
    }
}
