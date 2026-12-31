package com.kubo.ui.home;

import com.kubo.hardware.Hardware;
import com.kubo.health.Finding;
import com.kubo.health.Finding.Fix;
import com.kubo.health.Finding.Severity;
import com.kubo.health.Gauge.Tone;
import com.kubo.monitor.PulseWatch;
import com.kubo.ui.Dock;
import com.kubo.ui.Figures;
import com.kubo.ui.Glyph;
import com.kubo.ui.ScreenSigns;
import com.kubo.ui.home.Sight.Trouble;
import com.kubo.ui.look.LookTray;
import com.kubo.ui.look.Looks;
import com.kubo.ui.look.Saying;
import com.kubo.ui.look.Wallpaper;
import javafx.scene.layout.Region;
import javafx.geometry.Insets;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.stream.IntStream;

import static com.kubo.i18n.Words.t;

/** Renders the home of a server to PNG files, on servers nobody has. */
public final class HomePreview {

    /** What time it is in all of these. */
    static final LocalDateTime NOW = LocalDateTime.of(2027, 3, 11, 14, 32);

    /** One of them, as its home shows it. */
    record Its(Map<Place, Sight> sights, Machine machine, Health health) {
    }

    /** How the page stands: how large it is, and what is pointed at. */
    private record Look(int wide, int tall, Object pointed) {

        static Look of(int wide, int tall) {
            return new Look(wide, tall, null);
        }

        static Look at(Object pointed) {
            return new Look(1365, 663, pointed);
        }
    }

    /** What the picture says in these. */
    private static Map<String, Saying> said() {
        Sayings.Acts none = new Sayings.Acts() {
            @Override
            public void open(String key) {
            }

            @Override
            public void pick(Finding finding) {
            }
        };
        LocalTime at = LocalTime.of(14, 32);
        return Map.of("calm", new Saying("task", Saying.Mood.CALM, t("next task in {0}", "3 h 28 min"), "backup.sh, " + t("at {0}", "18:00"), () -> { }),
                "news", Sayings.happened(new PulseWatch.News(PulseWatch.What.CAME, List.of("deploy"), -1, "192.0.2.44"), at, none),
                "look", new Saying("disk", Saying.Mood.LOOK, t("{0} is {1}% full", "/", 91), t("{0} left of {1}", Figures.bytes(9L << 29), Figures.bytes(48L << 30)), () -> { }),
                "fix", Sayings.happened(new PulseWatch.News(PulseWatch.What.FELL, List.of("shop-worker"), 1, ""), at, none),
                "many", Sayings.happened(new PulseWatch.News(PulseWatch.What.RESTARTS, List.of("shop-worker", "shop-api", "shop-search"), -1, ""), at, none));
    }

    private static Saying saying;

    private HomePreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                Look usual = Look.of(1365, 663);
                render(output, "home", shop(), usual);
                render(output, "home-screen", shop(), Look.at(Place.SERVICES));
                render(output, "home-disks", shop(), Look.at(Place.FILES));
                render(output, "home-people", shop(), Look.at(Place.USERS));
                render(output, "home-code", shop(), Look.at(Place.GITHUB));
                render(output, "home-machine", shop(), Look.at(HomeMap.Pane.MACHINE));
                render(output, "home-todo", crowded(), Look.at(HomeMap.Pane.TODO));
                render(output, "home-small", shop(), Look.of(1100, 608));
                render(output, "home-large", shop(), Look.of(1900, 890));
                render(output, "home-crowded", crowded(), usual);
                render(output, "home-crowded-small", crowded(), Look.of(1100, 608));
                render(output, "home-crowded-people", crowded(), new Look(1100, 608, Place.USERS));
                render(output, "home-crowded-machine", crowded(), new Look(1100, 608, HomeMap.Pane.MACHINE));
                render(output, "home-bare", bare(), usual);
                render(output, "home-bare-absent", bare(), Look.at(Place.DOCKER));
                render(output, "home-reading", new Its(Map.of(), Machine.NONE, Health.NONE), usual);
                for (String backdrop : List.of("kubo", "night", "cat", "snow", "shell", "ascii", "fuji", "planet", "city", "macos", "gemmie", "creepy", "plain")) {
                    com.kubo.ui.look.Look look = new com.kubo.ui.look.Look(backdrop, "", "", true, false, "", 0, 0);
                    Looks.shared().show(look);
                    render(output, "look-" + backdrop, shop(), usual);
                    render(output, "look-" + backdrop + "-small", crowded(), Look.of(1100, 608));
                    render(output, "look-" + backdrop + "-large", shop(), Look.of(1900, 890));
                    render(output, "look-" + backdrop + "-screen", shop(), Look.at(Place.SERVICES));
                    render(output, "look-" + backdrop + "-code", shop(), Look.at(Place.GITHUB));
                    render(output, "look-" + backdrop + "-machine", shop(), Look.at(HomeMap.Pane.MACHINE));
                    for (Map.Entry<String, Saying> said : said().entrySet()) {
                        saying = said.getValue();
                        render(output, "look-" + backdrop + "-says-" + said.getKey(), shop(), usual);
                        render(output, "look-" + backdrop + "-says-" + said.getKey() + "-small", crowded(), Look.of(1100, 608));
                    }
                    saying = null;
                    render(output, "look-" + backdrop + "-tray", shop(), usual);
                    render(output, "look-" + backdrop + "-tray-small", shop(), Look.of(1100, 608));
                    Looks.shared().show(new com.kubo.ui.look.Look(backdrop, "", backdrop.equals("kubo") ? "white" : "coloured", true, false, "", 0, 0));
                    render(output, "look-" + backdrop + "-coloured", shop(), usual);
                }
            } catch (Throwable e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    /** Fills the home of a window that has no server, for the pictures of the whole window. */
    public static void fill(HomePage home, String said) {
        home.showForPreview(shop(), said().get(said));
    }

    private static Item item(Place place, String name) {
        return Item.of(name, "", Tone.GOOD, place.screen() + ":" + name);
    }

    private static Item item(Place place, String name, String said, Tone tone) {
        return Item.of(name, said, tone, place.screen() + ":" + name);
    }

    private static List<Item> items(Place place, String... names) {
        return Arrays.stream(names).map(name -> item(place, name)).toList();
    }

    private static Item door(String port, String who, Tone tone, String on) {
        return Item.of(port, who, tone, "network:" + port).on(on);
    }

    private static Health.Line line(Severity severity, String area, String title) {
        return Health.Line.of(new Finding(severity, area, title, "", "", Fix.NONE));
    }

    static Its shop() {
        Map<Place, Sight> all = new EnumMap<>(Place.class);
        all.put(Place.NETWORK, Sight.of("6", List.of(door("22", "ssh", Tone.GOOD, "services:ssh"), door("80", "nginx", Tone.GOOD, "services:nginx"),
                door("443", "nginx", Tone.GOOD, "services:nginx"), door("6379", "shop-cache", Tone.BAD, "docker:shop-cache"),
                door("8080", "shop-admin", Tone.WARN, "docker:shop-admin"), door("9000", "minio", Tone.GOOD, "services:minio"))).behind("ufw", true)
                .but(new Trouble(t("port {0} open to the internet", "6379"), Tone.BAD, "network:6379")));
        all.put(Place.USERS, Sight.of("4", items(Place.USERS, "root", "nell", "deploy", "alex")));
        all.put(Place.KEYS, Sight.of("11", List.of(item(Place.KEYS, "/srv/shop/.env"), item(Place.KEYS, "~/.ssh/id_ed25519"))));
        all.put(Place.SERVERS, Sight.of("2", List.of(item(Place.SERVERS, "shop-db-01").more("nell@192.0.2.20"), item(Place.SERVERS, "shop-backup")
                .more("backup@192.0.2.21"))));
        String[] uses = {"1 % · 64 Mo", "3 % · 212 Mo", "2 % · 180 Mo", "7 % · 1,1 Go", "0 % · 22 Mo", "4 % · 820 Mo", "0 % · 48 Mo", "0 % · 36 Mo", "1 % · 140 Mo"};
        List<Item> crates = items(Place.DOCKER, "shop-web", "shop-api", "shop-worker", "shop-db", "shop-cache", "shop-search", "shop-admin", "shop-mail", "grafana");
        all.put(Place.DOCKER, Sight.of("9", IntStream.range(0, uses.length).mapToObj(i -> crates.get(i).more(uses[i])).toList()));
        List<Item> services = new ArrayList<>(List.of(item(Place.SERVICES, "certs-renew", "", Tone.BAD), item(Place.SERVICES, "shop-mailer", "", Tone.BAD),
                item(Place.SERVICES, "minio", "", Tone.WARN)));
        services.addAll(items(Place.SERVICES, "nginx", "ssh", "mariadb", "cron", "docker", "containerd", "rsyslog", "fail2ban", "ufw", "systemd-journald",
                "systemd-logind", "systemd-networkd", "systemd-resolved", "systemd-timesyncd", "systemd-udevd", "polkit", "dbus", "getty@tty1", "snapd",
                "unattended-upgrades", "packagekit", "multipathd", "udisks2", "atd"));
        all.put(Place.SERVICES, Sight.of("27", services).but(new Trouble(t("{0} services failed", 2), Tone.BAD, "services:certs-renew")));
        all.put(Place.APPS, Sight.of("4", List.of(item(Place.APPS, "shop-front", "3 % · 184 Mo", Tone.GOOD), item(Place.APPS, "shop-jobs", "1 % · 96 Mo", Tone.GOOD),
                item(Place.APPS, "shop-images", "0 % · 71 Mo", Tone.GOOD), item(Place.APPS, "status-page", "0 % · 48 Mo", Tone.GOOD))));
        all.put(Place.TASKS, Sight.of("9", List.of(item(Place.TASKS, "backup.sh", "18:00", Tone.GOOD), item(Place.TASKS, "certbot renew", "23:42", Tone.GOOD),
                item(Place.TASKS, "logrotate", "00:00", Tone.GOOD), item(Place.TASKS, "clean-carts", "03:15", Tone.GOOD)))
                .at(List.of(2, 0, 1, 3, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1), 14.5));
        all.put(Place.DATABASES, Sight.of("3", List.of(Item.of("shop-db", "postgres", Tone.GOOD, "databases:shop-db").on("docker:shop-db").more(t("container")),
                Item.of("mariadb", "mariadb", Tone.GOOD, "databases:mariadb").on("services:mariadb").more("service  ·  port 3306"),
                Item.of("shop-cache", "redis", Tone.GOOD, "databases:shop-cache").on("docker:shop-cache").more(t("container") + "  ·  port 6379"))));
        all.put(Place.FILES, Sight.of("", List.of(item(Place.FILES, "/", "4,2 Go libres sur /", Tone.WARN).full(0.91).more("44 Go sur 48 Go"), item(Place.FILES, "/srv", "310 Go libres sur /srv", Tone.GOOD)
                .full(0.42).more("230 Go sur 540 Go"))).but(new Trouble(t("{0} is {1}% full", "/", 91), Tone.WARN, "hardware:/")));
        all.put(Place.GITHUB, Sight.of("3", List.of(item(Place.GITHUB, "shop-api", "2 à pousser", Tone.GOOD).more("main  ·  /srv/shop/api"),
                item(Place.GITHUB, "shop-web", "à jour", Tone.GOOD).more("main  ·  /srv/shop/web"),
                item(Place.GITHUB, "infrastructure", "à jour", Tone.GOOD).more("production  ·  /opt/infrastructure"))));
        Machine machine = new Machine(Hardware.Shape.RACK, "shop-prod-01", List.of("Ubuntu 24.04.1 LTS", t("up {0}", "41 j 6 h")),
                List.of(new Machine.Gauge(t("processor"), 0.23, "23 %"), new Machine.Gauge(t("memory"), 0.61, "4,9 / 8 Go"),
                        new Machine.Gauge(t("disk") + " /", 0.91, "91 %")), "1,2 Mo/s", "340 Ko/s",
                List.of(new Machine.Taker(Glyph.Kind.DATABASE, "shop-db", "7 %", "1,1 Go", "docker:shop-db"), new Machine.Taker(Glyph.Kind.DATABASE, "shop-search", "4 %", "820 Mo", "docker:shop-search"),
                        new Machine.Taker(Glyph.Kind.DATABASE, "mariadb", "2 %", "410 Mo", "services:mariadb"), new Machine.Taker(Glyph.Kind.WINDOW, "shop-front", "3 %", "184 Mo", "apps:shop-front"),
                        new Machine.Taker(Glyph.Kind.BOX, "docker", "1 %", "96 Mo", "services:docker")));
        Health health = new Health(List.of(line(Severity.FIX, "network", t("port {0} open to the internet", "6379")),
                line(Severity.FIX, "services", t("{0} services failed", 2)), line(Severity.LOOK, "disk", t("{0} is {1}% full", "/", 91)),
                line(Severity.LOOK, "packages", t("{0} security updates waiting", 4)), line(Severity.LOOK, "docker", t("{0} containers not started at boot", 2))),
                2, 3, t("checked at {0}", "14:32"), false);
        return new Its(all, machine, health);
    }

    /** A large one, with something wrong nearly everywhere. */
    static Its crowded() {
        Its shop = shop();
        Map<Place, Sight> all = new EnumMap<>(shop.sights());
        List<Item> doors = new ArrayList<>();
        String[][] ports = {{"22", "ssh"}, {"25", "postfix"}, {"80", "nginx"}, {"143", "dovecot"}, {"443", "nginx"}, {"465", "postfix"}, {"587", "postfix"},
                {"993", "dovecot"}, {"3000", "grafana"}, {"5432", "postgresql"}, {"6379", "shop-cache"}, {"8080", "traefik"}, {"8443", "traefik"}, {"9000", "minio"},
                {"9090", "prometheus"}, {"9200", "elasticsearch"}, {"25565", "minecraft"}, {"51820", "wireguard"}};
        for (String[] port : ports) {
            doors.add(door(port[0], port[1], Set.of("5432", "6379", "9200").contains(port[0]) ? Tone.BAD : port[0].length() > 3 ? Tone.WARN : Tone.GOOD,
                    "services:" + port[1]));
        }
        all.put(Place.NETWORK, Sight.of("18", doors).behind("firewalld", false)
                .but(new Trouble(t("the certificate of {0} has expired", "customers.shop.example.com"), Tone.BAD, "network")));
        all.put(Place.USERS, Sight.of("12", items(Place.USERS, "root", "nell", "alex", "deploy", "lea", "backup-operator", "svc-gitlab", "ops", "shop", "api", "ci",
                "audit")).but(new Trouble(t("the ssh server accepts passwords"), Tone.WARN, "users")));
        all.put(Place.KEYS, Sight.of("47", List.of(item(Place.KEYS, "/srv/customers/www/.env", "", Tone.BAD), item(Place.KEYS, "/opt/gitlab/runner.key", "", Tone.WARN)))
                .but(new Trouble(t("{0} to fix", 3), Tone.BAD, "keys")));
        all.put(Place.SERVERS, Sight.of("6", items(Place.SERVERS, "shop-db-01", "shop-db-02", "shop-backup", "shop-cache-eu-west", "monitoring", "vpn")));
        List<Item> crates = new ArrayList<>();
        for (String project : List.of("storefront", "checkout", "customers", "analytics", "mail", "monitoring", "gitlab", "warehouse", "payments", "images", "search",
                "accounting", "support", "intranet")) {
            for (int i = 1; i < 7; i++) {
                crates.add(item(Place.DOCKER, project + "-" + i, "", project.equals("mail") && i == 2 ? Tone.WARN : Tone.GOOD).in(project));
            }
        }
        all.put(Place.DOCKER, Sight.of("84", crates).but(new Trouble(t("{0} containers not started at boot", 4), Tone.WARN, "docker")));
        List<Item> services = new ArrayList<>(shop.sights().get(Place.SERVICES).items());
        for (int i = 0; i < 116; i++) {
            services.add(item(Place.SERVICES, "worker@" + i));
        }
        all.put(Place.SERVICES, Sight.of("143", services).but(new Trouble(t("{0} services failed", 2), Tone.BAD, "services:certs-renew")));
        List<Item> apps = new ArrayList<>(List.of(item(Place.APPS, "shop-mailer", com.kubo.i18n.Words.context("app", "down"), Tone.BAD),
                item(Place.APPS, "shop-video", com.kubo.i18n.Words.context("app", "down"), Tone.BAD)));
        for (String name : List.of("shop-front", "shop-api", "shop-jobs", "shop-images", "shop-search", "shop-accounting-export", "status-page", "webhooks", "intranet",
                "support-chat")) {
            apps.add(item(Place.APPS, name, "2 % · 184 Mo", Tone.GOOD));
        }
        all.put(Place.APPS, Sight.of("12", apps).but(new Trouble(t("{0} apps are down", 2), Tone.BAD, "apps:shop-mailer")));
        all.put(Place.TASKS, Sight.of("61", List.of(item(Place.TASKS, "nightly-customers.sh", "02:30", Tone.WARN), item(Place.TASKS, "certbot renew", "03:42", Tone.GOOD),
                item(Place.TASKS, "logrotate", "04:00", Tone.GOOD))).at(List.of(9, 4, 6, 12, 5, 3, 3, 3, 3, 3, 3, 3, 4, 3, 3, 3, 3, 3, 4, 3, 3, 3, 3, 5), 2.2)
                .but(new Trouble(t("{0} did not run", "/opt/backup/nightly-customers.sh"), Tone.WARN, "tasks")));
        all.put(Place.DATABASES, Sight.of("7", List.of(Item.of("postgresql", "postgres", Tone.GOOD, "databases:postgresql").on("services:postgresql"),
                Item.of("shop-cache", "redis", Tone.GOOD, "databases:shop-cache").on("docker:shop-cache"),
                Item.of("shop-sessions", "redis", Tone.GOOD, "databases:shop-sessions").on("docker:shop-sessions"),
                Item.of("customers-database-primary", "mongodb", Tone.GOOD, "databases:customers").on("docker:customers-1"),
                Item.of("analytics", "clickhouse", Tone.GOOD, "databases:analytics").on("docker:analytics-1"),
                Item.of("accounting", "mariadb", Tone.GOOD, "databases:accounting").on("docker:accounting-1"),
                Item.of("gitlab-postgres", "postgres", Tone.GOOD, "databases:gitlab-postgres").on("docker:gitlab-2"))));
        all.put(Place.FILES, Sight.of("", List.of(item(Place.FILES, "/var/lib/docker", "12 Go libres sur /var/lib/docker", Tone.BAD).full(0.97), item(Place.FILES, "/", "21 Go libres sur /",
                Tone.GOOD).full(0.63), item(Place.FILES, "/srv/customers", "1,8 To libres sur /srv/customers", Tone.GOOD).full(0.42), item(Place.FILES, "/mnt/backup", "640 Go libres sur /mnt/backup",
                Tone.WARN).full(0.88), item(Place.FILES, "/boot", "512 Mo libres", Tone.GOOD).full(0.3), item(Place.FILES, "/home", "80 Go libres", Tone.GOOD)
                .full(0.2))).but(new Trouble(t("{0} is {1}% full", "/var/lib/docker", 97), Tone.BAD, "hardware")));
        all.put(Place.GITHUB, Sight.of("9", List.of(item(Place.GITHUB, "shop-storefront", "en conflit", Tone.WARN), item(Place.GITHUB, "shop-api", "2 à pousser", Tone.GOOD),
                item(Place.GITHUB, "shop-mailer", "à jour", Tone.GOOD), item(Place.GITHUB, "infrastructure", "à jour", Tone.GOOD),
                item(Place.GITHUB, "customers-portal", "3 à tirer", Tone.GOOD), item(Place.GITHUB, "dotfiles", "main", Tone.GOOD))));
        List<Health.Line> lines = new ArrayList<>(shop.health().lines());
        lines.add(0, line(Severity.FIX, "network", t("the certificate of {0} has expired", "customers.shop.example.com")));
        lines.add(1, line(Severity.FIX, "disk", t("{0} is {1}% full", "/var/lib/docker", 97)));
        lines.add(2, line(Severity.FIX, "apps", t("{0} apps are down", 2)));
        lines.add(line(Severity.LOOK, "tasks", t("{0} did not run", "/opt/backup/nightly-customers.sh")));
        return new Its(all, new Machine(Hardware.Shape.TOWER, "customers-prod-eu-west-01", shop.machine().facts(), shop.machine().gauges(), "118 Mo/s", "42 Mo/s",
                shop.machine().takers()), new Health(lines, 6, 4, t("checked at {0}", "14:32"), false));
    }

    /** One that has hardly anything, read without root. */
    static Its bare() {
        Map<Place, Sight> all = new EnumMap<>(Place.class);
        all.put(Place.NETWORK, Sight.of("2", List.of(door("22", "ssh", Tone.UNKNOWN, "services:ssh"), door("111", "rpcbind", Tone.UNKNOWN, ""))));
        all.put(Place.USERS, Sight.of("1", items(Place.USERS, "nell")));
        all.put(Place.KEYS, Sight.of("1", List.of(item(Place.KEYS, "~/.ssh/authorized_keys"))));
        all.put(Place.SERVERS, Sight.absent(t("no link")));
        all.put(Place.DOCKER, Sight.absent(t("not installed")));
        all.put(Place.SERVICES, Sight.of("14", items(Place.SERVICES, "ssh", "cron", "rsyslog", "systemd-journald", "systemd-logind", "systemd-networkd", "dbus",
                "polkit", "getty@tty1", "udisks2", "atd", "snapd", "rpcbind", "systemd-udevd")));
        all.put(Place.APPS, Sight.absent(t("no app")));
        all.put(Place.TASKS, Sight.absent(t("no task yet")));
        all.put(Place.DATABASES, Sight.absent(t("none seen")));
        all.put(Place.FILES, Sight.of("", List.of(item(Place.FILES, "/", "14 Go libres sur /", Tone.GOOD).full(0.31))));
        all.put(Place.GITHUB, Sight.absent(t("no repository found")));
        return new Its(all, new Machine(Hardware.Shape.BOARD, "nas", List.of("Debian GNU/Linux 12 (bookworm)", t("up {0}", "3 h")), List.of(
                new Machine.Gauge(t("processor"), 0.02, "2 %"), new Machine.Gauge(t("memory"), 0.18, "180 Mo / 1 Go"), new Machine.Gauge(t("disk") + " /", 0.31, "31 %")),
                "2 Ko/s", "1 Ko/s", List.of(new Machine.Taker(Glyph.Kind.WRENCH, "snapd", "0 %", "41 Mo", "services:snapd"),
                new Machine.Taker(Glyph.Kind.WRENCH, "systemd-journald", "0 %", "12 Mo", "services:systemd-journald"))),
                new Health(List.of(new Health.Line(t("needs root") + "  ·  " + t("network") + ", " + t("users"), Severity.UNSEEN, null),
                        line(Severity.FINE, "services", t("every service as it should be")), line(Severity.FINE, "disk", t("the disks have room"))), 0, 0, t("checked at {0}", "09:30"), false));
    }

    private static void render(Path output, String name, Its its, Look look) throws Exception {
        if (!name.matches(System.getProperty("kubo.only", ".*"))) {
            return;
        }
        HomeMap map = new HomeMap();
        map.setNames(place -> ScreenSigns.of(place.screen()).words());
        map.open(Set.of(Place.SERVICES));
        map.show(its.sights());
        map.show(its.machine());
        map.show(its.health());
        Dock dock = dock();
        Looks looks = Looks.shared();
        map.setStyle(looks.style());
        map.showForPreview(look.pointed(), NOW);
        Wallpaper wall = new Wallpaper(looks, () -> HomePage.facts(its.machine()));
        wall.setRoom(HomePlan::free);
        map.setGlass(wall::glass);
        LookTray tray = new LookTray(looks, () -> HomePage.facts(its.machine()), () -> { });
        StackPane holder = new StackPane(wall, map, dock);
        holder.getStyleClass().add("dressed");
        StackPane.setAlignment(dock, Pos.BOTTOM_CENTER);
        wall.setPanes(() -> {
            List<Wallpaper.Pane> all = new ArrayList<>();
            boolean aside = holder.getChildren().contains(tray);
            HomePlan.of(wall.getWidth(), wall.getHeight()).panes(aside).forEach(one -> all.add(new Wallpaper.Pane(one.x(), one.y(), one.wide(), one.tall())));
            for (Region one : aside ? List.of(tray, dock.bar()) : List.of(dock.bar())) {
                Bounds at = holder.sceneToLocal(one.localToScene(one.getLayoutBounds()));
                all.add(new Wallpaper.Pane(at.getMinX(), at.getMinY(), at.getWidth(), at.getHeight()));
            }
            return all;
        });
        if (name.contains("tray")) {
            holder.getChildren().add(2, tray);
            StackPane.setAlignment(tray, Pos.CENTER_LEFT);
            StackPane.setMargin(tray, new Insets(0, 0, Dock.TALL, HomePlan.of(look.wide(), look.tall()).clock().x()));
            map.aside(true);
        }
        Scene scene = new Scene(holder, look.wide(), look.tall(), Color.web("#08080d"));
        scene.getStylesheets().add(com.kubo.KuboApp.STYLESHEET);
        looks.follow(scene);
        holder.applyCss();
        holder.layout();
        if (saying != null) {
            wall.saidForPreview(saying);
        }
        tray.fit(HomePlan.aside(look.wide(), look.tall()));
        holder.applyCss();
        holder.layout();
        wall.drawnAt(20.9);
        holder.applyCss();
        holder.layout();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    private static Dock dock() {
        Button desktop = new Button(t("desktop"));
        Button server = new Button(t("server"));
        Button packages = new Button(t("packages"));
        Dock.page(desktop, "desktop");
        Dock.page(server, "server");
        Dock.page(packages, "packages");
        Dock.shown(desktop, true);
        Dock dock = new Dock(desktop, server, packages).tool(new Button("shell"), "shell").tool(new Button(t("local shell")), "local").tool(new Button("logs"), "logs")
                .also(new Button(com.kubo.i18n.Words.context("dock", "look")), "look");
        dock.onGlass(true);
        return dock;
    }
}
