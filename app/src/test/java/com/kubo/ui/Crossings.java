package com.kubo.ui;

import com.kubo.ui.Flow.Strand;

import java.util.List;

/** Whether lines read from left to right cross: one over the other at one place, and under it further on. */
public final class Crossings {

    /** What two lines may share: the pixel they leave from, or the one they end on. */
    private static final double SAME = 0.6;

    private Crossings() {
    }

    /** Where two of them cross first, in words; empty when none do. */
    public static String of(List<Strand> strands) {
        List<Heights> lines = strands.stream().map(Heights::of).toList();
        for (int a = 0; a < lines.size(); a++) {
            for (int b = a + 1; b < lines.size(); b++) {
                String where = between(lines.get(a), lines.get(b));
                if (!where.isEmpty()) {
                    return a + " and " + b + " cross at " + where;
                }
            }
        }
        return "";
    }

    /** How high a line is at each pixel across, from the first one it is over. */
    private record Heights(int from, double[] at) {
        static Heights of(Strand strand) {
            int from = (int) Math.ceil(strand.at(0)[0]);
            int to = (int) Math.floor(strand.at(strand.length())[0]);
            double[] at = new double[Math.max(0, to - from + 1)];
            for (int i = 0; i < at.length; i++) {
                at[i] = heightAt(strand, from + i);
            }
            return new Heights(from, at);
        }
    }

    private static String between(Heights a, Heights b) {
        int side = 0;
        for (int x = Math.max(a.from, b.from); x < Math.min(a.from + a.at.length, b.from + b.at.length); x++) {
            double apart = a.at[x - a.from] - b.at[x - b.from];
            int now = Math.abs(apart) < SAME ? 0 : apart > 0 ? 1 : -1;
            if (now != 0 && side != 0 && now != side) {
                return x + "," + Math.round(a.at[x - a.from]);
            }
            side = now == 0 ? side : now;
        }
        return "";
    }

    /** How high a line is at this place across, its points going from left to right. */
    private static double heightAt(Strand strand, double x) {
        double low = 0;
        double high = strand.length();
        for (int i = 0; i < 40; i++) {
            double middle = (low + high) / 2;
            if (strand.at(middle)[0] < x) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return strand.at(low)[1];
    }
}
