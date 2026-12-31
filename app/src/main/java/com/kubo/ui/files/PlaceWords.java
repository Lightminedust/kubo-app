package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.files.Place;
import com.kubo.model.files.PlaceBook;
import com.kubo.model.files.RemoteEntry;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.tasks.TaskWords;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What a folder or a file is for, in the fewest words: beside its name in the tree, and on a row of its own. */
final class PlaceWords {

    /**
     * Words beside a name.
     *
     * @param within true when they are about something further down, which says it itself once the folder is open
     * @param tagged true when each is brought out as a tag: what somebody put there, not what every Linux has
     */
    record Use(String words, Color colour, boolean within, boolean tagged) {
        static final Use NONE = new Use("", Color.TRANSPARENT);

        Use(String words, Color colour) {
            this(words, colour, false);
        }

        Use(String words, Color colour, boolean within) {
            this(words, colour, within, true);
        }

        /** Each thing said, apart: "git", "node". */
        List<String> parts() {
            return words.isEmpty() ? List.of() : List.of(words.split(" {2,}"));
        }

        /** What is left to say of a folder whose content is on screen beside it. */
        Use opened() {
            return within ? NONE : this;
        }
    }

    private final PlaceBook book;
    private final Map<String, Use> said = new HashMap<>();

    PlaceWords(PlaceBook book) {
        this.book = book;
    }

    PlaceBook book() {
        return book;
    }

    /** Asked for every row of every picture: each entry is thought about once. */
    Use beside(RemoteEntry entry) {
        return said.computeIfAbsent(entry.path() + '\0' + entry.holds(), key -> think(entry));
    }

    private Use think(RemoteEntry entry) {
        if (entry.path().equals("/")) {
            return Use.NONE;
        }
        List<Place> there = book.at(entry.path());
        if (!there.isEmpty()) {
            Place worst = there.stream().filter(place -> place.state() == Place.State.FAILED).findFirst()
                    .orElse(there.get(0));
            return new Use(said(worst), colour(worst));
        }
        if (!entry.isDirectory()) {
            return Use.NONE;
        }
        List<Place> under = book.under(entry.path());
        for (Place place : under) {
            if (place.state() == Place.State.FAILED) {
                return new Use(said(place), colour(place), true);
            }
        }
        String system = system(entry.path());
        if (!system.isEmpty()) {
            return new Use(system, BranchStyle.MUTED, false, false);
        }
        if (!under.isEmpty()) {
            return new Use(inside(under), BranchStyle.LOCAL, true);
        }
        return entry.holds().isEmpty() ? Use.NONE
                : new Use(entry.holds().replace(" ", "  "), BranchStyle.CODE);
    }

    /** One use in full: "service shop-api stopped", "node on port 3000". */
    static String said(Place place) {
        String words = switch (place.kind()) {
            case SITE -> place.name().isEmpty() ? t("site") : t("site {0}", place.name());
            case SERVICE -> t("service {0}", place.name());
            case PROGRAM -> place.detail().isEmpty() ? place.name() : t("{0} on port {1}", place.name(), place.detail());
            case COMPOSE -> t("compose {0}", place.name());
            case CONTAINER -> t("container {0}", place.name());
            case TASK -> t("scheduled task");
            case DISK -> place.detail().isEmpty() ? t("disk {0}", place.name())
                    : t("disk {0}, {1} % full", place.name(), place.detail());
        };
        String state = state(place);
        return place.state() == Place.State.STOPPED || place.state() == Place.State.FAILED ? words + " " + state : words;
    }

    /** What an entry is for as the tree of this view says it, or empty. */
    static String said(FilesView view, RemoteEntry entry) {
        return view.useOf(entry).words();
    }

    static String kind(Place place) {
        return switch (place.kind()) {
            case SITE -> t("site");
            case SERVICE -> t("service");
            case PROGRAM -> t("program");
            case COMPOSE -> t("compose");
            case CONTAINER -> t("container");
            case TASK -> t("task");
            case DISK -> t("disk");
        };
    }

    /** What is known of it beside its name: how it stands, the port it answers on, when it runs. */
    static String state(Place place) {
        return switch (place.kind()) {
            case PROGRAM -> place.detail().isEmpty() ? Words.context("service", "running")
                    : t("port {0}", place.detail());
            case TASK -> when(place.detail());
            case DISK -> place.detail().isEmpty() ? "" : t("{0} % full", place.detail());
            case COMPOSE -> place.state() == Place.State.STOPPED ? Words.context("service", "stopped")
                    : place.detail().isEmpty() ? "" : t("{0} running", place.detail());
            default -> switch (place.state()) {
                case RUNNING -> Words.context("service", "running");
                case STOPPED -> Words.context("service", "stopped");
                case FAILED -> Words.context("service", "failed");
                case UNKNOWN -> "";
            };
        };
    }

    /** A schedule in words, or as it is written when it cannot be read. */
    private static String when(String schedule) {
        try {
            return TaskWords.when(CronSchedule.read(schedule));
        } catch (RuntimeException notASchedule) {
            return schedule;
        }
    }

    static Color colour(Place place) {
        if (place.kind() == Place.Kind.DISK) {
            return full(place) ? BranchStyle.ALERT : BranchStyle.LOCAL;
        }
        return switch (place.state()) {
            case FAILED -> BranchStyle.ALERT;
            case STOPPED -> BranchStyle.LINK;
            default -> BranchStyle.LOCAL;
        };
    }

    private static boolean full(Place disk) {
        try {
            return Integer.parseInt(disk.detail()) >= 90;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** The screen of the server that shows it. */
    static String screen(Place place) {
        return switch (place.kind()) {
            case SITE -> "network";
            case SERVICE -> "services:" + place.name() + (place.name().contains(".") ? "" : ".service");
            case PROGRAM -> "apps";
            case COMPOSE, CONTAINER -> "docker";
            case TASK -> "tasks";
            case DISK -> "hardware";
        };
    }

    /** What is somewhere under a folder: one thing by its name, several by how many of each. */
    static String inside(List<Place> under) {
        if (under.size() == 1) {
            return said(under.get(0));
        }
        Map<Place.Kind, Integer> counts = new EnumMap<>(Place.Kind.class);
        under.forEach(place -> counts.merge(place.kind(), 1, Integer::sum));
        List<String> parts = new ArrayList<>();
        counts.forEach((kind, count) -> {
            if (parts.size() < 3) {
                parts.add(count == 1 ? said(under.stream().filter(place -> place.kind() == kind).findFirst().orElseThrow())
                        : count(kind, count));
            }
        });
        return String.join("  ", parts);
    }

    private static String count(Place.Kind kind, int count) {
        return switch (kind) {
            case SITE -> t("{0} sites", count);
            case SERVICE -> t("{0} services", count);
            case PROGRAM -> t("{0} programs", count);
            case COMPOSE -> t("{0} compose projects", count);
            case CONTAINER -> t("{0} containers", count);
            case TASK -> t("{0} tasks", count);
            case DISK -> t("{0} disks", count);
        };
    }

    /** The folders every Linux has, in a word each. */
    private static String system(String path) {
        return switch (path) {
            case "/etc" -> t("settings");
            case "/home" -> t("accounts");
            case "/root" -> t("root's home");
            case "/usr" -> t("installed programs");
            case "/opt" -> t("added programs");
            case "/var/lib" -> t("data of programs");
            case "/var/log" -> t("logs");
            case "/boot" -> t("start up");
            case "/tmp", "/var/tmp" -> t("temporary");
            case "/dev" -> t("devices");
            case "/proc", "/sys", "/run" -> t("in memory");
            default -> "";
        };
    }
}
