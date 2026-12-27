package com.kubo.ui.secrets;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.ui.Sheet;
import javafx.scene.control.TextField;

import java.util.List;
import java.util.function.Consumer;

/** Gives a passphrase to a key that has none. */
final class LockSheet extends Sheet {

    private final Field phrase = Field.password(null, t("passphrase"));
    private final Field again = Field.password(null, Words.context("passphrase", "the same again"));
    private Consumer<char[]> lock = typed -> { };

    LockSheet(String key, Runnable close) {
        super(t("lock {0}", key), close);
        section(t("passphrase"), phrase);
        section(Words.context("passphrase", "the same again"), again);
        section(t("then"), tone(words(t("a script or a scheduled task that uses this key alone no longer can")), "warn"));
        for (Field field : List.of(phrase, again)) {
            field.input().textProperty().addListener((observable, before, now) -> update());
            if (field.input() instanceof TextField input) {
                input.setOnAction(event -> go());
            }
        }
        primary(t("lock it"), this::go).setDisable(true);
        phrase.input().requestFocus();
    }

    void setOnLock(Consumer<char[]> lock) {
        this.lock = lock;
    }

    private boolean ready() {
        return phrase.text().length() >= 5 && phrase.text().equals(again.text());
    }

    private void update() {
        phrase.say(phrase.text().isEmpty() || phrase.text().length() >= 5 ? "" : t("5 characters at least"), false);
        again.say(again.text().isEmpty() || again.text().equals(phrase.text()) ? "" : t("not the same"), false);
        primaryButton().setDisable(!ready());
    }

    private void go() {
        if (!ready() || primaryButton().isDisabled()) {
            return;
        }
        char[] typed = phrase.text().toCharArray();
        phrase.input().clear();
        again.input().clear();
        primaryButton().setDisable(true);
        say(Tone.WORKING, t("locking the key"));
        lock.accept(typed);
    }

    void refused(String why) {
        say(Tone.PROBLEM, why);
    }
}
