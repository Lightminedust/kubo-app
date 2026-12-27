package com.kubo.ui.logs;

import com.kubo.i18n.Words;
import com.kubo.logs.Deed;
import com.kubo.logs.Deeds;
import com.kubo.logs.SessionHistory.Command;
import com.kubo.logs.Story.Did;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.ScreenSigns;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static com.kubo.i18n.Words.t;

/** How the logs are told: the word, the sign and the colour of what was done, and the times. */
final class LogsWords {

    private static final ZoneId HERE = ZoneId.systemDefault();
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(HERE);
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("HH:mm").withZone(HERE);

    /** What the rules name by themselves; anything else is the name of something and is never translated. */
    static final Set<String> THINGS = Set.of("machine", "firewall", "packages", "unused packages", "package cache", "list of packages",
            "installs under way", "stopped containers", "unused images", "build cache", "what docker no longer uses", "links between servers",
            "bridge between servers", "journals", "certificates", "keys", "a script", "accounts", "addresses", "apps", "cluster", "connections",
            "containers", "crontabs", "databases", "disks", "disk", "figures", "folders", "images", "logs", "machines", "memory", "networks",
            "open files", "processes", "processor", "services", "start-up", "volumes", "processor, memory, network", "listening ports", "programs");

    private LogsWords() {
    }

    static Glyph.Kind kind(Deed.Sort sort) {
        return switch (sort) {
            case LOOK -> Glyph.Kind.EYE;
            case FILE -> Glyph.Kind.FILE;
            case GONE -> Glyph.Kind.TRASH;
            case POWER -> Glyph.Kind.POWER;
            case PACKAGE -> Glyph.Kind.PACKAGE;
            case PEOPLE -> Glyph.Kind.USER;
            case DOOR -> Glyph.Kind.SHIELD;
            case BOX -> Glyph.Kind.CRATES;
            case DATA -> Glyph.Kind.DATABASE;
            case GIT -> Glyph.Kind.BRANCH;
            case TASK -> Glyph.Kind.CLOCK;
            case SETTING -> Glyph.Kind.WRENCH;
            case RUN -> Glyph.Kind.TERMINAL;
        };
    }

    static Color ink(Deed.Sort sort) {
        return switch (sort) {
            case LOOK, RUN -> MapSigns.MUTED;
            case FILE, BOX -> MapSigns.SAPPHIRE;
            case GONE -> MapSigns.MAGENTA;
            case POWER -> MapSigns.GREEN;
            case PACKAGE, TASK -> MapSigns.AMBER;
            case PEOPLE, DOOR, SETTING -> MapSigns.CYAN;
            case DATA, GIT -> FineSigns.VIOLET;
        };
    }

    static String verb(Deed deed) {
        return Words.context("deed", deed.verb());
    }

    /** What it was done to, named whole. */
    static String object(Deed deed) {
        String object = deed.object();
        String told = thing(object);
        if (deed.more() == 0) {
            return told;
        }
        return told.isEmpty() ? t("{0} items", deed.more()) : t("{0} and {1} more", told, deed.more());
    }

    /** A thing by its name, which is a word of ours or its own. */
    static String thing(String object) {
        return THINGS.contains(object) ? Words.context("deed", object) : object;
    }

    /** A command somebody typed is shown as it was typed; anything else in words. */
    static boolean raw(Did did) {
        return did.typed() && !did.deed().acts();
    }

    /** The whole of it on one line: "restart nginx.service". */
    static String line(Command command) {
        Deed deed = Deeds.of(command.command());
        if (command.byHand() && !deed.acts()) {
            return first(command.command());
        }
        return (verb(deed) + " " + object(deed) + (deed.with().isEmpty() ? "" : "  " + deed.with())).strip();
    }

    static String first(String text) {
        String line = text.strip().lines().findFirst().orElse("");
        return line.isEmpty() ? text.strip() : line;
    }

    /** The key of a screen, from who sent the command. */
    static String screen(String origin) {
        String key = origin.toLowerCase(Locale.ROOT);
        return switch (key) {
            case "monitor", "health" -> "server";
            case "user" -> "shell";
            case "links" -> "servers";
            default -> key;
        };
    }

    static ScreenSigns.Sign sign(String origin) {
        return ScreenSigns.of(screen(origin));
    }

    static String name(String origin) {
        return sign(origin).words();
    }

    static String clock(Instant at) {
        return CLOCK.format(at);
    }

    static String minutes(Instant at) {
        return SHORT.format(at);
    }

    /** "09:12 \u2192 09:40", or one of them when it is the same minute. */
    static String between(Instant start, Instant end) {
        String from = minutes(start);
        String to = minutes(end);
        return from.equals(to) ? from : from + " \u2192 " + to;
    }

    /** "today", "yesterday", or the day in full. */
    static String day(LocalDate day) {
        LocalDate now = LocalDate.now(HERE);
        return day.equals(now) ? t("today") : day.equals(now.minusDays(1)) ? t("yesterday") : full(day);
    }

    /** The same in as little room as it takes: the year only when it is not this one. */
    static String brief(LocalDate day) {
        LocalDate now = LocalDate.now(HERE);
        return day.equals(now) ? t("today") : day.equals(now.minusDays(1)) ? t("yesterday")
                : day.format(DateTimeFormatter.ofPattern(day.getYear() == now.getYear() ? "d MMM" : "d MMM yy", locale()));
    }

    static String full(LocalDate day) {
        return day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale()));
    }

    static String month(java.time.YearMonth month) {
        return month.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale()));
    }

    static Locale locale() {
        return Words.french() ? Locale.FRANCE : Locale.UK;
    }

    static String took(long ms) {
        return ms < 1000 ? ms + " ms" : ms < 60_000 ? String.format(locale(), "%.1f s", ms / 1000.0) : length(Duration.ofMillis(ms));
    }

    static String length(Duration length) {
        long s = Math.max(0, length.toSeconds());
        return s < 60 ? s + " s" : s < 3600 ? s / 60 + " min" : s % 3600 < 60 ? s / 3600 + " h" : s / 3600 + " h " + s % 3600 / 60 + " min";
    }

    static String times(List<Command> runs) {
        return "\u00d7" + runs.size();
    }

    static String actions(int count) {
        return count == 1 ? t("1 action") : t("{0} actions", count);
    }

    static String failures(int count) {
        return count == 1 ? t("1 failure") : t("{0} failures", count);
    }

    static String readings(int count) {
        return count == 1 ? t("1 reading") : t("{0} readings", count);
    }
}
