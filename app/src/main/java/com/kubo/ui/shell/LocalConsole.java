package com.kubo.ui.shell;

import static com.kubo.i18n.Words.t;

import com.kubo.platform.LocalShell;
import com.kubo.ui.LogLines;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** The shell of this computer, one command at a time, and what each answered. */
final class LocalConsole extends VBox {

    private static final int MAX_OUTPUT_BYTES = 1024 * 1024;
    private static final int MAX_BLOCKS = 3000;
    private static final int REMEMBERED = 100;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    private record Result(int exitCode, String output, String summary) {
    }

    // Every line can be selected and copied, a few or one, never the whole page by force.
    private final LogLines output = new LogLines(MAX_BLOCKS);
    private final TextField input = new TextField();
    private final List<String> before = new ArrayList<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-local-shell");
        thread.setDaemon(true);
        return thread;
    });
    private volatile Process process;
    private int at;

    LocalConsole() {
        String shell = LocalShell.name().toLowerCase(Locale.ROOT);
        getStyleClass().addAll("prompt-panel", "local-console");
        setPadding(new Insets(10, 34, 12, 36));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(10, label(shell, "series"), spacer, label(t("on this computer"), "home-muted"));
        header.setAlignment(Pos.CENTER_LEFT);

        input.getStyleClass().add("prompt-input");
        input.setPromptText(LocalShell.prompt());
        input.setOnAction(event -> run());
        input.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.UP && at > 0) {
                recall(at - 1);
                event.consume();
            } else if (event.getCode() == KeyCode.DOWN && at < before.size()) {
                recall(at + 1);
                event.consume();
            }
        });
        HBox.setHgrow(input, Priority.ALWAYS);
        HBox row = new HBox(10, label("PS›", "prompt-sign"), input);
        row.setAlignment(Pos.CENTER_LEFT);

        VBox.setVgrow(output, Priority.ALWAYS);
        getChildren().addAll(header, output, row);
        output.append(shell, "prompt-meta");
        Platform.runLater(input::requestFocus);
    }

    void shutdown() {
        Process running = process;
        if (running != null && running.isAlive()) {
            running.destroyForcibly();
        }
        worker.shutdownNow();
    }

    private void recall(int which) {
        at = which;
        input.setText(at == before.size() ? "" : before.get(at));
        input.end();
    }

    private void run() {
        String command = input.getText().strip();
        if (command.isEmpty() || input.isDisabled()) {
            return;
        }
        if (before.isEmpty() || !before.get(before.size() - 1).equals(command)) {
            before.add(command);
            if (before.size() > REMEMBERED) {
                before.remove(0);
            }
        }
        at = before.size();
        input.clear();
        input.setDisable(true);
        output.append(CLOCK.format(Instant.now()) + "  PS› " + command, "prompt-command");
        worker.execute(() -> {
            Result result = execute(command);
            Platform.runLater(() -> {
                if (!result.output().isBlank()) {
                    output.appendLines(result.output().stripTrailing(), result.exitCode() == 0 ? "prompt-output" : "prompt-error");
                }
                output.append(result.summary(), result.exitCode() == 0 ? "prompt-meta" : "prompt-error");
                input.setDisable(false);
                input.requestFocus();
            });
        });
    }

    private Result execute(String command) {
        Path file = null;
        long started = System.nanoTime();
        try {
            file = Files.createTempFile("kubo-local-shell-", ".log");
            ProcessBuilder builder = new ProcessBuilder(LocalShell.command(command));
            builder.redirectErrorStream(true);
            builder.redirectOutput(file.toFile());
            process = builder.start();
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
                return new Result(-1, read(file), "stopped after 60 s");
            }
            int exit = process.exitValue();
            return new Result(exit, read(file), "exit " + exit + "  ·  " + (System.nanoTime() - started) / 1_000_000 + " ms");
        } catch (IOException e) {
            String message = e.getMessage();
            return new Result(-1, "", LocalShell.name() + " could not start: "
                    + (message == null || message.isBlank() ? e.getClass().getSimpleName() : message));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(-1, "", "interrupted");
        } finally {
            process = null;
            if (file != null) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException kept) {
                    file.toFile().deleteOnExit();
                }
            }
        }
    }

    private static String read(Path path) throws IOException {
        try (InputStream its = Files.newInputStream(path)) {
            byte[] bytes = its.readNBytes(MAX_OUTPUT_BYTES + 1);
            String text = new String(bytes, 0, Math.min(bytes.length, MAX_OUTPUT_BYTES), StandardCharsets.UTF_8);
            return bytes.length > MAX_OUTPUT_BYTES ? text + "\n[Kubo_ kept the first 1 MiB]" : text;
        }
    }

    private static Label label(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        label.setMinWidth(Region.USE_PREF_SIZE);
        return label;
    }
}
