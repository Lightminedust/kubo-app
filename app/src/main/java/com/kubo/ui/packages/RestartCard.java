package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.model.packages.RestartNeeds;
import com.kubo.model.packages.ServiceRisk;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.animation.FadeTransition;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

/**
 * What is still running on libraries that were replaced under it, and the smallest thing that fixes each.
 *
 * <p>"Restart required" reads as "reboot this server", and on a machine serving traffic that is put off for
 * weeks. Almost always the honest answer is two services, and this is where it is said. The few that the
 * machine, or the way into it, stands on are kept apart and asked about one at a time; the kernel is kept apart
 * too, because no service restart replaces it.
 */
final class RestartCard extends KuboCard {

    /** How the card reaches the server. */
    interface Hands {

        /**
         * Restarts one systemd unit.
         *
         * @param done called on the UI thread with null on success, or what went wrong
         */
        void restart(String unit, Consumer<String> done);

        /** Reboots the whole machine, which is the only thing that changes a running kernel. */
        default void reboot(Consumer<String> done) {
            done.accept(t("this screen was opened without a way to reboot"));
        }
    }

    private final Hands hands;
    private final RestartNeeds needs;
    private final List<Row> rows = new ArrayList<>();
    private final VBox rebootBox = new VBox(10);
    private Button batch;
    private int left;

    RestartCard(RestartNeeds needs, Hands hands, Runnable onClose) {
        super(Glyph.Kind.RESTART, AMBER, t("what needs a restart"), "", onClose);
        this.hands = hands;
        this.needs = needs;
        this.left = needs.services().size();
        setPrefWidth(720);

        if (!needs.available()) {
            add(new VBox(10, locked(t("needrestart is not here"), t("needrestart is what answers this. without it kubo can "
                    + "only repeat what the system says, which is that a restart is due somewhere.")),
                    line(t("the tools card can add it, or: apt-get install needrestart"))));
        } else if (needs.settled()) {
            add(new HBox(10, Glyph.of(Glyph.Kind.CHECK, 16, GREEN), line(t("nothing runs on anything that was "
                    + "replaced"))));
        }

        if (!needs.kernelNote().isEmpty()) {
            add(kernelBlock());
        }

        List<String> ordinary = needs.services().stream().filter(ServiceRisk::safeToBatch).toList();
        List<String> careful = needs.services().stream().filter(unit -> !ServiceRisk.safeToBatch(unit)).toList();

        if (!careful.isEmpty()) {
            VBox list = new VBox(6);
            for (String unit : careful) {
                list.getChildren().add(keep(new Row(unit)));
            }
            section(t("one at a time  {0}", careful.size()), t("the machine, or your way into it, stands on each of these. "
                    + "they are asked about one by one and never part of restart all."), list);
        }
        if (!ordinary.isEmpty()) {
            section(t("restart these  {0}", ordinary.size()), t("each takes about a second and drops whatever that service "
                    + "was doing at that instant. a library replaced on disk is still the old one in memory until "
                    + "then."), grid(ordinary));
            batch = primary(t("restart all {0}", ordinary.size()), () -> runBatch(ordinary));
        }
        if (!needs.sessions().isEmpty()) {
            FlowPane sessions = new FlowPane(6, 6);
            for (String session : needs.sessions()) {
                sessions.getChildren().add(pill(session, GREY));
            }
            section(t("signed in sessions"), t("people's own sessions, in the same position. only they can end them; "
                    + "yours is one of them if you read this over ssh."), sessions);
        }
        countDown(0);
    }

    /** The kernel, kept apart, with the only thing that actually changes it. */
    private VBox kernelBlock() {
        Color colour = needs.needsReboot() ? RED : GREY;
        Label title = new Label(t("the kernel"));
        title.getStyleClass().add("ktile-title");
        HBox head = new HBox(10, Glyph.of(Glyph.Kind.SERVER, 15, colour), title);
        head.setAlignment(Pos.CENTER_LEFT);
        if (!needs.running().isBlank() && !needs.expected().isBlank()) {
            Label to = mono(needs.expected());
            to.setStyle("-fx-text-fill: " + hex(GREEN) + ";");
            head.getChildren().addAll(mono(needs.running()), line("→"), to);
        }
        VBox block = block(colour, head, line(needs.needsReboot() ? t("only a reboot runs the new one: no service "
                + "restart can") : t("their interfaces match: a reboot can wait for a moment that suits you")));
        if (needs.needsReboot()) {
            Button reboot = smallDanger(t("reboot the server"), this::askToReboot);
            rebootBox.setVisible(false);
            rebootBox.setManaged(false);
            block.getChildren().addAll(reboot, rebootBox);
        }
        return block;
    }

    /**
     * Rebooting is the one action here that ends every session on the machine, this one included, and takes it
     * away until it comes back. Its word is typed out.
     */
    private void askToReboot() {
        Button go = smallDanger(t("reboot it"), () -> {
            rebootBox.setVisible(false);
            rebootBox.setManaged(false);
            say(Tone.WORKING, t("asking the server to reboot: the connection drops, that is what is meant to happen"));
            hands.reboot(trouble -> {
                if (trouble != null) {
                    say(Tone.PROBLEM, trouble);
                }
            });
        });
        HBox row = new HBox(10, typedGuard(t("reboot"), go), go);
        row.setAlignment(Pos.BOTTOM_LEFT);
        rebootBox.getChildren().setAll(line(t("every session ends, this one too, and whatever it serves stops until "
                + "it is back")), row);
        rebootBox.getStyleClass().setAll("kdanger");
        rebootBox.setVisible(true);
        rebootBox.setManaged(true);
    }

    /** Two columns: one long thin list left a wide empty half beside it. */
    private GridPane grid(List<String> units) {
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(6);
        for (int column = 0; column < 2; column++) {
            ColumnConstraints width = new ColumnConstraints();
            width.setPercentWidth(50);
            grid.getColumnConstraints().add(width);
        }
        for (int i = 0; i < units.size(); i++) {
            grid.add(keep(new Row(units.get(i))), i % 2, i / 2);
        }
        return grid;
    }

    private HBox keep(Row row) {
        rows.add(row);
        return row.node;
    }

    /**
     * Restarts the ordinary ones one after another rather than all at once: a server asked to restart fifteen
     * services in parallel is doing fifteen things at once for no reason.
     */
    private void runBatch(List<String> units) {
        batch.setDisable(true);
        Deque<String> queue = new ArrayDeque<>(units);
        say(Tone.WORKING, t("restarting {0}, one after another", units.size()));
        next(queue, units.size(), 0);
    }

    private void next(Deque<String> queue, int total, int failed) {
        String unit = queue.poll();
        if (unit == null) {
            if (failed == 0) {
                say(Tone.DONE, t("all {0} restarted", total));
            } else {
                say(Tone.PROBLEM, t("{0} restarted, {1} refused: their rows say which", total - failed, failed));
            }
            batch.setDisable(false);
            return;
        }
        Row row = rows.stream().filter(each -> each.unit.equals(unit)).findFirst().orElse(null);
        if (row == null || row.done) {
            next(queue, total, failed);
            return;
        }
        row.working();
        hands.restart(unit, trouble -> {
            row.finished(trouble);
            if (trouble == null) {
                countDown(1);
            }
            next(queue, total, trouble == null ? failed : failed + 1);
        });
    }

    private void countDown(int by) {
        left -= by;
        List<String> parts = new ArrayList<>();
        if (!needs.services().isEmpty()) {
            parts.add(left == 0 ? t("all restarted") : (left == 1 ? t("1 service left") : t("{0} services left", left)));
        }
        if (needs.needsReboot()) {
            parts.add(t("a new kernel waits for a reboot"));
        }
        if (!needs.available()) {
            parts.add(t("needrestart would say which services"));
        }
        setSubtitle(parts.isEmpty() ? t("nothing waits for a restart") : String.join("  ·  ", parts));
    }

    /** One service, its risk, and its button. */
    private final class Row {

        private final String unit;
        private final HBox node;
        private final Label state = new Label();
        private final Button button;
        private boolean done;
        private boolean confirming;

        Row(String unit) {
            this.unit = unit;
            ServiceRisk risk = ServiceRisk.of(unit);
            Label name = mono(unit);
            name.setMinWidth(0);
            HBox.setHgrow(name, Priority.ALWAYS);
            name.setMaxWidth(Double.MAX_VALUE);
            state.getStyleClass().add("ktile-line");
            state.setMinWidth(Region.USE_PREF_SIZE);
            button = smallQuiet(t("restart"), () -> { });
            button.setOnAction(event -> {
                if (risk.asks() && !confirming) {
                    confirming = true;
                    button.setText(t("restart it anyway"));
                    button.getStyleClass().setAll("button", "ksmall-primary", "ksmall-danger");
                    say(Tone.PROBLEM, lower(risk.warning()));
                    return;
                }
                working();
                hands.restart(unit, trouble -> {
                    finished(trouble);
                    if (trouble == null) {
                        countDown(1);
                    }
                });
            });
            Color colour = risk.asks() ? AMBER : CYAN;
            node = new HBox(10, Glyph.of(Glyph.Kind.RESTART, 13, colour), name, state, button);
            node.setAlignment(Pos.CENTER_LEFT);
            node.getStyleClass().add("krow");
            node.setStyle("-fx-padding: 5 8 5 8; -fx-background-color: rgba(255, 255, 255, 0.02);");
            if (risk.asks()) {
                state.setText(risk.badge());
                state.setStyle("-fx-text-fill: " + hex(AMBER) + ";");
            }
        }

        void working() {
            button.setDisable(true);
            state.setStyle("");
            state.setText(t("restarting…"));
        }

        void finished(String trouble) {
            done = trouble == null;
            state.setText(trouble == null ? t("restarted") : t("refused"));
            state.setStyle("-fx-text-fill: " + hex(trouble == null ? GREEN : RED) + ";");
            button.setDisable(trouble == null);
            if (trouble == null) {
                // Settled, so it stops competing for attention with the ones that are not.
                FadeTransition fade = new FadeTransition(Duration.millis(600), node);
                fade.setToValue(0.45);
                fade.play();
            } else {
                say(Tone.PROBLEM, trouble);
            }
        }
    }

    /** Only for the previews: one unit shown as already restarted. */
    void markForPreview(String unit) {
        rows.stream().filter(row -> row.unit.equals(unit)).findFirst()
                .ifPresent(row -> {
                    row.finished(null);
                    countDown(1);
                });
    }

    private static String lower(String text) {
        return text == null || text.isEmpty() ? "" : Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }
}
