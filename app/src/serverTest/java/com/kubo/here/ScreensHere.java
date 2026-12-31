package com.kubo.here;

import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.command.CommandEntry;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.files.ScreenDriver;
import com.kubo.ui.look.Scenery;
import com.kubo.ui.scope.ServerDeck;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * Every screen opened on the computer this runs on, with what it is asked and could not answer. It only looks: nothing
 * of this computer is changed, and no right is asked for. ./gradlew hereScreens; pictures in build/reports/here-screens.
 */
public final class ScreensHere {

    private static final List<String> SCREENS = List.of("health", "files", "services", "apps", "tasks", "users", "network", "docker", "databases",
            "github", "keys", "servers", "packages", "logs", "processes", "top", "hardware");

    private ScreensHere() {
    }

    public static void main(String[] args) throws Exception {
        Path report = Path.of(args[0]);
        ScreenDriver.reportInto(report);
        List<String> wanted = args.length > 1 && !args[1].isBlank() && !args[1].equals("all") ? List.of(args[1].split(",")) : SCREENS;
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        Stage main = null;
        try {
            HereConnection connection = HereConnection.open();
            Stage stage = fx(() -> {
                Stage one = new Stage();
                KuboWindow window = KuboWindow.install(one, new StackPane());
                Scene scene = new Scene(window, 1365, 767, Color.web("#0a0a0f"));
                one.setScene(scene);
                ServerDeck deck = new ServerDeck(one, () -> { });
                window.setContent(Scenery.behind(deck));
                one.show();
                deck.start(connection);
                return one;
            });
            main = stage;
            Server server = Servers.first();
            check("it is this computer", server.computer() && server == Servers.computer());
            waitFor("the tiles of the computer", () -> ScreenDriver.find(ScreenDriver.root(stage), "HomeMap") != null, 30_000);
            shot(stage, "00-opens");
            Thread.sleep(6000);
            shot(stage, "01-page");
            for (String screen : wanted) {
                List<Window> before = fx(() -> List.copyOf(Window.getWindows()));
                act(() -> server.openScreen(screen));
                long end = System.currentTimeMillis() + 9_000;
                while (System.currentTimeMillis() < end && fx(() -> Window.getWindows().stream().noneMatch(one -> !before.contains(one)))) {
                    Thread.sleep(100);
                }
                Thread.sleep(Long.getLong("kubo.settle", 6500));
                Stage own = fx(() -> Window.getWindows().stream().filter(one -> !before.contains(one) && one instanceof Stage).map(Stage.class::cast)
                        .findFirst().orElse(stage));
                shot(own, "10-" + screen);
                if (own != stage) {
                    act(own::close);
                }
            }
            StringBuilder all = new StringBuilder();
            for (CommandEntry entry : server.commands().getHistory()) {
                boolean odd = !entry.ran() || entry.error().contains("not found") || entry.duration().toMillis() > 3000;
                all.append(odd ? "ODD " : "ok  ").append('[').append(entry.exitCode()).append(", ").append(entry.duration().toMillis()).append(" ms] ")
                        .append(entry.command(), 0, Math.min(entry.command().length(), odd ? 400 : 120)).append('\n');
                if (!entry.error().isBlank()) {
                    all.append("      !! ").append(entry.error().strip().replace("\n", "\n      !! "), 0,
                            Math.min(600, entry.error().strip().replace("\n", "\n      !! ").length())).append('\n');
                }
            }
            Files.writeString(report.resolve("asked.txt"), all);
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
            if (main != null) {
                shot(main, "99-broke");
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }
}
