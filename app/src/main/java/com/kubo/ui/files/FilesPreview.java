package com.kubo.ui.files;

import com.kubo.command.CommandEntry;
import com.kubo.model.files.Account;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.FileText;
import com.kubo.model.files.RemoteEntry;
import com.kubo.model.files.RemoteEntry.Type;
import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;

/**
 * Renders the file manager with a sample tree to PNG files, without a server.
 * Run it with: gradlew previewFiles
 */
public final class FilesPreview {

    private static final Instant MODIFIED = Instant.parse("2026-09-12T18:24:00Z");

    private FilesPreview() {
    }

    /** The page of a file on its way, this long after the click. */
    private static void renderLoading(Path output, String name, double seconds) throws java.io.IOException {
        GhostPage page = new GhostPage();
        page.setPrefSize(1365, 620);
        Scene scene = new Scene(Scenery.behind(new javafx.scene.layout.StackPane(page)), 1365, 620);
        scene.setFill(javafx.scene.paint.Color.web("#06060b"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        page.showForPreview(com.kubo.i18n.Words.t("reading"), "/etc/nginx/nginx.conf", seconds);
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png", output.resolve(name + ".png").toFile());
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);

        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                renderHome(output);
                renderDenied(output);
                renderUnread(output, "files-unread", false);
                renderUnread(output, "files-unread-opened", true);
                renderUnlocated(output);
                renderTree(output, "files-tree", false);
                renderTree(output, "files-loading", true);
                renderOpening(output);
                renderLargeFolder(output, "files-large", false);
                renderLargeFolder(output, "files-fit", true);
                renderEntryMenu(output);
                renderSpaceMenu(output);
                renderPermissions(output);
                renderDelete(output);
                renderRefresh(output);
                renderPicker(output);
                renderImport(output);
                renderDownload(output);
                renderDownloadCard(output);
                renderExpandedShell(output);
                renderArchive(output, "files-archive", 1365, 735, Step.TREE);
                renderArchive(output, "files-archive-menu", 1365, 735, Step.ARCHIVE_MENU);
                renderArchive(output, "files-archive-member", 1365, 735, Step.MEMBER_MENU);
                renderArchive(output, "files-archive-space", 1100, 640, Step.SPACE_MENU);
                renderArchive(output, "files-unpack", 1365, 735, Step.UNPACK);
                renderArchive(output, "files-unpack-small", 1100, 640, Step.UNPACK_MEMBER);
                renderArchive(output, "files-find", 1365, 735, Step.FIND);
                renderArchive(output, "files-pack", 1365, 735, Step.PACK);
                renderArchive(output, "files-pack-small", 1100, 640, Step.PACK);
                renderArchive(output, "files-properties", 1365, 735, Step.PROPERTIES);
                renderArchive(output, "files-properties-small", 1100, 640, Step.PROPERTIES);
                renderArchive(output, "files-properties-member", 1365, 735, Step.MEMBER_PROPERTIES);
                renderServerCard(output, "files-server", 1365, 735, false);
                renderServerCard(output, "files-server-small", 1100, 640, false);
                renderServerCard(output, "files-server-menu", 1365, 735, true);
                FilesPlacesPreview.render(output);
                com.kubo.ui.logs.LogsPreview.render(output);
                renderLoading(output, "editor-loading", 1.4);
                renderEditor(output, "editor", false);
                renderEditor(output, "editor-readonly", true);
                renderScript(output, "editor-script", 1365, 735, 0, 21, -1);
                renderScript(output, "editor-script-small", 1100, 640, 0, 14, -1);
                renderScript(output, "editor-script-complete", 1365, 735, 0, 14, 1);
                renderScript(output, "editor-script-path", 1365, 735, 0, 14, 2);
                renderScript(output, "editor-script-checks", 1365, 735, 0, 21, 3);
                renderScript(output, "editor-script-cron", 1365, 735, 1, 7, -1);
                renderScript(output, "editor-script-blocks", 1365, 735, 2, 7, -1);
                renderScript(output, "editor-script-run", 1365, 735, 3, 7, -1);
                renderDeploy(output, "editor-script-deploy", 1365, 735, 0, 0);
                renderDeploy(output, "editor-script-deploy-checks", 1365, 735, 0, 1);
                renderDeploy(output, "editor-script-deploy-run", 1365, 735, 3, -1);
                renderDeploy(output, "editor-script-deploy-run-small", 1100, 640, 3, 1);
                renderDeploy(output, "editor-script-deploy-blocks", 1365, 735, 2, 0);
                renderView(output, "editor-view-json", "/srv/shop/package.json", PACKAGE_JSON);
                renderView(output, "editor-view-yaml", "/srv/k8s/shop-api.yaml", MANIFEST);
                renderView(output, "editor-view-invalid", "/home/alex/docker/compose.yml", composeFile());
                renderView(output, "editor-view-csv", "/srv/shop/exports/orders.csv", ORDERS_CSV);
                renderView(output, "editor-view-env", "/srv/shop/.env", SHOP_ENV);
                renderView(output, "editor-view-sql", "/srv/shop/backups/shop-2026-12.sql", SHOP_SQL);
                renderView(output, "editor-view-pem", "/etc/letsencrypt/live/shop.example.com/fullchain.pem",
                        FULLCHAIN);
                renderView(output, "editor-view-keys", "/home/alex/.ssh/authorized_keys", AUTHORIZED_KEYS);
            } catch (IOException e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    /**
     * Opens the way from the server root to /home/alex, as the real window does on start.
     */
    private static void openHome(BranchCanvas canvas) {
        canvas.setHome("/home/alex");
        canvas.simulate(0, 0.3);
        canvas.setListing(listing("/", root()));
        canvas.simulate(0.3, 0.7);
        canvas.setListing(listing("/home", homes()));
        canvas.simulate(0.7, 1.1);
        canvas.setListing(listing("/home/alex", home()));
        canvas.simulate(1.1, 2.4);
    }

    private static void renderHome(Path output) throws IOException {
        FilesView view = new FilesView(null);
        write(view, output, "files-home", () -> {
            view.choose(true);
            openHome(view.canvas());
            view.canvas().simulate(2.4, 3.4);
            CommandPrompt prompt = view.prompt();
            prompt.appendSystem(new CommandEntry(Instant.now(), "printf '%s' \"$HOME\"", false, 0, "/home/alex", "",
                    Duration.ofMillis(31)));
            prompt.appendSystem(new CommandEntry(Instant.now(), com.kubo.files.ListingParser.command("/"), false, 0,
                    "", "", Duration.ofMillis(88)));
            prompt.appendSystem(new CommandEntry(Instant.now(), com.kubo.files.ListingParser.command("/home"), false,
                    0, "", "", Duration.ofMillis(47)));
            prompt.appendSystem(new CommandEntry(Instant.now(), com.kubo.files.ListingParser.command("/home/alex"),
                    false, 0, "", "", Duration.ofMillis(52)));
        });
    }

    private static void renderDenied(Path output) throws IOException {
        FilesView view = new FilesView(null);
        write(view, output, "files-denied", () -> {
            BranchCanvas canvas = view.canvas();
            view.choose(true);
            openHome(canvas);
            canvas.open(2, "/home/deploy");
            canvas.simulate(2.4, 2.8);
            canvas.setListing(com.kubo.model.files.DirectoryListing.failed("/home/deploy", "Permission denied"));
            canvas.simulate(2.8, 4.0);
        });
    }

    /**
     * The line was cut: what was read of a folder stays, a folder never read says why.
     *
     * @param opened false for a folder read again, true for one just opened
     */
    private static void renderUnread(Path output, String name, boolean opened) throws IOException {
        FilesView view = new FilesView(null);
        String why = com.kubo.i18n.Words.t("the line to the server is cut, it is being opened again");
        write(view, output, name, 1365, 735, () -> {
            BranchCanvas canvas = view.canvas();
            view.choose(true);
            openHome(canvas);
            canvas.open(3, "/home/alex/projects");
            canvas.simulate(2.4, 2.8);
            if (opened) {
                canvas.setListing(com.kubo.model.files.DirectoryListing.unread("/home/alex/projects", why));
            } else {
                canvas.setListing(listing("/home/alex/projects", projects()));
                canvas.simulate(2.8, 4.0);
                canvas.refresh("/home/alex/projects", null);
                canvas.setListing(com.kubo.model.files.DirectoryListing.unread("/home/alex/projects", why));
            }
            canvas.simulate(4.0, 5.2);
        });
    }

    private static void renderUnlocated(Path output) throws IOException {
        FilesView view = new FilesView(null);
        write(view, output, "files-unlocated", 1365, 735, () ->
                view.unlocated(com.kubo.i18n.Words.t("the line to the server is cut, it is being opened again")));
    }

    private static void renderTree(Path output, String name, boolean endLoading) throws IOException {
        FilesView view = new FilesView(null);
        write(view, output, name, () -> {
            BranchCanvas canvas = view.canvas();
            view.choose(true);
            openHome(canvas);

            canvas.open(3, "/home/alex/projects");
            canvas.simulate(2.4, 2.8);
            canvas.setListing(listing("/home/alex/projects", projects()));
            canvas.simulate(2.8, 4.0);

            canvas.open(4, "/home/alex/projects/kubo");
            canvas.simulate(4.0, 4.4);
            canvas.setListing(listing("/home/alex/projects/kubo", kubo()));
            canvas.simulate(4.4, 5.6);

            if (endLoading) {
                canvas.open(5, "/home/alex/projects/kubo/app");
                canvas.simulate(5.6, 6.7);
            } else {
                canvas.selectPath(5, "/home/alex/projects/kubo/README.md");
                canvas.simulate(5.6, 6.7);
            }

            CommandPrompt prompt = view.prompt();
            prompt.appendResult("docker compose ps", new CommandEntry(Instant.now(), "docker compose ps", false, 0,
                    "NAME        IMAGE             STATUS          PORTS\nkubo-api    kubo/api:1.4      Up 3 days       0.0.0.0:8080->8080/tcp\n"
                            + "kubo-db     postgres:16       Up 3 days       5432/tcp", "", Duration.ofMillis(142)));
            prompt.appendResult("cat secrets.env", new CommandEntry(Instant.now(), "cat secrets.env", false, 1, "",
                    "cat: secrets.env: Permission denied", Duration.ofMillis(38)));
        });
    }

    /**
     * A folder opening, frame by frame: read, then its listing coming in, so the animation is judged as a strip.
     */
    private static void renderOpening(Path output) throws IOException {
        Path frames = output.resolve("files-open");
        Files.createDirectories(frames);
        FilesView view = new FilesView(null);
        view.setRootSession(new com.kubo.privilege.RootSession(com.kubo.privilege.RootAccess.SUDO_PASSWORD));
        Scene scene = new Scene(Scenery.behind(view), 1440, 880, Color.web("#050508"));
        BranchCanvas canvas = view.canvas();
        canvas.stop();
        view.getScene().getRoot().applyCss();
        view.getScene().getRoot().layout();
        view.choose(true);
        openHome(canvas);
        canvas.open(3, "/home/alex/projects");
        canvas.simulate(2.4, 2.8);
        canvas.setListing(listing("/home/alex/projects", projects()));
        canvas.simulate(2.8, 4.0);
        canvas.open(4, "/home/alex/projects/kubo");
        double[] times = {4.05, 4.2, 4.4, 4.5, 4.6, 4.7, 4.8, 4.9, 5.0, 5.15, 5.3, 5.6, 6.2, 6.6};
        double last = 4.0;
        for (int i = 0; i < times.length; i++) {
            if (last < 4.4 && times[i] >= 4.4) {
                canvas.simulate(last, 4.4);
                canvas.setListing(listing("/home/alex/projects/kubo", kubo()));
                last = 4.4;
            }
            canvas.simulate(last, times[i]);
            last = times[i];
            view.getScene().getRoot().applyCss();
            view.getScene().getRoot().layout();
            WritableImage image = scene.snapshot(null);
            Path file = frames.resolve(String.format(Locale.ROOT, "open-%02d.png", i));
            ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        }
        view.shutdown();
        System.out.println("Wrote " + frames.toAbsolutePath());
    }

    private static void renderLargeFolder(Path output, String name, boolean fit) throws IOException {
        FilesView view = new FilesView(null);
        write(view, output, name, () -> {
            BranchCanvas canvas = view.canvas();
            view.choose(true);
            openHome(canvas);

            canvas.open(3, "/home/alex/projects");
            canvas.setListing(listing("/home/alex/projects", projects()));
            canvas.simulate(2.4, 3.2);
            canvas.sort(4, BranchTree.SortKey.SIZE);
            canvas.simulate(3.2, 4.0);

            canvas.open(4, "/home/alex/projects/shop");
            canvas.setListing(listing("/home/alex/projects/shop", shop()));
            canvas.simulate(4.0, 5.0);

            canvas.open(5, "/home/alex/projects/shop/node_modules");
            canvas.setListing(listing("/home/alex/projects/shop/node_modules", nodeModules()));
            canvas.simulate(5.0, 6.5);
            canvas.selectPath(6, "/home/alex/projects/shop/node_modules/express");
            if (fit) {
                canvas.fit();
            }
            canvas.simulate(6.5, 8.5);
        });
    }

    static final Account ALEX = new Account(1000, "alex", Set.of("alex", "sudo", "docker"), "/home/alex");

    /**
     * Another server of the session over this one's tree, as its button beside "this computer" opens it: entries of
     * db-01 picked and on their way into web-01, one of web-01 on its way to db-01, or the menu that sends it.
     */
    private static void renderServerCard(Path output, String name, int width, int height, boolean menu)
            throws IOException {
        FilesView view = homeView();
        view.setRootSession(new com.kubo.privilege.RootSession(com.kubo.privilege.RootAccess.SUDO_PASSWORD));
        view.setServerName("web-01");
        javafx.scene.control.Button db = new javafx.scene.control.Button("db-01");
        db.getStyleClass().addAll("ghost-button", "files-server-button", "apps-lit");
        javafx.scene.control.Button backup = new javafx.scene.control.Button("backup-01");
        backup.getStyleClass().addAll("ghost-button", "files-server-button", "files-server-closed");
        view.setServerButtons(List.of(db, backup));
        Scene scene = new Scene(Scenery.behind(view), width, height, Color.web("#050508"));
        view.canvas().stop();
        view.getScene().getRoot().applyCss();
        view.getScene().getRoot().layout();
        BranchCanvas canvas = view.canvas();
        view.choose(true);
        openHome(canvas);
        canvas.open(3, "/home/alex/projects");
        canvas.setListing(listing("/home/alex/projects", projects()));
        canvas.simulate(2.4, 3.6);

        ServerCard card = new ServerCard(view, "db-01", null, com.kubo.links.Access.WRITE, new ServerCard.Hands() {
            @Override
            public void close() {
            }

            @Override
            public void swap(String folder) {
            }
        });
        view.showServerCard(card);
        view.getScene().getRoot().applyCss();
        view.getScene().getRoot().layout();
        List<RemoteEntry> backups = listing("/srv/backups", List.of(folder("shop", 4), folder("old", 12),
                file("shop-2026-12-06.sql.gz", 18_500_000), file("shop-2026-12-07.sql.gz", 18_700_000),
                file("analytics-2026-12-07.sql.gz", 4_200_000), file("redis-dump.rdb", 2_400_000),
                file("restore.sh", 1_900), file("README.md", 640))).entries();
        card.showSample("/srv/backups", backups, Set.of("shop-2026-12-07.sql.gz", "restore.sh"),
                List.of("/home/kubo-web-01", "/", "/srv/backups", "/var/backups/db"));
        card.setDestination(canvas.currentDirectory());
        settle(card);
        if (menu) {
            view.showCard(canvas.menuFor("/home/alex/dump-2026-09.sql.gz").orElseThrow());
            canvas.simulate(3.6, 4.2);
            view.getScene().getRoot().applyCss();
            view.getScene().getRoot().layout();
            settle(view.card());
        } else {
            RemoteEntry projects = canvas.currentDirectory();
            RemoteEntry dump = canvas.menuFor("/home/alex/dump-2026-09.sql.gz").orElseThrow().entry();
            java.util.function.Function<String, RemoteEntry> named = wanted -> backups.stream()
                    .filter(entry -> entry.name().equals(wanted)).findFirst().orElseThrow();
            view.transfers().addCopySample("db-01", named.apply("shop-2026-12-07.sql.gz"), projects, false,
                    Transfer.State.SENDING, 7_300_000, 18_700_000, 9_400_000, "");
            view.transfers().addCopySample("db-01", named.apply("restore.sh"), projects, false, Transfer.State.DONE, 1_900,
                    1_900, 0, "COPIED OVER TO /home/alex/projects/restore.sh");
            view.transfers().addCopySample("web-01", dump, RemoteEntry.folder("/srv/backups"), false,
                    Transfer.State.DONE, 812_000_000, 812_000_000, 0, "COPIED OVER TO db-01:/srv/backups/dump-2026-09.sql.gz");
            canvas.setDropTarget(RemoteEntry.folder("/home/alex/projects/shop"), null);
            canvas.simulate(3.6, 4.4);
        }
        view.getScene().getRoot().applyCss();
        view.getScene().getRoot().layout();
        card.renderFrame();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        view.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    private static FilesView homeView() {
        FilesView view = new FilesView(null);
        view.setAccount(ALEX);
        return view;
    }

    static void settle(Node node) {
        node.setOpacity(1);
        node.setTranslateY(0);
    }

    // Archives, packing, properties

    private enum Step { TREE, ARCHIVE_MENU, MEMBER_MENU, SPACE_MENU, UNPACK, UNPACK_MEMBER, FIND, PACK, PROPERTIES,
        MEMBER_PROPERTIES }

    private static final String SITE = "/home/alex/site-2026-11.tar.gz";

    private static com.kubo.files.ArchiveIndex siteIndex() {
        List<com.kubo.model.files.ArchiveMember> members = new ArrayList<>();
        String[] files = {"site/index.html", "site/about.html", "site/robots.txt", "site/css/main.css",
                "site/css/print.css", "site/js/app.js", "site/js/vendor.js", "site/img/logo.svg",
                "site/img/hero.jpg", "site/nginx/site.conf", "site/.env.example", "site/README.md"};
        long[] sizes = {14_200, 6_800, 120, 48_000, 3_100, 212_000, 880_000, 9_400, 1_400_000, 1_900, 640, 4_200};
        for (String folder : new String[]{"site", "site/css", "site/js", "site/img", "site/nginx"}) {
            members.add(new com.kubo.model.files.ArchiveMember(folder, folder + "/", Type.DIRECTORY, 0, true,
                    MODIFIED, "drwxr-xr-x", "alex", "alex", "", false, false, -1));
        }
        for (int i = 0; i < files.length; i++) {
            members.add(new com.kubo.model.files.ArchiveMember(files[i], files[i], Type.FILE, sizes[i], true,
                    MODIFIED, "-rw-r--r--", "alex", "alex", "", false, false, -1));
        }
        members.add(new com.kubo.model.files.ArchiveMember("site/current", "site/current", Type.LINK, 0, true,
                MODIFIED, "lrwxrwxrwx", "alex", "alex", "/etc/passwd", false, false, -1));
        members.add(new com.kubo.model.files.ArchiveMember("../evil.sh", "../evil.sh", Type.FILE, 90, true,
                MODIFIED, "-rwxr-xr-x", "root", "root", "", false, false, -1));
        return com.kubo.files.ArchiveIndex.of(SITE, new com.kubo.files.ArchiveListing(
                com.kubo.files.ArchiveFormat.TAR_GZ, "gnu", members, false, 0, "", "", ""));
    }

    /** What the server says about server-setup.sh, as FileFacts reads it. */
    private static final String SETUP_FACTS = String.join("\n",
            "@@stat",
            "regular file|2204|8|4096|755|-rwxr-xr-x|alex|alex|1000|1000|393311|1|fd01|1765280000|1765190000"
                    + "|1765190400|1757700000",
            "@@kind", "Bourne-Again shell script, ASCII text executable", "text/x-shellscript", "us-ascii",
            "@@text", "68|0|232120|0a",
            "@@shebang #!/usr/bin/env bash",
            "@@mount", "TARGET=\"/\" SOURCE=\"/dev/sda1\" FSTYPE=\"ext4\" OPTIONS=\"rw,relatime\"",
            "@@df 81000000 9100000",
            "@@acl", "user::rwx", "group::r-x", "other::r-x",
            "@@attr", "--------------e------- /home/alex/server-setup.sh",
            "@@cap",
            "@@selinux ?",
            "@@walk",
            "/|755|root|root|0|0|directory|",
            "/home|755|root|root|0|0|directory|",
            "/home/alex|750|alex|alex|1000|1000|directory|",
            "/home/alex/server-setup.sh|755|alex|alex|1000|1000|regular file|",
            "@@me alex",
            "@@who",
            "alex|1000|alex,sudo,docker",
            "www-data|33|www-data",
            "postgres|111|postgres,ssl-cert",
            "nobody|65534|nogroup",
            "");

    private static void renderArchive(Path output, String name, int width, int height, Step step)
            throws IOException {
        FilesView view = homeView();
        write(view, output, name, width, height, () -> {
            view.choose(true);
            BranchCanvas canvas = view.canvas();
            openHome(canvas);
            RemoteEntry site = canvas.menuFor(SITE).orElseThrow().entry();
            com.kubo.files.ArchiveIndex index = siteIndex();
            view.archives().know(site);
            view.archives().keep(SITE, index, com.kubo.files.ArchiveSource.onDisk(SITE,
                    com.kubo.files.ArchiveFormat.TAR_GZ), site);
            canvas.markArchive(SITE, "tar.gz");
            if (step != Step.PACK && step != Step.PROPERTIES && step != Step.ARCHIVE_MENU) {
                canvas.open(3, SITE);
                canvas.setListing(index.listing(""));
                canvas.simulate(2.4, 3.2);
                canvas.open(4, SITE + "/site");
                canvas.setListing(index.listing("site"));
                canvas.simulate(3.2, 4.4);
            } else if (step == Step.PACK) {
                canvas.open(3, "/home/alex/projects");
                canvas.setListing(listing("/home/alex/projects", projects()));
                canvas.simulate(2.4, 3.6);
            }
            switch (step) {
                case TREE -> {
                    return;
                }
                case ARCHIVE_MENU -> view.showCard(canvas.menuFor(SITE).orElseThrow());
                case MEMBER_MENU, MEMBER_PROPERTIES -> view.showCard(canvas.menuFor(SITE + "/site/index.html")
                        .orElseThrow());
                case SPACE_MENU, FIND -> view.showCard(canvas.spaceMenuFor(SITE + "/site").orElseThrow());
                case UNPACK, UNPACK_MEMBER -> view.showCard(canvas.menuFor(SITE + "/site/css").orElseThrow());
                case PACK -> view.showCard(canvas.menuFor("/home/alex/projects").orElseThrow());
                case PROPERTIES -> view.showCard(canvas.menuFor("/home/alex/server-setup.sh").orElseThrow());
            }
            ActionCard card = view.card();
            switch (step) {
                case UNPACK -> card.showUnpack(site, null);
                case UNPACK_MEMBER -> card.showUnpack(site, "site/css");
                case FIND -> {
                    card.showFind();
                    view.getScene().getRoot().applyCss();
                    view.getScene().getRoot().layout();
                    javafx.scene.control.TextField field = (javafx.scene.control.TextField) card.lookup(".kfield");
                    if (field != null) {
                        field.setText("css");
                    }
                }
                case PACK -> card.showPack("/home/alex", List.of("projects", "notes.md", "server-setup.sh"));
                case PROPERTIES -> {
                    RemoteEntry setup = canvas.menuFor("/home/alex/server-setup.sh").orElseThrow().entry();
                    card.showProperties(setup);
                    PropertiesForm.fill(card, view, setup, com.kubo.files.FileFacts.parse(setup.path(),
                            SETUP_FACTS).orElseThrow(), () -> { });
                }
                case MEMBER_PROPERTIES -> card.showProperties(canvas.menuFor(SITE + "/site/index.html")
                        .orElseThrow().entry());
                default -> {
                }
            }
            canvas.simulate(4.4, 5.0);
            view.getScene().getRoot().applyCss();
            view.getScene().getRoot().layout();
            settle(card);
        });
    }

    private static void renderEntryMenu(Path output) throws IOException {
        FilesView view = homeView();
        write(view, output, "files-menu", () -> {
            view.choose(true);
            openHome(view.canvas());
            view.showCard(view.canvas().menuFor("/home/alex/notes.md").orElseThrow());
            view.canvas().simulate(2.4, 3.0);
            view.getScene().getRoot().applyCss();
            view.getScene().getRoot().layout();
            settle(view.card());
        });
    }

    private static void renderSpaceMenu(Path output) throws IOException {
        FilesView view = homeView();
        write(view, output, "files-space", () -> {
            view.choose(true);
            openHome(view.canvas());
            view.canvas().open(3, "/home/alex/projects");
            view.canvas().setListing(listing("/home/alex/projects", projects()));
            view.canvas().simulate(2.4, 3.6);
            view.showCard(view.canvas().spaceMenuFor("/home/alex/projects").orElseThrow());
            view.canvas().simulate(3.6, 4.2);
            view.getScene().getRoot().applyCss();
            view.getScene().getRoot().layout();
            settle(view.card());
        });
    }

    private static void renderPermissions(Path output) throws IOException {
        FilesView view = homeView();
        write(view, output, "files-permissions", () -> {
            view.choose(true);
            openHome(view.canvas());
            var request = view.canvas().menuFor("/home/alex/server-setup.sh").orElseThrow();
            view.showCard(request);
            view.card().showPermissions(request.entry());
            view.canvas().simulate(2.4, 3.0);
            view.getScene().getRoot().applyCss();
            view.getScene().getRoot().layout();
            settle(view.card());
        });
    }

    private static void renderDelete(Path output) throws IOException {
        FilesView view = homeView();
        write(view, output, "files-delete", () -> {
            view.choose(true);
            openHome(view.canvas());
            view.showCard(view.canvas().menuFor("/home/alex/backups").orElseThrow());
            view.card().showDelete();
            view.canvas().simulate(2.4, 3.0);
            view.getScene().getRoot().applyCss();
            view.getScene().getRoot().layout();
            settle(view.card());
        });
    }

    /**
     * A folder read again after a change: one entry dissolving, one appearing.
     */
    private static void renderRefresh(Path output) throws IOException {
        FilesView view = homeView();
        write(view, output, "files-refresh", () -> {
            BranchCanvas canvas = view.canvas();
            view.choose(true);
            openHome(canvas);
            canvas.refresh("/home/alex", "/home/alex/todo.md");
            canvas.simulate(2.4, 2.6);
            List<RemoteEntry> changed = new ArrayList<>(home().stream()
                    .filter(entry -> !entry.name().equals("notes.md") && !entry.name().equals("wallpaper.png")).toList());
            changed.add(file("todo.md", 640));
            canvas.setListing(listing("/home/alex", changed));
            canvas.simulate(2.6, 2.95);
        });
    }

    private static void renderPicker(Path output) throws IOException {
        FilesView view = homeView();
        write(view, output, "files-picker", () -> {
            BranchCanvas canvas = view.canvas();
            view.choose(true);
            openHome(canvas);
            var request = canvas.menuFor("/home/alex/notes.md").orElseThrow();
            view.transfer(request.entry(), request.folder(), true);
            view.getScene().getRoot().applyCss();
            view.getScene().getRoot().layout();
            BranchCanvas tree = view.picker().tree();
            tree.stop();
            tree.simulate(0, 0.3);
            tree.setListing(listing("/", root()));
            tree.simulate(0.3, 0.7);
            tree.setListing(listing("/home", homes()));
            tree.simulate(0.7, 1.1);
            tree.setListing(listing("/home/alex", home()));
            tree.simulate(1.1, 1.8);
            tree.open(3, "/home/alex/backups");
            tree.simulate(1.8, 2.2);
            tree.setListing(listing("/home/alex/backups", List.of(folder("2026-08", 12), folder("2026-09", 7),
                    folder("postgres", 31), file("restore.md", 2_100))));
            tree.simulate(2.2, 3.4);
            tree.selectPath(4, "/home/alex/backups/2026-09");
            tree.simulate(3.4, 3.8);
            settle(view.picker().getParent());
        });
    }

    /**
     * The local card open, a drag hovering the projects folder, and uploads in every state.
     */
    private static void renderImport(Path output) throws IOException {
        FilesView view = homeView();
        write(view, output, "files-import", () -> {
            BranchCanvas canvas = view.canvas();
            view.choose(true);
            openHome(canvas);
            canvas.open(3, "/home/alex/projects");
            canvas.setListing(listing("/home/alex/projects", projects()));
            canvas.simulate(2.4, 3.6);

            view.toggleLocal();
            Path documents = Path.of("C:\\Users\\alex\\Documents\\shop-release");
            Instant date = Instant.parse("2026-09-14T16:00:00Z");
            List<LocalCard.LocalEntry> local = List.of(
                    new LocalCard.LocalEntry(documents.resolve("assets"), "assets", true, 0, date),
                    new LocalCard.LocalEntry(documents.resolve("dist"), "dist", true, 0, date),
                    new LocalCard.LocalEntry(documents.resolve("screenshots"), "screenshots", true, 0, date),
                    new LocalCard.LocalEntry(documents.resolve("CHANGELOG.md"), "CHANGELOG.md", false, 12_400, date),
                    new LocalCard.LocalEntry(documents.resolve("docker-compose.prod.yml"), "docker-compose.prod.yml", false, 2_300, date),
                    new LocalCard.LocalEntry(documents.resolve("shop-2.1.0.tar.gz"), "shop-2.1.0.tar.gz", false, 184_000_000, date),
                    new LocalCard.LocalEntry(documents.resolve("nginx.conf"), "nginx.conf", false, 4_100, date),
                    new LocalCard.LocalEntry(documents.resolve("promo-video.mp4"), "promo-video.mp4", false, 48_000_000, date),
                    new LocalCard.LocalEntry(documents.resolve("release-notes.pdf"), "release-notes.pdf", false, 910_000, date),
                    new LocalCard.LocalEntry(documents.resolve("seed.sql"), "seed.sql", false, 6_700_000, date));
            view.getScene().getRoot().applyCss();
            view.getScene().getRoot().layout();
            view.localCard().showSample(documents, local, Set.of("dist", "nginx.conf", "shop-2.1.0.tar.gz"));
            view.localCard().setDestination(RemoteEntry.folder("/home/alex/projects"));
            settle(view.localCard());

            RemoteEntry projects = canvas.menuFor("/home/alex/projects").orElseThrow().entry();
            canvas.setDropTarget(RemoteEntry.folder("/home/alex/projects/shop"), null);
            TransferPanel transfers = view.transfers();
            transfers.addSample(false, "shop-2.1.0.tar.gz", documents, projects, Transfer.State.SENDING,
                    71_000_000, 184_000_000, 9_400_000, "");
            transfers.addSample(false, "dist", documents, projects, Transfer.State.WAITING, 0, 3_900_000, 0, "");
            transfers.addSample(false, "nginx.conf", documents, projects, Transfer.State.CONFLICT, 0, 4_100, 0,
                    "SOMETHING NAMED nginx.conf IS ALREADY IN /home/alex/projects");
            transfers.addSample(false, "CHANGELOG.md", documents, projects, Transfer.State.DONE, 12_400, 12_400,
                    0, "SENT TO /home/alex/projects/CHANGELOG.md");
            canvas.open(4, "/home/alex/projects/shop");
            canvas.setListing(listing("/home/alex/projects/shop", shop()));
            canvas.simulate(3.6, 4.9);
            view.getScene().getRoot().applyCss();
            view.getScene().getRoot().layout();
            view.localCard().renderFrame();
        });
    }

    /**
     * An entry carried from the tree onto this computer's card, a download running and one saved.
     */
    private static void renderDownload(Path output) throws IOException {
        FilesView view = homeView();
        write(view, output, "files-download", () -> {
            BranchCanvas canvas = view.canvas();
            view.choose(true);
            openHome(canvas);
            view.toggleLocal();
            Path downloads = Path.of("C:\\Users\\alex\\Downloads");
            Instant date = Instant.parse("2026-09-14T16:00:00Z");
            view.getScene().getRoot().applyCss();
            view.getScene().getRoot().layout();
            view.localCard().showSample(downloads, List.of(
                    new LocalCard.LocalEntry(downloads.resolve("backups"), "backups", true, 0, date),
                    new LocalCard.LocalEntry(downloads.resolve("server-setup.sh"), "server-setup.sh", false, 2_204, date),
                    new LocalCard.LocalEntry(downloads.resolve("invoice-0912.pdf"), "invoice-0912.pdf", false, 184_000, date),
                    new LocalCard.LocalEntry(downloads.resolve("kubo-demo.mp4"), "kubo-demo.mp4", false, 48_000_000, date)),
                    Set.of());
            view.localCard().setDestination(canvas.currentDirectory());
            view.localCard().setDropRow(0);
            settle(view.localCard());

            RemoteEntry dump = canvas.menuFor("/home/alex/dump-2026-09.sql.gz").orElseThrow().entry();
            RemoteEntry notes = canvas.menuFor("/home/alex/notes.md").orElseThrow().entry();
            TransferPanel transfers = view.transfers();
            transfers.addSample(true, "dump-2026-09.sql.gz", downloads, dump, Transfer.State.SENDING, 312_000_000,
                    812_000_000, 11_200_000, "");
            transfers.addSample(true, "server-setup.sh", downloads, notes, Transfer.State.DONE, 2_204, 2_204, 0,
                    com.kubo.i18n.Words.t("saved to {0}", "C:\\Users\\alex\\Downloads\\server-setup.sh"));
            canvas.simulate(2.4, 3.3);
            view.getScene().getRoot().applyCss();
            view.getScene().getRoot().layout();
            view.localCard().renderFrame();
        });
    }

    private static void renderDownloadCard(Path output) throws IOException {
        FilesView view = homeView();
        write(view, output, "files-download-card", () -> {
            view.choose(true);
            openHome(view.canvas());
            var request = view.canvas().menuFor("/home/alex/backups").orElseThrow();
            view.showCard(request);
            view.card().showDownload(request.entry());
            view.canvas().simulate(2.4, 3.0);
            view.getScene().getRoot().applyCss();
            view.getScene().getRoot().layout();
            settle(view.card());
        });
    }

    private static void renderExpandedShell(Path output) throws IOException {
        FilesView view = homeView();
        write(view, output, "files-shell-expanded", () -> {
            view.choose(true);
            openHome(view.canvas());
            view.prompt().setExpanded(true);
            view.prompt().appendSystem(new CommandEntry(Instant.now(), com.kubo.files.ListingParser.command("/home/alex"),
                    false, 0, "", "", Duration.ofMillis(52)));
            view.prompt().appendResult("df -h /", new CommandEntry(Instant.now(), "df -h /", false, 0,
                    "Filesystem      Size  Used Avail Use% Mounted on\n/dev/sda1        96G   31G   61G  34% /", "",
                    Duration.ofMillis(44)));
            view.canvas().simulate(2.4, 2.8);
        });
    }

    private static void renderEditor(Path output, String name, boolean readOnly) throws IOException {
        String path = "/home/alex/docker/compose.yml";
        FileEditor editor = new FileEditor(null, path);
        Scene scene = new Scene(Scenery.behind(editor), 1180, 820, Color.web("#050508"));
        editor.getScene().getRoot().applyCss();
        editor.getScene().getRoot().layout();
        String text = composeFile();
        editor.show(new FileText(path, text, "1726400000.123456789:7412:393221", false, readOnly ? "No write permission" : "", ""));
        editor.setViewing(false);
        if (!readOnly) {
            editor.type(text.replace("image: postgres:16", "image: postgres:17\n    shm_size: 256mb"));
        }
        editor.getScene().getRoot().applyCss();
        editor.getScene().getRoot().layout();

        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        editor.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    /** The editor opened on a file it shows for what it holds. */
    private static void renderView(Path output, String name, String path, String text) throws IOException {
        FileEditor editor = new FileEditor(null, path, true);
        Scene scene = new Scene(Scenery.behind(editor), 1180, 820, Color.web("#050508"));
        editor.show(new FileText(path, text, "1726400000.123456789:7412:393221", false, "", ""));
        editor.getScene().getRoot().applyCss();
        editor.getScene().getRoot().layout();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        editor.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    static final String BACKUP_SCRIPT = """
            #!/usr/bin/env bash
            # Nightly backup of the shop: files, database, then a copy off the server.
            set -euo pipefail

            SRC=/var/www/shop
            DEST=/srv/backups
            KEEP=7
            NOW=$(date +%F)

            log() { echo "$(date '+%T') $*"; }

            mkdir -p "$DEST"
            log "packing $SRC"
            tar -czf "$DEST/shop-$NOW.tar.gz" -C "$SRC" .

            log "saving the database"
            mysqldump --single-transaction shop | gzip > "$DEST/shop-$NOW.sql.gz"

            log "keeping the last $KEEP days"
            find "$DEST" -name 'shop-*' -mtime +$KEEP -delete
            rm -f $DEST/tmp/*

            rsync -az "$DEST/" backup@store.example.com:/backups/shop/
            systemctl reload nginx

            curl -fsS -o /dev/null "https://hc.example.com/ping/$HC_TOKEN"
            log "done"
            """;

    /**
     * A script in the editor, with its workbench on one tab.
     *
     * @param propose -1 for none; 1 proposals for a command being typed; 2 for a path
     */
    private static void renderScript(Path output, String name, double width, double height, int tab, int caretLine,
                                     int propose) throws IOException {
        String path = "/home/alex/backup.sh";
        FileEditor editor = new FileEditor(null, path);
        Scene scene = new Scene(Scenery.behind(editor), width, height, Color.web("#050508"));
        editor.getScene().getRoot().applyCss();
        editor.getScene().getRoot().layout();
        String text = BACKUP_SCRIPT;
        if (propose == 3) {
            text = text.replace("set -euo pipefail\n", "").replace("mkdir -p \"$DEST\"\n",
                    "mkdir -p \"$DEST\"\ncd $DEST/tmp\n");
        } else if (propose == 1) {
            text = text.replace("log \"packing $SRC\"\n", "log \"packing $SRC\"\nrs\n");
        } else if (propose == 2) {
            text = text.replace("log \"packing $SRC\"\n", "log \"packing $SRC\"\ncp /etc/ng\n");
        }
        editor.show(new FileText(path, text, "1726400000.123456789:7412:393221", false, "", ""));
        com.kubo.shell.ScriptCheck.Result check = new com.kubo.shell.ScriptCheck.Result(true, List.of(),
                Set.of("date", "mkdir", "tar", "mysqldump", "gzip", "find", "rm", "rsync", "systemctl"),
                java.util.Map.of("/var/www/shop", "d", "/srv/backups", "d"),
                List.of("crontab: 30 3 * * * bash /home/alex/backup.sh >> $HOME/backup.log 2>&1"), List.of(), true,
                List.of(new com.kubo.shell.ScriptCheck.Problem(propose == 1 || propose == 2 ? 22 : 21, 7, "info", "SC2086",
                        "Double quote to prevent globbing and word splitting.")),
                "644 alex", Set.of("rsync", "rsyslogd", "rs-tool", "systemctl", "systemd-run"), "yes");
        editor.settleScript(check, tab, caretLine);
        ScriptPanel panel = editor.scriptPanel();
        if (tab == 1) {
            Instant now = Instant.parse("2026-12-10T14:20:00Z");
            com.kubo.model.tasks.CronSource own = new com.kubo.model.tasks.CronSource(
                    com.kubo.model.tasks.CronSource.Kind.USER, "alex",
                    "# backup.sh\n30 3 * * * bash /home/alex/backup.sh >> $HOME/backup.log 2>&1\n");
            com.kubo.model.tasks.CronJob job = new com.kubo.model.tasks.CronJob(own, 1, "alex", "30 3 * * *",
                    "bash /home/alex/backup.sh >> $HOME/backup.log 2>&1", "backup.sh", false);
            panel.schedule().showReport(new com.kubo.model.tasks.TasksReport(now, java.time.ZoneOffset.ofHours(1),
                    "alex", com.kubo.model.tasks.TasksReport.Host.UNKNOWN, List.of(own), List.of(job), List.of(), List.of(),
                    com.kubo.model.tasks.Findings.NONE, List.of()));
            panel.schedule().choose("weekly", "04:15", "--full");
        } else if (tab == 2) {
            panel.blocksForPreview().openBlock("older");
        } else if (tab == 3) {
            panel.runner().showSample(String.join("\n", "14:20:01 packing /var/www/shop",
                    "14:20:07 saving the database", "14:20:12 keeping the last 7 days",
                    "14:20:31 done"), 0, 30.4);
        }
        if (propose == 1) {
            editor.proposeAt(text.indexOf("\nrs\n") + 3);
        } else if (propose == 2) {
            editor.knowFolder("/etc/", List.of(folder("nginx", 9), folder("netplan", 2), file("networks", 91),
                    folder("ssh", 14), file("hosts", 220)));
            editor.proposeAt(text.indexOf("/etc/ng") + 7);
        }
        editor.paintScript();
        editor.getScene().getRoot().applyCss();
        editor.getScene().getRoot().layout();
        if (propose == 3) {
            panel.scrollForPreview();
        }
        editor.paintScript();

        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        editor.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    /** Made up, and put together here so no scanner takes the file for a leak. */
    private static final String FAKE_TOKEN = "gh" + "p_" + "Fake0123456789abcdefFAKE0123456789ab";

    static final String DEPLOY_SCRIPT = String.join("\n",
            "",
            "#!/bin/bash",
            "# deploy the shop from GitHub",
            "REPO=shop",
            "OWNER=example",
            "TOKEN=" + FAKE_TOKEN,
            "",
            "# init",
            "mkdir -p /var/www",
            "cd /var/www || exit 1",
            "",
            "if [ -d \"$REPO/.git\" ]; then",
            "  # update existing",
            "  cd \"$REPO\" || exit 1",
            "  git fetch origin",
            "  git reset --hard origin/main",
            "else",
            "  # fresh clone",
            "  git clone \"https://$TOKEN@github.com/$OWNER/$REPO.git\"",
            "  cd \"$REPO\" || exit 1",
            "fi",
            "",
            "# build and restart",
            "npm ci --omit=dev",
            "cd ..",
            "systemctl restart shop",
            "echo \"deployed\"",
            "");

    /**
     * A deploy script with a token written in it and its #! on line 2: what the reading says of it, and a run
     * followed step by step.
     *
     * @param state on the reading, 1 scrolled to its checks; on the run, -1 still going, 0 ended, 1 failed; on the
     *              blocks, the steps after a run that ended
     */
    private static void renderDeploy(Path output, String name, double width, double height, int tab, int state)
            throws IOException {
        String path = "/home/alex/dep.bash";
        FileEditor editor = new FileEditor(null, path);
        Scene scene = new Scene(Scenery.behind(editor), width, height, Color.web("#050508"));
        editor.getScene().getRoot().applyCss();
        editor.getScene().getRoot().layout();
        editor.show(new FileText(path, DEPLOY_SCRIPT, "1726400000.123456789:7412:393221", false, "", ""));
        com.kubo.shell.ScriptCheck.Result check = new com.kubo.shell.ScriptCheck.Result(true, List.of(),
                Set.of("mkdir", "git", "npm", "systemctl"),
                java.util.Map.of("/var/www", "d", "/var/www/shop", "d"), List.of(), List.of(), true, List.of(),
                "755 alex", Set.of("git", "npm", "systemctl"), "yes");
        editor.settleScript(check, tab, 6);
        ScriptPanel panel = editor.scriptPanel();
        List<Integer> updated = List.of(4, 5, 6, 9, 10, 12, 14, 15);
        String fetched = String.join("\n", "From https://github.com/example/shop",
                "   3f2a1c9..8d04b7e  main       -> origin/main");
        if (tab == 3 && state < 0) {
            panel.runner().showTrace(updated, fetched, -1, 0);
        } else if (tab == 3 && state == 1) {
            List<Integer> lines = new java.util.ArrayList<>(updated);
            lines.addAll(List.of(16, 24));
            panel.runner().showTrace(lines, String.join("\n", fetched,
                    "HEAD is now at 8d04b7e checkout: pay with saved cards",
                    "npm ERR! code ENOTEMPTY", "npm ERR! syscall rename"), 1, 41.7);
        } else if (tab == 2 || tab == 3) {
            List<Integer> lines = new java.util.ArrayList<>(updated);
            lines.addAll(List.of(16, 24, 25, 26, 27));
            panel.runner().showTrace(lines, String.join("\n", fetched,
                    "HEAD is now at 8d04b7e checkout: pay with saved cards", "added 312 packages in 38s",
                    "deployed"), 0, 52.3);
        }
        editor.paintScript();
        editor.getScene().getRoot().applyCss();
        editor.getScene().getRoot().layout();
        if (tab == 0 && state == 1) {
            panel.scrollForPreview();
        }
        if (tab == 3) {
            panel.runner().keepInSight();
            editor.getScene().getRoot().applyCss();
            editor.getScene().getRoot().layout();
        }
        editor.paintScript();

        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        editor.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    private static final String SHOP_SQL = """
            -- MySQL dump 10.13  Distrib 8.0.36
            CREATE TABLE `customers` (
              `id` int unsigned NOT NULL AUTO_INCREMENT,
              `email` varchar(255) NOT NULL,
              `name` varchar(120) DEFAULT NULL,
              `created_at` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
              PRIMARY KEY (`id`),
              UNIQUE KEY `customers_email` (`email`)
            ) ENGINE=InnoDB;
            CREATE TABLE `products` (
              `id` int unsigned NOT NULL AUTO_INCREMENT,
              `sku` varchar(40) NOT NULL,
              `title` varchar(200) NOT NULL,
              `price` decimal(10,2) NOT NULL,
              `stock` int NOT NULL DEFAULT 0,
              PRIMARY KEY (`id`),
              UNIQUE KEY `products_sku` (`sku`)
            ) ENGINE=InnoDB;
            CREATE TABLE `orders` (
              `id` bigint unsigned NOT NULL AUTO_INCREMENT,
              `customer_id` int unsigned NOT NULL,
              `status` enum('new','paid','sent','refunded') NOT NULL,
              `total` decimal(10,2) NOT NULL,
              `placed_at` datetime NOT NULL,
              PRIMARY KEY (`id`),
              CONSTRAINT `orders_customer` FOREIGN KEY (`customer_id`) REFERENCES `customers` (`id`)
            ) ENGINE=InnoDB;
            CREATE TABLE `order_lines` (
              `order_id` bigint unsigned NOT NULL,
              `product_id` int unsigned NOT NULL,
              `quantity` int NOT NULL,
              `unit_price` decimal(10,2) NOT NULL,
              PRIMARY KEY (`order_id`,`product_id`),
              CONSTRAINT `lines_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`) ON DELETE CASCADE,
              CONSTRAINT `lines_product` FOREIGN KEY (`product_id`) REFERENCES `products` (`id`)
            ) ENGINE=InnoDB;
            CREATE TABLE `payments` (
              `id` bigint unsigned NOT NULL AUTO_INCREMENT,
              `order_id` bigint unsigned NOT NULL,
              `provider` varchar(30) NOT NULL,
              `reference` varchar(80) NOT NULL,
              `amount` decimal(10,2) NOT NULL,
              PRIMARY KEY (`id`),
              CONSTRAINT `payments_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`)
            ) ENGINE=InnoDB;
            CREATE TABLE `reviews` (
              `id` int unsigned NOT NULL AUTO_INCREMENT,
              `product_id` int unsigned NOT NULL,
              `customer_id` int unsigned NOT NULL,
              `stars` tinyint NOT NULL,
              `body` text,
              PRIMARY KEY (`id`),
              CONSTRAINT `reviews_product` FOREIGN KEY (`product_id`) REFERENCES `products` (`id`),
              CONSTRAINT `reviews_customer` FOREIGN KEY (`customer_id`) REFERENCES `customers` (`id`)
            ) ENGINE=InnoDB;
            CREATE TABLE `settings` (
              `name` varchar(64) NOT NULL,
              `value` text,
              PRIMARY KEY (`name`)
            ) ENGINE=InnoDB;
            CREATE TABLE `sessions` (
              `id` char(64) NOT NULL,
              `payload` longtext NOT NULL,
              `last_activity` int NOT NULL,
              PRIMARY KEY (`id`)
            ) ENGINE=InnoDB;
            INSERT INTO `customers` VALUES (1,'ann@example.com','Ann','2026-01-02 10:00:00'),(2,'bo@example.com','Bo','2026-01-03 11:00:00'),(3,'cy@example.com',NULL,'2026-02-01 09:30:00');
            INSERT INTO `products` VALUES (1,'MUG-01','Mug',12.00,40),(2,'TEE-02','T-shirt',24.00,12);
            INSERT INTO `orders` VALUES (10,1,'paid',36.00,'2026-03-01 12:00:00'),(11,2,'new',24.00,'2026-03-02 08:00:00');
            INSERT INTO `order_lines` VALUES (10,1,1,12.00),(10,2,1,24.00),(11,2,1,24.00);
            INSERT INTO `settings` VALUES ('currency','EUR');
            CREATE INDEX orders_placed ON orders (placed_at);
            """;

    private static final String FULLCHAIN = """
            -----BEGIN CERTIFICATE-----
            MIICxjCCAkugAwIBAgIICCMAu8eFujQwCgYIKoZIzj0EAwMwPDEWMBQGA1UEChMN
            RXhhbXBsZSBUcnVzdDEiMCAGA1UEAxMZRXhhbXBsZSBUZXN0IEF1dGhvcml0eSBS
            MzAeFw0yNjEwMDQxODI1MTFaFw0yNzAxMDIxODI1MTFaMBsxGTAXBgNVBAMTEHNo
            b3AuZXhhbXBsZS5jb20wggEiMA0GCSqGSIb3DQEBAQUAA4IBDwAwggEKAoIBAQC2
            SOB+UT6UJ2KpZNak7tJYHrEIRTkUfTflmcQ09fE9CsBG7BJ8Yqx1Nd0qerbiVKQi
            7z4wH52llve6mQHt/X6+OHiFuOMAbS+Jc5XTLThTR4kwYZJIXG/r1SHZo91mf5I9
            wW4GtMizxh6YJ0Pu+uiSOLsZLLCirJXvER9Cmqy50JdAmWEEU5HX2wrPsDrh298C
            1KQSl6pLVLy314yAUDTnwB6OByN+drztd74VccCM00Km/uQZ1LUhOI6p/4MP8dIs
            jAmpVs+U8xuPdSTGw4bDqihjfBX9ztQVAr2IFKPDenULevcSY5FDrKDrUWi6u75X
            1Nz1YET7dtaG8MSfCOudAgMBAAGjgYwwgYkwHQYDVR0OBBYEFK1oVDotumERgEnk
            hNo4ZHGx+Yc9MEcGA1UdEQRAMD6CEHNob3AuZXhhbXBsZS5jb22CFHd3dy5zaG9w
            LmV4YW1wbGUuY29tghRhcGkuc2hvcC5leGFtcGxlLmNvbTAfBgNVHSMEGDAWgBQf
            ZirFQbSofBxW1Mmqw0F8qHCgoTAKBggqhkjOPQQDAwNpADBmAjEAhF9MXeQInQZa
            DDSQGh3qRJlqZy5WroO+NpK6iDOMqqI6SMmGwX/l2vRBd3bJzketAjEA78A8tALw
            mLGfdYwnjaHy6K/Vs24pHqFI924s94K+8PN06nbhMro1lm/2RCwH+HNr
            -----END CERTIFICATE-----
            -----BEGIN CERTIFICATE-----
            MIIB3zCCAWSgAwIBAgIJAP4lqmJi7w3FMAoGCCqGSM49BAMDMDwxFjAUBgNVBAoT
            DUV4YW1wbGUgVHJ1c3QxIjAgBgNVBAMTGUV4YW1wbGUgVGVzdCBBdXRob3JpdHkg
            UjMwHhcNMjYxMjA3MTgyNTA5WhcNMzYxMjA0MTgyNTA5WjA8MRYwFAYDVQQKEw1F
            eGFtcGxlIFRydXN0MSIwIAYDVQQDExlFeGFtcGxlIFRlc3QgQXV0aG9yaXR5IFIz
            MHYwEAYHKoZIzj0CAQYFK4EEACIDYgAE+7FXmJ5TZMG0BLWU6Yek0vVIz1l+C6Nn
            JE3KDYMxGKKx71IRmlPsu8i2Yxk6Z1PHPLSu89dqe/ARabSTRki6gjzJQp6KbpGC
            HWWDX26KDgQuLlPhMiM4qUlZM8KP5/31ozIwMDAdBgNVHQ4EFgQUH2YqxUG0qHwc
            VtTJqsNBfKhwoKEwDwYDVR0TAQH/BAUwAwEB/zAKBggqhkjOPQQDAwNpADBmAjEA
            83hT3fay74QXCW3KAxvjjm4PQ6l5Jc1QVQadoDLsI5hryC7M32fKokPskntzSu/A
            AjEAw1rrOYPCQX5pRDj8MgVUcc6UyKayf7E3mR4QKW8rMOkQwjPIoedvjOE85OD4
            ci4/
            -----END CERTIFICATE-----
            """;

    private static final String AUTHORIZED_KEYS = """
            ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIPZHsiXHW4wwG7lEp9XYdVHQ1wSjNGi/lDjkBXVyFw7w alex@laptop
            ssh-rsa AAAAB3NzaC1yc2EAAAADAQABAAAAgQCxZme8k6ugTRXzY6HgMYK6bl6ehKpGGx3hiuti9mUAW5DFbL9UEpkKU96MMTHZlVBvXmecJIZbvZwtTReJ2J1eAhWU1GHJOAFkLkhuJ9lkmPmLTGcvRvpQZc/ZZpiOjwpG0F3mRxA8OdVQ37W9yE2HXjfZFi2hOaDoYdKCVCtkqw== old-backup-box
            from="192.0.2.0/24",command="/usr/local/bin/deploy",no-pty ecdsa-sha2-nistp256 AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBFYjSe6Mhg2uWVrXFQJc6NJBNQVcA5Q9aoiG1gxk2/iRmrnlj3bVAsxSWekiM6F6l6KGcxvDPwxWBf18tp4Ph0w= deploy@ci
            ssh-rsa AAAAB3NzaC1yc2EAAAADAQABAAACAQCwgMVbdBdYxJhkAReuYr7M23ciK8UVBp+B4EpVIVIDubanqNLnUBMPf9f9C+8aXF+anGIu/QqmstKiC/0joHB3scCc4jlyDdPhJdqA6a4QE9i+8QG5Jsx4AuVLhAF6BY2nUKCKPLfGwBGPPz6l7TYk1KPXN7KLt0nlclj/r7CpscCyhh8NNU6Wvd9RbPsvHDu9P67wRipYy1jadBpHupB0P/cTplInhGWRm+DGpT3e/6MbC1mruERABs9EBSjMrKIdGeB01OUbotYqOlCn9X9zDrSx8uw/I2VRZj+1+WGM63yORZKjQ5ORm+ETCgZ29XGyn26FuzrLGWKgS0sRRFrtsGLOAA/fhsyeeqUP+h4BUp4eav5pSOg1Lsr9JzmlbEMoI5KmJu8BQic5IIDIU7DNVesI8ELj8LhieEXjwbRyUBklbtYkus/YAbJMXST7UVNt+D7HiZXcSFQTEe87M3wz3pDtoqI1sQYF1NSYygyIyEfvUXjGee0E/D0sbLFnb8qVXZZqfD0CJ5OmNPcQb86rOGgPM7q5eO6mHyr8S6SaIrhTLixMRlvYfZPwm31dLPkAWMnINoEsrjPETEu++kfNjdgslVH3rbJvp5pYj9o+vBtjHfg4lwVrEFEvy48PD3+9xJFmz29UL2ZBTcNuD3/IQ9mOHpKBoiOr8zYkn7uTTw== sam@desk
            """;

    private static final String PACKAGE_JSON = """
            {
              "name": "shop-api",
              "version": "1.42.0",
              "private": true,
              "main": "src/server.js",
              "scripts": {
                "start": "node src/server.js",
                "test": "vitest run",
                "migrate": "knex migrate:latest"
              },
              "engines": { "node": ">=20" },
              "dependencies": {
                "express": "^4.21.1",
                "knex": "^3.1.0",
                "pg": "^8.13.0",
                "ioredis": "^5.4.1"
              },
              "devDependencies": { "vitest": "^2.1.4" },
              "deploy": {
                "replicas": 3,
                "healthcheck": "/health",
                "regions": ["fra1", "ams3"],
                "canary": false,
                "notes": null
              }
            }
            """;

    private static final String MANIFEST = """
            apiVersion: apps/v1
            kind: Deployment
            metadata:
              name: shop-api
              namespace: shop
              labels: { app: shop-api, tier: backend }
            spec:
              replicas: 3
              selector:
                matchLabels: { app: shop-api }
              template:
                metadata:
                  labels: { app: shop-api }
                spec:
                  containers:
                    - name: api
                      image: ghcr.io/acme/shop-api:1.42
                      ports:
                        - containerPort: 3000
                      env:
                        - name: NODE_ENV
                          value: production
                      resources:
                        limits: { cpu: 500m, memory: 512Mi }
            ---
            apiVersion: v1
            kind: Service
            metadata:
              name: shop-api
              namespace: shop
            spec:
              selector: { app: shop-api }
              ports:
                - port: 80
                  targetPort: 3000
            """;

    private static final String ORDERS_CSV = """
            id,customer,email,total,currency,paid,created_at
            77120,Nadia Uwase,nadia@example.com,129.90,EUR,true,2026-11-18 09:12
            77119,Tom Keller,tom@example.com,24.50,EUR,true,2026-11-18 08:57
            77118,"Smith, Anna",anna@example.com,310.00,EUR,false,2026-11-18 08:41
            77117,Jean Habimana,jean@example.com,58.20,EUR,true,2026-11-18 08:02
            77116,Lea Martin,,12.00,EUR,true,2026-11-17 23:44
            77115,Omar Diallo,omar@example.com,1499.00,EUR,true,2026-11-17 21:30
            77114,Sara Moreau,sara@example.com,76.40,EUR,false,2026-11-17 20:18
            """;

    private static final String SHOP_ENV = """
            # shop-api, production
            NODE_ENV=production
            PORT=3000

            # database
            DATABASE_URL=postgres://shop:s3cr3t@127.0.0.1:5432/shop
            DATABASE_POOL=10

            # payments
            STRIPE_SECRET_KEY=sk_live_51NxExample
            STRIPE_WEBHOOK_SECRET=whsec_Example
            CURRENCY="EUR"
            CANARY=false
            """;

    private static String composeFile() {
        StringBuilder text = new StringBuilder("""
                # Kubo sample stack
                services:
                  api:
                    image: kubo/api:1.4
                    restart: unless-stopped
                    ports:
                      - "8080:8080"
                    environment:
                      DATABASE_URL: postgres://kubo@db:5432/kubo
                      LOG_LEVEL: info
                    depends_on:
                      - db

                  db:
                    image: postgres:16
                    restart: unless-stopped
                    volumes:
                      - pgdata:/var/lib/postgresql/data
                    environment:
                    \tPOSTGRES_USER: kubo
                      POSTGRES_DB: kubo

                """);
        for (int i = 1; i <= 90; i++) {
            text.append("  worker-").append(i).append(":\n    image: kubo/worker:1.4\n    command: [\"run\", \"--queue\", \"q")
                    .append(i).append("\"]\n");
        }
        text.append("\nvolumes:\n  pgdata:\n");
        return text.toString();
    }

    private static List<RemoteEntry> root() {
        return List.of(folder("bin", 0), folder("boot", 6), folder("dev", 0), folder("etc", 142), folder("home", 3),
                lockedFolder("lost+found"), folder("media", 0), folder("mnt", 0), folder("opt", 4), folder("proc", 0),
                lockedFolder("root"), folder("run", 31), folder("srv", 2), folder("sys", 0), folder("tmp", 9),
                folder("usr", 12), folder("var", 14), link("lib", "usr/lib"), link("sbin", "usr/sbin"));
    }

    private static List<RemoteEntry> homes() {
        return List.of(folder("alex", 14), lockedFolder("deploy"), lockedFolder("postgres"),
                file("welcome.txt", 1_200), file("shared-notes.md", 8_400));
    }

    private static List<RemoteEntry> shop() {
        return List.of(folder("node_modules", 526), folder("src", 48), folder("public", 31), folder("scripts", 6),
                folder(".git", 14), file("package.json", 2_300), file("package-lock.json", 412_000),
                file("vite.config.ts", 900), file("README.md", 3_100), file("shop_prod.zip", 88_000_000));
    }

    private static List<RemoteEntry> nodeModules() {
        String[] names = {"express", "react", "react-dom", "vite", "typescript", "lodash", "axios", "zod", "prisma",
                "eslint", "prettier", "esbuild", "rollup", "postcss", "tailwindcss", "dotenv", "cors", "jsonwebtoken",
                "bcrypt", "sharp", "chalk", "commander", "debug", "ms", "semver", "glob", "minimatch", "uuid", "ws",
                "@types", "@babel", "@esbuild", "@rollup", "@vitejs", "@prisma", "@eslint", "@tailwindcss"};
        List<RemoteEntry> entries = new ArrayList<>();
        Random random = new Random(9);
        for (int i = 0; i < 520; i++) {
            String name = i < names.length ? names[i] : names[i % names.length] + "-" + Integer.toString(i, 36);
            entries.add(folder(name, 1 + random.nextInt(i < names.length ? 90 : 12)));
        }
        entries.add(file(".package-lock.json", 380_000));
        entries.add(file(".yarn-integrity", 2_000));
        return entries;
    }

    private static void write(FilesView view, Path output, String name, Runnable prepare) throws IOException {
        write(view, output, name, 1440, 880, prepare);
    }

    static void write(FilesView view, Path output, String name, int width, int height, Runnable prepare)
            throws IOException {
        if (!name.matches(System.getProperty("kubo.only", ".*"))) {
            view.shutdown();
            return;
        }
        // Previews show the ROOT button, so its place in the header is checked like everything else.
        view.setRootSession(new com.kubo.privilege.RootSession(com.kubo.privilege.RootAccess.SUDO_PASSWORD));
        Scene scene = new Scene(Scenery.behind(view), width, height, Color.web("#050508"));
        view.canvas().stop();
        view.getScene().getRoot().applyCss();
        view.getScene().getRoot().layout();
        prepare.run();
        // Twice: a card placed once laid out can change its own layout, as on the window's next pulse.
        for (int pass = 0; pass < 2; pass++) {
            view.getScene().getRoot().applyCss();
            view.getScene().getRoot().layout();
        }

        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        view.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    static DirectoryListing listing(String path, List<RemoteEntry> entries) {
        List<RemoteEntry> placed = entries.stream()
                .map(entry -> new RemoteEntry(entry.name(), RemoteEntry.join(path, entry.name()), entry.type(),
                        entry.sizeBytes(), entry.modified(), entry.permissions(), entry.owner(), entry.group(),
                        entry.linkTarget(), entry.childCount(), entry.readable(), "", entry.holds()))
                .sorted((a, b) -> a.isDirectory() != b.isDirectory()
                        ? (a.isDirectory() ? -1 : 1) : a.name().compareToIgnoreCase(b.name()))
                .toList();
        return new DirectoryListing(path, placed, false, "");
    }

    private static List<RemoteEntry> home() {
        return List.of(
                folder("projects", 9), folder("backups", 42), folder("docker", 6), folder("downloads", 138),
                folder("scripts", 17), folder(".ssh", 4), folder(".config", 23), lockedFolder("private"),
                file("notes.md", 4_812), file("server-setup.sh", 2_204), file("dump-2026-09.sql.gz", 812_000_000),
                file("site-2026-11.tar.gz", 2_480_000),
                file(".bashrc", 3_771), link("logs", "/var/log/kubo"), file("wallpaper.png", 2_400_000));
    }

    private static List<RemoteEntry> projects() {
        return List.of(folder("kubo", 11), folder("blog", 14), folder("site", 32), folder("shop", 58),
                folder("shop-mobile", 21), folder("sandbox", 3), folder("archive", 204), folder("api-gateway", 16),
                file("ideas.txt", 1_020));
    }

    private static List<RemoteEntry> kubo() {
        List<RemoteEntry> entries = new ArrayList<>(List.of(
                folder("app", 4), folder("gradle", 3), folder(".git", 12), folder("docs", 7), folder("build", 0),
                file("README.md", 6_400), file("build.gradle.kts", 1_800), file("settings.gradle.kts", 420),
                file("gradlew", 8_700), file("gradlew.bat", 2_900), file("kubo-demo.mp4", 48_000_000),
                file("release-0.1.zip", 21_000_000), file(".gitignore", 180)));
        Random random = new Random(3);
        for (int i = 0; i < 14; i++) {
            entries.add(file("capture-" + (i + 1) + ".png", 40_000 + random.nextInt(3_000_000)));
        }
        return entries;
    }

    static RemoteEntry folder(String name, int children) {
        return new RemoteEntry(name, "/" + name, Type.DIRECTORY, 4096, MODIFIED, "drwxr-xr-x", "alex", "alex", "",
                children, true);
    }

    static RemoteEntry lockedFolder(String name) {
        return new RemoteEntry(name, "/" + name, Type.DIRECTORY, 4096, MODIFIED, "drwx------", "root", "root", "",
                RemoteEntry.UNKNOWN, false);
    }

    static RemoteEntry file(String name, long size) {
        return new RemoteEntry(name, "/" + name, Type.FILE, size, MODIFIED, "-rw-r--r--", "alex", "alex", "",
                RemoteEntry.UNKNOWN, true);
    }

    static RemoteEntry link(String name, String target) {
        return new RemoteEntry(name, "/" + name, Type.LINK, 13, MODIFIED, "lrwxrwxrwx", "alex", "alex", target,
                RemoteEntry.UNKNOWN, true);
    }
}
