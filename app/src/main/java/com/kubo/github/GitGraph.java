package com.kubo.github;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Lays commits out in lanes, the way a commit graph draws them: one column per line of history that is open at
 * that row, a commit on the column of the line that was waiting for it, lines joining where branches meet.
 *
 * <p>Lanes never move sideways: a line keeps its column from the commit that opens it to the commit that closes
 * it, and a freed column is taken by the next line that needs one. That keeps every row drawable on its own, from
 * what passes through it, what comes down into its commit, and what leaves its commit for the row below.
 */
public final class GitGraph {

    private GitGraph() {
    }

    /**
     * One row of the graph.
     *
     * @param lane    the column the commit sits on
     * @param through columns whose line passes straight from the top of the row to its bottom
     * @param into    columns whose line comes down into the commit (its own column, unless it opens a branch)
     * @param out     columns the commit's lines leave for at the bottom: one per parent
     * @param width   how many columns this row uses
     */
    public record Row(Git.GraphCommit commit, int lane, List<Integer> through, List<Integer> into, List<Integer> out,
                      int width) {
    }

    /** The rows for these commits, which must come newest first with every child before its parents. */
    public static List<Row> layout(List<Git.GraphCommit> commits) {
        List<String> lanes = new ArrayList<>();
        List<Row> rows = new ArrayList<>(commits.size());
        for (Git.GraphCommit commit : commits) {
            List<String> before = new ArrayList<>(lanes);
            String hash = commit.hash();
            int lane = lanes.indexOf(hash);
            if (lane < 0) {
                // Nothing was waiting for it: the tip of a branch, which opens a column.
                lane = free(lanes);
                lanes.set(lane, hash);
            }
            List<Integer> into = new ArrayList<>();
            List<Integer> through = new ArrayList<>();
            for (int i = 0; i < before.size(); i++) {
                String waiting = before.get(i);
                if (waiting == null) {
                    continue;
                }
                if (waiting.equals(hash)) {
                    into.add(i);
                    if (i != lane) {
                        lanes.set(i, null);
                    }
                } else {
                    through.add(i);
                }
            }
            List<Integer> out = new ArrayList<>();
            if (commit.parents().isEmpty()) {
                lanes.set(lane, null);
            } else {
                String first = commit.parents().get(0);
                int already = indexOf(lanes, first, lane);
                if (already >= 0) {
                    // Its parent is already on another line: this one joins it.
                    lanes.set(lane, null);
                    out.add(already);
                } else {
                    lanes.set(lane, first);
                    out.add(lane);
                }
                for (int p = 1; p < commit.parents().size(); p++) {
                    String parent = commit.parents().get(p);
                    int at = lanes.indexOf(parent);
                    if (at < 0) {
                        at = free(lanes);
                        lanes.set(at, parent);
                    }
                    if (!out.contains(at)) {
                        out.add(at);
                    }
                }
            }
            int width = Math.max(before.size(), Math.max(lanes.size(), lane + 1));
            while (!lanes.isEmpty() && lanes.get(lanes.size() - 1) == null) {
                lanes.remove(lanes.size() - 1);
            }
            rows.add(new Row(commit, lane, List.copyOf(through), List.copyOf(into), List.copyOf(out), width));
        }
        return List.copyOf(rows);
    }

    /** Every commit reachable from one, among those loaded, the commit itself included. */
    public static Set<String> reachable(List<Git.GraphCommit> commits, String from) {
        Set<String> seen = new HashSet<>();
        if (from == null) {
            return seen;
        }
        Map<String, Git.GraphCommit> byHash = new HashMap<>();
        commits.forEach(commit -> byHash.put(commit.hash(), commit));
        Deque<String> next = new ArrayDeque<>();
        next.add(from);
        while (!next.isEmpty()) {
            String hash = next.poll();
            Git.GraphCommit commit = byHash.get(hash);
            if (commit == null || !seen.add(hash)) {
                continue;
            }
            next.addAll(commit.parents());
        }
        return seen;
    }

    private static int free(List<String> lanes) {
        int at = lanes.indexOf(null);
        if (at >= 0) {
            return at;
        }
        lanes.add(null);
        return lanes.size() - 1;
    }

    private static int indexOf(List<String> lanes, String hash, int except) {
        for (int i = 0; i < lanes.size(); i++) {
            if (i != except && hash.equals(lanes.get(i))) {
                return i;
            }
        }
        return -1;
    }
}
