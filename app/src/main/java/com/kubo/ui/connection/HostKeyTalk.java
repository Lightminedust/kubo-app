package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ssh.KnownHosts;
import com.kubo.connection.ssh.KnownHosts.Compared;
import com.kubo.connection.ssh.SshConnection.Answer;
import com.kubo.connection.ssh.SshConnection.Change;
import com.kubo.connection.ssh.SshConnection.HostKey;
import com.kubo.i18n.Words;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * What is told of the key a server shows: the picture OpenSSH draws of it, beside the one it is known by when that is another, where
 * that one is written, who else has it, and a place to put what the server's own console says of it.
 */
final class HostKeyTalk extends VBox {

    private final HostKey shown;
    private final Sheet.Check inSsh;
    private final Label verdict = Sheet.quiet("");
    private final TextField field = new TextField();
    private final StackPane art = new StackPane();
    private final Color colour;
    private final double cell;
    private Compared compared = Compared.NOTHING;
    private Runnable onCompared = () -> { };

    /** One that was never seen. */
    HostKeyTalk(HostKey key, List<KnownHosts.Kept> others) {
        this(key, others, null, MapSigns.AMBER, 11);
    }

    /** One that shows another key than the ones it is known by. */
    HostKeyTalk(Change change) {
        this(change.shown(), change.others(), change, FineSigns.FAULT, 7);
    }

    private HostKeyTalk(HostKey key, List<KnownHosts.Kept> others, Change change, Color colour, double cell) {
        super(11);
        this.shown = key;
        this.colour = colour;
        this.cell = cell;
        this.inSsh = change != null && change.inSsh() ? new Sheet.Check(t("in ~/.ssh/known_hosts too"), "", true, on -> { }) : null;
        art.setAlignment(Pos.CENTER_LEFT);
        art.getChildren().setAll(KeyArt.picture(key.fingerprint(), colour, cell));
        if (change == null) {
            getChildren().addAll(art, print(key, "", ""));
        } else {
            KnownHosts.Kept before = before(change);
            getChildren().addAll(new HBox(8, KeyArt.picture(before.key().fingerprint(), MapSigns.GREEN, cell), art),
                    print(before.key(), t("known") + " · " + where(before), "good"), print(key, t("shown now"), "bad"),
                    Sheet.quiet(t("reinstalled, or another machine answers in its place. nothing was sent to it.")));
        }
        if (!others.isEmpty()) {
            // Its names, as many as there is a use for.
            List<KnownHosts.Kept> named = others.stream().filter(one -> !one.key().host().isEmpty()).toList();
            KnownHosts.Kept first = named.isEmpty() ? others.get(0) : named.get(0);
            String name = named.isEmpty() ? t("a hidden name") : first.key().host();
            Label same = Sheet.quiet(t("this key is known here as {0}", name) + (others.size() > 1 ? " + " + (others.size() - 1) : "")
                    + " ·\u00a0" + where(first));
            getChildren().add(Sheet.tone(same, change == null ? "good" : "warn"));
        }
        getChildren().add(new VBox(6, command(key), compare()));
    }

    /** Of the keys it is known by, the one of the same sort. */
    private static KnownHosts.Kept before(Change change) {
        return change.known().stream().filter(one -> one.key().algorithm().equals(change.shown().algorithm())).findFirst()
                .orElse(change.known().get(0));
    }

    /** Where a key is written: Kubo's own words, or the line of a file of ssh. */
    static String where(KnownHosts.Kept one) {
        return !one.own() ? one.place() : one.since() == null ? "kubo"
                : "kubo · " + one.since().format(DateTimeFormatter.ofPattern("d MMM yyyy", Words.french() ? Locale.FRENCH : Locale.ENGLISH));
    }

    /** Whether ssh is told too: shown beside the answers, never out of sight. Null when its file knows nothing of the server. */
    Sheet.Check inSsh() {
        return inSsh;
    }

    /** What accepting it means, by what is ticked. */
    Answer accepted() {
        return inSsh != null && inSsh.on() ? Answer.ACCEPT_EVERYWHERE : Answer.ACCEPT;
    }

    Compared compared() {
        return compared;
    }

    /** Told each time what was typed says something else of the key. */
    void setOnCompared(Runnable onCompared) {
        this.onCompared = onCompared;
    }

    void typeForPreview(String words) {
        field.setText(words);
    }

    /** What the server's console says, put beside what it shows from here. */
    private HBox compare() {
        field.getStyleClass().add("kfield");
        field.setPromptText(t("what it says there: {0}", "SHA256:…"));
        field.setId("compared");
        HBox.setHgrow(field, Priority.ALWAYS);
        verdict.setWrapText(false);
        verdict.setMinWidth(USE_PREF_SIZE);
        field.textProperty().addListener((observable, before, now) -> {
            Compared its = KnownHosts.compare(shown, now);
            verdict.setText(switch (its) {
                case SAME -> t("the same key");
                case OTHER -> t("not its key");
                case NOTHING -> "";
            });
            Sheet.tone(verdict, its == Compared.SAME ? "good" : "bad");
            Sheet.show(verdict, its != Compared.NOTHING);
            if (its != compared) {
                compared = its;
                art.getChildren().setAll(KeyArt.picture(shown.fingerprint(), its == Compared.SAME ? MapSigns.GREEN : colour, cell));
                onCompared.run();
            }
        });
        Sheet.show(verdict, false);
        HBox line = new HBox(12, field, verdict);
        line.setAlignment(Pos.CENTER_LEFT);
        return line;
    }

    /** Its fingerprint, that can be marked and copied. */
    private static VBox print(HostKey key, String said, String tone) {
        String whole = key.fingerprint();
        String sort = whole.contains(":") ? whole.substring(0, whole.indexOf(':')) : "";
        HBox names = new HBox(12, Sheet.quiet(key.algorithm() + (said.isEmpty() && !sort.isEmpty() ? " · " + sort : "")));
        if (!said.isEmpty()) {
            Label its = Sheet.tone(Sheet.quiet(said), tone);
            its.setWrapText(false);
            names.getChildren().add(its);
        }
        if (!"good".equals(tone)) {
            names.getChildren().add(copy(whole));
        }
        names.setAlignment(Pos.CENTER_LEFT);
        return new VBox(2, names, read(sort.isEmpty() ? whole : whole.substring(sort.length() + 1)));
    }

    private static TextField read(String words) {
        TextField field = new TextField(words);
        field.setEditable(false);
        field.getStyleClass().add("way-print");
        HBox.setHgrow(field, Priority.ALWAYS);
        return field;
    }

    private static Button copy(String words) {
        Button copy = Sheet.link(t("copy"), () -> { });
        copy.setOnAction(event -> {
            AccessPane.copy(words);
            copy.setText(t("copied"));
        });
        return copy;
    }

    /** What shows the same picture on the server. */
    private static VBox command(HostKey key) {
        String algorithm = key.algorithm();
        String file = algorithm.contains("ed25519") ? "ed25519" : algorithm.startsWith("ecdsa") ? "ecdsa" : "rsa";
        String words = "ssh-keygen -lvf /etc/ssh/ssh_host_" + file + "_key.pub";
        HBox names = new HBox(12, Sheet.quiet(t("the same, on the server")), copy(words));
        names.setAlignment(Pos.CENTER_LEFT);
        return new VBox(2, names, read(words));
    }
}
