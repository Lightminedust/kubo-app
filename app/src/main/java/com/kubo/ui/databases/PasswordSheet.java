package com.kubo.ui.databases;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Store;
import com.kubo.ui.Sheet;
import java.util.function.BiConsumer;
import javafx.application.Platform;
import javafx.scene.control.TextField;

/** The password a database asks for. It stays in memory as long as the screen is open. */
final class PasswordSheet extends Sheet {

    private final Field user = Field.text(null, t("only when it has users"), "");
    private final Field password = Field.password(null, t("password"));

    PasswordSheet(Store store, Runnable close, BiConsumer<String, char[]> act) {
        super(t("password of {0}", store.full()), close);
        setSubtitle(store.kind().word());
        section(t("password"), password);
        section(t("user"), user);
        Runnable go = () -> {
            if (password.text().isEmpty()) {
                password.say(t("the password first"), false);
                return;
            }
            char[] typed = password.text().toCharArray();
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("asking"));
            act.accept(user.text().strip(), typed);
        };
        primary(t("open"), go);
        for (Field field : java.util.List.of(password, user)) {
            if (field.input() instanceof TextField input) {
                input.setOnAction(event -> go.run());
            }
        }
        Platform.runLater(() -> password.input().requestFocus());
    }

    void refused(String why) {
        password.input().clear();
        primaryButton().setDisable(false);
        say(Tone.PROBLEM, why);
    }
}
