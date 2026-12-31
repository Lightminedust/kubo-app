package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.model.packages.DebVersion;
import com.kubo.model.packages.Forecast;
import com.kubo.model.packages.Job;
import com.kubo.model.packages.Job.Kind;
import com.kubo.model.packages.Kernels;
import com.kubo.model.packages.Pack;
import com.kubo.model.packages.PackageBook;
import com.kubo.model.packages.PackageLook;
import com.kubo.model.packages.Room;
import com.kubo.model.packages.ServiceRisk;
import com.kubo.packages.PackageCommands;
import com.kubo.ui.Checks;
import com.kubo.ui.Checks.Check;
import com.kubo.ui.Figures;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.look.Worn;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Asks before apt changes something. Apt itself is asked first what it would do, and that is drawn: what comes and what leaves,
 * what stops, what is deleted. Then comes what is left to choose: whether its settings go too, and what is to start again once
 * it is done.
 */
final class ChangeCard extends KuboCard {

    interface Hands {

        /** Asks apt what it would do, and does nothing of it. */
        void forecast(Job job, Consumer<Forecast> then, Consumer<String> trouble);

        /** Reads what these keep on the server. Told null when that could not be read. */
        void look(List<String> names, Consumer<PackageLook> then);

        /**
         * Has it done.
         *
         * @param forecast what apt said it would do
         * @param stays    what no new version is installed of after it
         * @param again    the services to start again after it
         * @param server   starts the whole server again instead
         * @param trouble  told why it did not start; the card goes away when it did
         */
        void go(Job job, Forecast forecast, List<String> stays, List<String> again, boolean server, Consumer<String> trouble);
    }

    private static final double WIDE = 800;
    /** What stands for the server among the services. */
    private static final String SERVER = "@server";

    private final PackageBook book;
    private final Job job;
    private final Hands hands;
    private final ChangePicture picture = new ChangePicture();
    private final VBox restarts = new VBox();
    private final VBox keeps = new VBox();
    private final VBox guard = new VBox();
    private final Label command = mono("");
    private Checks<String> again;
    private Field typed;
    private Forecast forecast;
    private PackageLook look;
    /** Its settings go with it. */
    private boolean settings;
    /** What no new version is installed of once it is at the one it goes back to. */
    private List<String> stays = List.of();

    /** @param look what is known already of the package it is about, null for nothing */
    ChangeCard(PackageBook book, Job job, PackageLook look, Hands hands, Runnable close) {
        super(leaves(job) ? Glyph.Kind.TRASH : job.kind() == Kind.REPAIR ? Glyph.Kind.WRENCH : Glyph.Kind.PACKAGE, leaves(job) ? RED
                : CYAN, title(book, job), "", close);
        this.book = book;
        this.job = job;
        this.look = look;
        this.hands = hands;
        settings = job.kind() == Kind.PURGE;
        setMark(verb(book, job));
        setPrefWidth(WIDE);
        command.setWrapText(true);
        command.setMinHeight(USE_PREF_SIZE);
        Worn.style(command, "-fx-text-fill: #8a8ca0; -fx-font-size: 11.5px;");
        for (VBox part : List.of(keeps, restarts, guard)) {
            Parts.show(part, false);
            add(part);
        }
        add(command);
        secondary(t("cancel"), close);
        primary(verb(book, job), this::go);
        drawStays();
        ask();
    }

    private static boolean leaves(Job job) {
        return job.kind() == Kind.REMOVE || job.kind() == Kind.PURGE || job.kind() == Kind.SETTINGS || job.kind() == Kind.SPARE;
    }

    static String verb(PackageBook book, Job job) {
        return switch (job.kind()) {
            case INSTALL -> t("install");
            case REMOVE, PURGE, SPARE -> t("remove");
            case SETTINGS -> t("delete");
            case BACK -> back(book, job) ? t("put back") : t("install");
            case AGAIN -> t("reinstall");
            case REPAIR -> t("finish it");
            case READ -> t("ask the sources");
            default -> t("update");
        };
    }

    /** The versions it asks for are older than those that are there. */
    static boolean back(PackageBook book, Job job) {
        return job.names().stream().filter(name -> name.contains("=")).allMatch(name -> {
            Pack pack = book.pack(name.substring(0, name.indexOf('=')));
            return pack == null || DebVersion.compare(name.substring(name.indexOf('=') + 1), pack.version()) <= 0;
        });
    }

    static String title(PackageBook book, Job job) {
        return switch (job.kind()) {
            case UPGRADE, ALL -> PackageWords.packages(book.report().plan().offers().size() + (job.kind() == Kind.ALL ? book.report().plan()
                    .back().size() : 0));
            case SPARE -> t("needed by nothing");
            case REPAIR -> book.half().isEmpty() ? t("what stopped half way") : PackageWords.few(book.half().stream().map(Pack::name).toList(),
                    3);
            case SETTINGS -> job.names().size() == 1 ? t("the settings of {0}", job.names().get(0)) : t("settings of removed ones");
            default -> PackageWords.few(job.names().stream().map(name -> name.replace("=", " ")).toList(), 3);
        };
    }

    /** What is asked for, with what was chosen here. */
    private Job chosen() {
        return job.kind() != Kind.REMOVE && job.kind() != Kind.PURGE ? job : new Job(settings ? Kind.PURGE : Kind.REMOVE, job.names());
    }

    // What apt says

    private void ask() {
        command.setText(PackageCommands.said(chosen()));
        say(Tone.WORKING, t("asking apt what it would do"));
        hands.forecast(job, this::told, trouble -> {
            say(Tone.PROBLEM, Parts.lower(trouble));
            primaryButton().setDisable(true);
        });
    }

    private void told(Forecast answer) {
        forecast = answer;
        say(Tone.NOTE, "");
        if (answer.refused()) {
            clearBody();
            VBox why = block(RED);
            answer.problem().lines().limit(8).forEach(line -> why.getChildren().add(line(line)));
            add(why);
            add(command);
            primaryButton().setDisable(true);
            return;
        }
        if (answer.cost().fetch() > 0) {
            setSubtitle(t("{0} to fetch", Figures.bytes(answer.cost().fetch())));
        }
        if (job.kind() == Kind.REMOVE || job.kind() == Kind.PURGE || job.kind() == Kind.SETTINGS) {
            List<String> all = Stream.concat(job.names().stream(), answer.leaving().stream()).distinct().toList();
            hands.look(all, read -> {
                look = read;
                drawKept();
                draw();
            });
        }
        drawRestarts();
        draw();
    }

    private void draw() {
        boolean empty = forecast.nothing() && job.kind() != Kind.AGAIN && job.kind() != Kind.REPAIR;
        if (!forecast.nothing()) {
            picture.show(book, chosen(), forecast, look, settings);
            picture.setPrefHeight(picture.needed(WIDE - 50));
            if (pinnedPicture() == null) {
                pin(picture);
            }
        }
        command.setText(PackageCommands.said(chosen()));
        drawGuard();
        Room.Disk small = small();
        if (small != null) {
            say(Tone.PROBLEM, t("no room: it takes {0}, {1} free", Figures.bytes(takes()), Figures.bytes(small.free())));
        } else if (empty) {
            say(Tone.NOTE, t("nothing to do, it is so already"));
        }
        ready();
    }

    private long takes() {
        return forecast.cost().fetch() + Math.max(0, forecast.cost().disk());
    }

    /** The disk that has no room for it, null when there is room. */
    private Room.Disk small() {
        Room room = book.report().room();
        Room.Disk disk = room.of("/usr") != null ? room.of("/usr") : room.of("/");
        return disk != null && takes() > disk.free() ? disk : null;
    }

    private void ready() {
        boolean empty = forecast.nothing() && job.kind() != Kind.AGAIN && job.kind() != Kind.REPAIR;
        primaryButton().setDisable(empty || small() != null || typed != null && !typed.text().strip().equalsIgnoreCase(word()));
    }

    // What is left to choose

    /** A version somebody goes back to is replaced again by the next update, unless it is held. */
    private void drawStays() {
        List<String> free = job.kind() != Kind.BACK || !back(book, job) ? List.of() : job.names().stream().map(name -> name.replaceFirst(
                "=.*$", "")).filter(name -> book.pack(name) != null && !book.pack(name).held()).toList();
        if (free.isEmpty()) {
            return;
        }
        stays = free;
        Checks<String> stay = new Checks<>(List.of(new Check<>("stays", t("no update replaces it"), "", GREY)), List.of("stays"), () ->
                stays = stays.isEmpty() ? free : List.of());
        keeps.getChildren().setAll(stay);
        Parts.show(keeps, true);
    }

    /** Whether its settings, and what it wrote, stay for the day it comes back. */
    private void drawKept() {
        if (look == null || job.kind() == Kind.SETTINGS || look.settings().isEmpty() && look.kept().isEmpty()) {
            return;
        }
        Checks<String> settled = new Checks<>(List.of(new Check<>("settings", t("delete its settings too"), "", GREY)), settings
                ? List.of("settings") : List.of(), () -> {
                    settings = !settings;
                    draw();
                });
        keeps.getChildren().setAll(settled);
        Parts.show(keeps, true);
    }

    /** What is to start again once it is done: what is ordinary is taken, what others stand on is left. */
    private void drawRestarts() {
        List<Check<String>> all = new ArrayList<>();
        List<String> on = new ArrayList<>();
        for (String unit : ChangePicture.keep(book, job, forecast)) {
            ServiceRisk risk = ServiceRisk.of(unit);
            int port = book.port(unit);
            all.add(new Check<>(unit, PackageWords.service(unit), risk.asks() ? risk.badge() : port == 0 ? "" : String.valueOf(port), risk.asks()
                    ? AMBER : GREY));
            if (!risk.asks()) {
                on.add(unit);
            }
        }
        String kernel = Stream.concat(forecast.coming().stream(), forecast.newer().stream()).map(Kernels::release).filter(release -> release
                != null).findFirst().orElse(null);
        if (kernel != null || book.serverWaits() && !forecast.newer().isEmpty()) {
            all.add(new Check<>(SERVER, t("the server"), kernel == null ? t("asked for already") : t("new kernel {0}", kernel), AMBER));
        }
        if (all.isEmpty()) {
            return;
        }
        again = new Checks<>(all, on, () -> {
            // All of them start again with the server.
            boolean server = again.isOn(SERVER);
            all.stream().map(Check::value).filter(value -> !value.equals(SERVER)).forEach(value -> again.lock(value, server));
        });
        Label title = new Label(t("to restart afterwards"));
        title.getStyleClass().add("ksection-title");
        restarts.setSpacing(6);
        restarts.getChildren().setAll(title, again);
        Parts.show(restarts, true);
    }

    /** The word to type before what cannot be undone. */
    private String word() {
        return job.names().isEmpty() ? "yes" : job.names().get(0).replaceFirst("[=:].*$", "");
    }

    /** What closes the way in, breaks the system or takes data with it is asked for twice. */
    private void drawGuard() {
        List<String> why = new ArrayList<>();
        if (!forecast.closing().isEmpty()) {
            why.add(t("Kubo comes in through it: the next connection would be refused"));
        }
        List<String> breaking = forecast.breaking(book.report().machine().kernel());
        if (!breaking.isEmpty()) {
            why.add(t("this server does not run without {0}", PackageWords.few(breaking, 3)));
        }
        List<String> lost = look == null || !settings && job.kind() != Kind.SETTINGS ? List.of() : look.kept().stream().filter(one ->
                one.goes() && one.path().startsWith("/var/lib/")).map(PackageLook.Kept::path).toList();
        if (!lost.isEmpty()) {
            why.add(t("its data goes with it: {0}", String.join(", ", lost)));
        }
        if (why.isEmpty()) {
            typed = null;
            Parts.show(guard, false);
            return;
        }
        String before = typed == null ? "" : typed.text();
        VBox words = block(RED);
        why.forEach(one -> words.getChildren().add(line(one)));
        typed = typedGuard(word(), primaryButton());
        typed.input().textProperty().addListener((observable, was, now) -> ready());
        typed.input().setText(before);
        guard.setSpacing(12);
        guard.getChildren().setAll(words, typed);
        Parts.show(guard, true);
    }

    private void go() {
        say(Tone.WORKING, t("sending"));
        boolean server = again != null && again.isOn(SERVER);
        hands.go(chosen(), forecast, stays, again == null || server ? List.of() : again.on(), server, trouble -> {
            say(Tone.PROBLEM, Parts.lower(trouble));
            ready();
        });
    }

    // Previews

    void settingsForPreview() {
        settings = true;
        drawKept();
        draw();
    }

    Checks<String> againForPreview() {
        return again;
    }
}
