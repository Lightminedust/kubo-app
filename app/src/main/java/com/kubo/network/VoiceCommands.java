package com.kubo.network;

import com.kubo.model.network.Voice;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Listening to a few ports: how many bytes went each way on each of their connections, for how long nobody has said
 * anything there, and which ones were over in the last minute. The kernel counts all of it on its own: nothing of what
 * is said is read, any account may ask, and nothing is left running on the server.
 */
public final class VoiceCommands {

    /** Past that many connections of one port they are only counted. */
    static final int MOST = 400;
    /** Past that many addresses whose connections are over, the others are counted together. */
    private static final int MOST_OVER = 200;
    /** How long the kernel remembers a connection it closed, in seconds. It is the same everywhere. */
    private static final int REMEMBERED = 60;
    /** How many of its ticks make a second, in the files it writes. */
    private static final int TICKS = 100;
    /** How many bytes of each packet only carry the others. */
    private static final int CARRIES = 66;

    /** How many were over in each beat of the last minute, the newest first. */
    private static final String BY_BEAT = """
            function told(kind,  key, text, i) {
              for (key in keys) {
                text = kind " " key
                for (i = 0; i < beats; i++) if ((key, i) in count) text = text " " i ":" count[key, i]
                print text
              }
            }
            function beat(left,  ago) {
              ago = int((remembered - left) / step)
              return ago < 0 ? 0 : ago < beats ? ago : beats - 1
            }
            """;

    /**
     * One line for each open connection: both ends, what it sent and what the other end did, and for how many
     * milliseconds nothing has gone through. A dash is what this kernel does not say.
     *
     * <p>{@code ss} writes what it knows of a connection beside it or on the next line, depending on its version, and
     * leaves out whatever is zero.
     */
    private static final String OPEN = """
            function its(end) { sub(/.*:/, "", end); return end }
            function keep(  port, quiet) {
              if (two == "") return
              port = index(ports, " " its(one) " ") ? its(one) : its(two)
              quiet = snd == "" || rcv == "" ? (knows ? 0 : "-") : snd + 0 < rcv + 0 ? snd : rcv
              if (++many[port] <= most) {
                of[++lines] = port
                line[lines] = "= " one " " two " " (sent == "" ? (knows ? 0 : "-") : sent) \\
                  " " (got == "" ? (knows ? 0 : "-") : got) " " quiet
              }
            }
            /^[^ \\t]/ {
              keep(); one = two = sent = got = snd = rcv = ""; knows = 0
              for (i = 1; i <= NF && two == ""; i++)
                if ($i ~ /:[0-9]+$/) { if (one == "") one = $i; else two = $i }
            }
            {
              for (i = 1; i <= NF; i++) {
                if (split($i, v, ":") != 2) continue
                if (v[1] == "bytes_acked") sent = v[2]
                else if (v[1] == "bytes_received") got = v[2]
                else if (v[1] == "lastsnd") snd = v[2]
                else if (v[1] == "lastrcv") rcv = v[2]
                if (v[1] ~ /^(bytes|segs)_/) knows = 1
              }
            }
            END {
              keep()
              for (i = 1; i <= lines; i++) if (many[of[i]] <= most) print line[i]
              for (p in many) if (many[p] > most) print "+", p, many[p]
            }
            """;

    /**
     * The connections that are over, by who the other end was, and whether it had come to the port. The time the kernel
     * still has to remember one says when it ended.
     */
    private static final String OVER = """
            function its(end) { sub(/.*:/, "", end); return end }
            function seconds(text,  minutes) {
              minutes = 0
              if (text ~ /min/) { minutes = text + 0; sub(/^[0-9]+min/, "", text) }
              return minutes * 60 + (text ~ /^[0-9]+ms$/ ? text / 1000 : text + 0)
            }
            {
              one = two = left = ""
              for (i = 1; i <= NF; i++) {
                if ($i ~ /^timer:/) { split($i, v, ","); left = v[2] }
                else if (two == "" && $i ~ /:[0-9]+$/) { if (one == "") one = $i; else two = $i }
              }
              if (two == "") next
              came = index(ports, " " its(one) " ")
              other = two; sub(/:[0-9]+$/, "", other)
              key = (came ? "in " its(one) : "out " its(two)) " "
              if (!((key other) in keys) && ++known > most) other = "*"
              keys[key other] = 1
              count[key other, beat(seconds(left))]++
            }
            END { told("~") }
            """;

    /**
     * The same for containers, each of which has a network of its own, from the files the kernel keeps of it: who is
     * connected and who no longer is. How much was said is only counted for the container as a whole, and without what
     * carries it; that means nothing once something else than connections goes through, which a plus or a dash tells.
     */
    private static final String INSIDE = """
            function number(text,  i, all) {
              all = 0
              for (i = 1; i <= length(text); i++) all = all * 16 + index("0123456789ABCDEF", substr(text, i, 1)) - 1
              return all
            }
            function whose(pair) {
              split(pair, k, " "); split(k[2], a, ":"); split(k[3], b, ":")
              came = ((k[1], a[2]) in held)
              port = number(came ? a[2] : b[2])
            }
            FNR == 1 { split(FILENAME, path, "/"); box = path[3]; file = path[5] }
            file == "dev" {
              if (/:/ && !/^ *lo:/) {
                sub(/^[^:]*:/, "")
                seen[box] = 1; got[box] += $1 - carries * $2; sent[box] += $9 - carries * $10
              }
              next
            }
            file ~ /^udp/ { if ($2 ~ /:/ && $2 !~ /(7F|^0+1000000):/) other[box] = 1; next }
            $4 == "0A" { split($2, a, ":"); held[box, a[2]] = 1 }
            $4 == "01" { open[box " " $2 " " $3] = 1 }
            $4 == "06" { split($6, a, ":"); over[box " " $2 " " $3] = beat(number(a[2]) / ticks) }
            END {
              for (box in seen) printf "& %s %s %.0f %.0f\\n", box, (box in other) ? "-" : "+", got[box], sent[box]
              for (pair in open) {
                whose(pair)
                if (++many[k[1] " " port] <= most) {
                  of[++lines] = k[1] " " port
                  line[lines] = "* " k[1] (came ? " in " : " out ") k[2] " " k[3]
                }
              }
              for (i = 1; i <= lines; i++) if (many[of[i]] <= most) print line[i]
              for (p in many) if (many[p] > most) print "#", p, many[p]
              for (pair in over) {
                whose(pair)
                key = k[1] (came ? " in " : " out ") port " "
                if (!((key b[1]) in keys) && ++known[k[1]] > mostover) b[1] = "*"
                keys[key b[1]] = 1
                count[key b[1], over[pair]]++
              }
              told("-")
            }
            """;

    private VoiceCommands() {
    }

    /**
     * An open connection of the server.
     *
     * @param sent     how many bytes this end sent since it opened, negative when the kernel does not count them
     * @param received how many the other end did
     * @param quiet    for how many seconds nothing has gone through, negative when that is not known
     */
    public record Line(String here, int herePort, String there, int therePort, long sent, long received, double quiet) {
    }

    /**
     * Connections that are over.
     *
     * @param in    whether the address had come to the port, rather than answered on it
     * @param port  the port of whichever answered
     * @param there the address of the other end, a star for many that were counted together
     * @param beats how many ended in each beat of the last minute, by how many beats ago it was
     */
    public record Over(boolean in, int port, String there, Map<Integer, Integer> beats) {

        public Over {
            beats = Map.copyOf(beats);
        }
    }

    /**
     * An open connection of a container.
     *
     * @param in whether the other end came to it, rather than answers it
     */
    public record Inner(boolean in, String here, int herePort, String there, int therePort) {

        /** The port of whichever answers. */
        public int port() {
            return in ? herePort : therePort;
        }
    }

    /**
     * A container, by the process it runs as on the server.
     *
     * @param counted  whether what it received and sent all went through its connections
     * @param received bytes since it started; only two of them, one after the other, mean something
     * @param crowd    how many connections there are on the ports that have too many for each to be told
     */
    public record Box(int pid, boolean counted, long received, long sent, List<Inner> open, Map<Integer, Integer> crowd,
                      List<Over> over) {

        public Box {
            open = List.copyOf(open);
            crowd = Map.copyOf(crowd);
            over = List.copyOf(over);
        }
    }

    /**
     * One listening.
     *
     * @param at    seconds since the server started, negative when it did not say
     * @param crowd how many connections there are on the ports that have too many for each to be listened to
     * @param boxes the containers that were listened to
     */
    public record Heard(double at, List<Line> open, Map<Integer, Integer> crowd, List<Over> over, List<Box> boxes) {

        public Heard {
            open = List.copyOf(open);
            crowd = Map.copyOf(crowd);
            over = List.copyOf(over);
            boxes = List.copyOf(boxes);
        }
    }

    /**
     * @param ports those of the server that are called, and those its programs call elsewhere
     * @param boxes the process each container to listen to runs as on the server
     */
    public static String listen(Collection<Integer> ports, Collection<Integer> boxes) {
        StringBuilder all = new StringBuilder("read up rest < /proc/uptime && echo \"@ $up\"");
        String over = " -v remembered=" + REMEMBERED + " -v step=" + Voice.STEP + " -v beats=" + Voice.BEATS;
        if (!ports.isEmpty()) {
            TreeSet<Integer> each = new TreeSet<>(ports);
            String which = "'( " + each.stream().map(port -> "sport = :" + port + " or dport = :" + port)
                    .collect(Collectors.joining(" or ")) + " )'";
            String said = " -v ports=' " + each.stream().map(String::valueOf).collect(Collectors.joining(" ")) + " '";
            all.append("\nss -tinH state established ").append(which).append(" | awk").append(said).append(" -v most=")
                    .append(MOST).append(" '").append(OPEN).append("'\nss -tanoH state time-wait ").append(which)
                    .append(" | awk").append(said).append(" -v most=").append(MOST_OVER).append(over).append(" '")
                    .append(BY_BEAT).append(OVER).append("'");
        }
        if (!boxes.isEmpty()) {
            all.append("\nset --; for p in ").append(new TreeSet<>(boxes).stream().map(String::valueOf)
                    .collect(Collectors.joining(" "))).append("; do for f in tcp tcp6 udp udp6 dev; do ")
                    .append("[ -r /proc/$p/net/$f ] && set -- \"$@\" /proc/$p/net/$f; done; done\n")
                    .append("[ $# = 0 ] || awk -v most=").append(MOST).append(" -v mostover=").append(MOST_OVER)
                    .append(" -v carries=").append(CARRIES).append(" -v ticks=").append(TICKS).append(over).append(" '")
                    .append(BY_BEAT).append(INSIDE).append("' \"$@\"");
        }
        return all.toString();
    }

    /** A container while its lines are read. */
    private static final class Read {

        private boolean counted;
        private long received;
        private long sent;
        private final List<Inner> open = new ArrayList<>();
        private final Map<Integer, Integer> crowd = new HashMap<>();
        private final List<Over> over = new ArrayList<>();
    }

    public static Heard parse(String output) {
        double at = -1;
        List<Line> open = new ArrayList<>();
        Map<Integer, Integer> crowd = new HashMap<>();
        List<Over> over = new ArrayList<>();
        Map<Integer, Read> boxes = new HashMap<>();
        for (String text : (output == null ? "" : output).split("\\R")) {
            String[] parts = text.strip().split("\\s+");
            try {
                switch (parts[0]) {
                    case "@" -> at = Double.parseDouble(parts[1]);
                    case "=" -> open.add(line(parts));
                    case "+" -> crowd.put(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
                    case "~" -> over.add(over(parts, 1, written(parts[3])));
                    case "&", "*", "#", "-" -> inside(parts, boxes.computeIfAbsent(Integer.parseInt(parts[1]),
                            any -> new Read()));
                    default -> {
                    }
                }
            } catch (IllegalArgumentException | IndexOutOfBoundsException unreadable) {
                // A line in a shape this does not read.
            }
        }
        return new Heard(at, open, crowd, over, boxes.entrySet().stream().map(one -> new Box(one.getKey(),
                one.getValue().counted, one.getValue().received, one.getValue().sent, one.getValue().open,
                one.getValue().crowd, one.getValue().over)).toList());
    }

    private static Line line(String[] parts) {
        String[] here = TrafficCommands.splitAddress(parts[1]);
        String[] there = TrafficCommands.splitAddress(parts[2]);
        if (here == null || there == null) {
            throw new IllegalArgumentException("not two ends: " + parts[1] + " " + parts[2]);
        }
        return new Line(here[0], Integer.parseInt(here[1]), there[0], Integer.parseInt(there[1]), count(parts[3]),
                count(parts[4]), parts[5].equals("-") ? -1 : Double.parseDouble(parts[5]) / 1000);
    }

    private static long count(String text) {
        return text.equals("-") ? -1 : Long.parseLong(text);
    }

    private static void inside(String[] parts, Read box) {
        switch (parts[0]) {
            case "&" -> {
                box.received = Long.parseLong(parts[3]);
                box.sent = Long.parseLong(parts[4]);
                box.counted = parts[2].equals("+");
            }
            case "*" -> {
                String[] here = parts[3].split(":");
                String[] there = parts[4].split(":");
                box.open.add(new Inner(parts[2].equals("in"), TalkCommands.address(here[0]), Integer.parseInt(here[1], 16),
                        TalkCommands.address(there[0]), Integer.parseInt(there[1], 16)));
            }
            case "#" -> box.crowd.put(Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
            default -> box.over.add(over(parts, 2, parts[4].equals("*") ? "*" : TalkCommands.address(parts[4])));
        }
    }

    /** @param from where the direction is, the port and the address coming after it */
    private static Over over(String[] parts, int from, String there) {
        Map<Integer, Integer> beats = new HashMap<>();
        for (int i = from + 3; i < parts.length; i++) {
            int colon = parts[i].indexOf(':');
            beats.merge(Integer.parseInt(parts[i].substring(0, colon)), Integer.parseInt(parts[i].substring(colon + 1)),
                    Integer::sum);
        }
        return new Over(parts[from].equals("in"), Integer.parseInt(parts[from + 1]), there, beats);
    }

    /** An address as {@code ss} writes it, the way every other one is written. */
    private static String written(String address) {
        String[] there = TrafficCommands.splitAddress(address + ":0");
        return there == null ? address : there[0];
    }
}
