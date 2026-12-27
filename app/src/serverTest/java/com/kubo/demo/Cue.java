package com.kubo.demo;

import com.kubo.KuboApp;
import com.kubo.demo.Machines.Machine;
import com.kubo.i18n.Words;
import com.kubo.ui.files.ScreenDriver;
import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.robot.Robot;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The card at the bottom right between two films, for whoever holds the recorder: which one to play, what is being
 * made ready, and the keys. It is never there while a film plays.
 */
final class Cue {

    enum Wish { PLAY, AGAIN, NEXT, LIST, LEAVE }

    private static final Object MARK = new Object();
    private static final String BLOCK = "-fx-background-color: #ff2d55; -fx-text-fill: #0a0a0f; -fx-font-weight: bold; "
            + "-fx-padding: 3 10 3 10;";
    private static final String NAME = "-fx-text-fill: #f0f0f5; -fx-font-weight: bold; -fx-font-size: 15px;";
    private static final String MUTED = "-fx-text-fill: #8a8ca0;";
    private static final String KEY = "-fx-text-fill: #35e8ff;";
    private static final String GOOD = "-fx-text-fill: #35e0a1;";

    private Cue() {
    }

    /** Makes this window one of the demonstration's own: never one of Kubo's. */
    static void mark(Stage stage) {
        stage.getProperties().put(MARK, true);
    }

    static boolean is(Stage stage) {
        return stage.getProperties().containsKey(MARK);
    }

    /** Shows the card and waits for a key. */
    static Wish ask(String title, String name, String about, List<String> keys, Map<KeyCode, Wish> wishes)
            throws Exception {
        CompletableFuture<Wish> answer = new CompletableFuture<>();
        Stage card = ScreenDriver.fx(() -> {
            VBox lines = lines(title, name);
            lines.getChildren().add(label(about, MUTED));
            keys.forEach(key -> lines.getChildren().add(label(key, KEY)));
            Stage stage = card(lines);
            stage.getScene().addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                Wish wish = wishes.get(event.getCode());
                if (wish != null) {
                    event.consume();
                    answer.complete(wish);
                }
            });
            stage.setOnCloseRequest(event -> answer.complete(Wish.LEAVE));
            claim(stage);
            return stage;
        });
        Wish wish = answer.get();
        ScreenDriver.act(card::close);
        return wish;
    }

    /** The films, one line each: the one chosen, or null to leave. */
    static Film pick(List<Film> films, Film at) throws Exception {
        CompletableFuture<Film> answer = new CompletableFuture<>();
        boolean french = Words.french();
        Stage card = ScreenDriver.fx(() -> {
            VBox lines = lines("KUBO", french ? "quel film ?" : "which film?");
            VBox rows = new VBox();
            List<HBox> all = new ArrayList<>();
            int[] on = {Math.max(0, films.indexOf(at))};
            Runnable light = () -> {
                for (int i = 0; i < all.size(); i++) {
                    all.get(i).setStyle("-fx-padding: 3 10 3 10; -fx-background-color: " + (i == on[0] ? "#1b1b26;"
                            : "transparent;") + "-fx-border-width: 0 0 0 2; -fx-border-color: " + (i == on[0]
                            ? "#ff2d55;" : "transparent;"));
                }
            };
            for (int i = 0; i < films.size(); i++) {
                Film film = films.get(i);
                Label number = label(String.format("%2d", i + 1), MUTED);
                Label name = label(french ? film.french : film.english, "-fx-text-fill: #f0f0f5;");
                name.setMinWidth(french ? 250 : 230);
                HBox row = new HBox(12, number, name, label(french ? film.aboutFrench : film.aboutEnglish, MUTED));
                row.setCursor(Cursor.HAND);
                int mine = i;
                row.setOnMouseMoved(event -> {
                    on[0] = mine;
                    light.run();
                });
                row.setOnMouseClicked(event -> answer.complete(film));
                all.add(row);
                rows.getChildren().add(row);
            }
            light.run();
            lines.getChildren().addAll(rows, label(french ? "↑ ↓ et Entrée, ou un clic     Échap  quitter"
                    : "↑ ↓ and Enter, or a click     Esc  leave", KEY));
            Stage stage = card(lines);
            stage.getScene().addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                switch (event.getCode()) {
                    case UP -> on[0] = Math.max(0, on[0] - 1);
                    case DOWN -> on[0] = Math.min(films.size() - 1, on[0] + 1);
                    case ENTER, F9 -> answer.complete(films.get(on[0]));
                    case ESCAPE -> answer.complete(null);
                    default -> {
                        return;
                    }
                }
                event.consume();
                light.run();
            });
            stage.setOnCloseRequest(event -> answer.complete(null));
            claim(stage);
            return stage;
        });
        Film film = answer.get();
        ScreenDriver.act(card::close);
        return film;
    }

    /** The same card while the servers of a film are made ready: where each of them is. */
    static final class Wait implements AutoCloseable {

        private final Map<Machine, Label> marks = new EnumMap<>(Machine.class);
        private final Map<Machine, Label> states = new EnumMap<>(Machine.class);
        private final Stage stage;

        Wait(String title, String name, List<Machine> machines) throws Exception {
            stage = ScreenDriver.fx(() -> {
                VBox lines = lines(title, name);
                for (Machine machine : machines) {
                    Label mark = label("[ .... ]", MUTED);
                    Label who = label(machine.name, "-fx-text-fill: #f0f0f5;");
                    who.setMinWidth(56);
                    Label state = label("", MUTED);
                    state.setMinWidth(290);
                    marks.put(machine, mark);
                    states.put(machine, state);
                    lines.getChildren().add(new HBox(12, mark, who, state));
                }
                return card(lines);
            });
        }

        void tell(Machine machine, Machines.State state) {
            javafx.application.Platform.runLater(() -> {
                Label words = states.get(machine);
                if (words == null) {
                    return;
                }
                boolean french = Words.french();
                words.setText(switch (state) {
                    case MAKING -> french ? "en création, quelques minutes, une seule fois"
                            : "being made, a few minutes, only once";
                    case STARTING -> french ? "démarre" : "starting";
                    case DRESSING -> french ? "remis en ordre" : "put back in order";
                    case READY -> french ? "prêt, Kubo s’ouvre" : "ready, Kubo is opening";
                });
                marks.get(machine).setText(state == Machines.State.READY ? "[  OK  ]" : "[ .... ]");
                marks.get(machine).setStyle(state == Machines.State.READY ? GOOD : MUTED);
            });
        }

        @Override
        public void close() throws Exception {
            ScreenDriver.act(stage::close);
        }
    }

    private static VBox lines(String title, String name) {
        HBox head = new HBox(12, label(title, BLOCK), label(name, NAME));
        head.setAlignment(Pos.CENTER_LEFT);
        return new VBox(10, head);
    }

    private static Stage card(VBox lines) {
        Stage stage = new Stage(StageStyle.UNDECORATED);
        mark(stage);
        stage.setTitle("Kubo demo");
        stage.setAlwaysOnTop(true);
        lines.setPadding(new Insets(18, 26, 18, 18));
        lines.setAlignment(Pos.TOP_LEFT);
        lines.setStyle("-fx-background-color: #0a0a0f; -fx-border-color: #3a3a4a; -fx-font-family: Consolas; "
                + "-fx-font-size: 12.5px;");
        Scene scene = new Scene(lines);
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        stage.setScene(scene);
        stage.show();
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        stage.setX(screen.getMaxX() - stage.getWidth() - 24);
        stage.setY(screen.getMaxY() - stage.getHeight() - 24);
        stage.toFront();
        stage.requestFocus();
        return stage;
    }

    /**
     * The card waits for keys. Windows does not hand the keyboard to a window opened by a program working in the
     * background, which Gradle is: when it was refused, the card clicks on its own title, and the mouse goes back.
     */
    static void claim(Stage stage) {
        PauseTransition wait = new PauseTransition(Duration.millis(400));
        wait.setOnFinished(event -> {
            if (!stage.isShowing() || stage.isFocused()) {
                return;
            }
            Robot robot = new Robot();
            Point2D mouse = robot.getMousePosition();
            robot.mouseMove(stage.getX() + 10, stage.getY() + 10);
            robot.mouseClick(MouseButton.PRIMARY);
            robot.mouseMove(mouse);
        });
        wait.play();
    }

    private static Label label(String text, String style) {
        Label label = new Label(text);
        label.setStyle(style);
        return label;
    }

    /** The keys that work while a film plays, on every window of Kubo: {@code stop} ends it. */
    static void whilePlaying(Runnable stop) {
        for (Window window : Window.getWindows()) {
            listen(window, stop);
        }
        Window.getWindows().addListener((javafx.collections.ListChangeListener<Window>) change -> {
            while (change.next()) {
                change.getAddedSubList().forEach(window -> listen(window, stop));
            }
        });
    }

    private static void listen(Window window, Runnable stop) {
        if (window instanceof Stage stage && !is(stage)) {
            stage.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                if (event.getCode() == KeyCode.F8) {
                    event.consume();
                    stop.run();
                }
            });
        }
    }
}
