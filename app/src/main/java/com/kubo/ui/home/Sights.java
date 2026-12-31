package com.kubo.ui.home;

import com.kubo.databases.Store;
import com.kubo.github.Git;
import com.kubo.hardware.Hardware;
import com.kubo.health.Finding;
import com.kubo.health.Finding.Severity;
import com.kubo.health.Gauge;
import com.kubo.health.Gauge.Mark;
import com.kubo.health.Gauge.Tone;
import com.kubo.health.HealthService;
import com.kubo.links.Links;
import com.kubo.links.Peer;
import com.kubo.model.secrets.Secrets;
import com.kubo.model.server.DiskPartition;
import com.kubo.model.server.Server;
import com.kubo.model.server.ServerMetrics;
import com.kubo.model.services.ServiceKind;
import com.kubo.monitor.Serving;
import com.kubo.monitor.Usage;
import com.kubo.ui.Figures;
import com.kubo.ui.Glyph;
import com.kubo.ui.Parts;
import com.kubo.ui.ProgramSign;
import com.kubo.ui.ScreenSigns;
import com.kubo.ui.home.Sight.Trouble;
import com.kubo.ui.scope.Format;
import com.kubo.ui.server.ServerPage.Known;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.kubo.i18n.Words.context;
import static com.kubo.i18n.Words.t;

/**
 * What each place of the home shows, from what was read of the server already. What had no answer is said so, and never taken for
 * nothing.
 */
final class Sights {

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final String DOT = "  ·  ";
    private static final int TAKERS = 5;
    private static final Comparator<Item> WORST = Comparator.comparingInt((Item one) -> HomeArt.rank(one.tone())).reversed();

    /**
     * What no check reads. Each is null until it was read.
     *
     * @param platforms what the server runs its things in: docker, kubernetes, machines
     * @param silent    the places that were asked and did not answer
     */
    record More(List<String> platforms, List<Git.Summary> clones, Secrets secrets, Links links, Set<Place> silent) {
    }

    private Sights() {
    }

    static Map<Place, Sight> of(Known known, More more, Instant now) {
        Map<Place, Sight> all = new EnumMap<>(Place.class);
        all.put(Place.NETWORK, network(known));
        all.put(Place.USERS, users(known));
        all.put(Place.KEYS, secrets(more));
        all.put(Place.SERVERS, servers(more));
        all.put(Place.DOCKER, containers(known, more));
        all.put(Place.SERVICES, services(known));
        all.put(Place.APPS, apps(known));
        all.put(Place.TASKS, tasks(known, now));
        all.put(Place.DATABASES, databases(known));
        all.put(Place.FILES, files(known));
        all.put(Place.GITHUB, clones(more));
        return all;
    }

    // From the checks

    private static List<Mark> marks(Known known, String area) {
        return known.gauges().getOrDefault(area, Gauge.NONE).marks();
    }

    private static HealthService.Aside aside(Known known, String area) {
        return known.asides().getOrDefault(area, HealthService.Aside.NOTHING);
    }

    /** The worst thing found in this screen, or null when nothing is wrong there. */
    private static Finding worst(Known known, String area) {
        return known.found().values().stream().flatMap(List::stream).filter(one -> one.area().equals(area)
                && (one.severity() == Severity.FIX || one.severity() == Severity.LOOK)).min(Comparator.comparing(Finding::severity)).orElse(null);
    }

    private static Trouble trouble(Known known, String area) {
        return trouble(worst(known, area), area);
    }

    private static Trouble trouble(Finding worst, String screen) {
        return worst == null ? null : new Trouble(worst.title(), worst.severity() == Severity.FIX ? Tone.BAD : Tone.WARN,
                worst.focus().isEmpty() ? screen : screen + ":" + worst.focus());
    }

    /** Whether the server was asked and nothing at all came back. */
    private static boolean silent(Known known, String area) {
        Gauge gauge = known.gauges().getOrDefault(area, Gauge.NONE);
        return gauge.marks().isEmpty() && gauge.bars().isEmpty()
                && known.found().getOrDefault(area, List.of()).stream().anyMatch(one -> one.severity() == Severity.SILENT);
    }

    private static Sight unread(String why, Tone tone, String screen) {
        return Sight.of("", List.of()).but(new Trouble(why, tone, screen));
    }

    private static Sight noAnswer(String screen) {
        return unread(t("no answer"), Tone.WARN, screen);
    }

    private static Sight network(Known known) {
        if (!known.found().containsKey("network")) {
            return Sight.READING;
        }
        if (silent(known, "network")) {
            return noAnswer("network");
        }
        HealthService.Aside wall = aside(known, "network");
        List<Item> doors = marks(known, "network").stream().map(one -> door(known, one, wall.holds())).sorted(WORST).toList();
        return Sight.of(doors.isEmpty() ? t("no open port") : String.valueOf(doors.size()), doors).behind(wall.wall(), wall.holds()).but(trouble(known, "network"));
    }

    private static Item door(Known known, Mark mark, Boolean holds) {
        String port = mark.label().replaceFirst("^:", "");
        Serving.Program its = known.served() == null ? null : known.served().values().stream().filter(one -> one.ports().stream()
                .anyMatch(at -> !at.local() && String.valueOf(at.number()).equals(port))).findFirst().orElse(null);
        // A port that listens is open only when the firewall could be read, and lets it through.
        return Item.of(port, its == null ? "" : its.name(), holds == null && mark.tone() == Tone.GOOD ? Tone.UNKNOWN : mark.tone(), "network:" + port)
                .on(its == null ? "" : keeper(known, its));
    }

    /** What keeps this program running, by what that one opens; empty when it is nobody the home knows. */
    private static String keeper(Known known, Serving.Program its) {
        if (its.container()) {
            return known.kept().containsKey(its.name()) ? box(known, its.name()) : "";
        }
        for (String area : List.of("apps", "services")) {
            // A service may be one of several of its kind: postgresql@16-main.
            String label = marks(known, area).stream().map(Mark::label).filter(one -> one.equals(its.name()) || one.startsWith(its.name() + "@"))
                    .findFirst().orElse(null);
            if (label != null) {
                return area + ":" + label;
            }
        }
        return "";
    }

    /** What opens a container: here it goes by its short name, in its own screen by the whole one. */
    private static String box(Known known, String name) {
        Serving.Kept its = known.kept().get(name);
        return "docker:" + (its == null ? name : its.whole());
    }

    private static Sight users(Known known) {
        if (!known.found().containsKey("users")) {
            return Sight.READING;
        }
        if (silent(known, "users")) {
            return noAnswer("users");
        }
        // How they sign in is said once, under them: only an account anybody could take has a colour of its own.
        List<Item> all = marks(known, "users").stream().map(one -> Item.of(one.label(), "", one.tone() == Tone.BAD ? Tone.BAD : Tone.GOOD,
                "users:" + one.label())).sorted(WORST).toList();
        return Sight.of(String.valueOf(all.size()), all).but(trouble(known, "users"));
    }

    private static Sight services(Known known) {
        if (!known.found().containsKey("services")) {
            return Sight.READING;
        }
        if (silent(known, "services")) {
            return noAnswer("services");
        }
        List<Item> all = marks(known, "services").stream().sorted(Comparator.comparingInt((Mark one) -> rank(ServiceKind.of(one.label()))))
                .map(one -> Item.of(one.label(), "", one.tone(), "services:" + one.label())).sorted(WORST).toList();
        return Sight.of(String.valueOf(all.size()), all).but(trouble(known, "services"));
    }

    /** What somebody put there comes before what the system brought; one nobody knows by its name is their own. */
    private static int rank(ServiceKind kind) {
        return 2 * (kind == ServiceKind.OTHER ? ServiceKind.APP.ordinal() : kind.ordinal()) + (kind == ServiceKind.OTHER ? 1 : 0);
    }

    private static Sight apps(Known known) {
        if (!known.found().containsKey("apps")) {
            return Sight.READING;
        }
        if (silent(known, "apps")) {
            return noAnswer("apps");
        }
        Trouble trouble = trouble(known, "apps");
        List<Item> all = marks(known, "apps").stream().map(one -> Item.of(one.label(), one.tone() == Tone.BAD ? context("app", "down")
                : takes(known, Usage.What.APP, one.label()), one.tone(), "apps:" + one.label())).sorted(WORST).toList();
        return all.isEmpty() && trouble == null ? Sight.absent(t("no app")) : Sight.of(String.valueOf(all.size()), all).but(trouble);
    }

    /** What a program takes of the processors and of the memory, empty while nobody knows. */
    private static String takes(Known known, Usage.What what, String name) {
        return known.shares().stream().filter(one -> one.what() == what && one.name().equals(name)).findFirst()
                .map(one -> (known.paced() ? Figures.percent(one.cpu() * 100) + " · " : "") + Figures.bytes(one.bytes())).orElse("");
    }

    private static Sight files(Known known) {
        if (!known.found().containsKey("disk") || known.disks().isEmpty()) {
            return silent(known, "disk") ? noAnswer("files") : Sight.READING;
        }
        Map<String, Tone> told = new HashMap<>();
        known.gauges().getOrDefault("disk", Gauge.NONE).bars().forEach(one -> told.put(one.label(), one.tone()));
        // One disk seen at several places is told once, by the shortest of them.
        Set<List<Long>> seen = new HashSet<>();
        List<Item> all = known.disks().stream().filter(one -> told.containsKey(one.mountPoint())).sorted(Comparator.comparingInt(one -> one.mountPoint().length()))
                .filter(one -> seen.add(List.of(one.usedBytes(), one.totalBytes()))).sorted(Comparator.comparingDouble(DiskPartition::usedPercentage).reversed())
                .map(one -> Item.of(one.mountPoint(), t("{0} left on {1}", Figures.bytes(one.availableBytes()), one.mountPoint()), told.get(one.mountPoint()), "files:" + one.mountPoint())
                        .full(one.usedPercentage() / 100).more(t("{0} of {1}", Figures.bytes(one.usedBytes()), Figures.bytes(one.totalBytes())))).toList();
        return Sight.of("", all).but(trouble(worst(known, "disk"), "files"));
    }

    private static Sight tasks(Known known, Instant now) {
        if (!known.found().containsKey("tasks")) {
            return Sight.READING;
        }
        HealthService.Aside day = aside(known, "tasks");
        if (silent(known, "tasks") && day.tasks() <= 0) {
            return noAnswer("tasks");
        }
        Trouble trouble = trouble(known, "tasks");
        if (day.tasks() == 0 && trouble == null) {
            return Sight.absent(t("no task yet"));
        }
        Map<String, Tone> wrong = new HashMap<>();
        known.found().get("tasks").stream().filter(one -> one.severity() == Severity.FIX || one.severity() == Severity.LOOK)
                .forEach(one -> wrong.putIfAbsent(one.focus(), one.severity() == Severity.FIX ? Tone.BAD : Tone.WARN));
        // Those of the people who use the server first, then what its system does for itself.
        List<Item> next = day.next().stream().sorted(Comparator.comparing(HealthService.Start::system)).map(one -> Item.of(one.task(), day.zone() == null ? ""
                : CLOCK.format(one.at().atZone(day.zone())), wrong.getOrDefault(one.key(), Tone.GOOD), "tasks:" + one.key())).toList();
        double hour = -1;
        if (day.zone() != null) {
            ZonedDateTime there = now.atZone(day.zone());
            hour = there.getHour() + there.getMinute() / 60.0;
        }
        return Sight.of(day.tasks() < 0 ? "" : String.valueOf(day.tasks()), next).at(day.day(), hour).but(trouble);
    }

    // From the ports and the containers

    private static Sight containers(Known known, More more) {
        if (more.platforms() == null) {
            return Sight.READING;
        }
        if (more.platforms().isEmpty()) {
            return Sight.absent(t("not installed"));
        }
        // A cluster or virtual machines: they are there, and nothing was counted in them.
        List<Item> all = new ArrayList<>(more.platforms().stream().filter(one -> !one.equals("docker"))
                .map(one -> Item.of(one.equals("machines") ? t("machines") : one, "", Tone.GOOD, one)).toList());
        if (!more.platforms().contains("docker")) {
            return Sight.of("", all);
        }
        if (known.served() == null || !known.found().containsKey("machine")) {
            return Sight.READING;
        }
        if (!known.docker()) {
            return Sight.of("", all).but(new Trouble(refused(known) ? t("needs root") : t("{0} did not answer", "docker"), Tone.UNKNOWN, "docker"));
        }
        Finding worst = worst(known, "docker");
        List<String> lost = worst == null ? List.of() : worst.items().stream().map(Finding.Item::name).toList();
        int running = known.kept().size();
        Tone wrong = worst != null && worst.severity() == Severity.FIX ? Tone.BAD : Tone.WARN;
        known.kept().entrySet().stream().map(one -> Item.of(one.getKey(), "", lost.contains(one.getValue().whole()) ? wrong : Tone.GOOD,
                box(known, one.getKey())).in(one.getValue().project()).more(takes(known, Usage.What.CONTAINER, one.getKey())))
                .sorted(WORST.thenComparing(Item::of).thenComparing(Item::name)).forEach(all::add);
        // The ones that are stopped were not asked for.
        return Sight.of(running == 0 ? t("no container running") : String.valueOf(running), all).but(trouble(worst, "docker"));
    }

    /** Whether Docker is there and does not answer to this account: stopped is another thing, and root is no cure for it. */
    private static boolean refused(Known known) {
        return known.found().values().stream().flatMap(List::stream).anyMatch(one -> one.area().equals("docker") && one.severity() == Severity.UNSEEN);
    }

    /** What runs a database: a service of the server, what answers on a port, a container. */
    private static Sight databases(Known known) {
        if (known.served() == null || !known.found().containsKey("services")) {
            return Sight.READING;
        }
        Map<String, Item> all = new LinkedHashMap<>();
        for (Mark service : marks(known, "services")) {
            String name = service.label().replaceFirst("@.*$", "");
            store(known, all, name, name, service.tone(), "services:" + service.label());
        }
        known.served().values().stream().filter(one -> !one.container()).sorted(Comparator.comparing(Serving.Program::name))
                .forEach(one -> store(known, all, one.name(), one.name(), Tone.GOOD, keeper(known, one)));
        known.images().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(one -> store(known, all, one.getKey(), one.getValue(), Tone.GOOD, box(known, one.getKey())));
        if (all.isEmpty()) {
            // They may be in containers nobody could list.
            return !known.docker() && refused(known) ? unread(t("needs root"), Tone.UNKNOWN, "databases") : Sight.absent(t("none seen"));
        }
        List<Item> found = all.values().stream().sorted(WORST).toList();
        Item down = found.get(0).tone() == Tone.BAD ? found.get(0) : null;
        return Sight.of(String.valueOf(found.size()), found).but(down == null ? null : new Trouble(t("{0} is down", down.name()), Tone.BAD, down.opens()));
    }

    /** @param made its image or its program, which tells what it is */
    private static void store(Known known, Map<String, Item> all, String name, String made, Tone tone, String on) {
        Store.Kind kind = Store.Kind.of(made);
        if (kind == null || all.containsKey(name)) {
            return;
        }
        Serving.Program its = known.served().get(name);
        int port = its == null || its.ports().isEmpty() ? 0 : its.ports().stream().anyMatch(one -> one.number() == kind.port()) ? kind.port()
                : its.ports().get(0).number();
        boolean box = on.startsWith("docker:");
        String where = box ? t("container") : on.startsWith("services:") ? t("service") : "";
        // On the server itself a database goes by what it is.
        all.put(name, Item.of(name, kind.word(), tone, "databases:" + (box ? on.substring("docker:".length()) : kind.word())).on(on)
                .more(where + (port == 0 ? "" : (where.isEmpty() ? "" : DOT) + t("port {0}", String.valueOf(port)))));
    }

    // What the home alone reads

    private static Sight clones(More more) {
        if (more.silent().contains(Place.GITHUB)) {
            return noAnswer("github");
        }
        if (more.clones() == null) {
            return Sight.READING;
        }
        if (more.clones().isEmpty()) {
            return Sight.absent(t("no repository found"));
        }
        // What was worked on last comes first.
        List<Item> all = more.clones().stream().sorted(Comparator.comparing(Git.Summary::last, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(one -> Item.of(one.name(), state(one), one.conflicts() > 0 ? Tone.WARN : Tone.GOOD, "github:" + one.path())
                        .more(one.branch().isEmpty() ? one.path() : one.branch() + DOT + one.path())).sorted(WORST).toList();
        Item torn = all.get(0).tone() == Tone.WARN ? all.get(0) : null;
        return Sight.of(String.valueOf(all.size()), all).but(torn == null ? null : new Trouble(t("{0} in conflict", torn.name()), Tone.WARN, torn.opens()));
    }

    private static String state(Git.Summary one) {
        return switch (one.state()) {
            case CONFLICT -> t("a conflict");
            case CHANGED -> one.changes() == 1 ? t("1 change") : t("{0} changes", one.changes());
            case BEHIND -> t("{0} to pull", one.behind());
            case AHEAD -> t("{0} not pushed", one.ahead());
            case ALONE -> t("follows nothing");
            case CLEAN -> t("up to date");
        };
    }

    private static Sight secrets(More more) {
        if (more.silent().contains(Place.KEYS)) {
            return noAnswer("keys");
        }
        if (more.secrets() == null) {
            return Sight.READING;
        }
        List<Secrets.Secret> all = more.secrets().secrets();
        if (all.isEmpty()) {
            return more.secrets().closed().isEmpty() ? Sight.absent(t("no secret found")) : unread(t("needs root"), Tone.UNKNOWN, "keys");
        }
        // One file may hold several; what every server has comes last.
        Map<String, Item> files = new LinkedHashMap<>();
        all.stream().sorted(Comparator.comparing(Secrets.Secret::tone).thenComparing(one -> one.kind() == Secrets.Kind.HOST_KEY || one.kind() == Secrets.Kind.AUTHORIZED))
                .forEach(one -> files.putIfAbsent(one.path(), Item.of(one.path().isBlank() ? one.name() : one.path(), "", switch (one.tone()) {
                    case BAD -> Tone.BAD;
                    case WARN -> Tone.WARN;
                    case OK -> Tone.GOOD;
                    case UNSEEN -> Tone.UNKNOWN;
                }, "keys:" + (one.path().isBlank() ? one.name() : one.path()))));
        int bad = more.secrets().of(Secrets.Tone.BAD).size();
        int warn = more.secrets().of(Secrets.Tone.WARN).size();
        return Sight.of(String.valueOf(all.size()), List.copyOf(files.values())).but(bad > 0 ? new Trouble(t("{0} to fix", bad), Tone.BAD, "keys")
                : warn > 0 ? new Trouble(t("{0} to look at", warn), Tone.WARN, "keys") : null);
    }

    private static Sight servers(More more) {
        if (more.links() == null) {
            return more.silent().contains(Place.SERVERS) ? noAnswer("servers") : Sight.READING;
        }
        Map<String, Item> all = new LinkedHashMap<>();
        more.links().out().forEach(one -> all.putIfAbsent(one.name(), Item.of(one.name(), "", Tone.GOOD, "servers:" + one.name())
                .more(one.account() + "@" + one.address())));
        for (Peer one : more.links().in()) {
            String name = one.from().isBlank() ? one.account() : one.from();
            all.putIfAbsent(name, Item.of(name, t("comes in"), Tone.GOOD, "servers:" + name).more(one.account()));
        }
        if (all.isEmpty()) {
            return more.links().closed().isEmpty() ? Sight.absent(t("no link")) : unread(t("needs root"), Tone.UNKNOWN, "servers");
        }
        return Sight.of(String.valueOf(all.size()), List.copyOf(all.values()));
    }

    // The machine, and how it is

    /** @param shape what it looks like, null while nobody knows */
    static Machine machine(Known known, Hardware.Shape shape) {
        Server server = known.server();
        if (server == null) {
            return Machine.NONE;
        }
        ServerMetrics now = server.metrics().orElse(null);
        List<String> facts = new ArrayList<>(List.of(server.identity().osRelease()));
        List<Machine.Gauge> gauges = new ArrayList<>();
        if (now != null) {
            facts.add(t("up {0}", Parts.duration(now.uptimeSeconds())));
            gauges.add(new Machine.Gauge(t("processor"), now.cpuPercent() / 100, Figures.percent(now.cpuPercent())));
            gauges.add(new Machine.Gauge(t("memory"), now.memory().usagePercentage() / 100, held(now.memory().usedBytes(), now.memory().totalBytes())));
        }
        fullest(server.disks()).ifPresent(one -> gauges.add(new Machine.Gauge(t("disk") + (one.mountPoint().length() > 5 ? "" : " " + one.mountPoint()),
                one.usedPercentage() / 100, Figures.percent(one.usedPercentage()))));
        List<Machine.Taker> takers = known.shares().stream().limit(TAKERS).map(one -> new Machine.Taker(sign(known, one), one.name(), known.paced()
                ? Figures.percent(one.cpu() * 100) : "", Figures.bytes(one.bytes()), screen(known, one))).toList();
        return new Machine(shape, server.identity().hostname(), facts.stream().filter(one -> !one.isBlank()).toList(), gauges,
                now == null ? "" : Format.rate(now.network().rxBytesPerSec()), now == null ? "" : Format.rate(now.network().txBytesPerSec()), takers);
    }

    private static java.util.Optional<DiskPartition> fullest(List<DiskPartition> disks) {
        List<DiskPartition> large = disks.stream().filter(one -> one.totalBytes() >= 1L << 30).toList();
        return (large.isEmpty() ? disks : large).stream().max(Comparator.comparingDouble(DiskPartition::usedPercentage));
    }

    /** "4,9 / 7,8 Go": how much of it, the unit said once when it is the same. */
    static String held(long used, long all) {
        boolean plain = all >= 10L << 30;
        String whole = plain ? Math.round(all / (double) (1L << 30)) + Figures.bytes(all).replaceFirst("^[\\d.,]+", "") : Figures.bytes(all);
        String part = plain && used >= 1L << 30 ? Math.round(used / (double) (1L << 30)) + Figures.bytes(used).replaceFirst("^[\\d.,]+", "") : Figures.bytes(used);
        String unit = whole.replaceFirst("^[\\d.,]+", "");
        return (part.endsWith(unit) ? part.substring(0, part.length() - unit.length()) : part) + " / " + whole;
    }

    /** What a program is for: a container says it by its image. */
    private static Glyph.Kind sign(Known known, Usage.Share one) {
        return switch (one.what()) {
            case APP -> Glyph.Kind.WINDOW;
            case MACHINE -> Glyph.Kind.SERVER;
            case CONTAINER -> ProgramSign.of(ServiceKind.ofImage(known.images().get(one.name())), Glyph.Kind.BOX);
            case SERVICE, PROGRAM -> ProgramSign.of(one.name());
        };
    }

    /** Where a program is looked after; empty when it has no screen. */
    static String screen(Known known, Usage.Share one) {
        return one.key().isEmpty() ? "" : switch (one.what()) {
            case CONTAINER -> box(known, one.key());
            case SERVICE -> "services:" + one.key();
            case APP -> "apps:" + one.key();
            case MACHINE -> "machines";
            case PROGRAM -> "";
        };
    }

    /** The worst first, then what could not be read, in a line each; what is fine when nothing is wrong. */
    static Health health(Known known) {
        List<Finding> all = known.found().values().stream().flatMap(List::stream).sorted(Comparator.comparing(Finding::severity)).toList();
        List<Health.Line> lines = new ArrayList<>(of(all, Severity.FIX));
        int fix = lines.size();
        lines.addAll(of(all, Severity.LOOK));
        int look = lines.size() - fix;
        for (Severity unread : List.of(Severity.SILENT, Severity.UNSEEN)) {
            String areas = all.stream().filter(one -> one.severity() == unread).map(one -> area(one.area())).distinct().sorted().collect(Collectors.joining(", "));
            if (!areas.isEmpty()) {
                lines.add(new Health.Line((unread == Severity.SILENT ? t("no answer") : t("needs root")) + DOT + areas, unread, null));
            }
        }
        if (fix + look == 0) {
            lines.addAll(of(all, Severity.FINE));
        }
        return new Health(lines, fix, look, known.checked(), known.checking());
    }

    private static List<Health.Line> of(List<Finding> all, Severity severity) {
        return all.stream().filter(one -> one.severity() == severity).map(Health.Line::of).toList();
    }

    private static String area(String area) {
        return switch (area) {
            case "disk" -> t("disks");
            case "machine" -> t("machine");
            default -> ScreenSigns.of(area).words();
        };
    }
}
