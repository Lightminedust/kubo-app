package com.kubo.ui.github;

import static com.kubo.i18n.Words.t;

import com.kubo.github.Git;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.look.Brush;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

/**
 * A repository as two lines that left the same commit: the one on GitHub above, the one on the server below. What
 * waits on GitHub sits on the line above, what was never sent on the line below, and what was changed and never
 * committed hangs off the end of the server's line, dashed. GitHub's line is only as fresh as the last time the
 * server asked it, and says so.
 */
final class RepoTrack extends Flow {

    private static final int MOST = 7;
    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 12);

    private Git.Repository repository;

    RepoTrack() {
        super(132, false);
    }

    void show(Git.Repository repository) {
        this.repository = repository;
        paint();
    }

    @Override
    protected void paint(Brush gc, double w, double h, double t) {
        if (repository == null) {
            return;
        }
        Git.Repository r = repository;
        boolean follows = !r.upstream().isEmpty() && !r.upstreamGone();
        double fork = 92;
        double right = w - 150;
        double up = 34;
        double down = h - 40;
        double mid = (up + down) / 2;
        double step = Math.min(24, (right - fork - 20) / (MOST + 1));

        // What both share: the line before they parted.
        gc.setStroke(QUIET);
        gc.setLineWidth(1);
        gc.strokeLine(10, mid, fork, mid);
        for (int i = 0; i < 3; i++) {
            dot(gc, 22 + i * 24, mid, QUIET, true);
        }

        // GitHub, above.
        Color remote = !follows ? QUIET : r.behind() > 0 ? KuboCard.AMBER : Heart.ICE;
        double upTip = fork + 20 + step * Math.min(MOST, r.behind());
        if (follows) {
            curve(gc, fork, mid, fork + 20, up, remote);
            gc.strokeLine(fork + 20, up, upTip, up);
            for (int i = 0; i < Math.min(MOST, r.behind()); i++) {
                dot(gc, fork + 20 + step * (i + 1), up, KuboCard.AMBER, true);
            }
        } else {
            gc.setLineDashes(3, 4);
            curve(gc, fork, mid, fork + 20, up, QUIET);
            gc.setLineDashes();
            stop(gc, fork + 26, up, QUIET);
        }
        sign(gc, Glyph.Kind.GLOBE, upTip + 12, up - 8, 16, remote);
        String remoteName = !follows ? t("follows nothing") : r.upstream();
        text(gc, fit(remoteName, NAME, w - upTip - 40), upTip + 34, up - 6, follows ? TEXT : MUTED, NAME);
        String remoteSaid = !follows ? r.upstreamGone() ? t("gone from github") : ""
                : r.behind() > 0 ? r.behind() == 1 ? t("1 to pull") : t("{0} to pull", r.behind()) : t("up to date");
        String seen = r.fetched() == null ? t("never asked") : t("asked {0} ago", Parts.duration(Math.max(0, java.time.Instant.now().getEpochSecond() - r.fetched().getEpochSecond())));
        // Both on a line, or when it was asked on its own under it.
        String both = remoteSaid + "  ·  " + seen;
        boolean one = Flow.width(both, SMALL) < w - upTip - 42;
        text(gc, !follows || !one ? remoteSaid : both, upTip + 34, up + 9, r.behind() > 0 ? KuboCard.AMBER : QUIET, SMALL);
        if (follows && !one) {
            text(gc, seen, upTip + 34, up + 23, QUIET, SMALL);
        }

        // The server, below.
        Color local = r.ahead() > 0 ? Heart.LILAC : Heart.ROSE;
        double downTip = fork + 20 + step * Math.min(MOST, r.ahead());
        curve(gc, fork, mid, fork + 20, down, local);
        gc.strokeLine(fork + 20, down, downTip, down);
        for (int i = 0; i < Math.min(MOST, r.ahead()); i++) {
            dot(gc, fork + 20 + step * (i + 1), down, Heart.LILAC, true);
        }
        double end = downTip;
        if (!r.changes().isEmpty()) {
            Color loose = r.conflicts() > 0 ? KuboCard.RED : KuboCard.AMBER;
            gc.setStroke(loose);
            gc.setLineDashes(3, 3);
            gc.strokeLine(downTip, down, downTip + 26, down);
            gc.setLineDashes();
            dot(gc, downTip + 30, down, loose, false);
            end = downTip + 34;
        }
        sign(gc, Glyph.Kind.SERVER, end + 12, down - 8, 16, local);
        text(gc, fit(r.branch().isEmpty() ? t("no branch") : r.branch(), NAME, w - end - 40), end + 34, down - 6,
                TEXT, NAME);
        String localSaid = r.conflicts() > 0 ? t("{0} in conflict", r.conflicts())
                : r.ahead() > 0 ? r.ahead() == 1 ? t("1 not pushed") : t("{0} not pushed", r.ahead())
                : "";
        String changed = r.changes().isEmpty() ? "" : r.changes().size() == 1 ? t("1 file changed")
                : t("{0} files changed", r.changes().size());
        String under = String.join("  ·  ", java.util.stream.Stream.of(localSaid, changed).filter(s -> !s.isEmpty())
                .toList());
        text(gc, under.isEmpty() ? t("nothing waiting") : under, end + 34, down + 9,
                r.conflicts() > 0 ? KuboCard.RED : !under.isEmpty() ? KuboCard.AMBER : QUIET, SMALL);
        if (r.ahead() > MOST || r.behind() > MOST) {
            text(gc, "…", fork + 20 + step * (MOST + 0.5), r.behind() > MOST ? up : down, MUTED, SMALL);
        }
    }

    private static void curve(Brush gc, double x1, double y1, double x2, double y2, Color colour) {
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.8));
        gc.setLineWidth(1);
        gc.beginPath();
        gc.moveTo(x1, y1);
        gc.bezierCurveTo(x1 + 12, y1, x2 - 12, y2, x2, y2);
        gc.stroke();
    }

    private static void dot(Brush gc, double x, double y, Color colour, boolean full) {
        gc.setFill(WELL);
        gc.fillOval(x - 4, y - 4, 8, 8);
        gc.setStroke(colour);
        gc.setLineWidth(1);
        gc.strokeOval(x - 3.5, y - 3.5, 7, 7);
        if (full) {
            gc.setFill(colour);
            gc.fillOval(x - 1.5, y - 1.5, 3, 3);
        }
    }

    private static void text(Brush gc, String words, double x, double y, Color colour, Font font) {
        gc.setFont(font);
        gc.setFill(colour);
        gc.fillText(words, x, y);
    }
}
