package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.github.GitHubKeys;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Sheet;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * The public keys somebody shows on GitHub, found from their name: they are read a moment after it is typed. Those found are
 * taken, unless they are turned off or the account has them.
 */
final class GitHubPick extends VBox {

    /** Where the keys of a name are read. */
    interface Source {
        List<String> of(String name) throws IOException;
    }

    /** How long after the last letter the keys are looked for. */
    private static final Duration TYPED = Duration.millis(700);

    private final KuboCard.Field name = KuboCard.Field.text(null, t("their name on github"), "");
    private final VBox keys = new VBox(10);
    private final Source source;
    private final Predicate<String> held;
    private final Runnable onChange;
    private final PauseTransition typed = new PauseTransition(TYPED);
    private Consumer<String> onFound = found -> {
    };
    private final List<String> taken = new ArrayList<>();
    private String asked = "";

    /**
     * @param held     whether the account already has the key of this fingerprint
     * @param onChange called when what is taken is no longer the same
     */
    GitHubPick(Source source, Predicate<String> held, Runnable onChange) {
        super(10);
        this.source = source;
        this.held = held;
        this.onChange = onChange;
        typed.setOnFinished(event -> search());
        name.input().textProperty().addListener((observable, before, now) -> {
            if (!now.strip().equals(asked)) {
                forget();
                typed.playFromStart();
            }
        });
        name.input().setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER && asked.isEmpty()) {
                search();
                event.consume();
            }
        });
        Sheet.show(keys, false);
        getChildren().addAll(name, keys);
    }

    /** Called with the name whose keys were found. */
    void setOnFound(Consumer<String> onFound) {
        this.onFound = onFound;
    }

    /** The keys that are taken, as authorized_keys has them. */
    List<String> taken() {
        return List.copyOf(taken);
    }

    KuboCard.Field field() {
        return name;
    }

    private void forget() {
        asked = "";
        taken.clear();
        name.say("", true);
        keys.getChildren().clear();
        Sheet.show(keys, false);
        onChange.run();
    }

    private void search() {
        typed.stop();
        String wanted = name.text().strip();
        if (wanted.isEmpty() || wanted.equals(asked) || !GitHubKeys.validName(wanted)) {
            return;
        }
        asked = wanted;
        name.say(t("asking github"), true);
        Thread thread = new Thread(() -> {
            List<String> keys = List.of();
            String trouble = null;
            try {
                keys = source.of(wanted);
            } catch (IOException | RuntimeException e) {
                trouble = e.getMessage() == null ? t("github does not answer") : e.getMessage();
            }
            List<String> found = keys;
            String why = trouble;
            Platform.runLater(() -> {
                // Another name was typed since.
                if (asked.equals(wanted)) {
                    found(wanted, found, why);
                }
            });
        }, "kubo-github-keys");
        thread.setDaemon(true);
        thread.start();
    }

    void found(String wanted, List<String> read, String trouble) {
        forget();
        asked = wanted;
        if (trouble != null || read.isEmpty()) {
            name.say(trouble != null ? trouble : t("{0} shows no key there", wanted), false);
            return;
        }
        for (String line : read) {
            AuthorizedKey key = AuthorizedKey.parse(0, line);
            String end = "… " + key.fingerprint().substring(Math.max(0, key.fingerprint().length() - 10));
            if (held.test(key.fingerprint())) {
                keys.getChildren().add(Sheet.quiet(AccountWords.type(key) + "  " + end + "  " + t("it has this key already")));
                continue;
            }
            taken.add(line);
            keys.getChildren().add(new Sheet.Check(AccountWords.type(key), end, true, on -> {
                taken.remove(line);
                if (on) {
                    taken.add(line);
                }
                onChange.run();
            }));
        }
        name.say(read.size() == 1 ? t("1 key found") : t("{0} keys found", read.size()), true);
        // One key is that one: there is nothing to choose.
        Sheet.show(keys, read.size() > 1 || taken.isEmpty());
        onFound.accept(wanted);
        onChange.run();
    }
}
