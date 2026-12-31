package com.kubo.ui.connection;

import com.kubo.connection.SavedSession;
import com.kubo.connection.ssh.KeyFiles;
import com.kubo.connection.ssh.SshConnectionException;
import com.kubo.keys.KeyAgent;
import com.kubo.keys.KeyAgents;
import com.kubo.keys.KeyReader;
import com.kubo.ui.Sheet;
import com.kubo.ui.Spinner;
import com.kubo.ui.Tips;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.util.Duration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.security.KeyPair;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

import static com.kubo.i18n.Words.t;

/** The keys the agents of this computer hold: one of them signs in, or they are all tried. */
public final class AgentKeys extends VBox {

    /** The time Pageant takes to be there, once it is started. */
    private static final Duration STARTS = Duration.millis(1200);
    private static final java.time.Duration HANDS = java.time.Duration.ofSeconds(20);

    private final Consumer<Consumer<KeyAgents.Look>> asks;
    private final Runnable onEdit;
    /** Its fingerprint and what it is called, as a session keeps it; empty for any of them. */
    private String wanted = "";
    private KeyAgents.Look look;
    private boolean asking;
    /** A key that goes in an agent: its file while its passphrase is asked for, and what went wrong. */
    private Path locked;
    private String wrong = "";
    private boolean working;

    /**
     * @param asks   looks for the agents away from the thread that draws, and tells on it
     * @param onEdit told when another key is chosen
     */
    public AgentKeys(Consumer<Consumer<KeyAgents.Look>> asks, Runnable onEdit) {
        super(6);
        this.asks = asks;
        this.onEdit = onEdit;
    }

    /** The key that signs in, as a session keeps it, or empty for any of them. */
    public String wanted() {
        return wanted;
    }

    public void want(String key) {
        wanted = key == null ? "" : key;
        paint();
    }

    /** Looks for them, unless that was done already. */
    public void need() {
        if (look == null) {
            ask();
        }
    }

    /** They come and go: asked again. */
    public void ask() {
        if (asking) {
            return;
        }
        asking = true;
        paint();
        asks.accept(found -> {
            asking = false;
            look = found;
            paint();
        });
    }

    private void paint() {
        getChildren().clear();
        if (look == null) {
            Spinner spinner = new Spinner();
            HBox line = new HBox(8, spinner, Sheet.quiet(t("asking the key agents")));
            line.setAlignment(Pos.CENTER_LEFT);
            line.setPadding(new Insets(5, 0, 3, 0));
            getChildren().add(line);
            return;
        }
        if (look.agents().isEmpty()) {
            absent();
            return;
        }
        List<KeyAgent.Held> keys = choices(look.keys());
        if (keys.isEmpty()) {
            KeyAgent to = look.agents().stream().filter(one -> one.name().equals("Pageant") || one.takesKeys()).findFirst().orElse(null);
            nothing(t("{0} holds no key", (to == null ? look.agents().get(0) : to).name()),
                    to == null ? List.of() : List.of(Sheet.link(t("open a key in it"), () -> open(to))));
            if (locked != null) {
                getChildren().add(passphrase(to));
            }
            if (!wrong.isEmpty()) {
                getChildren().add(Sheet.tone(Sheet.quiet(wrong), "bad"));
            }
        } else {
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            HBox head = new HBox(12, Sheet.quiet(String.join(", ", look.agents().stream().map(KeyAgent::name).distinct().toList())), gap, again());
            head.setAlignment(Pos.CENTER_LEFT);
            getChildren().add(head);
        }
        String fingerprint = wanted.split(" ", 2)[0];
        boolean there = look.key(fingerprint) != null;
        VBox lines = new VBox();
        if (!fingerprint.isEmpty() && !there) {
            lines.getChildren().add(line(name(wanted), t("not in it any more"), true, true, wanted));
        }
        if (keys.size() > 1) {
            lines.getChildren().add(line(t("any of them"), "", fingerprint.isEmpty(), false, ""));
        }
        for (KeyAgent.Held one : keys) {
            boolean on = one.fingerprint().equals(fingerprint) || keys.size() == 1 && fingerprint.isEmpty();
            lines.getChildren().add(line(one.title(), one.shortType(), on, false, SavedSession.agentKey(one)));
            if (on) {
                Label print = Sheet.quiet(KeyAgent.shortOf(one.fingerprint()));
                Tips.later(print, one.fingerprint());
                print.setPadding(new Insets(0, 0, 4, 26));
                lines.getChildren().add(print);
            }
        }
        getChildren().add(lines);
    }

    /** One line a key: its certificate goes with it, both are offered to the server. */
    private static List<KeyAgent.Held> choices(List<KeyAgent.Held> all) {
        Map<String, KeyAgent.Held> keys = new LinkedHashMap<>();
        all.forEach(one -> keys.merge(one.fingerprint(), one, (first, next) -> first.certificate() ? first : next));
        return List.copyOf(keys.values());
    }

    /** Nobody answers: what is known of that, and what starts one. */
    private void absent() {
        KeyAgents.Pageant pageant = look.pageant();
        String words = !look.silent().isEmpty() ? t("{0} does not answer", look.silent().get(0))
                : pageant != null && pageant.old() ? t("this Pageant is too old: 0.75 at least") : t("no key agent answers");
        List<Button> starts = new ArrayList<>();
        if (pageant != null && !pageant.old() && look.silent().isEmpty()) {
            Button start = Sheet.link(t("start Pageant"), () -> { });
            start.setOnAction(event -> run(start, pageant.program().toString()));
            starts.add(start);
        }
        if (look.windowsOff()) {
            Button start = Sheet.link(t("start the agent of Windows"), this::startWindows);
            Tips.later(start, t("Windows asks for an administrator, then starts it with the computer from now on"));
            starts.add(start);
        }
        nothing(words, starts);
        if (!wrong.isEmpty()) {
            getChildren().add(Sheet.tone(Sheet.quiet(wrong), "bad"));
        }
    }

    /** No key to choose: why, and what can be done about it. */
    private void nothing(String words, List<Button> cures) {
        FlowPane ways = new FlowPane(16, 6);
        ways.setPrefWrapLength(200);
        ways.setAlignment(Pos.CENTER_LEFT);
        ways.getChildren().addAll(cures);
        ways.getChildren().add(again());
        if (working) {
            ways.getChildren().setAll(new Spinner());
        }
        getChildren().addAll(Sheet.tone(Sheet.quiet(words), "warn"), ways);
    }

    private Button again() {
        Button again = Sheet.link(asking ? t("asked") : t("look again"), this::ask);
        again.setDisable(asking);
        return again;
    }

    /** What a key is called, in what a session keeps of it. */
    private static String name(String its) {
        String[] parts = its.split(" ", 2);
        return parts.length > 1 ? parts[1] : KeyAgent.shortOf(parts[0]);
    }

    private HBox line(String name, String said, boolean on, boolean missing, String value) {
        Region box = new Region();
        box.getStyleClass().add("sheet-box");
        if (on) {
            box.getStyleClass().add("sheet-box-on");
        }
        for (Runnable size : List.<Runnable>of(() -> box.setMinSize(14, 14), () -> box.setPrefSize(14, 14), () -> box.setMaxSize(14, 14))) {
            size.run();
        }
        Label its = Sheet.words(name);
        HBox.setHgrow(its, Priority.ALWAYS);
        its.setMaxWidth(Double.MAX_VALUE);
        Label more = Sheet.tone(Sheet.quiet(said), missing ? "bad" : "");
        more.setWrapText(false);
        more.setMinWidth(Region.USE_PREF_SIZE);
        HBox line = new HBox(12, box, its, more);
        line.setAlignment(Pos.CENTER_LEFT);
        line.setPadding(new Insets(5, 0, 5, 0));
        line.getStyleClass().addAll("sheet-check", "sheet-pick");
        line.setFocusTraversable(true);
        Runnable choose = () -> {
            want(value);
            onEdit.run();
        };
        line.setOnMouseClicked(event -> choose.run());
        line.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.SPACE) {
                choose.run();
                event.consume();
            }
        });
        return line;
    }

    // Pageant

    /** Pageant asks for the passphrase itself; to the others the key is handed open, as ssh-add does. */
    private void open(KeyAgent agent) {
        boolean pageant = agent.name().equals("Pageant");
        Path program = pageant ? KeyAgents.running() : null;
        FileChooser chooser = new FileChooser();
        if (pageant) {
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PuTTY", "*.ppk"));
        }
        File ssh = Path.of(System.getProperty("user.home"), ".ssh").toFile();
        if (ssh.isDirectory()) {
            chooser.setInitialDirectory(ssh);
        }
        File picked = pageant && program == null ? null : chooser.showOpenDialog(getScene().getWindow());
        if (picked != null && pageant) {
            run(null, program.toString(), picked.getAbsolutePath());
        } else if (picked != null) {
            hand(agent, picked.toPath());
        }
    }

    /** A key file for this agent: its passphrase is asked for when it has one. */
    void hand(KeyAgent agent, Path file) {
        wrong = "";
        locked = KeyReader.protectionOf(file).equals("passphrase") ? file : null;
        if (locked == null) {
            give(agent, file, new char[0]);
        } else {
            paint();
        }
    }

    private Region passphrase(KeyAgent agent) {
        PasswordField secret = new PasswordField();
        secret.setPromptText(t("passphrase"));
        secret.getStyleClass().add("kfield");
        secret.setDisable(working);
        HBox.setHgrow(secret, Priority.ALWAYS);
        Runnable give = () -> give(agent, locked, secret.getText().toCharArray());
        secret.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                // The button of the form is not meant.
                event.consume();
                give.run();
            }
        });
        Button add = Sheet.link(t("add"), give);
        add.setDisable(working);
        HBox line = new HBox(12, secret, add);
        line.setAlignment(Pos.CENTER_LEFT);
        Platform.runLater(secret::requestFocus);
        return new VBox(4, Sheet.quiet(locked.getFileName().toString()), line);
    }

    private void give(KeyAgent agent, Path file, char[] secret) {
        if (working) {
            return;
        }
        work(() -> {
            KeyPair key;
            try {
                key = KeyFiles.read(file, secret);
            } finally {
                Arrays.fill(secret, '\0');
            }
            String name;
            try {
                name = KeyReader.read(file).name();
            } catch (IOException unnamed) {
                name = file.getFileName().toString();
            }
            agent.add(key, name, HANDS);
            return null;
        });
    }

    private void startWindows() {
        work(() -> {
            KeyAgents.startWindows();
            return null;
        });
    }

    /** Away from the thread that draws; what the agents hold is asked again after it. */
    private void work(Callable<Void> does) {
        working = true;
        wrong = "";
        paint();
        Thread works = new Thread(() -> {
            String said = "";
            try {
                does.call();
            } catch (SshConnectionException unread) {
                said = t("wrong passphrase, or not a private key");
            } catch (Exception failed) {
                said = String.valueOf(failed.getMessage());
            }
            String its = said;
            Platform.runLater(() -> {
                working = false;
                wrong = its;
                if (its.isEmpty()) {
                    locked = null;
                }
                paint();
                if (its.isEmpty()) {
                    ask();
                }
            });
        }, "kubo-key-agent-work");
        works.setDaemon(true);
        works.start();
    }

    private void run(Button from, String... command) {
        if (from != null) {
            from.setDisable(true);
        }
        List<String> all = new ArrayList<>(List.of(command));
        try {
            new ProcessBuilder(all).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException e) {
            getChildren().add(Sheet.tone(Sheet.quiet(t("not opened: {0}", e.getMessage())), "bad"));
            return;
        }
        PauseTransition pause = new PauseTransition(STARTS);
        pause.setOnFinished(event -> ask());
        pause.play();
    }
}
