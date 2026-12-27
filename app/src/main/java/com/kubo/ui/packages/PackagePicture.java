package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.conf.LineDiff;
import com.kubo.model.packages.AptProgress;
import com.kubo.model.packages.AptProgress.Phase;
import com.kubo.model.packages.Changelog;
import com.kubo.model.packages.DebVersion.Leap;
import com.kubo.model.packages.Forecast;
import com.kubo.model.packages.Job;
import com.kubo.model.packages.Machine;
import com.kubo.model.packages.Offer;
import com.kubo.model.packages.Pack;
import com.kubo.model.packages.PackageBook;
import com.kubo.model.packages.PackageBook.Change;
import com.kubo.model.packages.PackageBook.Does;
import com.kubo.model.packages.PackageBook.Effect;
import com.kubo.model.packages.PackageBook.Stale;
import com.kubo.model.packages.PackageLook;
import com.kubo.model.packages.PackagesReport;
import com.kubo.model.packages.PackagesReport.Aside;
import com.kubo.model.packages.Past;
import com.kubo.model.packages.Past.Did;
import com.kubo.model.packages.Past.Step;
import com.kubo.model.packages.Room;
import com.kubo.model.packages.ServiceRisk;
import com.kubo.model.packages.Update;
import com.kubo.model.packages.Vendors;
import com.kubo.model.packages.Vendors.Vendor;
import com.kubo.ui.Figures;
import com.kubo.ui.LifeLine;
import com.kubo.ui.LifeLine.Fate;
import com.kubo.ui.LifeLine.Life;
import com.kubo.ui.LifeLine.Mark;
import com.kubo.ui.LifeLine.Sign;
import com.kubo.ui.MapSigns;
import com.kubo.ui.packages.PackageShelves.Pick;
import com.kubo.ui.packages.PackageShelves.Subject;
import com.kubo.ui.packages.PackageWords.Said;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntFunction;

/**
 * What is picked in the list, where it comes from and who feels it: the sources a new version waits in and the services it
 * touches, what still runs a former version and what was replaced under it, why a package is here and what it is for, what
 * may go and what brought it, and what apt is doing.
 */
final class PackagePicture extends Columns {

    /** What a word of the picture does. */
    interface Hands {

        /** Whether this account may change anything. */
        boolean may();

        void pick(Pick pick);

        /** Goes to a service. */
        void service(String unit);

        /** Shows this file or this folder where it is. */
        void show(String path, boolean folder);

        /** Opens an address in the browser of this computer. */
        void open(String url);

        /** Reads what a new version changes, as those who keep the package wrote it. */
        void changes(Offer offer);

        /** Shows all that was read of it. */
        void allChanges();

        /** Asks before it has apt do this. */
        void ask(Job job);

        void clean();

        void follow(String pack);
    }

    /**
     * What was read of the one that is picked.
     *
     * @param look     null before that, and for what is not one package
     * @param changes  what a new version changes, null when nobody asked
     * @param reading  what is being read, empty for nothing
     * @param trouble  why the last thing asked was not read, empty when it was
     * @param forecast what would come along with it, null when that was not asked
     * @param compared the settings that are used and those that were put aside, line by line; null before they are read
     */
    record Detail(PackageLook look, Changelog changes, String reading, String trouble, Forecast forecast,
                  List<LineDiff.Line> compared) {

        static final Detail NONE = new Detail(null, null, "", "", null, null);
    }

    /**
     * What apt was asked and how far it is.
     *
     * @param name     what was asked, in words
     * @param packs    what it is about, in the order it was shown
     * @param offers   what is known of those that are updated
     * @param services what is started again once apt is done
     * @param away     the line was cut: it goes on there
     * @param ended    null while it goes on, then what went wrong, empty when nothing did
     */
    record Working(Job job, String name, List<String> packs, List<Update> offers, List<String> services, AptProgress progress,
                   boolean away, String ended) {
    }

    private static final double WIDE = 380;
    /** So many services are drawn in one case before the others are counted. */
    private static final int SERVICES = 7;
    private static final int NEEDERS = 8;
    /** So many that need it are named when much runs with it already. */
    private static final int FEW = 4;
    /** So many programs that wait are drawn before the others are counted. */
    private static final int WAITING = 14;
    /** So many other versions are named before the others are counted. */
    private static final int VERSIONS = 3;
    /** From so many packages on, those at work are in two columns, and from so many on they are only counted. */
    private static final int TWICE = 8;
    private static final int COUNTED = 24;
    private static final int PACKS = 10;
    private static final int POINTS = 6;
    private static final int LEFTOVERS = 16;

    private PackageBook book = PackageBook.EMPTY;
    private Pick pick;
    private Detail detail = Detail.NONE;
    private Working working;
    /** Why nothing is known of what runs, empty when it was looked at. */
    private String unseen = "";
    private Hands hands;
    /** What somebody asked to see all of. */
    private final Set<String> whole = new HashSet<>();

    /** @param unseen why nothing is known of what runs, empty when it was looked at */
    void show(PackageBook book, Pick pick, Detail detail, Working working, String unseen, Hands hands) {
        if (this.pick == null || !this.pick.equals(pick)) {
            whole.clear();
            scrollTo(0);
        }
        this.book = book;
        this.pick = pick;
        this.detail = detail;
        this.working = working;
        this.unseen = unseen;
        this.hands = hands;
        show(pick == null ? null : draw(pick));
    }

    private Scene draw(Pick pick) {
        return switch (pick.subject()) {
            case WORK -> working == null ? busy() : working();
            case HALF -> half();
            case ALL -> all();
            case UPDATE -> book.updates().stream().filter(update -> update.name().equals(pick.name())).findFirst().map(this::one)
                    .orElse(null);
            case SERVER, SERVICE -> restarts();
            case ASIDE -> book.report().asides().stream().filter(aside -> aside.path().equals(pick.name())).findFirst()
                    .map(this::aside).orElse(null);
            case SOURCE -> null;
            case SPARE -> spare();
            case SETTINGS -> settings();
            case DOWNLOADS -> downloads();
            case PACK -> book.pack(pick.name()) == null ? null : pack(book.pack(pick.name()));
            case VENDOR -> vendor();
            case FOUND -> found();
        };
    }

    private boolean may() {
        return hands != null && hands.may();
    }

    private Runnable going(Pick to) {
        return hands == null ? null : () -> hands.pick(to);
    }

    private Runnable toService(String unit) {
        return hands == null || !unit.endsWith(".service") ? null : () -> hands.service(unit);
    }

    /** Shows all of what was only counted. */
    private Runnable open(String what) {
        return () -> {
            whole.add(what);
            show(draw(pick));
        };
    }

    // Where it comes from

    /** The place a new version is fetched from: those of security apart, for it is why they come first. */
    private static String place(Offer offer) {
        return (offer.security() ? "!" : "") + offer.host();
    }

    private List<End> places(List<Update> updates) {
        Map<String, Set<String>> suites = new LinkedHashMap<>();
        Map<String, Offer> offers = new LinkedHashMap<>();
        for (Update update : updates) {
            for (Offer offer : update.offers()) {
                offers.putIfAbsent(place(offer), offer);
                offer.suites().stream().filter(suite -> suite.contains("security") == offer.security()).findFirst().ifPresent(suite ->
                        suites.computeIfAbsent(place(offer), any -> new LinkedHashSet<>()).add(suite));
            }
        }
        List<End> ends = new ArrayList<>();
        offers.forEach((key, offer) -> ends.add(new End(key, offer.host().isEmpty() ? t("fetched already") : offer.host(),
                offer.security() ? MapSigns.ALERT : MapSigns.CYAN, String.join(", ", suites.getOrDefault(key, Set.of())), null)));
        return ends;
    }

    private static List<Tie> from(Update update) {
        return update.offers().stream().map(offer -> new Tie(place(offer), offer.security() ? MapSigns.ALERT : MapSigns.CYAN,
                offer.security() ? Goes.RUNS : Goes.HOLDS, true)).distinct().toList();
    }

    // Who feels it

    private static Color ink(Does does) {
        return does == Does.AGAIN ? MapSigns.GREEN : MapSigns.AMBER;
    }

    private End service(String unit, Color ink, String under) {
        int port = book.port(unit);
        return new End(unit, port == 0 ? "" : String.valueOf(port), PackageWords.service(unit), ink, under, MUTED, toService(unit));
    }

    /** What the packages it is about do to what runs: what starts again by itself, what does not, and the server. */
    private List<Group> felt(List<Effect> effects, boolean kernel) {
        List<Group> groups = new ArrayList<>();
        PackagesReport report = book.report();
        for (Does does : Does.values()) {
            List<Effect> its = effects.stream().filter(effect -> effect.does() == does).toList();
            if (its.isEmpty()) {
                continue;
            }
            boolean every = whole.contains(does.name()) || its.size() <= SERVICES + 1;
            List<End> ends = (every ? its : its.subList(0, SERVICES)).stream().map(effect -> service(effect.unit(), ink(does),
                    does == Does.AGAIN && effect.unit().equals("docker.service") && report.containers() > 0 && !report.kept()
                            ? t("its containers stop with it") : "")).toList();
            groups.add(new Group(does == Does.AGAIN ? t("start again by themselves") : t("to restart afterwards"), does == Does.AGAIN
                    ? MapSigns.DIM : MapSigns.AMBER, ends, every ? "" : t("{0} more", its.size() - SERVICES), open(does.name())));
        }
        if (!unseen.isEmpty()) {
            // What has it in memory without coming with it: that nobody could look is not that there is nothing.
            groups.add(new Group(t("what runs with them"), MUTED, List.of(), unseen, null));
        }
        if (kernel) {
            groups.add(Group.of(List.of(new End("@server", "", t("the server"), MapSigns.AMBER, t("restarts on its new kernel"),
                    MUTED, null))));
        }
        return groups;
    }

    /** Which of the services drawn on the right each of these touches; {@code seen} are those something is tied to already. */
    private static List<Tie> to(List<Effect> its, List<Group> groups, Set<String> seen, Goes goes) {
        List<Tie> ties = new ArrayList<>();
        for (Effect effect : its) {
            for (Group group : groups) {
                group.ends().stream().filter(end -> end.key().equals(effect.unit())).findFirst().ifPresent(end -> ties.add(new Tie(
                        end.key(), end.ink(), goes, seen.add(end.key()))));
            }
        }
        return ties;
    }

    // All that waits

    private Scene all() {
        List<Update> updates = book.updates();
        PackagesReport report = book.report();
        Map<Update, List<Effect>> felt = new LinkedHashMap<>();
        updates.forEach(update -> felt.put(update, book.effects(update)));
        // What nothing that runs has to do with is counted: it changes, and nobody sees it.
        List<Update> first = updates.stream().filter(update -> update.security() || update.kernel() || update.leap() == Leap.MAJOR
                || !felt.get(update).isEmpty()).toList();
        List<Update> worth = whole.contains("updates") || updates.size() - first.size() < 3 || first.isEmpty() ? updates : first;
        List<Update> shown = whole.contains("updates") || worth.size() <= WAITING + 1 ? worth : most(worth, felt);
        int unsaid = updates.size() - shown.size();
        int packs = updates.stream().mapToInt(update -> update.offers().size()).sum();
        List<Group> groups = felt(book.effects(updates), updates.stream().anyMatch(Update::kernel));
        Set<String> seen = new HashSet<>();
        Map<Update, List<Tie>> ties = new LinkedHashMap<>();
        for (Update update : shown) {
            List<Tie> its = new ArrayList<>(to(felt.get(update), groups, seen, Goes.WAITS));
            if (update.kernel()) {
                its.add(new Tie("@server", MapSigns.AMBER, Goes.WAITS, true));
            }
            ties.put(update, its);
        }
        double sizes = widest(shown.stream().map(update -> size(update.bytes())).toList());
        return new Scene(packs == updates.size() ? PackageWords.packages(packs) : t("{0} programs, {1} packages", updates.size(), packs),
                MapSigns.DIM, 0.5, report.plan().cost().fetch() <= 0 ? "" : t("{0} to fetch", Figures.bytes(report.plan().cost().fetch())),
                places(shown), false, room -> {
            List<Line> lines = new ArrayList<>();
            for (Update update : shown) {
                Said said = update.security() && update.leap() == Leap.FIX ? new Said(PackageWords.versions(update), MUTED)
                        : new Said(PackageWords.versions(update), update.leap() == Leap.MAJOR ? MapSigns.AMBER : MUTED);
                lines.add(new Line(ROW, from(update), ties.get(update), false, going(new Pick(Subject.UPDATE, update.name())),
                        (gc, left, right, y, t) -> row(gc, update.name(), TEXT, said, size(update.bytes()), sizes, left, right, y)));
            }
            if (unsaid > 0) {
                lines.add(verbs(room, new Cure(shown == first && unseen.isEmpty() ? t("{0} more that nothing here runs with", unsaid)
                        : t("{0} more", unsaid), open("updates"))));
            }
            notes(lines, room);
            return lines;
        }, groups, WIDE, null);
    }

    /** Those most worth seeing, in the order they all have: what runs feels them, then what they correct, then how far they go. */
    private static List<Update> most(List<Update> updates, Map<Update, List<Effect>> felt) {
        List<Update> sorted = updates.stream().sorted(Comparator.comparingInt((Update update) -> update.kernel() ? 0 : !felt.get(update)
                .isEmpty() ? update.security() ? 0 : 1 : update.security() ? 2 : 3)).limit(WAITING).toList();
        return updates.stream().filter(sorted::contains).toList();
    }

    /** What keeps some of them, or all, from being installed. */
    private void notes(List<Line> lines, double room) {
        PackagesReport report = book.report();
        Room.Disk small = book.tooSmall();
        if (!report.plan().problem().isEmpty()) {
            lines.add(words(report.plan().problem(), room, 4, MapSigns.ALERT));
        }
        if (small != null) {
            lines.add(words(small.path().equals("/boot") ? t("no room for a kernel on /boot: {0} free", Figures.bytes(small.free()))
                    : t("no room: it takes {0}, {1} free", Figures.bytes(book.needed()), Figures.bytes(small.free())), room, 2,
                    MapSigns.ALERT));
            List<Cure> cures = new ArrayList<>();
            if (may() && report.room().kept() > 0 && !small.path().equals("/boot")) {
                cures.add(new Cure(t("delete the downloads"), hands::clean));
            }
            // Former kernels are among what nothing needs: that frees /boot too.
            if (may() && !book.spare().isEmpty()) {
                cures.add(new Cure(t("remove what nothing needs"), () -> hands.ask(new Job(Job.Kind.SPARE))));
            }
            if (!cures.isEmpty()) {
                lines.add(verbs(room, cures.toArray(Cure[]::new)));
            }
        }
        List<String> back = report.plan().back().stream().filter(name -> book.pack(name) == null || !book.pack(name).held()).toList();
        if (!back.isEmpty()) {
            lines.add(words(t("left out, others would have to go: {0}", PackageWords.few(back, 4)), room, 3, MapSigns.AMBER));
            if (may()) {
                lines.add(verbs(room, new Cure(t("install them too"), () -> hands.ask(new Job(Job.Kind.ALL)))));
            }
        }
        if (!report.plan().deferred().isEmpty()) {
            lines.add(words(t("not offered to this server yet: {0}", PackageWords.few(report.plan().deferred(), 4)), room, 3, MUTED));
        }
    }

    // One program that waits

    private Scene one(Update update) {
        List<Effect> effects = book.effects(update);
        List<Group> groups = felt(effects, update.kernel());
        Set<String> seen = new HashSet<>();
        List<Offer> offers = update.offers();
        boolean several = offers.size() + update.along().size() > 1;
        boolean every = whole.contains("packages") || offers.size() <= PACKS + 1;
        List<Offer> shown = !several ? List.of() : every ? offers : offers.subList(0, PACKS);
        // A strand leaves from the package it is about when that one is drawn, and from the version otherwise.
        Map<Offer, List<Tie>> ties = new LinkedHashMap<>();
        for (Offer offer : shown) {
            ties.put(offer, to(effects.stream().filter(effect -> effect.packs().contains(offer.name())).toList(), groups, seen, Goes.WAITS));
        }
        List<Tie> others = new ArrayList<>(to(effects.stream().filter(effect -> !seen.contains(effect.unit())).toList(), groups, seen,
                Goes.WAITS));
        if (update.kernel()) {
            others.add(new Tie("@server", MapSigns.AMBER, Goes.WAITS, true));
        }
        double sizes = widest(offers.stream().map(offer -> size(offer.bytes())).toList());
        Said leap = PackageWords.leap(update);
        return new Scene(update.name(), update.security() ? MapSigns.ALERT : MapSigns.CYAN, 0.55, size(update.bytes()), places(List.of(
                update)), false, room -> {
            List<Line> lines = new ArrayList<>();
            lines.add(versions(update.first(), room, from(update), others));
            lines.add(words(update.security() ? t("a correction of security") + "  ·  " + leap.words() : leap.words(), room, 2,
                    update.security() ? MapSigns.ALERT : leap.ink()));
            for (Offer offer : shown) {
                lines.add(new Line(ROW, List.of(), ties.get(offer), false, going(new Pick(Subject.PACK, offer.name())), (gc, left, right,
                        y, t) -> row(gc, offer.name(), TEXT, NOTHING, size(offer.bytes()), sizes, left, right, y)));
            }
            if (several && !every) {
                lines.add(verbs(room, new Cure(t("{0} more", offers.size() - PACKS), open("packages"))));
            }
            for (Offer offer : update.along()) {
                lines.add(Line.of(ROW, (gc, left, right, y, t) -> row(gc, offer.name(), MapSigns.GREEN, new Said(t("comes along"), MUTED),
                        size(offer.bytes()), sizes, left, right, y)));
            }
            corrects(lines, update, room);
            return lines;
        }, groups, WIDE, life(update.first().name()));
    }

    /** From where to where, both whole: on two lines when they are too long for one. */
    private static Line versions(Offer offer, double room, List<Tie> from, List<Tie> to) {
        boolean beside = width(offer.from() + " → " + offer.to(), LABEL) <= room;
        return new Line(beside || offer.from().isEmpty() ? 24 : 40, from, to, false, null, (gc, left, right, y, t) -> {
            if (offer.from().isEmpty()) {
                write(gc, cut(offer.to(), LABEL, right - left), left, y + 11, TEXT, LABEL);
            } else if (beside) {
                double x = left + write(gc, offer.from(), left, y + 11, MUTED, LABEL);
                x += write(gc, " → ", x, y + 11, MUTED, LABEL);
                write(gc, offer.to(), x, y + 11, TEXT, LABEL);
            } else {
                write(gc, cut(offer.from(), LABEL, right - left), left, y + 9, MUTED, LABEL);
                write(gc, cut("→ " + offer.to(), LABEL, right - left), left, y + 26, TEXT, LABEL);
            }
        });
    }

    /** What the new version corrects, once somebody asked: the flaws by name, then what was written of it. */
    private void corrects(List<Line> lines, Update update, double room) {
        if (!detail.reading().isEmpty()) {
            lines.add(waits(detail.reading()));
            return;
        }
        if (!detail.trouble().isEmpty()) {
            lines.add(words(t("not read: {0}", detail.trouble()), room, 3, MapSigns.AMBER));
        }
        if (detail.changes() == null) {
            if (hands != null) {
                lines.add(verbs(room, new Cure(t("what it changes"), () -> hands.changes(update.first()))));
            }
            return;
        }
        List<String> flaws = detail.changes().flaws();
        if (!flaws.isEmpty()) {
            lines.add(named(t("closes"), width(t("closes"), SMALL) + 12, flaws.stream().map(flaw -> new Name(flaw, MapSigns.DIM,
                    hands == null ? null : () -> hands.open("https://www.cve.org/CVERecord?id=" + flaw))).toList(), room, 4));
        }
        List<String> points = detail.changes().entries().stream().flatMap(entry -> entry.points().stream()).toList();
        points.stream().limit(POINTS).forEach(point -> lines.add(words("- " + point, room, 2, MapSigns.DIM)));
        if (points.isEmpty() && flaws.isEmpty()) {
            lines.add(words(t("nothing was written of it"), room, 2, MUTED));
        } else if (points.size() > POINTS || detail.changes().entries().size() > 1) {
            lines.add(verbs(room, new Cure(t("all of it"), hands == null ? () -> { } : hands::allChanges)));
        }
    }

    // What still runs a former version

    private Scene restarts() {
        List<Stale> stale = book.stale();
        PackagesReport report = book.report();
        String kernel = book.kernelWaiting();
        // What was replaced under the most of them comes first: it is why most of them are here.
        Map<String, Integer> replaced = new TreeMap<>();
        stale.forEach(one -> one.packs().forEach(pack -> replaced.merge(pack, 1, Integer::sum)));
        List<String> packs = replaced.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).map(Map.Entry::getKey).limit(9)
                .toList();
        List<End> left = new ArrayList<>();
        if (book.serverWaits()) {
            List<String> asked = report.asked() == null ? List.of() : report.asked();
            left.add(new End("@kernel", kernel != null ? "linux" : asked.isEmpty() ? t("an installation") : PackageWords.few(asked, 2),
                    MapSigns.AMBER, kernel != null ? kernel : t("asked for it"), null));
        }
        for (String pack : packs) {
            LocalDateTime at = book.steps(pack).stream().filter(step -> step.did() != Did.REMOVED).findFirst().map(Change::at).orElse(null);
            left.add(new End(pack, pack, MapSigns.AMBER, at == null ? "" : t("replaced {0}", PackageWords.when(at, report.machine())),
                    going(new Pick(Subject.PACK, pack))));
        }
        List<End> risks = new ArrayList<>();
        Set<String> tied = new HashSet<>();
        Set<String> named = new HashSet<>();
        return new Scene(t("still on a former version"), MapSigns.AMBER, 0.55, "", left, false, room -> {
            List<Line> lines = new ArrayList<>();
            tied.clear();
            named.clear();
            if (book.serverWaits()) {
                lines.add(new Line(ROW + 2, List.of(new Tie("@kernel", MapSigns.AMBER, Goes.WAITS, true)), List.of(new Tie("@all",
                        MapSigns.AMBER, Goes.WAITS, true)), pick.subject() == Subject.SERVER, going(new Pick(Subject.SERVER)),
                        (gc, l, r, y, t) -> row(gc, t("the server"), TEXT, new Said(kernel == null ? "" : report.machine().kernel(),
                                MUTED), "", 0, l, r, y + 1)));
            }
            for (Stale one : stale) {
                List<Tie> from = new ArrayList<>();
                for (String pack : one.packs()) {
                    if (packs.contains(pack)) {
                        from.add(new Tie(pack, MapSigns.AMBER, Goes.WAITS, tied.add(pack) || from.isEmpty()));
                    }
                }
                ServiceRisk risk = ServiceRisk.of(one.unit());
                List<Tie> to = risk.asks() ? List.of(new Tie(risk.name(), MapSigns.ALERT, Goes.WAITS, true)) : List.of();
                String since = PackageWords.ago(one.at(), report.machine());
                int port = book.port(one.unit());
                lines.add(new Line(ROW + 2, from, to, one.unit().equals(pick.name()), going(new Pick(Subject.SERVICE, one.unit())),
                        (gc, l, r, y, t) -> {
                            double x = l;
                            if (port > 0) {
                                double wide = MapSigns.port(String.valueOf(port));
                                MapSigns.port(gc, String.valueOf(port), l, y + (ROW + 2) / 2, wide, MapSigns.DIM, true, false, false);
                                x += wide + 8;
                            }
                            row(gc, PackageWords.service(one.unit()), TEXT, new Said(since.isEmpty() ? "" : t("for {0}", since), MUTED),
                                    "", 0, x, r, y + 1);
                        }));
            }
            if (!unseen.isEmpty()) {
                lines.add(words(t("the services: {0}", unseen), room, 1, MUTED));
            }
            return lines;
        }, risks(stale, risks), WIDE, null);
    }

    /** What else is felt when they start again. */
    private List<Group> risks(List<Stale> stale, List<End> ends) {
        if (book.serverWaits()) {
            ends.add(new End("@all", "", t("everything here"), MapSigns.AMBER, t("starts again with it"), MUTED, null));
        }
        for (ServiceRisk risk : ServiceRisk.values()) {
            if (risk.asks() && stale.stream().anyMatch(one -> ServiceRisk.of(one.unit()) == risk)) {
                ends.add(new End(risk.name(), "", risk == ServiceRisk.CUTS_THE_WAY_IN ? t("the way in") : t("the others"),
                        MapSigns.ALERT, risk == ServiceRisk.CUTS_THE_WAY_IN ? t("Kubo comes through it") : t("lean on it"), MUTED, null));
            }
        }
        return ends.isEmpty() ? List.of() : List.of(Group.of(ends));
    }

    // What stopped half way

    private Scene half() {
        List<Pack> half = book.half();
        Map<String, String> why = working == null ? Map.of() : working.progress().stuck();
        return new Scene(half.isEmpty() ? t("apt refuses") : t("stopped half way"), MapSigns.ALERT, 0.7, "", List.of(), false, room -> {
            List<Line> lines = new ArrayList<>();
            for (Pack pack : half) {
                lines.add(new Line(ROW, List.of(), List.of(), pack.name().equals(pick.name()) && half.size() > 1, null,
                        (gc, left, right, y, t) -> {
                            LifeLine.sign(gc, Sign.CROSS, left + 5, y + ROW / 2, MapSigns.ALERT);
                            row(gc, pack.name(), TEXT, new Said(pack.version(), MUTED), "", 0, left + 18, right, y);
                        }));
                if (why.containsKey(pack.plain())) {
                    why.get(pack.plain()).lines().limit(5).forEach(line -> lines.add(words(line, room, 3, MapSigns.DIM)));
                }
            }
            if (!book.report().plan().problem().isEmpty()) {
                lines.add(words(book.report().plan().problem(), room, 6, MapSigns.DIM));
            }
            return lines;
        }, List.of(), 560, null);
    }

    // Settings that were put aside

    /** The two versions side by side, only where they are not the same. */
    private Scene aside(Aside aside) {
        String when = PackageWords.when(aside.at(), book.report().machine());
        return new Scene(aside.used(), MapSigns.AMBER, 0.5, "", List.of(), false, room -> {
            List<Line> lines = new ArrayList<>();
            double half = (room - 24) / 2;
            lines.add(Line.of(24, (gc, left, right, y, t) -> {
                write(gc, t("used now"), left, y + 9, TEXT, HEADING);
                write(gc, t("the new version's"), left + half + 24, y + 9, MapSigns.CYAN, HEADING);
                writeTo(gc, when, right, y + 9, MUTED, SMALL);
            }));
            if (!detail.trouble().isEmpty()) {
                lines.add(words(t("not read: {0}", detail.trouble()), room, 3, MapSigns.AMBER));
            } else if (detail.compared() == null) {
                lines.add(waits(detail.reading().isEmpty() ? t("reading") : detail.reading()));
            } else {
                compared(lines, detail.compared(), half);
            }
            return lines;
        }, List.of(), 1100, null);
    }

    private static void compared(List<Line> lines, List<LineDiff.Line> all, double half) {
        int from = lines.size();
        int at = 0;
        while (at < all.size()) {
            if (all.get(at).change() == LineDiff.Change.SAME) {
                // One line before and after what is not the same says where it is.
                boolean near = at + 1 < all.size() && all.get(at + 1).change() != LineDiff.Change.SAME
                        || at > 0 && all.get(at - 1).change() != LineDiff.Change.SAME;
                if (near && !all.get(at).text().isBlank()) {
                    String same = all.get(at).text();
                    lines.add(Line.of(TEXT_LINE + 2, (gc, left, right, y, t) -> {
                        write(gc, cut(same, SMALL, half), left, y + 8, MUTED, SMALL);
                        write(gc, cut(same, SMALL, half), left + half + 24, y + 8, MUTED, SMALL);
                    }));
                }
                at++;
                continue;
            }
            List<String> used = new ArrayList<>();
            List<String> other = new ArrayList<>();
            while (at < all.size() && all.get(at).change() != LineDiff.Change.SAME) {
                List<String> into = all.get(at).change() == LineDiff.Change.OUT ? used : other;
                into.addAll(wrapped(all.get(at).text(), SMALL, half - 8, 3));
                at++;
            }
            int tall = Math.max(used.size(), other.size());
            lines.add(Line.of(tall * TEXT_LINE + 8, (gc, left, right, y, t) -> {
                block(gc, used, left, y + 2, half, tall, MapSigns.AMBER, TEXT);
                block(gc, other, left + half + 24, y + 2, half, tall, MapSigns.CYAN, TEXT);
            }));
        }
        if (lines.size() == from) {
            lines.add(words(t("the two say the same"), 400, 1, MUTED));
        }
    }

    private static void block(GraphicsContext gc, List<String> words, double x, double y, double wide, int tall, Color ink, Color text) {
        gc.setFill(faded(ink, words.isEmpty() ? 0.03 : 0.1));
        gc.fillRect(x - 6, y, wide + 10, tall * TEXT_LINE + 2);
        gc.setFill(faded(ink, words.isEmpty() ? 0.25 : 0.9));
        gc.fillRect(x - 6, y, 2, tall * TEXT_LINE + 2);
        for (int i = 0; i < words.size(); i++) {
            write(gc, words.get(i), x + 2, y + TEXT_LINE * i + 9, text, SMALL);
        }
    }

    // What may go

    private Scene spare() {
        List<Pack> spare = book.spare();
        PackagesReport report = book.report();
        Map<String, End> left = new LinkedHashMap<>();
        Map<Pack, String> brought = new LinkedHashMap<>();
        for (Pack pack : spare) {
            End end = brought(pack);
            if (end != null) {
                left.putIfAbsent(end.key(), end);
                brought.put(pack, end.key());
            }
        }
        return weighed(t("needed by nothing"), spare.stream().map(pack -> new Weight(pack.name(), pack.kb() << 10,
                brought.get(pack), going(new Pick(Subject.PACK, pack.name())))).toList(), List.copyOf(left.values()), report);
    }

    /** What it came with, and whether that is still there; null when nobody wrote it down. */
    private End brought(Pack pack) {
        if (pack.kernel()) {
            return new End("@kernel", t("former kernels"), MapSigns.DIM, "", null);
        }
        Past came = book.steps(pack.name()).stream().filter(step -> step.did() == Did.INSTALLED).findFirst().map(Change::past)
                .orElse(null);
        if (came == null) {
            return null;
        }
        List<String> asked = came.steps().stream().filter(step -> step.did() == Did.INSTALLED && step.asked()).map(Step::name).toList();
        if (asked.isEmpty()) {
            return null;
        }
        LocalDateTime gone = book.steps(asked.get(0)).stream().filter(step -> step.did() == Did.REMOVED).findFirst().map(Change::at)
                .orElse(null);
        Pack its = book.pack(asked.get(0));
        boolean here = its != null && its.here();
        return new End(asked.get(0), PackageWords.few(asked, 1), MapSigns.DIM, !here && gone != null ? t("removed {0}",
                PackageWords.when(gone, book.report().machine())) : t("brought it {0}", PackageWords.when(came.at(), book.report()
                .machine())), null);
    }

    private record Weight(String name, long bytes, String from, Runnable act) {
    }

    /** Each with a bar as long as it is heavy, and what the disk gets back. */
    private Scene weighed(String title, List<Weight> all, List<End> left, PackagesReport report) {
        boolean every = whole.contains("weights") || all.size() <= LEFTOVERS + 1;
        List<Weight> shown = every ? all : all.subList(0, LEFTOVERS);
        long most = shown.stream().mapToLong(Weight::bytes).max().orElse(1);
        long sum = all.stream().mapToLong(Weight::bytes).sum();
        double sizes = widest(shown.stream().map(one -> size(one.bytes())).toList());
        double names = shown.stream().mapToDouble(one -> width(one.name(), NAME)).max().orElse(0);
        Room.Disk disk = report.room().of("/usr") != null ? report.room().of("/usr") : report.room().of("/");
        List<Group> right = disk == null ? List.of() : List.of(Group.of(List.of(new End("@disk", "", t("the disk"), MapSigns.GREEN,
                PackageWords.disk(disk.free(), -sum), MUTED, null))));
        Set<String> seen = new HashSet<>();
        return new Scene(title, MapSigns.DIM, 0.5, Figures.bytes(sum), left, false, room -> {
            List<Line> lines = new ArrayList<>();
            seen.clear();
            double bars = Math.max(0, room - Math.min(names, room * 0.62) - 14 - sizes - 12);
            for (int i = 0; i < shown.size(); i++) {
                Weight one = shown.get(i);
                lines.add(new Line(ROW, one.from() == null ? List.of() : List.of(new Tie(one.from(), MapSigns.DIM, Goes.HOLDS, true)),
                        i == 0 && !right.isEmpty() ? List.of(new Tie("@disk", MapSigns.GREEN, Goes.WAITS, true)) : List.of(), false,
                        one.act(), (gc, l, r, y, t) -> {
                            row(gc, one.name(), TEXT, NOTHING, size(one.bytes()), sizes + 12 + bars, l, r, y);
                            double x = r - sizes - 12 - bars;
                            if (bars > 20) {
                                gc.setFill(RULE);
                                gc.fillRect(x, y + 9, bars, 3);
                                gc.setFill(faded(MapSigns.CYAN, 0.7));
                                gc.fillRect(x, y + 9, Math.max(1, bars * one.bytes() / Math.max(1, most)), 3);
                            }
                        }));
            }
            if (!every) {
                lines.add(verbs(room, new Cure(t("{0} more", all.size() - LEFTOVERS), open("weights"))));
            }
            return lines;
        }, right, 460, null);
    }

    private Scene settings() {
        List<Pack> left = book.leftovers();
        boolean every = whole.contains("settings") || left.size() <= LEFTOVERS + 1;
        return new Scene(t("settings of removed ones"), MapSigns.DIM, 0.5, "", List.of(), false, room -> {
            List<Line> lines = new ArrayList<>();
            for (Pack pack : every ? left : left.subList(0, LEFTOVERS)) {
                LocalDateTime gone = book.steps(pack.name()).stream().filter(step -> step.did() == Did.REMOVED).findFirst()
                        .map(Change::at).orElse(null);
                lines.add(Line.of(ROW, (gc, l, r, y, t) -> row(gc, pack.name(), TEXT, new Said(gone == null ? "" : t("removed {0}",
                        PackageWords.when(gone, book.report().machine())), MUTED), "", 0, l, r, y)));
            }
            if (!every) {
                lines.add(verbs(room, new Cure(t("{0} more", left.size() - LEFTOVERS), open("settings"))));
            }
            return lines;
        }, List.of(), 460, null);
    }

    private Scene downloads() {
        return weighed(t("downloads kept"), book.report().room().downloads().entrySet().stream().sorted((a, b) -> Long.compare(
                b.getValue(), a.getValue())).map(file -> new Weight(file.getKey().replaceFirst("_[^_]*\\.deb$", "").replace('_', ' ')
                .replace("%3a", ":"), file.getValue(), null, null)).toList(), List.of(), book.report());
    }

    // One that is there

    private Scene pack(Pack pack) {
        PackageLook look = detail.look();
        List<Pack> why = book.why(pack);
        boolean chain = why.size() > 1;
        List<End> left = new ArrayList<>();
        if (chain) {
            List<Pack> above = why.subList(0, why.size() - 1);
            for (int i = 0; i < above.size(); i++) {
                Pack one = above.get(i);
                left.add(new End(one.name(), one.name(), MapSigns.CYAN, i == 0 ? asked(one) : "", going(new Pick(Subject.PACK, one.name()))));
            }
        } else {
            left.add(who(pack));
        }
        List<Group> right = uses(pack);
        List<Tie> to = right.stream().flatMap(group -> group.ends().stream().map(end -> new Tie(end.key(), end.ink(), end.ink()
                .equals(MapSigns.GREEN) ? Goes.RUNS : Goes.HOLDS, true))).toList();
        List<Tie> from = chain ? List.of() : List.of(new Tie(left.get(0).key(), left.get(0).ink(), Goes.HOLDS, true));
        double labels = List.of(t("commands"), t("settings"), t("comes from"), t("other versions")).stream().mapToDouble(word -> width(
                word, SMALL)).max().orElse(0) + 14;
        return new Scene(pack.name(), pack.half() ? MapSigns.ALERT : MapSigns.DIM, 0.5, "", left, chain, room -> {
            List<Line> lines = new ArrayList<>();
            lines.add(new Line(24, from, to, false, null, (gc, l, r, y, t) -> {
                double size = writeTo(gc, size(pack.kb() << 10), r, y + 11, MUTED, SMALL);
                write(gc, cut(pack.version(), LABEL, r - size - 12 - l), l, y + 11, TEXT, LABEL);
            }));
            if (!pack.about().isEmpty()) {
                lines.add(words(pack.about(), room, 3, MapSigns.DIM));
            }
            if (look == null) {
                if (!detail.trouble().isEmpty()) {
                    lines.add(words(t("not read: {0}", detail.trouble()), room, 3, MapSigns.AMBER));
                } else if (!detail.reading().isEmpty()) {
                    lines.add(waits(detail.reading()));
                }
                return lines;
            }
            lines.add(source(pack, look, labels, room));
            others(lines, pack, look, labels, room);
            if (!look.commands().isEmpty()) {
                lines.add(named(t("commands"), labels, look.commands().stream().map(command -> new Name(command, MapSigns.DIM, null))
                        .toList(), room, 3));
            }
            if (!look.settings().isEmpty()) {
                lines.add(named(t("settings"), labels, look.settings().stream().map(put -> new Name(put.path(), MapSigns.DIM, hands
                        == null ? null : () -> hands.show(put.path(), put.folder()))).toList(), room, 4));
            }
            return lines;
        }, right, WIDE, life(pack.name()));
    }

    /** Where the version that is here can be had, or that nobody has it. */
    private Line source(Pack pack, PackageLook look, double labels, double room) {
        PackageLook.From from = look.versions().stream().filter(PackageLook.Version::here).flatMap(version -> version.from().stream())
                .findFirst().orElse(null);
        if (from != null) {
            return named(t("comes from"), labels, List.of(new Name(from.host(), MapSigns.DIM, null), new Name(from.suite(), MUTED, null)),
                    room, 2);
        }
        PackageLook.From other = look.from();
        // Where a newer one is, this one is not had any more: it is no reason to worry.
        return named(t("comes from"), labels, List.of(other == null || pack.local() && look.versions().size() < 2
                ? new Name(t("no source has it"), MapSigns.AMBER, null) : new Name(other.host(), MapSigns.DIM, null)), room, 2);
    }

    /** The versions its sources still have. The one that waits is not one of them: it has a line of its own. */
    private void others(List<Line> lines, Pack pack, PackageLook look, double labels, double room) {
        List<String> versions = look.versions().stream().filter(version -> !version.here() && !version.from().isEmpty() && book.updates()
                .stream().flatMap(update -> update.offers().stream()).noneMatch(offer -> offer.name().equals(pack.name()) && offer.to()
                .equals(version.version()))).map(PackageLook.Version::version).distinct().toList();
        if (versions.isEmpty()) {
            return;
        }
        boolean every = whole.contains("versions") || versions.size() <= VERSIONS + 1;
        List<Name> names = new ArrayList<>();
        for (String version : every ? versions : versions.subList(0, VERSIONS)) {
            names.add(new Name(version, MapSigns.DIM, may() ? () -> hands.ask(book.at(pack, version)) : null));
        }
        if (!every) {
            names.add(new Name(t("{0} more", versions.size() - VERSIONS), MUTED, open("versions")));
        }
        lines.add(named(t("other versions"), labels, names, room, every ? 30 : VERSIONS + 1));
    }

    private String asked(Pack pack) {
        return book.steps(pack.name()).stream().filter(step -> step.did() == Did.INSTALLED).findFirst().map(step -> t("asked for by {0}",
                PackageWords.by(step.past()))).orElseGet(() -> book.isYours(pack) ? t("somebody asked for it") : t("came with the system"));
    }

    /** What apt wrote does not go back to when it came: it was there before the first thing that is written of it, or of any. */
    private String before(Pack pack) {
        Machine machine = book.report().machine();
        List<Change> steps = book.steps(pack.name());
        List<Past> history = book.report().history();
        LocalDate first = !steps.isEmpty() ? steps.get(steps.size() - 1).at().toLocalDate() : history.isEmpty() ? null : history.get(
                history.size() - 1).at().toLocalDate();
        boolean after = steps.isEmpty() && pack.written() != null && first != null && machine.at(pack.written()) != null && machine.at(
                pack.written()).toLocalDate().isAfter(first);
        return first == null || after ? t("asked for it") : t("asked for it before {0}", PackageWords.day(first, machine));
    }

    /** Who wanted it, for one that nothing else brought. */
    private End who(Pack pack) {
        Change came = book.steps(pack.name()).stream().filter(step -> step.did() == Did.INSTALLED).findFirst().orElse(null);
        if (came != null && (came.step().asked() || pack.asked())) {
            return new End("@who", PackageWords.by(came.past()), MapSigns.CYAN, t("asked for it {0}", PackageWords.when(came.at(),
                    book.report().machine())), null);
        }
        if (book.report().plan().spare().contains(pack.name())) {
            return new End("@who", t("nothing"), MapSigns.DIM, t("needs it any more"), null);
        }
        if (book.isYours(pack)) {
            return new End("@who", t("somebody"), MapSigns.CYAN, before(pack), null);
        }
        return pack.asked() ? new End("@who", t("the installation"), MapSigns.DIM, t("of the system chose it"), null)
                : new End("@who", t("not known"), MapSigns.DIM, t("why it is here"), null);
    }

    /** The services that come with it and those that have it in memory, then what cannot do without it. */
    private List<Group> uses(Pack pack) {
        List<Group> groups = new ArrayList<>();
        List<String> own = pack.library() ? List.of() : book.services(pack);
        if (!own.isEmpty()) {
            groups.add(new Group(own.size() == 1 ? t("its service") : t("its services"), MUTED, own.stream().limit(SERVICES).map(unit ->
                    service(unit, MapSigns.GREEN, "")).toList(), "", null));
        }
        List<String> users = book.users(pack.name()).stream().filter(unit -> !own.contains(unit)).toList();
        if (!users.isEmpty()) {
            boolean every = whole.contains("users") || users.size() <= SERVICES + 1;
            groups.add(new Group(t("run with it"), MUTED, (every ? users : users.subList(0, SERVICES)).stream().map(unit -> service(unit,
                    MapSigns.GREEN, "")).toList(), every ? "" : t("{0} more", users.size() - SERVICES), open("users")));
        } else if (!unseen.isEmpty() && pack.library()) {
            groups.add(new Group(t("run with it"), MUTED, List.of(), unseen, null));
        }
        List<Pack> needers = book.needers(pack);
        if (!needers.isEmpty()) {
            int most = own.size() + users.size() > FEW ? FEW : NEEDERS;
            boolean every = whole.contains("needers") || needers.size() <= most + 1;
            groups.add(new Group(t("cannot do without it"), MUTED, (every ? needers : needers.subList(0, most)).stream().map(one ->
                    new End("p " + one.name(), one.name(), MapSigns.DIM, "", going(new Pick(Subject.PACK, one.name())))).toList(),
                    every ? "" : t("{0} more", needers.size() - most), open("needers")));
        }
        return groups;
    }

    // Its life

    /** What apt did to it, how long it has been at this version, and what becomes of it when a new one comes. */
    private IntFunction<Life> life(String name) {
        Pack pack = book.pack(name);
        if (pack == null) {
            return null;
        }
        List<Change> steps = new ArrayList<>(book.steps(name));
        Collections.reverse(steps);
        boolean known = !steps.isEmpty() && steps.get(0).did() == Did.INSTALLED;
        PackagesReport report = book.report();
        LocalDateTime last = steps.isEmpty() ? report.machine().at(pack.written()) : steps.get(steps.size() - 1).at();
        List<Change> told = steps;
        return most -> {
            List<Mark> marks = new ArrayList<>();
            List<Change> its = told.size() <= most ? told : told.subList(told.size() - most, told.size());
            for (Change change : its) {
                String to = change.step().to();
                marks.add(new Mark(change.did() == Did.REMOVED ? Sign.CROSS : change.did() == Did.INSTALLED ? Sign.FULL : Sign.RING,
                        PackageWords.ink(change.did()), PackageWords.did(change.did()), PackageWords.when(change.at(), report.machine())
                        + "  ·  " + PackageWords.by(change.past()), to.isEmpty() ? "" : to, change.did() != Did.REMOVED));
            }
            if (marks.isEmpty() && last != null) {
                marks.add(new Mark(Sign.RING, MapSigns.DIM, t("written"), PackageWords.when(last, report.machine()), pack.version(), true));
            }
            String since = PackageWords.ago(last, report.machine());
            return new Life(marks, !known || its.size() < told.size(), pack.half() ? "" : since.isEmpty() ? "" : t("for {0}", since),
                    pack.half() ? MapSigns.ALERT : MapSigns.GREEN, !pack.half(), List.of(next(pack)));
        };
    }

    /** What becomes of it when a new version comes. */
    private Fate next(Pack pack) {
        String when = t("a new version");
        if (pack.held()) {
            return new Fate(when, Sign.SQUARE, MapSigns.AMBER, t("is not taken"), "", may() ? t("take them again") : "", may() ? () ->
                    hands.follow(pack.name()) : null);
        }
        Update update = book.updates().stream().filter(one -> one.has(pack.name())).findFirst().orElse(null);
        if (update != null) {
            boolean here = pick.subject() == Subject.UPDATE;
            return new Fate(when, Sign.RING, update.security() ? MapSigns.ALERT : MapSigns.CYAN, t("waits"), "", here ? "" : t("see it"),
                    here ? null : going(new Pick(Subject.UPDATE, update.name())));
        }
        if (pack.local() && !pack.kernel()) {
            return new Fate(when, Sign.CROSS, MapSigns.AMBER, t("never comes"), "", "", null);
        }
        boolean alone = book.report().habits().secured() && followed();
        return new Fate(alone ? t("a correction of security") : when, alone ? Sign.FULL : Sign.RING, alone ? MapSigns.GREEN
                : MapSigns.DIM, alone ? t("installs itself") : t("waits for somebody"), "", "", null);
    }

    /** The distribution itself keeps it: only what it corrects is installed without anybody. */
    private boolean followed() {
        PackageLook.From from = detail.look() == null ? null : detail.look().from();
        return from != null && from.host().matches("(.*\\.)?(ubuntu\\.com|debian\\.org)");
    }

    /** Where its authors publish it, and what is installed of it. */
    private Scene vendor() {
        Machine machine = book.report().machine();
        Vendor vendor = Vendors.of(machine.id(), machine.code()).stream().filter(one -> one.name().equals(pick.name())).findFirst()
                .orElse(null);
        if (vendor == null) {
            return null;
        }
        double labels = Math.max(width(t("packages"), SMALL), width(t("its key"), SMALL)) + 14;
        return new Scene(vendor.name(), MapSigns.VIOLET, 0.5, "", List.of(new End("@from", vendor.host(), MapSigns.CYAN, vendor.source()
                .suite(), null)), false, room -> {
            Line about = words(vendor.about(), room, 2, TEXT);
            return List.of(new Line(about.tall(), List.of(new Tie("@from", MapSigns.CYAN, Goes.WAITS, true)), List.of(), false, null, about
                    .painter()), named(t("packages"), labels, vendor.packs().stream().map(name -> new Name(name, MapSigns.DIM, null)).toList(),
                    room, 4), named(t("its key"), labels, List.of(new Name(vendor.source().key().replaceFirst("^https?://", ""), MUTED,
                    null)), room, 1));
        }, List.of(), 460, null);
    }

    // One the sources offer

    private Scene found() {
        PackageLook look = detail.look();
        String name = pick.name();
        PackageLook.From from = look == null ? null : look.from();
        Forecast forecast = detail.forecast();
        List<End> left = from == null ? List.of() : List.of(new End("@from", from.host(), MapSigns.CYAN, from.suite(), null));
        return new Scene(name, MapSigns.VIOLET, 0.5, look == null ? "" : size(look.sheet().downloadBytes()), left, false, room -> {
            List<Line> lines = new ArrayList<>();
            if (!detail.trouble().isEmpty()) {
                lines.add(words(t("not read: {0}", detail.trouble()), room, 3, MapSigns.AMBER));
            }
            if (look == null) {
                if (detail.trouble().isEmpty()) {
                    lines.add(waits(t("reading")));
                }
                return lines;
            }
            lines.add(new Line(24, from == null ? List.of() : List.of(new Tie("@from", MapSigns.CYAN, Goes.HOLDS, true)), List.of(), false,
                    null, (gc, l, r, y, t) -> write(gc, cut(look.sheet().version(), LABEL, r - l), l, y + 11, TEXT, LABEL)));
            lines.add(words(look.sheet().summary(), room, 2, MapSigns.DIM));
            if (!look.sheet().description().isEmpty()) {
                lines.add(words(look.sheet().description().replaceAll("\\s+", " "), room, 7, MUTED));
            }
            if (forecast == null) {
                if (!detail.reading().isEmpty()) {
                    lines.add(waits(detail.reading()));
                }
                return lines;
            }
            along(lines, forecast, List.of(name), room);
            return lines;
        }, List.of(), 460, null);
    }

    /** What comes and goes with it. */
    private static void along(List<Line> lines, Forecast forecast, List<String> asked, double room) {
        if (forecast.refused()) {
            lines.add(words(forecast.problem().replace('\n', ' '), room, 5, MapSigns.ALERT));
            return;
        }
        List<String> coming = forecast.coming().stream().filter(name -> !asked.contains(name)).toList();
        if (!coming.isEmpty()) {
            lines.add(words("+ " + coming.size() + "  " + PackageWords.few(coming, 12), room, 4, MapSigns.GREEN));
        }
        if (!forecast.leaving().isEmpty()) {
            lines.add(words("- " + forecast.leaving().size() + "  " + PackageWords.few(forecast.leaving(), 12), room, 4, MapSigns.ALERT));
        }
        if (forecast.cost().disk() != 0) {
            lines.add(words(forecast.cost().disk() > 0 ? t("{0} on the disk", Figures.bytes(forecast.cost().disk())) : t("frees {0}",
                    Figures.bytes(-forecast.cost().disk())), room, 1, MUTED));
        }
    }

    // At work

    /** Another program holds the packages of the server: who asked for it, and what it runs. */
    private Scene busy() {
        PackagesReport.Busy busy = book.report().busy().stream().filter(one -> one.command().equals(pick.name())).findFirst().orElse(null);
        return busy == null ? null : new Scene(PackageShelves.program(busy.command()), MapSigns.CYAN, 0.6, "", List.of(new End("@who",
                busy.user(), MapSigns.CYAN, t("started it"), null)), false, room -> List.of(new Line(24, List.of(new Tie("@who",
                MapSigns.CYAN, Goes.RUNS, true)), List.of(), false, null, waits(t("at work")).painter()), words(busy.command(), room, 4,
                MUTED)), List.of(), WIDE, null);
    }

    private Scene working() {
        AptProgress progress = working.progress();
        boolean over = working.ended() != null;
        boolean failed = over && !working.ended().isEmpty();
        Color ink = failed ? MapSigns.ALERT : over ? MapSigns.GREEN : MapSigns.CYAN;
        Phase phase = progress.phase();
        List<End> left = new ArrayList<>();
        Map<String, Boolean> hosts = progress.hosts();
        if (!hosts.isEmpty()) {
            hosts.forEach((host, answers) -> left.add(new End(host, "", host, answers ? MapSigns.CYAN : MapSigns.ALERT, answers ? ""
                    : t("does not answer"), MapSigns.ALERT, null)));
        } else {
            places(working.offers()).forEach(end -> left.add(new End(end.key(), end.name(), MapSigns.CYAN, end.under(), null)));
        }
        List<Tie> fetched = left.stream().map(end -> new Tie(end.key(), end.ink(), !over && phase == Phase.FETCHING ? Goes.RUNS
                : Goes.HOLDS, true)).toList();
        List<String> services = working.services();
        Map<String, Boolean> back = progress.services();
        List<End> ends = services.stream().map(unit -> {
            Boolean up = back.get(unit);
            boolean now = progress.starting().equals(unit);
            End end = service(unit, up == null ? now ? MapSigns.CYAN : MUTED : up ? MapSigns.GREEN : MapSigns.ALERT, now ? t("starting")
                    : up != null && !up ? t("did not start") : "");
            return up != null && !up ? new End(end.key(), end.port(), end.name(), end.ink(), end.under(), MapSigns.ALERT, end.act()) : end;
        }).toList();
        List<Tie> again = ends.stream().map(end -> new Tie(end.key(), end.ink(), end.ink().equals(MapSigns.CYAN) ? Goes.RUNS
                : end.ink().equals(MUTED) ? Goes.WAITS : Goes.HOLDS, true)).toList();
        List<Group> right = ends.isEmpty() ? List.of() : List.of(new Group(t("start again"), MUTED, ends, "", null));
        List<String> packs = working.packs();
        List<String> stuck = packs.stream().filter(progress.stuck()::containsKey).toList();
        List<String> others = packs.stream().filter(pack -> !stuck.contains(pack)).toList();
        boolean twice = others.size() > TWICE;
        return new Scene(working.name(), ink, 0.6, "", left, false, room -> {
            List<Line> lines = new ArrayList<>();
            lines.add(new Line(30, fetched, again, false, null, (gc, l, r, y, t) -> stands(gc, progress, over, failed, l, r, y, t)));
            if (failed && progress.stuck().isEmpty()) {
                lines.add(words(working.ended(), room, 5, MapSigns.DIM));
            }
            // What went wrong comes first, in the words of the package itself.
            for (String pack : stuck) {
                lines.add(Line.of(ROW, (gc, l, r, y, t) -> pack(gc, progress, pack, over, failed, l, r, y)));
                progress.stuck().get(pack).lines().limit(6).forEach(line -> lines.add(words(line, room, 3, MapSigns.DIM)));
            }
            if (others.size() > COUNTED && !whole.contains("packs")) {
                long ready = others.stream().filter(pack -> progress.ready(pack) || over && !failed).count();
                lines.add(words(t("{0} of {1} in place", ready, packs.size()), room, 1, TEXT));
                others.stream().filter(pack -> !over && progress.about().equals(pack)).forEach(pack -> lines.add(Line.of(ROW, (gc, l, r, y,
                        t) -> pack(gc, progress, pack, false, false, l, r, y))));
                lines.add(verbs(room, new Cure(t("show them all"), open("packs"))));
                return lines;
            }
            int tall = twice ? (others.size() + 1) / 2 : others.size();
            for (int i = 0; i < tall; i++) {
                String one = others.get(i);
                String beside = twice && i + tall < others.size() ? others.get(i + tall) : null;
                lines.add(Line.of(ROW, (gc, l, r, y, t) -> {
                    double half = twice ? (r - l - 16) / 2 : r - l;
                    pack(gc, progress, one, over, failed, l, l + half, y);
                    if (beside != null) {
                        pack(gc, progress, beside, over, failed, l + half + 16, r, y);
                    }
                }));
            }
            return lines;
        }, right, twice ? 520 : 400, null);
    }

    /** One of those apt has in hand, and how far it is with it. */
    private static void pack(GraphicsContext gc, AptProgress progress, String pack, boolean over, boolean failed, double left, double right,
                             double y) {
        boolean stuck = progress.stuck().containsKey(pack);
        boolean ready = progress.ready(pack) || over && !failed;
        boolean now = !over && progress.about().equals(pack);
        LifeLine.sign(gc, stuck ? Sign.CROSS : ready ? Sign.FULL : Sign.RING, left + 5, y + ROW / 2, stuck ? MapSigns.ALERT : ready
                ? MapSigns.GREEN : now || progress.opened(pack) ? MapSigns.CYAN : MUTED);
        row(gc, pack, now ? MapSigns.CYAN : ready || stuck ? TEXT : MapSigns.DIM, NOTHING, "", 0, left + 18, right, y);
    }

    /** What it does now, how far it is with it, and a bar of that. */
    private void stands(GraphicsContext gc, AptProgress progress, boolean over, boolean failed, double left, double right, double y,
                        double t) {
        boolean away = working.away() && !over;
        String words = over ? failed ? t("it did not go to its end") : t("everything is in place") : away
                ? t("the line was cut, it goes on there") : switch (progress.phase()) {
            case ASKING -> t("starting");
            case WAITING -> progress.holder().isEmpty() ? t("another program is using apt") : t("{0} is using apt", progress.holder());
            case READING -> t("reading what there is");
            case FETCHING -> progress.files() == 0 ? t("fetching") : t("fetching {0} of {1}", progress.file(), progress.files());
            case INSTALLING -> t("installing");
            case SERVICES -> t("starting the services again");
            case SERVER -> t("the server restarts");
            case DONE -> t("everything is in place");
            case FAILED -> t("it did not go to its end");
        };
        String at = over || progress.share() < 0 ? "" : Figures.percent(progress.share() * 100);
        String speed = over || away ? "" : progress.speed();
        Color ink = failed ? MapSigns.ALERT : over ? MapSigns.GREEN : away ? MapSigns.AMBER : MapSigns.CYAN;
        double end = right - (at.isEmpty() ? 0 : writeTo(gc, at, right, y + 9, TEXT, SMALL) + 12);
        writeTo(gc, speed, end, y + 9, MUTED, SMALL);
        write(gc, words, left, y + 9, ink, HEADING);
        if (over) {
            gc.setFill(faded(ink, 0.7));
            gc.fillRect(left, y + 20, right - left, 2);
        } else if (progress.share() < 0) {
            slide(gc, left, y + 20, right - left, t);
        } else {
            gc.setFill(RULE);
            gc.fillRect(left, y + 20, right - left, 2);
            gc.setFill(ink);
            gc.fillRect(left, y + 20, (right - left) * Math.min(1, progress.share()), 2);
        }
    }
}
