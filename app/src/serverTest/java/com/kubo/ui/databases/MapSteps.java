package com.kubo.ui.databases;

import static com.kubo.i18n.Words.t;
import static com.kubo.ui.databases.DatabasesOnServer.at;
import static com.kubo.ui.databases.DatabasesOnServer.its;
import static com.kubo.ui.databases.DatabasesOnServer.map;
import static com.kubo.ui.databases.DatabasesOnServer.on;
import static com.kubo.ui.databases.DatabasesOnServer.open;
import static com.kubo.ui.databases.DatabasesOnServer.said;
import static com.kubo.ui.databases.DatabasesOnServer.texts;
import static com.kubo.ui.databases.DatabasesOnServer.waitFor;
import static com.kubo.ui.databases.DatabasesOnServer.window;
import static com.kubo.ui.databases.DatabasesOnServer.words;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.drawn;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.pressDrawnBy;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;

import com.kubo.connection.ssh.SshConnection;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.files.ScreenDriver;
import java.util.List;
import javafx.stage.Stage;

/** What is on the map of the databases, and where it leads. */
final class MapSteps {

    private MapSteps() {
    }

    /** Somebody who may use Docker and nothing else. */
    static void withoutRoot() throws Exception {
        SshConnection line = open("lea");
        waitFor("the ones in containers", () -> map().containsAll(List.of("cache", "db", "mongo")), 30_000);
        waitFor("those of the server too", () -> map().containsAll(List.of("redis", "mariadb")), 10_000);
        waitFor("a password is wanted by the server's own", () -> map().contains(t("password wanted")), 20_000);
        Thread.sleep(1_500);
        shot(window, "01-docker-group");
        note("map: " + said("DataMap"));
        note("now: " + said("DataNow"));
        check("what only root is told is not made up", map().contains(t("only root is told")));
        DatabasesOnServer.choose("db", null);
        waitFor("a PostgreSQL is read by somebody who may use Docker", () -> words("SchemeMap").contains("orders"), 30_000);
        act(window::close);
        line.close();
    }

    static void refusedThenRoot() throws Exception {
        DatabasesOnServer.line = open("deploy");
        waitFor("said who is refused", DatabasesOnServer::refused, 30_000);
        Thread.sleep(500);
        shot(window, "02-refused");
        DatabasesOnServer.becomeRoot();
    }

    static void theMap() throws Exception {
        waitFor("who calls them", () -> map().containsAll(List.of("api", "worker", "reports", "app")), 15_000);
        waitFor("what they weigh on the disk", () -> words("DataNow").contains(t("disk")), 20_000);
        waitFor("each of them answers", () -> map().stream().noneMatch(word -> word.equals(t("reading")) || word.contains(t("does not answer"))),
                20_000);
        Thread.sleep(1_500);
        shot(window, "03-map");
        note("map: " + said("DataMap"));
        note("now: " + said("DataNow"));
        check("the one a program calls elsewhere is there", map().stream().anyMatch(word -> word.matches("\\d+\\.\\d+\\.\\d+\\.\\d+|far-cache.*")));
        check("the open one is said first", words("DataNow").indexOf(t("open to the internet, no password")) > 0);
        check("the password the server has for its own was found", !map().contains(t("password wanted")));
        check("Kubo is not one of those who call", !words("DataNow").contains(t("the server")));
        check("data that go with the container", words("DataNow").contains(t("its data go with the container")));
        String keys = on("docker exec shop-cache-1 redis-cli dbsize").replaceAll("\\D", "");
        check("as many keys as it has: " + keys, map().contains(DataWords.keys(Long.parseLong(keys)))
                || map().contains(DataWords.keys(Long.parseLong(keys) + 1)) || map().contains(DataWords.keys(Long.parseLong(keys) - 1)));
        check("its volume", map().contains("shop_cache-data") || map().contains("cache-data"));
    }

    static void whereItLeads() throws Exception {
        Server there = fx(() -> Servers.of(DatabasesOnServer.line));
        check("this server is known", there != null);
        // The main window is what opens the screens of a server: here it only notes which.
        List<String> asked = new java.util.concurrent.CopyOnWriteArrayList<>();
        act(() -> there.hold(DatabasesOnServer.sent, DatabasesOnServer.rights, asked::add));
        pressDrawn(root(window), "DataMap", "reports");
        Stage docker = its(there, "containers");
        waitFor("the program that calls is chosen in docker", () -> at(() -> drawn(root(docker), "BoxRoute")).stream().limit(5)
                .anyMatch("reports"::equals),
                20_000);
        shot(docker, "04-docker");
        act(docker::close);
        pressDrawn(root(window), "DataMap", at(() -> map().stream().filter(word -> word.startsWith("redis-cli")).findFirst().orElse("redis-cli")));
        waitFor("it is one of the services", () -> asked.contains("services:figures.service"), 10_000);
        String folder = map().stream().filter(word -> word.endsWith("cache-data")).findFirst().orElseThrow();
        pressDrawn(root(window), "DataMap", folder);
        Stage files = its(there, "files");
        waitFor("its folder is open in the files", () -> at(() -> ScreenDriver.texts(root(files))).contains("cache-data"), 20_000);
        Thread.sleep(1_000);
        shot(files, "06-files");
        act(files::close);
        pressDrawnBy(root(window), "DataNow", t("close it"), "cache");
        waitFor("closing its port is done in docker", () -> at(() -> Servers.window(there, "containers")) != null, 10_000);
        act(() -> Servers.window(there, "containers").close());
    }

    static void anSqlOne() throws Exception {
        pressDrawn(root(window), "DataMap", "db");
        waitFor("its tables", () -> words("SchemeMap").contains("orders"), 30_000);
        Thread.sleep(1_000);
        shot(window, "07-postgres");
        press(root(window), "\u2039 " + t("back"));
        waitFor("back on the map", () -> !map().isEmpty(), 5_000);
    }
}
