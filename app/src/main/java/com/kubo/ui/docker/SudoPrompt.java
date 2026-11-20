package com.kubo.ui.docker;

import com.kubo.privilege.Privilege;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.application.Platform;
import javafx.scene.control.PasswordField;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Asks for the sudo password once, when a root action needs it. The password is checked with a harmless
 * {@code sudo true} before it is kept, and it never leaves memory.
 */
public final class SudoPrompt extends KuboCard {

    private final Privilege privilege;
    private final Field field = Field.password(null, "the sudo password");
    private final Runnable onCancel;

    /**
     * @param verify  runs a command and hands back its success on the UI thread (used to check the password)
     * @param onReady called once the password is accepted
     */
    public SudoPrompt(Privilege privilege, java.util.function.BiConsumer<Privilege.Command, Consumer<Boolean>> verify,
               Runnable onReady, Runnable onCancel) {
        super(Glyph.Kind.KEY, AMBER, "root is needed", "this runs as root, through sudo", onCancel);
        this.privilege = privilege;
        this.onCancel = onCancel;
        setPrefWidth(460);
        section("your sudo password", "kept in memory for this session only, never on disk, and checked with a "
                + "harmless sudo true before anything else is sent.", field);
        primary("go ahead as root", () -> submit(verify, onReady));
        if (field.input() instanceof PasswordField input) {
            input.setOnAction(event -> submit(verify, onReady));
        }
        Platform.runLater(() -> field.input().requestFocus());
    }

    private void submit(java.util.function.BiConsumer<Privilege.Command, Consumer<Boolean>> verify, Runnable onReady) {
        if (field.text().isEmpty()) {
            field.say("the password first", false);
            return;
        }
        char[] password = field.text().toCharArray();
        field.input().clear();
        privilege.setPassword(password);
        java.util.Arrays.fill(password, '\0');
        field.say("", true);
        field.input().setDisable(true);
        say(Tone.WORKING, "asking sudo");
        verify.accept(privilege.verifyPassword(), ok -> {
            field.input().setDisable(false);
            if (ok) {
                say(Tone.DONE, "accepted");
                onReady.run();
            } else {
                privilege.wipe();
                say(Tone.PROBLEM, "wrong password, or this account may not use sudo");
                Platform.runLater(() -> field.input().requestFocus());
            }
        });
    }

    void cancel() {
        onCancel.run();
    }

    /**
     * A cover that runs {@code action} once root is ready, asking for the password first if needed.
     */
    static void ensureRoot(Privilege privilege, Supplier<SudoPrompt> prompt, Runnable ifReady) {
        if (privilege.needsPassword()) {
            prompt.get();
        } else {
            ifReady.run();
        }
    }
}
