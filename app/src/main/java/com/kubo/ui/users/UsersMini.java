package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandService;
import com.kubo.connection.ServerConnection;
import com.kubo.model.users.Account;
import com.kubo.model.users.UsersReport;
import com.kubo.privilege.RootSession;
import com.kubo.ui.Parts;
import com.kubo.ui.Pulse;
import com.kubo.ui.Sheet;
import com.kubo.users.KnownAccounts;
import com.kubo.users.UserService;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** The map of who comes in, as a window any other screen can put over itself; a click shows that one in the full screen. */
public final class UsersMini extends Sheet {

    private static final System.Logger LOG = System.getLogger(UsersMini.class.getName());
    private static final double LEAST = 240;
    private static final double MOST = 640;
    /** What the frame, the button and some room around take of a window. */
    private static final double AROUND = 150;
    private static final Insets PADDING = new Insets(22, 20, 12, 20);

    private final UserService service;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-users-mini");
        thread.setDaemon(true);
        return thread;
    });
    // Held back while another Kubo window is in front, like every other screen's reads: one connection.
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(60), event -> {
        if (com.kubo.ui.Attentive.inFront(this) && this.pace.rested()) {
            refresh();
        }
    }));
    private final PeopleMap people = new PeopleMap();
    private final StackPane around = new StackPane();
    /** Opens the full screen on an account, or on everybody for null. */
    private final Consumer<String> onOpenFull;

    private boolean reading;
    private final com.kubo.command.Pace pace = com.kubo.ui.Attentive.pace(this);
    private boolean everRead;
    private boolean closed;

    /**
     * The window for this server, reading through its own connection.
     *
     * @param onClose puts it away
     */
    public static UsersMini open(ServerConnection connection, CommandService commands, RootSession root, Runnable onClose) {
        UserService service = new UserService(connection, commands, root == null ? null : root.privilege());
        return new UsersMini(service, account -> {
            onClose.run();
            UsersWindow.open(connection, commands, root, account, false);
        }, onClose);
    }

    UsersMini(UserService service, Consumer<String> onOpenFull, Runnable onClose) {
        super(t("users"), onClose);
        this.service = service;
        this.onOpenFull = onOpenFull;
        setPrefWidth(900);
        people.setHands(hands());
        people.withoutPrograms();
        around.setPadding(PADDING);
        around.setMinHeight(LEAST);
        around.setPrefHeight(LEAST);
        around.getChildren().add(Pulse.waiting(t("reading")));
        pin(around);
        primary(t("full screen"), () -> onOpenFull.accept(null));

        poll.setCycleCount(Timeline.INDEFINITE);
        // It reads while it is on a screen, and stops the moment it is taken off.
        sceneProperty().addListener((observable, before, now) -> {
            if (now == null) {
                shutdown();
            } else if (service != null && !closed) {
                refresh();
                poll.play();
            }
        });
    }

    /** All of it is done in the full screen, on the one it is about. */
    private PeopleMap.Hands hands() {
        return new PeopleMap.Hands() {
            @Override
            public void open(Account account) {
                onOpenFull.accept(account.name());
            }

            @Override
            public void menu(Account account, double[] at) {
                onOpenFull.accept(account.name());
            }

            @Override
            public void door() {
                onOpenFull.accept(null);
            }

            @Override
            public void tries() {
                onOpenFull.accept(null);
            }

            @Override
            public void acts() {
                onOpenFull.accept(null);
            }

            @Override
            public Runnable read() {
                return null;
            }
        };
    }

    private void shutdown() {
        closed = true;
        poll.stop();
        worker.shutdownNow();
    }

    // Reading

    private void refresh() {
        if (reading || service == null || closed || worker.isShutdown()) {
            return;
        }
        reading = true;
        pace.begins();
        worker.execute(() -> {
            UsersReport read;
            try {
                read = service.read();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading the users failed", e);
                Platform.runLater(() -> failed(e.getMessage() == null ? t("the reading failed") : e.getMessage()));
                return;
            }
            UsersReport answer = read;
            Platform.runLater(() -> {
                reading = false;
                pace.ends();
                if (!closed) {
                    apply(answer);
                }
            });
        });
    }

    /** What was read stays in the window, and the line at its bottom says why there is nothing newer. */
    private void failed(String why) {
        reading = false;
        pace.ends();
        if (closed) {
            return;
        }
        if (!everRead) {
            around.getChildren().setAll(words(t("not read")));
        }
        say(Tone.PROBLEM, Parts.lower(why));
        com.kubo.ui.Missed.in(this, this::refresh);
    }

    /** Shows a reading. Also the way the previews fill the window without a server. */
    void apply(UsersReport read) {
        everRead = true;
        say(Tone.NOTE, "");
        if (read.accounts().isEmpty()) {
            around.getChildren().setAll(words(read.notes().isEmpty() ? t("no account read") : t(read.notes().get(0))));
            return;
        }
        people.show(read, KnownAccounts.News.NONE);
        around.getChildren().setAll(people);
        // As tall as the map needs, or as the window lets it be: with too many people for that, it scrolls.
        double wide = (around.getWidth() > 0 ? around.getWidth() : getPrefWidth()) - PADDING.getLeft() - PADDING.getRight();
        double most = getScene() == null ? LEAST : Math.max(LEAST, Math.min(MOST, getScene().getHeight() - AROUND));
        double beside = PADDING.getTop() + PADDING.getBottom();
        around.setPrefHeight(beside + people.tall(wide, most - beside));
    }
}
