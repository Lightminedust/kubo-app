package com.kubo.ui.files;

import com.kubo.model.files.RemoteEntry;
import javafx.scene.Parent;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** The files window, for the tests: its tree is drawn, not written in labels. */
public final class FilesDriver {

    private FilesDriver() {
    }

    /** The folders open in it that the server did not answer about. */
    public static List<String> unread(Parent window) {
        BranchCanvas canvas = (BranchCanvas) ScreenDriver.find(window, "BranchCanvas");
        return canvas == null ? List.of() : canvas.missed();
    }

    /** Opens the tree down to a folder, which ends up picked. */
    public static void go(Parent window, String folder) {
        ((FilesView) ScreenDriver.find(window, "FilesView")).reveal(folder, true);
    }

    /** Sends a file of this computer into a folder of the server, as one dropped on it is. */
    public static void send(Parent window, Path file, String folder) {
        panel(window).upload(List.of(file), RemoteEntry.folder(folder));
    }

    /** Fetches a file of the server into a folder of this computer. */
    public static void fetch(Parent window, RemoteEntry file, Path folder) {
        panel(window).download(file, folder);
    }

    /** Where the last transfer stands, how far it went, and what it says. */
    public static String transfer(Parent window) {
        try {
            Transfer last = null;
            for (Object one : ((Map<?, ?>) ScreenDriver.fieldOf(panel(window), "transfers")).keySet()) {
                last = (Transfer) one;
            }
            return last == null ? "" : last.state + " " + last.sent + " " + last.statusText();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static TransferPanel panel(Parent window) {
        try {
            return (TransferPanel) ScreenDriver.fieldOf(ScreenDriver.find(window, "FilesView"), "transfers");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The folder picked, and what the window says it weighs. */
    public static String size(Parent window) {
        FilesView view = (FilesView) ScreenDriver.find(window, "FilesView");
        try {
            Object details = ScreenDriver.fieldOf(view, "details");
            return view.canvas().selectedEntry().path() + " "
                    + ((javafx.scene.control.Label) ScreenDriver.fieldOf(details, "sizeValue")).getText();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
