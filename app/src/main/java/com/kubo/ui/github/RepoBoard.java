package com.kubo.ui.github;

import static com.kubo.i18n.Words.t;

import com.kubo.github.Git;
import com.kubo.ui.Fibers;
import com.kubo.ui.Flow;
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

/**
 * The repositories of the server, each one a small fork: the line of GitHub above, the server's below, what waits on
 * either side as beads on its line and what was never committed hanging off the server's end. Beside it, what the
 * repository needs in words and the one thing to do about it. The counts on top are also the filters.
 */
final class RepoBoard extends Flow {

    /** What a click asks for. */
    interface Hands {
        void pick(Git.Summary summary);

        void pull(Git.Summary summary);

        /** @param which "behind", "changed", "ahead" or "all" */
        void only(String which);
    }

    private static final double HEAD = 40;
    private static final double ROW = 52;
    private static final double TRACK = 96;
    private static final int BEADS = 4;
    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 12.5);
    private static final Color RULE = Color.web("#24242f");

    private record Hit(double x0, double y0, double x1, double y1, Runnable act) {
        boolean holds(double x, double y) {
            return x >= x0 && x <= x1 && y >= y0 && y <= y1;
        }
    }

    private List<Git.Summary> shown = List.of();
    private List<Git.Summary> all = List.of();
    private String picked = "";
    private String only = "all";
    private String me = "";
    private Hands hands;
    private final List<Hit> hits = new ArrayList<>();
    private double offset;
    private double pointerX = -1;
    private double pointerY = -1;

    RepoBoard() {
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

    /**
     * @param all   every repository found, for the counts
     * @param shown the ones the filters let through
     */
    void show(List<Git.Summary> all, List<Git.Summary> shown, String picked, String only, String me) {
        this.all = List.copyOf(all);
        this.shown = List.copyOf(shown);
        this.picked = picked == null ? "" : picked;
        this.only = only;
        this.me = me == null ? "" : me;
        scrollTo(offset);
        paint();
    }

    /** Brings the picked repository into sight. */
    void reveal(String path) {
        for (int i = 0; i < shown.size(); i++) {
            if (shown.get(i).path().equals(path)) {
                double top = HEAD + i * ROW;
                if (top < offset + HEAD || top + ROW > offset + getHeight()) {
                    scrollTo(top - HEAD - ROW);
                }
            }
        }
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
        head(gc, w);
        gc.save();
        gc.beginPath();
        gc.rect(0, HEAD, w, h - HEAD);
        gc.closePath();
        gc.clip();
        for (int i = 0; i < shown.size(); i++) {
            double y = HEAD + i * ROW + ROW / 2 - offset;
            if (y < HEAD - ROW || y > h + ROW) {
                continue;
            }
            row(gc, shown.get(i), y, w);
        }
        if (shown.isEmpty() && !all.isEmpty()) {
            write(gc, t("nothing matches"), 8, HEAD + 20, QUIET, SMALL);
        }
        gc.restore();
        double content = HEAD + shown.size() * ROW + 12;
        if (content > h + 1) {
            double track = h - HEAD;
            double size = Math.max(24, track * track / (content - HEAD));
            gc.setFill(Color.web("#262633"));
            gc.fillRect(w - 4, HEAD + (track - size) * Math.min(1, offset / Math.max(1, content - h)), 4, size);
        }
    }

    /** The counts, each one a filter. */
    private void head(GraphicsContext gc, double w) {
        long behind = all.stream().filter(one -> one.behind() > 0).count();
        long changed = all.stream().filter(one -> one.changes() > 0).count();
        long ahead = all.stream().filter(one -> one.ahead() > 0).count();
        double x = 6;
        x = count(gc, x, behind, t("to pull"), Heart.ICE, "behind");
        x = count(gc, x, changed, t("changed here"), KuboCard.AMBER, "changed");
        x = count(gc, x, ahead, t("not pushed"), Heart.LILAC, "ahead");
        count(gc, x, all.size(), all.size() == 1 ? t("repository") : t("repositories"), TEXT, "all");
        gc.setStroke(RULE);
        gc.setLineWidth(1);
        gc.strokeLine(0, HEAD - 6.5, w, HEAD - 6.5);
    }

    private double count(GraphicsContext gc, double x, long number, String words, Color colour, String which) {
        boolean lit = only.equals(which);
        String figure = String.valueOf(number);
        Font big = Font.font("Consolas", FontWeight.BOLD, 15);
        double wide = width(figure, big) + 8 + width(words, SMALL);
        Hit hit = new Hit(x - 4, 4, x + wide + 4, 30, () -> hands.only(which));
        boolean hot = hit.holds(pointerX, pointerY);
        Color ink = number == 0 ? QUIET : colour;
        write(gc, figure, x, 16, ink, big);
        write(gc, words, x + width(figure, big) + 8, 17, lit || hot ? TEXT : MUTED, SMALL);
        if (lit) {
            gc.setStroke(ink == QUIET ? MUTED : ink);
            gc.setLineWidth(1);
            gc.strokeLine(x, 29.5, x + wide, 29.5);
        }
        hits.add(hit);
        return x + wide + 26;
    }

    private void row(GraphicsContext gc, Git.Summary one, double y, double w) {
        boolean chosen = one.path().equals(picked);
        Hit row = new Hit(0, y - ROW / 2 + 2, w - 8, y + ROW / 2 - 2, () -> hands.pick(one));
        boolean hot = row.holds(pointerX, pointerY);
        if (chosen || hot) {
            gc.setFill(Color.rgb(255, 255, 255, chosen ? 0.045 : 0.022));
            gc.fillRect(0, y - ROW / 2 + 2, w - 8, ROW - 4);
        }
        if (chosen) {
            gc.setFill(GitHubScope.colour(one.state()));
            gc.fillRect(0, y - ROW / 2 + 6, 2, ROW - 12);
        }
        track(gc, one, y);

        double x = TRACK + 14;
        boolean narrow = w < 640;
        double branchX = Math.max(x + 140, w * (narrow ? 0.42 : 0.46));
        double stateX = branchX + (narrow ? 92 : 108);
        double ageRight = w - 16;
        // In a narrow window what the repository needs wins over how old its last commit is.
        String age = narrow || one.last() == null ? "" : Git.age(one.last(), Instant.now());
        double ageX = ageRight - width(age, SMALL);
        write(gc, fit(one.name(), NAME, branchX - x - 12), x, y - 8, chosen || hot ? Color.WHITE : TEXT, NAME);
        boolean other = !me.isEmpty() && !one.owner().isEmpty() && !one.owner().equals(me);
        write(gc, fit(one.path() + (other ? "  ·  " + one.owner() : ""), SMALL, branchX - x - 12), x, y + 9, QUIET,
                SMALL);
        String branch = one.branch().isEmpty() ? t("detached") : one.branch();
        write(gc, fit(branch, SMALL, stateX - branchX - 10), branchX, y, one.branch().isEmpty() ? KuboCard.AMBER
                : MUTED, SMALL);

        // What it needs, and the one thing to do about it.
        Color colour = GitHubScope.colour(one.state());
        String said = switch (one.state()) {
            case CONFLICT -> t("{0} in conflict", one.conflicts());
            case CHANGED -> one.changes() == 1 ? t("1 file changed") : t("{0} files changed", one.changes());
            case BEHIND -> one.behind() == 1 ? t("1 to pull") : t("{0} to pull", one.behind());
            case AHEAD -> one.ahead() == 1 ? t("1 not pushed") : t("{0} not pushed", one.ahead());
            case ALONE -> t("follows nothing");
            case CLEAN -> t("up to date");
        };
        double room = ageX - stateX - 14;
        String words = fit(said, SMALL, room);
        write(gc, words, stateX, y - 7, colour == KuboCard.GREEN ? MUTED : colour, SMALL);
        String verb = one.state() == Git.State.BEHIND ? t("pull") : one.state() == Git.State.CHANGED
                || one.state() == Git.State.CONFLICT ? t("look") : "";
        if (!verb.isEmpty() && width(verb, SMALL) < room) {
            Runnable act = one.state() == Git.State.BEHIND ? () -> hands.pull(one) : () -> hands.pick(one);
            verb(gc, verb, stateX, y + 9, colour, act);
        }
        write(gc, age, ageX, y, QUIET, SMALL);
        hits.add(row);
    }

    /** The small fork: GitHub above, the server below. */
    private static void track(GraphicsContext gc, Git.Summary one, double y) {
        double start = 12;
        double fork = 34;
        double end = TRACK - 6;
        double up = y - 9;
        double down = y + 9;
        boolean follows = !one.upstream().isEmpty();
        gc.setLineWidth(1);
        gc.setStroke(QUIET);
        gc.strokeLine(start, y, fork, y);
        // GitHub.
        gc.setStroke((follows ? one.behind() > 0 ? Heart.ICE : Heart.ICE.deriveColor(0, 1, 1, 0.45) : QUIET));
        if (!follows) {
            gc.setLineDashes(2, 3);
        }
        curve(gc, fork, y, fork + 12, up);
        gc.strokeLine(fork + 12, up, follows ? end : fork + 26, up);
        gc.setLineDashes();
        if (!follows) {
            stop(gc, fork + 30, up, QUIET);
        }
        for (int i = 0; i < Math.min(BEADS, one.behind()); i++) {
            bead(gc, fork + 20 + i * 11, up, Heart.ICE);
        }
        // The server.
        Color local = one.ahead() > 0 ? Heart.LILAC : Heart.ROSE.deriveColor(0, 1, 1, 0.7);
        gc.setStroke(local);
        curve(gc, fork, y, fork + 12, down);
        double tip = fork + 14 + Math.min(BEADS, one.ahead()) * 11;
        gc.strokeLine(fork + 12, down, Math.max(tip, fork + 22), down);
        for (int i = 0; i < Math.min(BEADS, one.ahead()); i++) {
            bead(gc, fork + 20 + i * 11, down, Heart.LILAC);
        }
        if (one.changes() > 0) {
            Color loose = one.conflicts() > 0 ? KuboCard.RED : KuboCard.AMBER;
            gc.setStroke(loose);
            gc.setLineDashes(2, 3);
            gc.strokeLine(Math.max(tip, fork + 22), down, end, down);
            gc.setLineDashes();
            gc.setFill(WELL);
            gc.fillOval(end - 3, down - 3, 6, 6);
            gc.strokeOval(end - 2.5, down - 2.5, 5, 5);
        }
        gc.setFill(QUIET);
        gc.fillOval(start - 2, y - 2, 4, 4);
    }

    private static void curve(GraphicsContext gc, double x1, double y1, double x2, double y2) {
        gc.beginPath();
        gc.moveTo(x1, y1);
        gc.bezierCurveTo(x1 + 6, y1, x2 - 6, y2, x2, y2);
        gc.stroke();
    }

    private static void bead(GraphicsContext gc, double x, double y, Color colour) {
        gc.setFill(WELL);
        gc.fillOval(x - 3.5, y - 3.5, 7, 7);
        gc.setStroke(colour);
        gc.strokeOval(x - 3, y - 3, 6, 6);
        gc.setFill(colour);
        gc.fillOval(x - 1.2, y - 1.2, 2.4, 2.4);
    }

    private void verb(GraphicsContext gc, String words, double x, double y, Color colour, Runnable act) {
        double wide = width(words, SMALL);
        Hit hit = new Hit(x - 4, y - 9, x + wide + 4, y + 10, act);
        boolean hot = hit.holds(pointerX, pointerY);
        write(gc, words, x, y, hot ? colour : MUTED, SMALL);
        gc.setStroke(hot ? colour : RULE);
        gc.setLineWidth(1);
        gc.strokeLine(x, y + 8.5, x + wide, y + 8.5);
        hits.add(0, hit);
    }

    private static void write(GraphicsContext gc, String words, double x, double y, Color colour, Font font) {
        gc.setFont(font);
        gc.setFill(colour);
        gc.fillText(words, x, y);
    }
}
