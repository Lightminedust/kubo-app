package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.model.files.KeyMaterial;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A key or certificate file shown for what it holds. A certificate is its lifetime drawn as a line with today on
 * it, the names it covers and who signed it; a chain is drawn link by link up to its authority. A private key says
 * its kind and whether a passphrase guards it, never its secret. SSH keys are one line each, with their
 * fingerprint and what is wrong with them.
 */
public final class KeyFileView extends VBox {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ROOT)
            .withZone(ZoneId.systemDefault());

    private KeyFileView(String word, String summary, List<Node> blocks) {
        super(12);
        getStyleClass().add("jv-view");
        setMinSize(0, 0);
        Label said = new Label(summary);
        said.getStyleClass().add("home-muted");
        HBox tools = new HBox(10, KuboCard.pill(word, KuboCard.CYAN), said);
        tools.setAlignment(Pos.CENTER_LEFT);
        VBox body = new VBox(14);
        body.getChildren().setAll(blocks);
        body.setPadding(new Insets(4, 4, 12, 2));
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("track-scroll");
        scroll.setMinHeight(0);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().addAll(tools, scroll);
    }

    /** A PEM file: certificates, keys, requests. */
    public static KeyFileView pem(String text) {
        List<KeyMaterial.Item> items = KeyMaterial.pem(text);
        List<Node> blocks = new ArrayList<>();
        Instant now = Instant.now();
        long certificates = items.stream().filter(KeyMaterial.Cert.class::isInstance).count();
        int index = 0;
        for (KeyMaterial.Item item : items) {
            if (item instanceof KeyMaterial.Cert cert) {
                // In a chain the first is the site's own, each next one signed it.
                if (index > 0 && certificates > 1) {
                    blocks.add(chainLink(cert));
                }
                blocks.add(certificate(cert, now, certificates > 1 ? index == 0 ? t("this site")
                        : cert.authority() ? t("authority") : t("in the chain") : null));
                index++;
            } else if (item instanceof KeyMaterial.PrivateKey key) {
                blocks.add(privateKey(key));
            } else if (item instanceof KeyMaterial.Request) {
                blocks.add(KuboCard.block(KuboCard.GREY, head(t("request"), t("a certificate not yet signed"),
                        KuboCard.GREY)));
            } else if (item instanceof KeyMaterial.Unknown unknown) {
                blocks.add(KuboCard.block(KuboCard.GREY, head(unknown.label(), unknown.why().isEmpty()
                        ? t("not read") : Parts.lower(unknown.why()), KuboCard.GREY)));
            }
        }
        if (blocks.isEmpty()) {
            blocks.add(Parts.empty(Glyph.Kind.KEY, KuboCard.GREY, t("nothing readable in it"), ""));
        }
        List<String> said = new ArrayList<>();
        if (certificates > 0) {
            said.add(certificates == 1 ? t("1 certificate") : t("{0} certificates", certificates));
        }
        long keys = items.stream().filter(KeyMaterial.PrivateKey.class::isInstance).count();
        if (keys > 0) {
            said.add(keys == 1 ? t("1 private key") : t("{0} private keys", keys));
        }
        return new KeyFileView(certificates > 0 ? t("certificate") : keys > 0 ? t("private key") : "pem",
                String.join("  ·  ", said), blocks);
    }

    /** An authorized_keys, known_hosts or .pub file. */
    public static KeyFileView ssh(String text, String fileName) {
        List<KeyMaterial.SshKey> keys = KeyMaterial.sshLines(text);
        boolean known = fileName != null && fileName.startsWith("known_hosts");
        List<Node> blocks = new ArrayList<>();
        for (KeyMaterial.SshKey key : keys) {
            blocks.add(sshKey(key, known));
        }
        if (blocks.isEmpty()) {
            blocks.add(Parts.empty(Glyph.Kind.KEY, KuboCard.GREY, t("no key in it"), ""));
        }
        long weak = keys.stream().filter(key -> !weakness(key).isEmpty()).count();
        String summary = (keys.size() == 1 ? t("1 key") : t("{0} keys", keys.size()))
                + (weak == 0 ? "" : "  ·  " + (weak == 1 ? t("1 weak") : t("{0} weak", weak)));
        return new KeyFileView(known ? t("known hosts") : t("ssh keys"), summary, blocks);
    }

    // A certificate

    private static Node certificate(KeyMaterial.Cert cert, Instant now, String role) {
        long days = cert.daysLeft(now);
        Color tone = days < 0 ? KuboCard.RED : days < com.kubo.model.network.Certificate.SOON_DAYS ? KuboCard.AMBER
                : KuboCard.GREEN;
        String state = days < 0 ? t("expired {0} days ago", -days) : days == 0 ? t("expires today")
                : days == 1 ? t("1 day left") : t("{0} days left", days);
        VBox block = KuboCard.block(tone, head(cert.subject(), role == null ? state : role + "  ·  " + state, tone));
        block.getChildren().add(lifetime(cert, now, tone));
        if (cert.names().size() > 1 || cert.names().size() == 1 && !cert.names().get(0).equals(cert.subject())) {
            FlowPane names = new FlowPane(6, 6);
            for (String name : cert.names()) {
                names.getChildren().add(KuboCard.mono(name));
            }
            block.getChildren().add(names);
        }
        FlowPane facts = new FlowPane(8, 6);
        facts.getChildren().addAll(KuboCard.fact(t("signed by"), cert.selfSigned() ? t("itself") : cert.issuer()),
                KuboCard.fact(t("key"), cert.keyKind()),
                KuboCard.fact(t("signature"), cert.signature().toLowerCase(Locale.ROOT)));
        if (cert.authority()) {
            facts.getChildren().add(KuboCard.pill(t("may sign others"), KuboCard.VIOLET));
        }
        if (cert.selfSigned() && !cert.authority()) {
            facts.getChildren().add(KuboCard.pill(t("self-signed"), KuboCard.AMBER));
        }
        block.getChildren().add(facts);
        Label fingerprint = new Label("sha256  " + cert.fingerprint());
        fingerprint.getStyleClass().add("jv-count");
        fingerprint.setWrapText(true);
        fingerprint.setMinHeight(Region.USE_PREF_SIZE);
        block.getChildren().add(fingerprint);
        return block;
    }

    /** From the day it starts to the day it ends, today marked on it. */
    private static Node lifetime(KeyMaterial.Cert cert, Instant now, Color tone) {
        double width = 520;
        Canvas canvas = new Canvas(width, 44);
        GraphicsContext g = canvas.getGraphicsContext2D();
        double left = 6;
        double right = width - 6;
        double y = 16;
        long span = Math.max(1, cert.notAfter().getEpochSecond() - cert.notBefore().getEpochSecond());
        double share = (now.getEpochSecond() - cert.notBefore().getEpochSecond()) / (double) span;
        double at = left + Math.max(0, Math.min(1, share)) * (right - left);
        g.setLineWidth(1);
        g.setStroke(Color.web("#3a3a4a"));
        g.strokeLine(left, y, right, y);
        g.setStroke(KuboCard.terminal(tone));
        g.strokeLine(left, y, at, y);
        g.strokeLine(left, y - 4, left, y + 4);
        g.setStroke(Color.web("#5c5e72"));
        g.strokeLine(right, y - 4, right, y + 4);
        g.setFill(KuboCard.terminal(tone));
        g.fillOval(at - 3, y - 3, 6, 6);
        g.setFont(Font.font("Consolas", 10.5));
        g.setFill(Color.web("#77798e"));
        g.fillText(DAY.format(cert.notBefore()), left, y + 20);
        String end = DAY.format(cert.notAfter());
        g.fillText(end, right - end.length() * 5.9, y + 20);
        g.setFill(Color.web("#d8d8e2"));
        String today = t("today");
        double textAt = Math.max(left + 90, Math.min(right - 120, at - today.length() * 3));
        if (share > 0 && share < 1) {
            g.fillText(today, textAt, y - 7);
        }
        return canvas;
    }

    private static Node chainLink(KeyMaterial.Cert issuer) {
        Label line = new Label("│  " + t("signed by"));
        line.getStyleClass().add("jv-count");
        line.setPadding(new Insets(-8, 0, -8, 14));
        return line;
    }

    // Keys

    private static Node privateKey(KeyMaterial.PrivateKey key) {
        Color tone = key.encrypted() ? KuboCard.GREEN : KuboCard.AMBER;
        VBox block = KuboCard.block(tone, head(t("private key"), key.kind().replace("ssh-", "").toLowerCase(Locale.ROOT)
                + "  ·  " + (key.encrypted() ? t("passphrase") : t("no passphrase")), tone));
        Label hidden = new Label("•••• •••• •••• ••••");
        hidden.getStyleClass().add("jv-count");
        block.getChildren().add(hidden);
        return block;
    }

    private static Node sshKey(KeyMaterial.SshKey key, boolean known) {
        String weakness = weakness(key);
        Color tone = weakness.isEmpty() ? KuboCard.GREEN : KuboCard.RED;
        String kind = key.type().replace("ssh-", "").replace("-sha2-nistp", " p").replace("@openssh.com", "")
                + (key.bits() > 0 && (key.type().equals("ssh-rsa") || key.type().equals("ssh-dss")) ? " " + key.bits()
                : "");
        String name = known ? key.hosts() : key.comment().isBlank() ? kind : key.comment();
        VBox block = KuboCard.block(tone, head(name, weakness.isEmpty() ? kind : kind + "  ·  " + weakness, tone));
        Label fingerprint = new Label(key.fingerprint());
        fingerprint.getStyleClass().add("jv-count");
        block.getChildren().add(fingerprint);
        if (!key.options().isBlank()) {
            FlowPane options = new FlowPane(6, 6);
            options.getChildren().add(KuboCard.pill(known ? key.options() : t("limited"), KuboCard.VIOLET));
            if (!known) {
                options.getChildren().add(KuboCard.mono(key.options().length() > 120
                        ? key.options().substring(0, 119) + "…" : key.options()));
            }
            block.getChildren().add(options);
        }
        if (known && !key.comment().isBlank()) {
            block.getChildren().add(KuboCard.line(key.comment()));
        }
        return block;
    }

    /** What is wrong with a key, in two words; empty when nothing is. */
    static String weakness(KeyMaterial.SshKey key) {
        if (key.type().equals("ssh-dss")) {
            return t("dsa, refused by openssh");
        }
        if (key.type().equals("ssh-rsa") && key.bits() > 0 && key.bits() < 2048) {
            return t("too short");
        }
        return "";
    }

    private static Node head(String name, String state, Color tone) {
        Label title = new Label(name);
        title.getStyleClass().add("jv-key");
        title.setStyle("-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(KuboCard.GREEN)) + "; -fx-font-weight: bold;");
        title.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label said = new Label(state);
        said.getStyleClass().add("jv-count");
        said.setStyle("-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(tone)) + ";");
        said.setMinWidth(Region.USE_PREF_SIZE);
        HBox head = new HBox(10, title, gap, said);
        head.setAlignment(Pos.CENTER_LEFT);
        return head;
    }
}
