package com.kubo.ui.github;

import static com.kubo.i18n.Words.t;

import com.kubo.github.Git;
import com.kubo.i18n.Words;
import com.kubo.github.ServerGitHub;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.github.RepoMap.Need;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Beside the map while nothing is chosen: what waits for somebody, the last commits of the server, and who goes to GitHub from it. */
final class RepoNow extends ClickMap {

    private static final double TITLE = 32;
    private static final double TODO = 37;
    private static final double PAST = 21;
    private static final double BETWEEN = 14;
    private static final double ACCOUNT = TITLE + 26;

    private List<Git.Summary> todo = List.of();
    private List<Git.Summary> past = List.of();
    private int all;
    private ServerGitHub.State account;
    private RepoMap.Hands hands;
    /** All that waits is asked for, however long it is. */
    private boolean whole;

    RepoNow() {
        super(false);
    }

    void setHands(RepoMap.Hands hands) {
        this.hands = hands;
    }

    void show(List<Git.Summary> its) {
        all = its.size();
        todo = its.stream().filter(one -> !Need.of(one).quiet()).sorted(Comparator.comparing(Need::of).thenComparing(Git.Summary::last,
                Comparator.nullsLast(Comparator.reverseOrder()))).toList();
        past = its.stream().filter(one -> Objects.nonNull(one.last())).sorted(Comparator.comparing(Git.Summary::last).reversed()).toList();
        paint();
    }

    void account(ServerGitHub.State account) {
        this.account = account;
        paint();
    }

    @Override
    protected double beyond() {
        return 8;
    }

    /** How many of those that wait there is room for beside a few of the last commits. */
    private int todos(double h) {
        double left = h - 6 - TITLE - BETWEEN - TITLE - Math.min(4, past.size()) * PAST - BETWEEN - ACCOUNT;
        return whole ? todo.size() : Math.min(todo.size(), Math.max(3, (int) (left / TODO)));
    }

    /** How many of the last commits there is room for once what waits is told. */
    private int pasts(double h) {
        double left = h - 6 - TITLE - Math.max(1, todos(h)) * TODO - BETWEEN - TITLE - BETWEEN - ACCOUNT;
        return Math.min(past.size(), Math.max(3, Math.min(14, (int) (left / PAST))));
    }

    @Override
    protected double content(double width) {
        return 6 + TITLE + Math.max(1, todos(getHeight())) * TODO + BETWEEN + TITLE + Math.max(1, pasts(getHeight())) * PAST + BETWEEN + ACCOUNT;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        double y = -Math.round(offset()) + 6;
        boolean grave = todo.stream().anyMatch(one -> Need.of(one) == Need.CONFLICT);
        head(gc, todo.isEmpty() ? t("nothing waits") : t("waiting"), todo.isEmpty() ? MapSigns.GREEN : grave ? FineSigns.FAULT : MapSigns.AMBER,
                todo.isEmpty() ? "" : String.valueOf(todo.size()), w, y);
        int shown = todos(h);
        if (shown < todo.size()) {
            String every = t("all {0}", todo.size());
            word(gc, every, w - Flow.width(every, FineSigns.SAID), y, MUTED, () -> {
                whole = true;
                paint();
            });
        }
        y += TITLE;
        if (todo.isEmpty()) {
            write(gc, all == 0 ? t("no repository") : t("everything is on github"), 0, y, QUIET, FineSigns.LINE);
            y += TODO;
        }
        for (Git.Summary one : todo.subList(0, shown)) {
            waits(gc, one, w, y);
            y += TODO;
        }
        y += BETWEEN;
        head(gc, t("last commits"), MapSigns.CYAN, "", w, y);
        y += TITLE - 2;
        List<Git.Summary> its = past.subList(0, pasts(h));
        double ages = its.stream().mapToDouble(one -> Flow.width(Git.age(one.last(), Instant.now()), FineSigns.SAID)).max().orElse(0) + 14;
        double names = Math.min(130, its.stream().mapToDouble(one -> Flow.width(one.name(), FineSigns.LINE)).max().orElse(0)) + 14;
        for (Git.Summary one : its) {
            boolean hot = hands != null && hit(0, y - 10, w, 20, () -> hands.open(one));
            write(gc, Git.age(one.last(), Instant.now()), 0, y, QUIET, FineSigns.SAID);
            write(gc, cut(one.name(), FineSigns.LINE, names - 12), ages, y, hot ? Color.WHITE : MapSigns.DIM, FineSigns.LINE);
            write(gc, cut(one.lastSubject(), FineSigns.LINE, w - ages - names), ages + names, y, MUTED, FineSigns.LINE);
            y += PAST;
        }
        if (its.isEmpty()) {
            write(gc, t("no commit yet"), 0, y, QUIET, FineSigns.LINE);
            y += PAST;
        }
        y += BETWEEN;
        head(gc, t("github account"), MapSigns.MAGENTA, "", w, y);
        y += TITLE;
        String said = account == null ? t("reading") : account.in() ? "@" + account.login() : account.expired() ? t("@{0}, no longer let in",
                account.login()) : t("nobody is signed in on this server");
        write(gc, said, 0, y, account != null && account.in() ? TEXT : account != null && account.expired() ? FineSigns.FAULT : MUTED,
                FineSigns.LINE);
        if (account != null && hands != null) {
            String act = account.in() ? t("see") : Words.context("github", "sign in");
            word(gc, act, w - Flow.width(act, FineSigns.SAID), y, account.in() ? MUTED : MapSigns.CYAN, hands::account);
        }
    }

    private void waits(GraphicsContext gc, Git.Summary one, double w, double y) {
        Need need = Need.of(one);
        boolean hot = hands != null && hit(0, y - 17, w, 34, () -> hands.open(one));
        double top = Math.round(y - 11);
        FineSigns.box(gc, 0, top, 32, 22, need.colour(), hot ? 0.34 : 0.12, need.colour(), 1.2);
        Glyph.drawThin(gc, Glyph.Kind.BRANCH, 9.5, Math.round(y - 6.5), 13, hot ? Color.WHITE : need.colour());
        String act = RepoMap.verb(one, need);
        double end = w - Flow.width(act, FineSigns.SAID) - 14;
        double x = 43 + write(gc, cut(one.name(), NAME, 160), 43, y - 7.5, TEXT, NAME) + 9;
        write(gc, cut(RepoMap.said(one, need), FineSigns.LINE, end - x), x, y - 7.5, need.colour(), FineSigns.LINE);
        String also = need == Need.CHANGED && one.behind() > 0 ? one.behind() == 1 ? t("1 to pull") : t("{0} to pull", one.behind())
                : need == Need.CHANGED && one.ahead() > 0 ? one.ahead() == 1 ? t("1 not pushed") : t("{0} not pushed", one.ahead())
                : one.lastSubject();
        write(gc, cut(also, FineSigns.SAID, end - 43), 43, y + 7.5, QUIET, FineSigns.SAID);
        if (hands != null) {
            word(gc, act, w - Flow.width(act, FineSigns.SAID), y, MapSigns.DIM, () -> hands.act(one));
        }
    }

    private static void head(GraphicsContext gc, String title, Color colour, String many, double w, double y) {
        double end = write(gc, title, 0, y, colour, NAME);
        write(gc, many, end + 10, y, QUIET, FineSigns.LINE);
        line(gc, 0, y + 15, w, y + 15, FineSigns.HAIR);
    }

    private void word(GraphicsContext gc, String words, double x, double y, Color colour, Runnable act) {
        double wide = Flow.width(words, FineSigns.SAID);
        boolean hot = hit(x - 5, y - 10, wide + 10, 21, act);
        write(gc, words, x, y, hot ? Color.WHITE : colour, FineSigns.SAID);
        line(gc, x, y + 9, x + wide, y + 9, hot ? MUTED : FineSigns.UNDER);
    }
}
