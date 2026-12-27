package com.kubo.ui.github;

import static com.kubo.i18n.Words.t;

import com.kubo.github.Git;
import com.kubo.i18n.Words;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;

/**
 * The cloned repository one stands in, on one line: its branch, the line to GitHub with the commits that wait on it, what changed here,
 * and the one thing worth doing now.
 */
public final class RepoLine extends ClickMap {

    public interface Hands {
        /** Its changes, its history, its branches. */
        void open();

        void commit();

        void pull();

        void push();

        /** Asks GitHub what is new. */
        void ask();
    }

    /** What can be done from here, and in which words. */
    private record Verb(String words, Color colour, Runnable act) {
    }

    public static final double TALL = 52;
    private static final double SIGN = 34;
    private static final double CABLE = 124;
    private static final double GAP = 18;

    private final Hands hands;
    private String path = "";
    private Git.Repository repo;
    private String doing = "";
    private String trouble = "";
    private Runnable again;
    private boolean open;

    public RepoLine(Hands hands) {
        super(true);
        this.hands = hands;
        setMinHeight(TALL);
        setPrefHeight(TALL);
        setMaxHeight(TALL);
        setMinWidth(0);
    }

    /** @param repo null while it is being read */
    public void show(String path, Git.Repository repo) {
        this.path = path;
        this.repo = repo;
        again = null;
        paint();
    }

    /** It could not be read: why, and what asks again, null when asking again would not help. */
    public void unread(String why, Runnable again) {
        repo = null;
        trouble = why;
        this.again = again;
        paint();
    }

    /** What is being asked, empty once it is over. */
    public void doing(String words) {
        doing = words;
        if (!words.isEmpty()) {
            trouble = "";
        }
        paint();
    }

    /** Why the last thing asked was refused, empty when it was not. */
    public void trouble(String why) {
        trouble = why;
        paint();
    }

    /** Whether what is behind it is shown beside. */
    public void opened(boolean open) {
        this.open = open;
        paint();
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        line(gc, 0, 0, w, 0, FineSigns.HAIR);
        double y = Math.round(h / 2) + 2;
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (repo == null) {
            FineSigns.sign(gc, 4, y, SIGN, 24, Glyph.Kind.BRANCH, FineSigns.DEAD, false);
            double x = 50 + write(gc, name, 50, y - 8, MapSigns.DIM, FineSigns.WHO);
            if (!trouble.isEmpty()) {
                double long1 = again == null ? 0 : Flow.width(t("read again"), FineSigns.LINE);
                write(gc, cut(trouble, FineSigns.SAID, w - 70 - long1), 50, y + 8, FineSigns.FAULT, FineSigns.SAID);
                if (again != null) {
                    verb(gc, t("read again"), w - 2 - long1, y, MapSigns.CYAN, () -> {
                        Runnable ask = again;
                        again = null;
                        trouble("");
                        ask.run();
                    });
                }
                return;
            }
            write(gc, t("reading"), 50, y + 8, QUIET, FineSigns.SAID);
            waiting(gc, x + 12, y - 8, t);
            return;
        }
        Git.Summary one = GitHubScope.summaryOf(repo);
        RepoMap.Need need = RepoMap.Need.of(one);
        boolean hot = over(0, 4, w, h - 4);
        RepoMap.frame(gc, 4, y, SIGN, 24, need, open || hot);
        double wide = Math.max(Flow.width(name, FineSigns.WHO), Flow.width(repo.branch(), FineSigns.SAID) + 16);
        wide = Math.min(wide, Math.max(110, w * 0.24));
        write(gc, cut(name, FineSigns.WHO, wide), 50, y - 8, Color.WHITE, FineSigns.WHO);
        Glyph.drawThin(gc, Glyph.Kind.BRANCH, 49, y + 2, 12, MUTED);
        write(gc, cut(repo.branch().isEmpty() ? t("no branch") : repo.branch(), FineSigns.SAID, wide - 16), 66, y + 8, QUIET, FineSigns.SAID);
        double x = 50 + wide + GAP;

        // What can be done, from the right.
        List<Verb> verbs = verbs(need);
        double right = w - 2;
        for (Verb one2 : verbs) {
            double long2 = Flow.width(one2.words(), FineSigns.LINE) + 20;
            button(gc, one2, right - long2, y, long2);
            right -= long2 + 8;
        }
        right -= GAP - 8;

        // The line to GitHub, the server on the left.
        if (!repo.origin().isEmpty() && right - x > CABLE + 160) {
            cable(gc, need, x, x + CABLE, y);
            Glyph.drawThin(gc, Glyph.Kind.GLOBE, x + CABLE + 6, y - 8, 16, repo.github().isEmpty() ? MUTED : MapSigns.MAGENTA);
            x += CABLE + 36;
        }
        double room = right - x;
        if (!doing.isEmpty()) {
            double at = x + write(gc, cut(doing, FineSigns.LINE, room - 34), x, y, MapSigns.CYAN, FineSigns.LINE);
            waiting(gc, at + 10, y, t);
            return;
        }
        if (!trouble.isEmpty()) {
            write(gc, cut(trouble, FineSigns.LINE, room), x, y, FineSigns.FAULT, FineSigns.LINE);
            return;
        }
        String said = RepoMap.said(one, need);
        if (Flow.width(said, FineSigns.LINE) > room) {
            return;
        }
        boolean marks = one.changes() > 0;
        write(gc, said, x, marks ? y + 8 : y, need.quiet() ? QUIET : need.colour(), FineSigns.LINE);
        for (int i = 0; marks && i < Math.min(one.changes(), (int) (room / 7)); i++) {
            gc.setFill(i < one.conflicts() ? FineSigns.FAULT : MapSigns.AMBER);
            gc.fillRect(x + i * 7, y - 12, 5, 7);
        }
        hit(0, 4, x + room - GAP, h - 4, hands::open);
    }

    /** In a frame of its colour, dead while something is being asked. */
    private void button(GraphicsContext gc, Verb one, double x, double y, double wide) {
        boolean free = doing.isEmpty();
        boolean hot = free && over(x, y - 13, wide, 26);
        Color colour = free ? one.colour() : FineSigns.DEAD;
        FineSigns.box(gc, x, y - 13, wide, 26, colour, hot ? 0.3 : 0.08, faded(colour, hot ? 1 : 0.6), 1);
        write(gc, one.words(), x + 10, y, hot ? Color.WHITE : colour, FineSigns.LINE);
        if (free) {
            hit(x, y - 13, wide, 26, one.act());
        }
    }

    private List<Verb> verbs(RepoMap.Need need) {
        List<Verb> verbs = new ArrayList<>();
        boolean both = repo.ahead() > 0 && repo.behind() > 0;
        int changes = repo.changes().size();
        if (repo.conflicts() > 0) {
            verbs.add(new Verb(t("see"), need.colour(), hands::open));
            return verbs;
        }
        if (changes > 0) {
            verbs.add(new Verb(changes == 1 ? t("commit 1 file") : t("commit {0} files", changes), MapSigns.AMBER, hands::commit));
        }
        if (both) {
            verbs.add(new Verb(t("join both sides"), FineSigns.FAULT, hands::pull));
        } else if (repo.behind() > 0) {
            verbs.add(new Verb(repo.behind() == 1 ? t("pull 1 commit") : t("pull {0} commits", repo.behind()), MapSigns.CYAN, hands::pull));
        } else if (repo.unsent()) {
            verbs.add(new Verb(repo.ahead() == 0 ? t("push the branch") : repo.ahead() == 1 ? t("push 1 commit")
                    : t("push {0} commits", repo.ahead()),
                    FineSigns.VIOLET, hands::push));
        }
        if (verbs.isEmpty()) {
            verbs.add(new Verb(Words.context("git", "history"), MapSigns.DIM, hands::open));
            if (!repo.upstream().isEmpty()) {
                verbs.add(new Verb(t("ask github"), MapSigns.DIM, hands::ask));
            }
        }
        return verbs;
    }

    private void cable(GraphicsContext gc, RepoMap.Need need, double from, double to, double y) {
        if (repo.upstream().isEmpty()) {
            FineSigns.dashed(gc, Strand.line(from, y, to, y), FineSigns.DEAD, 1.2);
            return;
        }
        FineSigns.cable(gc, Strand.line(from, y, to, y), faded(need.colour(), 0.6), 1.3);
        FineSigns.dot(gc, from, y, need.colour(), 2.4);
        double half = repo.ahead() > 0 && repo.behind() > 0 ? CABLE / 2 - 8 : CABLE - 20;
        if (repo.ahead() > 0) {
            RepoMap.beads(gc, from + 14, y, repo.ahead(), FineSigns.VIOLET, true, half);
        }
        if (repo.behind() > 0) {
            RepoMap.beads(gc, repo.ahead() > 0 ? from + CABLE / 2 + 8 : from + CABLE - Math.min(repo.behind(), 6) * 9 - 14, y, repo.behind(),
                    MapSigns.CYAN,
                    false, half);
        }
    }

    /** Four squares lit in turn, while the server is asked. */
    private static void waiting(GraphicsContext gc, double x, double y, double t) {
        int lit = (int) (t * 6) % 4;
        for (int i = 0; i < 4; i++) {
            gc.setFill(i == lit ? MapSigns.CYAN : FineSigns.UNDER);
            gc.fillRect(x + i * 6, y - 2, 4, 4);
        }
    }
}
