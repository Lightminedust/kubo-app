package com.kubo.ui;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.skin.VirtualFlow;

/**
 * Rows whose words wrap. A list asks a row how tall it is without saying how wide it will be, and keeps the answer when
 * its own width changes: left alone, the last lines of a long row are drawn over the row under it, and the end of the
 * list is not where the list thinks it is.
 */
public final class WrappedRows {

    /** Drawn this often without having reached its end, a list is left where it is. */
    private static final int TRIES = 6;

    private final ListView<?> list;
    /** True while the list is on its way to its last row: a burst of rows goes there once. */
    private boolean going;
    /** True when rows came while it was on its way: it goes there again. */
    private boolean more;

    private WrappedRows(ListView<?> list) {
        this.list = list;
    }

    /** How tall a row is, its graphic wrapped in so much room. */
    public static double height(ListCell<?> row, double room) {
        return Math.ceil(row.getGraphic().prefHeight(Math.max(80, room))) + row.snappedTopInset() + row.snappedBottomInset();
    }

    /** Has the rows of a list measured again each time it changes width. */
    public static void measure(ListView<?> list) {
        list.widthProperty().addListener((observable, before, width) -> list.refresh());
    }

    /** The same for a list read from its end, such as a log: a reader who is there stays there. */
    public static WrappedRows fromTheEnd(ListView<?> list) {
        WrappedRows rows = new WrappedRows(list);
        list.widthProperty().addListener((observable, before, width) -> {
            boolean end = rows.followed();
            list.refresh();
            if (end) {
                rows.toEnd();
            }
        });
        list.heightProperty().addListener((observable, before, height) -> {
            if (rows.followed()) {
                rows.toEnd();
            }
        });
        return rows;
    }

    /** Whether the reader is at the last row with nothing selected: what comes next is shown as it comes. */
    public boolean followed() {
        return going || list.getSelectionModel().isEmpty() && atTheEnd();
    }

    /** Goes to the last row, once the rows have wrapped and how tall they are is known. */
    public void toEnd() {
        more = true;
        if (!going) {
            going = true;
            Platform.runLater(() -> go(0));
        }
    }

    /** Again until it is there: how tall the last rows are is only sure once they have been drawn. */
    private void go(int tried) {
        more = false;
        settle();
        drawn(() -> {
            if (more) {
                go(0);
            } else if (!atTheEnd() && tried < TRIES) {
                go(tried + 1);
            } else {
                going = false;
            }
        });
    }

    private void settle() {
        int last = list.getItems().size() - 1;
        VirtualFlow<?> flow = flow();
        // Not shown yet: it goes to its end when it is given its width.
        if (last < 0 || flow == null || closed()) {
            return;
        }
        list.applyCss();
        list.layout();
        // Measures the last rows. Asked to stand there and nothing more, a list often stops a little before its end.
        flow.scrollToTop(last);
        // Zero when everything fits, and it is then read from its top.
        if (flow.getPosition() > 0) {
            flow.setPosition(1);
        }
    }

    /** JavaFX has forgotten the style of a window that was closed, and complains when it is asked for it. */
    private boolean closed() {
        Scene scene = list.getScene();
        return scene != null && scene.getWindow() != null && !scene.getWindow().isShowing();
    }

    /** Runs this after the next drawing of the window, at once when the list is in none. */
    private void drawn(Runnable then) {
        Scene scene = list.getScene();
        if (scene == null) {
            then.run();
            return;
        }
        scene.addPostLayoutPulseListener(new Runnable() {
            @Override
            public void run() {
                scene.removePostLayoutPulseListener(this);
                then.run();
            }
        });
        Platform.requestNextPulse();
    }

    /** Whether the whole of the last row is on the screen, as it was last drawn. */
    private boolean atTheEnd() {
        VirtualFlow<?> flow = flow();
        ListCell<?> last = flow == null || list.getItems().isEmpty() ? null : (ListCell<?>) flow.getLastVisibleCell();
        // A pixel or two: rows are put on whole pixels, and the sum of them is not.
        return last == null || last.getIndex() >= list.getItems().size() - 1
                && last.getLayoutY() + last.getHeight() <= flow.getHeight() + 2;
    }

    private VirtualFlow<?> flow() {
        return list.lookup(".virtual-flow") instanceof VirtualFlow<?> flow ? flow : null;
    }
}
