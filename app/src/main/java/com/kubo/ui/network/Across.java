package com.kubo.ui.network;

/**
 * Where the inside of a server stands across: what is reached from outside on the left, its ports in the wall; what
 * only the server reaches on the right, each port before its name; and beside each the lanes its calls go along. When
 * the two do not fit side by side there is one column, the calls going along its right.
 *
 * @param two        whether there are two columns
 * @param side       the wall
 * @param names      where the names of the left column start
 * @param ends       where they end at the furthest
 * @param chips      where the ports of the right column start, or of what is inside when there is one column
 * @param chip       how wide a port is
 * @param inner      where the names after those ports start
 * @param innerEnds  where they end at the furthest
 * @param right      the other wall
 * @param firstLane  the first lane of the left column
 * @param secondLane the first of the right one
 */
record Across(boolean two, double side, double names, double ends, double chips, double chip, double inner,
              double innerEnds, double right, double firstLane, double secondLane) {

    /**
     * What it has to hold.
     *
     * @param left     the longest words of the left column, 0 when it is empty
     * @param inner    the longest of the right column, with the ports that stand after a name; 0 when it is empty
     * @param bare     the same with those ports under the names
     * @param chip     the widest port of the right column
     * @param lanes    how many lanes the calls of each column need
     * @param crossing whether calls go from one to the other
     */
    record Need(double left, double inner, double bare, double chip, int[] lanes, boolean crossing) {
    }

    /** From the wall to the names behind its ports. */
    static final double INSET = 34;
    /** From the wall to the headings, and to what is inside when there is one column. */
    static final double INDENT = 16;
    private static final double AFTER_CHIP = 8;
    /** From the end of the names to where calls start, and from there to the first lane. */
    private static final double RING = 7;
    private static final double LANE = 9;
    /** The least a call needs to cross from one column to the other. */
    private static final double CROSS = 32;
    private static final double BARE = 12;
    /** From the longest name to where calls start, over the least there is. */
    private static final double AFTER = 12;

    /**
     * The two columns side by side, or null when their words would be cut.
     *
     * @param least the nearest the wall can be to what is on its left
     * @param wide  how wide the whole picture is
     */
    static Across two(Need need, double least, double right, double wide) {
        if (need.left() <= 0 || need.inner() <= 0) {
            return null;
        }
        double most = Math.max(120, Math.min(260, wide * 0.26));
        double gap = need.lanes()[0] > 0 ? RING + LANE + (need.lanes()[0] - 1) * Wires.LANE
                + (need.crossing() ? CROSS : BARE) : need.crossing() ? RING + 6 + CROSS : 2 * BARE;
        double tail = beside(need.lanes()[1]);
        double first = Math.min(need.left(), most);
        double second = Math.min(need.inner(), most);
        double spare = right - least - INSET - first - gap - need.chip() - AFTER_CHIP - second - tail;
        if (spare < 0) {
            spare += second - Math.min(need.bare(), most);
            second = Math.min(need.bare(), most);
        }
        if (spare < 0) {
            return null;
        }
        // What is left over: whole names first, then a line to be seen after the longest, then room on both sides.
        double more = Math.min(spare * 0.5, need.left() - first);
        first += more;
        spare -= more;
        more = Math.max(0, Math.min(spare * 0.5, need.inner() - second));
        second += more;
        spare -= more;
        for (int column = 0; column < 2; column++) {
            double after = need.lanes()[column] > 0 ? Math.min(spare * 0.5, AFTER) : 0;
            first += column == 0 ? after : 0;
            second += column == 0 ? 0 : after;
            spare -= after;
        }
        gap += Math.min(110, spare * 0.35);
        double inner = right - tail - second;
        double chips = inner - AFTER_CHIP - need.chip();
        double ends = chips - gap;
        double names = ends - first;
        return new Across(true, names - INSET, names, ends, chips, need.chip(), inner, right - tail, right,
                ends + RING + LANE, right - tail + RING + LANE - 1);
    }

    /** Everything in one column, the wall never further than where the lines to it are long enough. */
    static Across one(Need need, double least, double right, double wide) {
        double tail = beside(need.lanes()[0]);
        double indent = INDENT + need.chip() + AFTER_CHIP;
        double words = Math.max(INSET + need.left(), need.inner() == 0 ? 0 : indent + need.inner())
                + (need.lanes()[0] > 0 ? AFTER : 0);
        double side = Math.max(least, Math.min(right - tail - words, right - wide * 0.4));
        return new Across(false, side, side + INSET, right - tail, side + INDENT, need.chip(), side + indent,
                right - tail, right, right - tail + RING + LANE - 1, right - tail + RING + LANE - 1);
    }

    /** The same, this much further to the right. */
    Across moved(double by) {
        return new Across(two, side + by, names + by, ends + by, chips + by, chip, inner + by, innerEnds + by,
                right + by, firstLane + by, secondLane + by);
    }

    /** What the lanes of a column take on its right, up to the wall. */
    private static double beside(int lanes) {
        return lanes == 0 ? BARE : 25 + (lanes - 1) * Wires.LANE;
    }

    /** Where calls start and go along, for lines that leave the server by this door. */
    Wires.Rails rails(double door) {
        return new Wires.Rails(new double[]{firstLane - LANE, secondLane - LANE}, new double[]{firstLane, secondLane},
                door);
    }
}
