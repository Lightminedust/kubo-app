package com.kubo.github;

import com.kubo.conf.LineDiff;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** What changed in a text since it was committed, place by place: told as it is typed, without asking the server again. */
public final class FileChanges {

    /**
     * One place that changed.
     *
     * @param at  its first line now, counted from 1; for lines only taken out, the line that follows them
     * @param out the lines as they were
     * @param in  the lines as they are
     */
    public record Hunk(int at, List<String> out, List<String> in) {
        /** The last line of it now. */
        public int end() {
            return at + Math.max(0, in.size() - 1);
        }
    }

    public static final FileChanges NONE = new FileChanges(List.of(), new int[0]);

    private final List<Hunk> hunks;
    /** For each line now, the line it was, 0 when it is new. */
    private final int[] was;

    private FileChanges(List<Hunk> hunks, int[] was) {
        this.hunks = hunks;
        this.was = was;
    }

    public static FileChanges of(String before, String now) {
        List<Hunk> hunks = new ArrayList<>();
        List<Integer> was = new ArrayList<>();
        List<String> out = new ArrayList<>();
        List<String> in = new ArrayList<>();
        int line = 1;
        int old = 1;
        for (LineDiff.Line one : LineDiff.of(before, now)) {
            switch (one.change()) {
                case SAME -> {
                    close(hunks, out, in, line);
                    was.add(old++);
                    line++;
                }
                case OUT -> {
                    out.add(one.text());
                    old++;
                }
                case IN -> {
                    in.add(one.text());
                    was.add(0);
                    line++;
                }
            }
        }
        close(hunks, out, in, line);
        return new FileChanges(List.copyOf(hunks), was.stream().mapToInt(Integer::intValue).toArray());
    }

    private static void close(List<Hunk> hunks, List<String> out, List<String> in, int next) {
        if (!out.isEmpty() || !in.isEmpty()) {
            hunks.add(new Hunk(next - in.size(), List.copyOf(out), List.copyOf(in)));
            out.clear();
            in.clear();
        }
    }

    public List<Hunk> hunks() {
        return hunks;
    }

    public int added() {
        return hunks.stream().mapToInt(hunk -> hunk.in().size()).sum();
    }

    public int removed() {
        return hunks.stream().mapToInt(hunk -> hunk.out().size()).sum();
    }

    /** The line it was when it was committed, 0 for a new one. */
    public int was(int line) {
        return line < 1 || line > was.length ? 0 : was[line - 1];
    }

    /** What changed on this line now, null when nothing did. */
    public Hunk on(int line) {
        for (Hunk hunk : hunks) {
            if (line >= hunk.at() && line <= hunk.end()) {
                return hunk;
            }
        }
        return null;
    }

    /** The text with one of its changes taken back. */
    public static String without(String now, Hunk hunk) {
        List<String> lines = new ArrayList<>(Arrays.asList(now.split("\n", -1)));
        int from = Math.min(lines.size(), hunk.at() - 1);
        int to = Math.min(lines.size(), from + hunk.in().size());
        lines.subList(from, to).clear();
        lines.addAll(from, hunk.out());
        return String.join("\n", lines);
    }
}
