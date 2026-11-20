package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.model.packages.AptSource;
import com.kubo.model.packages.SigningKey;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;

/**
 * Where this machine gets its software, and what it checks the signatures against.
 *
 * <p>Everything installed came from one of these, so the list is the list of who may put software on the server.
 * The keys are here because they are the same subject from the other end: when one expires, the repository it
 * belongs to quietly stops updating, and the only sign is one failing line in an index somebody scrolled past.
 */
final class SourcesCard extends KuboCard {

    /** How the card reaches the server. */
    interface Hands {

        /**
         * Comments a source line out, or takes the comment off.
         *
         * @param done called on the UI thread with null on success, or what went wrong
         */
        void switchSource(AptSource source, boolean enable, Consumer<String> done);

        /** Writes a new source as its own file under sources.list.d. */
        default void addSource(String name, String uri, String suite, String components, String signedBy,
                               Consumer<String> done) {
            done.accept(t("this screen was opened without a way to write"));
        }
    }

    private final Hands hands;
    private final List<AptSource> sources;
    private final VBox form = new VBox(12);
    private Button addButton;

    SourcesCard(List<AptSource> sources, List<SigningKey> keys, LocalDate today, long cacheBytes,
                Hands hands, Runnable onClose) {
        super(Glyph.Kind.GLOBE, VIOLET, t("where the software comes from"), "", onClose);
        this.hands = hands;
        this.sources = List.copyOf(sources);
        setPrefWidth(740);

        List<AptSource> programs = sources.stream().filter(source -> !source.sourceCode()).toList();
        List<AptSource> own = programs.stream().filter(AptSource::fromTheDistribution).toList();
        List<AptSource> third = programs.stream().filter(source -> !source.fromTheDistribution()).toList();
        List<AptSource> code = sources.stream().filter(AptSource::sourceCode).toList();
        setSubtitle((programs.size() == 1 ? t("1 source") : t("{0} sources", programs.size()))
                + (third.isEmpty() ? t(", all the distribution's own") : "  ·  " + t("{0} added afterwards", third.size()))
                + (cacheBytes > 0 ? "  ·  cache " + com.kubo.model.packages.PackageSheet.bytes(cacheBytes) : ""));

        form.setVisible(false);
        form.setManaged(false);
        add(form);

        // Only keys apt would check against. The retired ones Debian keeps for the archive are not a problem to
        // solve, and twenty of them from 2005 would hide the one that matters.
        List<SigningKey> trouble = keys.stream().filter(SigningKey::inUse)
                .filter(key -> key.expiredOn(today) || key.expiringSoon(today)).toList();
        if (!trouble.isEmpty()) {
            VBox blocks = new VBox(8);
            for (SigningKey key : trouble) {
                blocks.getChildren().add(keyBlock(key, today));
            }
            section(t("a key needs you"), t("a publisher hands out its new key from its own address: kubo says whose it "
                    + "is and which source uses it, and their instructions do the rest."), blocks);
        }
        section(t("the distribution's own  {0}", own.size()), t("what this machine is built of. switching one off stops "
                + "the updates it was installed with, security ones included."), rows(own));
        section(t("added afterwards  {0}", third.size()), t("each was added for something. one that no longer has a "
                + "reason is one more place that can ship a package to this server."), third.isEmpty()
                ? line(t("nothing was added to this machine")) : rows(third));
        if (!code.isEmpty()) {
            section(t("source code  {0}", code.size()), t("nothing installed came from these: they are for building "
                    + "packages, and can be off on a server that does not."), rows(code));
        }
        if (keys.isEmpty()) {
            add(locked(t("keys not read"), t("kubo could not read any signing key: gpg may be missing, or the keyrings "
                    + "readable by root only. that is not the same as there being none.")));
        }
        addButton = secondary(t("add a source"), this::showForm);
    }

    /** A key that has run out, or is about to, with whose it is and which source stands on it. */
    private VBox keyBlock(SigningKey key, LocalDate today) {
        boolean expired = key.expiredOn(today);
        Color colour = expired ? RED : AMBER;
        Label who = new Label(key.identity());
        who.getStyleClass().add("ktile-title");
        who.setMnemonicParsing(false);
        HBox head = new HBox(10, Glyph.of(Glyph.Kind.KEY, 15, colour), who, line(key.shortId()));
        head.setAlignment(Pos.CENTER_LEFT);
        Label note = line(lower(key.note(today)));
        note.setStyle("-fx-text-fill: " + hex(colour) + ";");
        String uses = uses(key);
        return block(colour, head, note, line(key.keyring() + (uses.isEmpty() ? "  ·  " + t("no source here names it")
                : "  ·  " + t("used by {0}", uses))));
    }

    /**
     * The form that writes a new source: its own file under sources.list.d, named here, so switching it off or
     * deleting it later touches nothing anybody else wrote. Each field is checked before a command exists, and the
     * line goes through standard input rather than into one.
     */
    private void showForm() {
        Field name = Field.text(t("name of its file"), "docker", "");
        Field uri = Field.text(t("address"), "https://download.docker.com/linux/debian", "");
        Field suite = Field.text(t("suite"), "bookworm", "");
        Field components = Field.text(t("components"), "stable", "");
        Field keyring = Field.text(t("keyring"), "/etc/apt/keyrings/docker.gpg", "");
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.add(name, 0, 0);
        grid.add(uri, 1, 0);
        grid.add(suite, 0, 1);
        grid.add(components, 1, 1);
        grid.add(keyring, 0, 2, 2, 1);
        javafx.scene.layout.ColumnConstraints narrow = new javafx.scene.layout.ColumnConstraints();
        narrow.setPercentWidth(36);
        javafx.scene.layout.ColumnConstraints wide = new javafx.scene.layout.ColumnConstraints();
        wide.setPercentWidth(64);
        grid.getColumnConstraints().setAll(narrow, wide);

        Label title = new Label(t("a new source"));
        title.getStyleClass().add("ksection-title");
        HBox head = new HBox(8, title, info(t("without a keyring apt refuses all it offers. the publisher says where "
                + "to get theirs: kubo does not fetch keys.")));
        head.setAlignment(Pos.CENTER_LEFT);
        form.getChildren().setAll(head, grid);
        form.getStyleClass().setAll("kunderstood");
        form.setStyle("-fx-padding: 12 14 14 14; -fx-background-color: rgba(181, 140, 255, 0.05); "
                + "-fx-border-color: rgba(181, 140, 255, 0.35);");
        form.setVisible(true);
        form.setManaged(true);
        addButton.setVisible(false);
        addButton.setManaged(false);
        primary(t("write it"), () -> {
            say(Tone.WORKING, t("writing {0}", name.text().strip()));
            hands.addSource(name.text(), uri.text(), suite.text(), components.text(), keyring.text(), trouble -> {
                if (trouble == null) {
                    form.setVisible(false);
                    form.setManaged(false);
                    clearActions();
                    addButton = secondary(t("add a source"), this::showForm);
                    say(Tone.DONE, t("written: read the index again for apt to use it"));
                } else {
                    say(Tone.PROBLEM, trouble);
                }
            });
        });
    }

    /** Which repositories point at this keyring, by name. */
    private String uses(SigningKey key) {
        List<String> hosts = sources.stream()
                .filter(source -> source.signedBy().equals(key.keyring()))
                .map(AptSource::host).distinct().toList();
        return String.join(", ", hosts);
    }

    private VBox rows(List<AptSource> list) {
        VBox rows = new VBox(6);
        if (list.isEmpty()) {
            rows.getChildren().add(line(t("none")));
            return rows;
        }
        for (AptSource source : list) {
            rows.getChildren().add(row(source));
        }
        return rows;
    }

    /** One source: where, what it offers, on or off, and the switch. */
    private VBox row(AptSource source) {
        boolean[] on = {source.enabled()};
        Color colour = source.fromTheDistribution() ? CYAN : VIOLET;
        Label where = mono(source.host());
        Label state = pill(on[0] ? t("on") : t("off"), on[0] ? GREEN : GREY);
        Label what = line(source.suites() + (source.components().isBlank() ? "" : "  " + source.components()));
        HBox.setHgrow(what, Priority.ALWAYS);
        what.setMaxWidth(Double.MAX_VALUE);
        HBox line = new HBox(10, Glyph.of(Glyph.Kind.GLOBE, 14, on[0] ? colour : GREY), where, state, what);
        line.setAlignment(Pos.CENTER_LEFT);
        if (source.deb822()) {
            // Commenting a line does not switch off a deb822 paragraph: that needs Enabled: no, a different edit.
            line.getChildren().add(locked(t("edit its file"), t("written in the newer format, which kubo reads but does not switch. its file is {0}.", source.file())));
        } else {
            Button toggle = on[0] && source.fromTheDistribution() ? smallDanger(t("switch off"), () -> { })
                    : smallQuiet(on[0] ? t("switch off") : t("switch on"), () -> { });
            toggle.setOnAction(event -> {
                toggle.setDisable(true);
                say(Tone.WORKING, (on[0] ? t("switching off {0}", source.host()) : t("switching on {0}", source.host())));
                hands.switchSource(source, !on[0], trouble -> {
                    toggle.setDisable(false);
                    if (trouble == null) {
                        on[0] = !on[0];
                        state.setText(on[0] ? t("on") : t("off"));
                        state.setStyle(pill("", on[0] ? GREEN : GREY).getStyle());
                        toggle.setText(on[0] ? t("switch off") : t("switch on"));
                        say(Tone.DONE, t("changed: read the index again for apt to notice"));
                    } else {
                        say(Tone.PROBLEM, trouble);
                    }
                });
            });
            line.getChildren().add(toggle);
        }
        Label origin = line(source.file() + ":" + source.line() + (source.signedBy().isBlank()
                ? "  ·  " + t("no keyring named") : "  ·  " + t("signed by {0}", source.signedBy())));
        origin.setPadding(new javafx.geometry.Insets(0, 0, 0, 24));
        VBox box = new VBox(3, line, origin);
        box.getStyleClass().add("krow");
        box.setStyle("-fx-padding: 6 8 6 8; -fx-background-color: rgba(255, 255, 255, 0.02);");
        if (!on[0]) {
            box.setOpacity(0.7);
        }
        box.setMinHeight(Region.USE_PREF_SIZE);
        return box;
    }

    private static String lower(String text) {
        return text == null || text.isEmpty() ? "" : Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }
}
