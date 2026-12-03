package com.kubo.ui.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.redis.RedisService;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.application.Platform;
import javafx.scene.control.PasswordField;

import java.util.List;
import java.util.function.Consumer;

/**
 * Asks for the password a Redis with {@code requirepass} wants.
 *
 * <p>The text never leaves this card as a String that could linger: it is read as a char array, handed straight to
 * the service, and wiped there once Redis has answered. Nothing is written to disk: unlike an SSH password, a Redis
 * password is never offered for saving.
 */
final class RedisPasswordCard extends KuboCard {

    RedisPasswordCard(List<RedisService.Detected> locked, String problem, Consumer<char[]> onSubmit) {
        super(Glyph.Kind.LOCK, RED, t("the redis password"), "", null);
        String names = locked.stream().map(item -> item.status().where()).distinct()
                .reduce((a, b) -> a + ", " + b).orElse("redis");
        setSubtitle(names);
        setPrefWidth(500);
        Field field = Field.password(null, "requirepass");
        section(t("password"), field);
        if (problem != null && !problem.isBlank()) {
            say(Tone.PROBLEM, lower(problem));
        }
        Runnable submit = () -> {
            String typed = field.text();
            if (typed.isEmpty()) {
                field.say(t("the password first"), false);
                return;
            }
            primaryButton().setDisable(true);
            field.input().setDisable(true);
            say(Tone.WORKING, t("asking redis"));
            char[] password = typed.toCharArray();
            field.input().clear();
            onSubmit.accept(password);
        };
        primary(t("unlock"), submit);
        if (field.input() instanceof PasswordField input) {
            input.setOnAction(event -> submit.run());
        }
        Platform.runLater(() -> field.input().requestFocus());
    }

    private static String lower(String text) {
        if (text.chars().filter(Character::isLetter).allMatch(Character::isUpperCase)) {
            return text.toLowerCase(java.util.Locale.ROOT);
        }
        return Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }
}
