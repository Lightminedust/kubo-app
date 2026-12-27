package com.kubo.databases.make;

import com.kubo.conf.LineDiff;
import java.util.ArrayList;
import java.util.List;

/** Two changes of the same text put together, line by line. */
final class Threeway {

    private Threeway() {
    }

    /**
     * @param base  the text both began with
     * @param mine  it, changed in one way; this one has the last word where both changed the same lines
     * @param other it, changed in another way
     */
    static String of(String base, String mine, String other) {
        if (base.equals(other) || mine.equals(other)) {
            return mine;
        }
        if (base.equals(mine)) {
            return other;
        }
        List<String> was = lines(base);
        List<String> one = lines(mine);
        List<String> two = lines(other);
        int[] inOne = kept(base, mine, was.size());
        int[] inTwo = kept(base, other, was.size());
        List<String> all = new ArrayList<>();
        int from = 0;
        int atOne = 0;
        int atTwo = 0;
        for (int i = 0; i <= was.size(); i++) {
            if (i < was.size() && (inOne[i] < 0 || inTwo[i] < 0)) {
                continue;
            }
            int toOne = i < was.size() ? inOne[i] : one.size();
            int toTwo = i < was.size() ? inTwo[i] : two.size();
            List<String> before = was.subList(from, i);
            List<String> first = one.subList(atOne, toOne);
            all.addAll(before.equals(first) ? two.subList(atTwo, toTwo) : first);
            if (i < was.size()) {
                all.add(was.get(i));
            }
            from = i + 1;
            atOne = toOne + 1;
            atTwo = toTwo + 1;
        }
        String text = String.join("\n", all);
        return text.isEmpty() ? "" : text + "\n";
    }

    private static List<String> lines(String text) {
        return text.lines().toList();
    }

    /** Where each line of the first text is in the second, negative when it is not there any more. */
    private static int[] kept(String base, String now, int many) {
        int[] all = new int[many];
        java.util.Arrays.fill(all, -1);
        int before = 0;
        int after = 0;
        for (LineDiff.Line line : LineDiff.of(base, now)) {
            switch (line.change()) {
                case SAME -> {
                    if (before < many) {
                        all[before] = after;
                    }
                    before++;
                    after++;
                }
                case OUT -> before++;
                case IN -> after++;
            }
        }
        return all;
    }
}
