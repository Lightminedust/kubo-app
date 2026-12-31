package com.kubo.ui.home;

import com.kubo.health.Gauge.Tone;
import com.kubo.ui.home.Sight.Trouble;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a tile tells while it is open: a figure and what it counts, what is wrong first, never what was not read. */
class InfosTest {

    private static List<String> told(Place place, Sight sight) {
        return told(place, sight, Machine.NONE);
    }

    private static List<String> told(Place place, Sight sight, Machine machine) {
        return Infos.of(place, sight, machine).stream().map(one -> String.join(" | ", one.figure(), one.words(), one.more())).toList();
    }

    private static Item item(String name, String said, Tone tone, String opens) {
        return Item.of(name, said, tone, opens);
    }

    @Test
    void theFigureASentenceBeginsWithStandsApart() {
        for (Map.Entry<String, List<String>> one : Map.of("9 containers running", List.of("9", "containers running"), "4.2 GB left on /", List.of("4.2 GB", "left on /"),
                "4,2 Go libres sur /", List.of("4,2 Go", "libres sur /"), "3 open ports", List.of("3", "open ports"), "2 bases", List.of("2", "bases"),
                "91 % de /", List.of("91 %", "de /"), "port 6379 open to the internet", List.of("", "port 6379 open to the internet"),
                "512 B left on /boot", List.of("512 B", "left on /boot"), "/ is 91% full", List.of("", "/ is 91% full")).entrySet()) {
            Info its = Info.of(one.getKey(), Tone.GOOD, "");
            assertEquals(one.getValue(), List.of(its.figure(), its.words()), one.getKey());
        }
    }

    @Test
    void whatIsWrongIsToldFirstAndOpensOnItself() {
        Sight services = Sight.of("3", List.of(item("mailer", "", Tone.BAD, "services:mailer"), item("nginx", "", Tone.GOOD, "services:nginx"),
                item("ssh", "", Tone.GOOD, "services:ssh"))).but(new Trouble("1 service failed", Tone.BAD, "services:mailer"));
        assertEquals(List.of("1 | service failed | ", "2 | running | "), told(Place.SERVICES, services));
        assertEquals(List.of("services:mailer", "services"), Infos.of(Place.SERVICES, services, Machine.NONE).stream().map(Info::opens).toList());
    }

    @Test
    void aTileThatWasNotReadOrHasNothingStaysClosed() {
        assertEquals(List.of(), told(Place.DOCKER, Sight.READING));
        assertEquals(List.of(), told(Place.DOCKER, Sight.absent("not installed")));
    }

    @Test
    void aPortIsOpenOnlyOnceTheFirewallWasRead() {
        Sight ports = Sight.of("2", List.of(item("22", "ssh", Tone.GOOD, "network:22"), item("443", "nginx", Tone.GOOD, "network:443")));
        assertEquals(List.of("2 | ports listening | "), told(Place.NETWORK, ports));
        assertEquals(List.of("2 | open ports | ", "ufw | firewall on | "), told(Place.NETWORK, ports.behind("ufw", true)));
        assertEquals("ufw | firewall off | ", told(Place.NETWORK, ports.behind("ufw", false)).get(1));
        Machine busy = new Machine(null, "shop", List.of(), List.of(), "1.2 MB/s", "340 KB/s", List.of());
        assertEquals("1.2 MB/s | received | 340 KB/s sent", told(Place.NETWORK, ports.behind("ufw", true), busy).get(2));
        assertEquals(List.of(" | no open port | "), told(Place.NETWORK, Sight.of("no open port", List.of()).behind("", true)).subList(0, 1));
    }

    @Test
    void whatOnlyRootSeesIsSaidAndNothingIsCounted() {
        Sight docker = Sight.of("", List.of()).but(new Trouble("needs root", Tone.UNKNOWN, "docker"));
        assertEquals(List.of(" | needs root | "), told(Place.DOCKER, docker));
    }

    @Test
    void aDiskThatIsFullSaysItOnceAndHowMuchIsLeft() {
        Sight disks = Sight.of("", List.of(item("/", "4.2 GB left on /", Tone.WARN, "files:/").full(0.91).more("44 GB of 48 GB"),
                item("/srv", "310 GB left on /srv", Tone.GOOD, "files:/srv").full(0.4))).but(new Trouble("/ is 91% full", Tone.WARN, "files:/"));
        assertEquals(List.of("4.2 GB | left on / | 44 GB of 48 GB", "310 GB | left on /srv | "), told(Place.FILES, disks));
        assertEquals(0.91, Infos.of(Place.FILES, disks, Machine.NONE).get(0).share(), 0.001);
    }

    @Test
    void theNextTaskIsToldByItsHour() {
        Sight tasks = Sight.of("9", List.of(item("backup.sh", "18:00", Tone.GOOD, "tasks:k1"), item("logrotate", "00:00", Tone.GOOD, "tasks:k2")));
        assertEquals(List.of("18:00 | backup.sh | ", "9 | planned | "), told(Place.TASKS, tasks));
    }

    @Test
    void aCloneThatIsUpToDateHasNothingToTell() {
        Sight clones = Sight.of("3", List.of(item("shop-api", "2 not pushed", Tone.GOOD, "github:/srv/api"), item("shop-web", "up to date", Tone.GOOD, "github:/srv/web")));
        assertEquals(List.of("3 | clones here | ", "2 | not pushed | shop-api"), told(Place.GITHUB, clones));
    }

    @Test
    void onlyAFewThingsAreToldInTurn() {
        List<Item> many = java.util.stream.IntStream.range(0, 20).mapToObj(i -> item("db-" + i, "postgres", Tone.GOOD, "databases:db-" + i)).toList();
        List<String> all = told(Place.DATABASES, Sight.of("20", many));
        assertEquals("20 | databases | ", all.get(0));
        assertTrue(all.size() <= 4, all.toString());
    }

    @Test
    void oneIsNotSeveral() {
        assertEquals(List.of("1 | account | "), told(Place.USERS, Sight.of("1", List.of(item("nell", "", Tone.GOOD, "users:nell")))));
        assertEquals(List.of("1 | container running | "), told(Place.DOCKER, Sight.of("1", List.of(item("web", "", Tone.GOOD, "docker:web")))));
    }
}
