package com.kubo.ui.files;

import com.kubo.demo.Drawn;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Popup;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * Drives Kubo's real windows the way a person would: finds buttons and fields by what they say, presses them, waits
 * for what the screen shows, and takes pictures. Every check is written to the console and to result.txt.
 */
public final class ScreenDriver {

    private static Path reports;
    private static int failures;
    private static int passed;
    /** Whether what happens now, on the thread of the windows, comes from the test. */
    private static boolean driving;

    private ScreenDriver() {
    }

    public static void reportInto(Path folder) throws IOException {
        reports = folder;
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("result.txt"), "");
    }

    /**
     * All the parts of a test at the same time, each a program of its own with its own home and its own pictures.
     *
     * @param args the folder of the pictures and what each part is given besides: its own name comes after
     * @return how many of them went wrong
     */
    public static int together(Class<?> test, Enum<?>[] parts, String... args) throws Exception {
        List<Process> all = new ArrayList<>();
        for (Enum<?> one : parts) {
            String name = one.name().toLowerCase(Locale.ROOT);
            Path home = Path.of(System.getProperty("user.home"), name);
            Files.createDirectories(home);
            List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString()));
            command.addAll(ManagementFactory.getRuntimeMXBean().getInputArguments());
            command.addAll(List.of("-Duser.home=" + home, "-cp", System.getProperty("java.class.path"), test.getName(),
                    Path.of(args[0], name).toString()));
            command.addAll(List.of(args).subList(1, args.length));
            command.add(one.name());
            all.add(new ProcessBuilder(command).inheritIO().start());
        }
        int bad = 0;
        for (Process one : all) {
            bad += one.waitFor() == 0 ? 0 : 1;
        }
        return bad;
    }

    public static int failures() {
        return failures;
    }

    public static int passed() {
        return passed;
    }

    // Checking

    public static void check(String what, boolean ok) {
        say((ok ? "[  OK  ] " : "[FAILED] ") + what);
        if (ok) {
            passed++;
        } else {
            failures++;
        }
    }

    public static void note(String line) {
        say("  " + line);
    }

    /** Waits for something the screen or a server should come to show; stops the run when it never does. */
    public static void waitFor(String what, BooleanSupplier condition, long millis) throws Exception {
        long until = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < until) {
            if (fx(condition::getAsBoolean)) {
                check(what, true);
                return;
            }
            Thread.sleep(250);
        }
        check(what + " (timed out)", false);
        throw new IllegalStateException("stopped at: " + what);
    }

    public static void broke(Throwable why) {
        failures++;
        say("BROKE " + why);
        try {
            fx(() -> {
                int i = 0;
                for (Window window : new ArrayList<>(Window.getWindows())) {
                    if (window instanceof Stage stage && stage.isShowing()) {
                        picture(stage, "broke-" + failures + (i++ == 0 ? "" : "-" + i));
                    }
                }
                return null;
            });
        } catch (Exception ignored) {
            // The pictures help; the failure is already counted.
        }
    }

    private static void say(String line) {
        System.out.println(line);
        try {
            Files.writeString(reports.resolve("result.txt"), line + System.lineSeparator(), StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // The console has it.
        }
    }

    // The JavaFX thread

    public static <T> T fx(Callable<T> call) throws Exception {
        if (Platform.isFxApplicationThread()) {
            return call.call();
        }
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            boolean before = driving;
            driving = true;
            try {
                result.complete(call.call());
            } catch (Throwable e) {
                result.completeExceptionally(e);
            } finally {
                driving = before;
            }
        });
        return result.get(60, TimeUnit.SECONDS);
    }

    /** The mouse of whoever sits at this computer is not heard by this window: only what the test points at counts. */
    public static void deafToTheMouse(Stage stage) {
        stage.addEventFilter(MouseEvent.ANY, event -> {
            if (!driving) {
                event.consume();
            }
        });
    }

    public static void act(Runnable action) throws Exception {
        fx(() -> {
            action.run();
            return null;
        });
    }

    // Looking at a window

    public static void shot(Stage stage, String name) throws Exception {
        fx(() -> {
            picture(stage, name);
            return null;
        });
        note("picture " + name);
    }

    private static void picture(Stage stage, String name) throws IOException {
        stage.getScene().getRoot().applyCss();
        stage.getScene().getRoot().layout();
        ImageIO.write(SwingFXUtils.fromFXImage(stage.getScene().snapshot(null), null), "png",
                reports.resolve(name + ".png").toFile());
    }

    public static List<Node> all(Parent root) {
        List<Node> nodes = new ArrayList<>();
        collect(root, nodes);
        return nodes;
    }

    private static void collect(Node node, List<Node> into) {
        into.add(node);
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                collect(child, into);
            }
        }
    }

    public static boolean shown(Node node) {
        for (Node up = node; up != null; up = up.getParent()) {
            if (!up.isVisible()) {
                return false;
            }
        }
        return true;
    }

    /** The first shown node of this class, by its simple name, inside {@code within}. */
    public static Node find(Parent within, String simpleName) {
        for (Node node : all(within)) {
            if (node.getClass().getSimpleName().equals(simpleName) && shown(node)) {
                return node;
            }
        }
        return null;
    }

    public static Parent root(Stage stage) {
        return stage.getScene().getRoot();
    }

    /** A shown, enabled button saying exactly this. */
    public static Button button(Parent within, String text) {
        if (within == null) {
            return null;
        }
        for (Node node : all(within)) {
            if (node instanceof Button button && text.equals(button.getText()) && shown(button)
                    && !button.isDisabled()) {
                return button;
            }
        }
        return null;
    }

    public static void press(Parent within, String text) throws Exception {
        Button button = fx(() -> button(within, text));
        if (button == null) {
            throw new IllegalStateException("no button \"" + text + "\" in: " + fx(() -> texts(within)));
        }
        act(button::fire);
    }

    /** A shown text field whose empty state says this. */
    public static TextField field(Parent within, String prompt) {
        if (within == null) {
            return null;
        }
        for (Node node : all(within)) {
            if (node instanceof TextField field && !(field instanceof PasswordField)
                    && prompt.equals(field.getPromptText()) && shown(field)) {
                return field;
            }
        }
        return null;
    }

    public static PasswordField password(Parent within) {
        if (within == null) {
            return null;
        }
        for (Node node : all(within)) {
            if (node instanceof PasswordField field && shown(field) && !field.isDisabled()) {
                return field;
            }
        }
        return null;
    }

    /** Everything written on screen inside {@code within}, one " | " between each. */
    public static String texts(Parent within) {
        if (within == null) {
            return "";
        }
        StringBuilder said = new StringBuilder();
        for (Node node : all(within)) {
            if (node instanceof Labeled labeled && shown(labeled) && labeled.getText() != null
                    && !labeled.getText().isBlank()) {
                said.append(labeled.getText().replace('\n', ' ')).append(" | ");
            }
        }
        return said.toString();
    }

    // Drawings, whose words are no nodes

    /** The words of a drawing, by the simple name of its class, in the order they are written; none when it is not shown. */
    public static List<String> drawn(Parent within, String simpleName) {
        Node map = within == null ? null : find(within, simpleName);
        return map == null ? List.of() : Drawn.words(canvas(map)).stream().map(Drawn.Word::text).toList();
    }

    /** Clicks on the first of these words in a drawing, once they are there: a card that opens is drawn a moment later. */
    public static void pressDrawn(Parent within, String simpleName, String words) throws Exception {
        long until = System.currentTimeMillis() + 5_000;
        while (!fx(() -> drawn(within, simpleName).contains(words)) && System.currentTimeMillis() < until) {
            Thread.sleep(100);
        }
        act(() -> {
            Node map = find(within, simpleName);
            Canvas canvas = map == null ? null : canvas(map);
            Drawn.Word word = canvas == null ? null : Drawn.words(canvas).stream().filter(one -> one.text().equals(words))
                    .findFirst().orElse(null);
            if (word == null) {
                throw new IllegalStateException("no \"" + words + "\" drawn in " + simpleName + ": "
                        + drawn(within, simpleName));
            }
            Event.fireEvent(map, clickOn(canvas, word.x(), word.y()));
        });
    }

    /** Clicks at a distance from where the first of these words starts: a box beside them says nothing by itself. */
    public static void pressNear(Parent within, String simpleName, String words, double right, double down) throws Exception {
        act(() -> {
            Node map = find(within, simpleName);
            Drawn.Word word = map == null ? null : Drawn.words(canvas(map)).stream().filter(one -> one.text().equals(words)).findFirst()
                    .orElse(null);
            if (word == null) {
                throw new IllegalStateException("no \"" + words + "\" drawn in " + simpleName + ": " + drawn(within, simpleName));
            }
            Event.fireEvent(map, clickOn(canvas(map), word.x() - word.width() / 2 + right, word.y() + down));
        });
    }

    /** Clicks on the leftmost of these words: a container and its volume can be called the same. */
    public static void pressLeftmost(Parent within, String simpleName, String words) throws Exception {
        long until = System.currentTimeMillis() + 5_000;
        while (!fx(() -> drawn(within, simpleName).contains(words)) && System.currentTimeMillis() < until) {
            Thread.sleep(100);
        }
        act(() -> {
            Node map = find(within, simpleName);
            Drawn.Word word = map == null ? null : Drawn.words(canvas(map)).stream().filter(one -> one.text().equals(words))
                    .min(java.util.Comparator.comparingDouble(Drawn.Word::x)).orElse(null);
            if (word == null) {
                throw new IllegalStateException("no \"" + words + "\" drawn in " + simpleName + ": " + drawn(within, simpleName));
            }
            Event.fireEvent(map, clickOn(canvas(map), word.x(), word.y()));
        });
    }

    /** Clicks on the one of these words that is the nearest to others: the verb of one line, when each line has it. */
    public static void pressDrawnBy(Parent within, String simpleName, String words, String others) throws Exception {
        long until = System.currentTimeMillis() + 5_000;
        while (!fx(() -> drawn(within, simpleName).containsAll(List.of(words, others))) && System.currentTimeMillis() < until) {
            Thread.sleep(100);
        }
        act(() -> {
            Node map = find(within, simpleName);
            List<Drawn.Word> all = map == null ? List.of() : Drawn.words(canvas(map));
            List<Drawn.Word> named = all.stream().filter(one -> one.text().equals(others)).toList();
            // Two lines may begin alike: the one that has both words is meant.
            Drawn.Word by = named.stream().filter(one -> all.stream().anyMatch(its -> its.text().equals(words) && Math.abs(its.y() - one.y()) < 5 && its.x() > one.x()))
                    .findFirst().orElse(named.isEmpty() ? null : named.get(0));
            // The one on its own line first, then in the same row, both on its right; else the next one down.
            List<Drawn.Word> verbs = by == null ? List.of() : all.stream().filter(one -> one.text().equals(words) && one.y() > by.y() - 5).toList();
            Drawn.Word word = verbs.stream().filter(one -> one.y() < by.y() + 5 && one.x() > by.x())
                    .min(java.util.Comparator.comparingDouble(Drawn.Word::x))
                    .or(() -> verbs.stream().filter(one -> one.y() < by.y() + 26 && one.x() > by.x())
                            .min(java.util.Comparator.comparingDouble(one -> one.x() - by.x())))
                    .or(() -> verbs.stream().min(java.util.Comparator.comparingDouble(Drawn.Word::y))).orElse(null);
            if (word == null) {
                throw new IllegalStateException("no \"" + words + "\" by \"" + others + "\" in " + simpleName + ": "
                        + drawn(within, simpleName));
            }
            Event.fireEvent(map, clickOn(canvas(map), word.x(), word.y()));
        });
    }

    /** Puts the pointer on a line of a drawing, then clicks on a word that only shows there while it is on it. */
    public static void pressDrawnOn(Parent within, String simpleName, String line, String words) throws Exception {
        long until = System.currentTimeMillis() + 5_000;
        while (!fx(() -> drawn(within, simpleName).contains(line)) && System.currentTimeMillis() < until) {
            Thread.sleep(100);
        }
        act(() -> {
            Node map = find(within, simpleName);
            Canvas canvas = map == null ? null : canvas(map);
            Drawn.Word its = canvas == null ? null : Drawn.words(canvas).stream().filter(one -> one.text().equals(line)).findFirst().orElse(null);
            if (its == null) {
                throw new IllegalStateException("no \"" + line + "\" drawn in " + simpleName + ": " + drawn(within, simpleName));
            }
            Point2D at = canvas.localToScene(its.x(), its.y());
            Event.fireEvent(map, new MouseEvent(MouseEvent.MOUSE_MOVED, at.getX(), at.getY(), at.getX(), at.getY(), MouseButton.NONE, 0, false,
                    false, false, false, false, false, false, false, false, true, null));
            Drawn.Word word = Drawn.words(canvas).stream().filter(one -> one.text().equals(words) && Math.abs(one.y() - its.y()) < 5).findFirst()
                    .orElseThrow(() -> new IllegalStateException("no \"" + words + "\" on the line of \"" + line + "\" in " + simpleName + ": "
                            + drawn(within, simpleName)));
            Event.fireEvent(map, clickOn(canvas, word.x(), word.y()));
        });
    }

    /** Clicks on the tile of a card that has this title, on the line that is picked by it, or on the square beside it. */
    public static void pressTile(Parent within, String title) throws Exception {
        act(() -> {
            Node tile = all(within).stream().filter(node -> node instanceof Label label && title.equals(label.getText()) && shown(label))
                    .map(node -> {
                        Node up = node;
                        while (up != null && java.util.stream.Stream.of("ktile", "sheet-pick", "sheet-check")
                                .noneMatch(up.getStyleClass()::contains)) {
                            up = up.getParent();
                        }
                        return up;
                    }).filter(java.util.Objects::nonNull).findFirst().orElseThrow(() -> new IllegalStateException("no tile \"" + title
                            + "\" in: " + texts(within)));
            Event.fireEvent(tile, clickOn(tile, 20, 12));
        });
    }

    /** A click where nothing is drawn: in the lowest corner of a drawing. */
    public static void pressBeside(Parent within, String simpleName) throws Exception {
        act(() -> {
            javafx.scene.layout.Region drawing = (javafx.scene.layout.Region) find(within, simpleName);
            Event.fireEvent(drawing, clickOn(drawing, drawing.getWidth() - 3, drawing.getHeight() - 3));
        });
    }

    /** The button of the mouse that goes back, over this drawing. */
    public static void pressBack(Parent within, String simpleName) throws Exception {
        act(() -> {
            Node drawing = find(within, simpleName);
            Point2D at = drawing.localToScene(20, 20);
            Event.fireEvent(drawing, new MouseEvent(MouseEvent.MOUSE_PRESSED, at.getX(), at.getY(), at.getX(), at.getY(), MouseButton.BACK, 1, false,
                    false, false, false, false, false, false, true, false, false, false, true, null));
        });
    }

    /** A click on this place of a piece of screen. */
    public static MouseEvent clickOn(Node node, double x, double y) {
        Point2D at = node.localToScene(x, y);
        return new MouseEvent(MouseEvent.MOUSE_CLICKED, at.getX(), at.getY(), at.getX(), at.getY(), MouseButton.PRIMARY, 1, false, false,
                false, false, true, false, false, false, false, true, null);
    }

    /**
     * What a button says it will do, drawn over it while the pointer rests on it: its words, once a picture of them is
     * taken. None when nothing is shown.
     */
    public static List<String> over(Parent within, String text, String shot) throws Exception {
        Button rested = rest(within, text);
        // Its panel may have been drawn again since, with another button at the same place.
        Button button = fx(() -> {
            Button there = rested.getScene() != null ? rested : button(within, text);
            if (there != rested && there != null) {
                Event.fireEvent(there, pointer(MouseEvent.MOUSE_ENTERED));
            }
            return there == null ? rested : there;
        });
        List<String> words = fx(() -> {
            Popup popup = preview();
            if (popup == null) {
                return List.<String>of();
            }
            Parent frame = (Parent) popup.getContent().get(0);
            frame.applyCss();
            frame.layout();
            ImageIO.write(SwingFXUtils.fromFXImage(frame.snapshot(null, null), null), "png",
                    reports.resolve(shot + ".png").toFile());
            Button there = button.getScene() != null ? button : button(within, text);
            Bounds under = there.localToScreen(there.getBoundsInLocal());
            Rectangle2D screen = Screen.getPrimary().getVisualBounds();
            check("it covers neither the button nor the edge of the screen", (popup.getY() + popup.getHeight() <= under.getMinY()
                    || popup.getY() >= under.getMaxY()) && popup.getX() >= screen.getMinX() - 1
                    && popup.getX() + popup.getWidth() <= screen.getMaxX() + 1);
            return Drawn.words(canvas(frame)).stream().map(Drawn.Word::text).toList();
        });
        check("a click goes through it", fx(() -> {
            Button there = button.getScene() != null ? button : button(within, text);
            boolean[] heard = new boolean[1];
            javafx.event.EventHandler<MouseEvent> hears = event -> heard[0] = true;
            there.addEventHandler(MouseEvent.MOUSE_PRESSED, hears);
            // Where it really is: the edge of the window keeps the presses for itself.
            Point2D at = there.localToScene(4, 4);
            Event.fireEvent(there, new MouseEvent(MouseEvent.MOUSE_PRESSED, at.getX(), at.getY(), at.getX(), at.getY(), MouseButton.PRIMARY,
                    1, false, false, false, false, true, false, false, false, false, true, null));
            there.removeEventHandler(MouseEvent.MOUSE_PRESSED, hears);
            // Let go beside it: its panel would wait for the click otherwise, and the button would act.
            Event.fireEvent(there, pointer(MouseEvent.MOUSE_EXITED));
            Event.fireEvent(there, new MouseEvent(MouseEvent.MOUSE_RELEASED, -9, -9, -9, -9, MouseButton.PRIMARY, 1, false, false, false,
                    false, false, false, false, false, false, false, null));
            return heard[0];
        }));
        act(() -> Event.fireEvent(button, pointer(MouseEvent.MOUSE_EXITED)));
        check("it goes with the pointer", fx(ScreenDriver::preview) == null);
        return words;
    }

    /**
     * Whether what a button says stays over it while its panel is drawn again, which puts another button under the
     * pointer.
     *
     * @param again what makes the panel be drawn again
     */
    public static boolean staysOver(Parent within, String text, Callable<Void> again) throws Exception {
        Button before = rest(within, text);
        again.call();
        long until = System.currentTimeMillis() + 15_000;
        Button now = before;
        while (now == before && System.currentTimeMillis() < until) {
            Thread.sleep(20);
            now = fx(() -> {
                Button there = ScreenDriver.button(within, text);
                if (there != null && there != before) {
                    Event.fireEvent(there, pointer(MouseEvent.MOUSE_ENTERED));
                }
                return preview() == null ? null : there == null ? before : there;
            });
        }
        Button last = now;
        if (last == null || last == before) {
            note(last == null ? "it went away" : "the panel was not drawn again");
            return false;
        }
        Thread.sleep(500);
        boolean stayed = fx(ScreenDriver::preview) != null;
        act(() -> Event.fireEvent(last, pointer(MouseEvent.MOUSE_EXITED)));
        return stayed && fx(ScreenDriver::preview) == null;
    }

    /** Rests the pointer on a button until something is shown over it: the panel may be drawn again meanwhile. */
    private static Button rest(Parent within, String text) throws Exception {
        Button button = null;
        for (int tries = 0; tries < 4 && fx(ScreenDriver::preview) == null; tries++) {
            Button there = fx(() -> ScreenDriver.button(within, text));
            button = there;
            act(() -> Event.fireEvent(there, pointer(MouseEvent.MOUSE_ENTERED)));
            long until = System.currentTimeMillis() + 900;
            while (fx(ScreenDriver::preview) == null && System.currentTimeMillis() < until) {
                Thread.sleep(50);
            }
        }
        return button;
    }

    private static Popup preview() {
        return Window.getWindows().stream().filter(window -> window instanceof Popup popup && popup.isShowing()
                && !popup.getContent().isEmpty() && popup.getContent().get(0) instanceof Parent frame
                && find(frame, "ActionPreview") != null).map(Popup.class::cast).findFirst().orElse(null);
    }

    private static MouseEvent pointer(javafx.event.EventType<MouseEvent> what) {
        return new MouseEvent(what, 4, 4, 4, 4, MouseButton.NONE, 0, false, false, false, false, false, false, false, false,
                false, true, null);
    }

    static Canvas canvas(Node map) {
        return (Canvas) all((Parent) map).stream().filter(Canvas.class::isInstance).findFirst().orElseThrow();
    }

    /** True when a card's status line ended on this, as "[  OK  ]  changed" does. */
    public static boolean saidDone(Parent within, String word) {
        return within != null && all(within).stream().anyMatch(node -> node instanceof Labeled labeled
                && shown(labeled) && labeled.getText() != null && labeled.getStyleClass().contains("kstatus-done")
                && labeled.getText().strip().endsWith(word));
    }

    /** True when a card's status line says something went wrong. */
    public static boolean saidProblem(Parent within) {
        return within != null && all(within).stream().anyMatch(node -> node instanceof Labeled labeled
                && shown(labeled) && labeled.getStyleClass().contains("kstatus-problem"));
    }

    /** A private field of a screen, for the few things it shows only by drawing them. */
    public static Object fieldOf(Object owner, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
}
