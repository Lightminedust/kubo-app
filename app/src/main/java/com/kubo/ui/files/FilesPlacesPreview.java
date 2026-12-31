package com.kubo.ui.files;

import static com.kubo.ui.files.FilesPreview.ALEX;
import static com.kubo.ui.files.FilesPreview.file;
import static com.kubo.ui.files.FilesPreview.folder;
import static com.kubo.ui.files.FilesPreview.link;
import static com.kubo.ui.files.FilesPreview.listing;
import static com.kubo.ui.files.FilesPreview.lockedFolder;
import static com.kubo.ui.files.FilesPreview.write;

import com.kubo.files.FileSearch;
import com.kubo.files.FolderSize;
import com.kubo.files.Peek;
import com.kubo.files.Trash;
import com.kubo.model.files.Place;
import com.kubo.model.files.PlaceBook;
import com.kubo.model.files.RemoteEntry;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Pictures of what the files screen knows of a server: what its folders are for, what weighs, what was thrown away. */
public final class FilesPlacesPreview {

    private static final int WIDE = 1365;
    private static final int HIGH = 735;

    private FilesPlacesPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        java.nio.file.Files.createDirectories(output);
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        javafx.application.Platform.startup(() -> {
            try {
                render(output);
            } catch (IOException e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        javafx.application.Platform.exit();
    }

    static void render(Path output) throws IOException {
        renderPlaces(output);
        renderFar(output, "files-far-60", 0.6);
        renderFar(output, "files-far-45", 0.45);
        renderFar(output, "files-far-33", 0.33);
        renderFar(output, "files-far-15", 0.15);
        renderWeights(output);
        renderNarrowed(output);
        renderTogether(output);
        renderPeek(output, "files-peek", false);
        renderPeek(output, "files-peek-log", true);
        renderTrash(output);
        renderGoTo(output, "files-goto", "");
        renderGoTo(output, "files-goto-path", "/srv/shop");
        renderSearch(output, "files-find-text", FindForm.By.TEXT);
        renderSearch(output, "files-find-largest", FindForm.By.LARGEST);
        renderDelete(output);
    }

    static PlaceBook book() {
        List<Place> places = new ArrayList<>(List.of(
                new Place(Place.Kind.SITE, "/srv/shop-web", "shop.example.com", "", Place.State.UNKNOWN),
                new Place(Place.Kind.SITE, "/srv/blog", "blog.example.com", "", Place.State.UNKNOWN),
                new Place(Place.Kind.SERVICE, "/srv/shop-api", "shop-api", "", Place.State.RUNNING),
                new Place(Place.Kind.SITE, "/srv/shop-api", "api.shop.example.com", "", Place.State.UNKNOWN),
                new Place(Place.Kind.SERVICE, "/srv/mailer", "shop-mailer", "", Place.State.FAILED),
                new Place(Place.Kind.PROGRAM, "/srv/preview", "node", "4173", Place.State.RUNNING),
                new Place(Place.Kind.COMPOSE, "/srv/metrics", "metrics", "3/3", Place.State.RUNNING),
                new Place(Place.Kind.CONTAINER, "/srv/postgres", "shop-db", "", Place.State.RUNNING),
                new Place(Place.Kind.TASK, "/srv/scripts/backup.sh", "backup.sh", "15 3 * * *", Place.State.UNKNOWN),
                new Place(Place.Kind.SERVICE, "/srv/worker", "shop-worker", "", Place.State.STOPPED),
                new Place(Place.Kind.DISK, "/srv/backups", "nas:/backups", "91", Place.State.UNKNOWN)));
        return new PlaceBook(places);
    }

    private static RemoteEntry holding(RemoteEntry entry, String holds) {
        return new RemoteEntry(entry.name(), entry.path(), entry.type(), entry.sizeBytes(), entry.modified(),
                entry.permissions(), entry.owner(), entry.group(), entry.linkTarget(), entry.childCount(),
                entry.readable(), "", holds);
    }

    private static List<RemoteEntry> srv() {
        return List.of(folder("backups", 212), folder("blog", 9), lockedFolder("keys"), folder("mailer", 12),
                folder("metrics", 5), folder("postgres", 26), folder("preview", 31), folder("scripts", 6),
                holding(folder("shop-admin", 22), "git node"), folder("shop-api", 24), folder("shop-web", 18),
                folder("worker", 14), file("README.md", 2_140), link("current", "/srv/shop-web/dist"));
    }

    private static List<RemoteEntry> shopApi() {
        return List.of(folder("node_modules", 412), folder("src", 38), folder("logs", 6), folder("uploads", 1_204),
                folder("prisma", 4), folder(".git", 13), file("package.json", 2_300), file("package-lock.json", 412_000),
                file(".env", 480), file("Dockerfile", 900), file("ecosystem.config.cjs", 640), file("README.md", 3_100),
                file("server.log", 18_400_000), file("logo.png", 48_000), file("export-2026-12.csv", 7_340_000));
    }

    private static final List<RemoteEntry> TOP = List.of(folder("boot", 6), folder("etc", 142), folder("home", 3),
            folder("opt", 4), lockedFolder("root"), folder("srv", 14), folder("tmp", 9), folder("usr", 12), folder("var", 14));

    /** Opened down to /srv/shop-api, with all that is known of the server. */
    private static void open(FilesView view, String last) {
        BranchCanvas canvas = view.canvas();
        view.setServerName("web-01");
        view.setAccount(ALEX);
        canvas.setHome("/srv");
        canvas.simulate(0, 0.3);
        canvas.setListing(listing("/", TOP));
        canvas.simulate(0.3, 0.8);
        canvas.setListing(listing("/srv", srv()));
        canvas.simulate(0.8, 1.6);
        view.setPlaces(book());
        if (last != null) {
            canvas.openPath(last);
            canvas.simulate(1.6, 2.0);
            canvas.setListing(listing(last, shopApi()));
        }
        canvas.simulate(2.0, 4.2);
    }

    private static void renderPlaces(Path output) throws IOException {
        FilesView view = new FilesView(null);
        write(view, output, "files-places", WIDE, HIGH, () -> {
            open(view, null);
            view.canvas().menuFor("/srv/shop-api").ifPresent(found -> view.details().show(found.entry()));
            view.details().weighs(found(view, "/srv/shop-api"), size());
        });
    }

    /** The same tree seen from further and further away. */
    private static void renderFar(Path output, String name, double zoom) throws IOException {
        FilesView view = new FilesView(null);
        write(view, output, name, WIDE, HIGH, () -> {
            open(view, "/srv/shop-api");
            view.canvas().seenAt(zoom);
            view.canvas().simulate(4.2, 6);
        });
    }

    private static RemoteEntry found(FilesView view, String path) {
        return view.canvas().menuFor(path).orElseThrow().entry();
    }

    private static FolderSize size() {
        return new FolderSize(684_000_000, 40_000_000_000L, false, false, 0, 0, -1, -1, -1, List.of(
                Map.entry("uploads", 402_000_000L), Map.entry("node_modules", 251_000_000L),
                Map.entry("server.log", 18_400_000L), Map.entry("export-2026-12.csv", 7_340_000L),
                Map.entry(".git", 3_900_000L), Map.entry("package-lock.json", 412_000L)), List.of());
    }

    private static void renderWeights(Path output) throws IOException {
        FilesView view = new FilesView(null);
        write(view, output, "files-weights", WIDE, HIGH, () -> {
            open(view, "/srv/shop-api");
            view.canvas().sort(3, BranchTree.SortKey.SIZE);
            Map<String, Long> weights = new HashMap<>();
            weights.put("/srv/shop-api/uploads", 402_000_000L);
            weights.put("/srv/shop-api/node_modules", 251_000_000L);
            weights.put("/srv/shop-api/.git", 3_900_000L);
            weights.put("/srv/shop-api/src", 1_240_000L);
            weights.put("/srv/shop-api/logs", 88_000_000L);
            weights.put("/srv/shop-api/prisma", 32_000L);
            view.canvas().setWeights("/srv/shop-api", weights);
            view.canvas().simulate(4.2, 6);
            view.details().weighs(found(view, "/srv/shop-api"), size());
        });
    }

    private static void renderNarrowed(Path output) throws IOException {
        FilesView view = new FilesView(null);
        write(view, output, "files-narrowed", WIDE, HIGH, () -> {
            open(view, "/srv/shop-api");
            view.canvas().narrow("log");
            view.canvas().simulate(4.2, 5.4);
        });
    }

    private static void renderTogether(Path output) throws IOException {
        FilesView view = new FilesView(null);
        write(view, output, "files-together", WIDE, HIGH, () -> {
            open(view, "/srv/shop-api");
            view.canvas().pickTogether(3, List.of("/srv/shop-api/logs", "/srv/shop-api/server.log",
                    "/srv/shop-api/export-2026-12.csv", "/srv/shop-api/logo.png"));
            view.canvas().simulate(4.2, 5);
            view.cardForTogether(card -> { });
            FilesPreview.settle(view.card());
        });
    }

    private static void renderPeek(Path output, String name, boolean log) throws IOException {
        FilesView view = new FilesView(null);
        String file = log ? "/srv/shop-api/server.log" : "/srv/shop-api/ecosystem.config.cjs";
        write(view, output, name, WIDE, HIGH, () -> {
            open(view, "/srv/shop-api");
            view.canvas().selectPath(3, file);
            view.canvas().simulate(4.2, 5);
            List<String> lines = new ArrayList<>();
            if (log) {
                for (int i = 0; i < 30; i++) {
                    lines.add("2026-12-25T10:" + (10 + i) + ":02Z " + (i % 9 == 4 ? "ERROR payment refused order=88" + i
                            : "INFO GET /api/orders/88" + i + " 200 " + (12 + i * 7 % 40) + "ms"));
                }
            } else {
                lines.addAll(List.of("// Started by pm2", "module.exports = {", "  apps: [", "    {",
                        "      name: 'shop-api',", "      script: 'dist/server.js',", "      instances: 2,",
                        "      exec_mode: 'cluster',", "      env: {", "        NODE_ENV: 'production',",
                        "        PORT: 3000,", "        SESSION_SECRET: 'not-a-real-one',", "      },", "    },", "  ],", "};"));
            }
            view.details().glimpse().lines(file, new Peek(log ? Peek.Kind.LAST : Peek.Kind.FIRST, lines, ""));
        });
    }

    private static void renderTrash(Path output) throws IOException {
        FilesView view = new FilesView(null);
        write(view, output, "files-trash", WIDE, HIGH, () -> {
            open(view, "/srv/shop-api");
            TrashCard card = new TrashCard(view);
            LocalDateTime now = LocalDateTime.now().withHour(9).withMinute(12);
            String trash = "/home/alex/.local/share/Trash";
            card.show(Optional.of(List.of(
                    new Trash.Thrown(trash, "logs", "/srv/shop-api/logs-2025", now, true, 88_000_000),
                    new Trash.Thrown(trash, "site-old.tar.gz", "/home/alex/site-old.tar.gz", now.minusHours(2), false,
                            412_000_000),
                    new Trash.Thrown(trash, "notes.md", "/home/alex/projects/shop/notes.md", now.minusDays(3), false, 4_812),
                    new Trash.Thrown("/srv/backups/.Trash-1000", "dump-2025-11.sql.gz", "/srv/backups/dump-2025-11.sql.gz",
                            now.minusDays(21), false, 812_000_000))));
            view.showCard(card);
        });
    }

    private static void renderGoTo(Path output, String name, String typed) throws IOException {
        FilesView view = new FilesView(null);
        write(view, output, name, WIDE, HIGH, () -> {
            open(view, null);
            GoToCard card = new GoToCard(view, typed);
            if (!typed.isEmpty()) {
                card.entries(listing("/srv", srv()).entries(), "shop");
            }
            view.showCard(card);
        });
    }

    private static void renderSearch(Path output, String name, FindForm.By by) throws IOException {
        FilesView view = new FilesView(null);
        write(view, output, name, WIDE, HIGH, () -> {
            open(view, "/srv/shop-api");
            view.cardFor("/srv/shop-api", card -> {
                FindForm form = FindForm.show(card, view, RemoteEntry.folder("/srv/shop-api"), () -> { });
                form.turn(by);
                Instant now = Instant.now();
                form.files(by, "3000", new FileSearch.Result(by == FindForm.By.TEXT ? List.of(
                        new FileSearch.Found("/srv/shop-api/ecosystem.config.cjs", -1, null, 11, "PORT: 3000,"),
                        new FileSearch.Found("/srv/shop-api/Dockerfile", -1, null, 14, "EXPOSE 3000"),
                        new FileSearch.Found("/srv/shop-api/src/server.ts", -1, null, 8,
                                "const port = Number(process.env.PORT ?? 3000);"),
                        new FileSearch.Found("/srv/shop-api/src/server.ts", -1, null, 41,
                                "log.info(`listening on ${port}, health on http://127.0.0.1:3000/health`);")) : List.of(
                        new FileSearch.Found("/srv/shop-api/uploads/2026/12/catalogue.pdf", 184_000_000,
                                now.minus(2, ChronoUnit.HOURS), 0, ""),
                        new FileSearch.Found("/srv/shop-api/server.log", 18_400_000, now.minusSeconds(20), 0, ""),
                        new FileSearch.Found("/srv/shop-api/export-2026-12.csv", 7_340_000, now.minus(4, ChronoUnit.DAYS),
                                0, ""),
                        new FileSearch.Found("/srv/shop-api/node_modules/@esbuild/linux-x64/bin/esbuild", 9_800_000,
                                now.minus(80, ChronoUnit.DAYS), 0, "")), false, ""));
            });
            FilesPreview.settle(view.card());
        });
    }

    private static void renderDelete(Path output) throws IOException {
        FilesView view = new FilesView(null);
        write(view, output, "files-to-trash", WIDE, HIGH, () -> {
            open(view, "/srv/shop-api");
            view.cardFor("/srv/shop-api/logs", ActionCard::showDelete);
            FilesPreview.settle(view.card());
        });
    }
}
