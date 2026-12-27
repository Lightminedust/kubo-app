package com.kubo.ui.servers;

import static com.kubo.i18n.Words.context;
import static com.kubo.i18n.Words.t;

import com.kubo.monitor.Serving;
import com.kubo.monitor.Vitals;
import com.kubo.ui.Flow;
import com.kubo.ui.Heart;
import com.kubo.ui.MapSigns;
import com.kubo.ui.servers.Cabinet.Beside;
import com.kubo.ui.servers.Cabinet.Columns;
import com.kubo.ui.servers.Cabinet.Door;
import com.kubo.ui.servers.Cabinet.Figure;
import com.kubo.ui.servers.Cabinet.Figures;
import com.kubo.ui.servers.Cabinet.Gap;
import com.kubo.ui.servers.Cabinet.Guest;
import com.kubo.ui.servers.Cabinet.Heads;
import com.kubo.ui.servers.Cabinet.Member;
import com.kubo.ui.servers.Cabinet.Names;
import com.kubo.ui.servers.Cabinet.Notice;
import com.kubo.ui.servers.Cabinet.Pipe;
import com.kubo.ui.servers.Cabinet.Program;
import com.kubo.ui.servers.Cabinet.Programs;
import com.kubo.ui.servers.Cabinet.Row;
import com.kubo.ui.servers.Cabinet.Stage;
import com.kubo.ui.servers.Cabinet.Trouble;
import com.kubo.ui.servers.Cabinet.Verbs;
import com.kubo.ui.servers.Cabinet.Words;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What a cabinet of the map says: how a server is entered, what is plugged in it, how it is doing, what it is for, what
 * is wrong. What answers on it is said by what it is for: many programs of one kind are one line, and the parts of the
 * system are left to its own page. The less room there is, the shorter it says the same things, down to what tells one
 * server from another. Servers that stand together have a line each. What they share is said once; when they do
 * not do the same, the port one of them is entered by is on its line.
 */
final class Contents {

    /**
     * What is plugged in a cabinet.
     *
     * @param doors  the port it is entered by, then the ones other servers are connected to
     * @param guests the accounts other machines come in with
     * @param pipes  its ends of the bridges
     * @param calls  how many servers it calls at once, without a line to each
     * @param who    which one of the servers that stand there does, or empty when it goes without saying
     */
    record Plugged(List<Door> doors, List<Guest> guests, List<Pipe> pipes, int calls, String who,
                   ServersMap.Item caller) {
    }

    /**
     * How much is said of each thing.
     *
     * @param programs how many lines there are for what answers there
     * @param small    true when only what tells one server from another is said
     */
    private record Level(int guests, int programs, int troubles, boolean small) {
    }

    /** From everything there is to say, to the least that still says how it is. */
    private static final Level[] ALL = {new Level(6, 10, 6, false), new Level(5, 8, 5, false),
            new Level(4, 6, 4, false), new Level(3, 5, 3, false), new Level(2, 4, 2, false),
            new Level(2, 3, 2, false), new Level(1, 2, 1, true), new Level(1, 1, 1, true), new Level(0, 0, 1, true)};
    static final int LEVELS = ALL.length;
    /** The least there is between two figures side by side. */
    private static final double APART = 10;
    /** With less room than this for its words, a server does not say what its programs are for. */
    private static final double ROOMY = 205;
    /** How wide the figures of servers that stand together are: one beside another, or one over another. */
    private static final double FIGURE = 24;
    private static final double WIDE = 78;
    private static final double BETWEEN = 7;
    private static final double PILE = 40;
    private static final double PILED = 64;

    private final Level level;
    private final double room;
    private final Plugged plugged;
    private final List<Row> rows = new ArrayList<>();
    private double margin;
    private boolean cut;

    private Contents(Plugged plugged, int brief, double wide, boolean right) {
        this.level = ALL[brief];
        this.room = wide - Cabinet.INSET - (right ? Cabinet.PORT : Cabinet.RIGHT);
        this.plugged = plugged;
    }

    /** The most a server says when it is given this much room, as a level. */
    static int first(Folding.Size size) {
        return switch (size) {
            case WHOLE -> 0;
            case SMALL -> 6;
            case BARE -> 8;
        };
    }

    /** The least. */
    static int last(Folding.Size size) {
        return switch (size) {
            case WHOLE -> 5;
            case SMALL -> 7;
            case BARE -> 8;
        };
    }

    /**
     * @param brief how short to be, from 0 to {@link #LEVELS} - 1
     * @param right whether the port it is entered by is in its right wall
     */
    static Cabinet of(FleetMap.Unit unit, Plugged plugged, int brief, double wide, boolean right) {
        // That port has a line of its own when there is room for one.
        Contents one = new Contents(plugged, brief, wide, right && ALL[brief].small());
        if (one.level.small()) {
            one.small(unit);
        } else {
            one.whole(unit);
        }
        one.cut = Flow.width(unit.node().name(), Flow.LABEL) > wide - 32;
        return one.cabinet();
    }

    private Cabinet cabinet() {
        return new Cabinet(rows, level.small(), margin, room, cut);
    }

    /**
     * Several servers in one cabinet.
     *
     * @param title what their names have in common, or empty
     * @param same  whether they do the same work
     * @param right whether a port of one of them is in the right wall
     */
    static Cabinet of(List<FleetMap.Unit> units, String title, boolean same, Plugged plugged, int brief, double wide,
                      boolean right) {
        // The ports they have in common have their own lines.
        Contents one = new Contents(plugged, brief, wide, right && !same);
        one.many(units, title, same, plugged.doors().get(0).item());
        return one.cabinet();
    }

    /** What several servers are called: what their names have in common, or what they are all for; empty otherwise. */
    static String title(List<FleetMap.Unit> units) {
        List<String> stems = units.stream().map(unit -> Folding.stem(unit.node().name())).distinct().toList();
        if (stems.size() == 1 && !stems.get(0).isEmpty()) {
            return stems.get(0);
        }
        List<List<List<Serving.Program>>> works = units.stream().map(unit -> kinds(programs(unit, List.of()),
                Integer.MAX_VALUE)).toList();
        List<Family> families = works.stream().map(kinds -> kinds.isEmpty() ? null : family(kinds.get(0))).distinct()
                .toList();
        return families.size() == 1 && families.get(0) != null ? families.get(0).word() : "";
    }

    // One server

    private void whole(FleetMap.Unit unit) {
        List<Door> doors = plugged.doors();
        rows.add(fitted(doors.get(0)));
        guests();
        doors.subList(1, doors.size()).forEach(door -> rows.add(fitted(door)));
        rows.addAll(plugged.pipes());
        if (!unit.through().isEmpty()) {
            rows.add(new Words(t("through {0}", unit.through()), Flow.MUTED));
        }
        why(unit);
        if (unit.stage() == Stage.OPEN && unit.said().isEmpty()) {
            rows.add(new Gap(7));
            List<Figure> figures = figures(unit, true);
            rows.addAll(figures);
            margin = 10 + figures.stream().mapToDouble(one -> Flow.width(one.label(), Flow.SMALL)).max().orElse(0);
            works(programs(unit, doors), unit.id(), null);
            troubles(unit.notices(), 8);
        }
        if (!unit.verbs().isEmpty()) {
            rows.add(new Gap(1));
            rows.add(new Verbs(unit.verbs()));
        }
    }

    /** Its figures or why there are none, what it does, the worst of what is wrong. */
    private void small(FleetMap.Unit unit) {
        boolean read = unit.stage() == Stage.OPEN && unit.said().isEmpty();
        why(unit);
        if (read) {
            List<Figure> figures = figures(unit, false);
            double side = figures.stream().mapToDouble(one -> Flow.width(one.label() + " " + one.value(),
                    Flow.SMALL)).sum() + 2 * APART;
            rows.add(new Figures(figures, side > room));
        }
        if (!unit.verbs().isEmpty()) {
            rows.add(new Verbs(unit.verbs()));
        }
        // The port it is entered by is level with the first of these.
        Door door = plugged.doors().get(0);
        if (rows.isEmpty()) {
            rows.add(fitted(door));
        } else {
            rows.set(0, new Beside(door, rows.get(0)));
        }
        guests();
        plugged.doors().subList(1, plugged.doors().size()).forEach(one -> rows.add(brief(one)));
        rows.addAll(plugged.pipes());
        if (read) {
            names(programs(unit, plugged.doors()), new ServersMap.Works(unit.id(), null));
            troubles(unit.notices(), 2);
        }
    }

    /** Why there are no figures. */
    private void why(FleetMap.Unit unit) {
        if (!unit.said().isEmpty()) {
            lines(unit.said(), room).forEach(line -> rows.add(new Words(line, unit.saidColour())));
        }
    }

    // Several

    private void many(List<FleetMap.Unit> units, String title, boolean same, ServersMap.Item item) {
        List<String> works = same ? List.of() : units.stream().map(Contents::telling).toList();
        List<String> names = units.stream().map(unit -> unit.node().name()).toList();
        List<Figure> heads = figures(null, new double[0], false);
        Columns at = columns(names, works, heads.size(), title);
        rows.add(new Beside(plugged.doors().get(0), new Heads(heads, at)));
        for (int i = 0; i < units.size(); i++) {
            FleetMap.Unit unit = units.get(i);
            boolean read = unit.stage() == Stage.OPEN && unit.said().isEmpty();
            String name = told(names.get(i), title, at);
            Member member = new Member(unit, name, read ? ink(unit.notices()) : Flow.MUTED, works.isEmpty() ? ""
                    : works.get(i), figures(unit, false), read ? "" : why(unit, room - Flow.width(name, at.font()) - 10),
                    at);
            List<Door> own = same ? List.of() : plugged.doors().stream().skip(1).filter(door -> door.item()
                    instanceof ServersMap.Port port && port.id().equals(unit.id())).toList();
            rows.add(own.isEmpty() ? member : new Beside(own.get(0), member));
            own.stream().skip(1).forEach(door -> rows.add(new Beside(door, new Words(door.name(), Flow.MUTED))));
        }
        if (same && plugged.doors().size() > 1) {
            rows.add(new Gap(4));
            plugged.doors().subList(1, plugged.doors().size()).forEach(door -> rows.add(level.small() ? brief(door)
                    : fitted(door)));
        }
        if (same && level.small()) {
            names(shared(units, plugged.doors()), item);
        } else if (same) {
            works(shared(units, plugged.doors()), null, item);
        } else if (plugged.calls() > 0) {
            rows.add(new Gap(4));
            called();
        }
        List<Notice> notices = new ArrayList<>();
        units.forEach(unit -> unit.notices().stream().filter(one -> !one.waits()).forEach(one -> notices.add(
                new Notice(unit.node().name() + "  " + one.words(), unit.node().name() + "  " + one.brief(),
                        one.colour(), false, one.act()))));
        notices.sort(Comparator.comparing((Notice one) -> !one.colour().equals(MapSigns.ALERT)));
        troubles(notices, level.small() ? 2 : 8);
    }

    /**
     * The first of these there is room for: the names, what each does and the figures side by side; the figures one over
     * another; without what each does; without what the names have in common; in small letters. A name is never cut for
     * the rest.
     */
    private Columns columns(List<String> names, List<String> works, int count, String title) {
        double side = FIGURE * count + BETWEEN * (count - 1);
        double work = widest(works, Flow.SMALL) + 12;
        double whole = widest(names, Flow.LABEL) + 12;
        double ends = title.isEmpty() ? whole : widest(names.stream().map(one -> after(one, title)).toList(),
                Flow.LABEL) + 12;
        double small = widest(names, Flow.SMALL) + 12;
        if (!works.isEmpty()) {
            for (double figures : new double[]{side, PILE}) {
                if (whole + work + figures <= room) {
                    return columns(whole, work, figures == PILE ? 1 : count, Flow.LABEL);
                }
            }
        }
        for (double figures : new double[]{side, PILE}) {
            for (double name : new double[]{whole, ends}) {
                if (name + figures <= room) {
                    return columns(name, 0, figures == PILE ? 1 : count, Flow.LABEL);
                }
            }
        }
        cut = small + PILE > room;
        return columns(small, 0, 1, Flow.SMALL);
    }

    /** The figures at the right end, as wide as what is left for them, and never more than it takes to read them. */
    private Columns columns(double name, double work, int count, Font font) {
        double each = count == 1 ? Math.max(PILE, Math.min(PILED, room - name - work)) : Math.min(WIDE, (room - name
                - work - BETWEEN * (count - 1)) / count);
        double[] lefts = new double[count];
        for (int i = 0; i < count; i++) {
            lefts[i] = room - (count - i) * each - (count - 1 - i) * BETWEEN;
        }
        return new Columns(work == 0 ? -1 : name, lefts, each, font);
    }

    private static double widest(List<String> words, Font font) {
        return words.stream().mapToDouble(one -> Flow.width(one, font)).max().orElse(0);
    }

    /** The name of a server in its cabinet: without what the cabinet says already when it does not fit. */
    private static String told(String name, String title, Columns at) {
        return title.isEmpty() || Flow.width(name, at.font()) <= at.names() ? name : after(name, title);
    }

    /** Why there are no figures, in one word when there is no room for more. */
    private static String why(FleetMap.Unit unit, double room) {
        String said = unit.said().isEmpty() ? t("not open") : unit.said();
        return Flow.width(said, Flow.SMALL) <= room ? said : switch (unit.stage()) {
            case OPEN, SILENT -> t("silent");
            case REFUSED -> t("refused");
            case ASKS -> context("servers", "locked");
            default -> said;
        };
    }

    /**
     * The one program that says best what a server is for: the first of the kind there are the most of. What stands in
     * front of the others says the least.
     */
    private static String telling(FleetMap.Unit unit) {
        return kinds(programs(unit, List.of()), Integer.MAX_VALUE).stream().max(Comparator.comparingInt(
                (List<Serving.Program> kind) -> kind.size()).thenComparing(kind -> switch (Family.of(kind.get(0))) {
                    case WEB, CONTAINERS, UNKNOWN, SYSTEM -> 0;
                    default -> 1;
                })).map(kind -> name(kind.get(0), false)).orElse("");
    }

    private static String after(String name, String title) {
        String rest = name.startsWith(title) ? name.substring(title.length()).replaceFirst("^[-_. ]+", "") : name;
        return rest.isEmpty() ? name : rest;
    }

    private static Color ink(List<Notice> notices) {
        return notices.stream().anyMatch(one -> one.colour().equals(MapSigns.ALERT)) ? MapSigns.ALERT
                : notices.stream().allMatch(Notice::waits) ? MapSigns.DIM : MapSigns.AMBER;
    }

    /** What several servers answer with, each program once: the ones most of them have come first. */
    static List<Serving.Program> shared(List<FleetMap.Unit> units, List<Door> doors) {
        Map<String, List<Serving.Program>> all = new LinkedHashMap<>();
        units.forEach(unit -> programs(unit, doors).forEach(one -> all.computeIfAbsent(one.name(),
                key -> new ArrayList<>()).add(one)));
        return all.values().stream().sorted(Comparator.comparingInt((List<Serving.Program> one) -> -one.size()))
                .map(alike -> {
                    Map<Integer, Boolean> ports = new TreeMap<>();
                    alike.forEach(one -> one.ports().forEach(port -> ports.merge(port.number(), port.local(),
                            Boolean::logicalAnd)));
                    return new Serving.Program(alike.get(0).name(), alike.get(0).container(), ports.entrySet().stream()
                            .map(port -> new Serving.Port(port.getKey(), port.getValue()))
                            .sorted(Comparator.comparing(Serving.Port::local)).toList(), alike.get(0).kind());
                }).toList();
    }

    // What is plugged

    private void guests() {
        List<Guest> all = plugged.guests();
        for (int i = 0; i < Math.min(level.guests(), all.size()); i++) {
            Guest one = all.get(i);
            rows.add(new Guest(one.name(), one.said(), one.ink(), i == level.guests() - 1 ? all.size() - level.guests()
                    : 0, one.item()));
        }
    }

    /** On one line whatever it is: who is connected is the first to go, since the line that arrives says it too. */
    private Door brief(Door door) {
        boolean fits = Flow.width(door.name(), Flow.LABEL) + wide(door.said()) <= room;
        return new Door(door.end(), door.port(), door.colour(), door.name(), door.root(), "", fits ? door.said() : "",
                door.saidInk(), "", door.item());
    }

    /** What a door says stands on one line when it fits, on two otherwise: whoever it is about is never cut for it. */
    private Door fitted(Door door) {
        double name = Flow.width(door.name(), Flow.LABEL) + (door.root() ? 8 + Flow.width("root", Flow.SMALL) : 0);
        double said = wide(door.said());
        double rest = wide(door.note()) + wide(door.time());
        if (name + said + rest <= room) {
            return door;
        }
        boolean low = said > 0 && name + said > room;
        // How long it takes is the first to go: it is told with the other facts.
        String time = low && said + rest - 10 > room ? "" : door.time();
        return new Door(door.end(), door.port(), door.colour(), door.name(), door.root(), door.note(), door.said(),
                door.saidInk(), time, door.item(), low || rest > 0, low);
    }

    private static double wide(String words) {
        return words.isEmpty() ? 0 : 10 + Flow.width(words, Flow.SMALL);
    }

    // How it is doing

    /**
     * Its figures; one that is not read yet keeps its place.
     *
     * @param whole true for their whole names
     */
    private static List<Figure> figures(FleetMap.Unit unit, boolean whole) {
        return figures(unit.vitals(), unit.busy(), whole);
    }

    private static List<Figure> figures(Vitals vitals, double[] busy, boolean whole) {
        double cpu = vitals == null ? -1 : vitals.cpu();
        double memory = vitals == null ? -1 : vitals.memoryUsed();
        double disk = vitals == null ? -1 : vitals.diskUsed();
        String cores = vitals == null || vitals.cores() <= 0 ? "" : vitals.cores() == 1 ? t("1 core")
                : t("{0} cores", vitals.cores());
        return List.of(new Figure(whole ? t("processor") : "cpu", cpu, busy, cores, level(cpu, Heart.ICE)),
                new Figure(whole ? t("memory") : "ram", memory, null, vitals == null || vitals.memory() <= 0 ? ""
                        : Cabinet.round(vitals.memory()), level(memory, Heart.LILAC)),
                new Figure(t("disk"), disk, null, vitals == null || vitals.disk() == null ? ""
                        : Cabinet.round(vitals.disk().totalBytes()), level(disk, Heart.BLUE)));
    }

    /** The colour of the thing itself while it has room left. */
    static Color level(double share, Color colour) {
        return share >= 0.93 ? MapSigns.ALERT : share >= 0.85 ? MapSigns.AMBER : colour;
    }

    /** What can wait is left out where room is short. */
    private void troubles(List<Notice> all, double gap) {
        List<Notice> notices = level.small() ? all.stream().filter(one -> !one.waits()).toList() : all;
        if (notices.isEmpty()) {
            return;
        }
        rows.add(new Gap(gap));
        int shown = Math.min(level.troubles(), notices.size());
        for (int i = 0; i < shown; i++) {
            rows.add(new Trouble(notices.get(i), i == shown - 1 ? notices.size() - shown : 0));
        }
    }

    // What it is for

    /**
     * What answers there, without the ways in that are drawn already and without the parts of the system nobody came
     * to see.
     */
    static List<Serving.Program> programs(FleetMap.Unit unit, List<Door> doors) {
        if (unit.serving() == null) {
            return List.of();
        }
        List<Integer> drawn = doors.stream().map(Door::port).toList();
        List<Serving.Program> all = new ArrayList<>();
        for (Serving.Program one : unit.serving().programs()) {
            if (one.aside() || one.name().equals("ssh") || one.name().equals("sshd")) {
                continue;
            }
            List<Serving.Port> ports = one.ports().stream().filter(port -> !drawn.contains(port.number())).toList();
            if (!ports.isEmpty()) {
                all.add(new Serving.Program(one.name(), one.container(), ports, one.kind()));
            }
        }
        return all;
    }

    /**
     * The programs by what they are for, in the order of the families. When there are more families than lines, the last
     * line is for all the ones that have none.
     */
    private static List<List<Serving.Program>> kinds(List<Serving.Program> programs, int most) {
        Map<Family, List<Serving.Program>> kinds = new EnumMap<>(Family.class);
        programs.forEach(one -> kinds.computeIfAbsent(Family.of(one), key -> new ArrayList<>()).add(one));
        List<List<Serving.Program>> all = new ArrayList<>(kinds.values());
        if (all.size() > most) {
            List<Serving.Program> rest = all.subList(most - 1, all.size()).stream().flatMap(List::stream).toList();
            all = new ArrayList<>(all.subList(0, most - 1));
            all.add(rest);
        }
        return all;
    }

    /** The one thing all of these are for, or null when they are not for the same. */
    private static Family family(List<Serving.Program> kind) {
        Family family = Family.of(kind.get(0));
        return family == Family.of(kind.get(kind.size() - 1)) ? family : null;
    }

    private static String word(List<Serving.Program> kind) {
        Family family = family(kind);
        return family == null ? t("others") : family.word();
    }

    /**
     * A line for each program while there are enough of them; else the kinds that have the most programs are one line
     * each, the largest first.
     *
     * @param on   the server they are on, or null when they are on several
     * @param item what a click on a line picks, or null for the programs of the line
     */
    private void works(List<Serving.Program> programs, String on, ServersMap.Item item) {
        List<List<Serving.Program>> kinds = kinds(programs, level.programs());
        if (kinds.isEmpty() && plugged.calls() == 0) {
            return;
        }
        boolean said = room >= ROOMY;
        if (said) {
            margin = Math.max(margin, 10 + Math.max(widest(kinds.stream().map(Contents::word).toList(), Flow.SMALL),
                    plugged.calls() == 0 ? 0 : Flow.width(t("calls"), Flow.SMALL)));
        }
        double from = said ? margin : 0;
        int each = kinds.stream().mapToInt(List::size).max().orElse(0);
        while (each > 1 && lines(kinds, each) > level.programs()) {
            each--;
        }
        int apart = each;
        List<Serving.Program> alone = kinds.stream().filter(one -> one.size() <= apart).flatMap(List::stream).toList();
        double names = 12 + widest(alone.stream().map(one -> name(one, said)).toList(), Flow.LABEL);
        double ports = alone.stream().mapToDouble(one -> one.runs().stream().mapToDouble(run -> MapSigns.chip(run.words())
                + Cabinet.NEXT).sum()).max().orElse(0);
        names = Math.min(names, room - from - Math.min(ports, (room - from) * 0.5));
        rows.add(new Gap(8));
        for (List<Serving.Program> kind : kinds) {
            ServersMap.Item leads = item != null ? item : new ServersMap.Works(on, family(kind));
            String word = said ? word(kind) : "";
            if (kind.size() > apart) {
                List<String> all = kind.stream().map(one -> name(one, false)).toList();
                int count = fit(all, Flow.LABEL, room - from, true);
                rows.add(new Programs(word, from, String.join("  ", all.subList(0, count)), all.size() - count, leads));
                continue;
            }
            for (Serving.Program one : kind) {
                rows.add(program(one == kind.get(0) ? word : "", from, name(one, said), one, names, on, leads));
            }
        }
        if (plugged.calls() > 0) {
            rows.add(new Programs(said ? t("calls") : "", from, said ? t("{0} servers", plugged.calls())
                    : t("calls {0} servers", plugged.calls()), 0, plugged.caller()));
        }
    }

    /** How many lines these take when the kinds that have more programs than this are one line each. */
    private static int lines(List<List<Serving.Program>> kinds, int each) {
        return kinds.stream().mapToInt(one -> one.size() <= each ? one.size() : 1).sum();
    }

    /** One program and as many of its ports as there is room for, the ones others can reach first. */
    private Program program(String family, double from, String name, Serving.Program one, double names, String on,
                            ServersMap.Item item) {
        List<Serving.Run> shown = new ArrayList<>();
        // A program without a name leaves its place to its ports.
        double ports = name.isEmpty() ? 0 : names;
        double x = from + ports;
        int left = one.ports().size();
        for (Serving.Run run : one.runs()) {
            double chip = MapSigns.chip(run.words());
            int after = left - run.count();
            if (!shown.isEmpty() && x + chip + (after == 0 ? 0 : Cabinet.NEXT + Flow.width("+" + after, Flow.SMALL))
                    > room) {
                break;
            }
            shown.add(run);
            left = after;
            x += chip + Cabinet.NEXT;
        }
        return new Program(family, from, name, ports, shown, left, on, item);
    }

    /** What it does by the names of its programs, the first of each kind first; then whom it calls. */
    private void names(List<Serving.Program> programs, ServersMap.Item item) {
        List<String> names = new ArrayList<>();
        List<String> plug = plugged.doors().stream().skip(1).map(Door::name).toList();
        List<List<Serving.Program>> kinds = kinds(programs.stream().filter(one -> !plug.contains(name(one, false)))
                .toList(), Integer.MAX_VALUE);
        int deepest = kinds.stream().mapToInt(List::size).max().orElse(0);
        for (int i = 0; i < deepest; i++) {
            for (List<Serving.Program> kind : kinds) {
                if (i < kind.size()) {
                    names.add(name(kind.get(i), false));
                }
            }
        }
        if (!names.isEmpty() && level.programs() > 0) {
            rows.add(new Gap(2));
        }
        int from = 0;
        for (int line = 1; line <= level.programs() && from < names.size(); line++) {
            List<String> left = names.subList(from, names.size());
            boolean last = line == level.programs();
            int count = fit(left, Flow.SMALL, room, last);
            from += count;
            rows.add(new Names(String.join("  ", left.subList(0, count)), last ? names.size() - from : 0, item));
        }
        called();
    }

    private void called() {
        if (plugged.calls() > 0) {
            rows.add(new Names(plugged.who().isEmpty() ? t("calls {0} servers", plugged.calls()) : plugged.who() + " → "
                    + t("{0} servers", plugged.calls()), 0, plugged.caller()));
        }
    }

    /**
     * How many of these names there is room for on one line, the first whatever it takes.
     *
     * @param last whether the line says how many are left out
     */
    private static int fit(List<String> names, Font font, double room, boolean last) {
        double wide = Flow.width(names.get(0), font);
        int count = 1;
        while (count < names.size()) {
            wide += Flow.width("  ", font) + Flow.width(names.get(count), font);
            int left = names.size() - count - 1;
            if (wide + (last && left > 0 ? 10 + Flow.width("+" + left, Flow.SMALL) : 0) > room) {
                break;
            }
            count++;
        }
        return count;
    }

    /**
     * "grafana" for "grafana-server": on a server, it is one.
     *
     * @param said whether the margin says already that nobody knows what it is
     */
    private static String name(Serving.Program one, boolean said) {
        return !one.name().isEmpty() ? brief(one.name()) : said ? "" : t("unknown");
    }

    static String brief(String program) {
        return program.replaceFirst("(?<=.)-server$", "");
    }

    /** On two lines at most. */
    private static List<String> lines(String words, double room) {
        if (Flow.width(words, Flow.SMALL) <= room) {
            return List.of(words);
        }
        int end = words.length();
        while (end > 0 && Flow.width(words.substring(0, end), Flow.SMALL) > room) {
            end = words.lastIndexOf(' ', end - 1);
        }
        return end <= 0 ? List.of(words) : List.of(words.substring(0, end), words.substring(end + 1));
    }
}
