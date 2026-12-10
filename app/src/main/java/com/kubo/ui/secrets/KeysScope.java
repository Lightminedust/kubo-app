package com.kubo.ui.secrets;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.model.secrets.Secrets;
import com.kubo.secrets.SecretsService;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.ScreenFrame;
import com.kubo.ui.Stat;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Every key, token and certificate on the server, where it lives and what it opens: a map of who holds what, the
 * worst kept first, and for the one picked its place, its facts, what is wrong and what to do about it. Who commits
 * as whom, and with which signing key, sits under it.
 *
 * <p>Read as the account, the other homes are closed and said to need root, never said to be empty.
 */
public final class KeysScope extends ScreenFrame {

    public static final String ATTENTION = "KEYS";

    /** What the screen can open elsewhere. */
    public interface Hands {
        /** The file manager, at this path. */
        void reveal(String path, boolean folder);

        /** The file, to read it. */
        void read(String path);

        /** The GitHub screen, on the repository in this folder. */
        void repository(String path);
    }

    private enum Only { ALL, BAD, WARN, OK, GITHUB }

    private final SecretsService service;
    private final Hands hands;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-keys");
        thread.setDaemon(true);
        return thread;
    });

    private final Stat allStat = new Stat(t("secrets"), KuboCard.CYAN, () -> only(Only.ALL));
    private final Stat badStat = new Stat(t("at risk"), KuboCard.RED, () -> only(Only.BAD));
    private final Stat warnStat = new Stat(t("to look at"), KuboCard.AMBER, () -> only(Only.WARN));
    private final Stat okStat = new Stat(t("well kept"), KuboCard.GREEN, () -> only(Only.OK));
    private final Stat githubStat = new Stat("github", KuboCard.VIOLET, () -> only(Only.GITHUB));
    private final TextField search = new TextField();
    private final KeysBoard board;
    private final VBox emptyBox = new VBox(12);

    private Secrets read;
    private Only only = Only.ALL;
    private boolean reading;
    private boolean closed;

    public KeysScope(SecretsService service, String who, Hands hands) {
        super("keys");
        this.service = service;
        this.hands = hands;
        setWho(who);
        search.getStyleClass().add("kfind");
        search.setPromptText(t("a name, a path, a place"));
        search.setPrefColumnCount(20);
        search.setMinWidth(210);
        search.textProperty().addListener((observable, before, text) -> drawMap());
        addActions(search, action(t("re-read"), () -> read(false)));

        HBox stats = new HBox(10, allStat, badStat, warnStat, okStat, githubStat);

        board = new KeysBoard(new KeysBoard.Hands() {
            @Override
            public void reveal(String path, boolean folder) {
                hands.reveal(path, folder);
            }

            @Override
            public void read(String path) {
                hands.read(path);
            }

            @Override
            public void repository(String path) {
                hands.repository(path);
            }

            @Override
            public void restrict(String path) {
                KeysScope.this.restrict(path);
            }
        }, t("where they live"));
        VBox.setVgrow(board, Priority.ALWAYS);
        emptyBox.setMinHeight(Region.USE_PREF_SIZE);
        VBox page = new VBox(16, stats, emptyBox, board);
        page.getStyleClass().addAll("home-body", "tiles");
        setBody(page);
        draw();
    }

    // Reading

    public void start() {
        read(false);
    }

    /** Root came on or went off: what the account could not open is read again. */
    public void rootChanged() {
        read(true);
    }

    public void shutdown() {
        closed = true;
        dispose();
        worker.shutdownNow();
    }

    private void read(boolean quiet) {
        if (service == null || reading || closed) {
            return;
        }
        reading = true;
        if (!quiet) {
            begin(t("looking for keys"));
        }
        drawMap();
        worker.execute(() -> {
            Secrets answer = null;
            String trouble = null;
            try {
                answer = service.read();
            } catch (RuntimeException failed) {
                trouble = failed.getMessage() == null ? t("the server did not answer") : failed.getMessage();
            }
            Secrets found = answer;
            String said = trouble;
            Platform.runLater(() -> {
                reading = false;
                if (!quiet) {
                    end();
                }
                if (closed) {
                    return;
                }
                if (found == null) {
                    troubled(said);
                    notice(Parts.lower(said), true);
                    return;
                }
                read = found;
                draw();
            });
        });
    }

    private void restrict(String path) {
        begin(t("keeping it to its owner"));
        worker.execute(() -> {
            CommandEntry entry;
            try {
                entry = service.restrict(path);
            } catch (RuntimeException failed) {
                entry = null;
            }
            CommandEntry done = entry;
            Platform.runLater(() -> {
                end();
                boolean ok = done != null && done.success();
                notice(ok ? t("only its owner can read it now") : done == null ? t("the server did not answer")
                        : done.error().isBlank() ? t("it said no (exit {0})", done.exitCode())
                        : Parts.lower(done.error().strip().lines().findFirst().orElse("")), !ok);
                read(true);
            });
        });
    }

    // Drawing

    private void only(Only which) {
        only = which;
        drawStats();
        drawMap();
    }

    private void draw() {
        drawStats();
        drawEmpty();
        drawMap();
        if (read != null) {
            setFacts(read.me().equals("root") ? com.kubo.i18n.Words.context("state", "read as root")
                    : t("read as {0}", read.me()));
            setTally(read.secrets().size() == 1 ? t("1 secret") : t("{0} secrets", read.secrets().size()));
        }
    }

    private void drawStats() {
        if (read == null) {
            for (Stat stat : new Stat[]{allStat, badStat, warnStat, okStat, githubStat}) {
                stat.set("—", true);
            }
            return;
        }
        allStat.set(read.secrets().size());
        badStat.set(read.of(Secrets.Tone.BAD).size());
        warnStat.set(read.of(Secrets.Tone.WARN).size());
        okStat.set(read.of(Secrets.Tone.OK).size());
        githubStat.set(read.github().size());
        allStat.setLit(only == Only.ALL);
        badStat.setLit(only == Only.BAD);
        warnStat.setLit(only == Only.WARN);
        okStat.setLit(only == Only.OK);
        githubStat.setLit(only == Only.GITHUB);
    }

    private void drawEmpty() {
        emptyBox.getChildren().clear();
        if (read == null || read.closed().isEmpty()) {
            Parts.show(emptyBox, false);
            return;
        }
        // What could not be opened is unknown, not empty.
        List<String> shown = read.closed().size() > 4 ? read.closed().subList(0, 4) : read.closed();
        String more = read.closed().size() > 4 ? "  +" + (read.closed().size() - 4) : "";
        Label words = KuboCard.line(String.join("  ·  ", shown) + more);
        HBox row = new HBox(12, Glyph.of(Glyph.Kind.LOCK, 13, KuboCard.terminal(KuboCard.AMBER)),
                KuboCard.pill(t("needs root"), KuboCard.AMBER), words);
        row.setAlignment(Pos.CENTER_LEFT);
        if (service == null || !service.elevated()) {
            row.getChildren().add(askRoot());
        }
        HBox.setHgrow(words, Priority.ALWAYS);
        emptyBox.getChildren().add(row);
        Parts.show(emptyBox, true);
    }

    private List<Secrets.Secret> shown() {
        if (read == null) {
            return List.of();
        }
        String query = search.getText() == null ? "" : search.getText().strip().toLowerCase(Locale.ROOT);
        return read.secrets().stream().filter(secret -> switch (only) {
            case ALL -> true;
            case BAD -> secret.tone() == Secrets.Tone.BAD;
            case WARN -> secret.tone() == Secrets.Tone.WARN;
            case OK -> secret.tone() == Secrets.Tone.OK;
            case GITHUB -> secret.github();
        }).filter(secret -> query.isEmpty() || (secret.name() + " " + secret.path() + " " + secret.opens() + " "
                + secret.owner()).toLowerCase(Locale.ROOT).contains(query)).toList();
    }

    private void drawMap() {
        board.show(read, shown(), reading, read != null && read.secrets().isEmpty() ? t("no key or token found")
                : t("nothing matches"));
    }

    // Previews

    /** Only for the previews: what a scan found, with one secret picked. */
    public void showForPreview(Secrets found, String pickedName) {
        read = found;
        draw();
        board.pick(pickedName);
    }
}
