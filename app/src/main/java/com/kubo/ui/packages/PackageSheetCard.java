package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.model.packages.PackageSheet;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

/**
 * What a package is, on a card rather than as the control paragraph apt prints.
 *
 * <p>The sentence saying what it is for comes first, the facts that fit on one line are chips, and what it
 * depends on are chips to click: the question after "what is this" is almost always "and what is that". The
 * back button keeps the way out of a trail three dependencies deep.
 */
final class PackageSheetCard extends KuboCard {

    /** How the card reaches the server. */
    interface Hands {

        /** Reads another package's sheet, for a dependency that was clicked. */
        void open(String name, Consumer<PackageSheet> done);

        /** Opens a link in the operator's own browser, on their own machine. */
        void browse(String url);
    }

    private final Hands hands;
    private final Deque<PackageSheet> trail = new ArrayDeque<>();
    private Button back;
    private boolean following;

    PackageSheetCard(PackageSheet sheet, Hands hands, Runnable onClose) {
        super(Glyph.Kind.PACKAGE, CYAN, sheet.name(), "", onClose);
        this.hands = hands;
        setPrefWidth(680);
        trail.push(sheet);
        draw(sheet);
    }

    /** Follows a dependency, keeping the way back. */
    private void follow(String name) {
        if (following) {
            return;
        }
        following = true;
        say(Tone.WORKING, t("reading {0}", name));
        hands.open(name, read -> {
            following = false;
            if (read == null || read.isEmpty()) {
                say(Tone.PROBLEM, t("apt knows nothing about {0}", name));
                return;
            }
            say(Tone.NOTE, "");
            trail.push(read);
            draw(read);
        });
    }

    private void draw(PackageSheet sheet) {
        if (sheet == null) {
            return;
        }
        setTitle(sheet.name());
        setSubtitle(String.join("  ·  ", java.util.stream.Stream.of(sheet.version(), sheet.section(),
                sheet.architecture()).filter(part -> !part.isBlank()).toList()));
        if (trail.size() > 1 && back == null) {
            back = secondary(t("back"), () -> {
                if (trail.size() > 1) {
                    trail.pop();
                    draw(trail.peek());
                }
            });
        } else if (trail.size() <= 1 && back != null) {
            removeAction(back);
            back = null;
        }
        clearBody();

        if (!sheet.summary().isBlank()) {
            Label lede = new Label(sheet.summary());
            lede.getStyleClass().add("klede");
            lede.setWrapText(true);
            lede.setMinHeight(Region.USE_PREF_SIZE);
            add(lede);
        }
        FlowPane facts = new FlowPane(8, 8);
        if (sheet.installedKb() > 0) {
            facts.getChildren().add(fact(t("on disk"), PackageSheet.bytes(sheet.installedKb() * 1024)));
        }
        if (sheet.downloadBytes() > 0) {
            facts.getChildren().add(fact(com.kubo.i18n.Words.context("package size", "download"), PackageSheet.bytes(sheet.downloadBytes())));
        }
        if (!sheet.maintainer().isBlank()) {
            facts.getChildren().add(fact(t("by"), shortMaintainer(sheet.maintainer())));
        }
        if (!facts.getChildren().isEmpty()) {
            add(facts);
        }

        if (!sheet.description().isBlank()) {
            section(t("what it says"), null, line(sheet.description()));
        }
        if (!sheet.homepage().isBlank()) {
            Button link = ghost(sheet.homepage());
            link.getStyleClass().add("apps-lit");
            // On this computer: the server has no browser, and the address came out of the package index.
            link.setOnAction(event -> hands.browse(sheet.homepage()));
            HBox row = new HBox(8, Glyph.of(Glyph.Kind.GLOBE, 13, CYAN), link);
            row.setAlignment(Pos.CENTER_LEFT);
            section(t("its page"), t("opens in the browser of this computer, not on the server."), row);
        }
        dependencies(sheet.depends(), t("what it needs"), t("each of these has to be installed for it to run. click "
                + "one to read it; back comes here."));
        dependencies(sheet.recommends(), t("what it suggests"), t("installed alongside by default; it runs without "
                + "them."));

        VBox rest = new VBox(3);
        sheet.other().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).forEach(field -> {
            if (field.getValue().isBlank() || field.getValue().contains("\n")) {
                return;
            }
            Label name = line(field.getKey().toLowerCase(java.util.Locale.ROOT));
            name.setMinWidth(170);
            name.setPrefWidth(170);
            Label value = line(field.getValue());
            value.setStyle("-fx-text-fill: #b8b8c6;");
            HBox row = new HBox(10, name, value);
            row.setAlignment(Pos.TOP_LEFT);
            rest.getChildren().add(row);
        });
        if (!rest.getChildren().isEmpty()) {
            Button more = ghost(t("everything else apt says"));
            rest.setVisible(false);
            rest.setManaged(false);
            more.setOnAction(event -> {
                boolean shown = !rest.isVisible();
                rest.setVisible(shown);
                rest.setManaged(shown);
                more.setText(shown ? t("fold it") : t("everything else apt says"));
            });
            add(new VBox(8, more, rest));
        }
    }

    private void dependencies(List<String> names, String heading, String more) {
        if (names.isEmpty()) {
            return;
        }
        FlowPane pane = new FlowPane(6, 6);
        for (String name : names) {
            Button chip = new Button(name);
            chip.getStyleClass().add("kchip");
            chip.setMnemonicParsing(false);
            chip.setFocusTraversable(false);
            chip.setOnAction(event -> follow(name));
            pane.getChildren().add(chip);
        }
        section(heading + "  " + names.size(), more, pane);
    }

    /** "Debian Foo Maintainers <foo@lists.debian.org>" reads as its name alone on a chip. */
    private static String shortMaintainer(String maintainer) {
        int angle = maintainer.indexOf('<');
        String name = angle > 0 ? maintainer.substring(0, angle).strip() : maintainer.strip();
        return name.length() > 42 ? name.substring(0, 41) + "…" : name;
    }

    /** Only for the previews: the card as it looks after following one dependency. */
    void followForPreview(String name) {
        follow(name);
    }
}
