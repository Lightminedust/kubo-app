package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.packages.AptSource;
import com.kubo.model.packages.DebVersion;
import com.kubo.model.packages.DebVersion.Leap;
import com.kubo.model.packages.Habits;
import com.kubo.model.packages.Kernels;
import com.kubo.model.packages.Machine;
import com.kubo.model.packages.Offer;
import com.kubo.model.packages.Past;
import com.kubo.model.packages.Past.Did;
import com.kubo.model.packages.SigningKey;
import com.kubo.model.packages.Trust;
import com.kubo.model.packages.Trust.Trouble;
import com.kubo.model.packages.Update;
import com.kubo.model.packages.Uses;
import com.kubo.ui.Figures;
import com.kubo.ui.MapSigns;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

/** How packages are said, and in which colour: the same in the list, in their picture and in what happened to them. */
final class PackageWords {

    /** What is most worth knowing of something, and in which colour. */
    record Said(String words, Color ink) {
    }

    /** Longer than this, the version that is left is not said beside the one that comes. */
    private static final int BOTH = 24;

    private PackageWords() {
    }

    // Versions

    /** In the list: one of security says so, a leap says from where to where, the rest that it is a correction. */
    static Said said(Update update) {
        if (update.security()) {
            return new Said(t("security"), MapSigns.ALERT);
        }
        return new Said(update.kernel() || update.leap() != Leap.FIX ? versions(update) : t("correction"),
                update.leap() == Leap.MAJOR ? MapSigns.AMBER : MapSigns.MUTED);
    }

    /** From where to where a program goes: a kernel as the system names it, the others as their authors number them. */
    static String versions(Update update) {
        if (update.kernel()) {
            return update.along().stream().map(offer -> Kernels.release(offer.name())).filter(release -> release != null).findFirst()
                    .map(release -> "→ " + release.replaceFirst("-[a-z]+$", "")).orElseGet(() -> versions(update.first()));
        }
        return versions(update.first());
    }

    static String versions(Offer offer) {
        String from = short_(offer.from(), offer.to());
        String to = short_(offer.to(), offer.from());
        return from.isEmpty() || from.length() + to.length() > BOTH ? "→ " + to : from + " → " + to;
    }

    /** What its authors call it, or only what the distribution added to it when that is all that changed. */
    private static String short_(String version, String other) {
        String upstream = DebVersion.upstream(version);
        if (version.isEmpty() || !upstream.equals(DebVersion.upstream(other))) {
            return upstream;
        }
        int dash = version.lastIndexOf('-');
        return dash < 0 ? version.replaceFirst("^\\d+:", "") : version.substring(dash + 1);
    }

    /** How far a new version is from the one that is there. */
    static Said leap(Update update) {
        String words = switch (update.leap()) {
            case FIX -> t("the same version, corrected");
            case NEWER -> t("a newer version");
            case MAJOR -> t("a major version");
        };
        return new Said(words, update.leap() == Leap.MAJOR ? MapSigns.AMBER : MapSigns.DIM);
    }

    // Services

    /** "nginx" for nginx.service. The first program of the server has the name everybody gives it. */
    static String service(String unit) {
        return unit.equals(Uses.INIT) ? "systemd" : unit.replaceFirst("\\.(service|scope)$", "");
    }

    // Time

    static String when(LocalDateTime at, Machine machine) {
        LocalDateTime now = machine.clock();
        return at == null ? "" : Figures.when(at, now == null ? LocalDateTime.now() : now);
    }

    static String when(Instant at, Machine machine) {
        return at == null ? "" : when(machine.at(at), machine);
    }

    /** How long ago that was by the clock of the server, empty when one of the two is not known. */
    static String ago(LocalDateTime at, Machine machine) {
        LocalDateTime now = machine.clock();
        return at == null || now == null ? "" : Figures.lasted(Duration.between(at, now));
    }

    static String ago(Instant at, Machine machine) {
        return at == null ? "" : ago(machine.at(at), machine);
    }

    // What happened

    static String did(Did did) {
        return switch (did) {
            case INSTALLED -> Words.context("package", "installed");
            case UPGRADED -> Words.context("package", "updated");
            case DOWNGRADED -> t("put back to a former version");
            case REMOVED -> Words.context("package", "removed");
            case REINSTALLED -> t("installed again");
        };
    }

    static Color ink(Did did) {
        return switch (did) {
            case INSTALLED, REINSTALLED -> MapSigns.GREEN;
            case UPGRADED -> MapSigns.CYAN;
            case DOWNGRADED, REMOVED -> MapSigns.AMBER;
        };
    }

    /** Who asked for it: an account, or the server on its own. */
    static String by(Past past) {
        return past.alone() ? t("by itself") : past.by().isEmpty() ? "root" : past.by();
    }

    // What the server does on its own

    static Said habits(Habits habits, Machine machine) {
        if (habits.secured()) {
            String next = when(habits.next(), machine);
            return new Said(habits.all() ? t("with the rest, by itself {0}", next) : t("by itself {0}", next), MapSigns.GREEN);
        }
        return new Said(t("nobody installs it"), MapSigns.AMBER);
    }

    /** "9 Nov" for a day of these last months, "9 Nov 2025" for one before them. */
    static String day(LocalDate day, Machine machine) {
        LocalDateTime now = machine.clock() == null ? LocalDateTime.now() : machine.clock();
        return Math.abs(ChronoUnit.DAYS.between(day, now.toLocalDate())) > 300 ? day(day) : day.format(DateTimeFormatter.ofPattern("d MMM",
                Words.french() ? Locale.FRENCH : Locale.ENGLISH));
    }

    /** "15 Jan 2029". */
    static String day(LocalDate day) {
        return day == null ? "" : day.format(DateTimeFormatter.ofPattern("d MMM yyyy", Words.french() ? Locale.FRENCH : Locale.ENGLISH));
    }

    /** "Apr 2029". */
    static String month(LocalDate day) {
        return day.format(DateTimeFormatter.ofPattern("MMM yyyy", Words.french() ? Locale.FRENCH : Locale.ENGLISH));
    }

    // Where they come from

    static Said trouble(Trouble trouble, AptSource source, Trust trust, Machine machine) {
        return switch (trouble) {
            case KEY_STOLEN -> new Said(t("its key was stolen"), MapSigns.ALERT);
            case KEY_MISSING -> new Said(t("its key is missing"), MapSigns.ALERT);
            case KEY_OVER -> new Said(t("its key is over"), MapSigns.ALERT);
            case SILENT -> new Said(t("never answered"), MapSigns.ALERT);
            case OTHER_SYSTEM -> new Said(t("made for {0}", Trust.writtenFor(source, machine)), MapSigns.AMBER);
            case TWICE -> new Said(t("written twice"), MapSigns.AMBER);
            case UNCHECKED -> new Said(t("nobody checks it"), MapSigns.AMBER);
            case KEY_ENDS -> new Said(t("its key ends {0}", day(trust.until(source))), MapSigns.AMBER);
            case OLD -> new Said(t("nothing new for {0}", ago(trust.published(source), machine)), MapSigns.AMBER);
        };
    }

    /** Who a key says it is of, without what it is for nor the address of whoever made it. */
    static String signer(SigningKey key) {
        String who = key.identity().replaceFirst("\\s*<.*$", "").replaceAll("\\s*\\([^)]*\\)", "").replaceFirst(
                "^Launchpad PPA for ", "").replaceFirst(
                "(?i)\\s+((archive )?(automatic )?(package )?(repository )?(release )?signing key|release key|gpg key|key)$", "").strip();
        return who.isEmpty() ? key.shortId() : who;
    }

    /** What the disk has left, before and after: or only what changes, when that is too little to be seen in it. */
    static String disk(long free, long takes) {
        String before = Figures.bytes(free);
        String after = Figures.bytes(Math.max(0, free - takes));
        return !before.equals(after) ? Words.context("disk", "{0} free", before) + " → " + after : takes > 0 ? t("{0} on the disk", Figures
                .bytes(takes)) : t("frees {0}", Figures.bytes(-takes));
    }

    // Several of them

    /** The first of them by name, and how many others there are. */
    static String few(List<String> names, int most) {
        String few = String.join(", ", names.subList(0, Math.min(most, names.size())));
        return names.size() > most ? few + ", " + t("{0} more", names.size() - most) : few;
    }

    static String packages(int count) {
        return count == 1 ? t("1 package") : t("{0} packages", count);
    }

    static String services(int count) {
        return count == 1 ? t("1 service") : t("{0} services", count);
    }
}
