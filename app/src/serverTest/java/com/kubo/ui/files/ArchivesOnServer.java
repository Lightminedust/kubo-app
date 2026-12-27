package com.kubo.ui.files;

import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.all;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;
import static com.kubo.ui.files.TwoServers.PASSWORD;
import static com.kubo.ui.files.TwoServers.WEB;

import com.kubo.KuboApp;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.files.ArchiveCommands;
import com.kubo.files.ArchiveCommands.Placement;
import com.kubo.files.ArchiveFormat;
import com.kubo.files.ArchiveIndex;
import com.kubo.files.ArchiveListing;
import com.kubo.files.ArchiveSource;
import com.kubo.files.Download;
import com.kubo.files.FileBrowser;
import com.kubo.files.FileCommands;
import com.kubo.files.FileFacts;
import com.kubo.files.FolderSize;
import com.kubo.files.JobLines;
import com.kubo.files.NameSearch;
import com.kubo.files.ServerTools;
import com.kubo.command.CommandEntry;
import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.FileText;
import com.kubo.model.files.FileTool;
import com.kubo.model.files.RemoteEntry;
import com.kubo.model.tools.PackageManager;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.scope.ServerDeck;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Archives on a real Debian server: listed without extracting, read and fingerprinted straight out of the archive,
 * one entry saved on this computer, extracted on the server whole, in part or from inside another archive, with the
 * entries that climb out kept out; packed in each kind, never over an archive already there without asking, never
 * into itself; a missing program installed on request, the way the click does it. Then the same through Kubo's own
 * Files screen: the archive opened like a folder, its menu, the properties of what it holds and of a file of the
 * server, the extract and archive forms, and find.
 *
 * <p>Run with {@code gradlew archiveTest}. Needs Docker and a screen. The pictures and result.txt land in
 * build/reports/archive-test.
 */
public final class ArchivesOnServer {

    private static final String HOME = "/home/deploy";
    private static final String OUT = HOME + "/unpacked";
    private static TwoServers servers;

    private ArchivesOnServer() {
    }

    /**
     * @param args the folder the pictures and the result go into, then the folder holding the Dockerfile
     */
    public static void main(String[] args) throws Exception {
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        com.kubo.i18n.Words.use(com.kubo.i18n.Words.Language.ENGLISH);
        try (TwoServers started = TwoServers.start(Path.of(args[1]))) {
            servers = started;
            run();
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
        }
        System.out.println(ScreenDriver.failures() == 0
                ? "ALL GOOD: " + ScreenDriver.passed() + " checks"
                : "FAILED: " + ScreenDriver.failures() + " of " + (ScreenDriver.passed() + ScreenDriver.failures()));
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void run() throws Exception {
        // No double quotes: Windows passes them to docker badly.
        docker("cd " + HOME
                + " && mkdir -p pack/site/css pack/logs evil/a " + OUT + "/merge/site"
                + " && echo 'site home' > pack/site/index.html"
                + " && echo 'body { margin: 0 }' > pack/site/css/main.css"
                + " && for i in $(seq 1 500); do echo line $i GET 200; done > pack/logs/access.log"
                + " && echo 'a b' > 'pack/with space.txt'"
                + " && tar -czf site.tar.gz -C pack site logs 'with space.txt'"
                + " && tar -cjf site.tar.bz2 -C pack site logs"
                + " && tar -cJf site.tar.xz -C pack site logs"
                + " && (cd pack && zip -qr ../site.zip site logs)"
                + " && gzip -c pack/logs/access.log > access.log.gz"
                + " && mkdir -p nest && cp site.tar.gz nest/ && (cd nest && zip -q ../nested.zip site.tar.gz)"
                + " && rm -rf nest"
                + " && echo bad > evil/evil.txt && echo good > evil/a/good.txt"
                + " && (cd evil/a && tar -czPf " + HOME + "/evil.tar.gz ../evil.txt good.txt) && rm -rf evil"
                + " && head -c $(( $(stat -c %s site.tar.xz) - 40 )) site.tar.xz > broken.tar.xz"
                + " && head -c $(( $(stat -c %s site.tar.gz) / 2 )) site.tar.gz > half.tar.gz"
                + " && echo 'keep me' > " + OUT + "/merge/site/index.html"
                + " && echo secret > pack/secret.txt"
                + " && chown -R deploy:deploy " + HOME
                + " && chown root:root pack/secret.txt && chmod 600 pack/secret.txt");
        check("sample archives made", docker("ls " + HOME).contains("broken.tar.xz"));
        long logSize = Long.parseLong(docker("stat -c %s " + HOME + "/pack/logs/access.log").strip());

        SshConnection connection = SshConnection.open(new SshTarget("deploy", "127.0.0.1", servers.port()),
                new SshCredentials.Password(PASSWORD.toCharArray()), hostKey -> true);
        FileBrowser files = new FileBrowser(connection, new CommandService());

        // 1. Which programs the server has: zstd is not there, apt is.
        ServerTools tools = files.tools();
        check("programs read", !tools.isUnknown());
        check("GNU tar found", tools.gnuTar());
        check("gzip, bzip2, xz, zip and unzip found", tools.have().containsAll(Set.of("gzip", "bzip2", "xz", "zip",
                "unzip")));
        check("zstd said missing to write a tar.zst", tools.missingToWrite(ArchiveFormat.TAR_ZST).equals("zstd"));
        check("apt found to install with", tools.manager() == PackageManager.APT);

        String untouched = docker("find /tmp /var/tmp " + HOME + " -xdev | sort");

        // 2. Each kind listed without extracting, and a log read out of it, start and end.
        for (ArchiveFormat format : List.of(ArchiveFormat.TAR_GZ, ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ,
                ArchiveFormat.ZIP)) {
            String path = HOME + "/site" + format.extension();
            Read read = list(files, path, format);
            check(format.tag() + " listed", !read.listing.failed());
            check(format.tag() + " holds site/css/main.css", read.index.member("site/css/main.css").isPresent());
            check(format.tag() + " has its folders", read.index.member("site").map(ArchiveMember::isDirectory)
                    .orElse(false));
            ArchiveMember log = read.index.member("logs/access.log").orElseThrow();
            check(format.tag() + " says access.log's size", log.size() == logSize);
            FileText start = files.readMember(read.source, read.engine(), log, path + "/logs/access.log", false);
            check(format.tag() + " log read from its start", start.error().isEmpty()
                    && start.text().startsWith("line 1 GET 200"));
            FileText end = files.readMember(read.source, read.engine(), log, path + "/logs/access.log", true);
            check(format.tag() + " log read from its end", end.error().isEmpty()
                    && end.text().strip().endsWith("line 500 GET 200"));
            check(format.tag() + " test says whole", files.test(read.source, read.engine(), () -> false).whole());
        }
        Read tgz = list(files, HOME + "/site.tar.gz", ArchiveFormat.TAR_GZ);
        check("a name with a space listed", tgz.index.member("with space.txt").isPresent());

        // One file compressed on its own.
        Read gz = list(files, HOME + "/access.log.gz", ArchiveFormat.GZ);
        check("a .gz holds its one file", !gz.listing.failed() && gz.listing.members().size() == 1
                && gz.listing.members().get(0).name().equals("access.log"));
        FileText gzText = files.readMember(gz.source, gz.engine(), gz.listing.members().get(0),
                HOME + "/access.log.gz/access.log", false);
        check("the .gz read", gzText.text().startsWith("line 1 GET 200"));

        // An archive inside another one: a tar.gz in a zip. A zip is read from a file of the server only.
        Read outer = list(files, HOME + "/nested.zip", ArchiveFormat.ZIP);
        ArchiveMember zipped = outer.index.member("site.tar.gz").orElseThrow();
        ArchiveSource innerSource = ArchiveSource.inside(outer.source, outer.engine(), zipped, ArchiveFormat.TAR_GZ);
        ArchiveListing innerListing = files.listArchive(innerSource, zipped.size(), count -> { }, () -> false);
        ArchiveIndex inner = ArchiveIndex.of(innerSource.treePath(), innerListing);
        check("a tar.gz inside a zip listed", !innerListing.failed()
                && inner.member("site/index.html").isPresent());
        FileText nestedText = files.readMember(innerSource, innerListing.engine(),
                inner.member("site/index.html").orElseThrow(), innerSource.treePath() + "/site/index.html", false);
        check("a file of the tar.gz inside read", nestedText.text().contains("site home"));

        // Fingerprints, of a file of the server and of a file of an archive.
        String logSum = docker("sha256sum " + HOME + "/pack/logs/access.log").split("\\s+")[0];
        ArchiveMember tgzLog = tgz.index.member("logs/access.log").orElseThrow();
        check("a fingerprint read out of the archive", files.fingerprintMember(tgz.source, tgz.engine(), tgzLog,
                "sha256").orElse("").equals(logSum));
        String archiveSum = docker("sha256sum " + HOME + "/site.tar.gz").split("\\s+")[0];
        check("a fingerprint of a file of the server", files.fingerprint(HOME + "/site.tar.gz", "sha256").output()
                .contains(archiveSum));

        // A damaged archive says so.
        ArchiveListing broken = files.listArchive(ArchiveSource.onDisk(HOME + "/broken.tar.xz", ArchiveFormat.TAR_XZ),
                -1, count -> { }, () -> false);
        check("an archive cut at its end says it", broken.failed() || !broken.warning().isEmpty());
        ArchiveListing half = files.listArchive(ArchiveSource.onDisk(HOME + "/half.tar.gz", ArchiveFormat.TAR_GZ),
                300, count -> { }, () -> false);
        check("an archive cut in half says it", half.failed() || !half.warning().isEmpty());
        note("cut in half: " + (half.failed() ? half.error() : half.warning()));
        ArchiveCommands.Test brokenTest = files.test(ArchiveSource.onDisk(HOME + "/broken.tar.xz",
                ArchiveFormat.TAR_XZ), broken.engine().isEmpty() ? "tar" : broken.engine(), () -> false);
        check("its test says it is not whole", !brokenTest.whole());
        note("damaged: " + (broken.failed() ? broken.error() : broken.warning()) + " / " + brokenTest.problem());

        check("nothing written on the server by reading", docker("find /tmp /var/tmp " + HOME + " -xdev | sort")
                .equals(untouched));

        // 3. One entry saved on this computer, straight out of the archive.
        Path local = Files.createTempDirectory("kubo-archive-test");
        ArchiveMember css = tgz.index.member("site/css/main.css").orElseThrow();
        Download saved = files.downloadMember(tgz.source, tgz.engine(), css, local, "main.css", false, bytes -> { },
                () -> false);
        check("an entry saved on this computer", saved.problem().isEmpty() && saved.saved() != null
                && Files.readString(saved.saved(), StandardCharsets.UTF_8).contains("margin"));
        check("no part file left here", Files.list(local).noneMatch(one -> one.getFileName().toString()
                .endsWith(".kubo-part")));

        // 4. Extracted on the server.
        check("extracting into / refused", refusesRoot());
        Extracted whole = extract(files, tgz, UnpackForm.whole(tgz.index, "site.tar.gz", OUT, Placement.AUTO,
                UnpackForm.folderName("site.tar.gz"), false, false));
        check("the whole tar.gz extracted", whole.done() && whole.path().equals(OUT + "/site"));
        check("its files there", docker("cat " + OUT + "/site/site/index.html").contains("site home")
                && docker("wc -l < " + OUT + "/site/logs/access.log").strip().equals("500")
                && docker("cat '" + OUT + "/site/with space.txt'").contains("a b"));
        Extracted again = extract(files, tgz, UnpackForm.whole(tgz.index, "site.tar.gz", OUT, Placement.AUTO,
                UnpackForm.folderName("site.tar.gz"), false, false));
        check("extracted again under a free name", again.done() && !again.path().equals(OUT + "/site")
                && docker("cat '" + again.path() + "/site/index.html'").contains("site home"));

        Read zip = list(files, HOME + "/site.zip", ArchiveFormat.ZIP);
        Extracted fromZip = extract(files, zip, UnpackForm.whole(zip.index, "site.zip", OUT, Placement.FOLDER,
                "fromzip", false, false));
        check("the zip extracted into a folder named for it", fromZip.done()
                && docker("cat " + OUT + "/fromzip/site/css/main.css").contains("margin"));

        ArchiveMember zipCss = zip.index.member("site/css/main.css").orElseThrow();
        Extracted one = extract(files, zip, UnpackForm.member(zip.index, zipCss, OUT, false));
        Extracted two = extract(files, zip, UnpackForm.member(zip.index, zipCss, OUT, false));
        check("one file extracted beside the rest", one.done() && one.path().equals(OUT + "/main.css"));
        check("a second time, under a name of its own", two.done() && !two.path().equals(one.path())
                && docker("cat '" + two.path() + "'").contains("margin"));

        Read txz = list(files, HOME + "/site.tar.xz", ArchiveFormat.TAR_XZ);
        ArchiveMember cssFolder = txz.index.member("site/css").orElseThrow();
        Extracted folder = extract(files, txz, UnpackForm.member(txz.index, cssFolder, OUT, false));
        check("one folder of a tar.xz extracted", folder.done()
                && docker("cat '" + folder.path() + "/main.css'").contains("margin"));

        Extracted single = extract(files, gz, UnpackForm.whole(gz.index, "access.log.gz", OUT, Placement.AUTO,
                "", false, false));
        check("a .gz extracted to its file", single.done()
                && docker("wc -l < '" + single.path() + "'").strip().equals("500"));

        Extracted merged = extract(files, tgz, UnpackForm.whole(tgz.index, "site.tar.gz", OUT + "/merge",
                Placement.MERGE, "", false, false));
        check("merged beside what is there", merged.done()
                && docker("cat " + OUT + "/merge/site/css/main.css").contains("margin"));
        check("what was there kept", docker("cat " + OUT + "/merge/site/index.html").contains("keep me"));
        Extracted over = extract(files, tgz, UnpackForm.whole(tgz.index, "site.tar.gz", OUT + "/merge",
                Placement.MERGE, "", true, false));
        check("written over when asked", over.done()
                && docker("cat " + OUT + "/merge/site/index.html").contains("site home"));

        ArchiveListing innerAgain = files.listArchive(innerSource, zipped.size(), count -> { }, () -> false);
        Read nested = new Read(innerSource, innerAgain, ArchiveIndex.of(innerSource.treePath(), innerAgain));
        Extracted deep = extract(files, nested, UnpackForm.member(nested.index,
                nested.index.member("site/index.html").orElseThrow(), OUT, false));
        check("a file of the tar.gz inside the zip extracted", deep.done()
                && docker("cat '" + deep.path() + "'").contains("site home"));

        // An archive whose entries climb out: those are kept out, the rest lands.
        Read evil = list(files, HOME + "/evil.tar.gz", ArchiveFormat.TAR_GZ);
        check("../evil.txt seen as climbing out", evil.index.refused().stream()
                .anyMatch(member -> member.stored().contains("evil.txt")));
        Extracted kept = extract(files, evil, UnpackForm.whole(evil.index, "evil.tar.gz", OUT, Placement.FOLDER,
                "evil", false, false));
        check("the rest extracted", kept.done() && docker("cat " + OUT + "/evil/good.txt").contains("good"));
        check("nothing written outside", gone(OUT + "/evil.txt") && gone(HOME + "/evil.txt"));
        check("no part folder left", docker("find " + HOME + " -name '*kubo-part*'").isBlank());

        // 5. Packed.
        Optional<ArchiveCommands.Measure> measure = files.measure(HOME + "/pack", List.of("site", "logs",
                "secret.txt"), HOME, HOME + "/pack.tar.gz");
        check("measured before packing", measure.isPresent() && measure.get().bytes() >= logSize
                && measure.get().entries() >= 6 && measure.get().writable() && !measure.get().exists());
        check("a file deploy cannot read counted", measure.map(ArchiveCommands.Measure::unreadable).orElse(0L) >= 1);
        check("room there said", measure.map(ArchiveCommands.Measure::freeBytes).orElse(0L) > 0);

        Packed packed = pack(files, HOME + "/pack", List.of("site", "logs"), HOME + "/pack.tar.gz",
                ArchiveFormat.TAR_GZ, false);
        check("packed into a tar.gz", packed.done() && packed.code() == 0 && packed.path().equals(HOME + "/pack.tar.gz"));
        check("it holds what was picked", docker("tar -tzf " + HOME + "/pack.tar.gz").contains("site/css/main.css"));
        check("its entries told as they went", packed.lines().count() >= 5);
        check("the name is taken now", files.measure(HOME + "/pack", List.of("site"), HOME, HOME + "/pack.tar.gz")
                .map(ArchiveCommands.Measure::exists).orElse(false));
        Packed refused = pack(files, HOME + "/pack", List.of("site"), HOME + "/pack.tar.gz", ArchiveFormat.TAR_GZ,
                false);
        check("never over an archive without asking", refused.entry().exitCode() == FileCommands.EXISTS_EXIT
                && docker("tar -tzf " + HOME + "/pack.tar.gz").contains("logs/access.log"));
        Packed replaced = pack(files, HOME + "/pack", List.of("site"), HOME + "/pack.tar.gz", ArchiveFormat.TAR_GZ,
                true);
        check("over it when asked", replaced.done() && !docker("tar -tzf " + HOME + "/pack.tar.gz")
                .contains("logs/access.log"));

        Packed self = pack(files, HOME, List.of("pack"), HOME + "/pack/self.tar.gz", ArchiveFormat.TAR_GZ, false);
        String selfList = docker("tar -tzf " + HOME + "/pack/self.tar.gz");
        check("packed into the folder it packs", self.done() && selfList.contains("pack/site/index.html"));
        check("without itself inside", !selfList.contains("self.tar.gz") && !selfList.contains("kubo-part"));
        check("the unreadable file said, the rest packed", self.done() && self.code() != 0
                && selfList.contains("pack/logs/access.log"));
        note("unreadable: " + String.join(" | ", self.lines().problems()));

        Packed zipped2 = pack(files, HOME + "/pack", List.of("site", "logs"), HOME + "/pack.zip", ArchiveFormat.ZIP,
                false);
        check("packed into a zip", zipped2.done() && docker("unzip -l " + HOME + "/pack.zip").contains("site/css/main.css"));
        Packed xz = pack(files, HOME + "/pack", List.of("site", "logs"), HOME + "/pack.tar.xz", ArchiveFormat.TAR_XZ,
                false);
        Read xzRead = list(files, HOME + "/pack.tar.xz", ArchiveFormat.TAR_XZ);
        check("packed into a tar.xz, and Kubo lists it", xz.done() && xzRead.index.member("logs/access.log")
                .map(ArchiveMember::size).orElse(-1L) == logSize);
        Packed zst = pack(files, HOME + "/pack", List.of("site"), HOME + "/pack.tar.zst", ArchiveFormat.TAR_ZST,
                false);
        check("a tar.zst without zstd says why", !zst.done() && zst.entry().exitCode() == 127
                && zst.entry().error().contains("zstd is not installed"));
        check("and leaves nothing", gone(HOME + "/pack.tar.zst") && docker("find " + HOME + " -name '*kubo-part*'")
                .isBlank());

        // 6. The program missing, installed the way the click does it: as root, with deploy's sudo password.
        RootSession root = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
        root.privilege().setPassword(PASSWORD.toCharArray());
        root.refresh();
        FileBrowser asRoot = new FileBrowser(connection, new CommandService());
        asRoot.setRootSession(root);
        check("root reached with sudo's password", asRoot.elevated());
        List<String> installLines = new ArrayList<>();
        CommandEntry installed = asRoot.install(FileTool.ZSTD.packageFor(PackageManager.APT), PackageManager.APT,
                installLines::add);
        check("zstd installed", installed.success() && files.tools().has("zstd"));
        note("install said " + installLines.size() + " lines" + (installed.success() ? "" : ": " + installed.error()));
        Packed zstAgain = pack(files, HOME + "/pack", List.of("site"), HOME + "/pack.tar.zst", ArchiveFormat.TAR_ZST,
                false);
        Read zstRead = list(files, HOME + "/pack.tar.zst", ArchiveFormat.TAR_ZST);
        check("then the tar.zst made and listed", zstAgain.done() && zstRead.index.member("site/index.html")
                .isPresent());

        // 7. Properties, folder size, where a file comes from, find.
        Optional<FileFacts> facts = FileFacts.parse(HOME + "/pack/logs/access.log",
                files.facts(HOME + "/pack/logs/access.log").output());
        check("facts of a file read", facts.isPresent() && facts.get().stat() != null
                && facts.get().stat().size() == logSize);
        check("its kind said by file", facts.map(FileFacts::kind).orElse("").toLowerCase().contains("text"));
        check("the way to it walked", facts.map(found -> found.walk().size()).orElse(0) >= 4);
        check("its lines counted", facts.map(FileFacts::text).map(FileFacts.Text::lines).orElse(0L) == 500);
        FolderSize size = FolderSize.parse(HOME + "/pack", files.folderSize(HOME + "/pack").output());
        check("a folder sized", size.files() >= 5 && size.bytes() >= logSize && size.onDisk() > 0
                && size.largest().get(0).getKey().equals("logs"));
        FolderSize passing = FolderSize.parse(HOME + "/pack", files.weigh(HOME + "/pack").output());
        check("the same said in passing", passing.bytes() == size.bytes() && passing.files() < 0);
        FolderSize disk = FolderSize.parse("/", files.weigh("/").output());
        check("a whole disk says what it holds without being read", disk.whole() && disk.bytes() > 0
                && disk.of() > disk.bytes());
        check("/proc is on no disk", FolderSize.parse("/proc", files.weigh("/proc").output()).nowhere());
        FileFacts.Origin origin = FileFacts.parseOrigin("/usr/bin/tar", files.origin("/usr/bin/tar").output());
        check("tar comes from the package tar", origin.packageName().equals("tar"));
        NameSearch.Result found = files.find(HOME, "MAIN");
        check("found by name, whatever its case", !found.failed() && found.found().stream()
                .anyMatch(hit -> hit.path().equals(HOME + "/pack/site/css/main.css")));
        check("a quote in what is searched does no harm", !files.find(HOME, "it's *").failed());

        // 8. The same through the Files screen.
        onScreen(connection);
    }

    private static void onScreen(SshConnection connection) throws Exception {
        String site = HOME + "/site.tar.gz";
        Stage main = fx(() -> {
            Stage stage = new Stage();
            KuboWindow window = KuboWindow.install(stage, new StackPane());
            Scene scene = new Scene(window, 1365, 735, Color.web("#0a0a0f"));
            scene.getStylesheets().add(KuboApp.STYLESHEET);
            stage.setScene(scene);
            ServerDeck deck = new ServerDeck(stage, () -> { });
            window.setContent(deck);
            stage.show();
            deck.start(connection);
            return stage;
        });
        Server web = fx(Servers::first);
        waitFor("the server open", () -> web != null && web.open(), 30_000);
        act(() -> web.openScreen("files"));
        waitFor("files window open", () -> Servers.window(web, "files") != null, 15_000);
        Stage files = fx(() -> Servers.window(web, "files"));
        FilesView view = fx(() -> views(files).get(0));
        waitFor("home read", () -> view.canvas().menuFor(site).isPresent(), 30_000);
        act(() -> view.reveal(site + "/site/css", true));
        waitFor("the archive opened like a folder, down to site/css", () -> view.canvas()
                .menuFor(site + "/site/css/main.css").isPresent(), 30_000);
        Thread.sleep(1500);
        shot(files, "a1-archive-tree");

        act(() -> view.showCard(view.canvas().menuFor(site).orElseThrow()));
        waitFor("the archive's menu", () -> texts(view.card()).contains("extract here"), 5_000);
        shot(files, "a2-archive-menu");

        act(() -> view.showProperties(view.canvas().menuFor(site + "/site/css/main.css").orElseThrow().entry()));
        waitFor("properties of an entry of the archive", () -> texts(view.card()).contains("inside"), 15_000);
        Thread.sleep(600);
        shot(files, "a3-member-properties");

        act(() -> view.showProperties(view.canvas().menuFor(HOME + "/site.zip").orElseThrow().entry()));
        waitFor("properties of a file of the server, read", () -> texts(view.card()).contains("Zip archive"), 20_000);
        Thread.sleep(800);
        shot(files, "a4-file-properties");

        List<String> before = List.of(docker("ls -1 " + HOME).split("\n"));
        act(() -> {
            RemoteEntry archive = view.canvas().menuFor(site).orElseThrow().entry();
            view.showCard(view.canvas().menuFor(site).orElseThrow());
            view.card().showUnpack(archive, null);
        });
        waitFor("the extract form checked", () -> texts(view.card()).contains("takes"), 20_000);
        Thread.sleep(600);
        shot(files, "a5-extract-form");
        press(view.card(), "extract it");
        waitFor("extracted from the screen", () -> !newFolders(before).isEmpty()
                && docker("cat " + HOME + "/" + newFolders(before).get(0) + "/site/index.html").contains("site home"),
                30_000);
        waitFor("the transfers say where", () -> texts(root(files)).contains("extracted to"), 10_000);

        act(() -> {
            view.showCard(view.canvas().menuFor(HOME + "/site.zip").orElseThrow());
            view.card().showPack(HOME, List.of("pack"));
        });
        waitFor("the archive form checked", () -> texts(view.card()).contains("free there"), 20_000);
        Thread.sleep(600);
        shot(files, "a6-archive-form");
        press(view.card(), "archive it");
        waitFor("archived from the screen", () -> docker("ls -1 " + HOME).lines()
                .anyMatch(name -> name.startsWith("pack-") && name.endsWith(".tar.gz")), 30_000);
        waitFor("the transfers say where", () -> texts(root(files)).contains("packed into"), 10_000);
        Thread.sleep(800);
        shot(files, "a7-transfers");

        act(() -> {
            view.showCard(view.canvas().spaceMenuFor(site + "/site").orElseThrow());
            view.card().showFind();
        });
        waitFor("find shown", () -> view.card().lookup(".kfield") instanceof TextField, 5_000);
        act(() -> ((TextField) view.card().lookup(".kfield")).setText("css"));
        waitFor("found in the archive", () -> texts(view.card()).contains("main | .css"), 15_000);
        shot(files, "a8-find");
        act(main::close);
    }

    // Steps

    /** An archive listed the way the tree lists it, its kind then known by its first bytes. */
    private record Read(ArchiveSource source, ArchiveListing listing, ArchiveIndex index) {
        String engine() {
            return listing.engine();
        }
    }

    private static Read list(FileBrowser files, String path, ArchiveFormat format) {
        long size = Long.parseLong(docker("stat -c %s '" + path + "'").strip());
        ArchiveListing listing = files.listArchive(ArchiveSource.onDisk(path, format), size, count -> { },
                () -> false);
        ArchiveIndex index = ArchiveIndex.of(path, listing);
        ArchiveSource source = listing.failed() ? ArchiveSource.onDisk(path, format)
                : ArchiveSource.onDisk(path, index.format());
        return new Read(source, listing, index);
    }

    private record Extracted(CommandEntry entry, JobLines lines, int code, String path) {
        boolean done() {
            return entry.success() && path != null;
        }
    }

    private static Extracted extract(FileBrowser files, Read read, ArchiveCommands.Extraction what) {
        JobLines lines = new JobLines(count -> { }, read.engine().equals("python"));
        CommandEntry entry = files.extract(read.source, read.engine(), what, lines, () -> false);
        Optional<ArchiveCommands.Result> result = ArchiveCommands.parseResult(lines.marks());
        if (!entry.success()) {
            note("extract " + read.source.treePath() + " failed: " + entry.exitCode() + " " + entry.error().strip());
        }
        return new Extracted(entry, lines, result.map(ArchiveCommands.Result::code).orElse(-1),
                result.map(ArchiveCommands.Result::path).orElse(null));
    }

    private record Packed(CommandEntry entry, JobLines lines, int code, String path) {
        boolean done() {
            return entry.success() && path != null;
        }
    }

    private static Packed pack(FileBrowser files, String folder, List<String> names, String output,
                               ArchiveFormat format, boolean replace) {
        JobLines lines = new JobLines(count -> { }, false);
        CommandEntry entry = files.compress(folder, names, output, format, replace, lines, () -> false);
        Optional<ArchiveCommands.Result> result = ArchiveCommands.parseResult(lines.marks());
        return new Packed(entry, lines, result.map(ArchiveCommands.Result::code).orElse(-1),
                result.map(ArchiveCommands.Result::path).orElse(null));
    }

    private static boolean refusesRoot() {
        try {
            new ArchiveCommands.Extraction("/", Placement.MERGE, "", "", List.of(), List.of(), 0, false, false);
            return false;
        } catch (IllegalArgumentException refused) {
            return true;
        }
    }

    private static List<String> newFolders(List<String> before) {
        List<String> now = new ArrayList<>(List.of(docker("ls -1 " + HOME).split("\n")));
        now.removeAll(before);
        now.removeIf(name -> name.isBlank() || name.startsWith("pack-"));
        return now;
    }

    private static List<FilesView> views(Stage stage) {
        List<FilesView> found = new ArrayList<>();
        for (Node node : all(root(stage))) {
            if (node instanceof FilesView view) {
                found.add(view);
            }
        }
        return found;
    }

    // The server itself

    private static String docker(String command) {
        return servers.exec(WEB, command);
    }

    private static boolean gone(String path) {
        return docker("test -e '" + path + "' && echo still || echo gone").strip().equals("gone");
    }
}
