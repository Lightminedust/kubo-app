package com.kubo.ui.servers;

import com.kubo.hardware.HardwareWords;
import com.kubo.monitor.Serving;
import com.kubo.monitor.Vitals;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import com.kubo.ui.scope.Format;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What is written in a cabinet of the map, one line under another, and how far down each line stands: the lines that
 * have something plugged in them are where the lines of the map arrive. {@link Contents} says which lines there are.
 */
final class Cabinet {

    /** How the way to a server stands. */
    enum Stage {
        OPEN,
        /** Being reached. */
        COMING,
        /** Called, and not up yet. */
        WAKING,
        /** Tried, and it goes through; nobody opened it. */
        REACHES,
        /** Nobody tried. */
        REST,
        /** It answers, and asks for something first. */
        ASKS,
        /** It answers, and wants none of it. */
        REFUSED,
        /** Nothing answers. */
        SILENT
    }

    /** A word that acts. */
    record Verb(String words, Color colour, Runnable act) {
    }

    /**
     * What a server needs looked at, in words, and what a click on them does.
     *
     * @param brief the same in fewer words, where there is no room for them
     * @param waits true for what is worth knowing and can wait
     */
    record Notice(String words, String brief, Color colour, boolean waits, Runnable act) {
    }

    /** One line. */
    sealed interface Row permits Door, Beside, Heads, Member, Guest, Pipe, Figure, Figures, Program, Programs, Names,
            Trouble, Words, Verbs, Gap {
        double tall();
    }

    /**
     * A port with its socket in the wall.
     *
     * @param end   what lines call it
     * @param name  the account that enters, or the program that answers
     * @param root  true when the account is root there
     * @param note  the address, under the name when there is no room beside it
     * @param said  what the account may do, or who is connected, in its colour
     * @param time  how long it takes to answer
     * @param two   true when all this takes two lines
     * @param low   true when what is said stands on the second one
     */
    record Door(String end, int port, Color colour, String name, boolean root, String note, String said, Color saidInk,
                String time, ServersMap.Item item, boolean two, boolean low) implements Row {

        Door(String end, int port, Color colour, String name, boolean root, String note, String said, Color saidInk,
             String time, ServersMap.Item item) {
            this(end, port, colour, name, root, note, said, saidInk, time, item, false, false);
        }

        @Override
        public double tall() {
            return two ? 34 : ROW;
        }
    }

    /** The port a server is entered by, level with the first thing said of it: who enters is left to its page. */
    record Beside(Door door, Row row) implements Row {
        @Override
        public double tall() {
            return Math.max(ROW, row.tall());
        }
    }

    /**
     * Where the figures of servers that stand together are, one under another.
     *
     * @param works where what each one does is said, or -1 when there is no room for it
     * @param lefts where each figure starts; one place for all when there is no room side by side
     * @param wide  how much room each has
     * @param font  what the names are written in
     */
    record Columns(double works, double[] lefts, double wide, Font font) {

        /** True when the figures of a server are one over another. */
        boolean piled() {
            return lefts.length == 1;
        }

        /** Where the words after a name have to end. */
        double names() {
            return (works > 0 ? works : lefts[0]) - 8;
        }
    }

    /** What the figures under it are, each in the colour it has there. */
    record Heads(List<Figure> all, Columns at) implements Row {
        @Override
        public double tall() {
            return ROW;
        }
    }

    /**
     * One of the servers that stand together.
     *
     * @param name what tells it from the others
     * @param ink  the colour of the worst that is wrong there
     * @param work what it does, when they do not all do the same
     * @param said why there are no figures, or empty
     */
    record Member(FleetMap.Unit unit, String name, Color ink, String work, List<Figure> figures, String said,
                  Columns at) implements Row {
        @Override
        public double tall() {
            return MEMBER;
        }
    }

    /** An account another machine comes in with, hanging from the port it comes through. */
    record Guest(String name, String said, Color ink, int more, ServersMap.Item item) implements Row {
        @Override
        public double tall() {
            return 18;
        }
    }

    /** The end of a bridge: a pipe, not a port. */
    record Pipe(String end, String name, String said, Color colour, ServersMap.Item item) implements Row {
        @Override
        public double tall() {
            return 22;
        }
    }

    /**
     * How much of something is used.
     *
     * @param share from 0 to 1, or -1 when it is not known
     * @param past  how it was at each reading, or null for what has no past
     * @param of    out of how much
     */
    record Figure(String label, double share, double[] past, String of, Color colour) implements Row {
        @Override
        public double tall() {
            return 18;
        }

        String value() {
            return share < 0 ? "…" : Math.round(share * 100) + " %";
        }

        /** True when there is little left of it. */
        boolean high() {
            return colour.equals(MapSigns.ALERT) || colour.equals(MapSigns.AMBER);
        }
    }

    /** The same ones side by side, by their short names; each over its figure when there is little room. */
    record Figures(List<Figure> all, boolean two) implements Row {
        @Override
        public double tall() {
            return two ? 33 : 20;
        }
    }

    /**
     * A program, and the ports it answers on.
     *
     * @param family what it is for, on the first line of its kind; empty on the next ones
     * @param from   where its name starts, after what it is for
     * @param ports  where its ports start, counted from its name
     * @param more   how many of its ports are not said
     * @param on     the server its ports are on, or null when they are on several
     */
    record Program(String family, double from, String name, double ports, List<Serving.Run> runs, int more, String on,
                   ServersMap.Item item) implements Row {
        @Override
        public double tall() {
            return LINE;
        }
    }

    /** The programs of one kind on one line, by their names alone. */
    record Programs(String family, double from, String words, int more, ServersMap.Item item) implements Row {
        @Override
        public double tall() {
            return LINE;
        }
    }

    /** What it does, where there is no room to say more. */
    record Names(String words, int more, ServersMap.Item item) implements Row {
        @Override
        public double tall() {
            return 17;
        }
    }

    record Trouble(Notice notice, int more) implements Row {
        @Override
        public double tall() {
            return 17;
        }
    }

    record Words(String words, Color ink) implements Row {
        @Override
        public double tall() {
            return 16;
        }
    }

    record Verbs(List<Verb> all) implements Row {
        @Override
        public double tall() {
            return 21;
        }
    }

    record Gap(double tall) implements Row {
    }

    /** A line and the middle of where it stands, from the top of the cabinet. */
    record Placed(Row row, double y) {
    }

    static final double ROW = 26;
    /** How tall one of the servers that stand together is. */
    static final double MEMBER = 17;
    /** How tall the line of a program is. */
    private static final double LINE = 22;
    /** Between two ports of a program. */
    static final double NEXT = 5;
    /** Where the words start, from the wall. */
    static final double INSET = 34;
    /** Where they end, from the other one; and where they do beside a port that is plugged there. */
    static final double RIGHT = 12;
    static final double PORT = 31;
    private static final double TOP = 10;
    private static final double BOTTOM = 9;

    private final List<Placed> rows = new ArrayList<>();
    private final Map<String, Double> ends = new HashMap<>();
    private final double tall;
    private final boolean small;
    private final double margin;
    private final double room;
    private final boolean cut;

    /**
     * @param small  true when only what tells one server from another is said
     * @param margin where what is said on each line starts, after what the line is about
     * @param room   how much room the words have
     * @param cut    true when there is not enough for the whole name of a server
     */
    Cabinet(List<Row> all, boolean small, double margin, double room, boolean cut) {
        this.small = small;
        this.margin = margin;
        this.room = room;
        this.cut = cut;
        double y = TOP;
        for (Row row : all) {
            double middle = y + row.tall() / 2;
            if (!(row instanceof Gap)) {
                rows.add(new Placed(row, middle));
            }
            if (row instanceof Door door) {
                ends.put(door.end(), middle);
            } else if (row instanceof Beside beside) {
                ends.put(beside.door().end(), middle);
            } else if (row instanceof Pipe pipe) {
                ends.put(pipe.end(), middle);
            }
            y += row.tall();
        }
        tall = y + BOTTOM;
    }

    List<Placed> rows() {
        return rows;
    }

    Map<String, Double> ends() {
        return ends;
    }

    double tall() {
        return tall;
    }

    boolean small() {
        return small;
    }

    double margin() {
        return margin;
    }

    double room() {
        return room;
    }

    boolean cut() {
        return cut;
    }

    /** The colour of what a port is reached by. */
    static Color ink(boolean local) {
        return local ? KuboCard.GREY : MapSigns.HOUSE;
    }

    /** "8 GB" for the 7.6 left of what is sold as 8: nobody compares servers by their decimals. */
    static String round(long bytes) {
        double value = bytes;
        long unit = 1;
        while (value >= 900) {
            value /= 1024;
            unit *= 1024;
        }
        long whole = Math.round(value);
        return Format.bytes(value > 3 || Math.abs(value - whole) < 0.25 ? whole * unit : (long) (value * unit));
    }

    /** "Ubuntu 24.04" of "Ubuntu 24.04.1 LTS", "Debian 12" of "Debian GNU/Linux 12 (bookworm)". */
    static String system(String os) {
        return os.replaceFirst("\\s*\\(.*$", "").replaceFirst("\\s+(Enterprise )?(GNU/)?Linux\\b", "")
                .replaceFirst("\\s+LTS\\b.*$", "").replaceFirst("\\bv(?=\\d)", "")
                .replaceFirst("(\\d+\\.\\d+)\\.\\d+.*$", "$1").strip();
    }

    /** The degrees of its hottest part, or empty for a machine without a sensor. */
    static String heat(Vitals vitals) {
        return vitals == null || vitals.heat() == null ? "" : HardwareWords.degrees(vitals.heat().celsius());
    }

    /** "18 ms". */
    static String answers(double milliseconds) {
        return milliseconds < 0 ? "" : milliseconds < 1 ? "<1 ms" : milliseconds < 10_000
                ? Math.round(milliseconds) + " ms" : Math.round(milliseconds / 1000) + " s";
    }
}
