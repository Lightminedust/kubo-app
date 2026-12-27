package com.kubo.ui.kubernetes;

import static com.kubo.i18n.Words.t;

import com.kubo.kubernetes.Kube;
import com.kubo.ui.ClickMap;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * What the cluster warned about over the last hour, which is as long as it remembers: a line for each thing, a mark
 * where it said it last, and as wide a trail as it said it often.
 */
final class WarningList extends ClickMap {

    private static final double HEAD = 44;
    private static final double ROW = 46;

    private final Consumer<Kube.Event> onPick;
    private List<Kube.Event> events = List.of();
    private Kube.Event picked;

    WarningList(Consumer<Kube.Event> onPick) {
        super(false);
        this.onPick = onPick;
    }

    /** The same warning about the same thing once, with its counts put together. */
    static List<Kube.Event> grouped(List<Kube.Event> events) {
        List<Kube.Event> grouped = new ArrayList<>();
        for (Kube.Event one : events) {
            int same = -1;
            for (int i = 0; i < grouped.size() && same < 0; i++) {
                Kube.Event other = grouped.get(i);
                if (other.namespace().equals(one.namespace()) && other.name().equals(one.name())
                        && other.kind().equals(one.kind()) && other.reason().equals(one.reason())) {
                    same = i;
                }
            }
            if (same < 0) {
                grouped.add(one);
            } else {
                Kube.Event first = grouped.get(same);
                grouped.set(same, new Kube.Event(first.namespace(), first.kind(), first.name(), first.reason(),
                        first.message(), first.count() + one.count(), first.last()));
            }
        }
        return List.copyOf(grouped);
    }

    void show(List<Kube.Event> events, Kube.Event picked) {
        this.events = grouped(events);
        this.picked = picked;
        paint();
    }

    @Override
    protected double head() {
        return HEAD;
    }

    @Override
    protected double content(double width) {
        return HEAD + events.size() * ROW + 8;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (events.isEmpty()) {
            write(gc, t("no warning over the last hour"), 2, 16, QUIET, SMALL);
            return;
        }
        double from = w * 0.72;
        double now = w - 24;
        write(gc, String.valueOf(events.size()), 2, 14, TEXT, BIG);
        write(gc, t("warnings"), 12 + width(String.valueOf(events.size()), BIG), 15, MUTED, SMALL);
        writeTo(gc, t("now"), now + 8, 30, MUTED, SMALL);
        write(gc, "1 h", from - 8, 30, QUIET, SMALL);
        clipUnderHead(gc, w, h);
        double bottom = Math.min(h, HEAD + events.size() * ROW - offset());
        line(gc, now, HEAD, now, bottom, RULE);
        line(gc, from, HEAD, from, bottom, Color.web("#15151d"));
        double y = HEAD - offset();
        int most = events.stream().mapToInt(Kube.Event::count).max().orElse(1);
        for (Kube.Event one : events) {
            if (y > -ROW && y < h) {
                boolean on = picked != null && picked.name().equals(one.name())
                        && picked.reason().equals(one.reason()) && picked.namespace().equals(one.namespace());
                boolean hot = hit(0, y + 1, w - 6, ROW - 2, () -> onPick.accept(one));
                if (on || hot) {
                    gc.setFill(on ? PICKED : HOVER);
                    gc.fillRect(0, y + 1, w - 6, ROW - 2);
                }
                double x = 4 + write(gc, cut(one.name(), NAME, from * 0.62), 4, y + 15, TEXT, NAME) + 12;
                write(gc, cut(one.reason(), SMALL, from - x - 20), x, y + 15, KuboCard.AMBER, SMALL);
                write(gc, cut(one.message().replaceAll("\\s+", " "), SMALL, from - 24), 4, y + 32, QUIET, SMALL);
                double age = one.last() == null ? 0 : Math.max(0, Duration.between(one.last(), Instant.now())
                        .toSeconds());
                double at = now - (now - from) * Math.min(1, age / 3600);
                double trail = Math.min(at - from, 4 + 60 * Math.log1p(one.count()) / Math.log1p(Math.max(10, most)));
                line(gc, at - Math.max(0, trail), y + 30, at, y + 30, faded(KuboCard.AMBER, 0.6));
                gc.setFill(KuboCard.AMBER);
                gc.fillRect(at - 2, y + 26, 5, 9);
                String said = (one.count() > 1 ? "×" + one.count() + "  ·  " : "") + (one.last() == null ? ""
                        : Parts.ago(one.last()));
                writeTo(gc, said, Math.min(now, Math.max(at + width(said, SMALL) / 2,
                        from + width(said, SMALL))), y + 15, MUTED, SMALL);
            }
            y += ROW;
        }
        gc.restore();
    }
}
