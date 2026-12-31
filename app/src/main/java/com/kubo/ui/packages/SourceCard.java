package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.packages.AptSource;
import com.kubo.model.packages.Machine;
import com.kubo.model.packages.SourceDraft;
import com.kubo.model.packages.Trust;
import com.kubo.model.packages.Vendors;
import com.kubo.model.packages.Vendors.Vendor;
import com.kubo.packages.PackageCommands;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.look.Worn;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Adds a place to fetch packages from: one of those that are known, or what the page of a program says to type, pasted as it is
 * and read back into what it does. The server keeps it only when it answers.
 */
final class SourceCard extends KuboCard {

    /** Told how it went. */
    interface Answer {

        void added();

        /** @param needs the package that has to be there first, empty when that is not what is wrong */
        void refused(String why, String needs);
    }

    interface Hands {

        /** @param vendor whose source it is, null for one that is not known */
        void add(SourceDraft draft, Vendor vendor, Answer answer);

        /** Installs what has to be there first, then opens this card again as it was. */
        void first(String pack, SourceDraft draft, Vendor vendor);
    }

    private static final double WIDE = 780;

    private final Machine machine;
    private final List<AptSource> sources;
    private final Hands hands;
    private final Map<Vendor, Button> known = new HashMap<>();
    private final TextArea paste = new TextArea();
    private final Field address = Field.text(t("address"), "https://download.example.com/linux/ubuntu", "");
    private final Field suite = Field.text(t("suite"), "stable", "");
    private final Field components = Field.text(t("components"), "main", "");
    private final Field key = Field.text(t("address of its key"), "https://download.example.com/key.gpg", "");
    private final Field name = Field.text(t("file"), "example", "");
    private Vendor vendor;
    private String arch = "";
    /** Something fills the fields: they are not somebody typing. */
    private boolean filling;
    private Button first;

    SourceCard(Machine machine, List<AptSource> sources, SourceDraft draft, Vendor picked, Hands hands, Runnable close) {
        super(Glyph.Kind.DOWNLOAD, CYAN, t("another place to fetch packages from"), "", close);
        this.machine = machine;
        this.sources = sources;
        this.hands = hands;
        setMark(t("source"));
        setPrefWidth(WIDE);
        List<Vendor> vendors = Vendors.of(machine.id(), machine.code()).stream().filter(one -> !Vendors.known(one, sources)).toList();
        if (!vendors.isEmpty()) {
            FlowPane names = new FlowPane(8, 8);
            for (Vendor one : vendors) {
                Button button = smallQuiet(one.name(), () -> pick(one));
                known.put(one, button);
                names.getChildren().add(button);
            }
            section(Words.context("sources", "known"), names);
        }
        paste.setPromptText("deb [signed-by=…] https://… stable main");
        // Three whole lines.
        paste.setPrefHeight(78);
        paste.setMinHeight(USE_PREF_SIZE);
        paste.setWrapText(true);
        section(t("or paste what its page says to type"), new Field("", paste));
        address.setPrefWidth(330);
        key.setPrefWidth(330);
        section(t("what is written"), new VBox(12, beside(address, suite, components), beside(key, name)));
        paste.textProperty().addListener((observable, before, now) -> {
            if (!filling && !now.isBlank()) {
                SourceDraft read = SourceDraft.read(now, machine.code(), machine.id(), machine.arch());
                if (!read.isEmpty()) {
                    vendor = null;
                    fill(read);
                }
            }
        });
        for (Field field : List.of(address, suite, components, key, name)) {
            field.input().textProperty().addListener((observable, before, now) -> {
                if (!filling) {
                    check();
                }
            });
        }
        secondary(t("cancel"), close);
        primary(t("add and read it"), this::add);
        vendor = picked;
        if (draft != null && !draft.isEmpty()) {
            fill(draft);
        } else {
            check();
        }
    }

    /** An address has more room than a word. */
    private static HBox beside(Field... fields) {
        HBox row = new HBox(12, fields);
        for (Field field : fields) {
            HBox.setHgrow(field, Priority.ALWAYS);
            field.setPrefWidth(field.getPrefWidth() < 0 ? 90 : field.getPrefWidth());
        }
        return row;
    }

    private void pick(Vendor one) {
        vendor = one;
        filling = true;
        paste.clear();
        filling = false;
        fill(one.source());
    }

    private void fill(SourceDraft draft) {
        filling = true;
        address.input().setText(draft.uri());
        suite.input().setText(draft.suite());
        components.input().setText(draft.components());
        key.input().setText(draft.key());
        name.input().setText(draft.name());
        arch = draft.arch();
        filling = false;
        check();
    }

    private SourceDraft draft() {
        return new SourceDraft(name.text().strip(), address.text().strip(), suite.text().strip(), components.text().strip(), arch, key
                .text().strip());
    }

    /** What is wrong with it is said where it is written, before anything is sent. */
    private void check() {
        SourceDraft draft = draft();
        known.forEach((one, button) -> Worn.style(button, one.equals(vendor) ? "-fx-border-color: #d8d8e2; -fx-text-fill: #ffffff;" : ""));
        for (Field field : List.of(suite, components, key, name)) {
            field.setDisable(draft.ppa());
        }
        if (first != null) {
            removeAction(first);
            first = null;
        }
        AptSource source = new AptSource("", 1, true, "deb", draft.uri(), draft.suite(), draft.components(), "", false);
        String made = draft.ppa() ? "" : Trust.writtenFor(source, machine);
        suite.say(made.isEmpty() ? "" : t("made for {0}, this server is {1}", made, machine.code()), false);
        name.say(draft.name().isEmpty() || draft.ppa() ? "" : "/etc/apt/sources.list.d/" + draft.name() + ".list", true);
        boolean there = !draft.uri().isEmpty() && sources.stream().anyMatch(one -> one.enabled() && one.uris().contains(draft.uri())
                && List.of(one.suites().split("\\s+")).contains(draft.suite()));
        address.say(there ? t("it is already there") : "", false);
        String wrong = draft.isEmpty() ? "" : PackageCommands.sourceProblem(draft).orElse("");
        say(Tone.NOTE, Parts.lower(wrong));
        primaryButton().setDisable(draft.uri().isEmpty() || there || !wrong.isEmpty());
    }

    private void add() {
        SourceDraft draft = draft();
        Vendor its = vendor != null && vendor.source().uri().equals(draft.uri()) ? vendor : null;
        say(Tone.WORKING, t("asking it what it has"));
        hands.add(draft, its, new Answer() {
            @Override
            public void added() {
            }

            @Override
            public void refused(String why, String needs) {
                say(Tone.PROBLEM, Parts.lower(why));
                primaryButton().setDisable(false);
                if (!needs.isEmpty()) {
                    first = secondary(t("install {0} first", needs), () -> hands.first(needs, draft, its));
                }
            }
        });
    }

    // Previews

    void pasteForPreview(String text) {
        paste.setText(text);
    }

    void pickForPreview(String vendor) {
        known.keySet().stream().filter(one -> one.name().equals(vendor)).findFirst().ifPresent(this::pick);
    }

    void refusedForPreview(String why, String needs) {
        say(Tone.PROBLEM, Parts.lower(why));
        if (!needs.isEmpty()) {
            first = secondary(t("install {0} first", needs), () -> { });
        }
    }
}
