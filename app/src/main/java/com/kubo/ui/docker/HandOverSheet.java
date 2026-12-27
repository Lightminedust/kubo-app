package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Jobs;
import com.kubo.docker.Recipe;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.EnvVar;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Stack;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Parts;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.List;
import java.util.Map;
import javafx.application.Platform;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;

/** A Compose file made from a container somebody started by hand, and the container given to it. */
final class HandOverSheet extends Sheet {

    private final YardDesk desk;
    private final YardStrip strip = new YardStrip();
    private final Label text = quiet("");
    private final Label left = tone(quiet(""), "warn");
    private final Field folder = Field.text(null, "/srv/…", "");
    private Box box;
    private Maker maker;
    private Stack.Tool tool = Stack.Tool.NONE;
    private boolean ready;

    /** @param alone those started by hand */
    HandOverSheet(YardDesk desk, List<Box> alone) {
        super(t("make a compose file"), desk::hide);
        this.desk = desk;
        pin(strip);
        if (alone.size() > 1) {
            List<Cell<Box>> cells = alone.stream().limit(12).map(one -> new Cell<>(one, one.called())).toList();
            section(t("container"), new Segments<>(cells, alone.get(0), Math.min(4, cells.size()), this::take));
        }
        section(t("folder"), folder);
        text.setWrapText(false);
        ScrollPane scroll = Parts.scroll(text);
        scroll.setPrefViewportHeight(196);
        scroll.setMinHeight(120);
        section("compose.yml", lines(List.of(scroll, left)));
        show(left, false);
        primary(t("hand it over"), this::go);
        secondary(t("copy the text"), () -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(written());
            Clipboard.getSystemClipboard().setContent(content);
            say(Tone.DONE, t("copied"));
        });
        folder.input().textProperty().addListener((observable, before, now) -> draw());
        take(alone.get(0));
    }

    private void take(Box one) {
        box = one;
        ready = false;
        maker = desk.maker(one);
        folder.input().setText("/srv/" + project());
        text.setText("");
        show(left, false);
        primaryButton().setDisable(true);
        say(Tone.WORKING, t("reading"));
        draw();
        maker.prepare(desk.yard(), null, () -> {
            if (box != one || desk.docker() == null) {
                return;
            }
            if (!maker.trouble().isEmpty()) {
                say(Tone.PROBLEM, maker.trouble());
                return;
            }
            // Which Compose there is, is only known once a stack is looked for.
            desk.reader().opened().execute(() -> {
                Stack its = null;
                try {
                    its = desk.docker().stack(project(), Stack.asleep(project(), place(), List.of(file())));
                } catch (RuntimeException e) {
                    Platform.runLater(() -> say(Tone.PROBLEM, YardReader.reason(e)));
                }
                Stack.Tool found = its == null ? Stack.Tool.NONE : its.tool();
                Platform.runLater(() -> ready(one, found));
            });
        });
    }

    private void ready(Box one, Stack.Tool found) {
        if (box != one) {
            return;
        }
        tool = found;
        ready = true;
        text.setText(masked());
        List<String> lost = maker.recipe().left();
        left.setText(t("not carried over: {0}", String.join(", ", lost)));
        show(left, !lost.isEmpty());
        say(tool == Stack.Tool.NONE ? Tone.PROBLEM : Tone.NOTE, tool == Stack.Tool.NONE ? t("no compose on this server")
                : t("made again, cut while it starts"));
        primaryButton().setDisable(tool == Stack.Tool.NONE);
        draw();
    }

    private String project() {
        return Recipe.project(box.called());
    }

    private String place() {
        String its = folder.text().strip();
        return its.length() > 1 && its.endsWith("/") ? its.substring(0, its.length() - 1) : its;
    }

    private String file() {
        return place() + "/compose.yml";
    }

    private String written() {
        return maker == null || maker.recipe() == null ? "" : maker.recipe().compose(box.facts().image(), Recipe.service(box.facts().image()));
    }

    /** As it will be written, but for what nobody should read over a shoulder. */
    private String masked() {
        String its = written();
        for (Map.Entry<String, String> one : maker.recipe().variables().entrySet()) {
            if (!one.getValue().isBlank() && EnvVar.parse(one.getKey() + "=" + one.getValue()).sensitive()) {
                its = its.replace(one.getValue(), "••••••");
            }
        }
        return its;
    }

    private void draw() {
        strip.show(List.of(Stop.box(BoxWords.colour(box), box.called(), Words.context("container", "started by hand"),
                BoxWords.share(desk.yard(), box)),
                Stop.of(Sign.FILE, FineSigns.VIOLET, "compose.yml", place()), Stop.box(MapSigns.GREEN, box.called(), t("from its file"),
                        BoxWords.share(desk.yard(), box))), List.of(Tie.of(FineSigns.VIOLET), Tie.of(MapSigns.GREEN)));
    }

    private void go() {
        if (!ready || desk.taken(this)) {
            return;
        }
        if (!place().matches("/[^:]+")) {
            say(Tone.PROBLEM, t("a folder starts with /"));
            return;
        }
        primaryButton().setDisable(true);
        say(Tone.WORKING, t("reading"));
        String path = file();
        desk.reader().opened().execute(() -> {
            String there = desk.docker().text(path);
            Platform.runLater(() -> {
                if (there != null) {
                    primaryButton().setDisable(false);
                    say(Tone.PROBLEM, t("{0} is there already", path));
                } else {
                    send();
                }
            });
        });
    }

    private void send() {
        Stack stack = new Stack(project(), place(), List.of(file()), List.of(), Stack.Access.HERE, tool, List.of(), "", List.of());
        Jobs.Change change = new Jobs.Change(new Jobs.HandOver(box.id(), box.name(), stack, Recipe.service(box.facts().image())), box.facts().image(),
                box.facts().imageId(), "", List.of(new Jobs.Text(file(), written())), List.of(), List.of(), Map.of(), true, box.runs(), false);
        desk.withRoot(() -> {
            body().setDisable(true);
            desk.make(box, change, told -> {
                String doing = JobWords.doing(told, "");
                if (doing != null) {
                    say(Tone.WORKING, doing);
                }
            }, outcome -> {
                if (outcome.good()) {
                    desk.note(new Moment(java.time.Instant.now(), Moment.What.CHANGED, box.called(), project(), t("made from its file"), 0));
                    desk.hide(this);
                    desk.say(true, t("{0} now has its file: {1}", box.called(), file()));
                } else {
                    body().setDisable(false);
                    primaryButton().setDisable(false);
                    String why = JobWords.ended(outcome, "");
                    say(Tone.PROBLEM, why);
                    desk.say(false, t("{0}: {1}", box.called(), why));
                }
            });
        }, () -> {
            primaryButton().setDisable(false);
            say(Tone.PROBLEM, t("needs root"));
        });
    }

    /** Only for the previews. */
    void showForPreview(String file, String lost) {
        text.setText(file);
        left.setText(lost);
        say(Tone.NOTE, t("made again, cut while it starts"));
        primaryButton().setDisable(false);
    }
}
