package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ServerConnection;
import com.kubo.command.CommandService;
import com.kubo.github.GitService;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import com.kubo.services.ServiceControl;
import com.kubo.services.ServiceReader;
import com.kubo.ui.Attentive;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.apps.AppsWindow;
import com.kubo.ui.github.GitHubScope;
import com.kubo.ui.github.GitHubWindow;
import com.kubo.ui.github.RepoGlance;
import com.kubo.ui.look.Scenery;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;

/** The services screen in its own window. Reading systemd needs no root, so it opens at once and fills itself. */
public final class ServicesWindow {

    private final Stage stage = new Stage();
    private final ServicesScope scope;

    public ServicesWindow(ServerConnection connection, CommandService commands, RootSession rootSession) {
        Privilege privilege = rootSession == null ? null : rootSession.privilege();
        scope = new ServicesScope(new ServiceReader(connection, commands, privilege),
                new ServiceControl(connection, commands, privilege), connection, commands, rootSession);
        if (rootSession != null) {
            scope.setRoads(AppsWindow.roads(connection, commands, rootSession));
        }
        // The folder of a service is looked at in place; the github screen is a click further, and both offer to
        // restart the service once a pull is in.
        GitService git = new GitService(connection, commands, rootSession);
        scope.setOnCode((screen, folder, unit) -> {
            GitHubScope.FollowUp then = new GitHubScope.FollowUp(folder, t("restart") + " " + unit.shortName(),
                    () -> screen.restart(unit));
            screen.showCard(new RepoGlance(git, folder, new RepoGlance.Hands() {
                @Override
                public void openFull() {
                    GitHubWindow.openPath(connection, commands, rootSession, folder, then);
                }

                @Override
                public Runnable cloneHere() {
                    return () -> {
                        screen.hideCard();
                        GitHubWindow.cloneInto(connection, commands, rootSession, folder);
                    };
                }
            }, then, screen::hideCard));
        });
        StackPane root = new StackPane(scope);
        root.getStyleClass().add("scope-view");

        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(KuboWindow.install(stage, Scenery.behind(root)),
                Math.min(1400, screen.getWidth() - 32), Math.min(860, screen.getHeight() - 48), Color.web("#050508"));
        stage.setScene(scene);
        stage.setTitle("Kubo — " + t("services") + " — " + connection.target());
        com.kubo.session.Servers.bind(stage, com.kubo.session.Servers.of(connection), "services");
        stage.setMinWidth(Math.min(1040, screen.getWidth() - 32));
        stage.setMinHeight(Math.min(620, screen.getHeight() - 48));
        KuboWindow.maximize(stage);
        stage.setOnHidden(event -> scope.shutdown());
        scope.start();
    }

    /** Picks this service, with or without its ending, as soon as it was read. */
    public void prefer(String unit) {
        scope.prefer(unit);
    }

    public void show() {
        Attentive.bind(stage, ServicesScope.ATTENTION, scope::resume);
        stage.show();
        stage.toFront();
    }

    /** Whoever opened it forgets it then, and its drawings leave the memory with it. */
    public void whenClosed(Runnable then) {
        stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN, event -> then.run());
    }

    public boolean isShowing() {
        return stage.isShowing();
    }

    public void close() {
        stage.close();
    }
}
