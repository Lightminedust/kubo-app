package com.kubo.ui.home;

import com.kubo.ui.Dock;
import javafx.geometry.Rectangle2D;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Where things stand on the home: at the left the time, the machine and what there is to do, at the right the screens and the accounts
 * under them. What the picture shows is between the two. Nothing ever changes place.
 *
 * @param icon  the side of a sign
 * @param boxes what is clicked for each screen: its sign and its name, or its line on the pane of the accounts
 */
record HomePlan(Area clock, Area machine, Area todo, Area accounts, double icon, Map<Place, Box> boxes) {

    /** A pane, or what would be one. */
    record Area(double x, double y, double wide, double tall) {

        double right() {
            return x + wide;
        }

        double bottom() {
            return y + tall;
        }

        double middle() {
            return y + tall / 2;
        }

        double centre() {
            return x + wide / 2;
        }
    }

    record Box(Place place, double x, double y, double wide, double tall) {

        double right() {
            return x + wide;
        }

        double bottom() {
            return y + tall;
        }

        double middle() {
            return y + tall / 2;
        }

        double centre() {
            return x + wide / 2;
        }
    }

    /** The screens that have a sign of their own, line after line. */
    static final List<Place> ICONS = List.of(Place.FILES, Place.NETWORK, Place.DOCKER, Place.APPS, Place.SERVICES, Place.DATABASES, Place.TASKS, Place.KEYS, Place.SERVERS);
    /** Whose accounts these are: those of the server, those of the code. */
    static final List<Place> ACCOUNTS = List.of(Place.USERS, Place.GITHUB);
    private static final int ACROSS = 3;
    /** From a pane to the next. */
    static final double GAP = 16;

    /** From the smallest window at -1 to a large one at 1; the usual one is at 0. */
    private static double size(double w, double h) {
        double less = Math.min((w - 1365) / 265, (h - 663) / 55);
        double more = Math.min((w - 1365) / 535, (h - 663) / 227);
        return less < 0 ? Math.max(-1, less) : Math.min(1, Math.max(0, more));
    }

    /** @param small what it is in the smallest window, then in the usual one and in a large one */
    private static double at(double size, double small, double usual, double large) {
        return Math.round(size < 0 ? usual + (usual - small) * size : usual + (large - usual) * size);
    }

    static HomePlan of(double w, double h) {
        double size = size(w, h);
        double wide = at(size, 276, 300, 336);
        double side = Math.round(Math.max(30, w * 0.046));
        double icon = at(size, 52, 56, 64);
        double line = at(size, 96, 102, 114);
        double accounts = at(size, 130, 140, 152);
        // The last line of names has nothing under it.
        double grid = ACROSS * line - at(size, 6, 8, 10);
        double gap = at(size, 12, GAP, 22);
        double tall = grid + gap + accounts;
        double top = Math.round(Math.max(20, (h - Dock.TALL - tall) / 2));

        double right = w - side - wide;
        Map<Place, Box> boxes = new EnumMap<>(Place.class);
        double cell = wide / ACROSS;
        for (int i = 0; i < ICONS.size(); i++) {
            boxes.put(ICONS.get(i), new Box(ICONS.get(i), Math.round(right + i % ACROSS * cell), top + i / ACROSS * line, Math.round(cell), line - 6));
        }
        Area pane = new Area(right, top + tall - accounts, wide, accounts);
        for (int i = 0; i < ACCOUNTS.size(); i++) {
            boxes.put(ACCOUNTS.get(i), new Box(ACCOUNTS.get(i), pane.x(), pane.y() + i * accounts / 2, wide, accounts / 2));
        }
        double clock = at(size, 98, 104, 124);
        double machine = at(size, 134, 138, 146);
        double from = top + clock + gap + machine + gap;
        return new HomePlan(new Area(side, top, wide, clock), new Area(side, top + clock + gap, wide, machine), new Area(side, from, wide, top + tall - from), pane, icon, boxes);
    }

    /** @param aside whether what stands at the left makes room for something else */
    List<Area> panes(boolean aside) {
        return aside ? List.of(accounts) : List.of(machine, todo, accounts);
    }

    /** How wide what stands in the place of the left side may be: up to where the subject of the picture begins. */
    static double aside(double w, double h) {
        Rectangle2D free = free(w, h);
        return Math.round(free.getMinX() + 0.13 * free.getWidth() - of(w, h).clock.x());
    }

    /** What nothing stands on, between the two sides. */
    static Rectangle2D free(double w, double h) {
        HomePlan its = of(w, h);
        double from = its.machine.right() + 28;
        return new Rectangle2D(from, its.clock.y(), Math.max(10, w - 2 * from), its.accounts.bottom() - its.clock.y());
    }
}
