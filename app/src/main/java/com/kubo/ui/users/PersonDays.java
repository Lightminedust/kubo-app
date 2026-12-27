package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.users.Account;
import com.kubo.model.users.Activity;
import com.kubo.model.users.Lockout;
import com.kubo.model.users.Login;
import com.kubo.model.users.RootAct;
import com.kubo.model.users.Running;
import com.kubo.model.users.Session;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.users.PersonRows.Verb;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** What somebody does, or everybody, day by day: who is there now, who came in, what was asked of root, what runs as one of them. */
final class PersonDays {

    enum View { ALL, SIGN_INS, ROOT, PROGRAMS }

    /**
     * One line, or the day that those under it are of.
     *
     * @param hour  empty for a heading
     * @param who   whose it is where everybody is told of, or empty
     * @param cells figures in columns, at the end of the line
     */
    record Line(String heading, String hour, String who, Glyph.Kind sign, Color signInk, String words, Color ink, String said, List<String> cells,
                String beside, Color besideInk, List<Verb> verbs) {

        static Line day(String heading) {
            return new Line(heading, "", "", null, null, "", null, "", List.of(), "", null, List.of());
        }

        static Line note(String words, List<Verb> verbs) {
            return new Line("", "", "", null, null, words, Flow.MUTED, "", List.of(), "", null, verbs);
        }
    }

    /** Something at one moment, that may have come many times that day. */
    private record Event(Instant at, Line line) {
    }

    /** An address that came for the first time this lately is told to be new. */
    private static final Duration FRESH = Duration.ofDays(2);
    /** How many lines there are before the others are asked for. */
    static final int PAGE = 60;

    private final UsersReport report;
    /** Null for everybody. */
    private final Account account;
    private final PersonHands hands;

    /** @param account whose days they are, or null for everybody's */
    PersonDays(UsersReport report, Account account, PersonHands hands) {
        this.report = report;
        this.account = account;
        this.hands = hands;
    }

    private String who(String user) {
        return account == null ? user : "";
    }

    private boolean may() {
        return hands != null && hands.ends();
    }

    private List<Verb> ask() {
        Runnable read = hands == null ? null : hands.read();
        return read == null ? List.of() : List.of(new Verb(t("become root"), read));
    }

    /**
     * @param running what runs as it, measured, or {@link Running#NONE} before that
     * @param trouble why it was not measured, or null
     * @param kubos   true to tell what was done with Kubo too
     * @param flip    tells it, or no longer
     */
    List<Line> of(View view, Running running, String trouble, boolean kubos, Runnable flip) {
        return view == View.PROGRAMS && account != null ? programs(running, trouble) : days(view, kubos, flip);
    }

    // Day by day

    private List<Line> days(View view, boolean kubos, Runnable flip) {
        List<Line> all = new ArrayList<>();
        List<Line> now = new ArrayList<>();
        if (view != View.ROOT) {
            (account == null ? report.comings().sessions() : report.comings().of(account)).forEach(one -> now.add(session(one)));
        }
        if (view == View.ALL && account != null && report.activityKnown(account) && report.activity(account.name()).running()) {
            Activity activity = report.activity(account.name());
            now.add(new Line("", "", "", Glyph.Kind.PULSE, MapSigns.GREEN, processes(activity.processes()), Flow.TEXT, AccountWords.memory(activity
                    .memoryKb()), List.of(), "", null, hands == null ? List.of() : List.of(new Verb(t("see"), () -> hands.days(View.PROGRAMS)))));
        }
        if (!now.isEmpty()) {
            all.add(Line.day(t("now")));
            all.addAll(now);
        }
        List<Event> events = new ArrayList<>();
        if (view != View.ROOT) {
            events.addAll(signIns());
        }
        List<RootAct> acts = view == View.SIGN_INS ? List.of() : account == null ? report.comings().acts() : report.comings().actsOf(account);
        events.addAll(acts(acts.stream().filter(one -> kubos || !one.kubo()).toList()));
        events.sort(Comparator.comparing(Event::at).reversed());
        LocalDate day = null;
        for (Event event : events) {
            LocalDate its = AccountWords.there(event.at(), report).toLocalDate();
            if (!its.equals(day)) {
                all.add(Line.day(said(its)));
                day = its;
            }
            all.add(event.line());
        }
        if (events.isEmpty()) {
            all.addAll(nothing(view));
        }
        long ours = acts.stream().filter(RootAct::kubo).count();
        if (ours > 0) {
            all.add(Line.note(ours == 1 ? t("1 change made with kubo") : t("{0} changes made with kubo", ours), List.of(new Verb(kubos ? t("hide")
                    : t("show"), flip))));
        }
        return all;
    }

    private String said(LocalDate day) {
        long ago = AccountWords.clock(report).toLocalDate().toEpochDay() - day.toEpochDay();
        Locale locale = Words.french() ? Locale.FRENCH : Locale.ENGLISH;
        return ago <= 0 ? t("today") : ago == 1 ? t("yesterday") : day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale));
    }

    /** Why there is nothing, with what would tell more. */
    private List<Line> nothing(View view) {
        boolean signIns = view != View.ROOT && report.signInsFrom().isEmpty();
        boolean acts = view != View.SIGN_INS && !report.comings().actsRead();
        if (signIns || acts) {
            return List.of(Line.note(report.asRoot() ? t("no record") : t("needs root"), report.asRoot() ? List.of() : ask()));
        }
        return List.of(Line.note(t("nothing in two weeks"), List.of()));
    }

    private Line session(Session one) {
        boolean ends = !one.kubo() && !one.console() && may();
        return new Line("", one.since() == null ? "" : AccountWords.when(one.since(), report), who(one.user()), Glyph.Kind.TERMINAL, MapSigns
                .GREEN, NowPanel.does(one), Flow.TEXT, came(how(one.user(), one.method(), one.key()),
                one.console() || one.from().isEmpty() ? "" : one.from(),
                one.console()), List.of(), one.kubo() ? t("you") : Words.context("person", "there"), MapSigns.GREEN, ends
                ? List.of(new Verb(Words.context("session", "disconnect"), () -> hands.end(one))) : List.of());
    }

    private String how(String user, String method, String key) {
        Account its = account == null ? report.account(user) : account;
        return its == null ? "" : AccountWords.how(its, method, key);
    }

    private static String came(String how, String from, boolean console) {
        String where = console ? t("at the console") : from.isEmpty() ? "" : Words.context("key", "from {0}").replace("{0}", from);
        return how.isEmpty() ? where : where.isEmpty() ? how : how + ", " + where;
    }

    /** The times it came in, those of one day from one place with one key on one line. */
    private List<Event> signIns() {
        List<Login> its = report.logins().stream().filter(one -> one.ok() && (account == null || one.user().equals(account.name()))).sorted(
                Comparator.comparing(Login::at).reversed()).toList();
        Map<String, Instant> first = new HashMap<>();
        Map<List<Object>, List<Login>> by = new LinkedHashMap<>();
        for (Login one : its) {
            first.put(one.user() + " " + one.from(), one.at());
            by.computeIfAbsent(List.of(AccountWords.there(one.at(), report).toLocalDate(), one.user(), one.from(), one.method(), one.key()),
                    key -> new ArrayList<>()).add(one);
        }
        // An address is new only when the log goes back further than it does, and others came before it.
        Instant record = report.logins().stream().map(Login::at).min(Comparator.naturalOrder()).orElse(report.now());
        List<Event> events = new ArrayList<>();
        for (List<Login> some : by.values()) {
            Login one = some.get(0);
            Instant from = first.get(one.user() + " " + one.from());
            boolean fresh = first.keySet().stream().filter(key -> key.startsWith(one.user() + " ")).count() > 1
                    && some.stream().anyMatch(login -> login.at().equals(from)) && Duration.between(from, report.now())
                    .compareTo(FRESH) < 0 && Duration.between(record, from).compareTo(FRESH) > 0;
            boolean typed = one.key().isEmpty() && !one.method().isEmpty() && !one.method().equals("publickey");
            events.add(new Event(one.at(), new Line("", hour(one.at()), who(one.user()), typed ? Glyph.Kind.LOCK : Glyph.Kind.KEY,
                    typed ? MapSigns.AMBER
                    : MapSigns.SAPPHIRE, some.size() == 1 ? Words.context("person", "comes in") : t("comes in {0} times", some.size()), Flow.TEXT,
                    came(how(one.user(), one.method(), one.key()), one.from(), one.from().isEmpty()), List.of(), fresh ? t("first time")
                    : "", MapSigns.AMBER, List.of())));
        }
        return events;
    }

    /** What it asked of root, the same thing asked again the same day on one line. */
    private List<Event> acts(List<RootAct> asked) {
        Map<List<Object>, List<RootAct>> by = new LinkedHashMap<>();
        asked.stream().sorted(Comparator.comparing(RootAct::at).reversed()).forEach(one -> by.computeIfAbsent(List.of(AccountWords.there(one.at(),
                report).toLocalDate(), one.user(), one.as(), one.command(), one.outcome(), one.kubo()), key -> new ArrayList<>()).add(one));
        List<Event> events = new ArrayList<>();
        for (List<RootAct> some : by.values()) {
            RootAct one = some.get(0);
            List<String> said = new ArrayList<>();
            if (!one.command().isEmpty()) {
                said.add(one.as().equals("root") ? t("as root") : t("as {0}", one.as()));
            }
            if (account != null && account.root() && !one.user().isEmpty() && !one.user().equals(account.name())) {
                said.add(t("asked by {0}", one.user()));
            }
            if (one.kubo()) {
                said.add(t("with kubo"));
            }
            if (some.size() > 1) {
                said.add(t("{0} times", some.size()));
            }
            String no = AccountWords.refused(one.outcome());
            events.add(new Event(one.at(), new Line("", hour(one.at()), who(one.user()), Glyph.Kind.SHIELD, one.refused() ? FineSigns.FAULT
                    : MapSigns.AMBER, NowPanel.command(one), one.refused()
                    ? Flow.MUTED : Flow.TEXT, String.join(", ", said), List.of(), !no.isEmpty() ? no : one.opens() ? t(
                    "what is done in it is not written") : "", no.isEmpty() ? MapSigns.AMBER : FineSigns.FAULT, List.of())));
        }
        return events;
    }

    private String hour(Instant at) {
        LocalDateTime there = AccountWords.there(at, report);
        return Figures.when(there, there);
    }

    private static String processes(int count) {
        return count == 1 ? t("1 program") : t("{0} programs", count);
    }

    // What runs as it

    private List<Line> programs(Running running, String trouble) {
        if (!report.activityKnown(account)) {
            return List.of(Line.note(t("needs root"), ask()));
        }
        Activity activity = report.activity(account.name());
        if (!running.read()) {
            return List.of(Line.note(trouble != null && !trouble.isEmpty() ? trouble : activity.running() ? t("measuring")
                    : t("nothing runs as {0}", account.name()), List.of()));
        }
        if (running.processes().isEmpty()) {
            return List.of(Line.note(t("nothing runs as {0}", account.name()), List.of()));
        }
        List<Line> all = new ArrayList<>();
        boolean ends = may() && Lockout.endingAll(report, account) == null;
        all.add(new Line("", "", "", null, null, processes(running.processes().size()), Flow.MUTED, "", List.of(Figures.percent(running.cpu()),
                AccountWords.memory(running.memoryKb()), ""), "", null, ends ? List.of(new Verb(t("end them all"), FineSigns.FAULT, hands
                ::endAll)) : List.of()));
        for (Running.Process one : running.processes()) {
            all.add(new Line("", "", "", Glyph.Kind.PULSE, one.cpu() >= 80 ? FineSigns.FAULT : one.cpu() >= 30
                    ? MapSigns.AMBER : MapSigns.GREEN, AccountWords.shortCommand(one.command()), Flow.TEXT, "", List.of(Figures.percent(one.cpu()),
                    AccountWords.memory(one.memoryKb()), Figures.lasted(Duration.ofSeconds(one.seconds()))), "", null, may() && Lockout
                    .endingProcess(report, account, one) == null ? List.of(new Verb(t("end"), () -> hands.end(one))) : List.of()));
        }
        return all;
    }
}
