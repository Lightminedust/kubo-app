package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.model.users.UsersReport;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * A new account: its name, a password or none, its shell, and sudo or not. Without a password it signs in with a
 * key only, and the key card opens on it as soon as it exists.
 */
final class NewAccountCard extends KuboCard {

    /** The account asked for. The password is wiped by whoever takes it. */
    record Draft(String name, char[] password, String shell, boolean sudo) {
    }

    private final UsersReport report;
    private final Field name = Field.text(null, "olivier", "");
    private final Field first = Field.password(null, t("password, or none"));
    private final Field again = Field.password(null, t("the same again"));
    private final Choice<String> shell;
    private final Toggles<String> rights;

    NewAccountCard(UsersReport report, Runnable onClose, Consumer<Draft> onMake) {
        super(Glyph.Kind.USER, CYAN, t("new account"), "", onClose);
        this.report = report;
        setPrefWidth(600);

        section(t("name"), name);

        HBox fields = new HBox(10, first, again);
        HBox.setHgrow(first, Priority.ALWAYS);
        HBox.setHgrow(again, Priority.ALWAYS);
        section(t("password"), fields);

        List<String> shells = new ArrayList<>();
        for (String path : report.shells()) {
            String base = path.substring(path.lastIndexOf('/') + 1);
            if (!base.equals("tmux") && !base.equals("screen") && shells.stream()
                    .noneMatch(known -> known.endsWith("/" + base))) {
                shells.add(path);
            }
        }
        if (shells.isEmpty()) {
            shells.add("/bin/bash");
        }
        List<Option<String>> options = new ArrayList<>();
        String bash = shells.get(0);
        for (String path : shells) {
            String base = path.substring(path.lastIndexOf('/') + 1);
            options.add(new Option<>(path, Glyph.Kind.TERMINAL, base, base.equals("rbash") ? t("restricted") : "",
                    CYAN));
            if (base.equals("bash")) {
                bash = path;
            }
        }
        shell = new Choice<>(options, bash, picked -> update());
        section(t("shell"), shell);

        rights = new Toggles<>(List.of(new Option<>("sudo", Glyph.Kind.SHIELD, "sudo", t("becomes root"), AMBER,
                report.sudoGroup().isEmpty() ? t("no sudo group") : null)), List.of(), (value, on) -> update());
        section(t("rights"), rights);

        for (Field field : List.of(name, first, again)) {
            field.input().textProperty().addListener((observable, before, now) -> update());
        }
        secondary(t("cancel"), onClose);
        Button make = primary(t("create it"), () -> {
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("creating {0}", name.text().strip()));
            char[] password = first.text().toCharArray();
            first.input().clear();
            again.input().clear();
            onMake.accept(new Draft(name.text().strip(), password, shell.chosen(), rights.isOn("sudo")));
        });
        make.setDisable(true);
        update();
        name.input().requestFocus();
    }

    void failed(String trouble) {
        say(Tone.PROBLEM, trouble);
        primaryButton().setDisable(false);
    }

    private void update() {
        if (shell == null || rights == null) {
            return;
        }
        String wanted = name.text().strip();
        String trouble = wanted.isEmpty() ? "" : !AccountCard.NAME.matcher(wanted).matches()
                ? t("a-z, 0-9, - and _, a letter first")
                : report.account(wanted) != null || report.group(wanted) != null ? t("{0} is taken", wanted) : "";
        name.say(trouble.isEmpty() && !wanted.isEmpty() ? "/home/" + wanted : trouble, trouble.isEmpty());
        boolean same = first.text().equals(again.text());
        again.say(!again.text().isEmpty() && !same ? t("not the same") : "", false);
        first.say(first.text().isEmpty() ? t("none: a key only") : first.text().length() < 10 ? t("short") : "",
                first.text().isEmpty());
        boolean ready = !wanted.isEmpty() && trouble.isEmpty() && same;
        if (primaryButton() != null) {
            primaryButton().setDisable(!ready);
        }
        String base = shell.chosen() == null ? "" : shell.chosen().substring(shell.chosen().lastIndexOf('/') + 1);
        say(Tone.NOTE, wanted.isEmpty() ? "" : wanted + "  ·  " + base + "  ·  "
                + (first.text().isEmpty() ? t("key only") : t("key or password"))
                + (rights.isOn("sudo") ? "  ·  sudo" : ""));
    }
}
