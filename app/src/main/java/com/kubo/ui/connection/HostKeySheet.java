package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ssh.KnownHosts;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshConnection.Answer;
import com.kubo.connection.ssh.SshConnection.Change;
import com.kubo.connection.ssh.SshConnection.HostKey;
import com.kubo.ui.Sheet;
import javafx.application.Platform;
import javafx.scene.layout.HBox;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/** The same questions as {@link HostKeyPane}, in a window over a screen where a server is opened. */
final class HostKeySheet extends Sheet {

    private HostKeySheet(String title, String name, Consumer<Answer> answer) {
        super(title, () -> answer.accept(Answer.REFUSE));
        setPrefWidth(520);
        add(Sheet.name(name));
    }

    static HostKeySheet unknown(HostKey key, List<KnownHosts.Kept> others, Consumer<Answer> answer) {
        return filled(new HostKeySheet(t("unknown server"), key.host(), answer), new HostKeyTalk(key, others), t("trust it"), false,
                t("reject"), answer);
    }

    static HostKeySheet changed(Change change, Consumer<Answer> answer) {
        HostKeySheet its = filled(new HostKeySheet(t("the server's key changed"), change.shown().host(), answer), new HostKeyTalk(change),
                t("accept the new key"), true, t("refuse"), answer);
        its.danger(true);
        return its;
    }

    private static HostKeySheet filled(HostKeySheet its, HostKeyTalk talk, String yes, boolean careful, String no, Consumer<Answer> answer) {
        its.add(talk);
        if (talk.inSsh() != null) {
            its.add(talk.inSsh());
        }
        HBox buttons = new HBox(18);
        buttons.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
        buttons.getChildren().addAll(HostKeyPane.choices(talk, yes, careful, no, answer));
        its.add(buttons);
        return its;
    }

    /**
     * Asks in a window. Called on the opening's thread, which waits for the answer.
     *
     * @param over true once there is nobody left to ask
     */
    static SshConnection.HostKeyPrompt asking(Reaching.Place place, BooleanSupplier over) {
        return new SshConnection.HostKeyPrompt() {
            @Override
            public boolean trust(HostKey key) {
                List<KnownHosts.Kept> others = KnownHosts.standard().others(key);
                return ask(place, over, answer -> unknown(key, others, answer)) != Answer.REFUSE;
            }

            @Override
            public Answer changed(Change change) {
                return ask(place, over, answer -> HostKeySheet.changed(change, answer));
            }
        };
    }

    private static Answer ask(Reaching.Place place, BooleanSupplier over, Function<Consumer<Answer>, HostKeySheet> sheet) {
        if (over.getAsBoolean()) {
            return Answer.REFUSE;
        }
        CompletableFuture<Answer> decision = new CompletableFuture<>();
        Platform.runLater(() -> {
            place.show(sheet.apply(decision::complete));
            decision.whenComplete((answer, problem) -> Platform.runLater(place::hide));
        });
        try {
            return decision.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Answer.REFUSE;
        } catch (ExecutionException e) {
            return Answer.REFUSE;
        }
    }
}
