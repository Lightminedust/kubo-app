package com.kubo.ui;

import com.kubo.ui.scope.Format;
import javafx.application.Platform;

import java.nio.file.Files;
import java.nio.file.Path;

import static com.kubo.i18n.Words.t;

/**
 * Writing a file, watched, and said to be done when it is.
 *
 * <p>A save that says nothing is a save nobody trusts, and on a slow disk it looks just like one that failed. So it
 * says it is writing, then how much it wrote and how to go and look at it.
 */
public final class SaveCard extends Sheet {

    /** Does the writing, off the interface thread. */
    public interface Writing {

        /**
         * @param file where it goes
         * @throws Exception whatever went wrong, which is shown as it is
         */
        void write(Path file) throws Exception;
    }

    /**
     * @param what    what is being written, for the title, in the language of the screen
     * @param file    where it goes, already chosen
     * @param onClose called when the card is dismissed
     */
    public SaveCard(String what, Path file, Writing writing, java.util.concurrent.Executor worker,
                    Runnable onClose) {
        super(what, onClose);
        section(t("file"), words(file.toString()));
        say(Tone.WORKING, t("writing"));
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
            say(Tone.PROBLEM, t("not written: {0}", trouble));
            return;
        }
        say(Tone.DONE, t("written, {0}", Format.bytes(size)));
        secondary(t("open the folder"), () -> {
            try {
                com.kubo.platform.Host.reveal(file);
            } catch (java.io.IOException cannot) {
                say(Tone.PROBLEM, cannot.getMessage());
            }
        });
        primary(t("close"), onClose);
    }

    /**
     * Asks where to put it, then writes it there.
     *
     * <p>Returns the card to show, or null when the chooser was dismissed, in which case nothing happens and nothing
     * is said: cancelling is an answer, not an error.
     */
    public static SaveCard ask(javafx.stage.Window over, String what, String suggestedName,
                               Writing writing, java.util.concurrent.Executor worker, Runnable onClose) {
        return ask(over, what, suggestedName, "json", writing, worker, onClose);
    }

    /** @param ends what its name ends with, without the dot */
    public static SaveCard ask(javafx.stage.Window over, String what, String suggestedName, String ends,
                               Writing writing, java.util.concurrent.Executor worker, Runnable onClose) {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle(what);
        chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter(ends.toUpperCase(java.util.Locale.ROOT), "*." + ends));
        chooser.setInitialFileName(suggestedName);
        Path downloads = Path.of(System.getProperty("user.home"), "Downloads");
        if (Files.isDirectory(downloads)) {
            chooser.setInitialDirectory(downloads.toFile());
        }
        java.io.File chosen = chooser.showSaveDialog(over);
        return chosen == null ? null : new SaveCard(what, chosen.toPath(), writing, worker, onClose);
    }
}
