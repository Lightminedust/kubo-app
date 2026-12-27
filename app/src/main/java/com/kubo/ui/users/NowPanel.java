package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.users.Account;
import com.kubo.model.users.AccountChange;
import com.kubo.model.users.RootAct;
import com.kubo.model.users.Session;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Face;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.StillMap;
import com.kubo.users.KnownAccounts;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Beside the map, what goes on: who is there, what was asked of root, what is not as it was at the last visit. */
final class NowPanel extends StillMap {

    interface Hands {
        void open(Account account);

        void menu(Account account, double[] at);

        /** Ends a session, or null when that cannot be done from here. */
        Runnable end(Session session);

        /** Everything that was asked of root. */
        void acts();

        /** Everything that is new. */
        void news();

        /** All of it is as it should be. */
        void accept();

        /** Reads as root what the account may not see, or null when that would say nothing more. */
        Runnable read();
    }

    /** How tall the drawing is, and what it has room for. */
    private record Plan(int sessions, int acts, int news, double tall) {
    }

    private static final double TITLE = 34;
    private static final double SESSION = 38;
    private static final double BARS = 26;
    private static final double ACT = 21;
    private static final double NEW = 23;
    private static final double BETWEEN = 16;
    private static final int FEW_SESSIONS = 3;
    private static final int FEW_ACTS = 5;
    private static final int MOST_ACTS = 16;
    private static final int MOST_NEWS = 5;

    private UsersReport report = UsersReport.EMPTY;
    private KnownAccounts.News news = KnownAccounts.News.NONE;
    private List<Session> sessions = List.of();
    private List<RootAct> acts = List.of();
    private Tally days = new Tally(new int[14], 0);
    /** All who are there are told, however many. */
    private boolean everybody;
    private Hands hands;

    void setHands(Hands hands) {
        this.hands = hands;
    }

    void show(UsersReport read, KnownAccounts.News told) {
        report = read;
        news = told;
        sessions = read.comings().sessions().stream().sorted(Comparator.comparing(one -> !one.kubo())).toList();
        acts = read.comings().acts().stream().filter(one -> !one.kubo()).toList();
        days = Tally.acts(read, acts.stream());
        paint();
    }

    private Plan plan(double h) {
        int changes = Math.min(MOST_NEWS, news.changes().size());
        double fresh = changes == 0 ? 0 : BETWEEN + TITLE + changes * NEW;
        boolean read = report.comings().actsRead();
        int fewest = Math.min(FEW_ACTS, acts.size());
        double asked = TITLE + (read && !acts.isEmpty() ? BARS + fewest * ACT : ACT);
        double there = TITLE + Math.max(1, sessions.size()) * SESSION;
        int shown = sessions.size();
        if (!everybody && there + asked + fresh > h) {
            shown = Math.min(FEW_SESSIONS, shown);
            there = TITLE + Math.max(1, shown) * SESSION;
        }
        int more = read ? (int) Math.max(0, Math.min(Math.min(MOST_ACTS, acts.size()) - fewest, Math.floor((h - there - asked - fresh - 6)
                / ACT))) : 0;
        return new Plan(shown, fewest + more, changes, there + asked + more * ACT + fresh + 6);
    }

    @Override
    protected double beyond() {
        return 8;
    }

    @Override
    protected double content(double width) {
        return plan(getHeight()).tall();
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        Plan plan = plan(h);
        List<String> awake = new ArrayList<>();
        double y = -Math.round(offset()) + 6;
        int hidden = sessions.size() - plan.sessions();
        title(gc, t("there now"), MapSigns.GREEN, String.valueOf(sessions.size()), hidden > 0 ? t("all {0}", sessions.size()) : "", () -> {
            everybody = true;
            paint();
        }, w, y);
        y += TITLE;
        if (sessions.isEmpty()) {
            write(gc, t("nobody"), 0, y, QUIET, FineSigns.LINE);
            y += SESSION;
        }
        for (Session one : sessions.subList(0, plan.sessions())) {
            session(gc, one, w, y, t, awake);
            y += SESSION;
        }
        y = asked(gc, plan, w, y);
        if (plan.news() > 0) {
            fresh(gc, plan, w, y + BETWEEN, t, awake);
        }
        blinking(awake, t);
    }

    /** What is under it, how much of it there is, and what may be done with all of it. */
    private static void head(GraphicsContext gc, String title, Color colour, String many, double w, double y) {
        double wide = write(gc, title, 0, y, colour, NAME);
        write(gc, many, wide + 10, y, QUIET, FineSigns.LINE);
        line(gc, 0, y + 15, w, y + 15, FineSigns.HAIR);
    }

    private void title(GraphicsContext gc, String title, Color colour, String many, String verb, Runnable act, double w, double y) {
        head(gc, title, colour, many, w, y);
        if (!verb.isEmpty() && hands != null) {
            wordTo(gc, verb, w, y, MUTED, act);
        }
    }

    /** A word that acts, underlined, ending there. Gives back how wide it is. */
    private double wordTo(GraphicsContext gc, String words, double right, double y, Color ink, Runnable act) {
        Font font = FineSigns.SAID;
        double wide = width(words, font);
        boolean hot = hit(right - wide - 6, y - 10, wide + 12, 21, act);
        write(gc, words, right - wide, y, hot ? TEXT : ink, font);
        line(gc, right - wide, y + 9, right, y + 9, hot ? MUTED : FineSigns.UNDER);
        return wide;
    }

    private void session(GraphicsContext gc, Session one, double w, double y, double t, List<String> awake) {
        Account account = report.account(one.user());
        double top = y - 11;
        boolean hot = hands != null && account != null && hit(0, top - 3, w, 34, () -> hands.open(account));
        PeopleSigns.framed(gc, 0, y + 2, 30, 25, 19, one.user(), Face.Look.AWAKE, MapSigns.GREEN, hot, t);
        awake.add(one.user());
        String since = AccountWords.lasted(one.since(), report);
        double wide = writeTo(gc, since, w, y - 5, MapSigns.GREEN, FineSigns.SAID);
        write(gc, cut(does(one), FineSigns.PLAIN, w - 42 - wide - 12), 42, y - 5, TEXT, FineSigns.PLAIN);
        Runnable end = hands == null ? null : hands.end(one);
        double right = w;
        if (end != null) {
            right -= wordTo(gc, Words.context("session", "disconnect"), w, y + 10, MUTED, end) + 12;
        }
        write(gc, cut(one.user() + " · " + AccountWords.from(one), FineSigns.SAID, right - 42), 42, y + 10, QUIET, FineSigns.SAID);
    }

    /** What somebody has in front of them. */
    static String does(Session one) {
        return one.kubo() ? t("you, with kubo") : !one.runs().isEmpty() ? String.join(", ", one.runs().stream().map(AccountWords::shortCommand)
                .toList()) : one.terminals().isEmpty() ? t("no terminal") : one.terminals().size() == 1 ? t("a terminal, nothing in it")
                : t("{0} terminals", one.terminals().size());
    }

    private double asked(GraphicsContext gc, Plan plan, double w, double y) {
        boolean read = report.comings().actsRead();
        boolean over = report.comings().actsSince() != null;
        title(gc, t("as root"), MapSigns.AMBER, !read ? "" : t("{0} in 14 days", acts.size() + (over ? "+" : "")), read && !acts.isEmpty() ? t(
                "everything") : "", hands == null ? null : hands::acts, w, y);
        y += TITLE;
        if (!read) {
            Runnable become = hands == null || report.asRoot() ? null : hands.read();
            double wide = write(gc, report.asRoot() ? t("no record") : t("needs root"), 0, y, QUIET, FineSigns.LINE);
            if (become != null) {
                double words = width(t("become root"), FineSigns.SAID);
                wordTo(gc, t("become root"), wide + 14 + words, y, MUTED, become);
            }
            return y + ACT;
        }
        if (acts.isEmpty()) {
            write(gc, t("nothing in two weeks"), 0, y, QUIET, FineSigns.LINE);
            return y + ACT;
        }
        double wide = (w - 13 * 5) / 14;
        FineSigns.bars(gc, 0, y + 8, days.values(), days.from(), MapSigns.AMBER, wide, 5, 22);
        y += BARS;
        List<RootAct> its = acts.subList(0, plan.acts());
        double hours = its.stream().mapToDouble(one -> width(hour(one), FineSigns.SAID)).max().orElse(0) + 12;
        double names = Math.min(96, its.stream().mapToDouble(one -> width(one.user(), FineSigns.LINE)).max().orElse(0)) + 12;
        for (RootAct one : its) {
            act(gc, one, w, y, hours, names);
            y += ACT;
        }
        return y;
    }

    private void act(GraphicsContext gc, RootAct one, double w, double y, double hours, double names) {
        Account account = report.account(one.user());
        boolean hot = hands != null && account != null && hit(0, y - 10, w, 20, () -> hands.open(account));
        write(gc, hour(one), 0, y, QUIET, FineSigns.SAID);
        write(gc, cut(one.user(), FineSigns.LINE, names - 10), hours, y, hot ? TEXT : MUTED, FineSigns.LINE);
        double end = w;
        String no = AccountWords.refused(one.outcome());
        if (!no.isEmpty()) {
            end -= writeTo(gc, no, w, y, FineSigns.FAULT, FineSigns.SAID) + 10;
        }
        write(gc, cut(command(one), FineSigns.LINE, end - hours - names), hours + names, y, one.refused() ? MUTED : TEXT, FineSigns.LINE);
    }

    static String command(RootAct one) {
        return one.command().isEmpty() ? t("a session as {0}", one.as()) : AccountWords.shortCommand(one.command());
    }

    /** 13:37 today, 24 Dec before. */
    private String hour(RootAct one) {
        LocalDate day = AccountWords.there(one.at(), report).toLocalDate();
        return day.equals(AccountWords.clock(report).toLocalDate()) ? AccountWords.when(one.at(), report) : AccountWords.day(day, report);
    }

    private void fresh(GraphicsContext gc, Plan plan, double w, double y, double t, List<String> awake) {
        int many = news.changes().size();
        head(gc, AccountWords.newSince(news.since(), report), MapSigns.AMBER, String.valueOf(many), w, y);
        if (hands != null) {
            double wide = wordTo(gc, t("all is well"), w, y, MUTED, hands::accept);
            if (many > plan.news()) {
                wordTo(gc, t("everything"), w - wide - 18, y, MUTED, hands::news);
            }
        }
        y += TITLE;
        List<AccountChange> its = news.changes().subList(0, plan.news());
        double names = Math.min(110, its.stream().mapToDouble(one -> width(one.account(), FineSigns.LINE)).max().orElse(0)) + 14;
        for (AccountChange change : its) {
            Account account = report.account(change.account());
            boolean hot = hands != null && account != null && hit(0, y - 11, w, 22, () -> hands.open(account));
            Face.Look look = account == null ? Face.Look.OFF : Person.of(report, account).look();
            Face.draw(gc, change.account(), 0, Math.round(y - 8), 16, look, t);
            if (look == Face.Look.AWAKE) {
                awake.add(change.account());
            }
            write(gc, cut(change.account(), FineSigns.LINE, names - 10), 26, y, hot ? TEXT : MUTED, FineSigns.LINE);
            write(gc, cut(AccountWords.said(change, report), FineSigns.LINE, w - 26 - names), 26 + names, y, change.grave() ? MapSigns.AMBER
                    : TEXT, FineSigns.LINE);
            y += NEW;
        }
    }

    @Override
    protected boolean menu(MouseEvent event) {
        double y = event.getY() + offset() - 6 - TITLE + 14;
        int index = (int) Math.floor(y / SESSION);
        Account account = y < 0 || index >= plan(getHeight()).sessions() ? null : report.account(sessions.get(index).user());
        if (account == null || hands == null) {
            return false;
        }
        hands.menu(account, new double[]{event.getScreenX(), event.getScreenY()});
        return true;
    }
}
