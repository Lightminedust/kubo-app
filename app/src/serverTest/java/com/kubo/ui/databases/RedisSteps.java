package com.kubo.ui.databases;

import static com.kubo.i18n.Words.context;
import static com.kubo.i18n.Words.t;
import static com.kubo.ui.databases.DatabasesOnServer.at;
import static com.kubo.ui.databases.DatabasesOnServer.is;
import static com.kubo.ui.databases.DatabasesOnServer.on;
import static com.kubo.ui.databases.DatabasesOnServer.redis;
import static com.kubo.ui.databases.DatabasesOnServer.said;
import static com.kubo.ui.databases.DatabasesOnServer.texts;
import static com.kubo.ui.databases.DatabasesOnServer.toTheMap;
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
import static com.kubo.ui.files.ScreenDriver.shown;

import com.kubo.ui.docker.Typed;
import com.kubo.ui.files.ScreenDriver;
import java.util.List;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;

/** A Redis of the server, as somebody who looks after it goes through it. */
final class RedisSteps {

    private RedisSteps() {
    }

    /** Opens the line of the side panel that has this name. */
    static void part(String name) throws Exception {
        waitFor("the line " + name, () -> at(() -> line(name)) != null, 5_000);
        act(() -> {
            Node its = line(name);
            Event.fireEvent(its, ScreenDriver.clickOn(its, 12, 8));
        });
        Thread.sleep(250);
    }

    private static Node line(String name) {
        for (Node node : ScreenDriver.all(root(window))) {
            if (node instanceof Label label && name.equals(label.getText()) && shown(label)) {
                for (Node up = label; up != null; up = up.getParent()) {
                    if (up.getOnMouseClicked() != null) {
                        return up;
                    }
                }
            }
        }
        return null;
    }

    static void openTheShops() throws Exception {
        if (!words("StickMap").isEmpty() || DatabasesOnServer.map().isEmpty()) {
            return;
        }
        pressDrawnBy(root(window), "DataMap", "cache", "shop");
        waitFor("its keys, by family", () -> words("StickMap").stream().anyMatch(word -> word.startsWith("session:")), 20_000);
    }

    static void itsMemory() throws Exception {
        note("map: " + said("DataMap"));
        openTheShops();
        Thread.sleep(4_000);
        shot(window, "11-memory");
        note("stick: " + said("StickMap"));
        note("now: " + said("StickNow"));
        check("who calls it, by name", words("StickMap").containsAll(List.of("api", "worker")));
        check("it says it is open", words("StickNow").contains(t("open to the internet, no password")));
        check("what is asked", words("StickNow").stream().anyMatch(word -> word.equals("RPOPLPUSH") || word.equals("HGET")));
    }

    static void aKeyIsChanged() throws Exception {
        openTheShops();
        pressDrawn(root(window), "StickMap", "settings:shop");
        waitFor("its fields", () -> words("ValueMap").containsAll(List.of("currency", "EUR", "theme")), 10_000);
        shot(window, "12-hash");
        pressDrawn(root(window), "ValueMap", "currency");
        waitFor("the one that is chosen", () -> at(() -> area("EUR")) != null, 5_000);
        act(() -> area("EUR").setText("SEK"));
        press(root(window), t("save"));
        waitFor("it is done, and said", () -> texts().contains(t("{0} changed", "currency")), 10_000);
        is("on the server", redis("HGET settings:shop currency"), "SEK");
        Thread.sleep(400);
        shot(window, "13-changed");
        press(root(window), t("undo"));
        waitFor("it can be taken back", () -> words("ValueMap").contains("EUR"), 10_000);
        is("as it was on the server", redis("HGET settings:shop currency"), "EUR");
        redis("SET config:flags '{\"checkout\":{\"apple\":true,\"klarna\":false},\"beta\":[\"search\",\"maps\"],\"limit\":12}'");
        act(() -> field(root(window), t("find a key")).setText("config:*"));
        act(() -> field(root(window), t("find a key")).fireEvent(new javafx.event.ActionEvent()));
        waitFor("one that is json opens as json", () -> at(() -> code("klarna")) != null, 10_000);
        Thread.sleep(700);
        shot(window, "14-json");
        act(() -> code("klarna").setText(code("klarna").getText().replace("\"limit\": 12", "\"limit\": 20")));
        waitFor("not saved yet", () -> texts().contains(t("not saved")), 5_000);
        press(root(window), t("save"));
        waitFor("saved", () -> !texts().contains(t("not saved")), 10_000);
        is("on one line, as it was kept", redis("GET config:flags"),
                "{\"checkout\":{\"apple\":true,\"klarna\":false},\"beta\":[\"search\",\"maps\"],\"limit\":20}");
        act(() -> field(root(window), t("find a key")).setText(""));
        act(() -> field(root(window), t("find a key")).fireEvent(new javafx.event.ActionEvent()));
        waitFor("all of them again", () -> words("StickMap").contains("settings:shop"), 10_000);
    }

    private static TextArea area(String words) {
        return (TextArea) ScreenDriver.all(root(window)).stream().filter(node -> node instanceof TextArea area && shown(area)
                && area.getText().equals(words)).findFirst().orElse(null);
    }

    private static TextArea code(String words) {
        return (TextArea) ScreenDriver.all(root(window)).stream().filter(node -> node instanceof TextArea area && shown(area)
                && area.getText().contains(words)).findFirst().orElse(null);
    }

    static void itsCommands() throws Exception {
        openTheShops();
        press(root(window), t("editor"));
        waitFor("somewhere to write them", () -> at(RedisSteps::pen) != null, 5_000);
        type("HGETALL settings:shop\nLLEN queue:mail\n");
        press(root(window), t("run them all"));
        waitFor("both are answered", () -> words("Answers").contains("currency") && words("Answers").stream().anyMatch(word -> word.contains("260")),
                10_000);
        Thread.sleep(400);
        shot(window, "15-commands");
        note("answers: " + said("Answers"));
        type("HGET settings:shop cur");
        waitFor("the fields it has are proposed, by their names", () -> Typed.proposed(window).contains("currency"), 5_000);
        Thread.sleep(400);
        shot(window, "15-proposed");
        Typed.key(window, KeyCode.ESCAPE);
        type("FLUSHALL");
        press(root(window), t("run the line"));
        waitFor("one that empties it is not sent at once", () -> words("Answers").contains(t("send it anyway")), 5_000);
        Thread.sleep(400);
        shot(window, "16-flushall");
        is("nothing went", redis("EXISTS stats:visits"), "1");
        type("");
        press(root(window), t("memory"));
    }

    private static TextArea pen() {
        Node pane = ScreenDriver.find(root(window), "CommandPane");
        return pane == null ? null : (TextArea) ScreenDriver.all((javafx.scene.Parent) pane).stream().filter(TextArea.class::isInstance).findFirst()
                .orElse(null);
    }

    private static void type(String words) throws Exception {
        act(() -> {
            TextArea its = pen();
            its.requestFocus();
            its.clear();
        });
        if (words.contains("\n")) {
            act(() -> pen().appendText(words));
        } else {
            Typed.keys(window, words);
        }
        Thread.sleep(300);
    }

    static void itsTraffic() throws Exception {
        openTheShops();
        press(root(window), context("redis", "live"));
        waitFor("nothing is listened to unasked", () -> !words("LiveMap").isEmpty(), 5_000);
        pressDrawn(root(window), "LiveMap", at(() -> words("LiveMap").stream().filter(word -> word.matches("\\d+ .*")).findFirst().orElseThrow()));
        Thread.sleep(3_000);
        shot(window, "17-listening");
        waitFor("who asked for which keys", () -> words("LiveMap").containsAll(List.of("api", "worker")) && words("LiveMap").stream().anyMatch(word ->
                word.startsWith("queue:")), 20_000);
        shot(window, "18-heard");
        note("live: " + said("LiveMap"));
        press(root(window), t("memory"));
    }

    static void itsSettings() throws Exception {
        openTheShops();
        press(root(window), t("settings"));
        waitFor("what may be set", () -> texts().contains(t("once full")), 10_000);
        shot(window, "19-settings");
        Typed.part(window, t("memory"));
        act(() -> {
            Node its = ScreenDriver.all(root(window)).stream().filter(node -> node instanceof javafx.scene.control.TextField field && shown(field)
                    && !t("find a key").equals(field.getPromptText()) && !t("find a setting").equals(field.getPromptText())).findFirst()
                    .orElseThrow();
            ((javafx.scene.control.TextField) its).setText("64 MB");
            its.fireEvent(new javafx.event.ActionEvent());
        });
        Thread.sleep(400);
        shot(window, "20-limit");
        press(root(window), t("apply"));
        waitFor("the server has it", () -> redis("CONFIG GET maxmemory").contains("67108864"), 10_000);
        Thread.sleep(500);
        shot(window, "21-applied");
        toTheMap();
    }

    /** Its password is in the words its container was started with: nobody is asked for it. */
    static void oneThatWantsAPassword() throws Exception {
        pressDrawnBy(root(window), "DataMap", "cache", "films");
        waitFor("it is open without a question", () -> words("StickNow").contains(t("what it is asked")) && words("StickMap").stream()
                .noneMatch(word -> word.startsWith("session:")), 15_000);
        check("no password was asked", at(() -> ScreenDriver.password(root(window))) == null);
        Thread.sleep(1_000);
        shot(window, "22-films");
        note("films: " + said("StickMap"));
        toTheMap();
    }

    static void theServersOwn() throws Exception {
        pressDrawn(root(window), "DataMap", "redis");
        waitFor("its keys", () -> words("StickMap").stream().anyMatch(word -> word.startsWith("greeting") || word.startsWith("figures:")), 15_000);
        Thread.sleep(500);
        shot(window, "23-host");
        note("host: " + said("StickMap"));
        press(root(window), t("new key"));
        waitFor("a card for it", () -> texts().contains(t("name")), 5_000);
        Thread.sleep(300);
        shot(window, "24-new-key");
        DatabasesOnServer.closeSheet();
        is("still the server's", on("redis-cli -p 6380 -a host-pass --no-auth-warning GET greeting").strip(), "hello");
        toTheMap();
    }
}
