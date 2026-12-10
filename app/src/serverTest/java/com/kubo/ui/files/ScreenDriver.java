package com.kubo.ui.files;

import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * Drives Kubo's real windows the way a person would: finds buttons and fields by what they say, presses them, waits
 * for what the screen shows, and takes pictures. Every check is written to the console and to result.txt.
 */
final class ScreenDriver {

    private static Path reports;
    private static int failures;
    private static int passed;

    private ScreenDriver() {
    }

    static void reportInto(Path folder) throws IOException {
        reports = folder;
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("result.txt"), "");
    }

    static int failures() {
        return failures;
    }

    static int passed() {
        return passed;
    }

    // Checking

    static void check(String what, boolean ok) {
        say((ok ? "[  OK  ] " : "[FAILED] ") + what);
        if (ok) {
            passed++;
        } else {
            failures++;
        }
    }

    static void note(String line) {
        say("  " + line);
    }

    /** Waits for something the screen or a server should come to show; stops the run when it never does. */
    static void waitFor(String what, BooleanSupplier condition, long millis) throws Exception {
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

    static void broke(Throwable why) {
        failures++;
        say("BROKE " + why);
        try {
            fx(() -> {
                int i = 0;
                for (Window window : new ArrayList<>(Window.getWindows())) {
                    if (window instanceof Stage stage && stage.isShowing()) {
                        picture(stage, "broke-" + (i++));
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

    static <T> T fx(Callable<T> call) throws Exception {
        if (Platform.isFxApplicationThread()) {
            return call.call();
        }
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                result.complete(call.call());
            } catch (Throwable e) {
                result.completeExceptionally(e);
            }
        });
        return result.get(60, TimeUnit.SECONDS);
    }

    static void act(Runnable action) throws Exception {
        fx(() -> {
            action.run();
            return null;
        });
    }

    // Looking at a window

    static void shot(Stage stage, String name) throws Exception {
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

    static List<Node> all(Parent root) {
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

    static boolean shown(Node node) {
        for (Node up = node; up != null; up = up.getParent()) {
            if (!up.isVisible()) {
                return false;
            }
        }
        return true;
    }

    /** The first shown node of this class, by its simple name, inside {@code within}. */
    static Node find(Parent within, String simpleName) {
        for (Node node : all(within)) {
            if (node.getClass().getSimpleName().equals(simpleName) && shown(node)) {
                return node;
            }
        }
        return null;
    }

    static Parent root(Stage stage) {
        return stage.getScene().getRoot();
    }

    /** A shown, enabled button saying exactly this. */
    static Button button(Parent within, String text) {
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

    static void press(Parent within, String text) throws Exception {
        Button button = fx(() -> button(within, text));
        if (button == null) {
            throw new IllegalStateException("no button \"" + text + "\" in: " + fx(() -> texts(within)));
        }
        act(button::fire);
    }

    /** A shown text field whose empty state says this. */
    static TextField field(Parent within, String prompt) {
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

    static PasswordField password(Parent within) {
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
    static String texts(Parent within) {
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

    /** True when a card's status line ended on this, as "[  OK  ]  changed" does. */
    static boolean saidDone(Parent within, String word) {
        return within != null && all(within).stream().anyMatch(node -> node instanceof Labeled labeled
                && shown(labeled) && labeled.getText() != null && labeled.getStyleClass().contains("kstatus-done")
                && labeled.getText().strip().endsWith(word));
    }

    /** True when a card's status line says something went wrong. */
    static boolean saidProblem(Parent within) {
        return within != null && all(within).stream().anyMatch(node -> node instanceof Labeled labeled
                && shown(labeled) && labeled.getStyleClass().contains("kstatus-problem"));
    }

    /** A private field of a screen, for the few things it shows only by drawing them. */
    static Object fieldOf(Object owner, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
}
