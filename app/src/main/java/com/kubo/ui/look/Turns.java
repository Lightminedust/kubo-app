package com.kubo.ui.look;

/**
 * Where lines from one side to another turn when they only do so at right angles. Those that have an end in common turn together and are one
 * line up to there; two that have none never run over one another, or nobody could tell which goes where.
 */
public final class Turns {

    private Turns() {
    }

    /**
     * @param from where each starts along its side, and {@code to} where it ends along the other
     * @return how many steps beside the middle each turns: 0 for most, then 1, -1, 2…
     */
    public static int[] of(double[] from, double[] to) {
        int[] steps = new int[from.length];
        for (int i = 0; i < from.length; i++) {
            int tried = 0;
            while (tried < 2 * from.length && taken(from, to, steps, i, step(tried))) {
                tried++;
            }
            steps[i] = step(tried);
        }
        return steps;
    }

    /** 0, 1, -1, 2, -2… */
    private static int step(int tried) {
        return tried % 2 == 1 ? (tried + 1) / 2 : -tried / 2;
    }

    private static boolean taken(double[] from, double[] to, int[] steps, int one, int step) {
        for (int other = 0; other < one; other++) {
            if (steps[other] == step && !same(from[one], from[other]) && !same(to[one], to[other])
                    && Math.min(from[one], to[one]) < Math.max(from[other], to[other]) + 1 && Math.min(from[other], to[other]) < Math.max(from[one], to[one]) + 1) {
                return true;
            }
        }
        return false;
    }

    private static boolean same(double a, double b) {
        return Math.abs(a - b) < 0.5;
    }
}
