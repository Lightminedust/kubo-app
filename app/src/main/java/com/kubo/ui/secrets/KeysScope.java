package com.kubo.ui.secrets;

import static com.kubo.i18n.Words.t;

import com.kubo.model.secrets.Secrets;
import com.kubo.secrets.SecretsService;
import com.kubo.ui.Parts;
import com.kubo.ui.ScreenFrame;
import javafx.application.Platform;
import javafx.scene.control.TextField;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Every key, token and certificate on the server, each on its wire: who holds it, who may read it, what protects it and what it
 * opens; and beside them what to put right, with its cure.
 *
 * <p>Read as the account, the other homes are closed and said to need root, never said to be empty.
 */
public final class KeysScope extends ScreenFrame {

    public static final String ATTENTION = "KEYS";

    private final SecretsService service;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-keys");
        thread.setDaemon(true);
        return thread;
    });
    private final TextField search = new TextField();
    private final KeysBoard board;

    private Secrets read;
    /** The file asked for before the secrets were read, empty for none. */
    private String wanted = "";
    private boolean reading;
    private boolean again;
    private boolean closed;

    public KeysScope(SecretsService service, String who, KeysBoard.Hands hands) {
        super(com.kubo.i18n.Words.context("screen", "keys"));
        this.service = service;
        setWho(who);
        board = new KeysBoard(service, worker, hands, new KeysBoard.Screen() {
            @Override
            public void notice(String words, boolean bad) {
                KeysScope.this.notice(bad ? Parts.lower(words) : words, bad);
            }

            @Override
            public void cover(Region card) {
                showOverlay(card);
            }

            @Override
            public void uncover() {
                hideOverlay();
            }

            @Override
            public void again() {
                read(true);
            }

            @Override
            public void root() {
                askRoot().fire();
            }
        }, false);
        board.setServer(who.contains("@") ? who.substring(who.indexOf('@') + 1) : who);
        search.getStyleClass().add("find-field");
        search.setPromptText(t("find"));
        search.setPrefColumnCount(18);
        search.textProperty().addListener((observable, before, text) -> board.search(text));
        addActions(action(t("new key"), board::make), action(t("read again"), () -> read(false)), search);
        StackPane page = new StackPane(board);
        page.getStyleClass().add("home-body");
        setBody(page);
        draw();
    }

    public void start() {
        read(false);
    }

    /** Shows the secret of this file, now or as soon as it was read. */
    public void want(String file) {
        wanted = file;
        takeWanted();
    }

    private void takeWanted() {
        if (read != null && !wanted.isEmpty()) {
            board.pickFile(wanted);
            wanted = "";
        }
    }

    /** Root came on or went off: what the account could not open is read again. */
    public void rootChanged() {
        read(false);
    }

    public void shutdown() {
        closed = true;
        dispose();
        worker.shutdownNow();
    }

    private void read(boolean quiet) {
        if (service == null || closed) {
            return;
        }
        if (reading) {
            again = true;
            return;
        }
        reading = true;
        begin(t("looking for keys"));
        // The first time the whole screen says it; then it is said over the map.
        Runnable over = read == null || quiet ? () -> { } : board.over(t("reading"), t("keys, tokens, certificates"));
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
                over.run();
                end();
                if (closed) {
                    return;
                }
                if (again) {
                    again = false;
                    read(quiet);
                }
                if (found == null) {
                    unread(Parts.lower(said));
                    com.kubo.ui.Missed.in(this, () -> read(false));
                    return;
                }
                answered();
                read = found;
                draw();
                takeWanted();
            });
        });
    }

    private void draw() {
        board.show(read, t("no key or token found"));
        if (read != null) {
            setFacts(KeysWords.who(read));
            setTally(read.secrets().size() == 1 ? t("1 secret") : t("{0} secrets", read.secrets().size()));
        }
    }

    /** What the board is told apart from what was read, for the previews and the tests. */
    KeysBoard board() {
        return board;
    }

    /** Only for the previews: what a scan found, with one secret picked. */
    public void showForPreview(Secrets found, String pickedName) {
        read = found;
        draw();
        board.pick(pickedName);
    }
}
