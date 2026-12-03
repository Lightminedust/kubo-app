package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.apps.AppCommands;
import com.kubo.model.files.PathKind;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Starting a new application under PM2. On top what it will run, drawn as the choices make it: the port, the processes
 * on the cores, the memory each may take, whether it comes back after a reboot. Under it what a person decides; the
 * command that will be sent is behind one word, exactly as it goes to the server.
 */
final class NewAppCard extends KuboCard {

    /** Opens a picker on the server and hands back what was chosen. */
    interface Picker {
        void pick(PathKind kind, String start, Consumer<String> chosen);
    }

    private static final int[] LIMITS = {0, 256, 512, 1024, 2048};

    private final Field path = Field.text(t("script"), "/srv/api/server.js", "");
    private final Field name = Field.text(t("name"), "api", "");
    private final Field port = Field.text(t("port"), "3000", "");
    private final Label command = new Label();
    private final Choice<Boolean> kinds;
    private final Choice<Integer> counts;
    private final VBox countSection;
    private final String home;
    private final WorkersFlow flow;
    private boolean npm;
    private int workers = 1;
    private int limit;
    private boolean save = true;
    private String guessed = "";

    /**
     * @param cores  the machine's cores, to offer as many workers as it has and no more
     * @param home   the account's home, where browsing starts when nothing is typed yet
     * @param picker opens the server's folders, or null when there is no server to walk
     */
    NewAppCard(int cores, String home, Picker picker, Runnable onClose, Consumer<AppCommands.NewApp> onStart) {
        super(Glyph.Kind.PULSE, CYAN, t("new app"), "", onClose);
        setMark("pm2");
        this.home = home == null ? "" : home;
        this.flow = new WorkersFlow(cores);
        setPrefWidth(740);
        pin(flow);

        kinds = new Choice<>(List.of(new Option<>(false, Glyph.Kind.FILE, t("a script"), null, CYAN),
                new Option<>(true, Glyph.Kind.PACKAGE, "npm start", null, CYAN)), false, value -> {
                    npm = value;
                    if (npm) {
                        pickCount(1);
                    }
                    update();
                });
        Button browse = smallQuiet(t("browse"), () -> picker.pick(npm ? PathKind.FOLDER : PathKind.SCRIPT,
                startFolder(), chosen -> path.input().setText(chosen)));
        browse.setDisable(picker == null);
        browse.setMinHeight(35);
        HBox.setHgrow(path, Priority.ALWAYS);
        HBox pathRow = new HBox(8, path, browse);
        pathRow.setAlignment(Pos.BOTTOM_LEFT);
        path.input().textProperty().addListener((observable, before, now) -> {
            if (name.text().isBlank() || name.text().equals(guessed)) {
                guessed = guessName(now);
                name.input().setText(guessed);
            }
            update();
        });
        name.input().textProperty().addListener((observable, before, now) -> update());
        port.input().textProperty().addListener((observable, before, now) -> update());
        section(t("what it runs"), new VBox(10, kinds, pathRow, pair(name, port)));

        List<Option<Integer>> options = new ArrayList<>();
        int most = Math.max(1, cores);
        for (int count : new int[]{1, 2, 4, 8, 16}) {
            if (count == 1 || count <= most) {
                options.add(new Option<>(count, Glyph.Kind.PULSE, String.valueOf(count), null, CYAN));
            }
        }
        if (most > 1) {
            options.add(new Option<>(0, Glyph.Kind.ARROWS, t("one per core"), null, CYAN));
        }
        counts = new Choice<>(options, 1, value -> {
            workers = value;
            update();
        });
        countSection = section(t("processes"), counts);

        List<Option<Integer>> limits = new ArrayList<>();
        for (int megabytes : LIMITS) {
            limits.add(new Option<>(megabytes, megabytes == 0 ? Glyph.Kind.ARROWS : Glyph.Kind.SERVER,
                    megabytes == 0 ? t("no limit") : AppsBoard.bytes((long) megabytes << 20).replace(".0 ", " ")
                            .replace(",0 ", " "), null, megabytes == 0 ? GREEN : AMBER));
        }
        section(t("memory of each"), new Choice<>(limits, 0, value -> {
            limit = value;
            update();
        }));
        section(t("after a reboot"), new Choice<>(List.of(
                new Option<>(true, Glyph.Kind.POWER, com.kubo.i18n.Words.context("boot", "comes back"), null, GREEN),
                new Option<>(false, Glyph.Kind.CROSS, t("stays down"), null, GREY)), true, value -> {
                    save = value;
                    update();
                }));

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
        primary(t("start"), () -> {
            AppCommands.NewApp app = draft();
            if (AppCommands.problem(app) == null) {
                onStart.accept(app);
            }
        });
        update();
    }

    private static HBox pair(Node left, Node right) {
        HBox row = new HBox(12, left, right);
        HBox.setHgrow(left, Priority.ALWAYS);
        HBox.setHgrow(right, Priority.ALWAYS);
        ((Region) left).setPrefWidth(340);
        ((Region) right).setPrefWidth(340);
        return row;
    }

    private void pickCount(int count) {
        workers = count;
        counts.pick(count, false);
    }

    /** Only for the previews: the form as somebody filled it. */
    void fillForPreview(String script, String port, int count) {
        path.input().setText(script);
        this.port.input().setText(port);
        pickCount(count);
        limit = 512;
        update();
        flow.freeze(1.4);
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
        return home.startsWith("/") ? home : null;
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
        return new AppCommands.NewApp(path.text().strip(), npm, name.text().strip(), workers, givenPort, save, limit);
    }

    private void update() {
        path.input().setPromptText(npm ? "/srv/site" : "/srv/api/server.js");
        // Several processes share a port in cluster mode, which runs a Node script and nothing else.
        boolean node = !npm && path.text().strip().matches(".*\\.(js|cjs|mjs)$");
        if (!node && workers != 1) {
            pickCount(1);
        }
        Parts.show(countSection, node);
        AppCommands.NewApp app = draft();
        flow.show(app.name(), workers, Math.max(0, app.port()), limit, save);
        boolean empty = path.text().isBlank();
        String trouble = empty ? null : AppCommands.problem(app);
        boolean ready = !empty && trouble == null;
        command.setText(ready ? "$ " + AppCommands.pm2Start(app) : "$ pm2 start …");
        if (primaryButton() != null) {
            primaryButton().setDisable(!ready);
        }
        say(Tone.NOTE, trouble == null ? "" : t("missing: {0}", trouble));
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
