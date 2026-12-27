package com.kubo.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.network.Connection;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Identity;
import com.kubo.model.network.Kin;
import com.kubo.model.network.Link;
import com.kubo.model.network.ListeningSocket;
import com.kubo.model.network.Naming;
import com.kubo.model.network.Naming.Place;
import com.kubo.model.network.Program;
import com.kubo.model.network.Resolvers;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.ServiceOwner.Kind;
import com.kubo.model.network.Voice;
import com.kubo.model.network.Voice.Between;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.network.VoiceCommands.Box;
import com.kubo.network.VoiceCommands.Heard;
import com.kubo.network.VoiceCommands.Inner;
import com.kubo.network.VoiceCommands.Line;
import com.kubo.network.VoiceCommands.Over;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** How two of them talk, from one listening after the other. */
class VoiceBookTest {

    private static final Program NGINX = new Program(Kind.SYSTEM, "nginx", 0);
    private static final Program SHOP = new Program(Kind.SYSTEM, "node", 0);
    private static final Program JOBS = new Program(Kind.SYSTEM, "jobs", 0);
    private static final Program REDIS = new Program(Kind.SYSTEM, "redis-server", 0);
    private static final Program HIDDEN = new Program(Kind.UNKNOWN, "", -9000);
    private static final Program CORE = Program.container("shop-core");
    private static final Program CACHE = Program.container("shop-cache");
    private static final Program BASE = Program.container("shop-base");

    private static final Between VISITS = Between.visits(NGINX, 443);
    private static final Between ASKS = Between.programs(SHOP, REDIS, 6379);
    private static final Between INSIDE = Between.programs(CORE, BASE, 5432);
    private static final Between CACHED = Between.programs(CORE, CACHE, 6380);
    private static final Between CORE_VISITS = Between.visits(CORE, 8787);

    private static final Naming PLACES = Naming.of(new Identity(
            List.of(new Link("lo", "UNKNOWN", "", 65536, List.of(new Link.Address("127.0.0.1", 8, false))),
                    new Link("eth0", "UP", "", 1500, List.of(new Link.Address("203.0.113.10", 24, false))),
                    new Link("br-41317674355a", "UP", "", 1500, List.of(new Link.Address("172.18.0.1", 16, false)))),
            List.of(), Resolvers.none(), "203.0.113.10"),
            List.of(new DockerNetwork("41317674355ab9", "shop_default", "bridge", "local", List.of())),
            Set.of("shop-core", "shop-cache", "shop-base"), Map.of(
            "shop-core", List.of(PortMapping.published("0.0.0.0", 8787, 3000, "tcp")),
            "shop-cache", List.of(PortMapping.published("127.0.0.1", 6380, 6379, "tcp")),
            "shop-base", List.of(PortMapping.exposedOnly(5432, "tcp"))));

    private static final List<Endpoint> LISTENING = List.of(port(443, Kind.SYSTEM, "nginx"),
            port(6379, Kind.SYSTEM, "redis-server"), port(8787, Kind.DOCKER, "shop-core"),
            port(6380, Kind.DOCKER, "shop-cache"), port(9000, Kind.UNKNOWN, ""));

    private static final TalkCommands.Read READ = new TalkCommands.Read(List.of(
            new Connection(Protocol.TCP, "127.0.0.1", 40001, "127.0.0.1", 6379, "node", 21, false)), Map.of(), List.of(
            new TalkCommands.Box("shop-core", 10, List.of("172.18.0.4"), List.of(
                    new TalkCommands.Line(false, 5432, "172.18.0.2", 1),
                    new TalkCommands.Line(false, 6379, "172.18.0.3", 0))),
            new TalkCommands.Box("shop-cache", 11, List.of("172.18.0.3"), List.of()),
            new TalkCommands.Box("shop-base", 12, List.of("172.18.0.2"), List.of())));

    private static Endpoint port(int port, Kind kind, String name) {
        return new Endpoint(new ListeningSocket(new ListeningPort(Protocol.TCP, "0.0.0.0", port, name), 700),
                new ServiceOwner(kind, name, "", name, 700), List.of(), Endpoint.Reach.OPEN);
    }

    private final TalkBook talks = new TalkBook();
    private final VoiceBook book = new VoiceBook();

    private TalkBook.Ears ears(TalkCommands.Read read) {
        talks.read(read, LISTENING, PLACES, new Kin(Map.of(), List.of()), List.of(), List.of(), List.of(),
                Instant.parse("2026-12-23T10:00:00Z"));
        return talks.ears();
    }

    /** Listens to these at that moment, the way it is asked for on a server. */
    private Map<Between, Voice> hear(double at, List<Line> open, List<Over> over, List<Box> boxes, Between... wanted) {
        return hear(new Heard(at, open, Map.of(), over, boxes), wanted);
    }

    private Map<Between, Voice> hear(Heard heard, Between... wanted) {
        TalkBook.Ears ears = ears(READ);
        return book.hear(heard, ears.ports(List.of(wanted)), List.of(wanted), ears, heard.at());
    }

    private static Line line(String here, int herePort, String there, int therePort, long sent, long received) {
        return new Line(here, herePort, there, therePort, sent, received, 0);
    }

    private static Line visitor(int from, long sent, long received) {
        return line("203.0.113.10", 443, "192.0.2.17", from, sent, received);
    }

    // On the server

    @Test
    void itTakesTwoToKnowHowMuchGoesThrough() {
        Voice first = hear(100, List.of(visitor(51234, 90000, 4000)), List.of(), List.of(), VISITS).get(VISITS);
        assertEquals(1, first.open());
        assertFalse(first.talks(), "all it said since it opened says nothing of now");
        assertEquals(-1, first.answered());
        Voice second = hear(102, List.of(visitor(51234, 110000, 4400)), List.of(), List.of(), VISITS).get(VISITS);
        assertEquals(10000, second.answered(), 0.001);
        assertEquals(200, second.asked(), 0.001, "what the server received is what was asked of it");
        assertEquals(1, second.beats().stream().filter(Voice.Beat::heard).count());
    }

    @Test
    void whoAsksIsWhoCalledWhicheverEndSaysIt() {
        hear(100, List.of(line("127.0.0.1", 40001, "127.0.0.1", 6379, 0, 0), line("127.0.0.1", 6379, "127.0.0.1", 40001,
                0, 0)), List.of(), List.of(), ASKS);
        Voice voice = hear(102, List.of(line("127.0.0.1", 40001, "127.0.0.1", 6379, 100, 5000), line("127.0.0.1", 6379,
                "127.0.0.1", 40001, 5000, 100)), List.of(), List.of(), ASKS).get(ASKS);
        assertEquals(1, voice.open(), "one connection, though both its ends are on the server");
        assertEquals(50, voice.asked(), 0.001);
        assertEquals(2500, voice.answered(), 0.001);
    }

    @Test
    void oneThatOpenedSinceSaidAllItSaidSince() {
        hear(100, List.of(visitor(51234, 0, 0)), List.of(), List.of(), VISITS);
        Voice voice = hear(102, List.of(visitor(51234, 0, 0), visitor(51300, 8000, 200)), List.of(), List.of(), VISITS)
                .get(VISITS);
        assertEquals(2, voice.open());
        assertEquals(4000, voice.answered(), 0.001);
    }

    @Test
    void afterALongWhileItStartsAgain() {
        hear(100, List.of(visitor(51234, 0, 0)), List.of(), List.of(), VISITS);
        Voice voice = hear(130, List.of(visitor(51234, 9_000_000, 0)), List.of(), List.of(), VISITS).get(VISITS);
        assertEquals(-1, voice.answered(), "nobody knows when it went through");
        assertEquals(1000, hear(132, List.of(visitor(51234, 9_002_000, 0)), List.of(), List.of(), VISITS).get(VISITS)
                .answered(), 0.001);
    }

    @Test
    void whoIsNotConnectedSaysNothingAndWhoSaysNothingIsQuiet() {
        hear(100, List.of(), List.of(), List.of(), VISITS);
        Voice nobody = hear(102, List.of(), List.of(), List.of(), VISITS).get(VISITS);
        assertEquals(0, nobody.open());
        assertEquals(0, nobody.asked());
        hear(104, List.of(new Line("203.0.113.10", 443, "192.0.2.17", 51234, 10, 10, 31)), List.of(), List.of(), VISITS);
        assertEquals(33, hear(106, List.of(new Line("203.0.113.10", 443, "192.0.2.17", 51234, 10, 10, 33)), List.of(),
                List.of(), VISITS).get(VISITS).quiet());
    }

    @Test
    void whatTheKernelDoesNotCountIsNotSilence() {
        for (double at : new double[]{100, 102}) {
            Voice voice = hear(at, List.of(new Line("203.0.113.10", 443, "192.0.2.17", 51234, -1, -1, -1)), List.of(),
                    List.of(), VISITS).get(VISITS);
            assertEquals(1, voice.open());
            assertEquals(-1, voice.asked());
        }
    }

    @Test
    void shortCallsAreCountedByTheMomentTheyEnded() {
        Voice voice = hear(100, List.of(), List.of(new Over(false, 6379, "127.0.0.1", Map.of(0, 3, 4, 5))), List.of(),
                ASKS).get(ASKS);
        assertTrue(voice.calls());
        assertEquals(8, voice.ended());
        assertEquals(3, voice.beats().get(Voice.BEATS - 1).ended(), "the last ones");
        assertEquals(5, voice.beats().get(Voice.BEATS - 5).ended());
    }

    @Test
    void aPortWithTooManyConnectionsIsNotTold() {
        assertNull(hear(new Heard(100, List.of(), Map.of(443, 5200), List.of(), List.of()), VISITS).get(VISITS));
    }

    @Test
    void withoutRootNobodyKnowsWhetherAnybodyComes() {
        Between hidden = Between.visits(HIDDEN, 9000);
        assertNull(hear(100, List.of(), List.of(), List.of(), hidden).get(hidden),
                "Docker may hold it, and whoever comes would not be among the server's own");
        assertEquals(1, hear(102, List.of(line("203.0.113.10", 9000, "192.0.2.17", 51234, 0, 0)), List.of(), List.of(),
                hidden).get(hidden).open());
    }

    @Test
    void whatWasHeardIsKeptForWhoeverComesBackWithinTheMinute() {
        hear(100, List.of(visitor(51234, 0, 0)), List.of(), List.of(), VISITS);
        hear(102, List.of(visitor(51234, 4000, 0)), List.of(), List.of(), VISITS);
        hear(104, List.of(), List.of(), List.of(), ASKS);
        Voice back = hear(130, List.of(visitor(51234, 4000, 0)), List.of(), List.of(), VISITS).get(VISITS);
        assertEquals(1, back.beats().stream().filter(beat -> beat.answered() == 2000).count());
        assertEquals(0, hear(190, List.of(), List.of(), List.of(), VISITS).get(VISITS).beats().stream()
                .filter(beat -> beat.answered() > 0).count(), "and no longer");
    }

    // In the containers

    private static Box box(int pid, long received, long sent, List<Inner> open, Over... over) {
        return new Box(pid, true, received, sent, open, Map.of(), List.of(over));
    }

    private static final Inner TO_BASE = new Inner(false, "172.18.0.4", 40100, "172.18.0.2", 5432);
    private static final Inner FROM_CORE = new Inner(true, "172.18.0.2", 5432, "172.18.0.4", 40100);
    private static final Inner TO_CACHE = new Inner(false, "172.18.0.4", 40200, "172.18.0.3", 6379);
    private static final Inner FROM_CORE_TOO = new Inner(true, "172.18.0.3", 6379, "172.18.0.4", 40200);
    private static final Inner VISITOR = new Inner(true, "172.18.0.4", 3000, "192.0.2.17", 51234);

    @Test
    void allThatAContainerSaysIsSaidToTheOnlyOneItIsConnectedWith() {
        List<Box> before = List.of(box(10, 0, 0, List.of(TO_BASE)), box(12, 1000, 5000, List.of(FROM_CORE)));
        List<Box> after = List.of(box(10, 20000, 400, List.of(TO_BASE)), box(12, 1400, 25000, List.of(FROM_CORE)));
        hear(100, List.of(), List.of(), before, INSIDE);
        Voice voice = hear(102, List.of(), List.of(), after, INSIDE).get(INSIDE);
        assertEquals(1, voice.open(), "though both of them say it");
        assertEquals(200, voice.asked(), 0.001);
        assertEquals(10000, voice.answered(), 0.001);
    }

    @Test
    void whatIsLeftOnceTheOthersAreKnownIsTheLastOnes() {
        List<Inner> core = List.of(TO_BASE, TO_CACHE, VISITOR);
        hear(100, List.of(), List.of(), List.of(box(10, 0, 0, core), box(11, 0, 0, List.of(FROM_CORE_TOO)),
                box(12, 0, 0, List.of(FROM_CORE))), CORE_VISITS, INSIDE, CACHED);
        Map<Between, Voice> told = hear(102, List.of(), List.of(), List.of(box(10, 2000 + 600 + 300, 80000 + 400 + 200, core),
                box(11, 200, 300, List.of(FROM_CORE_TOO)), box(12, 400, 600, List.of(FROM_CORE))), CORE_VISITS, INSIDE, CACHED);
        assertEquals(1000, told.get(CORE_VISITS).asked(), 0.001);
        assertEquals(40000, told.get(CORE_VISITS).answered(), 0.001);
        assertEquals(200, told.get(INSIDE).asked(), 0.001);
        assertEquals(150, told.get(CACHED).answered(), 0.001);
    }

    @Test
    void aTrifleThatIsLeftIsNobodyTalking() {
        List<Inner> core = List.of(TO_BASE, VISITOR);
        hear(100, List.of(), List.of(), List.of(box(10, 0, 0, core), box(12, 0, 0, List.of(FROM_CORE))), CORE_VISITS);
        Voice voice = hear(102, List.of(), List.of(), List.of(box(10, 1_000_040, 40_010, core), box(12, 40_000, 1_000_000,
                List.of(FROM_CORE))), CORE_VISITS).get(CORE_VISITS);
        assertEquals(0, voice.asked());
        assertEquals(0, voice.answered());
    }

    @Test
    void withTwoUnknownNobodyCanTellWhichOneTalks() {
        Inner second = new Inner(false, "172.18.0.4", 40300, "192.0.2.80", 443);
        List<Inner> core = List.of(second, VISITOR);
        hear(100, List.of(), List.of(), List.of(box(10, 0, 0, core)), CORE_VISITS);
        Voice voice = hear(102, List.of(), List.of(), List.of(box(10, 9000, 9000, core)), CORE_VISITS).get(CORE_VISITS);
        assertEquals(1, voice.open());
        assertEquals(-1, voice.asked());
    }

    @Test
    void whatGoesThroughOtherwiseThanByConnectionsSaysNothing() {
        for (int i = 0; i < 2; i++) {
            Voice voice = hear(100 + 2 * i, List.of(), List.of(), List.of(new Box(12, false, i * 9000, i * 9000,
                    List.of(FROM_CORE), Map.of(), List.of())), INSIDE).get(INSIDE);
            assertEquals(-1, voice.asked());
            assertEquals(1, voice.open());
        }
    }

    @Test
    void whatTheServerAsksOfAContainerIsTakenAwayFirst() {
        Between published = Between.programs(SHOP, CACHE, 6380);
        TalkCommands.Read read = new TalkCommands.Read(List.of(new Connection(Protocol.TCP, "127.0.0.1", 40400, "127.0.0.1",
                6380, "node", 21, false)), Map.of(), READ.boxes());
        Inner gateway = new Inner(true, "172.18.0.3", 6379, "172.18.0.1", 60000);
        for (int i = 0; i < 2; i++) {
            TalkBook.Ears ears = ears(read);
            List<Between> wanted = List.of(published, CACHED);
            Map<Between, Voice> told = book.hear(new Heard(100 + 2 * i, List.of(line("127.0.0.1", 40400, "127.0.0.1", 6380,
                    i * 400, i * 1000)), Map.of(), List.of(), List.of(box(11, i * 600, i * 5000, List.of(gateway,
                    FROM_CORE_TOO)))), ears.ports(wanted), wanted, ears, 100 + 2 * i);
            assertEquals(i == 0 ? -1 : 200, told.get(published).asked(), 0.001);
            assertEquals(i == 0 ? -1 : 100, told.get(CACHED).asked(), 0.001);
            assertEquals(i == 0 ? -1 : 2000, told.get(CACHED).answered(), 0.001);
        }
    }

    @Test
    void aCallFromTheServerIsNotTakenForAContainers() {
        Voice voice = hear(100, List.of(), List.of(new Over(true, 6380, "127.0.0.1", Map.of(1, 7))), List.of(box(10, 0, 0,
                List.of(), new Over(false, 6379, "172.18.0.3", Map.of(0, 2)))), CACHED).get(CACHED);
        assertEquals(2, voice.ended(), "a container has a network of its own: it never calls from the server's");
    }

    @Test
    void visitorsThatComeThroughDockersProxyAndThoseThatDoNotAreTheSamePeople() {
        List<Line> proxied = List.of(line("203.0.113.10", 8787, "2001:db8::17", 51234, 0, 0));
        List<Inner> core = List.of(VISITOR);
        hear(100, proxied, List.of(), List.of(box(10, 0, 0, core)), CORE_VISITS);
        Voice voice = hear(102, List.of(line("203.0.113.10", 8787, "2001:db8::17", 51234, 100, 100)), List.of(),
                List.of(box(10, 4000, 8000, core)), CORE_VISITS).get(CORE_VISITS);
        assertEquals(2, voice.open());
        assertEquals(4000, voice.answered(), 0.001, "all that the container said");
    }

    @Test
    void aContainerThatCannotBeListenedToIsLeftOut() {
        assertNull(hear(100, List.of(), List.of(), List.of(), INSIDE).get(INSIDE), "none of the two answered");
        Between unread = Between.programs(Program.container("172.18.0.9"), Program.container("172.18.0.8"), 5432);
        assertNull(hear(102, List.of(), List.of(), List.of(), unread).get(unread), "Docker says nothing of them");
    }

    // Where to listen

    @Test
    void whoeverTheContainersTalkToIsListenedToAsWell() {
        TalkBook.Ears ears = ears(READ);
        assertEquals(Set.of(10, 11, 12), ears.boxes(List.of(CORE_VISITS)), "to know what is left for the visitors");
        assertEquals(Set.of(), ears.boxes(List.of(ASKS)));
        assertEquals(Set.of(443, 6379), ears.ports(List.of(VISITS, ASKS)));
        assertEquals(Set.of(), ears.ports(List.of(INSIDE)), "the server has no such port");
        assertEquals(Set.of(443), ears.ports(List.of(Between.away(NGINX, 443, Place.INTERNET))));
        assertEquals(Set.of(), ears.ports(List.of(Between.away(CORE, 9443, Place.INTERNET))));
        assertEquals(Set.of(6379), ears.ports(List.of(Between.programs(JOBS, REDIS, 6379))));
    }
}
