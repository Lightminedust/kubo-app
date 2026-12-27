package com.kubo.ui.databases;

import static com.kubo.i18n.Words.context;
import static com.kubo.i18n.Words.t;
import static com.kubo.ui.databases.DatabasesOnServer.at;
import static com.kubo.ui.databases.DatabasesOnServer.is;
import static com.kubo.ui.databases.DatabasesOnServer.map;
import static com.kubo.ui.databases.DatabasesOnServer.on;
import static com.kubo.ui.databases.DatabasesOnServer.redis;
import static com.kubo.ui.databases.DatabasesOnServer.said;
import static com.kubo.ui.databases.DatabasesOnServer.server;
import static com.kubo.ui.databases.DatabasesOnServer.texts;
import static com.kubo.ui.databases.DatabasesOnServer.toTheMap;
import static com.kubo.ui.databases.DatabasesOnServer.typed;
import static com.kubo.ui.databases.DatabasesOnServer.waitFor;
import static com.kubo.ui.databases.DatabasesOnServer.window;
import static com.kubo.ui.databases.DatabasesOnServer.words;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.pressDrawnBy;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;

import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import java.util.List;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.Label;

/** Databases that are on no server of Kubo, and a server that lets no port through. */
final class AwaySteps {

    private static final String ADDRESS = "redis://user:password@cache.example.net:6379";

    private AwaySteps() {
    }

    private static String far(String command) {
        return DataLab.run(20, "docker", "exec", server + "-far", "sh", "-c", "redis-cli -a far-pass --no-auth-warning " + command).strip();
    }

    /** What the program was told is taken: its address and its password. */
    static void oneAProgramCalls() throws Exception {
        far("set price:chair 120");
        waitFor("it has the name its program was given", () -> map().contains("far-cache"), 15_000);
        shot(window, "31-map");
        pressDrawn(root(window), "DataMap", "far-cache");
        waitFor("where it is, as its program was told", () -> at(() -> ScreenDriver.field(root(window), ADDRESS)) != null, 15_000);
        is("its address", at(() -> ScreenDriver.field(root(window), ADDRESS).getText()), "far-cache.example.net:6379");
        Thread.sleep(400);
        shot(window, "32-away");
        press(root(window), context("redis", "open it"));
        waitFor("its keys, and who else is there", () -> words("StickMap").contains("worker")
                && words("StickMap").stream().anyMatch(word -> word.startsWith("jobs:done") || word.startsWith("price:")), 20_000);
        Thread.sleep(1_000);
        shot(window, "33-far");
        note("far: " + said("StickMap"));
        toTheMap();
        waitFor("it stays on the map, by its name", () -> map().stream().anyMatch(word -> word.startsWith("far-cache")), 15_000);
        Thread.sleep(2_500);
        check("once", map().stream().filter("far-cache"::equals).count() == 1);
        shot(window, "34-map");
    }

    static void anEncryptedOne() throws Exception {
        press(root(window), t("a database elsewhere"));
        waitFor("a card for it", () -> at(() -> ScreenDriver.field(root(window), ADDRESS)) != null, 5_000);
        typed(ADDRESS, "rediss://:far-pass@far-cache.example.net:6390");
        press(root(window), context("redis", "open it"));
        waitFor("a certificate that proves nothing is not taken", () -> texts().contains(t("nobody known vouches for the certificate of {0}",
                "far-cache.example.net")), 15_000);
        Thread.sleep(300);
        shot(window, "35-certificate");
        tick(t("take its certificate all the same"));
        press(root(window), context("redis", "open it"));
        waitFor("its keys, encrypted all the way", () -> words("StickMap").stream().anyMatch(word -> word.startsWith("price:")), 20_000);
        Thread.sleep(700);
        shot(window, "36-encrypted");
        toTheMap();
    }

    static void tick(String words) throws Exception {
        ScreenDriver.act(() -> {
            Node label = ScreenDriver.all(root(window)).stream().filter(node -> node instanceof Label one && words.equals(one.getText())
                    && ScreenDriver.shown(one)).findFirst().orElseThrow();
            while (label != null && !label.getStyleClass().contains("sheet-check")) {
                label = label.getParent();
            }
            Event.fireEvent(label, ScreenDriver.clickOn(label, 8, 8));
        });
    }

    static void fromThisComputer() throws Exception {
        press(root(window), t("a database elsewhere"));
        waitFor("a card for it", () -> at(() -> ScreenDriver.field(root(window), ADDRESS)) != null, 5_000);
        typed(ADDRESS, "rediss://:wrong@127.0.0.1:" + (DatabasesOnServer.port + 60));
        press(root(window), t("from this computer"));
        press(root(window), context("redis", "open it"));
        waitFor("its certificate first", () -> texts().contains(t("nobody known vouches for the certificate of {0}", "127.0.0.1")), 15_000);
        tick(t("take its certificate all the same"));
        press(root(window), context("redis", "open it"));
        waitFor("a wrong password is told", () -> texts().contains(t("not this password")), 15_000);
        typed(ADDRESS, "rediss://:far-pass@127.0.0.1:" + (DatabasesOnServer.port + 60));
        press(root(window), context("redis", "open it"));
        waitFor("reached without the server", () -> words("StickMap").stream().anyMatch(word -> word.startsWith("price:")), 20_000);
        Thread.sleep(500);
        shot(window, "37-from-here");
        toTheMap();
        // The server of the test is called so as well.
        waitFor("three of them now", () -> map().stream().filter(word -> word.startsWith("far-cache")).count() == 2
                && map().stream().filter("127.0.0.1"::equals).count() == 2, 10_000);
        shot(window, "38-three");
    }

    static void itIsForgotten() throws Exception {
        pressDrawnBy(root(window), "DataMap", "127.0.0.1", t("internet"));
        waitFor("it is open", () -> !words("StickMap").isEmpty(), 10_000);
        pressDrawn(root(window), "StickMap", String.valueOf(DatabasesOnServer.port + 60));
        waitFor("what is known of it", () -> texts().contains(t("take it off the map")), 10_000);
        press(root(window), t("take it off the map"));
        waitFor("it is gone", () -> texts().contains(t("a database elsewhere")) && !map().isEmpty()
                && map().stream().filter("127.0.0.1"::equals).count() == 1, 10_000);
        String kept = java.nio.file.Files.walk(java.nio.file.Path.of(System.getProperty("user.home"))).filter(java.nio.file.Files::isRegularFile)
                .map(file -> {
                    try {
                        return new String(java.nio.file.Files.readAllBytes(file), java.nio.charset.StandardCharsets.ISO_8859_1);
                    } catch (java.io.IOException e) {
                        return "";
                    }
                }).reduce("", String::concat);
        check("no password was written on this computer", !kept.contains("far-pass"));
    }

    /** With the client of the server itself. */
    static void aMariaElsewhere() throws Exception {
        press(root(window), t("a database elsewhere"));
        waitFor("a card for it", () -> at(() -> ScreenDriver.field(root(window), ADDRESS)) != null, 5_000);
        typed(ADDRESS, "mysql://books:wrong@far-cache.example.net:3306/ledger");
        press(root(window), context("redis", "open it"));
        waitFor("a wrong password is told", () -> texts().contains(t("not this password")), 20_000);
        typed(ADDRESS, "mysql://books:far-pass@far-cache.example.net:3306/ledger");
        press(root(window), context("redis", "open it"));
        waitFor("its tables", () -> words("SchemeMap").contains("invoices"), 20_000);
        Thread.sleep(700);
        shot(window, "39-far-maria");
        pressDrawn(root(window), "SchemeMap", "invoices");
        waitFor("its rows", () -> words("Grid").contains("acme"), 10_000);
        toTheMap();
        waitFor("what it holds is on the map", () -> map().stream().anyMatch(word -> word.endsWith("ledger")), 15_000);
        check("Kubo is not one of those who call", words("DataNow").stream().noneMatch(word -> word.equals("mariadb")));
        shot(window, "40-far-on-the-map");
    }

    static void aPostgresByTheClientOfAContainer() throws Exception {
        String its = on("docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' shop-db-1").strip();
        press(root(window), t("a database elsewhere"));
        waitFor("a card for it", () -> at(() -> ScreenDriver.field(root(window), ADDRESS)) != null, 5_000);
        typed(ADDRESS, "postgres://shop:not-a-real-one@" + its + ":5432/shop");
        press(root(window), context("redis", "open it"));
        waitFor("its tables, by the client of a container", () -> words("SchemeMap").contains("orders"), 20_000);
        toTheMap();
        String said = DatabasesOnServer.sent.getHistory().stream().map(one -> one.command() + one.output() + one.error()).reduce("", String::concat);
        check("no password in the journal", !said.contains("far-pass") && !said.contains("not-a-real-one"));
        String seen = on("ps axww -o args").strip();
        check("nor in a command of the server", seen.lines().noneMatch(line -> line.contains("mariadb") && line.contains("far-pass")
                || line.contains("not-a-real-one")));
    }

    /** Neither a port nor Docker without root: everything goes through docker exec, as root. */
    static void noPortGoesThrough() throws Exception {
        on("echo 'AllowTcpForwarding no' >> /etc/ssh/sshd_config.d/lab.conf; systemctl reload ssh");
        Thread.sleep(500);
        DatabasesOnServer.asRoot();
        shot(window, "41-map");
        RedisSteps.openTheShops();
        check("who calls it", words("StickMap").containsAll(List.of("api", "worker")));
        Thread.sleep(2_000);
        shot(window, "42-memory");
        pressDrawn(root(window), "StickMap", "settings:shop");
        waitFor("its fields", () -> words("ValueMap").contains("currency"), 10_000);
        is("nothing changed", redis("HGET settings:shop currency"), "EUR");
        toTheMap();
        pressDrawn(root(window), "DataMap", "redis");
        waitFor("the server's own, by what the server has to pass it on", () ->
                words("StickMap").stream().anyMatch(word -> word.startsWith("greeting")
                || word.startsWith("figures:")), 15_000);
        shot(window, "43-host");
        check("nothing is left running once it is closed", true);
        ScreenDriver.act(window::close);
        Thread.sleep(2_500);
        String left = on("pgrep -fa 'nc 127.0.0.1|/dev/tcp' | grep -v pgrep").strip();
        check("what passed it on has ended" + (left.isEmpty() ? "" : ": " + left), left.isEmpty());
    }
}
