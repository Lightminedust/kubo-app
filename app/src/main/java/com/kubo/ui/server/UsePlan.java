package com.kubo.ui.server;

import com.kubo.monitor.Usage.Share;
import com.kubo.ui.servers.Family;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where the cabinets of the programs stand: in the order they are said, in two columns when there is room for two, each with as
 * many of its programs as fit. The others of a cabinet are one line, and so is what the system keeps for itself.
 */
final class UsePlan {

    /** A program, or all the ones that are not named, together. */
    record Row(Share share, List<Share> others) {

        double cpu() {
            return share != null ? share.cpu() : others.stream().mapToDouble(Share::cpu).sum();
        }

        long bytes() {
            return share != null ? share.bytes() : others.stream().mapToLong(Share::bytes).sum();
        }
    }

    /** @param row how tall each of its lines is */
    record Cabinet(Family family, double x, double top, double wide, List<Row> rows, double row) {

        double tall() {
            return HEAD + rows.size() * row + FOOT;
        }
    }

    record Plan(List<Cabinet> cabinets, double tall) {
    }

    static final double HEAD = 13;
    static final double FOOT = 7;
    static final double BETWEEN = 22;
    /** What is left at the side of a column, where the ports come out of the cabinets. */
    static final double PORTS = 25;
    private static final double ASIDE = 24;
    private static final double LEAST = 330;
    private static final double[] ROWS = {30, 27, 25, 23};
    /** What the system keeps for itself is named when it takes that part of the machine. */
    private static final double HEAVY = 0.05;

    private UsePlan() {
    }

    /**
     * @param families the programs of each, the ones that use the most first
     * @param open     the ones all of whose programs are asked for
     * @param memory   all there is, in bytes
     */
    static Plan of(Map<Family, List<Share>> families, Set<Family> open, long memory, double wide, double tall) {
        List<Family> all = families.keySet().stream().filter(one -> !families.get(one).isEmpty()).sorted().toList();
        if (all.isEmpty()) {
            return new Plan(List.of(), 0);
        }
        Map<Family, Integer> named = new EnumMap<>(Family.class);
        for (Family one : all) {
            List<Share> its = families.get(one);
            named.put(one, one != Family.SYSTEM || open.contains(one) ? its.size() : (int) its.stream()
                    .filter(share -> share.cpu() >= HEAVY || share.bytes() >= HEAVY * memory).count());
        }
        int columns = all.size() > 1 && (wide - ASIDE) / 2 >= LEAST ? 2 : 1;
        double row = ROWS[0];
        for (int i = 1; i < ROWS.length && tallest(all, families, named, columns, row) > tall; i++) {
            row = ROWS[i];
        }
        while (tallest(all, families, named, columns, row) > tall) {
            Family longest = null;
            int split = split(all, families, named, columns, row);
            List<Family> left = all.subList(0, split);
            List<Family> right = all.subList(split, all.size());
            for (Family one : height(left, families, named, row) >= height(right, families, named, row) ? left : right) {
                if (named.get(one) > 1 && !open.contains(one) && rows(families.get(one).size(), named.get(one)) > 2
                        && (longest == null || named.get(one) > named.get(longest))) {
                    longest = one;
                }
            }
            if (longest == null) {
                break;
            }
            // The first time, two of them make place for the line that stands for both.
            named.merge(longest, named.get(longest) == families.get(longest).size() ? -2 : -1, Integer::sum);
        }
        return placed(all, families, named, columns, row, wide);
    }

    private static Plan placed(List<Family> all, Map<Family, List<Share>> families, Map<Family, Integer> named, int columns, double row,
                               double wide) {
        int split = split(all, families, named, columns, row);
        double column = columns == 1 ? wide : Math.floor((wide - ASIDE) / 2);
        List<Cabinet> cabinets = new ArrayList<>();
        double most = 0;
        double y = 0;
        for (int i = 0; i < all.size(); i++) {
            if (i == split) {
                y = 0;
            }
            Family family = all.get(i);
            List<Share> its = families.get(family);
            int names = its.size() - named.get(family) <= 1 ? its.size() : named.get(family);
            List<Row> rows = new ArrayList<>();
            its.subList(0, names).forEach(share -> rows.add(new Row(share, List.of())));
            if (names < its.size()) {
                rows.add(new Row(null, List.copyOf(its.subList(names, its.size()))));
            }
            Cabinet one = new Cabinet(family, (i < split ? 0 : column + ASIDE) + PORTS, y, column - PORTS, rows, row);
            cabinets.add(one);
            y += one.tall();
            most = Math.max(most, y);
            y += BETWEEN;
        }
        return new Plan(cabinets, most);
    }

    /** One that would stand alone behind "1 other" is named: it takes no more room. */
    private static int rows(int size, int named) {
        return size - named <= 1 ? size : named + 1;
    }

    private static double height(List<Family> some, Map<Family, List<Share>> families, Map<Family, Integer> named, double row) {
        double tall = -BETWEEN;
        for (Family one : some) {
            tall += HEAD + rows(families.get(one).size(), named.get(one)) * row + FOOT + BETWEEN;
        }
        return Math.max(0, tall);
    }

    /** How many of them stand in the first column, for both to end as high as they can. */
    private static int split(List<Family> all, Map<Family, List<Share>> families, Map<Family, Integer> named, int columns, double row) {
        int best = all.size();
        double least = Double.MAX_VALUE;
        for (int i = columns == 1 ? all.size() : 1; i <= all.size(); i++) {
            double tall = Math.max(height(all.subList(0, i), families, named, row), height(all.subList(i, all.size()), families, named, row));
            if (tall < least) {
                least = tall;
                best = i;
            }
        }
        return best;
    }

    private static double tallest(List<Family> all, Map<Family, List<Share>> families, Map<Family, Integer> named, int columns, double row) {
        int split = split(all, families, named, columns, row);
        return Math.max(height(all.subList(0, split), families, named, row), height(all.subList(split, all.size()), families, named, row));
    }
}
