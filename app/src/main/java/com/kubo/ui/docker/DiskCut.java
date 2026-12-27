package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.DockerDisk;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** What Docker takes on the disk, on the bar the screen shows it with, and what is about to go lifted out of it. */
final class DiskCut extends Flow {

    /** What a part of it is taken by. */
    enum Of {
        IMAGES(FineSigns.VIOLET), VOLUMES(MapSigns.CYAN), CACHE(MapSigns.AMBER);

        private final Color colour;

        Of(Color colour) {
            this.colour = colour;
        }

        private String words() {
            return switch (this) {
                case IMAGES -> t("images");
                case VOLUMES -> t("volumes");
                case CACHE -> t("build cache");
            };
        }
    }

    /** Something about to go. */
    record Slice(String name, long size, Of of) {
    }

    private static final double TALL = 128;
    private static final double SIDE = 26;
    private static final double LIFTED = 40;
    private static final double BAR = 72;
    private static final double THICK = 16;
    private static final double LEAST = 4;

    private final Map<Of, Long> stays = new EnumMap<>(Of.class);
    private List<Slice> taken = List.of();
    private boolean picked;
    private double bar = BAR;

    DiskCut() {
        super(TALL, false);
        getStyleClass().remove("kdiagram");
    }

    void show(DockerDisk disk, List<Slice> taken) {
        picked = !taken.isEmpty();
        this.taken = taken.stream().filter(one -> one.size() > 0).sorted((a, b) -> Long.compare(b.size(), a.size())).toList();
        for (Of one : Of.values()) {
            long all = switch (one) {
                case IMAGES -> disk.imagesSize();
                case VOLUMES -> disk.volumesSize();
                case CACHE -> Math.max(0, disk.cache());
            };
            stays.put(one, Math.max(0, all - this.taken.stream().filter(slice -> slice.of() == one).mapToLong(Slice::size).sum()));
        }
        paint();
    }

    /** Nothing else will be picked: with nothing to lift, the room above the bar goes. */
    DiskCut settled() {
        bar = taken.isEmpty() ? BAR - LIFTED - THICK : BAR;
        setMinHeight(TALL - BAR + bar);
        setPrefHeight(TALL - BAR + bar);
        return this;
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        long gone = taken.stream().mapToLong(Slice::size).sum();
        long kept = stays.values().stream().mapToLong(Long::longValue).sum();
        double all = Math.max(1, kept + gone);
        double wide = w - 2 * SIDE;
        double sum = taken.stream().mapToDouble(one -> Math.max(LEAST, one.size() / all * wide)).sum();
        double lifted = Math.min(wide * 0.94, sum);
        gc.setTextBaseline(javafx.geometry.VPos.CENTER);
        String back = gone > 0 ? t("{0} freed", BoxWords.size(gone)) : picked ? t("nothing freed") : t("nothing picked");
        double end = SIDE + wide - width(back, FineSigns.STRONG);
        FineSigns.text(gc, back, end, bar + THICK + 18, gone > 0 ? MapSigns.AMBER : MUTED, FineSigns.STRONG);

        double x = SIDE;
        double said = SIDE;
        for (Map.Entry<Of, Long> one : stays.entrySet()) {
            if (one.getValue() <= 0) {
                continue;
            }
            double its = Math.max(LEAST, one.getValue() / (double) kept * (wide - lifted));
            gc.setFill(MapSigns.faded(one.getKey().colour, one.getKey() == Of.CACHE ? 0.4 : 0.85));
            gc.fillRect(x, bar, Math.max(1, its - 3), THICK);
            String words = one.getKey().words() + " " + BoxWords.size(one.getValue());
            double from = Math.max(said, x);
            if (from + width(words, FineSigns.SAID) < end - 14) {
                FineSigns.text(gc, words, from, bar + THICK + 18, MUTED, FineSigns.SAID);
                said = from + width(words, FineSigns.SAID) + 16;
            }
            x += its;
        }
        if (taken.isEmpty()) {
            return;
        }
        // Where they were, then each one out of its place.
        double start = SIDE + wide - lifted;
        gc.setStroke(MapSigns.faded(MapSigns.AMBER, 0.45));
        gc.setLineWidth(1);
        gc.setLineDashes(2, 4);
        gc.strokeRect(Math.round(start) + 0.5, bar + 0.5, lifted - 1, THICK - 1);
        gc.setLineDashes();
        double at = start;
        for (Slice slice : taken) {
            double part = Math.max(LEAST, slice.size() / all * wide) / sum * lifted;
            FineSigns.box(gc, Math.round(at), LIFTED, Math.max(3, part - 3), THICK, MapSigns.AMBER, 0.3, MapSigns.AMBER, 1.2);
            String name = slice.name();
            double named = width(name, FineSigns.SAID);
            if (taken.size() == 1) {
                FineSigns.text(gc, name, Math.min(Math.max(SIDE, at), SIDE + wide - named), LIFTED - 14, TEXT, FineSigns.SAID);
            } else if (named < part - 4) {
                FineSigns.text(gc, name, at, LIFTED - 14, TEXT, FineSigns.SAID);
            }
            at += part;
        }
    }
}
