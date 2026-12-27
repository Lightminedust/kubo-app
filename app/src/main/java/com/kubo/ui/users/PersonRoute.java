package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.model.users.Activity;
import com.kubo.model.users.Login;
import com.kubo.model.users.Reach.Gate;
import com.kubo.model.users.Reach.Pass;
import com.kubo.model.users.Reach.UpKind;
import com.kubo.model.users.RootAct;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Earth;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.users.PersonRows.Fact;
import com.kubo.ui.users.PersonRows.In;
import com.kubo.ui.users.PersonRows.Out;
import com.kubo.ui.users.PersonRows.Verb;
import com.kubo.ui.users.PersonRows.Wrong;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The way of one person, from top to bottom: the internet, each key and the password, the door, them, and what they get to. What
 * may be changed is changed on its own line, and what they did is told under it.
 */
final class PersonRoute extends ClickMap {

    /** One thing it did, on a day or at an hour. */
    private record Did(Instant at, String words, String beside, boolean refused) {
    }

    private static final double X = 20;
    private static final double WORDS = 80;
    private static final double LINE = 26;
    /** A line with what a key is held to under its name. */
    private static final double TWO = 42;
    private static final double KEYS = 92;
    private static final double DID = 19;
    /** Over the first of what it did. */
    private static final double DAYS = 18;
    /** From the right edge to where the days a key was used start. */
    private static final double BARS = 76 + 14 * 6;
    private static final int FEWEST = 2;
    private static final int MOST = 14;
    private static final Color LIT = Color.web("#10101a");
    private static final Color BLOCK = Color.web("#101019");

    private Person one;
    private PersonHands hands;
    private List<In> ins = List.of();
    private List<Out> outs = List.of();
    private List<Fact> facts = List.of();
    private List<Wrong> wrongs = List.of();
    private List<Verb> verbs = List.of();
    private boolean sets;
    /** What it asked of root, and when it came in: the first of them that there is, then the other where there is room. */
    private List<Did> asked = List.of();
    private List<Did> came = List.of();
    private String from = "";
    private boolean adds;
    private boolean gives;
    /** Whether what it asked of root is told on the line of root: not while nobody read that it may. */
    private boolean counts;
    private Tally acts = new Tally(new int[14], 0);
    private final Map<String, Tally> keys = new HashMap<>();

    PersonRoute() {
        super(true);
    }

    /** @param acting what the words do, null to only look */
    void show(Person person, PersonHands acting) {
        boolean other = one == null || person == null || !one.name().equals(person.name());
        one = person;
        hands = acting;
        keys.clear();
        if (person != null) {
            UsersReport report = person.report();
            PersonRows rows = new PersonRows(person, acting);
            ins = rows.ins();
            outs = rows.outs();
            facts = rows.facts();
            wrongs = rows.wrongs();
            verbs = rows.verbs();
            sets = rows.sets();
            adds = rows.adds();
            gives = rows.gives();
            counts = report.comings().actsRead() && person.reach().ups().stream().noneMatch(up -> up.kind() == UpKind.SUDO && up.pass()
                    == Pass.UNKNOWN);
            List<RootAct> its = report.comings().actsOf(person.account()).stream().filter(act -> !act.kubo()).toList();
            acts = Tally.acts(report, its.stream());
            asked = its.stream().limit(MOST).map(act -> new Did(act.at(), NowPanel.command(act), AccountWords.refused(act.outcome()), act
                    .refused())).toList();
            came = report.logins().stream().filter(login -> login.ok() && login.user().equals(person.name())).limit(MOST).map(login -> came(
                    person, login)).toList();
            from = from(report, person.name());
            for (In in : ins) {
                if (!in.key().isEmpty()) {
                    keys.put(in.key(), Tally.key(report, person.name(), in.key()));
                }
            }
        }
        if (other) {
            scrollTo(0);
        }
        paint();
    }

    /** With what and from where, or only from where when the log does not tell more. */
    private static Did came(Person person, Login login) {
        String with = AccountWords.how(person.account(), login.method(), login.key());
        return with.isEmpty() ? new Did(login.at(), login.from(), "", false) : new Did(login.at(), with, login.from(), false);
    }

    /** Where it came from, the last places first. */
    private static String from(UsersReport report, String name) {
        List<String> all = Routes.from(report, name);
        return all.isEmpty() ? "" : String.join(" · ", all.subList(0, Math.min(2, all.size()))) + (all.size() > 2 ? "  +" + (all.size() - 2) : "");
    }

    // How tall it is

    /** What a key is held to stands beside its name while there is room there, or under it. */
    private boolean beside(In in) {
        Tally tally = keys.get(in.key());
        double end = getWidth() - width(in.beside(), FineSigns.SAID) - 14;
        return in.said().isEmpty() || WORDS + width(in.name(), FineSigns.PLAIN) + 12 + width(in.said(), FineSigns.SAID) <= (tally != null
                && tally.sum() > 0 ? Math.min(end, getWidth() - BARS - 10) : end);
    }

    private double tall(In in) {
        return beside(in) ? LINE : TWO;
    }

    private double door() {
        return KEYS + ins.stream().mapToDouble(this::tall).sum() + (adds ? LINE : 0) - 2;
    }

    private double targets() {
        return door() + 53 + 50;
    }

    private double activity() {
        return targets() + outs.size() * LINE + (gives ? LINE : 0) + 4;
    }

    /** What is wrong and not said yet, and what is done to the whole of it: that stays in sight. */
    private double foot() {
        double all = told().size() * 21 + (cures().isEmpty() || aside() ? 0 : 23) + (sets ? 31 : 4);
        return !sets && told().isEmpty() ? 0 : 4 + all;
    }

    private List<Wrong> told() {
        return wrongs.stream().filter(wrong -> !wrong.told()).toList();
    }

    /** The cures of what a line above says already. */
    private List<Verb> cures() {
        return wrongs.stream().filter(Wrong::told).flatMap(wrong -> wrong.cures().stream()).toList();
    }

    /** Whether they stand at the end of the last line, or on one of their own. */
    private boolean aside() {
        return frame() + verbs.stream().mapToDouble(verb -> 18 + width(verb.words(), FineSigns.LINE)).sum() + 24 + cures().stream().mapToDouble(
                verb -> 16 + width(verb.words(), FineSigns.SAID)).sum() - 16 <= getWidth();
    }

    /** How wide what opens the settings is. */
    private static double frame() {
        return FineSigns.chip(t("settings")) + 6;
    }

    private List<Did> first() {
        return asked.isEmpty() ? came : asked;
    }

    private int lines(double h) {
        return Math.min(first().size(), (int) Math.max(FEWEST, Math.floor((h - foot() - activity() - DAYS) / DID)));
    }

    /** Where its sign ins start under what it asked of root. */
    private double under(double h) {
        return activity() + DAYS + lines(h) * DID + 20;
    }

    /** How many of them there is room for. */
    private int more(double h) {
        int room = (int) Math.floor((h - foot() - under(h) - DAYS) / DID);
        return asked.isEmpty() || room < Math.min(FEWEST, came.size()) ? 0 : Math.min(room, came.size());
    }

    @Override
    protected double beyond() {
        return 8;
    }

    @Override
    protected double content(double width) {
        return one == null ? 0 : activity() + DAYS + Math.max(1, lines(getHeight())) * DID + foot();
    }

    // Drawing

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (one == null) {
            return;
        }
        double foot = foot();
        gc.save();
        gc.beginPath();
        gc.rect(-8, 0, w + 16, h - foot);
        gc.closePath();
        gc.clip();
        double up = -Math.round(offset());
        head(gc, w, up);
        ways(gc, w, h - foot, up, t);
        person(gc, w, up + door(), t);
        targets(gc, w, h - foot, up + targets());
        double at = up + activity();
        did(gc, w, at, asked.isEmpty() ? t("sign ins") : t("asked of root"), first(), lines(h), PersonDays.View.ALL);
        if (more(h) > 0) {
            did(gc, w, up + under(h), t("sign ins"), came, more(h), PersonDays.View.SIGN_INS);
        }
        gc.restore();
        if (foot > 0) {
            foot(gc, w, h, h - foot);
        }
    }

    private void head(GraphicsContext gc, double w, double y) {
        Color ink = one.shut() ? MUTED : PeopleMap.colour(one.power());
        String when = one.seen();
        double seen = writeTo(gc, when, w, y + 8, one.seenInk(), FineSigns.LINE);
        double name = write(gc, cut(one.name(), FineSigns.TITLE, w - seen - 20), 0, y + 7, MapSigns.CYAN, FineSigns.TITLE);
        double room = w - seen - name - 28;
        String can = one.can();
        if (width(can, FineSigns.PLAIN) <= room) {
            write(gc, can, name + 14, y + 8, ink, FineSigns.PLAIN);
        }
        line(gc, 0, y + 25, w, y + 25, FineSigns.HAIR);
    }

    /** From the internet, through each key, down to the door. */
    private void ways(GraphicsContext gc, double w, double h, double up, double t) {
        boolean any = ins.stream().anyMatch(In::live);
        double end = up + door() - 14;
        double globe = up + 50;
        Color colour = any ? MapSigns.MAGENTA : FineSigns.DEAD;
        Strand strand = Strand.line(X, globe + 15, X, end);
        if (any) {
            FineSigns.cable(gc, strand, MapSigns.faded(colour, 0.8), 1.5);
            if (one.there()) {
                light(gc, strand, colour, 1, t, 0);
            }
        } else {
            FineSigns.dashed(gc, strand, colour, 1.3);
        }
        Earth.draw(gc, X, globe, 15, t, MapSigns.MAGENTA);
        write(gc, t("internet"), 46, globe - (from.isEmpty() ? 0 : 7), MapSigns.MAGENTA, NAME);
        write(gc, cut(from, FineSigns.SAID, w - 46), 46, globe + 8, QUIET, FineSigns.SAID);
        double y = up + KEYS;
        for (In in : ins) {
            way(gc, in, w, y, h);
            y += tall(in);
        }
        if (adds) {
            add(gc, t("add a key"), y - 1, h, hands::addKey);
        }
    }

    private void way(GraphicsContext gc, In in, double w, double y, double h) {
        double tall = tall(in);
        boolean hot = hands != null && y - 13 < h && over(-6, y - 13, w + 12, tall - 1);
        if (hot && !in.verbs().isEmpty()) {
            gc.setFill(LIT);
            gc.fillRoundRect(-6, y - 13, w + 12, tall - 1, 6, 6);
        }
        Color ink = in.live() ? in.ink() : FineSigns.DEAD;
        gc.setLineDashes(in.live() ? null : new double[]{2, 4});
        FineSigns.hook(gc, X, y - 9, y, X + 18, ink, 1.3);
        gc.setLineDashes();
        FineSigns.sign(gc, X + 19, y, 30, 20, in.sign(), in.live() ? in.ink() : in.ink().interpolate(FineSigns.DEAD, 0.6), in.live());
        double end = w;
        List<Verb> shown = hot ? in.verbs() : in.verbs().stream().filter(Verb::stays).toList();
        if (!shown.isEmpty()) {
            end = verbs(gc, shown, w, y) - 12;
        } else if (!in.beside().isEmpty()) {
            end -= writeTo(gc, in.beside(), w, y, in.besideInk(), FineSigns.SAID) + 14;
        }
        double name = width(in.name(), FineSigns.PLAIN);
        Tally tally = keys.get(in.key());
        // The days it was used stand under those of the other keys; a long name has their place.
        double bars = w - BARS;
        if (!hot && tally != null && tally.sum() > 0 && WORDS + name + 10 < bars && end > bars + 14 * 6) {
            FineSigns.bars(gc, bars, y + 6, tally.values(), tally.from(), FineSigns.VIOLET, 4, 2, 14);
            end = bars - 10;
        }
        word(gc, cut(in.name(), FineSigns.PLAIN, end - WORDS), WORDS, y, in.live() ? TEXT : MUTED, FineSigns.PLAIN, in.act());
        if (!beside(in)) {
            write(gc, cut(in.said(), FineSigns.SMALLEST, w - WORDS), WORDS, y + 17, in.saidInk(), FineSigns.SMALLEST);
        } else if (WORDS + name + 12 + width(in.said(), FineSigns.SAID) <= end) {
            write(gc, in.said(), WORDS + name + 12, y, in.saidInk(), FineSigns.SAID);
        }
    }

    private void add(GraphicsContext gc, String words, double y, double h, Runnable act) {
        boolean hot = y < h && hit(X, y - 12, WORDS - X + width(words, FineSigns.PLAIN) + 8, 24, act);
        FineSigns.plus(gc, X + 34, y, hot ? TEXT : QUIET);
        write(gc, words, WORDS, y, hot ? TEXT : MUTED, FineSigns.PLAIN);
    }

    /** The words that act, ending there, the last one at the edge. Gives back where what is before them ends. */
    private double verbs(GraphicsContext gc, List<Verb> all, double right, double y) {
        double x = right;
        for (int i = all.size() - 1; i >= 0; i--) {
            Verb verb = all.get(i);
            x -= width(verb.words(), FineSigns.SAID);
            word(gc, verb.words(), x, y, verb.ink(), FineSigns.SAID, verb.act());
            x -= i == 0 ? 0 : 16;
        }
        return x;
    }

    /** A word, underlined when it acts. Gives back how wide it is. */
    private double word(GraphicsContext gc, String words, double x, double y, Color ink, Font font, Runnable act) {
        double wide = width(words, font);
        boolean hot = act != null && hit(x - 7, y - 11, wide + 14, 22, act);
        write(gc, words, x, y, hot ? TEXT : ink, font);
        if (act != null) {
            line(gc, x, y + 9, x + wide, y + 9, hot ? MUTED : ink == MUTED ? FineSigns.UNDER : MapSigns.faded(ink, 0.4));
        }
        return wide;
    }

    /** The door, then them: who they are here, what opens for them, what runs as them. */
    private void person(GraphicsContext gc, double w, double door, double t) {
        SshdSettings sshd = one.report().sshd();
        Color colour = PeopleMap.colour(sshd);
        Gate gate = one.reach().gate();
        boolean shut = one.shut() || gate == Gate.NO_SHELL;
        String ssh = "ssh :" + (sshd.port().isEmpty() ? "22" : sshd.port());
        double wide = width(ssh, NAME);
        String takes = sshd.readable() ? PeopleMap.takes(sshd) : t("to read as root");
        double said = width(takes, FineSigns.SAID);
        line(gc, 0, door, X - 14, door, FineSigns.WALL);
        line(gc, X + 24 + wide + 10, door, w - said - 10, door, FineSigns.WALL);
        if (hands != null) {
            hit(X - 12, door - 14, wide + 42, 28, hands::door);
        }
        PeopleSigns.gate(gc, X, door, 26, colour);
        write(gc, ssh, X + 26, door, colour, NAME);
        writeTo(gc, takes, w, door, QUIET, FineSigns.SAID);
        double p = door + 53;
        Color its = shut ? FineSigns.DEAD : MapSigns.AMBER;
        Strand down = Strand.line(X, door + 14, X, p - 24);
        if (shut) {
            FineSigns.dashed(gc, down, its, 1.3);
            Flow.stop(gc, X, door + 22, FineSigns.FAULT);
        } else {
            FineSigns.cable(gc, down, its, 1.8);
        }
        gc.setFill(BLOCK);
        gc.fillRoundRect(-6, p - 27, w + 12, 54, 6, 6);
        PeopleSigns.framed(gc, 0, p, 45, 45, 32, one.name(), one.look(), shut ? QUIET : MapSigns.CYAN, !shut, t);
        double name = write(gc, cut(one.name(), FineSigns.WHO, w - 200), 60, p - 11, TEXT, FineSigns.WHO);
        write(gc, "uid " + one.account().uid(), 60 + name + 12, p - 11, QUIET, FineSigns.SAID);
        runs(gc, w, p - 11);
        double x = 60;
        for (Fact fact : fitting(w - x)) {
            x += word(gc, fact.words(), x, p + 9, fact.act() == null ? MUTED : TEXT.interpolate(MUTED, 0.45), FineSigns.SAID, fact.act()) + 16;
        }
    }

    /** All of them, or with the end of a long folder only, or without it: what it opens and until when is always told. */
    private List<Fact> fitting(double room) {
        List<Fact> its = facts;
        if (wide(its) > room) {
            its = its.stream().map(fact -> fact.words().startsWith("/") && fact.words().lastIndexOf('/') > 0 ? new Fact("…" + fact.words()
                    .substring(fact.words().lastIndexOf('/')), fact.act()) : fact).toList();
        }
        return wide(its) <= room ? its : its.stream().filter(fact -> !fact.words().startsWith("…")).toList();
    }

    private static double wide(List<Fact> facts) {
        return facts.stream().mapToDouble(fact -> width(fact.words(), FineSigns.SAID) + 16).sum() - 16;
    }

    private void runs(GraphicsContext gc, double w, double y) {
        if (!one.report().activityKnown(one.account())) {
            return;
        }
        Activity activity = one.report().activity(one.name());
        if (!activity.running()) {
            writeTo(gc, t("nothing runs"), w, y, QUIET, FineSigns.SAID);
            return;
        }
        String said = (activity.processes() == 1 ? t("1 program") : t("{0} programs", activity.processes())) + ", " + AccountWords.memory(activity
                .memoryKb());
        word(gc, said, w - width(said, FineSigns.SAID), y, MUTED, FineSigns.SAID, hands == null ? null : () -> hands.days(PersonDays.View
                .PROGRAMS));
    }

    private void targets(GraphicsContext gc, double w, double h, double top) {
        double y = top;
        boolean live = outs.stream().anyMatch(Out::live);
        int rows = outs.size();
        if (rows > 0) {
            gc.setStroke(live ? MapSigns.faded(MapSigns.AMBER, 0.8) : FineSigns.DEAD);
            gc.setLineWidth(1.5);
            gc.setLineDashes(live ? null : new double[]{2, 4});
            gc.strokeLine(X, top - 26, X, top + (rows - 1) * LINE - 8);
            gc.setLineDashes();
        }
        double chips = Math.min(150, outs.stream().filter(out -> out.sign() == null).mapToDouble(out -> FineSigns.chip(cut(out.name(), FineSigns
                .LINE, 128))).max().orElse(54));
        for (Out out : outs) {
            target(gc, out, w, y, h, chips);
            y += LINE;
        }
        if (gives) {
            add(gc, t("give more"), y - 1, h, hands::give);
        }
    }

    private void target(GraphicsContext gc, Out out, double w, double y, double h, double chips) {
        boolean hot = hands != null && y - 13 < h && over(-6, y - 13, w + 12, LINE - 1);
        Color ink = out.live() ? out.ink() : FineSigns.DEAD;
        gc.setLineDashes(out.live() ? null : new double[]{2, 4});
        FineSigns.hook(gc, X, y - 9, y, X + 14, ink, 1.5);
        gc.setLineDashes();
        MapSigns.arrow(gc, X + 20, y, 1, ink);
        double x = X + 21;
        if (out.sign() != null) {
            Glyph.drawThin(gc, out.sign(), x + 6, Math.round(y - 7), 14, ink);
            x += 28 + write(gc, cut(out.name(), FineSigns.LINE, w - x - 40), x + 28, y, out.live() ? TEXT : MUTED, FineSigns.LINE) + 12;
        } else {
            double wide = FineSigns.chip(cut(out.name(), FineSigns.LINE, 128));
            FineSigns.chip(gc, x, y, wide, 20, cut(out.name(), FineSigns.LINE, 128), ink, false);
            x += chips + 11;
        }
        double end = w;
        boolean counted = out.acts() && counts;
        if (!out.verbs().isEmpty() && (!counted || hot)) {
            end = verbs(gc, hot ? out.verbs() : out.verbs().stream().map(verb -> new Verb(verb.words(), FineSigns.DEAD, verb.act())).toList(), w,
                    y) - 10;
        } else if (counted) {
            FineSigns.bars(gc, w - 14 * 6 + 2, y + 6, acts.values(), acts.from(), MapSigns.AMBER, 4, 2, 15);
            String many = acts.sum() + (acts.sum() > 0 && one.report().comings().actsSince() != null ? "+" : "");
            end = w - 14 * 6 - 6 - width(many, FineSigns.LINE);
            write(gc, many, end, y, TEXT, FineSigns.LINE);
            end -= 10;
        }
        // The place of the word that changes it is taken by what was asked of root: what is said of it does the same.
        word(gc, cut(out.said(), FineSigns.SAID, end - x), x, y, out.saidInk(), FineSigns.SAID, counted && !out.verbs().isEmpty() ? out.verbs()
                .get(0).act() : null);
    }

    /** @param many how many of them there is room for */
    private void did(GraphicsContext gc, double w, double y, String title, List<Did> all, int many, PersonDays.View view) {
        write(gc, title, 0, y, MapSigns.CYAN, NAME);
        if (hands != null) {
            String every = t("everything");
            word(gc, every, w - width(every, FineSigns.SAID), y, MUTED, FineSigns.SAID, () -> hands.days(view));
        }
        line(gc, 0, y + 15, w, y + 15, FineSigns.HAIR);
        y += 28;
        if (all.isEmpty()) {
            UsersReport report = one.report();
            boolean read = !report.signInsFrom().isEmpty();
            write(gc, read ? t("nothing in two weeks") : t("to read as root"), 0, y, QUIET, FineSigns.SAID);
            return;
        }
        List<Did> its = all.subList(0, many);
        double hours = its.stream().mapToDouble(each -> width(hour(each.at()), FineSigns.SAID)).max().orElse(0) + 12;
        for (Did each : its) {
            write(gc, hour(each.at()), 0, y, QUIET, FineSigns.SAID);
            double end = w;
            if (!each.beside().isEmpty()) {
                end -= writeTo(gc, each.beside(), w, y, each.refused() ? FineSigns.FAULT : QUIET, FineSigns.SAID) + 12;
            }
            write(gc, cut(each.words(), FineSigns.LINE, end - hours), hours, y, each.refused() ? MUTED : TEXT, FineSigns.LINE);
            y += DID;
        }
    }

    private String hour(Instant at) {
        UsersReport report = one.report();
        LocalDate day = AccountWords.there(at, report).toLocalDate();
        return day.equals(AccountWords.clock(report).toLocalDate()) ? AccountWords.when(at, report) : AccountWords.day(day, report);
    }

    private void foot(GraphicsContext gc, double w, double h, double top) {
        if (content(w) > h + 1) {
            line(gc, 0, top, w, top, FineSigns.HAIR);
        }
        double y = top + 14;
        for (Wrong wrong : told()) {
            double end = wrong.cures().isEmpty() ? w : verbs(gc, wrong.cures(), w, y) - 14;
            write(gc, cut(wrong.words(), FineSigns.LINE, end), 0, y, wrong.ink(), FineSigns.LINE);
            y += 21;
        }
        List<Verb> cures = cures();
        if (!cures.isEmpty() && !aside()) {
            double x = 0;
            for (Verb verb : cures) {
                x += word(gc, verb.words(), x, y, verb.ink(), FineSigns.LINE, verb.act()) + 16;
            }
        }
        if (!sets) {
            return;
        }
        double at = h - 14;
        double x = frame();
        boolean hot = hit(0, at - 13, x, 26, hands::settings);
        FineSigns.chip(gc, 0, at, x, 24, t("settings"), MapSigns.CYAN, hot);
        for (Verb verb : verbs) {
            x += 18 + word(gc, verb.words(), x + 18, at, verb.ink(), FineSigns.LINE, verb.act());
        }
        if (!cures.isEmpty() && aside()) {
            verbs(gc, cures, w, at);
        }
    }

    @Override
    protected boolean menu(MouseEvent event) {
        if (one == null || hands == null) {
            return false;
        }
        hands.menu(new double[]{event.getScreenX(), event.getScreenY()});
        return true;
    }
}
