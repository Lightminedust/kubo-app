package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.apps.AppCommands;
import com.kubo.i18n.Words;
import com.kubo.model.apps.AfterRestart.Fate;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.apps.Launch;
import com.kubo.model.apps.Launch.Sight;
import com.kubo.model.files.PathKind;
import com.kubo.ui.Figures;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Parts;
import javafx.animation.PauseTransition;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntFunction;

/**
 * Starting a new application under PM2. On top what it will run, drawn as the choices make it: the port, the processes
 * on the cores, which are chosen there from the start, the memory they may take, whether it comes back after a reboot.
 * Under it what else a person decides; the command that will be sent is behind one word, exactly as it goes to the
 * server. What is typed is looked for on the server meanwhile, which says whether it is there, and whether several
 * processes of it can share a port.
 */
final class NewAppCard extends KuboCard {

    /** Opens a picker on the server and hands back what was chosen. */
    interface Picker {
        void pick(PathKind kind, String start, Consumer<String> chosen);
    }

    /** Looks on the server at what would run, and hands back what it says. */
    interface Look {
        void look(String path, boolean npm, Consumer<Launch> found);
    }

    private static final int[] LIMITS = {0, 256, 512, 1024, 2048};

    private final Field path = Field.text(t("script"), "/srv/api/server.js", "");
    private final Field name = Field.text(t("name"), "api", "");
    private final Field port = Field.text(t("port"), "3000", "");
    private final Label command = new Label();
    private final AppsReport report;
    private final IntFunction<String> holder;
    private final Look look;
    private final BiConsumer<AppCommands.NewApp, Consumer<String>> onStart;
    private final CoresMap map;
    private final Choice<Boolean> kinds;
    private final Choice<Integer> memory;
    private final List<Node> fields = new ArrayList<>();
    private final PauseTransition typed = new PauseTransition(Duration.millis(350));
    /** What the server said of what is typed, null until it has. */
    private Launch launch;
    /** Only the answer about what is typed now counts. */
    private int asked;
    private boolean busy;
    private boolean npm;
    /** As many as were asked for, whatever is typed after: it may be one process only until the script is whole. */
    private int workers = 1;
    private int limit;
    private boolean save = true;
    private String guessed = "";

    /**
     * @param report the server as it was read: its cores, its memory, and where browsing starts when nothing is typed
     * @param holder  who is on a port already: null when nobody is, empty when it has no name
     * @param picker  opens the server's folders, or null when there is no server to walk
     * @param look    looks at what would run, or null when there is no server to ask
     * @param onStart given the application, and what to call with null once it is started or with what went wrong
     */
    NewAppCard(AppsReport report, IntFunction<String> holder, Picker picker, Look look, Runnable onClose,
               BiConsumer<AppCommands.NewApp, Consumer<String>> onStart) {
        super(Glyph.Kind.PULSE, CYAN, t("new app"), "", onClose);
        setMark("pm2");
        this.report = report;
        this.holder = holder;
        this.look = look;
        this.onStart = onStart;
        this.map = new CoresMap(report);
        setPrefWidth(740);
        pin(map);

        kinds = new Choice<>(List.of(new Option<>(false, Glyph.Kind.FILE, t("a script"), null, CYAN),
                new Option<>(true, Glyph.Kind.PACKAGE, "npm start", null, CYAN)), false, value -> {
                    npm = value;
                    retyped();
                });
        Button browse = smallQuiet(t("browse"), () -> picker.pick(npm ? PathKind.FOLDER : PathKind.SCRIPT,
                startFolder(), chosen -> path.input().setText(chosen)));
        browse.setDisable(picker == null);
        browse.setMinHeight(35);
        HBox pathRow = path.beside(browse);
        path.input().textProperty().addListener((observable, before, now) -> {
            if (name.text().isBlank() || name.text().equals(guessed)) {
                guessed = guessName(now);
                name.input().setText(guessed);
            }
            retyped();
        });
        name.input().textProperty().addListener((observable, before, now) -> update());
        port.input().textProperty().addListener((observable, before, now) -> update());
        section(t("what it runs"), new VBox(10, kinds, pathRow, pair(name, port)));

        List<Option<Integer>> limits = new ArrayList<>();
        for (int megabytes : LIMITS) {
            limits.add(new Option<>(megabytes, megabytes == 0 ? Glyph.Kind.ARROWS : Glyph.Kind.SERVER,
                    megabytes == 0 ? t("no limit") : Figures.bytes((long) megabytes << 20).replace(".0 ", " ")
                            .replace(",0 ", " "), null, megabytes == 0 ? GREEN : AMBER));
        }
        memory = new Choice<>(limits, 0, value -> {
            limit = value;
            update();
        });
        section(t("memory of each"), memory);
        Choice<Boolean> reboot = new Choice<>(List.of(
                new Option<>(true, Glyph.Kind.POWER, Words.context("boot", "comes back"), null, GREEN),
                new Option<>(false, Glyph.Kind.CROSS, t("stays down"), null, GREY)), true, value -> {
                    save = value;
                    update();
                });
        section(t("after a reboot"), reboot);
        fields.addAll(List.of(map, kinds, pathRow, name, port, memory, reboot));

        command.getStyleClass().add("journal-command");
        command.setWrapText(true);
        command.setMinHeight(Region.USE_PREF_SIZE);
        command.setMnemonicParsing(false);
        Parts.show(command, false);
        Button show = AppsScope.action(t("show the command"), null);
        show.setOnAction(event -> {
            boolean shown = !command.isVisible();
            Parts.show(command, shown);
            show.setText(shown ? t("hide the command") : t("show the command"));
        });
        add(new VBox(10, show, command));

        secondary(t("cancel"), onClose);
        primary(t("start"), this::start);
        update();
    }

    /** Something else would run: it is looked for once the typing stops. */
    private void retyped() {
        launch = null;
        int mine = ++asked;
        typed.stop();
        String where = path.text().strip();
        boolean folder = npm;
        if (look != null && AppCommands.validPath(where)) {
            typed.setOnFinished(event -> look.look(where, folder, found -> {
                if (mine == asked && !busy) {
                    launch = found;
                    update();
                }
            }));
            typed.playFromStart();
        }
        update();
    }

    /** Looks once more before it starts: it may have come, or gone, since it was typed. */
    private void start() {
        if (busy || AppCommands.problem(draft()) != null) {
            return;
        }
        typed.stop();
        if (look == null) {
            send();
            return;
        }
        waiting(true);
        say(Tone.WORKING, t("checking"));
        look.look(path.text().strip(), npm, found -> {
            launch = found;
            update();
            if (!missing(found).isEmpty()) {
                waiting(false);
                say(Tone.PROBLEM, missing(found));
            } else {
                send();
            }
        });
    }

    private void send() {
        AppCommands.NewApp app = draft();
        waiting(true);
        say(Tone.WORKING, t("starting {0}", app.name()));
        onStart.accept(app, trouble -> {
            waiting(false);
            if (trouble != null) {
                say(Tone.PROBLEM, trouble);
            }
        });
    }

    private void waiting(boolean on) {
        busy = on;
        fields.forEach(field -> field.setDisable(on));
    }

    private static HBox pair(Node left, Node right) {
        HBox row = new HBox(12, left, right);
        HBox.setHgrow(left, Priority.ALWAYS);
        HBox.setHgrow(right, Priority.ALWAYS);
        ((Region) left).setPrefWidth(340);
        ((Region) right).setPrefWidth(340);
        return row;
    }

    /** Only for the previews: the form as somebody filled it, and what the server said of it. */
    void fillForPreview(boolean npm, String where, String port, int count, Launch found) {
        kinds.pick(npm, true);
        path.input().setText(where);
        this.port.input().setText(port);
        workers = count;
        launch = found;
        memory.pick(512, true);
    }

    /** Where browsing opens: beside what is typed already, or at home. */
    private String startFolder() {
        String typed = path.text().strip();
        if (typed.startsWith("/") && typed.length() > 1) {
            if (npm) {
                return typed;
            }
            int slash = typed.lastIndexOf('/');
            return slash <= 0 ? "/" : typed.substring(0, slash);
        }
        return report.host().home().startsWith("/") ? report.host().home() : null;
    }

    private AppCommands.NewApp draft() {
        int givenPort = 0;
        String typed = port.text().strip();
        if (!typed.isEmpty()) {
            try {
                givenPort = Integer.parseInt(typed);
            } catch (NumberFormatException e) {
                givenPort = -1;
            }
        }
        String where = path.text().strip();
        boolean shares = launch != null && launch.shares();
        // What npm start runs is started without npm when it has several processes, which npm would keep PM2 from.
        boolean itself = npm && shares && workers > 1;
        int many = npm && !itself || !only(npm, where, givenPort, launch).isEmpty() ? 1 : workers;
        return new AppCommands.NewApp(itself ? launch.script() : where, npm && !itself, name.text().strip(), many, givenPort,
                save, limit, launch == null || npm && !itself ? "" : launch.folder(), itself ? launch.env() : List.of());
    }

    /** Why it can only be one process, empty when their number can be chosen or nothing says yet that it cannot. */
    static String only(boolean npm, String where, int port, Launch launch) {
        if (where.isEmpty() || launch != null && !missing(launch).isEmpty()) {
            return "";
        }
        if (npm) {
            return launch == null || launch.shares() ? "" : AppCommands.npmAlone();
        }
        boolean shares = launch != null && launch.sight() == Sight.THERE ? launch.shares() : AppCommands.sharesPort(where);
        return shares ? "" : AppCommands.alone(Math.max(0, port));
    }

    /** What keeps it from running, empty when nothing does as far as the account can see. */
    private static String missing(Launch launch) {
        return switch (launch.sight()) {
            case ABSENT -> t("not found on the server");
            case FOLDER -> t("a folder, not a script");
            case NO_PACKAGE -> t("no package.json in it");
            case NO_START -> t("no start in its package.json");
            case THERE, CLOSED, UNKNOWN -> "";
        };
    }

    private void update() {
        path.rename(npm ? t("folder") : t("script"));
        path.input().setPromptText(npm ? "/srv/site" : "/srv/api/server.js");
        AppCommands.NewApp app = draft();
        String who = app.port() <= 0 ? null : holder.apply(app.port());
        port.say(who == null ? "" : who.isEmpty() ? t("already in use") : t("{0} is on it already", who), false);
        name.say(report.apps().stream().anyMatch(one -> one.name().equals(app.name())) ? t("already in use") : "", false);
        boolean runs = launch != null && launch.sight() == Sight.THERE && !launch.line().isEmpty();
        path.say(launch == null ? "" : runs ? t("runs {0}", launch.line()) : launch.sight() == Sight.CLOSED
                ? t("closed to this account") : missing(launch), runs);
        String only = only(npm, path.text().strip(), app.port(), launch);
        map.show(new CoresMap.Crew(app.name(), List.of(), only.isEmpty() ? workers : 1, Math.max(0, app.port()), who == null
                ? MapSigns.GREEN : MapSigns.AMBER, (long) limit << 20, true), after(), only, count -> {
                    workers = count;
                    update();
                });
        boolean empty = path.text().isBlank();
        String trouble = empty ? null : AppCommands.problem(app);
        boolean ready = !empty && trouble == null;
        command.setText(ready ? "$ " + AppCommands.pm2Start(app) : "$ pm2 start …");
        if (busy) {
            return;
        }
        say(Tone.NOTE, trouble == null ? "" : t("missing: {0}", trouble));
        if (primaryButton() != null) {
            primaryButton().setDisable(!ready);
        }
    }

    /** What becomes of it when the server restarts: saving it is not enough when PM2 does not start with the server. */
    private CoresMap.After after() {
        if (!save) {
            return new CoresMap.After(Fate.GONE, t("does not come back"), "", MapSigns.MUTED);
        }
        if (report.stopsAtBoot()) {
            return new CoresMap.After(Fate.GONE, t("does not come back"), t("pm2 not at boot"), MapSigns.AMBER);
        }
        // Its list is written down whole: what it has besides and PM2 does not goes.
        String lost = report.dropped().isEmpty() ? "" : t("{0} leaves the saved list", AppsScope.few(report.dropped()));
        return report.startsAtBoot() ? new CoresMap.After(Fate.RUNS, Words.context("app", "comes back"), lost, MapSigns.GREEN)
                : new CoresMap.After(Fate.UNKNOWN, t("not known"), lost, MapSigns.MUTED);
    }

    /** The name of the script without its extension, or of the folder: what most people call it anyway. */
    private static String guessName(String typed) {
        String text = typed == null ? "" : typed.strip();
        while (text.endsWith("/")) {
            text = text.substring(0, text.length() - 1);
        }
        String last = text.substring(text.lastIndexOf('/') + 1);
        if (last.matches("(server|index|main|app)\\.(js|cjs|mjs|ts|py)")) {
            String folder = text.substring(0, Math.max(0, text.lastIndexOf('/')));
            if (folder.endsWith("/dist") || folder.endsWith("/build") || folder.endsWith("/src")) {
                folder = folder.substring(0, folder.lastIndexOf('/'));
            }
            last = folder.substring(folder.lastIndexOf('/') + 1);
        }
        int dot = last.lastIndexOf('.');
        String name = (dot > 0 ? last.substring(0, dot) : last).replaceAll("[^A-Za-z0-9_.@-]", "-");
        return name.length() > 64 ? name.substring(0, 64) : name;
    }
}
