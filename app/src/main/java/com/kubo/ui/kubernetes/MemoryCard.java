package com.kubo.ui.kubernetes;

import static com.kubo.i18n.Words.t;

import com.kubo.kubernetes.Kube;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import com.kubo.ui.ScreenFrame;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Worn;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.function.Consumer;

/**
 * How much memory one container asks for and may take: what kills it when it is too little, and what leaves it with
 * no machine when it is too much. Both are set on one line, with what it uses and what the machines have left.
 */
final class MemoryCard extends KuboCard {

    /** Sends the change: the container, what it asks and the most it takes, in megabytes, 0 for unchanged. */
    interface Go {
        void set(String container, long asked, long most, Consumer<String> done);
    }

    private static final long MB = 1L << 20;
    /** The steps of the buttons, in megabytes. */
    private static final long[] SIZES = {16, 32, 48, 64, 96, 128, 192, 256, 384, 512, 768, 1024, 1536, 2048, 3072, 4096,
            6144, 8192, 12_288, 16_384, 24_576, 32_768, 49_152, 65_536, 98_304, 131_072};

    private final Kube.Workload workload;
    private final long free;
    private final long used;
    private final VBox body = new VBox(12);
    private final Gauge gauge = new Gauge();
    private final Button go;
    private final Go sent;
    private Kube.Box box;
    private long asked;
    private long most;

    /**
     * @param culprit the container that ran out of memory, or empty
     * @param used    what the fullest copy uses, -1 when it is not measured
     * @param free    the most memory still to be asked for on one machine, -1 when it is not known
     */
    MemoryCard(Kube.Workload workload, String culprit, long used, long free, Go go, Runnable onClose) {
        super(Glyph.Kind.PULSE, CYAN, t("memory of {0}", workload.name()), "", onClose);
        this.workload = workload;
        this.used = used;
        this.free = free;
        this.sent = go;
        setPrefWidth(560);
        setMark(t("memory"));
        add(body);
        secondary(t("cancel"), onClose);
        this.go = primary(com.kubo.i18n.Words.context("memory", "set it"), this::send);
        pick(workload.boxes().stream().filter(one -> one.name().equals(culprit)).findFirst()
                .orElse(workload.boxes().get(0)));
        // It ran out: the next size up is what was asked by opening this card.
        if (!culprit.isEmpty() && most > 0) {
            most = next(most, 1);
            draw();
        }
    }

    private void pick(Kube.Box chosen) {
        box = chosen;
        asked = chosen.share().memory() < 0 ? 0 : Math.max(1, chosen.share().memory() / MB);
        most = chosen.share().memoryLimit() < 0 ? 0 : Math.max(1, chosen.share().memoryLimit() / MB);
        draw();
    }

    private static long next(long now, int way) {
        if (way > 0) {
            for (long size : SIZES) {
                if (size > now) {
                    return size;
                }
            }
            return now;
        }
        for (int i = SIZES.length - 1; i >= 0; i--) {
            if (SIZES[i] < now) {
                return SIZES[i];
            }
        }
        return now;
    }

    private void draw() {
        body.getChildren().clear();
        if (workload.boxes().size() > 1) {
            HBox row = new HBox(14);
            for (Kube.Box one : workload.boxes()) {
                Button button = ScreenFrame.action(one.name(), () -> pick(one));
                com.kubo.ui.Parts.lit(button, one == box);
                row.getChildren().add(button);
            }
            body.getChildren().add(row);
        }
        gauge.show(used, asked * MB, most * MB, free);
        body.getChildren().addAll(gauge, amount(t("asked for"), asked, Heart.LILAC, now -> {
            asked = now;
            if (most > 0 && asked > most) {
                most = asked;
            }
        }), amount(t("at most"), most, RED, now -> {
            most = now;
            if (asked > most) {
                asked = most;
            }
        }));
        boolean same = asked * MB == Math.max(0, box.share().memory()) / MB * MB
                && most * MB == Math.max(0, box.share().memoryLimit()) / MB * MB;
        if (free >= 0 && asked * MB > free && asked > 0 && asked * MB > Math.max(0, box.share().memory())) {
            say(Tone.PROBLEM, t("no node has that much left"));
        } else {
            say(Tone.NOTE, same ? "" : t("its copies are replaced"));
        }
        go.setDisable(same || asked == 0 && most == 0);
    }

    private HBox amount(String name, long now, Color colour, Consumer<Long> set) {
        Label title = new Label(name);
        title.getStyleClass().add("fetch-key");
        title.setMinWidth(120);
        Worn.style(title, "-fx-text-fill: " + hex(colour) + ";");
        Button less = ScreenFrame.action("−", () -> {
            set.accept(next(now, -1));
            draw();
        });
        less.setDisable(now <= SIZES[0]);
        Button more = ScreenFrame.action("+", () -> {
            set.accept(now == 0 ? 128 : next(now, 1));
            draw();
        });
        Label shown = new Label(now == 0 ? com.kubo.i18n.Words.context("memory", "not set") : KubeWords.bytes(now * MB));
        shown.getStyleClass().add("fetch-host");
        shown.setMinWidth(90);
        shown.setAlignment(Pos.CENTER);
        HBox row = new HBox(12, title, less, shown, more);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private void send() {
        say(Tone.WORKING, t("asking the cluster"));
        long before = Math.max(0, box.share().memory()) / MB;
        long limit = Math.max(0, box.share().memoryLimit()) / MB;
        sent.set(box.name(), asked == before ? 0 : asked, most == limit ? 0 : most, trouble -> {
            if (trouble != null) {
                say(Tone.PROBLEM, com.kubo.ui.Parts.lower(trouble));
            }
        });
    }

    /** One line from nothing to the largest of the four: used, asked, at most, and what a machine has left. */
    private static final class Gauge extends Flow {

        private long used;
        private long asked;
        private long most;
        private long free;

        Gauge() {
            super(96);
        }

        void show(long used, long asked, long most, long free) {
            this.used = used;
            this.asked = asked;
            this.most = most;
            this.free = free;
            paint();
        }

        /** Sizes far apart stay readable: each doubling takes the same room. */
        private double at(long bytes, double wide) {
            double low = Math.log(8 * MB);
            double high = Math.log(Math.max(64 * MB, Math.max(Math.max(asked, most), Math.max(used, free))) * 1.3);
            return bytes <= 0 ? 0 : wide * Math.max(0.01, Math.min(1, (Math.log(bytes) - low) / (high - low)));
        }

        @Override
        protected void paint(Brush gc, double w, double h, double t) {
            double left = 14;
            double wide = w - 28;
            double y = 48;
            gc.setLineWidth(1);
            gc.setStroke(Color.web("#33333f"));
            gc.strokeLine(left, y + 0.5, left + wide, y + 0.5);
            double end = most > 0 ? at(most, wide) : wide;
            if (used >= 0) {
                gc.setStroke(most > 0 && used >= most * 0.9 ? RED : GREEN);
                gc.setLineWidth(3);
                gc.strokeLine(left, y + 0.5, left + Math.min(end, at(used, wide)), y + 0.5);
                gc.setLineWidth(1);
                word(gc, com.kubo.i18n.Words.t("uses {0}", KubeWords.bytes(used)), left, wide, left + at(used, wide) / 2,
                        y + 16, GREEN);
            }
            if (free >= 0) {
                double x = left + at(free, wide);
                gc.setStroke(QUIET);
                gc.setLineDashes(2, 3);
                gc.strokeLine(x, y - 12, x, y + 26);
                gc.setLineDashes();
                word(gc, com.kubo.i18n.Words.t("a node has {0} left", KubeWords.bytes(free)), left, wide, x, y + 36, QUIET);
            }
            if (asked > 0) {
                double x = Math.round(left + at(asked, wide)) + 0.5;
                gc.setStroke(Heart.LILAC);
                gc.strokeLine(x, y - 10, x, y + 8);
                word(gc, com.kubo.i18n.Words.t("asked for"), left, wide, x, y - 18, Heart.LILAC);
            }
            if (most > 0) {
                double x = Math.round(left + at(most, wide)) + 0.5;
                gc.setStroke(RED);
                gc.strokeLine(x, y - 20, x, y + 8);
                word(gc, com.kubo.i18n.Words.t("at most"), left, wide, x, y - 32, RED);
            }
        }

        private static void word(Brush gc, String words, double left, double wide, double x, double y,
                                 Color colour) {
            double half = width(words, SMALL) / 2;
            text(gc, words, Math.max(left + half, Math.min(left + wide - half, x)) - half, y, colour);
        }
    }
}
