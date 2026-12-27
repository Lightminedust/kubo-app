package com.kubo.ui.kubernetes;

import static com.kubo.i18n.Words.t;

import com.kubo.kubernetes.KubeLog;
import com.kubo.model.shell.LogLine;
import com.kubo.ui.LogLines;
import com.kubo.ui.Parts;
import com.kubo.ui.ScreenFrame;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/** What one pod, or every pod of one workload, writes: what is new comes in under what was read. */
final class PodLogs extends VBox {

    private final LogLines lines = new LogLines(5000);
    private final StackPane place = new StackPane(lines);
    private final Button now;
    private final Button before;
    private final Button trouble;
    private boolean onlyTrouble;
    private boolean several;
    private Instant last;

    /** @param onRun called with true for what was written before the last end, false for what is written now */
    PodLogs(java.util.function.Consumer<Boolean> onRun) {
        super(10);
        now = ScreenFrame.action(t("this run"), () -> onRun.accept(false));
        before = ScreenFrame.action(t("the run before"), () -> onRun.accept(true));
        trouble = ScreenFrame.action(t("only what is wrong"), this::flip);
        HBox bar = new HBox(16, now, before, ScreenFrame.separator(), trouble);
        bar.setPadding(new Insets(2, 0, 0, 0));
        VBox.setVgrow(place, Priority.ALWAYS);
        getChildren().addAll(bar, place);
        setMinSize(0, 0);
    }

    private void flip() {
        onlyTrouble = !onlyTrouble;
        Parts.lit(trouble, onlyTrouble);
        lines.setStyleFilter(onlyTrouble ? Set.of(LogLine.of("error").styleClass(), LogLine.of("warning").styleClass())
                : Set.of());
    }

    /**
     * Nothing read yet.
     *
     * @param several whether more than one pod writes here: each line then says which
     */
    void clear(boolean several, boolean previous, boolean ended, javafx.scene.Node waiting) {
        this.several = several;
        last = null;
        lines.clearLines();
        Parts.lit(now, !previous);
        Parts.lit(before, previous);
        before.setDisable(!ended);
        place.getChildren().setAll(waiting);
    }

    void add(List<KubeLog.Line> read) {
        place.getChildren().setAll(lines);
        for (KubeLog.Line one : read) {
            if (one.when() != null && (last == null || one.when().isAfter(last))) {
                last = one.when();
            }
            String who = !several || one.pod().isEmpty() ? "" : one.pod().substring(one.pod().lastIndexOf('-') + 1)
                    + "  ";
            lines.appendLog(LogLine.of(who + one.text()));
        }
        if (lines.total() == 0) {
            place.getChildren().setAll(Parts.muted(t("it wrote nothing")));
        }
    }

    void failed(String why) {
        place.getChildren().setAll(Parts.muted(Parts.lower(why)));
    }

    /** The time of the last line read, to ask only for what came after. */
    Instant last() {
        return last;
    }

    void filter(String text) {
        lines.setFilter(text);
    }
}
