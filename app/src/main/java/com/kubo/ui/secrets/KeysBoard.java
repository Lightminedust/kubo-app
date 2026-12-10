package com.kubo.ui.secrets;

import static com.kubo.i18n.Words.t;

import com.kubo.model.secrets.Secrets;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.Tile;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The map of who holds which secret and what it opens, the one picked beside it, and who commits as whom under
 * that: the keys screen's body, also shown in the GitHub screen for GitHub's keys and tokens alone.
 */
public final class KeysBoard extends HBox {

    /** What the board can open elsewhere, and the one fix it offers. */
    public interface Hands {
        /** The file manager, at this path. */
        void reveal(String path, boolean folder);

        /** The file, to read it. */
        void read(String path);

        /** The GitHub screen, on the repository in this folder. */
        void repository(String path);

        /** Takes the rights of the group and of everyone off this file. */
        void restrict(String path);
    }

    private final Hands hands;
    private final KeysMap map = new KeysMap(this::pick);
    private final VBox mapBox = new VBox(10);
    private final VBox detail = new VBox(10);
    private final VBox identities = new VBox(8);

    private Secrets read;
    private List<Secrets.Secret> shown = List.of();
    private Secrets.Secret picked;
    private boolean reading;
    private String noneWords = "";

    /**
     * @param mapTitle what the map's tile is called
     */
    public KeysBoard(Hands hands, String mapTitle) {
        super(18);
        this.hands = hands;
        ScrollPane mapScroll = new ScrollPane(mapBox);
        mapScroll.getStyleClass().add("track-scroll");
        mapScroll.setFitToWidth(true);
        mapScroll.setMinHeight(0);
        mapBox.setPadding(new Insets(6, 8, 10, 4));
        Tile mapTile = new Tile(mapTitle, mapScroll).accent("tile-cyan");
        mapTile.setMinWidth(420);
        HBox.setHgrow(mapTile, Priority.ALWAYS);

        detail.setMinWidth(0);
        ScrollPane detailScroll = new ScrollPane(detail);
        detailScroll.setFitToWidth(true);
        detailScroll.getStyleClass().add("track-scroll");
        detailScroll.setMinHeight(0);
        Tile detailTile = new Tile(t("picked"), detailScroll).accent("tile-violet");
        VBox.setVgrow(detailTile, Priority.ALWAYS);
        ScrollPane identityScroll = new ScrollPane(identities);
        identityScroll.setFitToWidth(true);
        identityScroll.getStyleClass().add("track-scroll");
        identityScroll.setMinHeight(0);
        Tile identityTile = new Tile(t("who commits as whom"), identityScroll).accent("tile-amber");
        identityTile.setMinHeight(150);
        identityTile.setPrefHeight(190);
        VBox right = new VBox(18, detailTile, identityTile);
        right.setMinWidth(340);
        right.setPrefWidth(460);
        right.setMaxWidth(540);
        getChildren().addAll(mapTile, right);
        setMinHeight(0);
        draw();
    }

    /**
     * Shows a scan, or the wait for one.
     *
     * @param secrets the ones to draw, already filtered
     * @param none    what to say when the scan found none of them
     */
    public void show(Secrets found, List<Secrets.Secret> secrets, boolean stillReading, String none) {
        read = found;
        shown = secrets == null ? List.of() : secrets;
        reading = stillReading;
        noneWords = none == null ? "" : none;
        if (picked != null) {
            Secrets.Secret was = picked;
            picked = shown.stream().filter(one -> one.path().equals(was.path()) && one.name().equals(was.name()))
                    .findFirst().orElse(null);
        }
        draw();
    }

    /** Picks the secret of this name, for the previews. */
    public void pick(String name) {
        picked = shown.stream().filter(one -> one.name().equals(name)).findFirst().orElse(null);
        draw();
    }

    private void draw() {
        drawMap();
        drawDetail();
        drawIdentities();
    }

    private void drawMap() {
        mapBox.getChildren().clear();
        if (read == null) {
            mapBox.getChildren().add(reading ? com.kubo.ui.Pulse.waiting(t("looking for keys")) : Parts.muted(""));
            return;
        }
        if (shown.isEmpty()) {
            mapBox.getChildren().add(Parts.empty(Glyph.Kind.KEY, KuboCard.GREY, noneWords, ""));
            return;
        }
        map.show(shown, picked);
        mapBox.getChildren().add(map);
    }

    private void pick(Secrets.Secret secret) {
        picked = secret == picked ? null : secret;
        drawMap();
        drawDetail();
    }

    private void drawDetail() {
        detail.getChildren().clear();
        Secrets.Secret secret = picked;
        if (secret == null) {
            detail.getChildren().add(Parts.muted(read == null || shown.isEmpty() ? "" : t("pick a secret on the map")));
            return;
        }
        String state = secret.flags().isEmpty() ? t("well kept") : t(secret.flags().get(0));
        HBox head = Parts.head(KeysMap.colour(secret.tone()), secret.name(), state);
        head.setPadding(Insets.EMPTY);
        detail.getChildren().add(head);

        Label path = KuboCard.mono(secret.path());
        path.setWrapText(true);
        path.setMinHeight(Region.USE_PREF_SIZE);
        boolean folder = secret.kind() == Secrets.Kind.REMOTE || secret.kind() == Secrets.Kind.CERTIFICATE
                || secret.kind() == Secrets.Kind.GPG;
        Button files = KuboCard.smallQuiet(t("files"), () -> hands.reveal(secret.path(), folder));
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox where = new HBox(10, path, gap, files);
        where.setAlignment(Pos.CENTER_LEFT);
        detail.getChildren().add(where);

        FlowPane facts = new FlowPane(8, 6);
        facts.getChildren().add(KuboCard.fact(t("what"), t(secret.kind().word())));
        facts.getChildren().add(KuboCard.fact(t("held by"), secret.owner().equals("*") ? t("everyone")
                : secret.owner()));
        if (!secret.opens().isBlank()) {
            facts.getChildren().add(KuboCard.fact(t("opens"), KeysMap.place(secret.opens())));
        }
        if (!secret.mode().isBlank()) {
            facts.getChildren().add(KuboCard.fact(t("mode"), secret.mode()));
        }
        for (Map.Entry<String, String> fact : secret.facts().entrySet()) {
            facts.getChildren().add(KuboCard.fact(t(fact.getKey()), fact.getValue().length() > 60
                    ? fact.getValue().substring(0, 59) + "…" : t(fact.getValue())));
        }
        detail.getChildren().add(facts);

        for (String flag : secret.flags()) {
            detail.getChildren().add(flagRow(secret, flag));
        }
        List<Node> verbs = new ArrayList<>();
        if (secret.kind() == Secrets.Kind.REMOTE) {
            verbs.add(KuboCard.small(t("its repository"), () -> hands.repository(secret.path())));
        } else if (secret.kind() == Secrets.Kind.CERTIFICATE) {
            verbs.add(KuboCard.smallQuiet(t("read it"), () -> hands.read(secret.path().replaceFirst("/?$", "/")
                    + "fullchain.pem")));
        } else if (secret.kind() != Secrets.Kind.GPG && secret.kind() != Secrets.Kind.HOST_KEY) {
            verbs.add(KuboCard.smallQuiet(t("read it"), () -> hands.read(secret.path())));
        }
        FlowPane row = new FlowPane(10, 8);
        row.getChildren().addAll(verbs);
        detail.getChildren().add(row);
    }

    /** One thing wrong, and the one thing that fixes it when there is one. */
    private Node flagRow(Secrets.Secret secret, String flag) {
        Label said = KuboCard.line(t(flag));
        said.setStyle("-fx-text-fill: " + KuboCard.hex(KeysMap.colour(secret.tone())) + ";");
        HBox row = new HBox(10, Glyph.of(Glyph.Kind.CROSS, 11, KeysMap.colour(secret.tone())), said);
        row.setAlignment(Pos.CENTER_LEFT);
        boolean tooOpen = flag.contains("can read it") || flag.contains("can change it");
        if (tooOpen) {
            String target = secret.kind() == Secrets.Kind.CERTIFICATE
                    ? secret.path().replaceFirst("/?$", "/") + "privkey.pem"
                    : secret.kind() == Secrets.Kind.REMOTE ? secret.path() + "/.git/config" : secret.path();
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            row.getChildren().addAll(gap, KuboCard.small(t("keep it to its owner"), () -> hands.restrict(target)));
        }
        return row;
    }

    /** Where the signing key is as a path, or empty when it is an id kept by gpg. */
    static String keyPath(Secrets.Identity identity) {
        String key = identity.signingKey().strip();
        if (key.startsWith("key::")) {
            return "";
        }
        if (key.startsWith("~/")) {
            String file = identity.file();
            String home = file.endsWith("/.gitconfig") ? file.substring(0, file.length() - "/.gitconfig".length())
                    : file.endsWith("/.config/git/config")
                    ? file.substring(0, file.length() - "/.config/git/config".length()) : "";
            return home.isEmpty() ? "" : home + key.substring(1);
        }
        return key.startsWith("/") ? key : "";
    }

    private void drawIdentities() {
        identities.getChildren().clear();
        if (read == null) {
            return;
        }
        if (read.identities().isEmpty()) {
            identities.getChildren().add(Parts.muted(t("no git identity set")));
            return;
        }
        for (Secrets.Identity identity : read.identities()) {
            String who = identity.name().isBlank() && identity.email().isBlank() ? t("no name set")
                    : (identity.name() + (identity.email().isBlank() ? "" : "  <" + identity.email() + ">")).strip();
            String signing = identity.signingKey().isBlank() ? t("commits not signed")
                    : identity.signs() ? t("commits signed") : t("signing key set, signing off");
            HBox head = Parts.head(identity.signingKey().isBlank() ? KuboCard.GREY : identity.signs() ? KuboCard.GREEN
                    : KuboCard.AMBER, identity.owner().equals("*") ? t("everyone") : identity.owner(), signing);
            head.setPadding(Insets.EMPTY);
            FlowPane facts = new FlowPane(8, 6);
            facts.getChildren().add(KuboCard.fact(t("commits as"), who));
            if (!identity.signingKey().isBlank()) {
                facts.getChildren().add(KuboCard.fact(identity.format().isBlank() ? t("signs with")
                        : t("signs with {0}", identity.format()), identity.signingKey()));
            }
            if (!identity.helper().isBlank()) {
                facts.getChildren().add(KuboCard.fact(t("passwords kept by"), identity.helper().equals("store")
                        ? t("a file in clear") : identity.helper()));
            }
            FlowPane files = new FlowPane(10, 8);
            files.getChildren().add(KuboCard.smallQuiet(identity.file(), () -> hands.read(identity.file())));
            String key = keyPath(identity);
            if (!key.isEmpty()) {
                files.getChildren().add(KuboCard.smallQuiet(t("the signing key"),
                        () -> hands.reveal(key, false)));
            }
            identities.getChildren().add(new VBox(6, head, facts, files));
        }
    }
}
