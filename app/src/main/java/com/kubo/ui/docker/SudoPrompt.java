package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.SudoAnswer;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.application.Platform;
import javafx.scene.control.PasswordField;

import java.util.function.Consumer;

/**
 * Asks for the sudo password once, when a root action needs it. The password is checked with a harmless
 * {@code sudo true} before it is kept, and it never leaves memory.
 */
public final class SudoPrompt extends KuboCard {

    private final Privilege privilege;
    private final Field field = Field.password(null, t("the sudo password"));
    private final Runnable onCancel;

    /**
     * @param verify  runs a command and hands back its success on the UI thread (used to check the password)
     * @param onReady called once the password is accepted
     */
    public SudoPrompt(Privilege privilege, java.util.function.BiConsumer<Privilege.Command, Consumer<com.kubo.command.CommandEntry>> verify,
               Runnable onReady, Runnable onCancel) {
        super(Glyph.Kind.KEY, AMBER, t("root is needed"), "", onCancel);
        this.privilege = privilege;
        this.onCancel = onCancel;
        setPrefWidth(460);
        if (privilege.access() == com.kubo.privilege.RootAccess.SYSTEM_ASKS) {
            primary(t("get the rights from {0}", com.kubo.platform.Host.isWindows() ? "Windows" : "macOS"), () -> ask(onReady));
            return;
        }
        section(t("your sudo password"), field);
        primary(t("go ahead as root"), () -> submit(verify, onReady));
        if (field.input() instanceof PasswordField input) {
            input.setOnAction(event -> submit(verify, onReady));
        }
        Platform.runLater(() -> field.input().requestFocus());
    }

    private void submit(java.util.function.BiConsumer<Privilege.Command, Consumer<com.kubo.command.CommandEntry>> verify, Runnable onReady) {
        if (field.text().isEmpty()) {
            field.say(t("the password first"), false);
            return;
        }
        char[] password = field.text().toCharArray();
        field.input().clear();
        privilege.setPassword(password);
        java.util.Arrays.fill(password, '\0');
        field.say("", true);
        field.input().setDisable(true);
        say(Tone.WORKING, t("asking sudo"));
        verify.accept(privilege.verifyPassword(), entry -> answered(entry, onReady));
    }

    /** The system asks in a window of its own: what is answered there is waited for. */
    private void ask(Runnable onReady) {
        say(Tone.WORKING, t("waiting for your answer"));
        Thread asking = new Thread(() -> {
            String why = com.kubo.here.Twin.ask();
            Platform.runLater(() -> {
                if (why == null) {
                    privilege.grant();
                    say(Tone.DONE, t("accepted"));
                    onReady.run();
                } else {
                    say(Tone.PROBLEM, why.equals(com.kubo.here.Twin.REFUSED) ? t("refused") : why);
                }
            });
        }, "kubo-asks-owner");
        asking.setDaemon(true);
        asking.start();
    }

    /** What sudo said, told apart: a wrong password, an account sudo will never serve, or no answer at all. */
    private void answered(CommandEntry entry, Runnable onReady) {
        field.input().setDisable(false);
        switch (SudoAnswer.of(entry)) {
            case ACCEPTED -> {
                say(Tone.DONE, t("accepted"));
                onReady.run();
            }
            case WRONG_PASSWORD -> {
                privilege.wipe();
                field.say(t("wrong password"), false);
                say(Tone.PROBLEM, t("wrong password"));
                Platform.runLater(() -> field.input().requestFocus());
            }
            case NOT_ALLOWED -> {
                // The password was right: sudo will never serve this account, so the card stops asking.
                privilege.refuse();
                setAccent(Glyph.Kind.LOCK, RED);
                setTitle(t("no sudo for this account"));
                showBody(false);
                clearActions();
                primary(t("close"), onCancel);
                say(Tone.PROBLEM, t("not in the sudoers"));
            }
            case NO_ANSWER -> {
                privilege.wipe();
                say(Tone.PROBLEM, t("the server does not answer"));
            }
            case OTHER -> {
                privilege.wipe();
                String said = SudoAnswer.said(entry);
                say(Tone.PROBLEM, said.isEmpty() ? t("refused") : said);
            }
        }
    }

    /** Only for the previews: what the card says after sudo answered. */
    void answerForPreview(CommandEntry entry) {
        answered(entry, () -> { });
    }

    void cancel() {
        onCancel.run();
    }
}
