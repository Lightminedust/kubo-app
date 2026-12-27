package com.kubo.ui.servers;

import com.kubo.model.server.DiskPartition;
import com.kubo.model.services.ServiceKind;
import com.kubo.monitor.Serving;
import com.kubo.monitor.Vitals;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import com.kubo.ui.servers.Cabinet.Beside;
import com.kubo.ui.servers.Cabinet.Door;
import com.kubo.ui.servers.Cabinet.Figure;
import com.kubo.ui.servers.Cabinet.Figures;
import com.kubo.ui.servers.Cabinet.Member;
import com.kubo.ui.servers.Cabinet.Names;
import com.kubo.ui.servers.Cabinet.Notice;
import com.kubo.ui.servers.Cabinet.Program;
import com.kubo.ui.servers.Cabinet.Programs;
import com.kubo.ui.servers.Cabinet.Row;
import com.kubo.ui.servers.Cabinet.Stage;
import com.kubo.ui.servers.Cabinet.Trouble;
import com.kubo.ui.servers.Cabinet.Verb;
import com.kubo.ui.servers.Cabinet.Verbs;
import com.kubo.ui.servers.Cabinet.Words;
import com.kubo.ui.servers.Contents.Plugged;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class ContentsTest {

    private static final long GB = 1024L * 1024 * 1024;
    private static final double WIDE = 260;

    @BeforeEach
    void wordsAreMeasured() {
        assumeFalse(java.awt.GraphicsEnvironment.isHeadless(), "words are measured");
    }

    private static Serving.Program program(String name, int... ports) {
        // A port written below zero is one only the server reaches.
        return new Serving.Program(name, false, Arrays.stream(ports).mapToObj(port -> new Serving.Port(Math.abs(port),
                port < 0)).toList());
    }

    private static Serving serving(Serving.Program... programs) {
        return new Serving(List.of(programs));
    }

    private static final Serving BUSY = serving(program("nginx", 80, 443), program("sshd", 22),
            program("shop-api", -3000), program("postgresql", 5432), program("systemd-resolved", -53),
            program("jellyfin", 8096), program("vaultwarden", 8010), program("immich", 2283),
            program("prometheus-node-exporter", 9100));

    private static Notice notice(String words, boolean waits) {
        return new Notice(words, words, waits ? MapSigns.SAPPHIRE : MapSigns.ALERT, waits, () -> { });
    }

    private static FleetMap.Unit unit(String name, Stage stage, String said, Serving serving, Notice... notices) {
        Vitals vitals = stage == Stage.OPEN && said.isEmpty() ? new Vitals(name, "Ubuntu 24.04.1 LTS", 0.3, 4, 0.5,
                8 * GB, 4 * GB, new DiskPartition("/", 160 * GB, 80 * GB, 80 * GB), List.of(), false, 0, 1000) : null;
        return new FleetMap.Unit(new Network.Node(name, Network.Kind.SERVER, name, "", Color.WHITE, "", List.of(),
                List.of(), new ServersMap.Machine(name)), true, null, stage, "deploy", "203.0.113.10", "", false, 18,
                vitals, new double[0], serving, said, Color.RED, stage == Stage.OPEN ? List.of()
                : List.of(new Verb("try again", Color.WHITE, () -> { })), List.of(notices), () -> { });
    }

    private static Door door(String name, boolean root, String note, String said, String time) {
        return new Door(FleetPlan.SSH, 22, Color.WHITE, name, root, note, said, Color.WHITE, time,
                new ServersMap.Machine("web"));
    }

    private static Door port(String server, String program, int port) {
        return new Door("tcp:" + port + "@" + server, port, Color.WHITE, program, false, "", "api", Color.WHITE, "",
                new ServersMap.Port(server, port));
    }

    private static Plugged plugged(Door... doors) {
        return new Plugged(List.of(doors), List.of(), List.of(), 0, "", new ServersMap.Calls(List.of()));
    }

    private static Cabinet one(FleetMap.Unit unit, int level, double wide) {
        return Contents.of(unit, plugged(door("deploy", false, "", "", "")), level, wide, false);
    }

    private static Cabinet several(List<FleetMap.Unit> units, String title, boolean same, int level, double wide,
                                   Door... ports) {
        List<Door> doors = new ArrayList<>(List.of(door("deploy", false, "", "", "")));
        doors.addAll(List.of(ports));
        return Contents.of(units, title, same, plugged(doors.toArray(Door[]::new)), level, wide, false);
    }

    /** The lines of this kind, the ones a port is level with included. */
    private static <T extends Row> List<T> rows(Cabinet cabinet, Class<T> kind) {
        return cabinet.rows().stream().map(Cabinet.Placed::row).flatMap(row -> row instanceof Beside beside
                ? Stream.of(beside.door(), beside.row()) : Stream.of(row)).filter(kind::isInstance).map(kind::cast)
                .toList();
    }

    /** How many programs a cabinet tells of, the ones it only counts included. */
    private static int programs(Cabinet cabinet) {
        return rows(cabinet, Program.class).size() + rows(cabinet, Programs.class).stream().mapToInt(row ->
                row.words().split(" {2}").length + row.more()).sum() + rows(cabinet, Names.class).stream()
                .mapToInt(row -> row.words().split(" {2}").length + row.more()).sum();
    }

    // What is said of it

    @Test
    void theWaysInAndWhatNobodyCameForAreNotSaidAgain() {
        List<Serving.Program> said = Contents.programs(unit("web", Stage.OPEN, "", BUSY), List.of(
                door("deploy", false, "", "", ""), port("web", "postgresql", 5432)));
        assertEquals(List.of("nginx", "shop-api", "jellyfin", "vaultwarden", "immich"),
                said.stream().map(Serving.Program::name).toList());
        assertTrue(Contents.programs(unit("web", Stage.OPEN, "", null), List.of()).isEmpty(), "not read is not nothing");

        List<Serving.Program> half = Contents.programs(unit("web", Stage.OPEN, "", serving(program("nginx", 80, 443))),
                List.of(port("web", "nginx", 443)));
        assertEquals(List.of(new Serving.Port(80, false)), half.get(0).ports(), "its other port still is");
    }

    @Test
    void theLessRoomThereIsTheShorterItIs() {
        FleetMap.Unit unit = unit("web", Stage.OPEN, "", BUSY, notice("a", false), notice("b", false),
                notice("c", false), notice("d", false), notice("e", true));
        double before = Double.MAX_VALUE;
        for (int level = 0; level < Contents.LEVELS; level++) {
            Cabinet cabinet = Contents.of(unit, plugged(door("deploy", false, "203.0.113.10", "", "18 ms")), level, WIDE,
                    false);
            assertTrue(cabinet.tall() <= before, "level " + level);
            before = cabinet.tall();
            assertTrue(cabinet.ends().get(FleetPlan.SSH) > 0);
            assertEquals(3, rows(cabinet, Figure.class).size()
                    + rows(cabinet, Figures.class).stream().mapToInt(one -> one.all().size()).sum());
            List<Trouble> troubles = rows(cabinet, Trouble.class);
            assertFalse(troubles.isEmpty(), "what is wrong is always said");
            assertEquals(cabinet.small() ? 4 : 5, troubles.size() + troubles.get(troubles.size() - 1).more(),
                    "and what can wait only where there is room");
            cabinet.rows().forEach(row -> assertTrue(row.y() > 0 && row.y() < cabinet.tall()));
        }
        assertTrue(before < 80);
    }

    @Test
    void whatIsLeftOutIsCounted() {
        Serving serving = serving(IntStream.range(0, 14).mapToObj(i -> program(i % 3 == 0 ? "shop-" + i : i % 3 == 1
                ? List.of("nginx", "redis", "postgresql", "mongod", "kafka").get(i / 3) : "tool-" + i, 4000 + 10 * i))
                .toArray(Serving.Program[]::new));
        for (int level = 0; level < Contents.last(Folding.Size.SMALL) + 1; level++) {
            for (double wide : new double[]{FleetPlan.LEAST, 200, WIDE, FleetPlan.WIDEST}) {
                assertEquals(14, programs(one(unit("web", Stage.OPEN, "", serving), level, wide)),
                        "level " + level + ", " + wide);
            }
        }
        assertEquals(0, programs(one(unit("web", Stage.OPEN, "", serving), Contents.last(Folding.Size.BARE), WIDE)));
    }

    @Test
    void manyProgramsOfOneKindAreOneLine() {
        List<Serving.Program> all = new ArrayList<>(List.of(program("nginx", 80, 443), program("postgresql", 5432),
                program("redis-server", 6379)));
        IntStream.range(0, 30).forEach(i -> all.add(program("shop-" + (char) ('a' + i % 26) + i, 3000 + 2 * i)));
        Cabinet cabinet = one(unit("web", Stage.OPEN, "", new Serving(all)), 0, FleetPlan.WIDEST);

        List<Programs> lines = rows(cabinet, Programs.class);
        assertEquals(1, lines.size());
        assertEquals(30, lines.get(0).words().split(" {2}").length + lines.get(0).more());
        assertEquals(List.of("nginx", "postgresql", "redis"), rows(cabinet, Program.class).stream().map(Program::name)
                .toList(), "the others keep their lines and their ports");
        List<String> families = cabinet.rows().stream().map(Cabinet.Placed::row).map(row -> row instanceof Program one
                ? one.family() : row instanceof Programs more ? more.family() : null).filter(one -> one != null
                && !one.isEmpty()).toList();
        assertEquals(List.of(Family.WEB.word(), Family.APPS.word(), Family.DATA.word()), families,
                "what each is for is said once, what people come for first");
        assertTrue(cabinet.tall() < 330);
    }

    @Test
    void aFewProgramsHaveEachTheirLineAndTheirPorts() {
        Cabinet cabinet = one(unit("web", Stage.OPEN, "", BUSY), 0, FleetPlan.WIDEST);
        assertEquals(List.of("nginx", "shop-api", "jellyfin", "vaultwarden", "immich", "postgresql"),
                rows(cabinet, Program.class).stream().map(Program::name).toList());
        assertTrue(rows(cabinet, Programs.class).isEmpty());
        assertEquals(List.of("80", "443"), rows(cabinet, Program.class).get(0).runs().stream().map(Serving.Run::words)
                .toList());
    }

    @Test
    void whatAProgramHasTooManyPortsForIsCounted() {
        Serving serving = serving(program("shop", IntStream.range(0, 20).map(i -> 4000 + 7 * i).toArray()),
                program("farm", IntStream.range(0, 40).map(i -> 6000 + i).toArray()));
        List<Program> programs = rows(one(unit("web", Stage.OPEN, "", serving), 0, WIDE), Program.class);
        Program shop = programs.get(0);
        assertEquals(20, shop.runs().stream().mapToInt(Serving.Run::count).sum() + shop.more());
        assertTrue(shop.more() > 0 && !shop.runs().isEmpty());
        assertEquals("6000-6039", programs.get(1).runs().get(0).words());
        assertEquals(0, programs.get(1).more());
    }

    @Test
    void whoeverADoorIsAboutIsNeverCut() {
        FleetMap.Unit unit = unit("web", Stage.OPEN, "", null);
        Door full = door("kubo-web-01", true, "10.0.0.12", "write", "19 ms");
        for (double wide = FleetPlan.LEAST; wide <= FleetPlan.WIDEST; wide += 3) {
            Door door = rows(Contents.of(unit, plugged(full), 0, wide, false), Door.class).get(0);
            double room = wide - Cabinet.INSET - Cabinet.RIGHT;
            double name = Flow.width(door.name(), Flow.LABEL) + 8 + Flow.width("root", Flow.SMALL);
            double said = 10 + Flow.width(door.said(), Flow.SMALL);
            double note = Flow.width(door.note(), Flow.SMALL);
            double time = door.time().isEmpty() ? 0 : 10 + Flow.width(door.time(), Flow.SMALL);
            if (door.two()) {
                assertTrue(name + (door.low() ? 0 : said) <= room, "the first line at " + wide);
                assertTrue(note + time + (door.low() ? said : 0) <= room + 0.01, "the second at " + wide);
            } else {
                assertTrue(name + said + note + time + 10 <= room + 0.01, "the only one at " + wide);
            }
        }
        assertFalse(rows(Contents.of(unit, plugged(full), 0, FleetPlan.WIDEST, false), Door.class).get(0).two());
        assertTrue(rows(Contents.of(unit, plugged(full), 0, FleetPlan.LEAST, false), Door.class).get(0).low());
    }

    @Test
    void aServerNotConnectedSaysWhyAndWhatCanBeDone() {
        Cabinet cabinet = one(unit("web", Stage.SILENT, "no answer", null), 0, WIDE);
        assertEquals(List.of("no answer"), rows(cabinet, Words.class).stream().map(Words::words).toList());
        assertEquals(1, rows(cabinet, Verbs.class).size());
        assertTrue(rows(cabinet, Figure.class).isEmpty(), "nothing is known, nothing is drawn");

        Cabinet wordy = one(unit("web", Stage.REFUSED, "the server says its key has changed since the last time", null),
                0, 200);
        assertEquals(2, rows(wordy, Words.class).size(), "on two lines at most");
    }

    @Test
    void aNameThatDoesNotFitItsCabinetIsKnown() {
        String name = "a-very-long-name-for-a-server-of-the-shop-in-paris";
        assertTrue(one(unit(name, Stage.OPEN, "", BUSY), 0, FleetPlan.LEAST).cut());
        assertFalse(one(unit("web-01", Stage.OPEN, "", BUSY), 0, FleetPlan.LEAST).cut());
    }

    @Test
    void whomItCallsWithoutALineIsSaid() {
        Plugged calls = new Plugged(List.of(door("deploy", false, "", "", "")), List.of(), List.of(), 15, "",
                new ServersMap.Calls(List.of("mon")));
        FleetMap.Unit unit = unit("mon", Stage.OPEN, "", serving(program("prometheus", 9090)));
        for (int level = 0; level < Contents.LEVELS; level++) {
            Cabinet cabinet = Contents.of(unit, calls, level, WIDE, false);
            List<String> said = Stream.concat(rows(cabinet, Programs.class).stream().map(Programs::words),
                    rows(cabinet, Names.class).stream().map(Names::words)).filter(words -> words.contains("15")).toList();
            assertEquals(1, said.size(), "level " + level);
        }
    }

    // Several

    @Test
    void serversThatDoTheSameSayItOnce() {
        List<FleetMap.Unit> units = IntStream.rangeClosed(1, 3).mapToObj(i -> unit("web-0" + i, Stage.OPEN, "",
                serving(program("nginx", 80, 443), program("shop-" + i, 3000 + 10 * i)))).toList();
        Cabinet cabinet = several(units, "web", true, 0, WIDE);

        assertEquals(List.of("web-01", "web-02", "web-03"), rows(cabinet, Member.class).stream().map(Member::name)
                .toList());
        assertTrue(rows(cabinet, Member.class).stream().allMatch(one -> one.work().isEmpty() && one.said().isEmpty()));
        List<Program> programs = rows(cabinet, Program.class);
        assertEquals(1, programs.stream().filter(one -> one.name().equals("nginx")).count());
        assertEquals("nginx", programs.get(0).name());
        assertEquals(1, rows(cabinet, Door.class).size(), "one line for the three of them");
    }

    @Test
    void whatServersShareComesFirstWithThePortsOfAll() {
        List<FleetMap.Unit> units = List.of(unit("a", Stage.OPEN, "", serving(program("gitea", 3000),
                        program("nginx", 80))), unit("b", Stage.OPEN, "", serving(program("nginx", -80, 443))),
                unit("c", Stage.OPEN, "", null));
        List<Serving.Program> shared = Contents.shared(units, List.of());
        assertEquals(List.of("nginx", "gitea"), shared.stream().map(Serving.Program::name).toList());
        assertEquals(List.of(new Serving.Port(80, false), new Serving.Port(443, false)), shared.get(0).ports(),
                "reached on one of them is reached");
        assertEquals(ServiceKind.WEB, shared.get(0).kind());
    }

    @Test
    void eachOfServersThatDoNotDoTheSameHasItsPortOnItsLine() {
        List<FleetMap.Unit> units = List.of(unit("pg-01", Stage.OPEN, "", serving(program("postgresql", 5432))),
                unit("cache-01", Stage.OPEN, "", serving(program("redis-server", 6379),
                        program("redis-sentinel", 26379))));
        Cabinet cabinet = several(units, "", false, 0, FleetPlan.WIDEST, port("pg-01", "postgresql", 5432),
                port("cache-01", "redis", 6379), port("cache-01", "redis-sentinel", 26379));

        List<Beside> level = cabinet.rows().stream().map(Cabinet.Placed::row).filter(Beside.class::isInstance)
                .map(Beside.class::cast).toList();
        assertEquals(List.of(FleetPlan.SSH, "tcp:5432@pg-01", "tcp:6379@cache-01", "tcp:26379@cache-01"),
                level.stream().map(one -> one.door().end()).toList());
        assertEquals("pg-01", ((Member) level.get(1).row()).name());
        assertEquals("cache-01", ((Member) level.get(2).row()).name());
        assertEquals("redis-sentinel", ((Words) level.get(3).row()).words(), "the next ones say what they are");
        assertTrue(cabinet.ends().get("tcp:5432@pg-01") < cabinet.ends().get("tcp:6379@cache-01"));
        assertEquals(List.of("postgresql", "redis"), rows(cabinet, Member.class).stream().map(Member::work).toList());
        assertTrue(rows(cabinet, Program.class).isEmpty(), "none answers for the others");
    }

    @Test
    void aServerIsToldByWhatThereIsTheMostOfOnIt() {
        List<FleetMap.Unit> units = List.of(
                unit("pg", Stage.OPEN, "", serving(program("nginx", 80), program("postgresql", 5432))),
                unit("web", Stage.OPEN, "", serving(program("nginx", 80))),
                unit("apps", Stage.OPEN, "", serving(program("postgresql", 5432), program("shop-a", 3000),
                        program("shop-b", 3001))),
                unit("bare", Stage.OPEN, "", serving(program("prometheus-node-exporter", 9100))));
        assertEquals(List.of("postgresql", "nginx", "shop-a", ""), rows(several(units, "", false, 0,
                FleetPlan.WIDEST), Member.class).stream().map(Member::work).toList());
    }

    @Test
    void aNameGivesWayToNothing() {
        List<FleetMap.Unit> units = Stream.of("shop-storage-production-01", "shop-storage-production-02", "10.20.30.114")
                .map(name -> unit(name, Stage.OPEN, "", BUSY)).toList();
        for (String title : new String[]{"", "shop-storage-production"}) {
            for (boolean same : new boolean[]{true, false}) {
                for (double wide = FleetPlan.LEAST; wide <= FleetPlan.ALONE; wide += 7) {
                    Cabinet cabinet = several(units, title, same, 6, wide);
                    for (Member one : rows(cabinet, Member.class)) {
                        assertTrue(cabinet.cut() || Flow.width(one.name(), one.at().font()) <= one.at().names() + 4,
                                one.name() + " in " + wide);
                        assertTrue(one.at().lefts()[0] >= 0);
                        double end = one.at().lefts()[one.at().lefts().length - 1] + one.at().wide();
                        assertEquals(wide - Cabinet.INSET - Cabinet.RIGHT, end, 0.01, "the figures end with the cabinet");
                    }
                }
            }
        }
        assertEquals("01", rows(several(units, "shop-storage-production", true, 6, 170), Member.class).get(0).name(),
                "what the cabinet is called already goes first");
    }

    @Test
    void whatIsLevelWithAPortInTheRightWallEndsBeforeIt() {
        List<FleetMap.Unit> units = List.of(unit("pg-01", Stage.OPEN, "", serving(program("postgresql", 5432))),
                unit("cache-01", Stage.OPEN, "", serving(program("redis-server", 6379))));
        Plugged all = plugged(door("deploy", false, "", "", ""), port("pg-01", "postgresql", 5432),
                port("cache-01", "redis", 6379));
        double before = WIDE - Cabinet.INSET - Cabinet.PORT;
        Cabinet cabinet = Contents.of(units, "", false, all, 6, WIDE, true);
        assertEquals(before, cabinet.room());
        rows(cabinet, Member.class).forEach(one -> assertEquals(before, one.at().lefts()[one.at().lefts().length - 1]
                + one.at().wide(), 0.01));
        assertEquals(WIDE - Cabinet.INSET - Cabinet.RIGHT, Contents.of(units, "", true, all, 6, WIDE, true).room(),
                "what they share has its own line");

        FleetMap.Unit unit = unit("web", Stage.OPEN, "", BUSY);
        Plugged one = plugged(door("deploy", false, "", "", ""));
        assertEquals(before, Contents.of(unit, one, Contents.first(Folding.Size.SMALL), WIDE, true).room());
        assertEquals(WIDE - Cabinet.INSET - Cabinet.RIGHT, Contents.of(unit, one, 0, WIDE, true).room(),
                "so has the port one is entered by, where there is room");
    }

    @Test
    void whyAServerHasNoFiguresIsOneWordWhereThereIsNoMore() {
        List<FleetMap.Unit> units = List.of(unit("web-01", Stage.OPEN, "", BUSY),
                unit("web-02", Stage.SILENT, "nothing answers at this address", null),
                unit("web-03", Stage.REFUSED, "the password is refused", null),
                unit("web-04", Stage.ASKS, "the key is locked", null), unit("web-05", Stage.REST, "", null));
        List<Member> wide = rows(several(units, "web", true, 0, FleetPlan.ALONE), Member.class);
        assertEquals("nothing answers at this address", wide.get(1).said());
        assertEquals("", wide.get(0).said());
        assertFalse(wide.get(4).said().isEmpty(), "nobody opened it");

        List<Member> narrow = rows(several(units, "web", true, 6, FleetPlan.LEAST), Member.class);
        assertEquals(List.of("silent", "refused", "locked"), narrow.subList(1, 4).stream().map(Member::said).toList());
    }

    @Test
    void whatIsWrongSaysOnWhichOfThem() {
        List<FleetMap.Unit> units = List.of(unit("web-01", Stage.OPEN, "", BUSY, notice("4 updates", true),
                notice("restart needed", false)), unit("web-02", Stage.OPEN, "", BUSY, notice("disk full", false)));
        List<Trouble> troubles = rows(several(units, "web", true, 0, WIDE), Trouble.class);
        assertEquals(List.of("web-01  restart needed", "web-02  disk full"), troubles.stream().map(one ->
                one.notice().words()).toList(), "what can wait is on its own page");
    }

    @Test
    void severalAreCalledByTheirNamesOrByWhatTheyAreFor() {
        FleetMap.Unit web1 = unit("web-01", Stage.OPEN, "", serving(program("nginx", 80)));
        FleetMap.Unit web2 = unit("web-02", Stage.SILENT, "no answer", null);
        FleetMap.Unit pg = unit("pg-01", Stage.OPEN, "", serving(program("postgresql", 5432)));
        FleetMap.Unit redis = unit("cache-01", Stage.OPEN, "", serving(program("redis-server", 6379)));
        assertEquals("web", Contents.title(List.of(web1, web2)));
        assertEquals(Family.DATA.word(), Contents.title(List.of(pg, redis)));
        assertEquals("", Contents.title(List.of(web1, pg)));
        assertEquals("", Contents.title(List.of(pg, unit("nas", Stage.SILENT, "no answer", null))),
                "one nobody read is not said to be for the same");
    }

    @Test
    void aServerIsOneWhateverItsNameSays() {
        assertEquals("grafana", Contents.brief("grafana-server"));
        assertEquals("redis", Contents.brief("redis-server"));
        assertEquals("-server", Contents.brief("-server"));
        assertEquals("server-farm", Contents.brief("server-farm"));
    }

    @Test
    void aFigureChangesColourBeforeItIsTooLate() {
        assertEquals(Color.WHITE, Contents.level(0.84, Color.WHITE));
        assertEquals(MapSigns.AMBER, Contents.level(0.85, Color.WHITE));
        assertEquals(MapSigns.ALERT, Contents.level(0.93, Color.WHITE));
        assertEquals(Color.WHITE, Contents.level(-1, Color.WHITE), "not read");
    }
}
