package com.kubo.conf;

import java.util.ArrayList;
import java.util.List;

/**
 * What changed between two versions of a text, line by line: the lines kept, taken out and put in, in order.
 */
public final class LineDiff {

    private LineDiff() {
    }

    public enum Change { SAME, OUT, IN }

    /** A line of the comparison, with its number in the version it belongs to. */
    public record Line(Change change, String text, int number) {
    }

    private static final long MOST = 4_000_000L;

    public static List<Line> of(String before, String after) {
        String[] a = split(before);
        String[] b = split(after);
        int start = 0;
        while (start < a.length && start < b.length && a[start].equals(b[start])) {
            start++;
        }
        int endA = a.length;
        int endB = b.length;
        while (endA > start && endB > start && a[endA - 1].equals(b[endB - 1])) {
            endA--;
            endB--;
        }
        List<Line> out = new ArrayList<>();
        for (int k = 0; k < start; k++) {
            out.add(new Line(Change.SAME, b[k], k + 1));
        }
        int n = endA - start;
        int m = endB - start;
        if ((long) n * m > MOST) {
            for (int k = start; k < endA; k++) {
                out.add(new Line(Change.OUT, a[k], k + 1));
            }
            for (int k = start; k < endB; k++) {
                out.add(new Line(Change.IN, b[k], k + 1));
            }
        } else {
            int[][] lcs = new int[n + 1][m + 1];
            for (int i = n - 1; i >= 0; i--) {
                for (int j = m - 1; j >= 0; j--) {
                    lcs[i][j] = a[start + i].equals(b[start + j]) ? lcs[i + 1][j + 1] + 1
                            : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
                }
            }
            int i = 0;
            int j = 0;
            while (i < n || j < m) {
                if (i < n && j < m && a[start + i].equals(b[start + j])) {
                    out.add(new Line(Change.SAME, b[start + j], start + j + 1));
                    i++;
                    j++;
                } else if (i < n && (j == m || lcs[i + 1][j] >= lcs[i][j + 1])) {
                    // What went out first, then what came in, as a diff reads.
                    out.add(new Line(Change.OUT, a[start + i], start + i + 1));
                    i++;
                } else {
                    out.add(new Line(Change.IN, b[start + j], start + j + 1));
                    j++;
                }
            }
        }
        for (int k = endB; k < b.length; k++) {
            out.add(new Line(Change.SAME, b[k], k + 1));
        }
        return out;
    }

    /** Lines put in and taken out. */
    public static int[] count(List<Line> lines) {
        int in = 0;
        int out = 0;
        for (Line line : lines) {
            if (line.change() == Change.IN) {
                in++;
            } else if (line.change() == Change.OUT) {
                out++;
            }
        }
        return new int[]{in, out};
    }

    private static String[] split(String text) {
        String t = text == null ? "" : text.replace("\r\n", "\n");
        if (t.isEmpty()) {
            return new String[0];
        }
        if (t.endsWith("\n")) {
            t = t.substring(0, t.length() - 1);
        }
        return t.split("\n", -1);
    }
}
