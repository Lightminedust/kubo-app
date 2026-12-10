package com.kubo.ui.scope;

import com.kubo.connection.ssh.LinkLoss;
import com.kubo.i18n.Words;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import static com.kubo.i18n.Words.t;

/**
 * What the screen turns into when the session ends without anybody leaving it: this computer, the server, and the
 * line between them broken where it broke. Closed by the server, gone silent, or cut on the way; with this computer
 * asleep in the meantime when it was. Along the bottom, the last answer and the moment the loss was seen.
 *
 * <p>It stays until it is left, the way a screen saver does, and it has one way out: back to the connection page.
 */
public final class LostView extends StackPane {

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final Label where = new Label();
    private final Label said = new Label();
    private final Picture picture = new Picture();

    public LostView(Runnable back) {
        getStyleClass().add("reading-overlay");
        Label mark = new Label(t("disconnected"));
        mark.getStyleClass().add("reading-mark");
        where.getStyleClass().add("bash-host");
        HBox head = new HBox(10, mark, where);
        head.setAlignment(Pos.CENTER_LEFT);
        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        said.getStyleClass().add("home-muted");
        said.setWrapText(true);
        said.setMaxWidth(720);
        Button leave = new Button(t("back to connection"));
        leave.getStyleClass().add("kprimary");
        leave.setStyle("-k-accent: #ff2d55;");
        leave.setDefaultButton(true);
        leave.setOnAction(event -> back.run());
        HBox buttons = new HBox(leave);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        picture.setPrefWidth(760);
        VBox block = new VBox(12, head, rule, picture, said, buttons);
        block.getStyleClass().add("reading-block");
        block.setPadding(new Insets(18, 22, 18, 22));
        block.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        getChildren().add(block);
        setVisible(false);
    }

    /** Shows how the session with {@code who} ended. */
    public void show(String who, LinkLoss loss) {
        where.setText(who);
        said.setText(loss.said().isEmpty() ? "" : loss.said());
        said.setVisible(!loss.said().isEmpty());
        said.setManaged(!loss.said().isEmpty());
        picture.show(who, loss);
        setVisible(true);
    }

    /** Only for the previews: the travellers stopped. */
    void freeze(double seconds) {
        picture.freeze(seconds);
    }

    private static String clock(Instant at) {
        return CLOCK.format(at.atZone(ZoneId.systemDefault()));
    }

    private static String length(Duration span) {
        long seconds = Math.max(0, span.toSeconds());
        if (seconds < 60) {
            return seconds + " s";
        }
        if (seconds < 3600) {
            return seconds / 60 + " min";
        }
        return seconds / 3600 + " h " + (seconds % 3600) / 60;
    }

    /** The drawing: this computer, the line, the server, and the time along the bottom. */
    private static final class Picture extends Flow {

        private String who = "";
        private LinkLoss loss;

        Picture() {
            super(236);
        }

        void show(String server, LinkLoss lost) {
            who = server == null ? "" : server;
            loss = lost;
            paint();
        }

        @Override
        protected void paint(GraphicsContext gc, double w, double h, double t) {
            if (loss == null) {
                return;
            }
            double mid = 88;
            double laptopX = 74;
            double serverW = 210;
            double serverX = w - serverW - 28;
            boolean asleep = loss.slept().isPresent();
            Color red = KuboCard.RED;
            Color amber = KuboCard.AMBER;

            // This computer, dimmed when it slept.
            sign(gc, Glyph.Kind.LAPTOP, laptopX - 20, mid - 20, 40, asleep ? QUIET : KuboCard.CYAN);
            centred(gc, t("this computer"), laptopX, mid + 34, MUTED);
            if (asleep) {
                tag(gc, laptopX - 34, mid - 42, amber, Glyph.Kind.CLOCK, Words.context("link", "asleep"));
            }

            // The server, red when it is the one that closed the door.
            Color serverColour = loss.cause() == LinkLoss.Cause.CLOSED ? red : QUIET;
            box(gc, serverX, mid - 30, serverW, 60, serverColour, fit(who, serverW - 40, 7.6), "ssh");
            sign(gc, Glyph.Kind.SERVER, serverX + 8, mid - 24, 14, serverColour);

            // The line between them, broken where it broke.
            double from = laptopX + 40;
            double to = serverX;
            double length = to - from;
            switch (loss.cause()) {
                case CLOSED -> {
                    path(gc, from, mid, to - 16, mid, MUTED, true, t, 0);
                    stop(gc, to - 12, mid, red);
                    centred(gc, Words.context("link", "closed by the server"), to - 12 - 60, mid - 22, red);
                }
                case SILENT -> {
                    double gapFrom = from + length * 0.42;
                    double gapTo = from + length * 0.72;
                    path(gc, from, mid, gapFrom, mid, amber, true, t, 0);
                    gc.setStroke(QUIET.deriveColor(0, 1, 1, 0.4));
                    gc.setLineWidth(1);
                    gc.setLineDashes(2, 6);
                    gc.strokeLine(gapFrom, mid, to, mid);
                    gc.setLineDashes();
                    // What goes out into the silence fades and never comes back.
                    for (int i = 0; i < 3; i++) {
                        double k = ((t * 0.3 + i / 3.0) % 1 + 1) % 1;
                        double x = gapFrom + (gapTo - gapFrom) * k;
                        spark(gc, Math.max(gapFrom, x - 26), mid, x, mid, amber.deriveColor(0, 1, 1, 1 - k));
                    }
                    centred(gc, Words.context("link", "no answer"), (gapFrom + gapTo) / 2, mid - 22, amber);
                }
                case CUT -> {
                    double at = from + length * 0.5;
                    path(gc, from, mid, at - 14, mid - 3, MUTED, false, t, 0);
                    path(gc, at + 14, mid + 3, to, mid, MUTED, false, t, 0);
                    stop(gc, at, mid, red);
                    centred(gc, Words.context("link", "connection cut"), at, mid - 22, red);
                }
                case UNKNOWN -> {
                    double at = from + length * 0.5;
                    proposed(gc, from, mid, to, mid, QUIET);
                    stop(gc, at, mid, red);
                    centred(gc, Words.context("link", "lost"), at, mid - 22, red);
                }
            }

            // The time: the last answer, the sleep if there was one, the moment the loss was seen.
            double lineY = h - 52;
            double left = 40;
            double right = w - 40;
            gc.setStroke(Color.web("#262633"));
            gc.setLineWidth(1);
            gc.strokeLine(left, lineY, right, lineY);
            Instant last = loss.lastAnswer();
            Instant seen = loss.noticed();
            if (last == null || !seen.isAfter(last)) {
                mark(gc, (left + right) / 2, lineY, red, Words.context("link", "lost") + "  " + clock(seen));
                return;
            }
            double span = Duration.between(last, seen).toMillis();
            gc.setStroke(red.deriveColor(0, 1, 1, 0.35));
            gc.strokeLine(left, lineY, right, lineY);
            loss.slept().ifPresent(sleep -> {
                double a = left + (right - left) * Math.max(0, Duration.between(last, sleep.from()).toMillis()
                        / span);
                double b = left + (right - left) * Math.min(1, Duration.between(last, sleep.until()).toMillis()
                        / span);
                gc.setStroke(amber);
                gc.setLineWidth(3);
                gc.strokeLine(a, lineY, Math.max(a + 2, b), lineY);
                gc.setLineWidth(1);
                centred(gc, Words.context("link", "asleep") + "  " + clock(sleep.from()) + " → "
                        + clock(sleep.until()), (a + b) / 2, lineY - 14, amber);
            });
            mark(gc, left, lineY, KuboCard.GREEN, Words.context("link", "last answer") + "  " + clock(last));
            mark(gc, right, lineY, red, Words.context("link", "lost") + "  " + clock(seen));
            if (loss.slept().isEmpty()) {
                centred(gc, length(Duration.between(last, seen)), (left + right) / 2, lineY - 14, MUTED);
            }
        }

        /** A dot on the time line and its words under it, kept inside the drawing. */
        private void mark(GraphicsContext gc, double x, double y, Color colour, String words) {
            gc.setFill(colour);
            gc.fillOval(x - 3.5, y - 3.5, 7, 7);
            double width = words.length() * 6.4;
            double at = Math.max(16 + width / 2, Math.min(getWidth() - 16 - width / 2, x));
            centred(gc, words, at, y + 18, colour);
        }

        private static void centred(GraphicsContext gc, String words, double x, double y, Color colour) {
            gc.setFont(SMALL);
            gc.setFill(colour);
            gc.setTextAlign(TextAlignment.CENTER);
            gc.fillText(words, x, y);
            gc.setTextAlign(TextAlignment.LEFT);
        }
    }
}
