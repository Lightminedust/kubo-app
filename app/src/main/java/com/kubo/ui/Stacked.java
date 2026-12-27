package com.kubo.ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Lines under headings, one group under the other: where each of them is down a picture. Everything is in pixels.
 *
 * @param groups in the order they were asked for
 * @param bottom where the last line ends
 * @param <K>    what a picture tells its groups apart by
 */
public record Stacked<K>(List<Group<K>> groups, double bottom) {

    /** What a group asks for: how many lines. */
    public record Wish<K>(K kind, int rows) {
    }

    /**
     * Where a group stands.
     *
     * @param head the middle of its heading
     * @param rows the middle of each of its lines
     */
    public record Group<K>(K kind, double head, double[] rows) {
        public double last() {
            return rows.length == 0 ? head : rows[rows.length - 1];
        }
    }

    /** How much room is given: how tall a line is, what is between two groups, how tall a heading is. */
    public record Loose(double row, double gap, double heading) {
    }

    public Stacked {
        groups = List.copyOf(groups);
    }

    public static <K> Stacked<K> of(List<Wish<K>> wishes, double top, Loose loose) {
        List<Group<K>> groups = new ArrayList<>();
        double y = top;
        for (Wish<K> wish : wishes) {
            y += groups.isEmpty() ? 0 : loose.gap();
            double head = y + loose.heading() / 2;
            y += loose.heading();
            double[] rows = new double[wish.rows()];
            for (int i = 0; i < rows.length; i++) {
                rows[i] = y + loose.row() / 2;
                y += loose.row();
            }
            groups.add(new Group<>(wish.kind(), head, rows));
        }
        return new Stacked<>(groups, y);
    }

    public Stacked<K> moved(double by) {
        return new Stacked<>(groups.stream().map(group -> new Group<>(group.kind(), group.head() + by,
                Arrays.stream(group.rows()).map(row -> row + by).toArray())).toList(), bottom + by);
    }
}
