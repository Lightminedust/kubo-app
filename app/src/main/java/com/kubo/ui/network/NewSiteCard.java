package com.kubo.ui.network;

import com.kubo.model.network.Endpoint;
import com.kubo.model.network.SiteDraft;
import com.kubo.model.network.SiteDraft.Preset;
import com.kubo.model.network.SiteDraft.RateLimit;
import com.kubo.model.network.SiteDraft.Security;
import com.kubo.model.network.SiteDraft.Target;
import com.kubo.model.network.Upstream;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The form that writes a new site, with the file it will write beside it.
 *
 * <p>Nobody should agree to a change to their web server on the strength of a form, so the file is on screen the
 * whole time, changing as the answers do: it is the text that will be written, from {@link SiteDraft#toConfig()}.
 * A kind, a domain, a destination and a few switches, as tiles; each answer is refused before anything is written
 * if it is not what it claims to be. The ports this server already answers on are offered as chips, because the
 * port is the one answer somebody has to go and look up.
 */
final class NewSiteCard extends KuboCard {

    interface Hands {
        /** True when a file of this name is already on the server. Answers on the JavaFX thread. */
        void exists(String site, java.util.function.Consumer<Boolean> done);

        /** Writes it, switches it on, and reports with null when Nginx accepted it. */
        void create(SiteDraft draft, java.util.function.Consumer<String> done);

        /** Removes a site that was just created and refused. */
        void delete(String site, java.util.function.Consumer<String> done);

        /**
         * Opens a picker on the server for one kind of path, starting from this one, and hands back what was
         * chosen.
         */
        void pick(com.kubo.model.files.PathKind kind, String start, java.util.function.Consumer<String> chosen);
    }

    private enum Extra { WEBSOCKET, GZIP, SINGLE_PAGE }

    private final Hands hands;
    private final List<Upstream> pools;
    private final List<Endpoint> listening;
    private final Runnable onCreated;

    private final Field domains = Field.text(null, "api.example.com  www.api.example.com", "");
    private final Field port = Field.text("port", "3000", "");
    private final Field root = Field.text("folder", "/var/www/site", "");
    private final Field upstream = Field.text("pool", "backend_nodes", "");
    private final Field socket = Field.text("php-fpm socket", SiteDraft.DEFAULT_PHP_SOCKET, "");
    private final Field certificate = Field.text("certificate", "/etc/letsencrypt/live/example.com/fullchain.pem",
            "");
    private final Field certificateKey = Field.text("its key", "/etc/letsencrypt/live/example.com/privkey.pem", "");

    private final Choice<Preset> presets;
    private final Choice<Target> targets;
    private final Choice<Security> securities;
    private final Choice<RateLimit> rates;
    private final VBox targetFields = new VBox(10);
    private final VBox securityFields = new VBox(10);
    private final VBox extrasBox = new VBox();
    private final Label presetNote = line("");

    private final TextArea preview = new TextArea();
    private final Label fileName = line("");
    private final Label readsBack = new Label();

    private Target target = Target.PORT;
    private Security security = Security.PLAIN;
    private RateLimit rate = RateLimit.NONE;
    private boolean wantsWebsocket;
    private boolean wantsGzip;
    private boolean wantsSinglePage;
    private Target drawnTarget;
    private Security drawnSecurity;
    private boolean busy;
    private Button removeButton;

    /**
     * @param listening what this server already answers on, for the port chips
     */
    NewSiteCard(Hands hands, List<Upstream> pools, List<Endpoint> listening, Runnable onCreated,
                Runnable onClose) {
        super(Glyph.Kind.GLOBE, GREEN, "new site", "nginx answers a domain, and kubo writes the file for it",
                onClose);
        this.hands = hands;
        this.pools = pools == null ? List.of() : List.copyOf(pools);
        this.listening = listening == null ? List.of() : List.copyOf(listening);
        this.onCreated = onCreated;
        setPrefWidth(1080);

        presets = new Choice<>(List.of(
                new Option<>(Preset.NODE, Glyph.Kind.TERMINAL, "node or react", "a program on a port", CYAN),
                new Option<>(Preset.SPA, Glyph.Kind.FILE, "single page app", "files, routes to index", VIOLET),
                new Option<>(Preset.STATIC, Glyph.Kind.FOLDER, "static site", "files as they are", GREEN),
                new Option<>(Preset.PHP, Glyph.Kind.BOX, "php or wordpress", "files and php-fpm", AMBER)),
                null, this::apply);
        targets = new Choice<>(List.of(
                new Option<>(Target.PORT, Glyph.Kind.PORT, "a program", "on a port here", CYAN),
                new Option<>(Target.FILES, Glyph.Kind.FOLDER, "files", "in a folder", GREEN),
                new Option<>(Target.UPSTREAM, Glyph.Kind.SERVER, "a pool", "of servers", VIOLET),
                new Option<>(Target.PHP, Glyph.Kind.FILE, "php files", "through php-fpm", AMBER)),
                target, chosen -> {
                    target = chosen;
                    presets.pick(null, false);
                    redraw();
                });
        securities = new Choice<>(List.of(
                new Option<>(Security.PLAIN, Glyph.Kind.GLOBE, "http", "port 80, https later", AMBER),
                new Option<>(Security.HTTPS, Glyph.Kind.LOCK, "https", "a certificate it has", GREEN)),
                security, chosen -> {
                    security = chosen;
                    redraw();
                });
        rates = new Choice<>(List.of(
                new Option<>(RateLimit.NONE, Glyph.Kind.PULSE, "no limit", "as often as asked", GREY),
                new Option<>(RateLimit.GENTLE, Glyph.Kind.PULSE, "30 a second", "per address", CYAN),
                new Option<>(RateLimit.STRICT, Glyph.Kind.PULSE, "10 a second", "per address", AMBER),
                new Option<>(RateLimit.TIGHT, Glyph.Kind.LOCK, "2 a second", "a login page", RED)),
                rate, chosen -> {
                    rate = chosen;
                    redraw();
                });

        for (Field field : List.of(domains, port, root, upstream, socket, certificate, certificateKey)) {
            field.input().textProperty().addListener((observable, before, now) -> redraw());
        }
        if (!this.pools.isEmpty()) {
            upstream.input().setPromptText(this.pools.get(0).name());
        }
        presetNote.setVisible(false);
        presetNote.setManaged(false);

        VBox form = new VBox(16,
                part("kind", "a starting point: it answers the questions below the way that kind of site needs. "
                        + "change any of them afterwards.", new VBox(8, presets, presetNote)),
                part("domain", "one or more names, separated by spaces. each has to point at this server for nginx "
                        + "to be asked for it.", domains),
                part("answered by", null, new VBox(10, targets, targetFields)),
                part("https", "plain http on port 80 is the shape certbot expects to add https to later; kubo does "
                        + "not run certbot.", new VBox(10, securities, securityFields)),
                part("limit", "how often one address may ask, with 20 allowed to bunch up.", rates),
                part("extras", null, extrasBox));
        form.setPrefWidth(500);
        form.setMinWidth(460);

        preview.setEditable(false);
        preview.setWrapText(false);
        preview.getStyleClass().add("redis-diagnostic-output");
        preview.setPrefRowCount(26);
        preview.setPrefColumnCount(54);
        VBox.setVgrow(preview, Priority.ALWAYS);
        Label title = new Label("the file");
        title.getStyleClass().add("ksection-title");
        HBox head = new HBox(10, title, info("the text that will be written, word for word. kubo reads it back "
                + "after writing, and nginx is asked before the site goes live."), fileName);
        head.setAlignment(Pos.CENTER_LEFT);
        readsBack.getStyleClass().add("kpill");
        VBox file = new VBox(9, head, preview, readsBack);
        file.setPrefWidth(520);
        file.setMinWidth(480);
        HBox.setHgrow(file, Priority.ALWAYS);

        HBox body = new HBox(26, form, file);
        body.setAlignment(Pos.TOP_LEFT);
        add(body);
        primary("create and switch on", this::ask);
        redraw();
    }

    /** A titled part of the form, the way a card's sections are titled. */
    private static VBox part(String name, String more, Node content) {
        Label title = new Label(name);
        title.getStyleClass().add("ksection-title");
        HBox head = new HBox(8, title);
        head.setAlignment(Pos.CENTER_LEFT);
        if (more != null) {
            head.getChildren().add(info(more));
        }
        return new VBox(9, head, content);
    }

    /** Takes a kind's answers, leaving the domain and anything it says nothing about. */
    private void apply(Preset choice) {
        if (choice == null) {
            return;
        }
        SiteDraft applied = draft().with(choice);
        target = applied.target();
        targets.pick(target, false);
        wantsWebsocket = applied.websocket();
        wantsGzip = applied.gzip();
        wantsSinglePage = applied.singlePage();
        drawnTarget = null;
        if (!applied.socket().isEmpty()) {
            socket.input().setText(applied.socket());
        }
        presetNote.setText(lower(choice.why()));
        presetNote.setVisible(true);
        presetNote.setManaged(true);
        redraw();
    }

    // Drawing

    private void redraw() {
        if (presets.chosen() == null) {
            presetNote.setVisible(false);
            presetNote.setManaged(false);
        }
        // Only when what they show changed: re-adding a field takes the caret out of it mid-word.
        if (drawnTarget != target) {
            drawnTarget = target;
            drawTarget();
            drawExtras();
        }
        if (drawnSecurity != security) {
            drawnSecurity = security;
            drawSecurity();
        }

        SiteDraft draft = draft();
        preview.setText(draft.toConfig());
        fileName.setText(draft.serverNames().isEmpty() ? "" : "/etc/nginx/sites-available/" + draft.fileName());
        List<String> wrong = draft.problems();
        if (!busy) {
            if (wrong.isEmpty()) {
                say(Tone.NOTE, lower(draft.summary()));
            } else {
                say(Tone.PROBLEM, lower(String.join("  ·  ", wrong)));
            }
        }
        if (primaryButton() != null) {
            primaryButton().setDisable(!wrong.isEmpty() || busy);
        }
        // Not "nginx -t": nothing is written yet, so nginx has nothing to test. This says what was checked: Kubo
        // read its own file back and found what it put in. Nginx is still asked before the site is switched on.
        boolean round = draft.readsBack();
        readsBack.setText(round ? "read back: the file says what was asked" : "nginx is asked before it goes live");
        Color colour = round ? GREEN : GREY;
        readsBack.setStyle("-fx-text-fill: " + hex(colour) + "; -fx-border-color: " + rgba(colour, 0.5)
                + "; -fx-background-color: " + rgba(colour, 0.08) + ";");
    }

    private void drawTarget() {
        targetFields.getChildren().clear();
        switch (target) {
            case PORT -> {
                port.setMaxWidth(160);
                targetFields.getChildren().add(port);
                drawPortHints();
            }
            case FILES -> targetFields.getChildren().add(pathField(root, com.kubo.model.files.PathKind.FOLDER));
            case UPSTREAM -> {
                targetFields.getChildren().add(upstream);
                if (pools.isEmpty()) {
                    targetFields.getChildren().add(line("this server names no pool, and kubo does not write one"));
                } else {
                    FlowPane names = new FlowPane(6, 6);
                    for (Upstream pool : pools) {
                        names.getChildren().add(hint(pool.name(), pool.servers().size() + " servers",
                                () -> upstream.input().setText(pool.name())));
                    }
                    targetFields.getChildren().add(names);
                }
            }
            case PHP -> targetFields.getChildren().addAll(
                    pathField(root, com.kubo.model.files.PathKind.FOLDER),
                    pathField(socket, com.kubo.model.files.PathKind.SOCKET));
        }
    }

    /** The switches that mean something for where it is sent. */
    private void drawExtras() {
        List<Option<Extra>> options = new ArrayList<>();
        List<Extra> on = new ArrayList<>();
        if (target == Target.PORT || target == Target.UPSTREAM) {
            options.add(new Option<>(Extra.WEBSOCKET, Glyph.Kind.ARROWS, "websockets", "the two headers", CYAN));
            if (wantsWebsocket) {
                on.add(Extra.WEBSOCKET);
            }
        }
        options.add(new Option<>(Extra.GZIP, Glyph.Kind.PACKAGE, "compression", "smaller answers", VIOLET));
        if (wantsGzip) {
            on.add(Extra.GZIP);
        }
        if (target == Target.FILES) {
            options.add(new Option<>(Extra.SINGLE_PAGE, Glyph.Kind.FILE, "to index.html", "unknown paths", GREEN));
            if (wantsSinglePage) {
                on.add(Extra.SINGLE_PAGE);
            }
        }
        extrasBox.getChildren().setAll(new Toggles<>(options, on, (extra, now) -> {
            switch (extra) {
                case WEBSOCKET -> wantsWebsocket = now;
                case GZIP -> wantsGzip = now;
                case SINGLE_PAGE -> wantsSinglePage = now;
            }
            presets.pick(null, false);
            redraw();
        }));
    }

    /**
     * The ports this server already answers on, as chips. Ports the internet can already reach are left out:
     * putting a proxy in front of something already exposed is not what this form is for.
     */
    private void drawPortHints() {
        Map<Integer, String> byPort = new LinkedHashMap<>();
        for (Endpoint endpoint : listening) {
            int number = endpoint.socket().port();
            if (endpoint.reach() == Endpoint.Reach.OPEN || !speaksHttp(number)) {
                continue;
            }
            byPort.putIfAbsent(number, endpoint.owner().label());
        }
        if (byPort.isEmpty()) {
            return;
        }
        FlowPane hints = new FlowPane(6, 6);
        for (Map.Entry<Integer, String> entry : byPort.entrySet()) {
            int number = entry.getKey();
            hints.getChildren().add(hint(String.valueOf(number), entry.getValue(),
                    () -> port.input().setText(String.valueOf(number))));
        }
        targetFields.getChildren().add(hints);
    }

    /** Services that do not answer HTTP, so a web proxy in front of them is never what somebody meant. */
    private static final java.util.Set<String> NOT_WEB = java.util.Set.of("FTP", "SSH", "SMTP", "DNS", "POP3",
            "NTP", "IMAP", "MQTT", "Docker", "MySQL", "PostgreSQL", "RabbitMQ", "Redis", "Memcached", "MongoDB",
            "Elasticsearch");

    /**
     * Whether a port is worth offering as a proxy destination. An unnamed port is offered, because that is where
     * every application somebody wrote themselves ends up. 80 and 443 are Nginx itself.
     */
    private static boolean speaksHttp(int number) {
        if (number == 80 || number == 443) {
            return false;
        }
        return !NOT_WEB.contains(com.kubo.model.network.PortNames.of(number));
    }

    /** Something this server already has, as one click. */
    private Button hint(String value, String who, Runnable take) {
        Button button = new Button(who.isBlank() ? value : value + "  ·  " + who);
        button.getStyleClass().add("kchip");
        button.setMnemonicParsing(false);
        button.setFocusTraversable(false);
        button.setOnAction(event -> {
            take.run();
            presets.pick(null, false);
            redraw();
        });
        return button;
    }

    /**
     * A path field with a button beside it that walks there instead: a path typed from memory is the likeliest
     * thing on the form to be wrong.
     */
    private HBox pathField(Field field, com.kubo.model.files.PathKind kind) {
        Button choose = smallQuiet("browse", () -> hands.pick(kind, startFor(field, kind), chosen -> {
            field.input().setText(chosen);
            // Let's Encrypt puts the key beside the certificate, under a name that never changes.
            if (kind == com.kubo.model.files.PathKind.CERTIFICATE && certificateKey.text().isBlank()) {
                certificateKey.input().setText(com.kubo.model.files.PathKind.keyBeside(chosen));
            }
        }));
        HBox.setHgrow(field, Priority.ALWAYS);
        HBox line = new HBox(8, field, choose);
        line.setAlignment(Pos.BOTTOM_LEFT);
        return line;
    }

    /**
     * Where a picker opens: the folder of what the field already says, or the certificate's folder for its key,
     * or the kind's usual place.
     */
    private String startFor(Field field, com.kubo.model.files.PathKind kind) {
        String typed = field.text().strip();
        if (typed.startsWith("/")) {
            return kind.wantsFolder() ? typed : com.kubo.ui.Crumbs.parent(typed);
        }
        if (kind == com.kubo.model.files.PathKind.PRIVATE_KEY && certificate.text().strip().startsWith("/")) {
            return com.kubo.ui.Crumbs.parent(certificate.text().strip());
        }
        return kind.start();
    }

    private void drawSecurity() {
        securityFields.getChildren().clear();
        if (security == Security.HTTPS) {
            securityFields.getChildren().addAll(
                    pathField(certificate, com.kubo.model.files.PathKind.CERTIFICATE),
                    pathField(certificateKey, com.kubo.model.files.PathKind.PRIVATE_KEY),
                    line("port 443 with these files, port 80 sending everyone to it"));
        }
    }

    /** The draft as the form has it right now. */
    private SiteDraft draft() {
        List<String> names = new ArrayList<>();
        for (String word : domains.text().strip().split("[\\s,]+")) {
            if (!word.isBlank()) {
                names.add(word.strip().toLowerCase(Locale.ROOT));
            }
        }
        int number;
        try {
            number = Integer.parseInt(port.text().strip());
        } catch (NumberFormatException notANumber) {
            number = 0;
        }
        return new SiteDraft(names, target, number, root.text(), upstream.text(), socket.text(),
                security, certificate.text(), certificateKey.text(), wantsWebsocket, wantsGzip,
                wantsSinglePage, rate);
    }

    // Doing it

    /** Asks the server whether the file is already there before writing over anybody's work. */
    private void ask() {
        SiteDraft draft = draft();
        if (!draft.ready() || busy) {
            return;
        }
        busy = true;
        say(Tone.WORKING, "is " + draft.fileName() + " already there");
        hands.exists(draft.fileName(), exists -> {
            if (Boolean.TRUE.equals(exists)) {
                busy = false;
                say(Tone.PROBLEM, draft.fileName() + " is already in sites-available and kubo will not write over "
                        + "it: change the domain, or remove that file first");
                primaryButton().setDisable(false);
                return;
            }
            write(draft);
        });
    }

    private void write(SiteDraft draft) {
        say(Tone.WORKING, "writing, testing, switching on");
        hands.create(draft, trouble -> {
            busy = false;
            if (trouble == null) {
                say(Tone.DONE, draft.fileName() + " is written, switched on, and nginx reloaded");
                onCreated.run();
                return;
            }
            say(Tone.PROBLEM, "nginx refused it, so nothing serves it: " + lower(trouble) + ". the file stays in "
                    + "sites-available, switched off, to read what it says");
            offerToRemove(draft.fileName());
            primaryButton().setDisable(false);
        });
    }

    /**
     * A site Nginx refused is left on disk, off: the file is the only thing that says why, so removing it is
     * offered rather than done.
     */
    private void offerToRemove(String site) {
        if (removeButton != null) {
            return;
        }
        removeButton = secondary("remove the file", () -> {
            say(Tone.WORKING, "removing " + site);
            hands.delete(site, trouble -> {
                if (trouble == null) {
                    say(Tone.DONE, site + " is removed");
                } else {
                    say(Tone.PROBLEM, lower(trouble));
                }
                removeAction(removeButton);
                removeButton = null;
            });
        });
        removeButton.getStyleClass().add("port-danger");
    }

    /** Only for the previews: fills the form without anybody typing. */
    void showForPreview(String domainText, Preset which, String value) {
        domains.input().setText(domainText);
        presets.pick(which, true);
        if (target == Target.PORT) {
            port.input().setText(value);
        } else {
            root.input().setText(value);
        }
        redraw();
    }

    private static String lower(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (text.length() > 1 && Character.isUpperCase(text.charAt(1))) {
            return text;
        }
        return Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }
}
