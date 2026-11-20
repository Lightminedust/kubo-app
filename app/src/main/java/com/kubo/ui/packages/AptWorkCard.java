package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.model.packages.PackageEntry;
import com.kubo.ui.Glyph;
import com.kubo.ui.InstallReadout;
import com.kubo.ui.KuboCard;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * Any apt job worth watching: what it is about to do, then what it is doing.
 *
 * <p>One card for every job, because they differ in two places only: what is worth reading first, and whether a
 * word has to be typed before it goes. Reading the index shows nothing and starts at once; an upgrade lists the
 * versions; installing and removing show what apt said it would do when asked to pretend. Once it goes, what was
 * listed folds away and apt's own lines take its place, the readout the tools card uses.
 */
final class AptWorkCard extends KuboCard {

    /** How the card reaches the server. */
    interface Hands {

        /**
         * @param onLine called on a reader thread, never the UI thread
         * @param done   called on the UI thread with null on success, or what went wrong
         */
        void run(Consumer<String> onLine, Consumer<String> done);
    }

    /** Longer than this and the list stops being something anybody reads. */
    private static final int LISTED = 40;

    private final Hands hands;
    private final InstallReadout readout;
    private final VBox readoutSection;
    private VBox beforeSection;
    private VBox guardSection;

    /**
     * @param title    a few words: "upgrade everything", "remove nginx"
     * @param subtitle one line under it
     * @param listName the name of what is shown first, with its i; ignored when before is null
     * @param before   what is worth reading before it starts, or null
     * @param go       the button's words, or null to start the moment the card opens
     * @param confirm  a word to type before the button works, or null for the button alone
     */
    AptWorkCard(Glyph.Kind icon, Color accent, String title, String subtitle, String listName, String listMore,
                Node before, String go, String confirm, Hands hands, Runnable onClose) {
        super(icon, accent, title, subtitle, onClose);
        this.hands = hands;
        setPrefWidth(720);
        readout = new InstallReadout(title, "apt");
        if (before != null) {
            beforeSection = section(listName, listMore, before);
        }
        readoutSection = section(t("what apt says"), t("it runs on the server. closing this card walks away from it; it "
                + "does not stop it, and the screen says when it is done."), readout);
        show(readoutSection, false);
        if (go == null) {
            start();
            return;
        }
        javafx.scene.control.Button button = primary(go, this::start);
        if (confirm != null) {
            guardSection = section(t("to be sure"), t("this one takes something away or may change more than the "
                    + "list says. the word is the guard."), typedGuard(confirm, button));
        }
    }

    /** Hands over to the server; from here the card only reports what comes back. */
    private void start() {
        clearActions();
        show(beforeSection, false);
        show(guardSection, false);
        show(readoutSection, true);
        readout.start();
        say(Tone.WORKING, t("apt is working  ·  closing this card does not stop it"));
        hands.run(
                line -> Platform.runLater(() -> readout.accept(line)),
                trouble -> {
                    readout.finish(trouble == null);
                    if (trouble == null) {
                        say(Tone.DONE, t("done"));
                    } else {
                        say(Tone.PROBLEM, trouble);
                    }
                });
    }

    private static void show(Node node, boolean shown) {
        if (node != null) {
            node.setVisible(shown);
            node.setManaged(shown);
        }
    }

    // What goes above the button, per job.

    /**
     * The waiting versions, security first: they are why somebody opened this, and they are what should still be
     * on screen when the list is too long to read to the end.
     */
    static VBox waitingList(List<PackageEntry> waiting) {
        List<PackageEntry> ordered = waiting.stream()
                .sorted(Comparator.comparing((PackageEntry entry) -> !entry.security())
                        .thenComparing(PackageEntry::name))
                .toList();
        VBox rows = new VBox(2);
        if (ordered.isEmpty()) {
            rows.getChildren().add(line(t("nothing is waiting. read the index again if you expected something: apt "
                    + "only knows what its last reading told it.")));
            return rows;
        }
        for (PackageEntry entry : ordered.subList(0, Math.min(LISTED, ordered.size()))) {
            rows.getChildren().add(versionRow(entry.name(), entry.version(), entry.candidate(), entry.security()));
        }
        if (ordered.size() > LISTED) {
            rows.getChildren().add(line(t("and {0} more: apt names every one as it goes", ordered.size() - LISTED)));
        }
        return rows;
    }

    /** One package moving: its name, the version it has, the one it gets, and a shield for a security fix. */
    static HBox versionRow(String name, String from, String to, boolean security) {
        Color colour = security ? RED : AMBER;
        Label shown = mono(name);
        shown.setMinWidth(200);
        shown.setPrefWidth(240);
        Label before = line(from);
        before.setMinWidth(Region.USE_PREF_SIZE);
        Label after = new Label(to);
        after.getStyleClass().add("kaddress");
        after.setStyle("-fx-text-fill: " + hex(GREEN) + ";");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox row = new HBox(10, Glyph.of(security ? Glyph.Kind.SHIELD : Glyph.Kind.DOWNLOAD, 13, colour), shown,
                before, line("→"), after, gap);
        if (security) {
            row.getChildren().add(pill(t("security"), RED));
        }
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("krow");
        row.setStyle("-fx-padding: 3 6 3 6;");
        return row;
    }

    /** How many are waiting and how many of those are security, for the line under the title. */
    static String waitingHeadline(List<PackageEntry> waiting) {
        long security = waiting.stream().filter(PackageEntry::security).count();
        if (waiting.isEmpty()) {
            return t("nothing is waiting");
        }
        return t("{0} waiting", waiting.size()) + (security == 0 ? "" : "  ·  " + t("{0} security", security));
    }

    /** Only for the previews: the card partway through, with apt's own lines already in. */
    void showForPreview(List<String> printed, boolean finished, boolean worked) {
        clearActions();
        show(beforeSection, false);
        show(guardSection, false);
        show(readoutSection, true);
        readout.showForPreview(printed, finished, worked);
        if (!finished) {
            say(Tone.WORKING, t("apt is working  ·  closing this card does not stop it"));
        } else if (worked) {
            say(Tone.DONE, t("done"));
        } else {
            say(Tone.PROBLEM, t("apt refused to finish: its own words are above"));
        }
    }
}
