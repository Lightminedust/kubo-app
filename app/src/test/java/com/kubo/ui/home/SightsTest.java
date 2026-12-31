package com.kubo.ui.home;

import com.kubo.github.Git;
import com.kubo.hardware.Hardware;
import com.kubo.health.Finding;
import com.kubo.health.Finding.Severity;
import com.kubo.health.Gauge;
import com.kubo.health.Gauge.Mark;
import com.kubo.health.Gauge.Tone;
import com.kubo.health.HealthService.Aside;
import com.kubo.health.HealthService.Start;
import com.kubo.links.Links;
import com.kubo.links.Peer;
import com.kubo.model.server.DiskPartition;
import com.kubo.model.server.Server;
import com.kubo.model.server.ServerIdentity;
import com.kubo.model.server.ServerMetrics;
import com.kubo.monitor.Serving;
import com.kubo.monitor.Usage.Share;
import com.kubo.monitor.Usage.What;
import com.kubo.ui.Glyph;
import com.kubo.ui.server.ServerPage.Known;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What each tile of the home says, and above all what it does not say when nobody knows. */
class SightsTest {

    private static final Instant NOON = Instant.parse("2026-12-30T12:00:00Z");
    private static final Sights.More NOTHING = new Sights.More(null, null, null, null, Set.of());

    /** What the page of a server read, one line at a time. */
    private static final class Read {
        private final Map<String, List<Finding>> found = new HashMap<>();
        private final Map<String, Gauge> gauges = new HashMap<>();
        private final Map<String, Aside> asides = new HashMap<>();
        private Map<String, Serving.Program> served;
        private final Map<String, String> images = new HashMap<>();
        private final Map<String, Serving.Kept> kept = new HashMap<>();
        private boolean docker;
        private List<Share> shares = List.of();
        private boolean paced;
        private Server server;
        private boolean checking;

        Read check(String area, Gauge gauge, Finding... findings) {
            found.put(area, List.of(findings));
            gauges.put(area, gauge);
            return this;
        }

        Read ports(boolean docker, Serving.Program... programs) {
            served = new HashMap<>();
            for (Serving.Program one : programs) {
                served.put(one.name(), one);
            }
            this.docker = docker;
            return this;
        }

        Read runs(String name, String whole, String project, String image) {
            images.put(name, image);
            kept.put(name, new Serving.Kept(whole, project));
            return this;
        }

        Read takes(boolean paced, Share... shares) {
            this.shares = List.of(shares);
            this.paced = paced;
            return this;
        }

        Read disks(DiskPartition... disks) {
            server = new Server(new ServerIdentity("shop-1", "Debian GNU/Linux 13 (trixie)", "6.12", "EPYC", 4, 8L << 30,
                    new ServerIdentity.UserIdentity("nell", false, true, true)), server == null ? null : server.latestMetrics(), List.of(), List.of(disks));
            return this;
        }

        Read runs(double processor, long memory, long available) {
            server = new Server(server.identity(), new ServerMetrics(NOON, processor, 0, new ServerMetrics.LoadAverage(0.1, 0.1, 0.1),
                    new ServerMetrics.MemoryMetrics(memory, available, 0, 0), new ServerMetrics.NetworkMetrics(1200, 300), 90_000, 120),
                    List.of(), server.disks());
            return this;
        }

        Known known() {
            return new Known(found, gauges, asides, served, images, kept, docker, shares, paced, server, "checked at 14:32", checking);
        }

        Map<Place, Sight> seen(Sights.More more) {
            return Sights.of(known(), more, NOON);
        }

        Sight seen(Place place) {
            return seen(NOTHING).get(place);
        }
    }

    private static Finding found(Severity severity, String area, String title, String focus) {
        return new Finding(severity, area, title, "", focus, Finding.Fix.NONE);
    }

    private static Gauge dots(Mark... marks) {
        return Gauge.dots(List.of(marks), "");
    }

    private static Mark good(String name) {
        return new Mark(name, Tone.GOOD);
    }

    private static Sights.More on(String... platforms) {
        return new Sights.More(List.of(platforms), null, null, null, Set.of());
    }

    private static List<String> names(Sight sight) {
        return sight.items().stream().map(Item::name).toList();
    }

    @Test
    void whatWasNotReadYetIsBeingRead() {
        Map<Place, Sight> all = new Read().seen(NOTHING);
        all.forEach((place, sight) -> assertSame(Sight.State.READING, sight.state(), place.name()));
        for (Place place : Place.values()) {
            assertTrue(all.containsKey(place), place.name());
        }
    }

    @Test
    void theWorstIsToldAndOpensOnItself() {
        Sight services = new Read().check("services", dots(good("ssh"), new Mark("shop-mailer", Tone.BAD), good("nginx"), new Mark("minio", Tone.WARN)),
                found(Severity.LOOK, "services", "2 services not started at boot", "minio"), found(Severity.FIX, "services", "shop-mailer failed", "shop-mailer"))
                .seen(Place.SERVICES);
        assertEquals("shop-mailer failed", services.trouble().words());
        assertSame(Tone.BAD, services.tone());
        assertEquals("services:shop-mailer", services.trouble().opens());
        assertEquals(List.of("shop-mailer", "minio", "nginx", "ssh"), names(services), "the ones that need somebody, then the web before the way in");
        assertEquals("4", services.count());
        assertEquals("services:nginx", services.items().get(2).opens());

        Sight broken = new Read().check("services", dots(new Mark("systemd-modules-load", Tone.BAD), good("cron"), good("shop-api"), good("postgresql"),
                new Mark("shop-broken", Tone.BAD))).seen(Place.SERVICES);
        assertEquals(List.of("shop-broken", "systemd-modules-load", "postgresql", "shop-api", "cron"), names(broken),
                "what the server alone has comes before what every system has");

        Sight fine = new Read().check("services", dots(good("ssh")), found(Severity.FINE, "services", "all run", "")).seen(Place.SERVICES);
        assertNull(fine.trouble());
        assertSame(Tone.GOOD, fine.tone());
    }

    @Test
    void aServerThatDoesNotAnswerIsNotOneWithNothing() {
        for (Place place : List.of(Place.SERVICES, Place.APPS, Place.USERS, Place.NETWORK, Place.TASKS, Place.FILES)) {
            String area = place == Place.FILES ? "disk" : place.screen();
            Sight sight = new Read().check(area, Gauge.NONE, found(Severity.SILENT, area, "the server did not answer", "")).seen(place);
            assertSame(Sight.State.KNOWN, sight.state(), area);
            assertEquals("no answer", sight.trouble().words(), area);
            assertSame(Tone.WARN, sight.tone(), area);
        }
        Sight half = new Read().check("services", dots(good("ssh")), found(Severity.SILENT, "services", "the server did not answer", "")).seen(Place.SERVICES);
        assertNull(half.trouble(), "a part of it was read");
        assertEquals(1, half.items().size());
    }

    @Test
    void whatOnlyRootSeesIsNeitherGoodNorBad() {
        Sight users = new Read().check("users", dots(new Mark("root", Tone.UNKNOWN), new Mark("nell", Tone.UNKNOWN)),
                found(Severity.UNSEEN, "users", "whether ssh accepts passwords", "")).seen(Place.USERS);
        assertEquals(List.of("root", "nell"), names(users));
        assertNull(users.trouble());
        assertEquals("users:nell", users.items().get(1).opens());
    }

    @Test
    void aPortIsOpenOnlyOnceTheFirewallWasRead() {
        Read read = new Read().check("network", Gauge.named(List.of(good(":22"), good(":443"), new Mark(":6379", Tone.BAD)), ""),
                found(Severity.FIX, "network", "redis open to everybody", "6379"));
        Sight unread = read.seen(Place.NETWORK);
        assertEquals(List.of("6379", "22", "443"), names(unread), "the worst first");
        assertEquals(List.of(Tone.BAD, Tone.UNKNOWN, Tone.UNKNOWN), unread.items().stream().map(Item::tone).toList());
        assertNull(unread.holds(), "nobody could tell");
        assertEquals("network:6379", unread.trouble().opens());

        read.asides.put("network", new Aside(-1, List.of(), List.of(), null, "ufw", true));
        Sight seen = read.seen(Place.NETWORK);
        assertEquals(List.of(Tone.BAD, Tone.GOOD, Tone.GOOD), seen.items().stream().map(Item::tone).toList());
        assertTrue(seen.holds());
        assertEquals("ufw", seen.wall());
        assertEquals("no open port", new Read().check("network", Gauge.NONE).seen(Place.NETWORK).count());
    }

    @Test
    void behindEachPortStandsWhoAnswersAndWhatKeepsIt() {
        Read read = new Read().check("network", Gauge.named(List.of(good(":443"), good(":3000"), good(":5432"), good(":6379"), good(":9999")), ""))
                .check("services", dots(good("nginx"), good("postgresql@17-main"))).check("apps", dots(good("shop-front")))
                .runs("cache", "shop-cache-1", "shop", "redis:7")
                .ports(true, new Serving.Program("nginx", false, List.of(new Serving.Port(443, false))),
                        new Serving.Program("shop-front", false, List.of(new Serving.Port(3000, false))),
                        new Serving.Program("postgresql", false, List.of(new Serving.Port(5432, false))),
                        new Serving.Program("cache", true, List.of(new Serving.Port(6379, false))),
                        new Serving.Program("nc", false, List.of(new Serving.Port(9999, false), new Serving.Port(22, true))));
        List<Item> doors = read.seen(Place.NETWORK).items();
        assertEquals(List.of("nginx", "shop-front", "postgresql", "cache", "nc"), doors.stream().map(Item::said).toList());
        assertEquals(List.of("services:nginx", "apps:shop-front", "services:postgresql@17-main", "docker:shop-cache-1", ""), doors.stream().map(Item::on).toList());

        Item cache = doors.get(3);
        Map<Place, Sight> all = read.check("machine", Gauge.NONE).seen(on("docker"));
        assertTrue(cache.tied(all.get(Place.DOCKER).items().get(0)), "the port leads to its container");
        assertTrue(cache.tied(all.get(Place.DATABASES).items().get(1)), "and to the database in it");
        assertFalse(doors.get(4).tied(doors.get(0)), "what nobody keeps is tied to nothing");
    }

    @Test
    void theAppThatIsDownStandsInFront() {
        Read read = new Read().check("apps", dots(good("shop-api"), new Mark("shop-web", Tone.WARN), new Mark("shop-mailer", Tone.BAD)),
                found(Severity.FIX, "apps", "shop-mailer is down", "pm2:shop-mailer")).takes(true, new Share("shop-api", What.APP, "shop-api", 0.03, 184L << 20));
        Sight apps = read.seen(Place.APPS);
        assertEquals(List.of("shop-mailer", "shop-web", "shop-api"), names(apps));
        assertEquals("apps:pm2:shop-mailer", apps.trouble().opens());
        assertEquals("down", apps.items().get(0).said());
        assertEquals("", apps.items().get(1).said(), "what it takes was not read");
        assertEquals("3% · 184 MB", apps.items().get(2).said());
        assertSame(Sight.State.ABSENT, new Read().check("apps", Gauge.NONE, found(Severity.FINE, "apps", "no app kept running", "")).seen(Place.APPS).state());
    }

    @Test
    void dockerThatIsNotThereRefusesOrIsSilentAreThreeThings() {
        assertSame(Sight.State.ABSENT, new Read().seen(on()).get(Place.DOCKER).state());
        assertSame(Sight.State.READING, new Read().seen(on("docker")).get(Place.DOCKER).state(), "its containers were not read");

        Sight refused = new Read().check("machine", Gauge.NONE, found(Severity.UNSEEN, "docker", "whether the containers start at boot", ""))
                .ports(false).seen(on("docker")).get(Place.DOCKER);
        assertEquals("needs root", refused.trouble().words());
        assertSame(Tone.UNKNOWN, refused.tone());

        assertEquals("docker did not answer", new Read().check("machine", Gauge.NONE).ports(false).seen(on("docker")).get(Place.DOCKER).trouble().words());

        Sight none = new Read().check("machine", Gauge.NONE).ports(true).seen(on("docker")).get(Place.DOCKER);
        assertEquals("no container running", none.count(), "the stopped ones were not asked for");
        assertNull(none.trouble());
    }

    @Test
    void eachContainerSaysWhatItTakesAndWhetherItWouldComeBack() {
        Finding lost = new Finding(Severity.LOOK, "docker", "1 container not started at boot", "", "shop-web-1", Finding.Fix.CONTAINERS_AT_BOOT,
                List.of(new Finding.Item("shop-web-1", "", "shop-web-1")));
        Read read = new Read().check("machine", Gauge.NONE, lost).ports(true).runs("db", "shop-db-1", "shop", "postgres:17").runs("web", "shop-web-1", "shop", "nginx:1")
                .takes(false, new Share("db", What.CONTAINER, "db", 0.5, 210L << 20));
        Sight all = read.seen(on("docker", "kubernetes")).get(Place.DOCKER);
        assertEquals(List.of("kubernetes", "web", "db"), names(all), "a cluster always has its place, then the worst first");
        assertEquals("docker:shop-web-1", all.items().get(1).opens(), "its own screen knows it by its whole name");
        assertSame(Tone.WARN, all.items().get(1).tone());
        assertEquals("210 MB", all.items().get(2).more(), "how busy it is takes two readings");
        assertEquals("shop", all.items().get(2).of());
        assertEquals("2", all.count(), "a cluster is not a container");
        assertEquals("50% · 210 MB", read.takes(true, read.shares.get(0)).seen(on("docker")).get(Place.DOCKER).items().get(1).more());
        assertEquals(1, new Read().seen(on("kubernetes")).get(Place.DOCKER).items().size(), "a cluster alone is there too");
    }

    @Test
    void theDatabasesAreFoundWhereverTheyRun() {
        Read read = new Read().check("services", dots(good("postgresql@17-main"), good("ssh"), good("redis-exporter")))
                .runs("cache", "shop-cache-1", "shop", "valkey/valkey:8-alpine").runs("web", "shop-web-1", "shop", "nginx:1.27")
                .runs("watch", "shop-watch-1", "shop", "oliver006/redis_exporter")
                .ports(true, new Serving.Program("postgresql", false, List.of(new Serving.Port(5432, true))),
                        new Serving.Program("mongod", false, List.of(new Serving.Port(28017, true), new Serving.Port(27017, true))),
                        new Serving.Program("cache", true, List.of(new Serving.Port(6379, true))));
        List<Item> all = read.seen(Place.DATABASES).items();
        assertEquals(List.of("postgresql", "mongod", "cache"), all.stream().map(Item::name).toList());
        assertEquals(List.of("postgres", "mongodb", "redis"), all.stream().map(Item::said).toList());
        assertEquals(List.of("databases:postgres", "databases:mongodb", "databases:shop-cache-1"), all.stream().map(Item::opens).toList());
        assertEquals(List.of("services:postgresql@17-main", "", "docker:shop-cache-1"), all.stream().map(Item::on).toList());
        assertEquals(List.of("service  ·  port 5432", "port 27017", "container  ·  port 6379"), all.stream().map(Item::more).toList());

        Sight down = new Read().check("services", dots(new Mark("mariadb", Tone.BAD))).ports(true).seen(Place.DATABASES);
        assertEquals("mariadb is down", down.trouble().words());
        assertSame(Tone.BAD, down.tone());

        assertSame(Sight.State.ABSENT, new Read().check("services", dots(good("ssh"))).ports(true).seen(Place.DATABASES).state());
        assertSame(Sight.State.READING, new Read().check("services", dots(good("ssh"))).seen(Place.DATABASES).state());
        assertEquals("needs root", new Read().check("services", dots(good("ssh"))).check("machine", Gauge.NONE, found(Severity.UNSEEN,
                "docker", "whether the containers start at boot", "")).ports(false).seen(Place.DATABASES).trouble().words(),
                "they may be in containers nobody could list");
    }

    @Test
    void theNextTasksAreToldOnTheClockOfTheServer() {
        List<Integer> day = new ArrayList<>(Collections.nCopies(24, 0));
        day.set(3, 2);
        Read read = new Read().check("tasks", dots(good("backup")), found(Severity.LOOK, "tasks", "backup did not run", "k2"));
        read.asides.put("tasks", new Aside(3, day, List.of(new Start("logrotate", Instant.parse("2026-12-30T15:00:00Z"), "k1", true),
                new Start("backup", Instant.parse("2026-12-30T18:30:00Z"), "k2", false), new Start("renew", Instant.parse("2026-12-30T19:00:00Z"), "k3", false)),
                ZoneId.of("Asia/Tokyo"), "", null));
        Sight tasks = read.seen(Place.TASKS);
        assertEquals("3", tasks.count());
        assertEquals(21, tasks.hour(), 0.01);
        assertEquals(2, tasks.day().get(3));
        assertEquals(List.of("backup", "renew", "logrotate"), names(tasks), "what the system does for itself comes last");
        assertEquals(List.of("03:30", "04:00", "00:00"), tasks.items().stream().map(Item::said).toList());
        assertEquals(List.of(Tone.WARN, Tone.GOOD, Tone.GOOD), tasks.items().stream().map(Item::tone).toList());
        assertEquals("tasks:k2", tasks.items().get(0).opens());

        Read none = new Read().check("tasks", Gauge.NONE);
        none.asides.put("tasks", new Aside(0, List.of(), List.of(), ZoneId.of("UTC"), "", null));
        assertSame(Sight.State.ABSENT, none.seen(Place.TASKS).state());
    }

    @Test
    void theFullestDiskComesFirst() {
        Read read = new Read().check("disk", Gauge.bars(List.of(new Gauge.Bar("/", 0.5, Tone.GOOD), new Gauge.Bar("/srv", 0.91, Tone.WARN))),
                found(Severity.LOOK, "disk", "/srv is 91% full", "/srv")).disks(new DiskPartition("/", 100L << 30, 50L << 30, 50L << 30),
                new DiskPartition("/srv", 100L << 30, 91L << 30, 9L << 30), new DiskPartition("/boot/efi", 1L << 29, 1L << 20, (1L << 29) - (1L << 20)));
        Sight files = read.seen(Place.FILES);
        assertEquals(List.of("/srv", "/"), names(files), "the others are not worth a line");
        assertEquals(0.91, files.items().get(0).share(), 0.001);
        assertEquals("9.0 GB left on /srv", files.items().get(0).said());
        assertEquals("91.0 GB of 100.0 GB", files.items().get(0).more());
        assertEquals("files:/srv", files.items().get(0).opens());
        assertEquals("files:/srv", files.trouble().opens());
        assertEquals("", files.count(), "a number of disks would pass for a number of files");
    }

    @Test
    void aDiskSeenAtSeveralPlacesIsToldOnce() {
        Read read = new Read().check("disk", Gauge.bars(List.of(new Gauge.Bar("/etc/hosts", 0.5, Tone.GOOD), new Gauge.Bar("/", 0.5, Tone.GOOD), new Gauge.Bar("/srv", 0.2, Tone.GOOD))),
                found(Severity.FINE, "disk", "", "")).disks(new DiskPartition("/etc/hosts", 100L << 30, 50L << 30, 50L << 30),
                new DiskPartition("/", 100L << 30, 50L << 30, 50L << 30), new DiskPartition("/srv", 100L << 30, 20L << 30, 80L << 30));
        assertEquals(List.of("/", "/srv"), names(read.seen(Place.FILES)));
    }

    private static Git.Summary clone(String path, String branch, String upstream, int ahead, int behind, int changes, int conflicts, String last) {
        return new Git.Summary(path, "deploy", branch, upstream, ahead, behind, changes, conflicts, "", "", last == null ? null : Instant.parse(last), "", null);
    }

    @Test
    void whatWasWorkedOnLastComesFirstButForWhatIsTorn() {
        Sight all = new Read().seen(new Sights.More(null, List.of(clone("/srv/a", "main", "origin/main", 0, 0, 0, 0, "2026-01-01T00:00:00Z"),
                clone("/srv/b", "main", "origin/main", 2, 0, 0, 0, "2026-12-01T00:00:00Z"), clone("/srv/c", "", "", 0, 0, 0, 0, null),
                clone("/srv/d", "dev", "origin/dev", 0, 0, 3, 1, "2025-01-01T00:00:00Z")), null, null, Set.of())).get(Place.GITHUB);
        assertEquals(List.of("d", "b", "a", "c"), names(all));
        assertEquals(List.of("a conflict", "2 not pushed", "up to date", "follows nothing"), all.items().stream().map(Item::said).toList());
        assertEquals(List.of("dev  ·  /srv/d", "main  ·  /srv/b", "main  ·  /srv/a", "/srv/c"), all.items().stream().map(Item::more).toList());
        assertEquals("d in conflict", all.trouble().words());
        assertEquals("github:/srv/d", all.trouble().opens());
    }

    @Test
    void whatTheHomeReadItselfIsEmptySilentOrThere() {
        Sights.More empty = new Sights.More(null, List.of(), null, Links.NONE, Set.of());
        assertSame(Sight.State.ABSENT, new Read().seen(empty).get(Place.GITHUB).state());
        assertSame(Sight.State.ABSENT, new Read().seen(empty).get(Place.SERVERS).state());
        Map<Place, Sight> silent = new Read().seen(new Sights.More(null, null, null, null, Set.of(Place.GITHUB, Place.KEYS, Place.SERVERS)));
        for (Place place : List.of(Place.GITHUB, Place.KEYS, Place.SERVERS)) {
            assertEquals("no answer", silent.get(place).trouble().words(), place.name());
        }
        Links closed = new Links("nell", "shop-web-01", false, List.of(), List.of(), List.of("/root/.kubo/links"));
        assertEquals("needs root", new Read().seen(new Sights.More(null, null, null, closed, Set.of())).get(Place.SERVERS).trouble().words());
        Links entered = new Links("nell", "shop-web-01", false, List.of(), List.of(new Peer("kubo-backup", "shop-backup", 0, true, null, List.of(), "", "", null)),
                List.of());
        assertEquals(List.of("shop-backup"), names(new Read().seen(new Sights.More(null, null, null, entered, Set.of())).get(Place.SERVERS)),
                "one that only comes in is a link too");
    }

    @Test
    void theMachineSaysWhatFillsUpAndWhoTakesIt() {
        assertSame(Machine.NONE, Sights.machine(new Read().known(), null));
        Read read = new Read().disks(new DiskPartition("/", 100L << 30, 50L << 30, 50L << 30)).runs(23.4, 8L << 30, 3L << 30)
                .runs("db", "shop-db-1", "shop", "postgres:17").takes(true, new Share("db", What.CONTAINER, "db", 0.07, 1L << 30),
                        new Share("nginx", What.SERVICE, "nginx", 0.01, 20L << 20), new Share("rsync", What.PROGRAM, "", 0, 9L << 20));
        Machine its = Sights.machine(read.known(), Hardware.Shape.RACK);
        assertEquals("shop-1", its.name());
        assertEquals(List.of("23%", "5.0 / 8.0 GB", "50%"), its.gauges().stream().map(Machine.Gauge::said).toList());
        assertEquals("disk /", its.gauges().get(2).name());
        assertEquals(List.of("docker:shop-db-1", "services:nginx", ""), its.takers().stream().map(Machine.Taker::opens).toList());
        assertEquals(List.of(Glyph.Kind.DATABASE, Glyph.Kind.GLOBE, Glyph.Kind.FOLDER), its.takers().stream().map(Machine.Taker::sign).toList(), "a container by its image");
        assertEquals("7%", its.takers().get(0).cpu());
        assertEquals("", Sights.machine(read.takes(false, read.shares.get(0)).known(), null).takers().get(0).cpu(), "it takes two readings");
    }

    @Test
    void howMuchOfTheMemoryIsShort() {
        assertEquals("4.9 / 7.8 GB", Sights.held((long) (4.9 * (1L << 30)), (long) (7.8 * (1L << 30))));
        assertEquals("87 / 126 GB", Sights.held(87L << 30, 126L << 30));
        assertEquals("512 MB / 2.0 GB", Sights.held(512L << 20, 2L << 30));
        assertEquals("512 MB / 32 GB", Sights.held(512L << 20, 32L << 30));
        assertEquals("180 / 900 MB", Sights.held(180L << 20, 900L << 20));
    }

    @Test
    void theHealthSaysTheWorstFirstAndWhatNobodyCouldRead() {
        Read read = new Read().check("network", Gauge.NONE, found(Severity.UNSEEN, "network", "ports 22 listen on every address", "22"))
                .check("users", Gauge.NONE, found(Severity.UNSEEN, "users", "whether ssh accepts passwords", ""), found(Severity.UNSEEN, "users", "another", ""))
                .check("services", Gauge.NONE, found(Severity.FINE, "services", "every service as it should be", ""));
        Health calm = Sights.health(read.known());
        assertEquals(List.of("needs root  ·  network, users", "every service as it should be"), calm.lines().stream().map(Health.Line::words).toList());
        assertFalse(calm.fine(), "a part of it was not looked at");
        assertNull(calm.lines().get(0).finding());

        Health bad = Sights.health(read.check("disk", Gauge.NONE, found(Severity.LOOK, "disk", "/ is 91% full", "/"))
                .check("apps", Gauge.NONE, found(Severity.FIX, "apps", "shop is down", "pm2:shop"), found(Severity.SILENT, "apps", "lives", "")).known());
        assertEquals(List.of("shop is down", "/ is 91% full", "no answer  ·  apps", "needs root  ·  network, users"),
                bad.lines().stream().map(Health.Line::words).toList(), "what is fine is not told beside what is not");
        assertEquals(1, bad.fix());
        assertEquals(1, bad.look());

        assertTrue(Sights.health(new Read().check("services", Gauge.NONE, found(Severity.FINE, "services", "every service as it should be", "")).known()).fine());
        read.checking = true;
        assertFalse(Sights.health(read.known()).fine());
    }
}
