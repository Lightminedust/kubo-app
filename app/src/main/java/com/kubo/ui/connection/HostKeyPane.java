package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ssh.KnownHosts;
import com.kubo.connection.ssh.KnownHosts.Compared;
import com.kubo.connection.ssh.SshConnection.Answer;
import com.kubo.connection.ssh.SshConnection.Change;
import com.kubo.connection.ssh.SshConnection.HostKey;
import com.kubo.ui.Sheet;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Consumer;

/**
 * A server that shows a key nobody trusted yet, or another one than the key it is known by, and what to do about it: beside the map on
 * the page that connects, or in a window over any other screen.
 */
final class HostKeyPane extends VBox {

    private final VBox body = new VBox(11);
    private final ScrollPane scroll = new ScrollPane(body);
    private final HBox also = new HBox();
    private final HBox buttons = new HBox(18);
    private HostKeyTalk talk;

    HostKeyPane() {
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("bench-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        body.setPadding(new Insets(2, 10, 8, 0));
        buttons.setAlignment(Pos.CENTER_RIGHT);
        VBox foot = new VBox(12, also, buttons);
        foot.getStyleClass().add("bench-foot");
        foot.setMinHeight(USE_PREF_SIZE);
        getChildren().setAll(scroll, foot);
        setMinHeight(0);
    }

    /** One that was never seen. @param others the servers known by the same key */
    void unknown(HostKey key, List<KnownHosts.Kept> others, Consumer<Answer> answer) {
        HostKeyTalk its = new HostKeyTalk(key, others);
        show(t("unknown server"), "warn", key.host(), its);
        choices(its, t("trust it"), false, t("reject"), answer).forEach(buttons.getChildren()::add);
    }

    /** One that shows another key than the ones it is known by. */
    void changed(Change change, Consumer<Answer> answer) {
        HostKeyTalk its = new HostKeyTalk(change);
        show(t("the server's key changed"), "bad", change.shown().host(), its);
        choices(its, t("accept the new key"), true, t("refuse"), answer).forEach(buttons.getChildren()::add);
    }

    private void show(String title, String tone, String name, HostKeyTalk its) {
        talk = its;
        buttons.getChildren().clear();
        also.getChildren().setAll(its.inSsh() == null ? List.of() : List.of(its.inSsh()));
        Sheet.show(also, its.inSsh() != null);
        body.getChildren().setAll(title(title, tone), Sheet.name(name), its);
        scroll.setVvalue(0);
    }

    HostKeyTalk talkForPreview() {
        return talk;
    }

    void downForPreview() {
        applyCss();
        layout();
        scroll.setVvalue(1);
    }

    /**
     * The two answers, the one that says yes first. A key that changed is refused by default, until what the server itself says shows it
     * is the right one; and one that is not what the server says cannot be accepted.
     */
    static List<Button> choices(HostKeyTalk talk, String yes, boolean careful, String no, Consumer<Answer> answer) {
        Button accept = new Button(yes);
        Button refuse = new Button(no);
        accept.setOnAction(event -> answer.accept(talk.accepted()));
        refuse.setOnAction(event -> answer.accept(Answer.REFUSE));
        Runnable dress = () -> {
            boolean sure = talk.compared() == Compared.SAME;
            boolean wrong = talk.compared() == Compared.OTHER;
            accept.setDisable(wrong);
            boolean lead = !wrong && (sure || !careful);
            dress(accept, lead, careful && !sure);
            dress(refuse, !lead, false);
        };
        talk.setOnCompared(dress);
        dress.run();
        return careful ? List.of(accept, refuse) : List.of(refuse, accept);
    }

    private static void dress(Button button, boolean lead, boolean danger) {
        button.setMnemonicParsing(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        if (lead) {
            button.getStyleClass().setAll("button", "kprimary", "bench-apply");
        } else if (danger) {
            button.getStyleClass().setAll("button", "page-link", "page-link-danger");
        } else {
            button.getStyleClass().setAll("button", "page-link");
        }
    }

    private static Label title(String words, String tone) {
        Label title = new Label(words);
        title.getStyleClass().add("way-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);
        return Sheet.tone(title, tone);
    }
}
