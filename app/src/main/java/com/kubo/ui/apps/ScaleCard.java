package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.model.apps.App;
import com.kubo.model.apps.AppsReport;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** How many processes a cluster runs, drawn on the cores of the machine as the number changes. */
final class ScaleCard extends KuboCard {

    private final WorkersFlow flow;
    private final AppsReport report;
    private final App app;
    private final int now;
    private int wanted;

    /** @param apply told how many, and what to call with null once done or with what went wrong */
    ScaleCard(AppsReport report, App app, BiConsumer<Integer, Consumer<String>> apply, Runnable onClose) {
        super(Glyph.Kind.PULSE, CYAN, app.name(), "", onClose);
        setMark(t("processes"));
        this.report = report;
        this.app = app;
        this.now = app.processes().size();
        this.wanted = now;
        this.flow = new WorkersFlow(report.cores());
        setPrefWidth(660);
        pin(flow);
        int cores = Math.max(1, report.cores());
        TreeSet<Integer> counts = new TreeSet<>(List.of(1, 2, cores, now, Math.max(1, now - 1), now + 1));
        for (int count : new int[]{4, 8, 16}) {
            if (count <= cores * 2) {
                counts.add(count);
            }
        }
        List<Option<Integer>> options = new ArrayList<>();
        for (int count : counts) {
            if (count <= Math.max(now + 1, cores * 2)) {
                options.add(new Option<>(count, count > cores ? Glyph.Kind.ARROWS : Glyph.Kind.PULSE,
                        String.valueOf(count), count == now ? t("now") : count == cores ? t("one per core") : null,
                        count > cores ? AMBER : CYAN));
            }
        }
        section(t("processes"), new Choice<>(options, now, value -> {
            wanted = value;
            redraw();
        }));
        secondary(t("cancel"), onClose);
        primary(t("apply"), () -> {
            say(Tone.WORKING, t("sending"));
            apply.accept(wanted, trouble -> {
                if (trouble != null) {
                    say(Tone.PROBLEM, trouble);
                }
            });
        });
        redraw();
    }

    private void redraw() {
        int port = app.ports().isEmpty() ? 0 : app.ports().get(0).port();
        flow.show(app.name(), wanted, port, WorkersFlow.NOT_SAID, app.saved() && report.startsAtBoot());
        if (primaryButton() != null) {
            primaryButton().setDisable(wanted == now);
        }
    }
}
