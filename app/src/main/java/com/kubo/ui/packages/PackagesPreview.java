package com.kubo.ui.packages;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.conf.LineDiff;
import com.kubo.i18n.Words;
import com.kubo.model.packages.AptCost;
import com.kubo.model.packages.AptProgress;
import com.kubo.model.packages.AptSource;
import com.kubo.model.packages.Changelog;
import com.kubo.model.packages.Forecast;
import com.kubo.model.packages.Job;
import com.kubo.model.packages.PackageBook;
import com.kubo.model.packages.PackageLook;
import com.kubo.model.packages.SourceDraft;
import com.kubo.model.packages.Update;
import com.kubo.model.packages.Vendors.Vendor;
import com.kubo.packages.PackageReading.Found;
import com.kubo.ui.Flow;
import com.kubo.ui.look.Scenery;
import com.kubo.ui.look.Worn;
import com.kubo.ui.packages.PackagePicture.Detail;
import com.kubo.ui.packages.PackagePicture.Working;
import com.kubo.ui.packages.PackageShelves.Pick;
import com.kubo.ui.packages.PackageShelves.Subject;
import com.kubo.ui.packages.PackagesSample.Server;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * Renders the packages screen against sample servers to PNG files, without a connection.
 * Run it with: gradlew previewPackages [-Plang=en] [-Ponly=regex]
 *
 * <p>The samples go through the same parsers as a real answer: see {@link PackagesSample}.
 */
public final class PackagesPreview {

    /** What a tab of the main window has, on a small screen. */
    private static final int WIDE = 1365;
    private static final int TALL = 629;

    private PackagesPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        Words.use(System.getProperty("kubo.language", "fr").equals("en") ? Words.Language.ENGLISH : Words.Language.FRENCH);
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                screens(output);
                places(output);
                working(output);
                servers(output);
                cards(output);
                computer(output);
            } catch (IOException | RuntimeException e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    private static void screens(Path output) throws IOException {
        Server shop = PackagesSample.shop();
        render(output, "packages", shop, null);
        render(output, "packages-all", shop, scope -> scope.chooseForPreview(new Pick(Subject.ALL), Detail.NONE));
        render(output, "packages-openssl", shop, scope -> update(scope, "openssl", null));
        render(output, "packages-openssl-changes", shop, scope -> update(scope, "openssl", changes()));
        render(output, "packages-linux", shop, scope -> update(scope, "linux", null));
        render(output, "packages-docker", shop, scope -> update(scope, "docker-ce", null));
        render(output, "packages-tzdata", shop, scope -> update(scope, "tzdata", null));
        render(output, "packages-server", shop, scope -> scope.chooseForPreview(new Pick(Subject.SERVER), Detail.NONE));
        render(output, "packages-service", shop, scope -> scope.chooseForPreview(new Pick(Subject.SERVICE, "postgresql@16-main.service"),
                Detail.NONE));
        render(output, "packages-aside", shop, scope -> scope.chooseForPreview(new Pick(Subject.ASIDE, "/etc/nginx/nginx.conf.dpkg-dist"),
                new Detail(null, null, "", "", null, compared())));
        render(output, "packages-spare", shop, scope -> scope.chooseForPreview(new Pick(Subject.SPARE), Detail.NONE));
        render(output, "packages-settings", shop, scope -> scope.chooseForPreview(new Pick(Subject.SETTINGS), Detail.NONE));
        render(output, "packages-downloads", shop, scope -> scope.chooseForPreview(new Pick(Subject.DOWNLOADS), Detail.NONE));
        for (String name : List.of("nginx", "postgresql-16", "libssl3t64", "shop-agent", "docker-ce")) {
            render(output, "packages-pack-" + name, shop, scope -> pack(scope, shop, name));
        }
        render(output, "packages-pack-nodejs", shop, scope -> pack(scope, shop, "nodejs"));
        render(output, "packages-pack-reading", shop, scope -> scope.chooseForPreview(new Pick(Subject.PACK, "nginx"), new Detail(null, null,
                Words.t("reading"), "", null, null)));
        render(output, "packages-find", shop, scope -> {
            scope.findForPreview("ngi", List.of(new Found("libnginx-mod-http-lua", "Lua module for Nginx", ""), new Found("nginx-extras",
                    "nginx web/proxy server (extended version)", ""), new Found("nginx-full", "nginx web/proxy server (standard version with "
                    + "3rd parties)", ""), new Found("nginx-doc", "small, powerful, scalable web/proxy server - documentation", "")));
            pack(scope, shop, "nginx");
        });
        render(output, "packages-find-command", shop, scope -> scope.findForPreview("dig", List.of(new Found("bind9-dnsutils",
                "Clients provided with BIND 9", "dig"), new Found("digitemp", "read temperature sensors in a 1-Wire net", ""))));
        render(output, "packages-find-file", shop, scope -> scope.findForPreview("/etc/nginx/nginx.conf", List.of(new Found("nginx-common", "",
                "/etc/nginx/nginx.conf"))));
        render(output, "packages-find-none", shop, scope -> scope.findForPreview("zzqq", List.of()));
        render(output, "packages-find-asking", shop, scope -> scope.findForPreview("caddy", null));
        render(output, "packages-found", shop, scope -> {
            scope.findForPreview("caddy", List.of(new Found("caddy", "Fast and extensible multi-platform HTTP/1-2-3 web server", "")));
            scope.chooseForPreview(new Pick(Subject.FOUND, "caddy"), new Detail(shop.looks().get("caddy"), null, "", "", new Forecast(List.of(
                    "caddy", "libnss3-tools"), List.of(), List.of(), List.of(), new AptCost(9_600_000, 9_600_000, 34_100_000), ""), null));
        });
        render(output, "packages-vendor", shop, scope -> {
            scope.findForPreview("mongo", List.of(new Found("mongo-tools", "collection of tools for administering MongoDB servers", "")));
            scope.chooseForPreview(new Pick(Subject.VENDOR, "mongodb"), Detail.NONE);
        });
        render(output, "packages-wide", shop, 1700, 900, scope -> pack(scope, shop, "nginx"));
        render(output, "packages-narrow", shop, 1040, 560, scope -> update(scope, "openssl", null));
        render(output, "packages-shell", shop, scope -> scope.consoleForPreview(true, null));
        Instant now = Instant.now();
        render(output, "packages-commands", shop, scope -> scope.consoleForPreview(false, List.of(
                sent(now, "# read every package with what waits and what apt did", false, 2482),
                sent(now, "# look at what the services have in memory", true, 355),
                sent(now, "apt-mark hold nodejs", true, 140))));
    }

    private static void update(PackagesScope scope, String name, Changelog changes) {
        scope.chooseForPreview(new Pick(Subject.UPDATE, name), new Detail(null, changes, "", "", null, null));
    }

    private static void pack(PackagesScope scope, Server server, String name) {
        PackageLook look = server.looks().get(name);
        scope.chooseForPreview(new Pick(Subject.PACK, name), new Detail(look, null, "", "", null, null));
    }

    private static CommandService.Logged sent(Instant now, String command, boolean root, long millis) {
        return new CommandService.Logged(new CommandEntry(now, command, root, 0, "", "", Duration.ofMillis(millis)),
                CommandService.Origin.PACKAGES, false);
    }

    /** The history and the sources take the place of what is picked. */
    /** The programs of the computer itself, where Windows and macOS have no packages of a system. */
    private static void computer(Path output) throws IOException {
        StringBuilder said = new StringBuilder("Name                           ID                             Version        Available  Source\n" + "-".repeat(90) + "\n");
        for (String[] one : new String[][]{{"7-Zip", "7zip.7zip", "24.09", "25.01"}, {"Blender", "BlenderFoundation.Blender", "4.5.3", "5.0.0"},
                {"Git", "Git.Git", "2.51.0", "2.52.0"}, {"Mozilla Firefox (x64 fr)", "Mozilla.Firefox.fr", "144.0.2", "145.0.1"}, {"Node.js", "OpenJS.NodeJS.LTS", "22.20.0", "24.11.1"},
                {"Bitwarden", "Bitwarden.Bitwarden", "2025.10.0", ""}, {"Docker Desktop", "Docker.DockerDesktop", "4.50.0", ""}, {"Inkscape", "Inkscape.Inkscape", "1.4.2", ""},
                {"KeePassXC", "KeePassXCTeam.KeePassXC", "2.7.10", ""}, {"Notepad++ (64-bit x64)", "Notepad++.Notepad++", "8.8.7", ""}, {"OBS Studio", "OBSProject.OBSStudio", "32.0.2", ""},
                {"PowerToys (Preview) x64", "Microsoft.PowerToys", "0.95.1", ""}, {"PuTTY release 0.83", "PuTTY.PuTTY", "0.83.0.0", ""}, {"Thunderbird", "Mozilla.Thunderbird", "145.0", ""},
                {"VLC media player", "VideoLAN.VLC", "3.0.21", ""}, {"WireGuard", "WireGuard.WireGuard", "0.5.3", ""}}) {
            said.append(String.format("%-31s%-31s%-15s%-11s%s%n", one[0], one[1], one[2], one[3], "winget"));
        }
        said.append(String.format("%-31s%-31s%-15s%n", "Shop Label Printer 3", "ARP\\Machine\\X86\\ShopLabel", "3.1"));
        computer(output, "packages-computer", said.toString(), "", false);
        computer(output, "packages-computer-picked", said.toString(), "Git", false);
        computer(output, "packages-computer-reading", "", "", false);
        computer(output, "packages-computer-narrow", said.toString(), "", true);
    }

    private static void computer(Path output, String name, String said, String picked, boolean narrow) throws IOException {
        if (!name.matches(System.getProperty("kubo.only", ".*"))) {
            return;
        }
        HomePrograms page = new HomePrograms(com.kubo.packages.HomeKeeper.WINGET, null, null, null, null, null, () -> { }, card -> { });
        page.showForPreview(said.isEmpty() ? null : com.kubo.packages.HomeKeeper.WINGET.read(said), picked);
        Worn.style(page, "-fx-padding: 24;");
        Scene scene = new Scene(Scenery.behind(page), narrow ? 900 : WIDE, TALL, Color.web("#050508"));
        page.getScene().getRoot().applyCss();
        page.getScene().getRoot().layout();
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png", output.resolve(name + ".png").toFile());
    }

    private static void places(Path output) throws IOException {
        Server shop = PackagesSample.shop();
        render(output, "packages-history", shop, PackagesScope::historyForPreview);
        render(output, "packages-sources", shop, scope -> scope.sourcesForPreview(shop.trust(), null));
        for (String host : List.of("download.docker.com", "ppa.launchpadcontent.net", "apt.grafana.com", "apt.postgresql.org")) {
            AptSource source = shop.report().sources().stream().filter(one -> one.host().equals(host)).findFirst().orElseThrow();
            render(output, "packages-sources-" + host.replaceAll("^(apt|download)\\.|\\..*$", ""), shop, scope -> scope.sourcesForPreview(shop
                    .trust(), source));
        }
    }

    private static void working(Path output) throws IOException {
        Server shop = PackagesSample.shop();
        PackageBook book = shop.book();
        List<Update> updates = book.updates().stream().filter(update -> !update.kernel()).toList();
        List<String> packs = updates.stream().flatMap(update -> update.names().stream()).toList();
        Job job = new Job(Job.Kind.ONE, packs);
        String name = Words.t("update") + "  ·  " + PackageWords.packages(packs.size());
        List<String> read = List.of("Reading package lists...", "Building dependency tree...", "Reading state information...");
        List<String> fetching = List.of("Need to get 94.6 MB of archives.",
                "Get:1 http://archive.ubuntu.com/ubuntu noble-updates/main amd64 libssl3t64 amd64 3.0.13-0ubuntu3.7 [1,940 kB]",
                "Get:2 https://download.docker.com/linux/ubuntu noble/stable amd64 containerd.io amd64 2.2.1-1~ubuntu.24.04~noble [23.4 MB]");
        List<String> opening = List.of("Fetched 94.6 MB in 11s (8,402 kB/s)", "Preparing to unpack .../libssl3t64_3.0.13-0ubuntu3.7_amd64.deb ...",
                "Unpacking libssl3t64:amd64 (3.0.13-0ubuntu3.7) over (3.0.13-0ubuntu3.6) ...", "Setting up libssl3t64:amd64 (3.0.13-0ubuntu3.7) ...",
                "Unpacking nginx (1.24.0-2ubuntu7.6) over (1.24.0-2ubuntu7.5) ...");
        render(output, "packages-work-asking", shop, scope -> at(scope, new Working(job, name, packs, updates, List.of(), progress(List.of()),
                false, null), List.of()));
        render(output, "packages-work-reading", shop, scope -> at(scope, new Working(new Job(Job.Kind.READ), Words.t("ask the sources"), List.of(),
                List.of(), List.of(), progress(List.of("Hit:1 http://archive.ubuntu.com/ubuntu noble InRelease",
                "Get:2 http://security.ubuntu.com/ubuntu noble-security InRelease [126 kB]",
                "Err:3 https://apt.grafana.com stable InRelease", "Hit:4 https://download.docker.com/linux/ubuntu noble InRelease")), false,
                null), List.of("Hit:1 http://archive.ubuntu.com/ubuntu noble InRelease", "Err:3 https://apt.grafana.com stable InRelease")));
        render(output, "packages-work-waiting", shop, scope -> at(scope, new Working(job, name, packs, updates, List.of(), progress(List.of(
                "Waiting for cache lock: Could not get lock /var/lib/dpkg/lock-frontend. It is held by process 4411 (unattended-upgr)")), false,
                null), List.of("Waiting for cache lock: Could not get lock /var/lib/dpkg/lock-frontend. It is held by process 4411 (unattended-upgr)")));
        render(output, "packages-work-fetching", shop, scope -> at(scope, new Working(job, name, packs, updates, List.of(), progress(read,
                fetching, List.of("dlstatus:4:41.6:Retrieving file 5 of 13 (8,402 kB/s 6s remaining)")), false, null), both(read, fetching)));
        render(output, "packages-work-installing", shop, scope -> at(scope, new Working(job, name, packs, updates, List.of("fail2ban.service",
                "shop-worker.service"), progress(read, fetching, opening, List.of("pmstatus:libssl3t64:12:Unpacking libssl3t64 (amd64)",
                "pmstatus:libssl3t64:20:Installed libssl3t64 (amd64)", "pmstatus:openssl:26:Installed openssl (amd64)",
                "pmstatus:curl:31:Installed curl (amd64)", "pmstatus:nginx-common:40:Unpacking nginx-common (amd64)",
                "pmstatus:nginx:45.5:Unpacking nginx (amd64)")), false, null), both(read, fetching, opening)));
        render(output, "packages-work-away", shop, scope -> at(scope, new Working(job, name, packs, updates, List.of(), progress(read,
                List.of("pmstatus:nginx:45.5:Unpacking nginx (amd64)")), true, null), both(read, opening)));
        render(output, "packages-work-services", shop, scope -> at(scope, new Working(job, name, packs, updates, List.of("fail2ban.service",
                "shop-worker.service", "postgresql@16-main.service"), progress(installed(packs), List.of("@again fail2ban.service",
                "@up fail2ban.service", "@again shop-worker.service")), false, null), both(read, fetching, opening)));
        render(output, "packages-work-done", shop, scope -> at(scope, new Working(job, name, packs, updates, List.of("fail2ban.service",
                "shop-worker.service"), finished(true, installed(packs), List.of("@again fail2ban.service", "@up fail2ban.service",
                "@again shop-worker.service", "@up shop-worker.service")), false, ""), both(read, fetching, opening)));
        List<String> wrong = List.of("Setting up nginx (1.24.0-2ubuntu7.6) ...", "nginx: [emerg] bind() to 0.0.0.0:80 failed (98: Address already "
                + "in use)", "invoke-rc.d: initscript nginx, action \"start\" failed.", "dpkg: error processing package nginx (--configure):",
                " installed nginx package post-installation script subprocess returned error exit status 1",
                "Errors were encountered while processing:", " nginx", "E: Sub-process /usr/bin/dpkg returned an error code (1)");
        render(output, "packages-work-failed", shop, scope -> at(scope, new Working(job, name, packs, updates, List.of(), finished(false, installed(
                packs.subList(0, 3)), wrong), false, "Sub-process /usr/bin/dpkg returned an error code (1)"), both(opening, wrong)));
        render(output, "packages-work-again", shop, scope -> at(scope, new Working(null, Words.t("restart") + "  ·  fail2ban, shop-worker", List.of(),
                List.of(), List.of("fail2ban.service", "shop-worker.service"), progress(List.of("@again fail2ban.service", "@up fail2ban.service",
                "@again shop-worker.service")), false, null), List.of()));
        render(output, "packages-work-install", shop, scope -> at(scope, new Working(new Job(Job.Kind.INSTALL, List.of("caddy")), Words.t("install")
                + "  ·  caddy", List.of("caddy", "libnss3-tools"), List.of(), List.of(),
                progress(read, List.of("dlstatus:1:50:Retrieving file 1 of 2 "
                + "(2,100 kB/s 2s remaining)")), false, null), both(read)));
    }

    private static void at(PackagesScope scope, Working working, List<String> lines) {
        scope.workForPreview(working, lines);
    }

    private static List<String> installed(List<String> packs) {
        return packs.stream().map(pack -> "pmstatus:" + pack + ":90:Installed " + pack + " (amd64)").toList();
    }

    @SafeVarargs
    private static List<String> both(List<String>... parts) {
        return java.util.Arrays.stream(parts).flatMap(List::stream).toList();
    }

    @SafeVarargs
    private static AptProgress progress(List<String>... parts) {
        AptProgress progress = new AptProgress();
        both(parts).forEach(progress::accept);
        return progress;
    }

    @SafeVarargs
    private static AptProgress finished(boolean well, List<String>... parts) {
        AptProgress progress = progress(parts);
        progress.finish(well);
        return progress;
    }

    private static void servers(Path output) throws IOException {
        Server shop = PackagesSample.shop();
        render(output, "packages-quiet", PackagesSample.quiet(), null);
        render(output, "packages-quiet-nginx", PackagesSample.quiet(), scope -> pack(scope, PackagesSample.quiet(), "nginx"));
        render(output, "packages-half", PackagesSample.half(), null);
        render(output, "packages-full", PackagesSample.full(), null);
        render(output, "packages-large", PackagesSample.large(), null);
        render(output, "packages-large-openssl", PackagesSample.large(), scope -> pack(scope, shop, "libssl3t64"));
        render(output, "packages-other", PackagesSample.other(), null);
        render(output, "packages-unseen", shop.unseen(), scope -> scope.chooseForPreview(new Pick(Subject.UPDATE, "openssl"), Detail.NONE));
        closed(output, "packages-closed", shop.unseen(), null);
        closed(output, "packages-closed-nginx", shop.unseen(), scope -> pack(scope, shop, "nginx"));
        closed(output, "packages-first", null, scope -> scope.journalForPreview().showForPreview(Words.t("reading"), "deploy@shop-1",
                List.of(new CommandEntry(Instant.now(), "# read every package with what waits and what apt did", false, 0, "", "",
                        Duration.ofMillis(2482)))));
        closed(output, "packages-not-read", null, scope -> scope.failed(Words.t("the server did not answer")));
        render(output, "packages-old", shop, scope -> scope.failed(Words.t("the server did not answer")));
    }

    private static void cards(Path output) throws IOException {
        Server shop = PackagesSample.shop();
        PackageBook book = shop.book();
        List<String> all = book.updates().stream().flatMap(update -> update.names().stream()).toList();
        change(output, "packages-ask-upgrade", shop, new Job(Job.Kind.UPGRADE), new Forecast(List.of("linux-image-6.8.0-90-generic",
                "linux-modules-6.8.0-90-generic", "linux-headers-6.8.0-90-generic"), List.of(), all, List.of(), new AptCost(131_000_000, 131_000_000,
                223_000_000), ""), null, null);
        change(output, "packages-ask-openssl", shop, new Job(Job.Kind.ONE, List.of("libssl3t64", "openssl")), new Forecast(List.of(), List.of(),
                List.of("libssl3t64", "openssl"), List.of(), new AptCost(2_940_000, 2_940_000, 4_096), ""), null, null);
        change(output, "packages-ask-install", shop, new Job(Job.Kind.INSTALL, List.of("caddy")), new Forecast(List.of("caddy", "libnss3-tools"),
                List.of(), List.of(), List.of(), new AptCost(9_600_000, 9_600_000, 34_100_000), ""), null, null);
        change(output, "packages-ask-remove", shop, new Job(Job.Kind.REMOVE, List.of("nginx")), new Forecast(List.of(), List.of("nginx",
                "python3-certbot-nginx"), List.of(), List.of(), new AptCost(0, 0, -1_700_000), ""), shop.looks().get("nginx"), null);
        change(output, "packages-ask-remove-all", shop, new Job(Job.Kind.REMOVE, List.of("postgresql-16")), new Forecast(List.of(), List.of(
                "postgresql", "postgresql-16"), List.of(), List.of(), new AptCost(0, 0, -45_400_000), ""), shop.looks().get("postgresql-16"),
                ChangeCard::settingsForPreview);
        change(output, "packages-ask-remove-ssh", shop, new Job(Job.Kind.REMOVE, List.of("openssh-server")), new Forecast(List.of(), List.of(
                "openssh-server"), List.of(), List.of(), new AptCost(0, 0, -1_800_000), ""), null, null);
        change(output, "packages-ask-spare", shop, new Job(Job.Kind.SPARE), new Forecast(List.of(), book.report().plan().spare(), List.of(),
                List.of(), new AptCost(0, 0, -305_000_000), ""), null, null);
        change(output, "packages-ask-back", shop, new Job(Job.Kind.BACK, List.of("jq=1.7.1-3build1")), new Forecast(List.of(), List.of(), List.of(),
                List.of("jq"), new AptCost(65_000, 65_000, 0), ""), null, null);
        change(output, "packages-ask-refused", shop, new Job(Job.Kind.INSTALL, List.of("mongodb-org")), new Forecast(List.of(), List.of(), List.of(),
                List.of(), new AptCost(0, 0, 0), "Unable to locate package mongodb-org"), null, null);
        change(output, "packages-ask-repair", PackagesSample.half(), new Job(Job.Kind.REPAIR), new Forecast(List.of(), List.of(), List.of(),
                List.of(), new AptCost(0, 0, 0), ""), null, null);
        change(output, "packages-ask-reading", shop, new Job(Job.Kind.INSTALL, List.of("caddy")), null, null, null);

        render(output, "packages-add-source", shop, scope -> source(scope, shop, null, null));
        render(output, "packages-add-source-known", shop, scope -> source(scope, shop, null, card -> card.pickForPreview("redis")));
        render(output, "packages-add-source-pasted", shop, scope -> source(scope, shop, null, card -> card.pasteForPreview("""
                sudo install -m 0755 -d /etc/apt/keyrings
                curl -fsSL https://pkgs.tailscale.com/stable/ubuntu/noble.noarmor.gpg | sudo tee /usr/share/keyrings/tailscale-archive-keyring.gpg >/dev/null
                echo "deb [signed-by=/usr/share/keyrings/tailscale-archive-keyring.gpg] https://pkgs.tailscale.com/stable/ubuntu noble main" | sudo tee /etc/apt/sources.list.d/tailscale.list
                """)));
        render(output, "packages-add-source-refused", shop, scope -> source(scope, shop, null, card -> {
            card.pickForPreview("redis");
            card.refusedForPreview("packages.redis.io answers, and its certificate cannot be checked: ca-certificates is not there",
                    "ca-certificates");
        }));
        AptSource docker = shop.report().sources().stream().filter(one -> one.host().equals("download.docker.com")).findFirst().orElseThrow();
        render(output, "packages-ask-turn-off", shop, scope -> {
            scope.sourcesForPreview(shop.trust(), docker);
            press(scope, Words.t("turn off"));
        });
        render(output, "packages-ask-delete-source", shop, scope -> {
            scope.sourcesForPreview(shop.trust(), docker);
            press(scope, Words.t("delete"));
        });
        render(output, "packages-ask-restart", PackagesSample.late(), scope -> {
            scope.chooseForPreview(new Pick(Subject.SERVICE, "ssh.service"), Detail.NONE);
            press(scope, Words.t("restart {0}", "ssh"));
        });
        render(output, "packages-ask-reboot", shop, scope -> {
            scope.chooseForPreview(new Pick(Subject.SERVER), Detail.NONE);
            press(scope, Words.t("restart the server"));
        });
        AptSource grafana = shop.report().sources().stream().filter(one -> one.host().equals("apt.grafana.com")).findFirst().orElseThrow();
        Server stolen = PackagesSample.stolen();
        render(output, "packages-stolen", stolen, scope -> scope.chooseForPreview(PackageShelves.pick(stolen.report().sources().stream()
                .filter(one -> one.host().equals("packages.redis.io")).findFirst().orElseThrow()), Detail.NONE));
        render(output, "packages-key", shop, scope -> {
            scope.sourcesForPreview(shop.trust(), grafana);
            scope.cardForPreview(new KeyCard(grafana, "/etc/apt/keyrings/grafana.gpg", "", "https://apt.grafana.com/gpg.key", (url, done) -> { },
                    () -> { }));
        });
        render(output, "packages-all-changes", shop, scope -> {
            update(scope, "openssl", changes());
            scope.changesForPreview();
        });
    }

    /** Clicks on the word that says this, as somebody would. */
    private static void press(PackagesScope scope, String words) {
        settle(scope);
        scope.lookupAll(".button").stream().filter(node -> node instanceof Button button && words.equals(button.getText())).findFirst()
                .ifPresentOrElse(node -> ((Button) node).fire(), () -> System.out.println("No button says " + words));
    }

    private static void source(PackagesScope scope, Server server, SourceDraft draft, Consumer<SourceCard> then) {
        scope.sourcesForPreview(server.trust(), null);
        SourceCard card = new SourceCard(server.report().machine(), server.report().sources(), draft, null, new SourceCard.Hands() {
            @Override
            public void add(SourceDraft asked, Vendor vendor, SourceCard.Answer answer) {
            }

            @Override
            public void first(String pack, SourceDraft asked, Vendor vendor) {
            }
        }, () -> { });
        if (then != null) {
            then.accept(card);
        }
        scope.cardForPreview(card);
    }

    /** @param forecast null for a card that waits for the answer of apt */
    private static void change(Path output, String name, Server server, Job job, Forecast forecast, PackageLook look,
                               Consumer<ChangeCard> then) throws IOException {
        render(output, name, server, scope -> {
            ChangeCard card = new ChangeCard(server.book(), job, look, new ChangeCard.Hands() {
                @Override
                public void forecast(Job asked, Consumer<Forecast> answer, Consumer<String> trouble) {
                    if (forecast != null) {
                        answer.accept(forecast);
                    }
                }

                @Override
                public void look(List<String> names, Consumer<PackageLook> answer) {
                    answer.accept(server.looks().get(names.get(0)));
                }

                @Override
                public void go(Job asked, Forecast its, List<String> stays, List<String> again, boolean whole, Consumer<String> trouble) {
                }
            }, () -> { });
            if (then != null) {
                then.accept(card);
            }
            scope.cardForPreview(card);
        });
    }

    private static Changelog changes() {
        return Changelog.read("""
                openssl (3.0.13-0ubuntu3.7) noble-security; urgency=medium

                  * SECURITY UPDATE: Out-of-bounds read in the RFC 3211 KEK unwrap
                    - debian/patches/CVE-2026-10230.patch: fix incorrect check of
                      unwrapped key size in crypto/cms/cms_pwri.c.
                    - CVE-2026-10230
                  * SECURITY UPDATE: Timing side channel in SM2 signatures
                    - debian/patches/CVE-2026-10231-1.patch: use constant time
                      modular inversion in crypto/ec/ecp_sm2p256.c.
                    - CVE-2026-10231

                 -- Alex Martin <alex@example.org>  Tue, 22 Dec 2026 10:11:12 -0500

                openssl (3.0.13-0ubuntu3.6) noble-security; urgency=medium

                  * SECURITY UPDATE: something older
                """, "3.0.13-0ubuntu3.6");
    }

    private static List<LineDiff.Line> compared() {
        String used = """
                user www-data;
                worker_processes auto;
                worker_rlimit_nofile 65535;
                pid /run/nginx.pid;
                include /etc/nginx/modules-enabled/*.conf;

                events {
                    worker_connections 4096;
                }

                http {
                    sendfile on;
                    tcp_nopush on;
                    types_hash_max_size 2048;
                    client_max_body_size 40m;
                    ssl_protocols TLSv1.2 TLSv1.3;
                }
                """;
        return LineDiff.of(used, used.replace("worker_rlimit_nofile 65535;\n", "").replace("4096", "768").replace("    client_max_body_size "
                + "40m;\n", "    server_tokens build;\n").replace("TLSv1.2 TLSv1.3;", "TLSv1.2 TLSv1.3; # Dropping SSLv3 (POODLE), TLS 1.0, 1.1"));
    }

    private static void render(Path output, String name, Server server, Consumer<PackagesScope> then) throws IOException {
        render(output, name, server, WIDE, TALL, then);
    }

    private static void render(Path output, String name, Server server, int width, int height, Consumer<PackagesScope> then)
            throws IOException {
        draw(output, name, server, width, height, true, then);
    }

    /** One for an account that may change nothing. */
    private static void closed(Path output, String name, Server server, Consumer<PackagesScope> then) throws IOException {
        draw(output, name, server, WIDE, TALL, false, then);
    }

    /** @param server null for one that was not read yet */
    private static void draw(Path output, String name, Server server, int width, int height, boolean root, Consumer<PackagesScope> then)
            throws IOException {
        if (!name.matches(System.getProperty("kubo.only", ".*"))) {
            return;
        }
        PackagesScope scope = new PackagesScope(null, null, null, null);
        Scene scene = new Scene(Scenery.behind(scope), width, height, Color.web("#050508"));
        if (server != null) {
            if (root) {
                scope.allowForPreview();
            }
            scope.apply(server.book());
            if (server.report().apt()) {
                scope.trusted(server.trust(), "");
            }
        }
        if (then != null) {
            then.accept(scope);
        }
        settle(scope);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png", file.toFile());
        System.out.println("Wrote " + file.toAbsolutePath());
        scope.shutdown();
    }

    /** What is put off to the next turn happens here, as it does in a window. */
    private static void settle(Parent root) {
        for (int i = 0; i < 4; i++) {
            root.getScene().getRoot().applyCss();
            root.getScene().getRoot().layout();
            freeze(root);
            Object turn = new Object();
            Platform.runLater(() -> Platform.exitNestedEventLoop(turn, null));
            Platform.enterNestedEventLoop(turn);
        }
        root.getScene().getRoot().applyCss();
        root.getScene().getRoot().layout();
    }

    private static void freeze(Parent parent) {
        for (Node node : parent.getChildrenUnmodifiable()) {
            if (node instanceof Flow flow) {
                flow.freeze(2.4);
            } else if (node instanceof ScrollPane scroll && scroll.getContent() instanceof Parent inside) {
                freeze(inside);
            } else if (node instanceof Parent inside) {
                freeze(inside);
            }
        }
    }
}
