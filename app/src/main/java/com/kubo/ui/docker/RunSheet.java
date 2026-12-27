package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.DockerCommands;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Yard;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.paint.Color;

/** An image started as it is: what it is called, and by which port of the server it is reached. */
final class RunSheet extends Sheet {

    private final YardDesk desk;
    private final YardStrip strip = new YardStrip();
    private final Field image = Field.text(null, "nginx:alpine", "");
    private final Field name = Field.text(null, t("optional"), "");
    private final Field outside = Field.text(null, "", "");
    private final Field inside = Field.text(null, "", "");
    private final Segments<Boolean> local;

    RunSheet(YardDesk desk) {
        super(t("run a container"), desk::hide);
        this.desk = desk;
        pin(strip);
        section(t("image"), image);
        section(t("name"), name);
        HBox ports = new HBox(12, outside, quiet("→"), inside);
        ports.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(outside, Priority.ALWAYS);
        HBox.setHgrow(inside, Priority.ALWAYS);
        section(t("server → container"), ports);
        Yard yard = desk.yard();
        local = new Segments<>(List.of(new Cell<>(true, t("this server only")), new Cell<>(false, t("everyone"),
                yard.around().walled() && !yard.around().guarded() ? t("docker lets it in, whatever {0} says", BoxWords.wall(yard)) : "")), true,
                value -> draw());
        section(t("who comes in"), local);
        primary(t("run it"), this::go);
        for (Field field : List.of(image, outside, inside)) {
            field.input().textProperty().addListener((observable, before, now) -> {
                field.say("", true);
                suggest();
                draw();
            });
        }
        suggest();
        draw();
        Platform.runLater(() -> image.input().requestFocus());
    }

    /** The port an image usually answers on, shown where it would be typed; nothing for one Kubo does not know. */
    private void suggest() {
        String typed = image.text().strip();
        int usual = UsualPorts.of(typed.isEmpty() ? image.input().getPromptText() : typed);
        inside.input().setPromptText(usual == 0 ? "" : String.valueOf(usual));
        outside.input().setPromptText(usual == 0 ? "" : String.valueOf(usual < 1024 ? 8000 + usual : usual));
    }

    private static int number(String text) {
        try {
            int value = Integer.parseInt(text.strip());
            return value < 1 || value > 65535 ? 0 : value;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void draw() {
        Yard yard = desk.yard();
        int port = number(outside.text());
        boolean here = local.chosen();
        List<Stop> stops = new ArrayList<>();
        List<Tie> ties = new ArrayList<>();
        Color colour = port == 0 ? FineSigns.DEAD : here ? MapSigns.GREEN : MapSigns.AMBER;
        if (port > 0) {
            stops.add(here ? Stop.of(Sign.SERVER, MapSigns.GREEN, t("this server"), "") : Stop.of(Sign.GLOBE, MapSigns.MAGENTA, t("internet"), ""));
            ties.add(Tie.of(colour));
            if (!here && yard.around().walled()) {
                boolean lets = yard.around().lets(port);
                stops.add(new Stop(Sign.SHIELD, lets ? MapSigns.CYAN : FineSigns.DEAD, BoxWords.wall(yard), lets ? t("lets it in") : t("not asked"),
                        "", 0, !lets));
                ties.add(Tie.of(colour));
            }
            stops.add(new Stop(Sign.CHIP, colour, String.valueOf(port), "", "", 0, false));
            ties.add(Tie.of(colour));
        }
        String typed = image.text().strip();
        String shown = typed.isEmpty() ? t("container") : (BoxWords.program(typed) + " " + Box.tag(typed)).strip();
        int in = number(inside.text());
        stops.add(new Stop(Sign.BOX, typed.isEmpty() ? FineSigns.DEAD : FineSigns.VIOLET, name.text().isBlank() ? shown : name.text().strip(),
                in == 0 ? "" : t("inside {0}", String.valueOf(in)), "", 0, typed.isEmpty()));
        strip.show(stops, ties);
    }

    private void go() {
        if (DockerCommands.imageProblem(image.text()).isPresent()) {
            image.say(image.text().isBlank() ? t("an image first") : t("letters, digits and . _ - / : @"), false);
            return;
        }
        List<String> ports = List.of();
        if (!outside.text().isBlank() || !inside.text().isBlank()) {
            Optional<String> mapping = DockerCommands.portMapping(outside.text(), inside.text(), local.chosen());
            if (mapping.isEmpty()) {
                inside.say(t("1 to 65535"), false);
                return;
            }
            ports = List.of(mapping.get());
        }
        String its = image.text().strip();
        String called = name.text().strip();
        List<String> open = ports;
        body().setDisable(true);
        primaryButton().setDisable(true);
        say(Tone.WORKING, t("downloading and starting"));
        strip.show(List.of(Stop.of(Sign.LAYERS, FineSigns.VIOLET, t("layers"), ""),
                Stop.box(FineSigns.VIOLET, called.isEmpty() ? its : called, "", 0)),
                List.of(Tie.of(FineSigns.VIOLET)));
        strip.at(0);
        desk.send(this, t("run {0}", its), () -> desk.docker().run(its, called, open), t("{0} started", called.isEmpty() ? its : called), null,
                why -> {
            if (why != null) {
                body().setDisable(false);
                primaryButton().setDisable(false);
                strip.at(-1);
                draw();
                say(Tone.PROBLEM, why);
            }
        });
    }

    /** Only for the previews. */
    void fillForPreview(String its, String called, String host, String in, boolean here) {
        image.input().setText(its);
        name.input().setText(called);
        outside.input().setText(host);
        inside.input().setText(in);
        local.choose(here);
        draw();
    }
}
