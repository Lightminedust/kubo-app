package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.users.Account;
import com.kubo.model.users.AccountChange;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Login;
import com.kubo.model.users.Power;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.Standing;
import com.kubo.model.users.Trouble;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Earth;
import com.kubo.ui.Face;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import com.kubo.users.KnownAccounts;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Who gets in to the server and what they get to, in one drawing: the internet, those it sends that are refused, the door of ssh,
 * and behind it everybody, by what they can do, each with a line to where it ends.
 *
 * <p>With many of them, those who can do the least become small, then only the first ones are drawn, the others one click away.
 */
final class PeopleMap extends ClickMap {

    interface Hands {
        /** Shows this one alone, or everybody again when it was the one. */
        void open(Account account);

        /** @param at where on the screen the right click was */
        void menu(Account account, double[] at);

        /** How ssh lets in. */
        void door();

        /** Who was refused. */
        void tries();

        /** What was asked of root, by everybody. */
        void acts();

        /** Reads as root what the account may not see, or null when that would say nothing more. */
        Runnable read();
    }

    /** Somebody with what is drawn of them, worked out once for each reading. */
    private record Drawn(Person one, Power power, String under, Color ink, String brief, Color briefInk, Tally comings,
                         List<Target> targets, List<Target.RootWay> ways) {
    }

    /** Some of one kind. */
    private record Block(Power power, double y, double pitch, List<Drawn> rows, List<Drawn> small, int left, double end) {
        double row(int i) {
            return y + (pitch == ROW ? 33 : 31) + i * pitch;
        }

        double small(int line) {
            return y + 31 + line * LINE;
        }
    }

    private record Plan(double w, double h, List<Block> blocks, List<Spot> shut, double shutY, Spot programs, List<Spot> quiet, double tall) {
        /** How many are told as a number only. */
        int left() {
            return blocks.stream().mapToInt(Block::left).sum();
        }
    }

    private record Spot(Person one, double x, double y) {
    }

    private static final double EARTH = 37;
    private static final double TRUNK = 44;
    private static final double NODE = 74;
    private static final double FRAME = 95;
    private static final double NAMES = 148;
    private static final double DOOR = 112;
    private static final double FIRST = 155;
    private static final double ROW = 44;
    private static final double CLOSE = 37;
    private static final double LINE = 34;
    private static final double CELL = 150;
    /** A program's account, with what it holds in memory. */
    private static final double PROGRAM = 205;
    private static final double APART = 200;
    /** How many who are as strong as root are drawn when there is no room for all. */
    private static final int FEW = 5;
    /** The closest they are drawn, see {@link Size}. */
    private static final int LAST = 4;
    private static final double DIM = 0.3;
    private static final List<Power> OPEN = List.of(Power.ROOT, Power.SOME, Power.OWN, Power.UNREAD);

    private UsersReport report = UsersReport.EMPTY;
    private List<Drawn> all = List.of();
    private List<Person> programs = List.of();
    private Map<String, Long> refused = Map.of();
    private Tally tries = new Tally(new int[0], 0);
    private int addresses;
    private int acts;
    private String chosen = "";
    private String wanted = "";
    private final Set<Power> whole = EnumSet.noneOf(Power.class);
    private boolean programsShown;
    /** Whether the programs that run have the place that is left. */
    private boolean running = true;
    private Hands hands;
    private Plan plan;

    PeopleMap() {
        super(true);
        setFocusTraversable(true);
        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.UP) {
                step(event.getCode() == KeyCode.DOWN ? 1 : -1);
                event.consume();
            }
        });
    }

    void setHands(Hands hands) {
        this.hands = hands;
    }

    // What is known

    void show(UsersReport read, KnownAccounts.News news) {
        report = read;
        Map<String, String> told = new HashMap<>();
        for (AccountChange change : news.changes()) {
            told.putIfAbsent(change.account(), AccountWords.said(change, read));
        }
        all = inOrder(read).stream().map(one -> drawn(one, told.get(one.name()))).toList();
        programs = read.everyone().stream().map(account -> Person.of(read, account)).filter(Person::quiet).sorted(Comparator.comparingLong(
                one -> -memory(one))).toList();
        tries = Tally.refused(read);
        refused = read.failures().stream().filter(one -> java.time.Duration.between(one.at(), read.now()).toHours() < 24 && !one.from()
                .isEmpty()).collect(Collectors.groupingBy(Login::from, Collectors.counting()));
        addresses = (int) read.logins().stream().filter(Login::ok).map(Login::from).filter(from -> !from.isEmpty()).distinct().count();
        acts = (int) read.comings().acts().stream().filter(one -> !one.kubo()).count();
        plan = null;
        paint();
    }

    /** Everybody but the programs nobody signs in as: what is wrong first, who may not come in last. */
    static List<Person> inOrder(UsersReport report) {
        return report.everyone().stream().map(account -> Person.of(report, account)).filter(one -> !one.quiet()).sorted(Comparator
                .comparingInt(PeopleMap::weight).thenComparing(one -> !one.name().equals("root")).thenComparingInt(one -> one.account().uid()))
                .toList();
    }

    private static int weight(Person one) {
        return one.grave() ? 0 : one.shut() ? 3 : !one.troubles().isEmpty() ? 1 : 2;
    }

    private Drawn drawn(Person one, String fresh) {
        Trouble worst = one.troubles().isEmpty() ? null : one.troubles().get(0);
        Color ink = worst == null ? fresh == null ? QUIET : MapSigns.AMBER : worst.grave() ? FineSigns.FAULT : MapSigns.AMBER;
        String under = worst != null ? AccountWords.said(worst, report, one.account()) : fresh != null ? fresh : one.enters();
        String brief = worst != null ? AccountWords.brief(worst) : one.when();
        Power power = one.shut() ? Power.SHUT : one.power();
        List<Target> targets = switch (power) {
            case SOME -> Target.commands(one.reach());
            case OWN -> Target.own(one);
            default -> List.of();
        };
        // What it runs as root says more than the last time it was there.
        if (worst == null && power == Power.SOME && !one.there() && !targets.isEmpty()) {
            brief = targets.get(0).name() + (targets.size() > 1 ? " +" + (targets.size() - 1) : "");
        }
        return new Drawn(one, power, under, ink, brief, worst != null ? ink : one.seenInk(), Tally.comings(report, one.name()), targets,
                power == Power.ROOT ? Target.root(one) : List.of());
    }

    int count() {
        return all.size();
    }

    /** Only everybody, without what the programs take. */
    void withoutPrograms() {
        running = false;
    }

    /** What runs as it holds in memory, 0 when nothing does or when that is not known. */
    private long memory(Person one) {
        return report.activityKnown(one.account()) ? report.activity(one.name()).memoryKb() : 0;
    }

    /** Only those whose name, or a key of theirs, has these letters in it. */
    void find(String words) {
        wanted = words == null ? "" : words.strip().toLowerCase(Locale.ROOT);
        plan = null;
        scrollTo(0);
        paint();
    }

    private boolean found(Person one) {
        return wanted.isEmpty() || one.name().toLowerCase(Locale.ROOT).contains(wanted) || !byKey(one).isEmpty();
    }

    /** The key it was found by when its name does not have these letters, or nothing. */
    private String byKey(Person one) {
        return wanted.isEmpty() || one.name().toLowerCase(Locale.ROOT).contains(wanted) ? "" : one.account().keys().stream().map(
                AuthorizedKey::label).filter(label -> label.toLowerCase(Locale.ROOT).contains(wanted)).findFirst().orElse("");
    }

    /** Lights this one and its way, or nobody's. */
    void choose(String name) {
        chosen = name == null ? "" : name;
        if (programs.stream().anyMatch(one -> one.name().equals(chosen))) {
            programsShown = true;
        }
        for (Drawn drawn : all) {
            Power power = drawn.power();
            if (drawn.one().name().equals(chosen) && !shown(chosen)) {
                whole.add(power);
            }
        }
        plan = null;
        if (!chosen.isEmpty()) {
            follow();
        }
        paint();
    }

    private boolean shown(String name) {
        Plan its = plan(getWidth(), getHeight());
        return its.blocks().stream().anyMatch(block -> block.rows().stream().anyMatch(one -> one.one().name().equals(name)) || block.small()
                .stream().anyMatch(one -> one.one().name().equals(name))) || its.shut().stream().anyMatch(spot -> spot.one().name().equals(name));
    }

    void showPrograms(boolean shown) {
        programsShown = shown;
        plan = null;
        paint();
    }

    /** The next one, or the one before, as they follow each other on the map. */
    private void step(int by) {
        if (hands == null) {
            return;
        }
        List<Person> order = new ArrayList<>();
        Plan its = plan(getWidth(), getHeight());
        its.blocks().forEach(block -> {
            block.rows().forEach(one -> order.add(one.one()));
            block.small().forEach(one -> order.add(one.one()));
        });
        its.shut().forEach(spot -> order.add(spot.one()));
        its.quiet().forEach(spot -> order.add(spot.one()));
        int now = order.stream().map(Person::name).toList().indexOf(chosen);
        int next = now < 0 ? by > 0 ? 0 : order.size() - 1 : now + by;
        if (next >= 0 && next < order.size()) {
            hands.open(order.get(next).account());
        }
    }

    // Where everything is

    @Override
    protected double beyond() {
        return 8;
    }

    @Override
    protected double content(double width) {
        return plan(width, getHeight()).tall();
    }

    /** How tall it is where it may be so tall at most: as what it has to tell, and no more. */
    double tall(double width, double most) {
        return Math.min(most, Math.ceil(dressed(() -> plan(width, most).tall())));
    }

    @Override
    protected double[] picked() {
        Plan its = plan(getWidth(), getHeight());
        for (Block block : its.blocks()) {
            for (int i = 0; i < block.rows().size(); i++) {
                if (block.rows().get(i).one().name().equals(chosen)) {
                    return new double[]{i == 0 ? block.y() - 20 : block.row(i) - 26, block.row(i) + 26};
                }
            }
            for (int i = 0; i < block.small().size(); i++) {
                if (block.small().get(i).one().name().equals(chosen)) {
                    double y = block.small(i / across(its.w(), CELL));
                    return new double[]{y - 20, y + 20};
                }
            }
        }
        List<Spot> spots = new ArrayList<>(its.shut());
        spots.addAll(its.quiet());
        return spots.stream().filter(spot -> spot.one().name().equals(chosen)).findFirst().map(spot -> new double[]{spot.y() - 24, spot.y()
                + 24}).orElse(null);
    }

    private static int across(double w, double cell) {
        return Math.max(1, (int) Math.floor((w - FRAME) / cell));
    }

    /** Everything stands where the letters it was measured in left it room. */
    @Override
    protected void forget() {
        plan = null;
    }

    private Plan plan(double w, double h) {
        if (plan == null || plan.w() != w || plan.h() != h) {
            // From everybody at length to only a few of each.
            Size size = new Size(0, 1, FEW, false);
            Plan made = plan(w, h, size);
            while (size.step() < LAST && made.tall() > h) {
                size = new Size(size.step() + 1, 1, FEW, false);
                made = plan(w, h, size);
            }
            // What is left of the height goes to those who are drawn small, then to the others.
            for (boolean small = true; size.step() == LAST; small = false) {
                Size more = small ? new Size(LAST, size.lines() + 1, FEW, false) : new Size(LAST, size.lines(), size.few() + 1, false);
                Plan next = plan(w, h, more);
                while (next.tall() <= h && next.left() < made.left()) {
                    size = more;
                    made = next;
                    more = small ? new Size(LAST, size.lines() + 1, FEW, false) : new Size(LAST, size.lines(), size.few() + 1, false);
                    next = plan(w, h, more);
                }
                if (!small) {
                    break;
                }
            }
            if (size.step() > 1) {
                Plan next = plan(w, h, new Size(size.step(), size.lines(), size.few(), true));
                made = next.tall() <= h ? next : made;
            }
            plan = made;
        }
        return plan;
    }

    /**
     * How everybody is drawn.
     *
     * @param step  0 with everybody at length, 1 with those who only have a folder small, 2 with those of some commands too, 3 with
     *              the others closer, 4 with only the first of each
     * @param lines how many lines of small ones there are at step 4
     * @param few   how many of those who are as strong as root are drawn at step 4
     * @param some  those of some commands are at length whatever the step
     */
    private record Size(int step, int lines, int few, boolean some) {
    }

    private Plan plan(double w, double h, Size size) {
        int step = size.step();
        List<Block> blocks = new ArrayList<>();
        double y = FIRST;
        int cells = across(w, CELL);
        for (Power power : OPEN) {
            List<Drawn> its = all.stream().filter(one -> one.power() == power && found(one.one())).toList();
            if (its.isEmpty()) {
                continue;
            }
            boolean small = power != Power.ROOT && step >= (power == Power.SOME ? size.some() ? LAST + 1 : 2 : 1);
            double pitch = power == Power.ROOT && step >= 3 ? CLOSE : ROW;
            int most = step < LAST || whole.contains(power) ? its.size() : small ? cells * (power == Power.SOME ? 1 : size.lines()) : size.few();
            // One more is shorter than the word that says there is one more.
            if (its.size() - most == 1 && !small) {
                most++;
            }
            List<Drawn> some = its.subList(0, Math.min(most, its.size()));
            int left = its.size() - some.size();
            Block block = new Block(power, y, pitch, small ? List.of() : some, small ? some : List.of(), left, 0);
            double end = small ? block.small((some.size() - 1) / cells) + 35 : block.row(some.size() - 1) + (pitch == ROW ? 47 : 44);
            if (power == Power.ROOT) {
                // Root is drawn in the middle of them, with what was asked of it under its name.
                end = Math.max(end, (block.row(0) + block.row(some.size() - 1)) / 2 + 88);
            }
            if (left > 0) {
                end += small ? 18 : 0;
            }
            blocks.add(new Block(power, y, pitch, block.rows(), block.small(), left, end));
            y = end;
        }
        // Those nothing gets in as, and the programs, on the lines that are left.
        List<Person> shut = all.stream().filter(one -> one.power() == Power.SHUT && found(one.one())).map(Drawn::one).toList();
        List<Person> quiet = programs.stream().filter(this::found).toList();
        List<Spot> spots = new ArrayList<>();
        double shutY = y;
        double left = shut.isEmpty() ? NODE + 14 : NODE + 14 + Flow.width(title(Power.SHUT), FineSigns.HEAD) + 10 + Flow.width(String.valueOf(
                shut.size()), FineSigns.LINE) + 26;
        double x = left;
        double taken = left;
        for (Person one : shut) {
            double wide = PeopleSigns.WIDE + 10 + Math.max(Flow.width(one.name(), FineSigns.HEAD), Flow.width(ended(one), FineSigns.SAID));
            if (x > left && x + wide > w) {
                x = left;
                y += LINE + 6;
            }
            spots.add(new Spot(one, x, y));
            taken = x + wide;
            x += Math.max(APART, wide + 24);
        }
        Spot chip = null;
        if (!quiet.isEmpty()) {
            double wide = FineSigns.chip(named(quiet.size()));
            if (!shut.isEmpty() && taken + 18 + wide > w) {
                taken = left;
                y += LINE + 6;
            }
            chip = new Spot(null, shut.isEmpty() ? left : Math.min(w - wide, Math.max(taken + 18, w - wide - 14)), y);
        }
        // Asked for, all of them; or else those that run, the one that takes the most first, on the lines that are left.
        List<Spot> unfolded = new ArrayList<>();
        int each = across(w, PROGRAM);
        int most = programsShown || !wanted.isEmpty() ? quiet.size() : !running ? 0 : each * (int) Math.max(0, Math.floor((h - y - 20 - LINE - 8)
                / 26 + 1));
        List<Person> its = programsShown || !wanted.isEmpty() ? quiet : quiet.stream().filter(one -> memory(one) > 0).limit(most).toList();
        for (int i = 0; i < its.size(); i++) {
            if (i % each == 0) {
                y += i == 0 ? LINE + 8 : 26;
            }
            unfolded.add(new Spot(its.get(i), FRAME + i % each * ((w - FRAME) / each), y));
        }
        boolean any = !shut.isEmpty() || !quiet.isEmpty();
        return new Plan(w, h, blocks, spots, any ? shutY : -1, chip, unfolded, any ? y + 20 : y - 12);
    }

    private static String named(int programs) {
        return programs == 1 ? t("1 program's account") : t("{0} programs' accounts", programs);
    }

    /** Why nothing gets in as it, and since when that is so when it is known. */
    private String ended(Person one) {
        Standing standing = report.standing(one.name());
        return standing.expiry() == Standing.Expiry.EXPIRED && standing.expires() != null ? t("ended on {0}", AccountWords.day(standing.expires(),
                report)) : one.state();
    }

    // Drawing

    static String title(Power power) {
        return switch (power) {
            case ROOT -> Words.context("people", "everything, as root");
            case SOME -> Words.context("people", "some commands as root");
            case OWN -> Words.context("people", "their own folder");
            case UNREAD -> t("to read as root");
            case SHUT -> Words.context("people", "nobody gets in");
        };
    }

    static Color colour(Power power) {
        return switch (power) {
            case ROOT -> MapSigns.AMBER;
            case SOME -> MapSigns.CYAN;
            case OWN -> MapSigns.GREEN;
            case UNREAD -> MUTED;
            case SHUT -> FineSigns.DEAD;
        };
    }

    /** Where the columns are at this width. */
    private record Columns(double bars, double bar, double count, double start, double way, double chip, double turn, double tip, double root) {
        static Columns of(double w) {
            double more = w - 850;
            double bars = Math.round(392 + Math.max(-100, Math.min(220, more * 0.35)));
            double bar = more > 260 ? 8 : more > 130 ? 6 : more < -140 ? 3 : 5;
            double count = bars + 14 * (bar + 2) + 28;
            double start = count + 16;
            return new Columns(bars, bar, count, start, start + 14, start + 89, w - 133, w - 102, w - 62);
        }
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        Plan its = plan(w, h);
        double up = -Math.round(offset());
        Columns columns = Columns.of(w);
        trunk(gc, its, up);
        internet(gc, w, up, t);
        for (Block block : its.blocks()) {
            block(gc, block, columns, w, h, up, t);
        }
        if (its.shutY() >= 0) {
            shut(gc, its, w, up, t);
        }
    }

    private boolean far(Person one) {
        return !chosen.isEmpty() && !one.name().equals(chosen);
    }

    /** From the door to each kind, the colour of the nearest one on top. */
    private void trunk(Brush gc, Plan its, double up) {
        double from = up + DOOR + 21;
        if (its.shutY() >= 0) {
            gc.setLineDashes(2, 5);
            double top = its.blocks().isEmpty() ? from : up + its.blocks().get(its.blocks().size() - 1).y() + 10;
            FineSigns.hook(gc, TRUNK, top, up + its.shutY(), NODE - 6, MapSigns.faded(FineSigns.DEAD, 0.8), 1.6);
            gc.setLineDashes();
        }
        for (int i = its.blocks().size() - 1; i >= 0; i--) {
            Block block = its.blocks().get(i);
            FineSigns.hook(gc, TRUNK, from, up + block.y(), NODE - 6, colour(block.power()), 1.6);
        }
    }

    // The internet, and the door

    private void internet(Brush gc, double w, double up, double t) {
        double y = up + 40;
        if (report.sshd().absent()) {
            FineSigns.cable(gc, Flow.Strand.line(TRUNK, y + 22, TRUNK, up + DOOR - 21), MapSigns.CYAN, 1.5);
            MapSigns.laptop(gc, TRUNK, y, 62, true, false);
            write(gc, t("its keyboard"), 98, up + 34, MapSigns.CYAN, FineSigns.HEAD);
            double at = Math.max(250, Math.round(w * 0.33));
            door(gc, w, up + DOOR, report.failuresRead() && tries.sum() == 0 ? -1 : refused(gc, at, up, w));
            return;
        }
        gc.setStroke(MapSigns.faded(MapSigns.MAGENTA, 0.8));
        gc.setLineWidth(1.5);
        gc.strokeLine(TRUNK + 0.5, y + EARTH, TRUNK + 0.5, up + DOOR - 21);
        Earth.draw(gc, TRUNK, y, EARTH, t, MapSigns.MAGENTA);
        write(gc, t("internet"), 98, up + 26, MapSigns.MAGENTA, FineSigns.HEAD);
        if (!report.signInsFrom().isEmpty()) {
            write(gc, addresses == 1 ? t("1 address came in") : t("{0} addresses came in", addresses), 98, up + 45, QUIET, FineSigns.SAID);
        }
        double x = Math.max(250, Math.round(w * 0.33));
        double cross = refused(gc, x, up, w);
        door(gc, w, up + DOOR, cross);
    }

    /** Those who were refused at the door in a day. Gives back where they are stopped, or a negative number. */
    private double refused(Brush gc, double x, double up, double w) {
        if (!report.failuresRead()) {
            Runnable read = hands == null ? null : hands.read();
            double wide = write(gc, t("refused tries"), x, up + 26, MUTED, FineSigns.LINE);
            asRoot(gc, x + wide + 12, up + 26, read);
            return -1;
        }
        int day = tries.sum();
        if (day == 0) {
            write(gc, t("nobody was refused in 24 h"), x, up + 26, QUIET, FineSigns.LINE);
            return -1;
        }
        // A log that is read back less than a day has at least that many.
        double at = x + write(gc, day + (tries.from() > 0 ? "+" : ""), x, up + 25, FineSigns.FAULT, FineSigns.MANY) + 9;
        at += write(gc, day == 1 ? t("try refused in 24 h") : t("tries refused in 24 h"), at, up + 26, MUTED, FineSigns.LINE) + 10;
        if (hands != null) {
            verbAt(gc, t("see"), at, up + 26, hands::tries);
        }
        FineSigns.bars(gc, x, up + 68, tries.values(), tries.from(), FineSigns.FAULT, 5, 3, 28);
        double beside = x + 230;
        List<Map.Entry<String, Long>> worst = refused.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()
                .thenComparing(Map.Entry.comparingByKey())).limit(2).toList();
        double names = worst.stream().mapToDouble(one -> Flow.width(one.getKey(), FineSigns.LINE)).max().orElse(0);
        if (beside + names + 70 < w) {
            for (int i = 0; i < worst.size(); i++) {
                write(gc, worst.get(i).getKey(), beside, up + 41 + i * 18, TEXT, FineSigns.LINE);
                write(gc, times(worst.get(i).getValue()), beside + names + 14, up + 41 + i * 18, QUIET, FineSigns.SAID);
            }
        }
        double cross = Math.round(Math.min(w - 230, Math.max(x + 250, w * 0.7)));
        gc.beginPath();
        gc.moveTo(TRUNK + 34, up + 62);
        gc.quadraticCurveTo(TRUNK + 38, up + 82, TRUNK + 54, up + 82);
        gc.lineTo(cross - 8, up + 82);
        gc.quadraticCurveTo(cross, up + 82, cross, up + 90);
        gc.lineTo(cross, up + DOOR - 9);
        gc.setStroke(MapSigns.faded(FineSigns.FAULT, 0.75));
        gc.setLineWidth(1.3);
        gc.setLineDashes(3, 4);
        gc.stroke();
        gc.setLineDashes();
        return cross;
    }

    static String times(long many) {
        return many == 1 ? t("once") : t("{0} times", many);
    }

    /** What only root is told: the word that asks for it, when there is one. */
    private void asRoot(Brush gc, double x, double y, Runnable read) {
        if (read == null) {
            write(gc, t("to read as root"), x, y, QUIET, FineSigns.LINE);
        } else {
            verbAt(gc, t("to read as root"), x, y, read);
        }
    }

    /** A word that acts, underlined. Gives back how wide it is. */
    private double verbAt(Brush gc, String words, double x, double y, Runnable act) {
        return act(gc, words, x, y, MUTED, FineSigns.LINE, act);
    }

    private double act(Brush gc, String words, double x, double y, Color ink, Font font, Runnable act) {
        double wide = Flow.width(words, font);
        boolean hot = hit(x - 6, y - 11, wide + 12, 23, act);
        write(gc, words, x, y, hot ? TEXT : ink, font);
        line(gc, x, y + 10, x + wide, y + 10, hot ? MUTED : FineSigns.UNDER);
        return wide;
    }

    static Color colour(SshdSettings sshd) {
        return !sshd.readable() ? MUTED : sshd.absent() ? MapSigns.CYAN : sshd.passwordsAccepted() ? MapSigns.AMBER : MapSigns.GREEN;
    }

    /** What the door takes, in a few words. */
    static String takes(SshdSettings sshd) {
        return sshd.passwordsAccepted() ? sshd.keys() ? t("keys and passwords") : t("passwords") : t("keys only");
    }

    static String root(SshdSettings sshd) {
        return sshd.rootLogin().equals("no") ? t("root: never") : sshd.rootPassword() && sshd.passwordsAccepted() ? t("root: password too") : t(
                "root: with a key");
    }

    private void door(Brush gc, double w, double y, double cross) {
        SshdSettings sshd = report.sshd();
        Color colour = colour(sshd);
        // The wall stops for everything that stands on it.
        List<double[]> gaps = new ArrayList<>();
        gaps.add(new double[]{TRUNK - 21, TRUNK + 21});
        double x = NODE + 2;
        double from = x - 6;
        x += write(gc, Routes.door(report), x, y, colour, FineSigns.HEAD) + 12;
        if (sshd.absent()) {
            x += write(gc, t("password"), x, y, MUTED, FineSigns.LINE) + 12;
        } else if (sshd.readable()) {
            x += write(gc, takes(sshd) + " · " + root(sshd), x, y, MUTED, FineSigns.LINE) + 12;
            if (hands != null) {
                x += verbAt(gc, t("change"), x, y, hands::door);
            }
        } else {
            double wide = Flow.width(t("to read as root"), FineSigns.LINE);
            asRoot(gc, x, y, hands == null ? null : hands.read());
            x += wide;
        }
        gaps.add(new double[]{from, x + 8});
        if (cross > x + 24) {
            gaps.add(new double[]{cross - 9, cross + 9});
            Flow.stop(gc, cross, y, FineSigns.FAULT);
        }
        int many = report.everyone().size();
        String accounts = many == 1 ? t("1 account") : t("{0} accounts", many);
        double end = w - 22;
        String place = sshd.absent() ? com.kubo.here.Here.name() : t("server");
        double server = end - Flow.width(accounts, FineSigns.LINE) - 10 - Flow.width(place, FineSigns.HEAD);
        if (server > x + 40) {
            write(gc, place, server, y, MapSigns.CYAN, FineSigns.HEAD);
            writeTo(gc, accounts, end, y, MUTED, FineSigns.LINE);
            gaps.add(new double[]{server - 8, end + 6});
        }
        double at = 0;
        for (double[] gap : gaps) {
            if (gap[0] > at) {
                line(gc, at, y, gap[0], y, FineSigns.WALL);
            }
            at = Math.max(at, gap[1]);
        }
        if (at < w) {
            line(gc, at, y, w, y, FineSigns.WALL);
        }
        if (hands != null && !sshd.absent()) {
            hit(TRUNK - 18, y - 22, 36, 44, hands::door);
        }
        PeopleSigns.gate(gc, TRUNK, y, 40, colour);
    }

    // Everybody

    private void block(Brush gc, Block block, Columns its, double w, double h, double up, double t) {
        double y = up + block.y();
        Color colour = colour(block.power());
        FineSigns.node(gc, NODE, y, colour, block.power() != Power.UNREAD);
        double end = NODE + 14 + write(gc, title(block.power()), NODE + 14, y, colour == MUTED ? MUTED : colour, FineSigns.HEAD) + 10;
        int many = block.rows().size() + block.small().size() + block.left();
        end += write(gc, String.valueOf(many), end, y, QUIET, FineSigns.LINE);
        if (block.power() == Power.UNREAD && hands != null && hands.read() != null) {
            verbAt(gc, t("become root"), end + 16, y, hands.read());
        }
        if (!block.rows().isEmpty()) {
            if (block.y() == FIRST || block.power() == Power.ROOT) {
                comings(gc, its, y);
            }
            double middle = up + (block.row(0) + block.row(block.rows().size() - 1)) / 2;
            boolean ends = block.power() == Power.ROOT;
            // The way of the one that is looked at goes over the others.
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < block.rows().size(); i++) {
                    Drawn one = block.rows().get(i);
                    double at = up + block.row(i);
                    if (pass == 1 == one.one().name().equals(chosen) && at > -30 && at < h + 30) {
                        gc.setGlobalAlpha(far(one.one()) ? DIM : 1);
                        if (ends) {
                            toRoot(gc, one, its, at, middle, t);
                        } else {
                            toTargets(gc, one, its, at, w, t);
                        }
                        gc.setGlobalAlpha(1);
                    }
                }
            }
            for (int i = block.rows().size() - 1; i >= 0; i--) {
                row(gc, block.rows().get(i), its, colour, y + 6, up + block.row(i), h, t);
            }
            if (ends) {
                root(gc, its, middle);
            }
            if (block.left() > 0) {
                more(gc, block, FRAME + 7, up + block.row(block.rows().size() - 1) + 26);
            }
            return;
        }
        int cells = across(w, CELL);
        for (int i = 0; i < block.small().size(); i++) {
            small(gc, block.small().get(i), FRAME + i % cells * CELL, up + block.small(i / cells), colour, h, t);
        }
        if (block.left() > 0) {
            more(gc, block, FRAME + 7, up + block.small((block.small().size() - 1) / cells) + 29);
        }
    }

    private void more(Brush gc, Block block, double x, double y) {
        act(gc, t("{0} more", block.left()), x, y, MUTED, FineSigns.LINE, () -> {
            whole.add(block.power());
            plan = null;
            paint();
        });
    }

    private void comings(Brush gc, Columns its, double y) {
        if (!report.signInsFrom().isEmpty()) {
            writeTo(gc, t("sign ins"), its.count(), y, QUIET, FineSigns.SAID);
        } else if (hands != null && hands.read() != null) {
            String words = t("sign ins");
            double wide = Flow.width(words, FineSigns.SAID);
            act(gc, words, its.count() - wide, y, QUIET, FineSigns.SAID, hands.read());
        }
    }

    /** The one whose way is looked at, or everybody. */
    private void row(Brush gc, Drawn drawn, Columns its, Color colour, double from, double y, double h, double t) {
        Person one = drawn.one();
        boolean lit = one.name().equals(chosen);
        gc.setGlobalAlpha(far(one) ? DIM : 1);
        FineSigns.hook(gc, NODE, from, y, FRAME - 1, MapSigns.faded(colour, 0.8), 1.3);
        if (y > -30 && y < h + 30) {
            boolean hot = hands != null && hit(FRAME - 4, y - 18, its.count() - FRAME + 8, 36, () -> hands.open(one.account()));
            boolean red = drawn.power() == Power.ROOT && !drawn.ways().isEmpty() && drawn.ways().get(0).free();
            if (hot) {
                gc.setGlobalAlpha(far(one) ? 0.7 : 1);
            }
            PeopleSigns.who(gc, FRAME, y, one.name(), one.look(), red ? FineSigns.FAULT : colour, lit || hot && !far(one), t);
            double room = its.bars() - NAMES - 12;
            String when = one.when();
            double name = write(gc, cut(one.name(), FineSigns.WHO, room), NAMES, y - 8, TEXT, FineSigns.WHO);
            if (name + 12 + Flow.width(when, FineSigns.SAID) <= room) {
                write(gc, when, NAMES + name + 12, y - 8, one.seenInk(), FineSigns.SAID);
            }
            String under = Flow.width(drawn.under(), FineSigns.SAID) > room && !one.troubles().isEmpty() ? drawn.brief() : drawn.under();
            String key = byKey(one);
            write(gc, cut(key.isEmpty() ? under : key, FineSigns.SAID, room), NAMES, y + 9, key.isEmpty() ? drawn.ink() : FineSigns.VIOLET,
                    FineSigns.SAID);
            if (!report.signInsFrom().isEmpty()) {
                FineSigns.bars(gc, its.bars(), y + 8, drawn.comings().values(), drawn.comings().from(), MapSigns.CYAN, its.bar(), 2, 17);
                writeTo(gc, String.valueOf(drawn.comings().sum()), its.count(), y + 1, TEXT, FineSigns.LINE);
            }
        }
        gc.setGlobalAlpha(1);
    }

    private void toRoot(Brush gc, Drawn drawn, Columns its, double y, double middle, double t) {
        List<Target.RootWay> ways = drawn.ways();
        boolean free = !ways.isEmpty() && ways.get(0).free();
        boolean shut = drawn.one().reach().entering().isEmpty();
        Color colour = shut ? MUTED : free ? FineSigns.FAULT : MapSigns.AMBER;
        boolean lit = drawn.one().name().equals(chosen);
        Strand strand = FineSigns.bend(its.start(), y, its.turn(), its.tip() - 6, middle);
        if (shut) {
            FineSigns.dashed(gc, strand, colour, 1.2);
        } else {
            FineSigns.cable(gc, strand, colour, lit ? 2.2 : 1.6);
            if (drawn.one().there() && !far(drawn.one())) {
                light(gc, strand, colour, 1, t, y * 0.013 % 1);
            }
        }
        FineSigns.dot(gc, its.start(), y, FineSigns.START, 2.6);
        double room = its.turn() - ROUND_WORDS - its.way();
        for (int i = 0; i < Math.min(2, ways.size()); i++) {
            Target.RootWay way = ways.get(i);
            if (Flow.width(way.words(), FineSigns.SAID) <= room) {
                write(gc, way.words(), its.way(), i == 0 ? y - 10 : y + 11, way.free() ? FineSigns.FAULT : MUTED, FineSigns.SAID);
            }
        }
    }

    /** What is left free before a line bends. */
    private static final double ROUND_WORDS = 10;

    private void root(Brush gc, Columns its, double middle) {
        boolean lit = chosen.isEmpty() || all.stream().anyMatch(one -> one.one().name().equals(chosen) && one.power() == Power.ROOT);
        gc.setGlobalAlpha(lit ? 1 : DIM);
        MapSigns.arrow(gc, its.tip(), middle, 1, MapSigns.AMBER);
        boolean read = report.comings().actsRead();
        boolean hot = hands != null && read && hit(its.root() - 34, middle - 38, 68, 112, hands::acts);
        PeopleSigns.root(gc, its.root(), middle - 4, 30, MapSigns.AMBER, hot);
        middle(gc, "root", its.root(), middle + 48, MapSigns.AMBER, FineSigns.WHO);
        if (read) {
            boolean over = report.comings().actsSince() != null;
            String said = over ? t("{0}+ commands", acts) : acts == 1 ? t("1 command") : t("{0} commands", acts);
            middle(gc, said, its.root(), middle + 64, MUTED, FineSigns.SAID);
        }
        gc.setGlobalAlpha(1);
    }

    private static void middle(Brush gc, String words, double x, double y, Color colour, Font font) {
        write(gc, words, x - Flow.width(words, font) / 2, y, colour, font);
    }

    /** The things somebody gets to, one after the other while there is room. */
    private void toTargets(Brush gc, Drawn drawn, Columns its, double y, double w, double t) {
        Color colour = colour(drawn.power());
        boolean lit = drawn.one().name().equals(chosen);
        double to = its.chip() - 7;
        Strand strand = Strand.line(its.start(), y, to, y);
        if (drawn.targets().isEmpty()) {
            FineSigns.dashed(gc, strand, colour, 1.2);
            FineSigns.dot(gc, its.start(), y, FineSigns.START, 2.6);
            write(gc, "?", its.chip(), y, MUTED, FineSigns.HEAD);
            return;
        }
        FineSigns.cable(gc, strand, colour, lit ? 2.2 : 1.6);
        if (drawn.one().there() && !far(drawn.one())) {
            light(gc, strand, colour, 1, t, y * 0.013 % 1);
        }
        FineSigns.dot(gc, its.start(), y, FineSigns.START, 2.6);
        MapSigns.arrow(gc, its.chip() - 1, y, 1, colour);
        targets(gc, drawn.targets(), its.chip(), y, w);
    }

    private static void targets(Brush gc, List<Target> targets, double x, double y, double w) {
        double at = x;
        boolean alone = targets.size() == 1;
        for (int i = 0; i < targets.size(); i++) {
            Target target = targets.get(i);
            boolean sign = target.kind() == Target.Kind.FOLDER || target.kind() == Target.Kind.TUNNEL;
            double wide = sign ? 22 + Flow.width(target.name(), FineSigns.LINE) : FineSigns.chip(target.name());
            int left = targets.size() - i;
            double rest = left > 1 ? 30 : 0;
            if (i > 0 && at + wide + rest > w) {
                write(gc, "+" + left, at, y, MUTED, FineSigns.LINE);
                return;
            }
            if (sign) {
                if (target.kind() == Target.Kind.FOLDER) {
                    FineSigns.folder(gc, at + 6, y, target.ink());
                } else {
                    Glyph.drawThin(gc, Glyph.Kind.LINK, at + 6, Math.round(y - 7), 14, target.ink());
                }
                write(gc, cut(target.name(), FineSigns.LINE, w - at - 28), at + 28, y, TEXT, FineSigns.LINE);
                at += wide + 6;
            } else {
                FineSigns.chip(gc, at, y, wide, 20, target.name(), target.ink(), false);
                at += wide;
            }
            double said = Flow.width(target.said(), FineSigns.SAID);
            if (alone && said > 0 && at + 12 + said <= w) {
                write(gc, target.said(), at + 12, y, sign ? QUIET : MUTED, FineSigns.SAID);
            }
            at += 10;
        }
    }

    private void small(Brush gc, Drawn drawn, double x, double y, Color colour, double h, double t) {
        if (y < -30 || y > h + 30) {
            return;
        }
        Person one = drawn.one();
        boolean hot = hands != null && hit(x - 3, y - 16, CELL - 6, 32, () -> hands.open(one.account()));
        gc.setGlobalAlpha(far(one) ? hot ? 0.7 : DIM : 1);
        PeopleSigns.small(gc, x, y, one.name(), one.look(), colour, one.name().equals(chosen) || hot && !far(one), t);
        double room = CELL - 48;
        write(gc, cut(one.name(), FineSigns.PLAIN, room), x + 44, y - 6, TEXT, FineSigns.PLAIN);
        String key = byKey(one);
        write(gc, cut(key.isEmpty() ? drawn.brief() : key, FineSigns.SMALLEST, room), x + 44, y + 8, key.isEmpty() ? drawn.briefInk()
                : FineSigns.VIOLET, FineSigns.SMALLEST);
        gc.setGlobalAlpha(1);
    }

    // Who does not get in, and the programs

    private void shut(Brush gc, Plan its, double w, double up, double t) {
        double y = up + its.shutY();
        FineSigns.node(gc, NODE, y, FineSigns.DEAD, false);
        if (!its.shut().isEmpty()) {
            double end = NODE + 14 + write(gc, title(Power.SHUT), NODE + 14, y, MUTED, FineSigns.HEAD) + 10;
            write(gc, String.valueOf(its.shut().size()), end, y, QUIET, FineSigns.LINE);
        }
        for (Spot spot : its.shut()) {
            Person one = spot.one();
            double at = up + spot.y();
            double wide = PeopleSigns.WIDE + 10 + Math.max(Flow.width(one.name(), FineSigns.HEAD), Flow.width(ended(one), FineSigns.SAID));
            boolean hot = hands != null && hit(spot.x() - 3, at - 18, wide + 6, 36, () -> hands.open(one.account()));
            boolean lit = one.name().equals(chosen);
            gc.setGlobalAlpha(lit || chosen.isEmpty() ? 1 : hot ? 0.8 : 0.4);
            PeopleSigns.who(gc, spot.x(), at, one.name(), one.look(), QUIET, lit || hot, t);
            write(gc, one.name(), spot.x() + 50, at - 7, lit || hot ? TEXT : MUTED, FineSigns.HEAD);
            write(gc, ended(one), spot.x() + 50, at + 9, one.there() ? FineSigns.FAULT : QUIET, FineSigns.SAID);
            gc.setGlobalAlpha(1);
        }
        if (its.programs() != null) {
            int many = (int) programs.stream().filter(this::found).count();
            double wide = FineSigns.chip(named(many));
            double at = up + its.programs().y();
            boolean hot = hit(its.programs().x(), at - 12, wide, 24, () -> showPrograms(!programsShown));
            FineSigns.chip(gc, its.programs().x(), at, wide, 24, named(many), hot || programsShown ? MUTED : FineSigns.DEAD, false);
        }
        for (Spot spot : its.quiet()) {
            Person one = spot.one();
            double at = up + spot.y();
            boolean lit = one.name().equals(chosen);
            boolean hot = hands != null && hit(spot.x() - 4, at - 13, PROGRAM - 12, 26, () -> hands.open(one.account()));
            gc.setGlobalAlpha(lit || chosen.isEmpty() || hot ? 1 : 0.5);
            Face.draw(gc, one.name(), spot.x(), Math.round(at - 8), 16, one.look(), t);
            long holds = memory(one);
            String memory = holds > 0 ? AccountWords.memory(holds) : "";
            double room = PROGRAM - 38 - (memory.isEmpty() ? 0 : Flow.width(memory, FineSigns.SAID) + 10);
            double name = write(gc, cut(one.name(), FineSigns.PLAIN, room), spot.x() + 26, at, lit || hot ? TEXT : MUTED, FineSigns.PLAIN);
            write(gc, memory, spot.x() + 26 + name + 10, at, QUIET, FineSigns.SAID);
            gc.setGlobalAlpha(1);
        }
    }

    @Override
    protected boolean menu(MouseEvent event) {
        Person under = at(event.getX(), event.getY());
        if (under == null || hands == null) {
            return false;
        }
        hands.menu(under.account(), new double[]{event.getScreenX(), event.getScreenY()});
        return true;
    }

    /** Who is there on the map, or null. */
    private Person at(double x, double top) {
        double y = top + offset();
        Plan its = plan(getWidth(), getHeight());
        int cells = across(its.w(), CELL);
        for (Block block : its.blocks()) {
            for (int i = 0; i < block.rows().size(); i++) {
                if (x >= FRAME && Math.abs(y - block.row(i)) <= block.pitch() / 2) {
                    return block.rows().get(i).one();
                }
            }
            for (int i = 0; i < block.small().size(); i++) {
                double left = FRAME + i % cells * CELL;
                if (x >= left && x < left + CELL && Math.abs(y - block.small(i / cells)) <= LINE / 2) {
                    return block.small().get(i).one();
                }
            }
        }
        List<Spot> spots = new ArrayList<>(its.shut());
        spots.addAll(its.quiet());
        for (Spot spot : spots) {
            if (x >= spot.x() - 4 && x < spot.x() + 160 && Math.abs(y - spot.y()) <= 17) {
                return spot.one();
            }
        }
        return null;
    }
}
