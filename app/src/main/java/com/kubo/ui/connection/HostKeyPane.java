package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ssh.SshConnection;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.Locale;

/**
 * A server that shows a key nobody trusted yet, or another one than the key it is known by: the picture OpenSSH draws of it, to hold next
 * to the one the server's own console shows, and what to do about it.
 */
final class HostKeyPane extends VBox {

    private final VBox body = new VBox(12);
    private final HBox buttons = new HBox(18);

    HostKeyPane() {
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("bench-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        body.setPadding(new Insets(2, 10, 8, 0));
        buttons.setAlignment(Pos.CENTER_RIGHT);
        buttons.getStyleClass().add("bench-foot");
        buttons.setMinHeight(USE_PREF_SIZE);
        getChildren().setAll(scroll, buttons);
        setMinHeight(0);
    }

    /** One that was never seen. */
    void unknown(SshConnection.HostKey key, Runnable trust, Runnable reject) {
        body.getChildren().setAll(title(t("unknown server"), "warn"), Sheet.name(key.host()), picture(key, "", MapSigns.AMBER, 11), print(key),
                command(key));
        foot(Sheet.link(t("reject"), reject), strong(t("trust it"), trust));
    }

    /**
     * One that shows another key than the one it is known by.
     *
     * @param known the one it is known by, or null when that could not be read
     * @param shown the one it shows now, or null
     */
    void changed(String name, SshConnection.HostKey known, SshConnection.HostKey shown, Runnable forget, Runnable keep) {
        HBox both = new HBox(10);
        if (known != null) {
            both.getChildren().add(picture(known, t("known"), MapSigns.GREEN, 7.5));
        }
        if (shown != null) {
            both.getChildren().add(picture(shown, t("shown now"), FineSigns.FAULT, 7.5));
        }
        body.getChildren().setAll(title(t("the server's key changed"), "bad"), Sheet.name(name), both);
        if (shown != null) {
            body.getChildren().addAll(print(shown), command(shown));
        }
        Label why = Sheet.quiet(t("reinstalled? forget the old key. otherwise someone may be in between."));
        body.getChildren().add(why);
        Button drop = Sheet.link(t("forget the old key"), forget);
        drop.getStyleClass().add("page-link-danger");
        foot(drop, strong(t("keep refusing"), keep));
    }

    /** While what was asked is done. */
    void still(boolean on) {
        buttons.setDisable(on);
    }

    private void foot(Node... all) {
        buttons.setDisable(false);
        buttons.getChildren().setAll(all);
    }

    private static Label title(String words, String tone) {
        Label title = new Label(words);
        title.getStyleClass().add("way-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);
        return Sheet.tone(title, tone);
    }

    private static VBox picture(SshConnection.HostKey key, String name, Color colour, double cell) {
        Canvas art = KeyArt.picture(key.fingerprint(), colour, cell);
        VBox its = new VBox(6, art);
        if (!name.isEmpty()) {
            its.getChildren().add(Sheet.quiet(name));
        }
        return its;
    }

    /** Its fingerprint, that can be marked and copied. */
    private static VBox print(SshConnection.HostKey key) {
        String whole = key.fingerprint();
        String sort = whole.contains(":") ? whole.substring(0, whole.indexOf(':')) : "";
        HBox names = new HBox(12, Sheet.quiet(key.algorithm().toLowerCase(Locale.ROOT) + (sort.isEmpty() ? "" : " · " + sort)), copy(whole));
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
    private static VBox command(SshConnection.HostKey key) {
        String algorithm = key.algorithm();
        String file = algorithm.contains("ed25519") ? "ed25519" : algorithm.startsWith("ecdsa") ? "ecdsa" : "rsa";
        String words = "ssh-keygen -lvf /etc/ssh/ssh_host_" + file + "_key.pub";
        HBox names = new HBox(12, Sheet.quiet(t("the same, on the server")), copy(words));
        names.setAlignment(Pos.CENTER_LEFT);
        return new VBox(2, names, read(words));
    }

    private static Button strong(String words, Runnable act) {
        Button its = new Button(words);
        its.getStyleClass().addAll("kprimary", "bench-apply");
        its.setMinWidth(USE_PREF_SIZE);
        its.setOnAction(event -> act.run());
        return its;
    }
}
