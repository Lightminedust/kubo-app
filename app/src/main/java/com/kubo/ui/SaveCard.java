package com.kubo.ui;

import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writing a file, watched, and said to be done when it is.
 *
 * <p>A save that says nothing is a save nobody trusts, and on a slow disk it looks just like one that failed. So it
 * is the shape of a download: a pulse while it happens, then the name, the size and a way to go and look at it.
 */
public final class SaveCard extends KuboCard {

    /** Does the writing, off the interface thread. */
    public interface Writing {

        /**
         * @param file where it goes
         * @throws Exception whatever went wrong, which is shown as it is
         */
        void write(Path file) throws Exception;
    }

    private final Label where;

    /**
     * @param what    what is being written, for the title: "the blocked addresses"
     * @param file    where it goes, already chosen
     * @param onClose called when the card is dismissed
     */
    public SaveCard(String what, Path file, Writing writing, java.util.concurrent.Executor worker,
                    Runnable onClose) {
        super(Glyph.Kind.DOWNLOAD, CYAN, "saving " + what.toLowerCase(java.util.Locale.ROOT), "on this computer",
                onClose);
        setPrefWidth(520);
        where = mono(file.toString());
        where.setWrapText(true);
        HBox row = new HBox(10, Glyph.of(Glyph.Kind.FILE, 15, CYAN), where);
        row.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(where, Priority.ALWAYS);
        add(row);
        say(Tone.WORKING, "writing it");
        worker.execute(() -> {
            String trouble = null;
            long size = 0;
            try {
                writing.write(file);
                size = Files.isRegularFile(file) ? Files.size(file) : 0;
            } catch (Exception wrong) {
                trouble = wrong.getMessage() == null ? wrong.getClass().getSimpleName() : wrong.getMessage();
            }
            String said = trouble;
            long written = size;
            Platform.runLater(() -> finish(file, said, written, onClose));
        });
    }

    private void finish(Path file, String trouble, long size, Runnable onClose) {
        if (trouble != null) {
            say(Tone.PROBLEM, "it could not be written: " + trouble);
            return;
        }
        say(Tone.DONE, "saved  ·  " + bytes(size));
        secondary("show me the file", () -> {
            try {
                com.kubo.platform.Host.reveal(file);
            } catch (java.io.IOException cannot) {
                say(Tone.PROBLEM, "saved, but no file manager would open: " + cannot.getMessage());
            }
        });
        primary("done", onClose);
    }

    /**
     * Asks where to put it, then writes it there.
     *
     * <p>Returns the card to show, or null when the chooser was dismissed, in which case nothing happens and nothing
     * is said: cancelling is an answer, not an error.
     */
    public static SaveCard ask(javafx.stage.Window over, String what, String suggestedName,
                               Writing writing, java.util.concurrent.Executor worker, Runnable onClose) {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Save " + what.toLowerCase(java.util.Locale.ROOT));
        chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("JSON", "*.json"));
        chooser.setInitialFileName(suggestedName);
        Path downloads = Path.of(System.getProperty("user.home"), "Downloads");
        if (Files.isDirectory(downloads)) {
            chooser.setInitialDirectory(downloads.toFile());
        }
        java.io.File chosen = chooser.showSaveDialog(over);
        return chosen == null ? null : new SaveCard(what, chosen.toPath(), writing, worker, onClose);
    }

    /** A size in bytes, written the way the rest of Kubo writes sizes. */
    static String bytes(long value) {
        if (value >= 1024 * 1024) {
            return Math.round(value / (1024.0 * 1024) * 10) / 10.0 + " MB";
        }
        if (value >= 1024) {
            return Math.round(value / 1024.0) + " kB";
        }
        return value + " bytes";
    }
}
