package com.kubo.ui.databases;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.Calls.Who;
import com.kubo.databases.Flaw;
import com.kubo.databases.Held;
import com.kubo.databases.Store;
import com.kubo.databases.redis.RedisFacts;
import com.kubo.i18n.Words;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Parts;
import java.text.NumberFormat;
import java.time.Instant;
import java.util.Locale;
import javafx.scene.paint.Color;

/** What the databases are, what is wrong with them and who calls them, in a few words. */
public final class DataWords {

    private DataWords() {
    }

    public static String many(long figure) {
        return NumberFormat.getIntegerInstance(Words.french() ? Locale.FRANCE : Locale.US).format(figure);
    }

    /** A figure in as few letters as it takes: 12, 3 400, 1.2 M. */
    public static String brief(long figure) {
        if (figure < 100_000) {
            return many(figure);
        }
        double its = figure < 1_000_000 ? figure / 1e3 : figure < 1_000_000_000 ? figure / 1e6 : figure / 1e9;
        String said = its >= 100 ? String.valueOf(Math.round(its)) : String.format(Words.french() ? Locale.FRANCE : Locale.US, "%.1f", its);
        return said + (figure < 1_000_000 ? " k" : figure < 1_000_000_000 ? " M" : " G");
    }

    public static String keys(long many) {
        return many == 1 ? t("1 key") : t("{0} keys", brief(many));
    }

    /** What it is and in which version: "redis 7.4". */
    public static String kind(Held held) {
        Store store = held.store();
        String version = held.redis().known() ? held.redis().version() : store.tag();
        String its = held.redis().known() ? held.redis().flavour() : store.kind() == Store.Kind.MYSQL && store.image().contains("maria") ? "mariadb"
                : store.kind().word();
        java.util.regex.Matcher short0 = java.util.regex.Pattern.compile("^(\\d+(?:\\.\\d+)?)").matcher(version);
        return its + (short0.find() ? " " + short0.group(1) : "");
    }

    public static Color ink(Flaw flaw) {
        return flaw.grave() ? FineSigns.FAULT : MapSigns.AMBER;
    }

    /** What is wrong. */
    public static String said(Flaw flaw) {
        return switch (flaw.kind()) {
            case OPEN -> t("open to the internet, no password");
            case KNOCKED -> t("open to the internet");
            case SAVE_FAILED -> t("not copied on the disk any more");
            case JOURNAL_FAILED -> t("its journal is not written any more");
            case ASTRAY -> t("the one it follows does not answer");
            case FULL -> t("{0} % full, then it refuses to write", flaw.figure());
            case REFUSED -> t("connections turned away");
            case FORGETFUL -> t("nothing is kept on the disk");
            case LOOSE -> t("its data go with the container");
            case ENDLESS -> t("no limit to its memory");
            case KEYS -> t("a program reads every key at once");
            case BIG -> t("a big key");
            case ASLEEP -> t("nobody reads them any more");
            case WASTED -> t("memory held for nothing");
            case BEHIND -> t("a group does not follow");
        };
    }

    /** What more there is to say of it. */
    public static String detail(Flaw flaw) {
        return switch (flaw.kind()) {
            case OPEN, KNOCKED -> t("port {0}", String.valueOf(flaw.figure()));
            case SAVE_FAILED -> t("{0} changes would be lost", many(flaw.figure()));
            case JOURNAL_FAILED -> t("the disk may be full");
            case ASTRAY -> flaw.about();
            case FULL -> t("nothing goes by itself");
            case REFUSED -> t("{0} since it started", many(flaw.figure()));
            case FORGETFUL -> t("{0} lost at the next restart", keys(flaw.figure()));
            case LOOSE -> t("no volume, no folder");
            case ENDLESS -> t("it takes {0} now", Figures.bytes(flaw.figure()));
            case KEYS -> t("KEYS asked {0} times", many(flaw.figure()));
            case BIG, ASLEEP -> flaw.about() + "  ·  " + Figures.bytes(flaw.figure());
            case WASTED -> Figures.bytes(flaw.figure());
            case BEHIND -> flaw.about() + "  ·  " + many(flaw.figure());
        };
    }

    /** The word of what puts it right, or shows it. */
    public static String cure(Flaw flaw) {
        return switch (flaw.kind()) {
            case OPEN, KNOCKED -> t("close it");
            case SAVE_FAILED -> t("copy now");
            case JOURNAL_FAILED, ASTRAY, KEYS, BIG, ASLEEP, BEHIND -> t("see");
            case FULL, ENDLESS, REFUSED -> t("set it");
            case FORGETFUL -> t("keep them");
            case LOOSE -> t("give it a volume");
            case WASTED -> t("tidy up");
        };
    }

    public static String count(int databases) {
        return databases == 1 ? t("1 database") : t("{0} databases", databases);
    }

    public static String who(Caller caller) {
        return caller.who() == Who.PROGRAM ? caller.called().isEmpty() ? t("the server") : caller.called() : caller.called();
    }

    /** A name in the room there is: one that is a host's leaves its domain out rather than its end. */
    public static String name(String name, javafx.scene.text.Font font, double room) {
        if (com.kubo.ui.Flow.width(name, font) <= room || !name.contains(".") || name.matches("[0-9.]+")) {
            return name;
        }
        return name.substring(0, name.indexOf('.'));
    }

    /** How long something still has, or was left alone. */
    public static String lasts(long seconds) {
        return Parts.duration(seconds);
    }

    public static String ago(Instant at, Instant now) {
        return t("{0} ago", Parts.duration(Math.max(0, now.getEpochSecond() - at.getEpochSecond())));
    }

    /** What happens once it is full. */
    public static String full(String policy) {
        return switch (policy) {
            case "noeviction" -> t("it refuses to write");
            case "allkeys-lru" -> t("the least used lately go");
            case "allkeys-lfu" -> t("the least used go");
            case "allkeys-random" -> t("any of them go");
            case "volatile-lru" -> t("among those with an end, the least used lately go");
            case "volatile-lfu" -> t("among those with an end, the least used go");
            case "volatile-random" -> t("among those with an end, any go");
            case "volatile-ttl" -> t("those that end first go");
            default -> policy;
        };
    }

    /** Where it keeps what it holds, and since when. */
    public static String kept(RedisFacts facts, Instant now) {
        if (facts.forgetful()) {
            return t("not kept on the disk");
        }
        if (facts.saving()) {
            return t("copying");
        }
        if (facts.journal()) {
            return t("written down as it comes");
        }
        Instant at = facts.saved();
        return at == null ? "" : facts.unsaved() == 0 ? t("copied, nothing since") : t("copied {0}", ago(at, now));
    }
}
