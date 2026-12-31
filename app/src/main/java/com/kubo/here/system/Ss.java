package com.kubo.here.system;

import com.kubo.here.sh.Call;
import com.kubo.here.sh.Tool;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** {@code ss}, from what this system says of its sockets. */
public final class Ss implements Tool {

    private static final Pattern PORT = Pattern.compile("(not\\s+)?([sd])port\\s*(?:=|==|eq)\\s*\\S*?:(\\d+)");

    private final Readings readings;

    public Ss(Readings readings) {
        this.readings = readings;
    }

    @Override
    public int run(Call call) throws IOException, InterruptedException {
        boolean tcp = false;
        boolean udp = false;
        boolean other = false;
        boolean listening = false;
        boolean all = false;
        boolean bare = false;
        boolean owners = false;
        boolean more = false;
        int family = 0;
        List<String> rest = new ArrayList<>();
        for (String arg : call.args()) {
            if (!rest.isEmpty() || !arg.startsWith("-")) {
                rest.add(arg);
                continue;
            }
            String letters = arg.startsWith("--") ? switch (arg) {
                case "--tcp" -> "t";
                case "--udp" -> "u";
                case "--listening" -> "l";
                case "--no-header" -> "H";
                case "--processes" -> "p";
                case "--all" -> "a";
                case "--extended" -> "e";
                default -> "";
            } : arg.substring(1);
            for (char c : letters.toCharArray()) {
                switch (c) {
                    case 't' -> tcp = true;
                    case 'u' -> udp = true;
                    case 'x', 'w', '0' -> other = true;
                    case 'l' -> listening = true;
                    case 'a' -> all = true;
                    case 'H' -> bare = true;
                    case 'p' -> owners = true;
                    case 'e' -> more = true;
                    case '4' -> family = 4;
                    case '6' -> family = 6;
                    case 'K' -> {
                        return call.fail("closing a connection is not something this system lets do");
                    }
                    default -> {
                    }
                }
            }
        }
        boolean both = !tcp && !udp && !other;
        String asked = String.join(" ", rest);
        String state = null;
        Matcher named = Pattern.compile("\\bstate\\s+(\\S+)").matcher(asked);
        if (named.find()) {
            state = switch (named.group(1).toLowerCase(Locale.ROOT)) {
                case "listening", "listen" -> "LISTEN";
                case "established" -> "ESTAB";
                default -> named.group(1).toUpperCase(Locale.ROOT);
            };
        }
        Predicate<Hole> ports = ports(asked);
        Map<Long, Task> tasks = new HashMap<>();
        if (owners || more) {
            readings.tasks().forEach(task -> tasks.put(task.pid(), task));
        }
        boolean kinds = both || (tcp ? 1 : 0) + (udp ? 1 : 0) + (other ? 1 : 0) > 1;
        List<String> lines = new ArrayList<>();
        for (Hole hole : readings.holes()) {
            boolean waits = hole.state().equals("LISTEN") || hole.state().equals("UNCONN");
            boolean kind = both || (hole.tcp() ? tcp : udp);
            boolean wanted = state != null ? hole.state().equals(state) : listening ? waits : all || !waits;
            boolean six = hole.local().indexOf(':') >= 0;
            if (!kind || !wanted || family == 4 && six || family == 6 && !six || !ports.test(hole)) {
                continue;
            }
            StringBuilder line = new StringBuilder();
            if (kinds) {
                line.append(hole.tcp() ? "tcp   " : "udp   ");
            }
            if (state == null) {
                line.append(String.format("%-11s", hole.state()));
            }
            line.append(String.format("%-7d%-7d%25s %25s ", 0, hole.state().equals("LISTEN") ? 128 : 0, end(hole.local(), hole.port(), six),
                    end(hole.peer(), hole.peerPort(), six)));
            Task owner = tasks.get(hole.pid());
            if (owners && hole.pid() > 0) {
                line.append("users:((\"").append(owner == null ? "?" : owner.name()).append("\",pid=").append(hole.pid()).append(",fd=0))");
            }
            if (more) {
                line.append(" uid:").append(owner == null ? 65534 : Ids.of(owner.user())).append(" ino:0 sk:0");
                if (owner != null && !owner.unit().isEmpty()) {
                    line.append(" cgroup:/system.slice/").append(owner.unit());
                }
                line.append(" <->");
            }
            lines.add(line.toString());
        }
        if (!bare) {
            call.line((kinds ? "Netid " : "") + (state == null ? "State      " : "") + "Recv-Q Send-Q      Local Address:Port      Peer Address:Port  Process");
        }
        for (String line : lines) {
            call.line(line);
        }
        return 0;
    }

    private static String end(String address, int port, boolean six) {
        String told = address.equals("*") ? six ? "[::]" : "0.0.0.0" : address.indexOf(':') >= 0 ? "[" + address + "]" : address;
        return told + ":" + (port == 0 ? "*" : port);
    }

    /** Only what is written with ports: the rest of that language is not asked of it. */
    private static Predicate<Hole> ports(String asked) {
        Matcher found = PORT.matcher(asked);
        boolean any = asked.matches("(?s).*(\\bor\\b|\\|\\|).*");
        Predicate<Hole> all = null;
        while (found.find()) {
            int port = Integer.parseInt(found.group(3));
            boolean source = found.group(2).equals("s");
            Predicate<Hole> one = hole -> (source ? hole.port() : hole.peerPort()) == port;
            Predicate<Hole> meant = found.group(1) == null ? one : one.negate();
            all = all == null ? meant : any ? all.or(meant) : all.and(meant);
        }
        return all == null ? hole -> true : all;
    }
}
