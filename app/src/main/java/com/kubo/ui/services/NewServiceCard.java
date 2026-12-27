package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.model.files.PathKind;
import com.kubo.model.services.UnitDraft;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Making something on the server into a service. On top its life, drawn as the choices make it: what starts it, the
 * program, and what happens when it ends. Under it what a person decides; the file that will be written is behind
 * one word, kept in step with the choices and editable: what is on the card is what is sent.
 */
final class NewServiceCard extends KuboCard {

    /** Opens a picker on the server and hands back what was chosen. */
    interface Picker {
        void pick(PathKind kind, String start, Consumer<String> chosen);
    }

    /** Writes the service. The callback is called with null once it is done, or with what went wrong. */
    interface Creator {
        void create(UnitDraft draft, String text, boolean startNow, Consumer<String> done);
    }

    private enum Start { BOOT, NOW }

    private static final String OTHER = "\u0000other";

    private final RestartFlow flow = new RestartFlow(true);
    private final Field command = Field.text(t("program"), "/opt/backup/run.sh", "");
    private final Field arguments = Field.text(t("arguments"), "--full", "");
    private final Field directory = Field.text(t("folder"), "/opt/backup", "");
    private final Field name = Field.text(t("name"), "backup", "");
    private final Field description = Field.text(t("what for"), "", "");
    private final Field user = Field.text(null, "www-data", "");
    private final TextArea file = new TextArea();
    private final VBox fileBox;
    private final Button interpreter = ServicesScope.action("", null);
    private final Button regenerate = ServicesScope.action(t("write it again"), null);
    private final VBox waitSection;
    private String account = "";
    private String policy = "on-failure";
    private int wait = 5;
    private boolean atBoot = true;
    private boolean startNow = true;
    /** True once the file was edited by hand: the choices no longer write over it. */
    private boolean edited;
    private boolean writing;
    private String guessed = "";

    NewServiceCard(String login, Picker picker, Runnable onClose, Creator creator) {
        super(Glyph.Kind.PULSE, CYAN, t("new service"), "", onClose);
        setPrefWidth(760);
        pin(flow);

        for (Field field : List.of(command, arguments, directory, name, description, user)) {
            field.input().textProperty().addListener((observable, before, now) -> update());
        }
        command.input().textProperty().addListener((observable, before, now) -> {
            if (name.text().isBlank() || name.text().equals(guessed)) {
                guessed = guessName(now);
                name.input().setText(guessed);
            }
        });
        interpreter.getStyleClass().add("apps-lit");
        interpreter.setOnAction(event -> splitInterpreter());
        Button browseProgram = smallQuiet(t("browse"), () -> picker.pick(PathKind.PROGRAM, folderOf(command.text()),
                chosen -> {
                    command.input().setText(chosen);
                    if (directory.text().isBlank()) {
                        directory.input().setText(folderOf(chosen));
                    }
                }));
        Button browseFolder = smallQuiet(t("browse"), () -> picker.pick(PathKind.FOLDER, directory.text().isBlank()
                ? folderOf(command.text()) : directory.text().strip(), directory.input()::setText));
        browseProgram.setDisable(picker == null);
        browseFolder.setDisable(picker == null);
        browseProgram.setMinHeight(35);
        browseFolder.setMinHeight(35);
        section(t("what it runs"), new VBox(10, pair(withButton(command, browseProgram), arguments), interpreter,
                pair(withButton(directory, browseFolder), name), description));

        List<Option<String>> accounts = new ArrayList<>();
        accounts.add(new Option<>("", Glyph.Kind.SHIELD, "root", null, AMBER));
        if (login != null && !login.isBlank() && !login.equals("root")) {
            accounts.add(new Option<>(login, Glyph.Kind.USER, login, null, CYAN));
        }
        accounts.add(new Option<>(OTHER, Glyph.Kind.PLUS, t("another"), null, GREY));
        user.setMaxWidth(220);
        Parts.show(user, false);
        Choice<String> who = new Choice<>(accounts, "", value -> {
            account = value;
            Parts.show(user, value.equals(OTHER));
            if (value.equals(OTHER)) {
                user.input().requestFocus();
            }
            update();
        });
        who.setPrefWrapLength(360);
        VBox asWho = section(t("as"), new VBox(8, who, user));

        Toggles<Start> starts = new Toggles<>(List.of(
                new Option<>(Start.BOOT, Glyph.Kind.RESTART, t("at boot"), null, GREEN),
                new Option<>(Start.NOW, Glyph.Kind.PULSE, t("now"), null, GREEN)), List.of(Start.BOOT, Start.NOW),
                (start, on) -> {
                    if (start == Start.BOOT) {
                        atBoot = on;
                    } else {
                        startNow = on;
                    }
                    update();
                });
        starts.setPrefWrapLength(300);
        VBox whenItStarts = section(t("it starts"), starts);
        body().getChildren().removeAll(asWho, whenItStarts);
        add(new HBox(28, asWho, whenItStarts));
        section(t("if it dies"), new Choice<>(SettingsCard.policyOptions(), policy, value -> {
            policy = value;
            update();
        }));
        waitSection = section(t("wait before it comes back"), new Choice<>(SettingsCard.waitOptions(), wait, value -> {
            wait = value;
            update();
        }));

        file.getStyleClass().add("kfield");
        file.setWrapText(false);
        file.setPrefRowCount(16);
        file.setOnKeyTyped(event -> {
            if (!writing) {
                edited = true;
                Parts.show(regenerate, true);
                update();
            }
        });
        Parts.show(regenerate, false);
        regenerate.setOnAction(event -> {
            edited = false;
            Parts.show(regenerate, false);
            update();
        });
        fileBox = new VBox(8, file, regenerate);
        Parts.show(fileBox, false);
        Button show = ServicesScope.action(t("show the file"), null);
        show.setOnAction(event -> {
            boolean shown = !fileBox.isVisible();
            Parts.show(fileBox, shown);
            show.setText(shown ? t("hide the file") : t("show the file"));
        });
        add(new VBox(10, show, fileBox));

        secondary(t("cancel"), onClose);
        primary(t("create"), () -> {
            UnitDraft draft = draft();
            if (!draft.ready() || creator == null) {
                return;
            }
            say(Tone.WORKING, t("creating"));
            creator.create(draft, file.getText(), startNow, trouble -> {
                if (trouble != null) {
                    say(Tone.PROBLEM, trouble);
                } else {
                    say(Tone.DONE, t("done"));
                }
            });
        });
        update();
    }

    private static HBox pair(Node left, Node right) {
        HBox row = new HBox(12, left, right);
        HBox.setHgrow(left, Priority.ALWAYS);
        HBox.setHgrow(right, Priority.ALWAYS);
        ((javafx.scene.layout.Region) left).setPrefWidth(340);
        ((javafx.scene.layout.Region) right).setPrefWidth(340);
        return row;
    }

    private static HBox withButton(Field field, Button button) {
        HBox.setHgrow(field, Priority.ALWAYS);
        HBox row = new HBox(8, field, button);
        row.setAlignment(Pos.BOTTOM_LEFT);
        return row;
    }

    /** Only for the previews: the card as somebody filled it. */
    void fillForPreview(String path, String folder) {
        command.input().setText(path);
        directory.input().setText(folder);
        update();
    }

    private UnitDraft draft() {
        return new UnitDraft(name.text(), description.text(), command.text(), arguments.text(), directory.text(),
                account.equals(OTHER) ? user.text() : account, policy, wait, atBoot);
    }

    /** Everything that follows from the choices: the drawing, the file, what is still missing. */
    private void update() {
        UnitDraft draft = draft();
        Parts.show(waitSection, !policy.equals("no"));
        if (!edited) {
            writing = true;
            file.setText(draft.text());
            writing = false;
        }
        String[] guess = interpreterFor(command.text().strip());
        Parts.show(interpreter, guess != null);
        if (guess != null) {
            interpreter.setText(t("run it with {0}", guess[0]));
        }
        String who = draft.user().isEmpty() ? "root" : draft.user();
        flow.show(draft.name(), draft.workingDirectory().isEmpty() ? who : who + "  ·  " + draft.workingDirectory(),
                atBoot, startNow, policy, wait);
        List<String> problems = draft.problems();
        if (primaryButton() != null) {
            primaryButton().setDisable(!problems.isEmpty() || (account.equals(OTHER) && user.text().isBlank()));
        }
        say(Tone.NOTE, problems.isEmpty() ? "" : t("missing: {0}", problems.get(0)));
    }

    /**
     * Puts the program a script needs in front of it: the script moves to its arguments. Kubo cannot know
     * where Node or Python is on this server, so the usual place is offered and shown, never hidden.
     */
    private void splitInterpreter() {
        String script = command.text().strip();
        String[] guess = interpreterFor(script);
        if (guess == null) {
            return;
        }
        String rest = arguments.text().strip();
        arguments.input().setText(script + (rest.isEmpty() ? "" : " " + rest));
        String kept = name.text();
        command.input().setText(guess[1]);
        name.input().setText(kept);
    }

    /** The program a script of this ending is run with, and where it usually is; null for anything else. */
    private static String[] interpreterFor(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".sh")) {
            return new String[]{"bash", "/bin/bash"};
        }
        if (lower.endsWith(".js") || lower.endsWith(".mjs") || lower.endsWith(".cjs")) {
            return new String[]{"node", "/usr/bin/node"};
        }
        if (lower.endsWith(".py")) {
            return new String[]{"python3", "/usr/bin/python3"};
        }
        if (lower.endsWith(".php")) {
            return new String[]{"php", "/usr/bin/php"};
        }
        if (lower.endsWith(".rb")) {
            return new String[]{"ruby", "/usr/bin/ruby"};
        }
        return null;
    }

    /** A name from what it runs: run.sh in /opt/backup is "backup", server.js is "server". */
    private static String guessName(String path) {
        String trimmed = path == null ? "" : path.strip();
        if (trimmed.isEmpty()) {
            return "";
        }
        String[] parts = trimmed.split("/");
        if (parts.length == 0) {
            return "";
        }
        String last = parts[parts.length - 1];
        int dot = last.lastIndexOf('.');
        String base = dot > 0 ? last.substring(0, dot) : last;
        if ((base.equals("run") || base.equals("start") || base.equals("main") || base.equals("index"))
                && parts.length >= 2 && !parts[parts.length - 2].isEmpty()) {
            base = parts[parts.length - 2];
        }
        String cleaned = base.replaceAll("[^A-Za-z0-9_.@-]", "-");
        return UnitDraft.validName(cleaned) ? cleaned : "";
    }

    private static String folderOf(String path) {
        String trimmed = path == null ? "" : path.strip();
        int slash = trimmed.lastIndexOf('/');
        return trimmed.startsWith("/") && slash > 0 ? trimmed.substring(0, slash) : null;
    }
}
