package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.model.services.DropIn;
import com.kubo.model.services.ServiceUnit;
import com.kubo.services.ServiceCommands;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.layout.VBox;

import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

/**
 * The service's own settings, in a file beside the one its package shipped: what happens when it dies, drawn, and
 * the file itself behind one word.
 *
 * <p>The package's file is never touched. systemd reads this one after it, so what is written here wins, and
 * removing it puts the service back as the package left it. Each choice writes its line into the text, so what is
 * about to be saved can be read before it is saved.
 */
final class SettingsCard extends KuboCard {

    /** What the card asks the screen to do. Each callback is called with null when it worked. */
    interface Hands {
        void save(String content, Consumer<String> done);

        void remove(Consumer<String> done);
    }

    static final int[] WAITS = {1, 5, 10, 30};

    private final RestartFlow flow = new RestartFlow();
    private final TextArea text = new TextArea();
    private final VBox file;
    private final Choice<String> policies;
    private final Choice<Integer> waits;
    private final VBox waitSection;
    private final String unit;
    private final String policyNow;
    private final int waitNow;
    private final String before;

    /**
     * @param current   what the file holds now, or empty when it has none
     * @param restart   the policy systemd uses now, from the unit and every file beside it
     * @param restartIn how long it waits now, in systemd's words
     */
    SettingsCard(String name, String path, String current, String restart, String restartIn, ServiceUnit service,
                 Hands hands, Runnable onClose) {
        super(Glyph.Kind.WRENCH, CYAN, name, "", onClose);
        setMark(t("settings"));
        setPrefWidth(660);
        this.unit = name;
        this.policyNow = restart == null || restart.isBlank() ? "no" : restart;
        Duration wait = restartIn == null ? null : ServiceCommands.parseDuration(restartIn);
        this.waitNow = wait == null ? -1 : (int) Math.min(3600, Math.round(wait.toMillis() / 1000.0));
        boolean exists = current != null && !current.isBlank();
        before = exists ? current.strip() + "\n" : DropIn.SECTION + "\n";
        text.setText(before);
        pin(flow);

        policies = new Choice<>(policyOptions(), policyNow, value -> {
            text.setText(DropIn.with(text.getText(), "Restart", value));
            redraw();
        });
        section(t("if it dies"), policies);
        waits = new Choice<>(waitOptions(), waitNow, value -> {
            text.setText(DropIn.with(text.getText(), "RestartSec", value + "s"));
            redraw();
        });
        waitSection = section(t("wait before it comes back"), waits);

        text.getStyleClass().add("kfield");
        text.setWrapText(false);
        text.setPrefRowCount(7);
        text.textProperty().addListener((observable, was, now) -> redraw());
        file = new VBox(8, line(path), text);
        Parts.show(file, false);
        Button show = ServicesScope.action(t("show the file"), null);
        show.setOnAction(event -> {
            boolean shown = !file.isVisible();
            Parts.show(file, shown);
            show.setText(shown ? t("hide the file") : t("show the file"));
        });
        add(new VBox(10, show, file));

        Button remove = secondary(t("remove"), () -> { });
        Parts.show(remove, exists);
        remove.setOnAction(event -> {
            say(Tone.WORKING, t("removing"));
            remove.setDisable(true);
            hands.remove(trouble -> {
                remove.setDisable(false);
                if (trouble == null) {
                    text.setText(DropIn.SECTION + "\n");
                    Parts.show(remove, false);
                }
                say(trouble == null ? Tone.DONE : Tone.PROBLEM, trouble == null ? t("removed") : trouble);
            });
        });
        primary(t("save"), () -> {
            say(Tone.WORKING, t("saving"));
            hands.save(text.getText(), trouble -> {
                say(trouble == null ? Tone.DONE : Tone.PROBLEM, trouble == null ? t("applied") : trouble);
                if (trouble == null) {
                    Parts.show(remove, true);
                }
            });
        });
        redraw();
    }

    static List<Option<String>> policyOptions() {
        return List.of(new Option<>("no", Glyph.Kind.CROSS, t("stays down"), null, GREY),
                new Option<>("on-failure", Glyph.Kind.SHIELD_CHECK, t("back after an error"), null, GREEN),
                new Option<>("always", Glyph.Kind.RESTART, t("always back"), null, GREEN));
    }

    static List<Option<Integer>> waitOptions() {
        return java.util.Arrays.stream(WAITS).mapToObj(seconds -> new Option<>(seconds, Glyph.Kind.CLOCK,
                seconds + " s", null, CYAN)).toList();
    }

    /** The drawing and the tiles, as the text stands. */
    private void redraw() {
        String policy = DropIn.valueOf(text.getText(), "Restart");
        String shown = policy == null ? policyNow : policy;
        policies.pick(shown, false);
        String said = DropIn.valueOf(text.getText(), "RestartSec");
        Duration wait = said == null ? null : ServiceCommands.parseDuration(said.matches("[0-9.]+") ? said + "s" : said);
        int seconds = wait == null ? waitNow : (int) Math.round(wait.toMillis() / 1000.0);
        waits.pick(seconds, false);
        Parts.show(waitSection, !shown.equals("no"));
        flow.show(unit, "", null, null, shown, seconds);
        if (primaryButton() != null) {
            primaryButton().setDisable(DropIn.saysNothing(text.getText()) || text.getText().equals(before));
        }
    }

    /** Only for the previews. */
    void showFileForPreview() {
        Parts.show(file, true);
    }
}
