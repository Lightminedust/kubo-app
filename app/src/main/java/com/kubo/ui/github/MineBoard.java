package com.kubo.ui.github;

import static com.kubo.i18n.Words.t;

import com.kubo.github.Git;
import com.kubo.github.GitHubService;
import com.kubo.ui.Fibers;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The account's repositories on GitHub on the left, the server on the right, and a line from each repository to the
 * folder that holds it on the server. A repository with no line is not on the server, and says so with the way to
 * bring it there.
 */
final class MineBoard extends Flow {

    /** What a click asks for. */
    interface Hands {
        void pick(GitHubService.Repository repository);

        void open(String path);

        void clone(GitHubService.Repository repository);
    }

    private static final double HEAD = 34;
    private static final double ROW = 50;
    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 12.5);
    private static final Color RULE = Color.web("#24242f");

    private record Hit(double x0, double y0, double x1, double y1, Runnable act) {
        boolean holds(double x, double y) {
            return x >= x0 && x <= x1 && y >= y0 && y <= y1;
        }
    }

    private List<GitHubService.Repository> shown = List.of();
    private List<Git.Summary> server = List.of();
    private String picked = "";
    private boolean searched;
    private Hands hands;
    private final List<Hit> hits = new ArrayList<>();
    private double offset;
    private double pointerX = -1;
    private double pointerY = -1;

    MineBoard() {
        super(200, false);
        getStyleClass().remove("kdiagram");
        setMinSize(0, 0);
        setOnMouseMoved(event -> {
            pointerX = event.getX();
            pointerY = event.getY();
            setCursor(hitAt(pointerX, pointerY) == null ? Cursor.DEFAULT : Cursor.HAND);
            paint();
        });
        setOnMouseExited(event -> {
            pointerX = -1;
            pointerY = -1;
            paint();
        });
        setOnScroll(event -> {
            scrollTo(offset - event.getDeltaY());
            event.consume();
            paint();
        });
        setOnMouseClicked(event -> {
            Hit hit = hitAt(event.getX(), event.getY());
            if (hit != null) {
                hit.act().run();
            }
        });
    }

    void setHands(Hands hands) {
        this.hands = hands;
    }

    /** @param searched false while the server has not been looked through: "not on the server" is not known yet */
    void show(List<GitHubService.Repository> shown, List<Git.Summary> server, String picked, boolean searched) {
        this.shown = List.copyOf(shown);
        this.server = List.copyOf(server);
        this.picked = picked == null ? "" : picked;
        this.searched = searched;
        scrollTo(offset);
        paint();
    }

    private void scrollTo(double wanted) {
        offset = Fibers.clamp(wanted, 0, Math.max(0, HEAD + shown.size() * ROW + 12 - getHeight()));
    }

    @Override
    protected void layoutChildren() {
        scrollTo(offset);
        super.layoutChildren();
    }

    private Hit hitAt(double x, double y) {
        for (Hit hit : List.copyOf(hits)) {
            if (hit.holds(x, y)) {
                return hit;
            }
        }
        return null;
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        hits.clear();
        double serverX = Math.max(w * 0.6, w - 300);
        sign(gc, Glyph.Kind.GLOBE, 6, 6, 14, Heart.ICE);
        write(gc, "github", 26, 13, MUTED, SMALL);
        sign(gc, Glyph.Kind.SERVER, serverX, 6, 14, Heart.ROSE);
        write(gc, t("this server"), serverX + 20, 13, MUTED, SMALL);
        gc.setStroke(RULE);
        gc.setLineWidth(1);
        gc.strokeLine(0, HEAD - 6.5, w, HEAD - 6.5);
        // The server's edge: every line ends on it.
        gc.setStroke(Heart.ROSE.deriveColor(0, 1, 1, 0.35));
        gc.strokeLine(serverX - 14.5, HEAD, serverX - 14.5, h);

        gc.save();
        gc.beginPath();
        gc.rect(0, HEAD, w, h - HEAD);
        gc.closePath();
        gc.clip();
        for (int i = 0; i < shown.size(); i++) {
            double y = HEAD + i * ROW + ROW / 2 - offset;
            if (y > HEAD - ROW && y < h + ROW) {
                row(gc, shown.get(i), y, w, serverX);
            }
        }
        gc.restore();
    }

    private void row(GraphicsContext gc, GitHubService.Repository one, double y, double w, double serverX) {
        boolean chosen = one.name().equals(picked);
        Hit row = new Hit(0, y - ROW / 2 + 2, serverX - 22, y + ROW / 2 - 2, () -> hands.pick(one));
        boolean hot = row.holds(pointerX, pointerY);
        if (chosen || hot) {
            gc.setFill(Color.rgb(255, 255, 255, chosen ? 0.045 : 0.022));
            gc.fillRect(0, y - ROW / 2 + 2, w - 8, ROW - 4);
        }
        Color colour = one.archived() ? KuboCard.GREY : one.privateRepository() ? Heart.LILAC : Heart.ICE;
        sign(gc, one.privateRepository() ? Glyph.Kind.LOCK : Glyph.Kind.GLOBE, 8, y - 8, 15, colour);
        double x = 34;
        double room = serverX - x - 140;
        write(gc, fit(one.name(), NAME, room), x, y - 8, chosen || hot ? Color.WHITE : TEXT, NAME);
        List<String> under = new ArrayList<>();
        if (!one.language().isBlank()) {
            under.add(one.language().toLowerCase(Locale.ROOT));
        }
        under.add(t("pushed {0}", Git.age(one.pushed(), Instant.now())));
        if (one.archived()) {
            under.add(t("archived"));
        }
        write(gc, fit(String.join("  ·  ", under), SMALL, room + 100), x, y + 9, QUIET, SMALL);

        List<Git.Summary> here = server.stream().filter(summary -> summary.github().equalsIgnoreCase(one.name()))
                .toList();
        double from = x + Math.min(room, width(one.name(), NAME)) + 12;
        if (!here.isEmpty()) {
            // A line to each folder that holds it.
            for (int i = 0; i < here.size() && i < 2; i++) {
                Git.Summary folder = here.get(i);
                double at = y + (i - (Math.min(2, here.size()) - 1) / 2.0) * 16;
                Color state = GitHubScope.colour(folder.state());
                gc.setStroke(state.deriveColor(0, 1, 1, 0.7));
                gc.setLineWidth(1);
                gc.beginPath();
                gc.moveTo(from, y - 8);
                gc.bezierCurveTo(serverX - 60, y - 8, serverX - 50, at, serverX - 18, at);
                gc.stroke();
                gc.setFill(WELL);
                gc.fillOval(serverX - 18, at - 3.5, 7, 7);
                gc.strokeOval(serverX - 17.5, at - 3, 6, 6);
                String path = fit(folder.path(), SMALL, w - serverX - 16);
                double wide = width(path, SMALL);
                Hit open = new Hit(serverX - 4, at - 9, serverX + wide + 4, at + 9, () -> hands.open(folder.path()));
                boolean lit = open.holds(pointerX, pointerY);
                write(gc, path, serverX, at, lit ? Color.WHITE : TEXT, SMALL);
                if (lit) {
                    gc.setStroke(state);
                    gc.strokeLine(serverX, at + 8.5, serverX + wide, at + 8.5);
                }
                hits.add(open);
            }
            if (here.size() > 2) {
                write(gc, t("+{0} more", here.size() - 2), serverX, y + 22, QUIET, SMALL);
            }
        } else if (searched) {
            gc.setStroke(QUIET);
            gc.setLineWidth(1);
            gc.setLineDashes(2, 4);
            gc.strokeLine(from, Math.round(y - 8) + 0.5, serverX - 22, Math.round(y - 8) + 0.5);
            gc.setLineDashes();
            String words = t("not on the server");
            write(gc, words, serverX, y - 8, QUIET, SMALL);
            String verb = t("clone");
            double vx = serverX;
            double wide = width(verb, SMALL);
            Hit clone = new Hit(vx - 4, y + 1, vx + wide + 4, y + 19, () -> hands.clone(one));
            boolean lit = clone.holds(pointerX, pointerY);
            write(gc, verb, vx, y + 9, lit ? KuboCard.GREEN : MUTED, SMALL);
            gc.setStroke(lit ? KuboCard.GREEN : RULE);
            gc.strokeLine(vx, y + 17.5, vx + wide, y + 17.5);
            hits.add(clone);
        }
        hits.add(row);
    }

    private static void write(GraphicsContext gc, String words, double x, double y, Color colour, Font font) {
        gc.setFont(font);
        gc.setFill(colour);
        gc.fillText(words, x, y);
    }
}
