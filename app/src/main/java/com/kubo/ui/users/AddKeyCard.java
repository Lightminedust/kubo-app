package com.kubo.ui.users;

import com.kubo.keys.KeyRing;
import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Adding a key that may sign in as an account: one of this computer's keys in a click, or pasted, or read from a
 * .pub file. The card shows the key it understood before anything is sent: its type, its fingerprint, its name.
 * A private key pasted by mistake is refused here, and never leaves this computer.
 */
final class AddKeyCard extends KuboCard {

    private final Account account;
    private final TextArea key = new TextArea();
    private final Field field = new Field(null, key);
    private final HBox understood = new HBox(10);

    AddKeyCard(Account account, Runnable onClose, Consumer<String> onAdd) {
        this(account, List.of(), onClose, onAdd);
    }

    /**
     * @param mine the keys of this computer kubo knows, offered first: one click puts the public half in
     */
    AddKeyCard(Account account, List<KeyRing.Entry> mine, Runnable onClose, Consumer<String> onAdd) {
        super(Glyph.Kind.KEY, VIOLET, "add a key", "it signs in as " + account.name() + " from then on", onClose);
        this.account = account;

        if (!mine.isEmpty()) {
            List<Option<String>> options = new ArrayList<>();
            for (KeyRing.Entry entry : mine) {
                boolean held = account.holds(entry.fingerprint());
                String state = entry.publicOnly() ? "public half" : entry.protection().equals("passphrase")
                        ? "locked" : "no passphrase";
                options.add(new Option<>(entry.publicLine(), Glyph.Kind.KEY, entry.name(), entry.shortType() + "  ·  "
                        + state, VIOLET, held ? account.name() + " already has this key" : null));
            }
            section("from my keys", "the keys of this computer that kubo knows. my keys, on the connection screen, "
                    + "makes new ones.", new Choice<>(options, null, line -> key.setText(line)));
        }

        key.setWrapText(true);
        key.setPrefRowCount(3);
        key.setPromptText("ssh-ed25519 AAAAC3Nza… you@laptop");
        key.textProperty().addListener((observable, before, now) -> update());
        Button file = ghost("a .pub file…");
        file.setGraphic(Glyph.of(Glyph.Kind.FILE, 12, GREY));
        file.setOnAction(event -> readFile());
        VBox paste = new VBox(8, field, file);
        section(mine.isEmpty() ? "the key" : "or paste it", "only the public half: the line of the .pub file. "
                + "the private key stays on the computer it belongs to.", paste);

        understood.setAlignment(Pos.CENTER_LEFT);
        understood.getStyleClass().add("kunderstood");
        understood.setPadding(new Insets(10, 12, 10, 12));
        understood.setVisible(false);
        understood.setManaged(false);
        add(understood);

        primary("add it", () -> {
            if (AuthorizedKey.problem(key.getText()) == null) {
                say(Tone.WORKING, "adding the key to " + account.name());
                onAdd.accept(key.getText().strip());
            }
        }).setDisable(true);
    }

    private void readFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose a public key");
        chooser.getExtensionFilters().addAll(new FileChooser.ExtensionFilter("Public keys", "*.pub"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        File ssh = Path.of(System.getProperty("user.home"), ".ssh").toFile();
        if (ssh.isDirectory()) {
            chooser.setInitialDirectory(ssh);
        }
        File picked = chooser.showOpenDialog(getScene().getWindow());
        if (picked == null) {
            return;
        }
        try {
            if (picked.length() > 16_384) {
                field.say("that file is too large to be a public key", false);
                return;
            }
            key.setText(Files.readString(picked.toPath(), StandardCharsets.UTF_8).strip());
        } catch (IOException e) {
            field.say("it could not be read: " + e.getMessage(), false);
        }
    }

    void failed(String trouble) {
        say(Tone.PROBLEM, trouble);
    }

    /** Only for the previews. */
    void fillForPreview(String text) {
        key.setText(text);
    }

    private void update() {
        String text = key.getText() == null ? "" : key.getText().strip();
        String trouble = text.isEmpty() ? null : AuthorizedKey.problem(text);
        field.say(trouble == null ? "" : trouble, false);
        AuthorizedKey parsed = trouble == null && !text.isEmpty() ? AuthorizedKey.parse(0, text) : null;
        understood.getChildren().clear();
        boolean shown = parsed != null;
        understood.setVisible(shown);
        understood.setManaged(shown);
        if (shown) {
            boolean held = account.holds(parsed.fingerprint());
            Label type = new Label(parsed.type().replace("ssh-", ""));
            type.getStyleClass().add("ktile-title");
            Label print = new Label(parsed.fingerprint());
            print.getStyleClass().add("ktile-line");
            Label name = new Label(parsed.comment().isBlank() ? "no name" : parsed.comment());
            name.getStyleClass().add("ktile-line");
            VBox words = new VBox(2, type, print, name);
            words.setMinWidth(0);
            HBox.setHgrow(words, Priority.ALWAYS);
            understood.getChildren().addAll(Glyph.badge(Glyph.Kind.KEY, 34, held ? AMBER : GREEN), words);
            if (held) {
                understood.getChildren().add(locked("already in", account.name() + " already has this key"));
            }
        }
        if (primaryButton() != null) {
            primaryButton().setDisable(parsed == null || account.holds(parsed.fingerprint()));
        }
    }
}
