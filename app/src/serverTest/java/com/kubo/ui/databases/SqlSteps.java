package com.kubo.ui.databases;

import static com.kubo.i18n.Words.context;
import static com.kubo.i18n.Words.t;
import static com.kubo.ui.databases.DatabasesOnServer.choose;
import static com.kubo.ui.databases.DatabasesOnServer.is;
import static com.kubo.ui.databases.DatabasesOnServer.on;
import static com.kubo.ui.databases.DatabasesOnServer.said;
import static com.kubo.ui.databases.DatabasesOnServer.texts;
import static com.kubo.ui.databases.DatabasesOnServer.toTheMap;
import static com.kubo.ui.databases.DatabasesOnServer.typed;
import static com.kubo.ui.databases.DatabasesOnServer.waitFor;
import static com.kubo.ui.databases.DatabasesOnServer.window;
import static com.kubo.ui.databases.DatabasesOnServer.words;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.field;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.pressDrawnBy;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;

import com.kubo.ui.databases.sql.SqlEyes;
import com.kubo.ui.files.ScreenDriver;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** A PostgreSQL of a container and the MariaDB of the server, read and changed from the screen, each time compared with what they say. */
final class SqlSteps {

    private static final String FIND = "words, or total > 100";

    private SqlSteps() {
    }

    /** What the shop's PostgreSQL answers. */
    private static String shop(String query) {
        return base("shop", query);
    }

    private static String base(String base, String query) {
        return on("docker exec shop-db-1 psql -U shop -At " + base + " -c \"" + query + "\"").strip();
    }

    static void itsTables() throws Exception {
        choose("db", null);
        waitFor("its tables and what links them", () -> words("SchemeMap").containsAll(List.of("orders", "customers", "customer_id")), 30_000);
        waitFor("what is to be put right", () -> words("SqlNow").contains(t("{0}: no index on {1}", "orders", "customer_id")), 15_000);
        check("who calls it", words("SchemeMap").contains("reports"));
        check("as many rows as it has", words("SchemeMap").stream().anyMatch(word -> word.replaceAll("\\D", "").equals("5000")));
        Thread.sleep(700);
        shot(window, "50-tables");
        note("tables: " + said("SchemeMap"));
        note("now: " + said("SqlNow"));
        pressDrawnBy(root(window), "SqlNow", t("create it"), t("{0}: no index on {1}", "orders", "customer_id"));
        waitFor("the index is made", () -> shop("select count(*) from pg_indexes where indexdef like '%(customer_id)%'").equals("1"), 15_000);
        waitFor("and it is said", () -> texts().contains(t("index made on {0}", "customer_id")), 5_000);
    }

    static void itsRows() throws Exception {
        pressDrawn(root(window), "SchemeMap", "orders");
        waitFor("its rows", () -> words("Grid").contains("customer_id") && words("Grid").contains("paid"), 15_000);
        act(() -> {
            field(root(window), t(FIND)).setText("state = 'sent' and total > 340");
            field(root(window), t(FIND)).fireEvent(new javafx.event.ActionEvent());
        });
        String many = shop("select count(*) from orders where state = 'sent' and total > 340");
        waitFor("those that are looked for: " + many, () -> texts().contains(t("{0} rows", many)) && !words("Grid").contains("paid"), 15_000);
        Thread.sleep(400);
        shot(window, "51-rows");
        String id = shop("select min(id) from orders where state = 'sent' and total > 340");
        String total = shop("select total from orders where id = " + id);
        pressDrawnBy(root(window), "Grid", total, id);
        waitFor("the row is told beside", () -> texts().contains(t("this row")), 5_000);
        shot(window, "52-row");
        SqlEyes.type(window, "391.25");
        waitFor("the value is changed there", () -> shop("select total from orders where id = " + id).equals("391.25"), 10_000);
        waitFor("a way back", () -> texts().contains(t("undo")), 5_000);
        press(root(window), t("undo"));
        waitFor("it is what it was", () -> shop("select total from orders where id = " + id).equals(total), 10_000);
        press(root(window), "\u2039 " + t("back"));
        Thread.sleep(500);
    }

    /** What is written by hand: read, then changed, seen by nobody else until it is kept. */
    static void itsEditor() throws Exception {
        press(root(window), t("editor"));
        SqlEyes.put(window, "select state, count(*) as many\nfrom orders\ngroup by state\norder by state");
        press(root(window), t("run"));
        waitFor("the answer", () -> inside("SqlPane", "Grid").contains("paid") && inside("SqlPane", "Grid").contains("many"), 15_000);
        shot(window, "53-editor");
        SqlEyes.put(window, "select totl from orders where id = 1");
        press(root(window), t("run"));
        waitFor("a wrong name is told with the right one", () -> texts().contains("total"), 10_000);
        shot(window, "54-refused");
        SqlEyes.put(window, "update orders set state = 'late' where id <= 3");
        press(root(window), t("run it, it changes"));
        waitFor("held until it is kept", () -> texts().contains(t("{0} rows changed, nobody else sees them yet", "3")), 15_000);
        is("nobody else sees it", shop("select count(*) from orders where state = 'late'"), "0");
        shot(window, "55-held");
        press(root(window), t("keep"));
        waitFor("everybody sees it", () -> shop("select count(*) from orders where state = 'late'").equals("3"), 10_000);
        press(root(window), context("sql", "tables"));
    }

    /** Rows and whole copies, out of it and into it again. */
    static void itsFiles() throws Exception {
        Path folder = Files.createTempDirectory("kubo-sql-test");
        pressDrawn(root(window), "SchemeMap", "customers");
        waitFor("the customers", () -> words("Grid").contains("city"), 15_000);
        Path rows = folder.resolve("customers.csv");
        SqlEyes.write(window, rows.toFile());
        waitFor("all of them in a file", () -> Files.exists(rows), 15_000);
        String many = shop("select count(*) from customers");
        is("as many lines, and their names", String.valueOf(Files.readAllLines(rows).size()), String.valueOf(Integer.parseInt(many) + 1));
        DatabasesOnServer.closeSheet();
        Path more = folder.resolve("more.json");
        Files.writeString(more, "[{\"name\": \"Ada\", \"city\": \"Lyon\"}, {\"name\": \"Lin\", \"city\": \"Nantes\"}]");
        SqlEyes.bring(window, more.toFile());
        waitFor("which column goes where", () -> texts().contains(t("import in {0}", "customers")), 10_000);
        Thread.sleep(300);
        shot(window, "56-bring");
        pressLast(root(window), t("import"));
        waitFor("two more there", () -> shop("select count(*) from customers where name in ('Ada', 'Lin')").equals("2"), 10_000);
        Thread.sleep(500);
        press(root(window), "\u2039 " + t("back"));
        Path copy = folder.resolve("shop.sql.gz");
        SqlEyes.save(window, "shop", copy.toFile());
        waitFor("a whole copy", () -> Files.exists(copy), 30_000);
        Thread.sleep(300);
        DatabasesOnServer.closeSheet();
        SqlEyes.pour(window, copy.toFile());
        waitFor("where it goes", () -> texts().contains(t("import {0}", "shop.sql.gz")), 10_000);
        act(() -> field(root(window), "shop").setText("shop_copy"));
        shot(window, "57-pour");
        pressLast(root(window), t("import"));
        waitFor("another database with all of it", () -> base("shop_copy", "select count(*) from orders").equals("5000"), 30_000);
        waitFor("and it is open", () -> texts().contains("shop_copy") && words("SchemeMap").contains("orders"), 15_000);
        Thread.sleep(700);
        shot(window, "58-copy");
    }

    static void itsLive() throws Exception {
        on("nohup docker exec -e PGAPPNAME=nightly shop-db-1 psql -U shop shop -c 'select pg_sleep(60)' >/dev/null 2>&1 &");
        press(root(window), context("redis", "live"));
        waitFor("what takes its time", () -> words("LiveSql").stream().anyMatch(word -> word.contains("pg_sleep")), 15_000);
        Thread.sleep(400);
        shot(window, "59-live");
        note("live: " + said("LiveSql"));
        check("Kubo is not one of them", words("LiveSql").stream().noneMatch(word -> word.equals("kubo")));
    }

    static void itsPeople() throws Exception {
        press(root(window), t("settings"));
        waitFor("who may what", () -> words("PeopleMap").contains("shop"), 15_000);
        shot(window, "60-settings");
        pressDrawn(root(window), "PeopleMap", "+  " + t("a person"));
        waitFor("a card for somebody", () -> DatabasesOnServer.at(() -> field(root(window), "nell")) != null, 5_000);
        typed("nell", "metabase");
        Thread.sleep(200);
        shot(window, "61-person");
        press(root(window), context("sql", "let in"));
        waitFor("the account is there", () -> shop("select rolcanlogin from pg_roles where rolname = 'metabase'").equals("t"), 10_000);
        String base = shop("select datname from pg_database where datname in ('shop', 'shop_copy') and has_database_privilege('metabase', datname, 'connect') limit 1");
        check("it may come in", !base.isEmpty());
        waitFor("it is drawn", () -> words("PeopleMap").contains("metabase"), 10_000);
        shot(window, "62-people");
        toTheMap();
    }

    /** The one of the server itself, asked as root. */
    static void theServersOwn() throws Exception {
        choose("mariadb", null);
        waitFor("its table", () -> words("SchemeMap").contains("posts"), 30_000);
        shot(window, "63-mariadb");
        pressDrawn(root(window), "SchemeMap", "posts");
        waitFor("its rows", () -> words("Grid").contains("hello"), 15_000);
        pressDrawn(root(window), "Grid", "hello");
        SqlEyes.type(window, "it's \u00e9t\u00e9");
        waitFor("changed there", () -> on("mariadb -N wordpress -e 'select hex(title) from posts where id = 1'").strip()
                .equals("6974277320C3A974C3A9"), 10_000);
        press(root(window), t("editor"));
        SqlEyes.put(window, "select version()");
        press(root(window), t("run"));
        waitFor("it says which it is", () -> inside("SqlPane", "Grid").stream().anyMatch(word -> word.contains("MariaDB")), 10_000);
        toTheMap();
    }

    static void nothingStays() throws Exception {
        ScreenDriver.act(window::close);
        Thread.sleep(2_500);
        String left = on("pgrep -fa 'psql|mariadb ' | grep -v 'pgrep\\|mariadbd\\|while\\|psql -h db\\|pg_sleep'").strip();
        check("nothing is left running once it is closed" + (left.isEmpty() ? "" : ": " + left), left.isEmpty());
    }

    private static List<String> inside(String within, String drawing) {
        return DatabasesOnServer.at(() -> ScreenDriver.drawn((javafx.scene.Parent) ScreenDriver.find(root(window), within), drawing));
    }

    /** The last button that says this: the one of the card, not the one above the screen. */
    private static void pressLast(javafx.scene.Parent root, String words) throws Exception {
        act(() -> ScreenDriver.all(root).stream().filter(node -> node instanceof javafx.scene.control.Button button && words.equals(button.getText())
                && ScreenDriver.shown(button)).reduce((one, two) -> two).map(javafx.scene.control.Button.class::cast).orElseThrow().fire());
    }
}
