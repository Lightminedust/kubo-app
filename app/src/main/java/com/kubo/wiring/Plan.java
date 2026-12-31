package com.kubo.wiring;

import com.kubo.conf.LineDiff;
import com.kubo.docker.ComposeCommands;
import com.kubo.docker.ComposeEdit;
import com.kubo.docker.Jobs;
import com.kubo.docker.Recipe;
import com.kubo.docker.Remake;
import com.kubo.docker.Troubles;
import com.kubo.files.ShellQuote;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Yard;
import com.kubo.model.network.Firewall;
import com.kubo.model.wiring.Call;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Wiring;
import com.kubo.network.ZoneOrders;
import com.kubo.wiring.Paths.Path;
import com.kubo.wiring.Paths.Way;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * What is done on the server for it to be as it was drawn: steps in an order that cuts as little as can be, each with what takes it back.
 *
 * <p>It is one script the server runs by itself. The first step that fails takes everything back. At the end it waits to be told that
 * one can still come in by SSH, on a new line, and takes everything back when nobody says so.
 *
 * @param steps  in the order they are done
 * @param loose  the stacks whose file could not be written, with why: what is done to their containers is lost when they are made again
 * @param stops  what cannot be done at all, with why
 * @param later  for each stack, the containers Compose makes again the next time it is started, because their part of the file changed
 * @param script empty when something stops it
 */
public record Plan(List<Step> steps, Map<String, Gap> loose, Map<String, Gap> stops, Map<String, List<String>> later, String script) {

    public enum What {
        /** The file of a stack is written. */
        FILE,
        /** A network is made. */
        MAKE,
        /** A network is made again, closed or open. */
        TURN,
        /** A container is made again: another port. */
        AGAIN,
        PLUG,
        /** The rules of the firewall change. */
        WALL,
        /** A port that answers to the server alone is handed over to a network. */
        RELAY,
        /** It no longer is. */
        CLOSE,
        UNPLUG,
        /** A network goes. */
        DROP,
        /** Each tie that was drawn is tried, and each one that goes another way than before. */
        KNOCK,
        /** Kubo comes in again by a new line. */
        LINE
    }

    /**
     * @param about  what it is about: a network, a container, a stack
     * @param with   the network, for one that is plugged; its addresses, for one that is made; its path, for a file
     * @param orders what somebody would type for it; for a file, its lines that change, behind a plus or a minus
     */
    public record Step(What what, String about, String with, List<String> orders) {
        public Step {
            orders = List.copyOf(orders);
        }
    }

    /**
     * What has to be read of the server before anything can be planned.
     *
     * @param files   the Compose files of each stack that changes
     * @param recipes how the containers started by hand that are made again were made, by their name
     */
    public record Kit(Yard yard, Map<String, Stack> stacks, Map<String, List<Jobs.Text>> files, Map<String, Recipe> recipes, String relay) {
        public Kit {
            stacks = Map.copyOf(stacks);
            files = Map.copyOf(files);
            recipes = Map.copyOf(recipes);
        }
    }

    /** Why a file is left alone, or a container that would have to be made again. */
    public enum Why {
        /** The file is not on the server, or is closed to this account. */
        FILE,
        /** Compose does not take the file as it is. */
        PROBLEM,
        /** Something in it is not written in a way that is changed from here. */
        PART,
        /** Nobody knows how the container was started. */
        RECIPE,
        /** It was started to go away when it stops. */
        PASSING,
        /** Others live on its network, and would lose it. */
        LENT
    }

    /** @param refused what in the file stands in the way, null unless it is one of its parts */
    public record Gap(Why why, String said, ComposeEdit.Refused refused) {
        private static Gap of(Why why) {
            return new Gap(why, "", null);
        }
    }

    /** How long the server waits to be told that one can still come in. */
    public static final int HOLD = 60;

    public Plan {
        steps = List.copyOf(steps);
        loose = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(loose));
        stops = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(stops));
        later = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(later));
    }

    /** The stacks whose files have something to do with what was drawn. */
    public static Set<String> stacks(Wiring was, Wiring now) {
        Set<String> all = new LinkedHashSet<>();
        for (Shift shift : Shift.between(was, now)) {
            switch (shift) {
                case Shift.Plugged its -> all.add(its.node().stack());
                case Shift.Unplugged its -> all.add(its.node().stack());
                case Shift.Opened its -> all.add(its.node().stack());
                case Shift.Turned its -> all.add(its.net().stack());
                case Shift.Dropped its -> all.add(its.net().stack());
                case Shift.Made its -> { }
                case Shift.Let its -> { }
            }
        }
        Shift.orphans(was, now).forEach(node -> all.add(node.stack()));
        all.remove("");
        return all;
    }

    /** The containers started by hand that have to be made again. */
    public static List<Node> byHand(Wiring was, Wiring now) {
        return anew(Shift.between(was, now), Shift.orphans(was, now), now).stream().filter(node -> node.stack().isEmpty()).toList();
    }

    /**
     * The containers that have to be made again: Docker gives other ports to none that is there, and starts none whose first network is
     * gone. Whoever is called comes before whoever calls.
     */
    private static List<Node> anew(List<Shift> shifts, List<Node> orphans, Wiring now) {
        Set<String> names = new LinkedHashSet<>();
        orphans.forEach(node -> names.add(node.name()));
        shifts.forEach(shift -> {
            if (shift instanceof Shift.Opened its && its.node().container()) {
                names.add(its.node().name());
            }
        });
        List<Node> left = new ArrayList<>(now.nodes().stream().filter(node -> names.contains(node.name())).toList());
        List<Node> all = new ArrayList<>();
        while (!left.isEmpty()) {
            Node next = left.stream().filter(node -> now.calls().stream().noneMatch(call -> call.from().equals(node.name())
                    && !call.to().equals(node.name()) && left.stream().anyMatch(one -> one.name().equals(call.to())))).findFirst()
                    .orElse(left.get(0));
            left.remove(next);
            all.add(next);
        }
        return all;
    }

    public static Plan of(Wiring was, Wiring now, Kit kit) {
        return new Maker(was, now, kit).plan();
    }

    /** What somebody reads in the journal: all the orders, one after the other. */
    public String plain() {
        List<String> all = new ArrayList<>();
        for (Step step : steps) {
            if (step.what() == What.FILE) {
                all.add("docker compose -p " + step.about() + " config -q");
            } else if (step.what() != What.KNOCK && step.what() != What.LINE) {
                step.orders().forEach(order -> all.add(ZoneOrders.spelled(order)));
            }
        }
        return String.join(" && ", all);
    }

    private static final class Maker {

        private static final String HEAD = """
                D=$1; rm -f "$D/job"; : > "$D/done"; L="$D/log"
                say() { printf '@@%s\\n' "$*"; }
                finish() { say end "$1" "$2"; (sleep 900; rm -rf "$D") >/dev/null 2>&1 & exit 0; }
                words() { tail -n 3 "$L" | while IFS= read -r l; do [ -z "$l" ] || say said "$l"; done; }
                back() {
                  say back "$1"; B=
                  for n in $(sort -rn "$D/done"); do
                    say undo "$n"; ( "un_$n"; e=$?; wake && exit $e ) > "$L" 2>&1 < /dev/null || { words; B=1; }
                  done
                  [ -z "$B" ] || finish broken "$1"
                  finish back "$1"
                }
                run() {
                  say step "$1"; echo "$1" >> "$D/done"
                  ( "do_$1" && wake ) > "$L" 2>&1 < /dev/null || { words; back "$1"; }
                  say ok "$1"
                }
                on() { docker inspect -f '{{range $n, $v := .NetworkSettings.Networks}}{{$n}}{{"\\n"}}{{end}}' "$2" 2>/dev/null | grep -qxF -- "$1"; }
                at() { docker inspect -f "{{with index .NetworkSettings.Networks \\"$1\\"}}{{.IPAddress}}{{end}}" "$2" 2>/dev/null; }
                # Between two starts, what fails again and again is on no network, and Docker lets it off none: it is stopped until the step ends.
                off() {
                  for t in 1 2 3 4 5; do
                    w=$(docker network disconnect "$1" "$2" 2>&1) && return 0
                    on "$1" "$2" || return 0
                    [ "$(docker inspect -f '{{.State.Restarting}}' "$2" 2>/dev/null)" = true ] || continue
                    docker stop "$2" >/dev/null || return 1
                    echo "$2" >> "$D/still"
                  done
                  echo "$w"; return 1
                }
                wake() {
                  [ -s "$D/still" ] || return 0
                  z=0; for b in $(sort -u "$D/still"); do docker start "$b" >/dev/null || z=1; done
                  rm -f "$D/still"; return $z
                }
                part() { on "$1" "$2" || return 0; off "$1" "$2"; }
                # Those that talk with it there would wait for minutes on a line that leads nowhere: it is closed, and they call again.
                leave() {
                  on "$1" "$2" || return 0
                  a=$(docker inspect -f "{{with index .NetworkSettings.Networks \\"$1\\"}}{{.IPAddress}} {{.GlobalIPv6Address}}{{end}}" "$2" 2>/dev/null)
                  m=$(docker network inspect -f '{{range $i, $c := .Containers}}{{$i}} {{end}}' "$1" 2>/dev/null)
                  off "$1" "$2" || return 1
                  command -v ss >/dev/null 2>&1 && command -v nsenter >/dev/null 2>&1 || return 0
                  for x in $a; do
                    case $x in *:*) x="[$x]";; *.*) ;; *) continue;; esac
                    ss -tK dst "$x" >/dev/null 2>&1
                    for p in $(docker inspect -f '{{.State.Pid}}' $m 2>/dev/null); do
                      [ "$p" -le 0 ] || nsenter -t "$p" -n ss -tK src "$x" or dst "$x" >/dev/null 2>&1
                    done
                  done
                  return 0
                }
                join() {
                  n=$1; b=$2; a=$3; f=$4; shift 4
                  on "$n" "$b" && return 0
                  if [ "$f" = 1 ] && [ -n "$a" ]; then docker network connect --ip "$a" "$@" "$n" "$b"; return; fi
                  docker network connect "$@" "$n" "$b" || return 1
                  [ -n "$a" ] || return 0
                  g=$(at "$n" "$b"); [ -z "$g" ] || [ "$g" = "$a" ] && return 0
                  off "$n" "$b" && docker network connect --ip "$a" "$@" "$n" "$b"
                }
                there() { docker network inspect "$1" >/dev/null 2>&1; }
                # A job of its own, which makes a container again. When it did not do it: what the container says, else what Docker does.
                nest() {
                  rm -rf "$D/$2"; mkdir "$D/$2" || return 1
                  sh "$D/$1" "$D/$2" > "$D/$2.out" 2>&1 < /dev/null
                  case $(sed -n 's/^@@end \\([a-z]*\\).*/\\1/p' "$D/$2.out" | tail -n 1) in ok|left) return 0;; esac
                  ! grep -q '^@@end [a-z]* hold' "$D/$2.out" || echo '@@weak' >> "$D/out"
                  w=$(sed -n 's/^@@said //p' "$D/$2.out" | tail -n 3)
                  [ -n "$w" ] || w=$(sed -E '/^@@/d; /^ *(Container|Network|Volume) .* [A-Z][a-z]+ *$/d' "$D/$2.out" | tail -n 3)
                  echo "$w"; return 1
                }
                # Made again from its file, it is put where it is drawn.
                settle() {
                  b=$1; l=$2; shift 2
                  for n in "$@"; do join "$n" "$b" '' 0 --alias "$l" || return 1; done
                  docker inspect -f '{{range $n, $v := .NetworkSettings.Networks}}{{$n}}{{"\\n"}}{{end}}' "$b" | while IFS= read -r n; do
                    y=; for i in '' "$@"; do [ "$i" = "$n" ] && y=1; done
                    [ -n "$y" ] || leave "$n" "$b" < /dev/null || exit 1
                  done
                }
                # Docker starts nobody again whose first network is gone, nor puts it on another.
                lost() {
                  m=$(docker inspect -f '{{.HostConfig.NetworkMode}}' "$1" 2>/dev/null)
                  case $m in ''|default|bridge|host|none|container:*) return 1;; esac
                  ! there "$m"
                }
                held() {
                  c=$(docker ps -aq --no-trunc | xargs -r docker inspect -f '{{.HostConfig.AutoRemove}} {{len .NetworkSettings.Networks}} {{.HostConfig.NetworkMode}} {{.Name}}' 2>/dev/null \
                    | awk -v n="$2" -v i="$(docker network inspect -f '{{.Id}}' "$1" 2>/dev/null)" \
                      '$1 != "true" && $2 > 0 && (($3 "") == (n "") || length($3) > 11 && index(i, $3) == 1) { sub("^/", "", $4); print $4 }')
                  [ -n "$c" ] || return 1
                  echo "network $1 has to stay: Docker would no longer start" $c
                }
                away() {
                  there "$1" || return 0
                  held "$1" "$2" && return 1
                  docker network rm "$1" >/dev/null
                }
                """;

        private final Wiring was;
        private final Wiring now;
        private final Kit kit;
        private final List<Shift> shifts;
        private final List<Step> steps = new ArrayList<>();
        private final StringBuilder functions = new StringBuilder(HEAD);
        private final StringBuilder order = new StringBuilder();
        private final Map<String, Gap> loose = new LinkedHashMap<>();
        private final Map<String, Gap> stops = new LinkedHashMap<>();
        private final Map<String, List<String>> later = new LinkedHashMap<>();
        /** The files each stack writes, once they are known to be good. */
        private final Map<String, List<Jobs.Text>> written = new LinkedHashMap<>();
        private final Map<String, String> owned = new LinkedHashMap<>();
        private final List<Node> anew;

        Maker(Wiring was, Wiring now, Kit kit) {
            this.was = was;
            this.now = now;
            this.kit = kit;
            this.shifts = Shift.between(was, now);
            this.anew = Plan.anew(shifts, Shift.orphans(was, now), now);
        }

        Plan plan() {
            files();
            shifts.stream().filter(Shift.Made.class::isInstance).forEach(one -> make(((Shift.Made) one).net()));
            shifts.stream().filter(Shift.Turned.class::isInstance).forEach(one -> turn(((Shift.Turned) one).net()));
            shifts.stream().filter(one -> one instanceof Shift.Plugged its && !lost(its.node())).forEach(one -> plug((Shift.Plugged) one));
            relays(true);
            // Everybody can be reached where they will be: those that are made again find the others there, and are nowhere else.
            anew.forEach(this::again);
            wall();
            relays(false);
            shifts.stream().filter(one -> one instanceof Shift.Unplugged its && !madeAgain(its.node())).forEach(one -> unplug((Shift.Unplugged) one));
            shifts.stream().filter(Shift.Dropped.class::isInstance).forEach(one -> drop(((Shift.Dropped) one).net()));
            knock();
            steps.add(new Step(What.LINE, "", "", List.of()));
            String script = stops.isEmpty() && steps.size() > 1 ? functions + "\n" + order + hold(steps.size()) : "";
            return new Plan(steps, loose, stops, later, script);
        }

        private static String quote(String text) {
            return ShellQuote.quote(text);
        }

        private static String file(String name, String content) {
            return "base64 -d > \"$D/" + name + "\" <<'KUBO'\n" + Base64.getMimeEncoder(120, new byte[] {'\n'})
                    .encodeToString(content.getBytes(StandardCharsets.UTF_8)) + "\nKUBO\n";
        }

        /** One more step: what it does and what takes it back, each the body of a function. */
        private void step(Step step, String does, String undoes) {
            steps.add(step);
            int number = steps.size();
            functions.append("do_").append(number).append("() {\n").append(does).append("}\nun_").append(number).append("() {\n")
                    .append(undoes.isBlank() ? "  :\n" : undoes).append("}\n");
            order.append("run ").append(number).append('\n');
        }

        /** What waits for somebody to come in by a new line. */
        private String hold(int number) {
            return "say step " + number + "\nsay hold " + HOLD + "\nn=0\nwhile [ ! -e \"$D/kept\" ]; do\n"
                    + "  { [ -e \"$D/undo\" ] || [ \"$n\" -ge " + HOLD + " ]; } && back " + number + "\n  sleep 1; n=$((n + 1))\ndone\n"
                    + "say ok " + number + "\nfinish ok\n";
        }

        // Files

        private void files() {
            Set<String> stacks = stacks(was, now);
            for (Shift shift : shifts) {
                if (shift instanceof Shift.Made its) {
                    owner(its.net());
                }
            }
            int number = 0;
            for (String name : stacks) {
                boolean doors = anew.stream().anyMatch(node -> node.stack().equals(name));
                Stack stack = kit.stacks().get(name);
                List<Jobs.Text> files = kit.files().get(name);
                if (stack == null || !stack.canApply() || files == null || files.isEmpty()) {
                    (doors ? stops : loose).put(name, stack != null && !stack.problem().isEmpty() ? new Gap(Why.PROBLEM, stack.problem(), null)
                            : Gap.of(Why.FILE));
                    owned.values().removeIf(name::equals);
                    continue;
                }
                List<Jobs.Text> changed;
                try {
                    changed = FileWork.written(name, files, shifts, owned.entrySet().stream().filter(one -> one.getValue().equals(name))
                            .map(Map.Entry::getKey).toList());
                } catch (ComposeEdit.Refused refused) {
                    (doors ? stops : loose).put(name, new Gap(Why.PART, "", refused));
                    owned.values().removeIf(name::equals);
                    continue;
                }
                written.put(name, changed);
                if (changed.isEmpty()) {
                    continue;
                }
                List<String> lines = new ArrayList<>();
                StringBuilder does = new StringBuilder();
                StringBuilder puts = new StringBuilder();
                StringBuilder undoes = new StringBuilder();
                for (Jobs.Text one : changed) {
                    String before = files.stream().filter(file -> file.path().equals(one.path())).findFirst().orElseThrow().content();
                    LineDiff.of(before, one.content()).stream().filter(line -> line.change() != LineDiff.Change.SAME && !line.text().isBlank())
                            .forEach(line -> lines.add((line.change() == LineDiff.Change.IN ? "+" : "-") + line.text()));
                    String path = quote(one.path());
                    String mark = String.valueOf(number++);
                    functions.append(file("new" + mark, one.content()));
                    does.append("  cat ").append(path).append(" > \"$D/now\" && mv \"$D/now\" \"$D/old").append(mark).append("\" || return 1\n");
                    puts.append("  cat \"$D/new").append(mark).append("\" > ").append(path).append(" || return 1\n");
                    undoes.append("  [ ! -e \"$D/old").append(mark).append("\" ] || cat \"$D/old").append(mark).append("\" > ").append(path)
                            .append(" || return 1\n");
                }
                // Those that are made for it are not there yet: its file is only looked at, not started.
                step(new Step(What.FILE, name, changed.get(0).path(), lines), does.append(puts).append("  ( ")
                        .append(ComposeCommands.line(stack)).append(" config -q )\n").toString(), undoes.toString());
                restore.put(name, "un_" + steps.size());
                List<String> moved = shifts.stream().map(one -> one instanceof Shift.Plugged its ? its.node() : one instanceof Shift.Unplugged its
                        ? its.node() : null).filter(node -> node != null && node.stack().equals(name) && !madeAgain(node)).map(Node::name).distinct()
                        .toList();
                if (!moved.isEmpty()) {
                    later.put(name, moved);
                }
            }
        }

        private boolean madeAgain(Node node) {
            return anew.stream().anyMatch(one -> one.name().equals(node.name()));
        }

        /** Whether the network it was made on is gone already: Docker puts it on no other one. */
        private boolean lost(Node node) {
            return node.bodies().stream().anyMatch(body -> !body.home().isEmpty() && was.net(body.home()) == null);
        }

        private final Map<String, String> restore = new LinkedHashMap<>();

        /** A new network belongs to a stack when nobody else is on it: the file that makes it takes it away too. */
        private void owner(Net net) {
            List<Node> on = now.on(net.name());
            if (!on.isEmpty() && on.stream().map(Node::stack).distinct().count() == 1 && !on.get(0).stack().isEmpty()) {
                owned.put(net.name(), on.get(0).stack());
            }
        }

        // Networks

        private void make(Net net) {
            if (!net.fresh()) {
                // One that was taken away and comes back: as it was.
                step(new Step(What.MAKE, net.name(), net.range(), List.of(made(net))), "  there " + quote(net.name()) + " || docker network create "
                        + (net.closed() ? "--internal " : "") + same(net) + quote(net.name()) + " >/dev/null\n",
                        "  away " + quote(net.name()) + " " + quote(net.name()) + "\n");
                return;
            }
            StringBuilder told = new StringBuilder("docker network create ").append(net.closed() ? "--internal " : "");
            String stack = owned.get(net.name());
            StringBuilder labels = new StringBuilder();
            if (stack != null) {
                labels.append("--label com.docker.compose.project=").append(quote(stack)).append(" --label com.docker.compose.network=")
                        .append(quote(net.name())).append(' ');
            }
            told.append("--subnet ").append(net.range()).append(' ');
            String order = told + net.name();
            String name = quote(net.name());
            step(new Step(What.MAKE, net.name(), net.range(), List.of(order)),
                    "  " + told + labels + name + " > \"$D/net" + (steps.size() + 1) + "\"\n",
                    "  [ ! -s \"$D/net" + (steps.size() + 1) + "\" ] || away \"$(cat \"$D/net" + (steps.size() + 1) + "\")\" " + name + "\n");
        }

        /** The short order for one Docker knew already. */
        private static String made(Net net) {
            return "docker network create " + (net.closed() ? "--internal " : "") + "--subnet " + net.range() + " " + net.name();
        }

        private static final String CHECKED = "com.docker.compose.config-hash";
        private static final String BRIDGE = "com.docker.network.bridge.name";

        /** How a network is made as it was, but for what it lets out. */
        private static String same(Net net) {
            Net.Made made = net.made();
            StringBuilder told = new StringBuilder("--driver ").append(made.driver()).append(' ');
            told.append(made.attachable() ? "--attachable " : "").append(made.six() ? "--ipv6 " : "");
            for (Net.Range range : made.ranges()) {
                told.append(range.subnet().isEmpty() ? "" : "--subnet " + range.subnet() + " ")
                        .append(range.gate().isEmpty() ? "" : "--gateway " + range.gate() + " ")
                        .append(range.part().isEmpty() ? "" : "--ip-range " + range.part() + " ");
                new TreeMap<>(range.spare()).forEach((name, address) -> told.append("--aux-address ").append(quote(name + "=" + address))
                        .append(' '));
            }
            Map<String, String> options = new TreeMap<>(made.options());
            // Docker names it after its number otherwise, and a rule of the firewall may be about that name.
            options.putIfAbsent(BRIDGE, made.bridge());
            options.forEach((name, value) -> told.append("-o ").append(quote(name + "=" + value)).append(' '));
            // Without it, Compose takes the network as it finds it, instead of making it and all that is on it once more.
            new TreeMap<>(made.labels()).forEach((name, value) -> told.append(name.equals(CHECKED) ? "" : "--label " + quote(name + "=" + value)
                    + " "));
            return told.toString();
        }

        private static String join(String net, Node.Body body, Node.Seat seat) {
            StringBuilder told = new StringBuilder("join ").append(quote(net)).append(' ').append(quote(body.name())).append(' ')
                    .append(quote(seat.address())).append(' ').append(seat.asked() ? 1 : 0);
            seat.aliases().stream().filter(alias -> !alias.equals(body.name())).forEach(alias -> told.append(" --alias ").append(quote(alias)));
            return told.toString();
        }

        private void turn(Net net) {
            String name = quote(net.name());
            Map<Long, List<String>> joins = new TreeMap<>();
            List<String> boxes = new ArrayList<>();
            for (Node node : was.nodes()) {
                for (Node.Body body : node.bodies()) {
                    Node.Seat seat = body.on(net.name());
                    if (seat != null) {
                        boxes.add(quote(body.name()));
                        // In the order of their addresses, the next one that is free is the one each had.
                        long at = seat.address().isEmpty() ? Long.MAX_VALUE : Ranges.number(seat.address());
                        joins.computeIfAbsent(at, any -> new ArrayList<>()).add((lost(node) ? "lost " + quote(body.name()) + " || " : "")
                                + join(net.name(), body, seat));
                    }
                }
            }
            int number = steps.size() + 1;
            StringBuilder swap = new StringBuilder("swap_" + number + "() {\n");
            swap.append("  [ \"$(docker network inspect -f '{{.Internal}}' ").append(name).append(" 2>/dev/null)\" = \"$1\" ] || {\n");
            String known = String.join(" ", boxes);
            swap.append("    for b in $(docker network inspect -f '{{range .Containers}}{{.Name}} {{end}}' ").append(name)
                    .append(" 2>/dev/null); do\n      k=; for i in ").append(known)
                    .append("; do [ \"$i\" = \"$b\" ] && k=1; done; [ -n \"$k\" ] || { echo \"$b\"; return 1; }\n    done\n");
            swap.append("    held ").append(name).append(" '' && return 1\n");
            boxes.forEach(box -> swap.append("    part ").append(name).append(' ').append(box).append(" || return 1\n"));
            swap.append("    if there ").append(name).append("; then docker network rm ").append(name).append(" >/dev/null || return 1; fi\n")
                    .append("    i=; [ \"$1\" = true ] && i=--internal\n    docker network create $i ").append(same(net)).append(name)
                    .append(" >/dev/null || return 1\n  }\n  r=0\n");
            joins.values().forEach(all -> all.forEach(one -> swap.append("  ").append(one).append(" || r=1\n")));
            swap.append("  return $r\n}\n");
            functions.append(swap);
            step(new Step(What.TURN, net.name(), net.closed() ? "closed" : "open", List.of("docker network rm " + net.name(), made(net))),
                    "  swap_" + number + " " + net.closed() + "\n", "  swap_" + number + " " + !net.closed() + "\n");
        }

        private void drop(Net net) {
            String name = quote(net.name());
            step(new Step(What.DROP, net.name(), "", List.of("docker network rm " + net.name())),
                    "  away " + name + " " + name + "\n",
                    "  there " + name + " || docker network create " + (was.net(net.name()).closed() ? "--internal " : "") + same(net) + name
                            + " >/dev/null\n");
        }

        // Containers

        private void plug(Shift.Plugged its) {
            StringBuilder does = new StringBuilder();
            StringBuilder undoes = new StringBuilder();
            List<String> orders = new ArrayList<>();
            String net = its.net().name();
            boolean none = its.node().mode().equals("none");
            for (Node.Body body : its.node().bodies()) {
                String alias = its.node().stack().isEmpty() ? "" : its.node().called();
                orders.add("docker network connect " + (alias.isEmpty() ? "" : "--alias " + alias + " ") + net + " " + body.name());
                does.append(none ? "  part none " + quote(body.name()) + " || return 1\n" : "").append("  ")
                        .append(join(net, body, new Node.Seat(net, "", "", false, alias.isEmpty() ? List.of() : List.of(alias))))
                        .append(" || return 1\n");
                undoes.append("  leave ").append(quote(net)).append(' ').append(quote(body.name())).append(" || r=1\n")
                        .append(none ? "  join none " + quote(body.name()) + " '' 0\n" : "");
            }
            step(new Step(What.PLUG, its.node().name(), net, orders), does.toString(), "  r=0\n" + undoes + "  return $r\n");
        }

        private void unplug(Shift.Unplugged its) {
            StringBuilder does = new StringBuilder();
            StringBuilder undoes = new StringBuilder();
            List<String> orders = new ArrayList<>();
            String net = its.net().name();
            for (Node.Body body : its.node().bodies()) {
                Node.Seat seat = body.on(net);
                if (seat == null) {
                    continue;
                }
                orders.add("docker network disconnect " + net + " " + body.name());
                if (!seat.address().isEmpty()) {
                    orders.add("ss -tK src " + seat.address() + " or dst " + seat.address());
                }
                does.append("  leave ").append(quote(net)).append(' ').append(quote(body.name())).append(" || return 1\n");
                undoes.append("  ").append(join(net, body, seat)).append(" || r=1\n");
            }
            step(new Step(What.UNPLUG, its.node().name(), net, orders), does.toString(), "  r=0\n" + undoes + "  return $r\n");
        }

        /** Docker changes neither the ports nor the first network of a container that is there: it is made again, on the networks it is drawn on. */
        private void again(Node node) {
            if (stops.containsKey(node.stack())) {
                return;
            }
            List<Shift.Opened> doors = shifts.stream().filter(Shift.Opened.class::isInstance).map(Shift.Opened.class::cast)
                    .filter(one -> one.node().name().equals(node.name())).toList();
            Node old = was.node(node.name());
            boolean moved = lost(node) || !Set.copyOf(old.nets()).equals(Set.copyOf(node.nets()));
            Box box = node.bodies().isEmpty() ? null : kit.yard().box(node.bodies().get(0).id());
            List<Remake.Wish> wishes = new ArrayList<>();
            doors.forEach(one -> wishes.addAll(FileWork.wishes(one.was(), one.now())));
            // One leaves a port before another takes it.
            wishes.sort(java.util.Comparator.comparing(one -> one instanceof Remake.Close ? 0 : 1));
            Recipe recipe = node.stack().isEmpty() ? kit.recipes().get(node.name()) : null;
            if (box == null || node.stack().isEmpty() && (recipe == null || recipe.passing())) {
                stops.put(node.name(), Gap.of(recipe != null && recipe.passing() ? Why.PASSING : Why.RECIPE));
                return;
            }
            List<Box> sharing = node.stack().isEmpty() ? Remake.sharing(kit.yard(), box) : List.of();
            if (!sharing.isEmpty()) {
                stops.put(node.name(), new Gap(Why.LENT, String.join(", ", sharing.stream().map(Box::called).toList()), null));
                return;
            }
            // What failed already is not asked to do better once it is made again.
            boolean well = !Troubles.failing(box, kit.yard().at());
            int number = steps.size() + 1;
            List<String> orders = new ArrayList<>();
            String undoes;
            if (!node.stack().isEmpty()) {
                Stack stack = kit.stacks().get(node.stack());
                // Its file is written already, with its networks: only its containers are left to make.
                functions.append(file("job" + number, Jobs.change(Remake.anew(kit.yard(), stack, box, well))));
                orders.add("docker compose -p " + stack.name() + " up -d --no-deps --force-recreate " + node.called());
                // Put back by its own job, it is as its new file says: only the old one says where it was.
                undoes = DONE.formatted("ok|left|back|broken", number) + (restore.containsKey(node.stack()) ? "  " + restore.get(node.stack())
                        + " || return 1\n" : "")
                        + "  ( " + ComposeCommands.line(stack) + " up -d --no-deps --force-recreate " + (box.runs() ? "" : "--no-start ")
                        + quote(node.called()) + " ) || return 1\n" + settle(old);
            } else {
                String name = node.bodies().get(0).name();
                List<String> nets = nets(node);
                Recipe next = moved ? recipe.copy().on(nets) : recipe.copy();
                Recipe before = moved ? recipe.copy().on(nets(old)) : recipe.copy();
                functions.append(file("job" + number, Jobs.change(Remake.byHand(box, next, wishes, List.of(), well))));
                functions.append(file("tac" + number, Jobs.change(Remake.byHand(box, before, List.of(), List.of(), well))));
                if (box.runs()) {
                    orders.add("docker stop " + name);
                }
                orders.add("docker create --name " + name + (moved && !nets.isEmpty() ? " --network " + nets.get(0) : "") + ports(doors) + " "
                        + box.facts().image());
                nets.stream().skip(1).filter(net -> moved).forEach(net -> orders.add("docker network connect " + net + " " + name));
                if (box.runs()) {
                    orders.add("docker start " + name);
                }
                undoes = DONE.formatted("ok|left|broken", number) + "  i=$(docker inspect -f '{{.Id}}' " + quote(name) + ") || return 1\n  sed \"s/"
                        + recipe.id() + "/$i/g\" \"$D/tac" + number + "\" > \"$D/cat" + number + "\" && nest cat" + number + " nur" + number + "\n";
            }
            step(new Step(What.AGAIN, node.name(), "", orders), "  nest job" + number + " run" + number + " || return 1\n"
                    + (node.stack().isEmpty() ? "" : settle(node)), undoes);
        }

        /** What failed took itself back already. */
        private static final String DONE = "  grep -Eq '^@@end (%s)' \"$D/run%d.out\" 2>/dev/null || return 0\n";

        /** Its networks, the one it was made on first as long as it stays on it: Docker looks for that one each time it starts it. */
        private static List<String> nets(Node node) {
            String home = node.bodies().get(0).home();
            List<String> all = new ArrayList<>(node.nets());
            for (String first : List.of(Net.USUAL, home)) {
                if (all.remove(first)) {
                    all.add(0, first);
                }
            }
            return all;
        }

        /** On the networks it is drawn on, whatever its file says of it. */
        private static String settle(Node node) {
            StringBuilder told = new StringBuilder();
            for (Node.Body body : node.nets().isEmpty() ? List.<Node.Body>of() : node.bodies()) {
                told.append("  settle ").append(quote(body.name())).append(' ').append(quote(node.called()));
                node.nets().forEach(net -> told.append(' ').append(quote(net)));
                told.append(" || return 1\n");
            }
            return told.toString();
        }

        private static String ports(List<Shift.Opened> doors) {
            StringBuilder told = new StringBuilder();
            for (Shift.Opened one : doors) {
                Door door = one.now();
                if (door.published()) {
                    String at = switch (door.who()) {
                        case SERVER -> "127.0.0.1:";
                        case AT -> door.from().get(0) + ":";
                        default -> "";
                    };
                    told.append(" -p ").append(at).append(door.outside()).append(':').append(door.port())
                            .append(door.protocol().equals("tcp") ? "" : "/" + door.protocol());
                }
            }
            return told.toString();
        }

        // The server's own ports

        private void wall() {
            if (was.site().wall().kind() == Firewall.Kind.FIREWALLD) {
                zones(ZoneWork.orders(was, now, shifts));
                return;
            }
            List<String> orders = WallWork.orders(was, now, shifts);
            if (orders.isEmpty()) {
                return;
            }
            StringBuilder does = new StringBuilder("""
                      mkdir "$D/wall" || return 1
                      for f in /etc/ufw/user.rules /etc/ufw/user6.rules /lib/ufw/user.rules /lib/ufw/user6.rules; do
                        [ ! -f "$f" ] || cp -p "$f" "$D/wall/$(echo "$f" | tr / _)" || return 1
                      done
                      front() { ufw prepend "$@" 2>/dev/null || ufw insert 1 "$@" 2>/dev/null || ufw "$@"; }
                    """);
            for (String order : orders) {
                does.append("  ").append(order.startsWith("ufw prepend ") ? "front " + order.substring(12) : order).append(" || return 1\n");
            }
            step(new Step(What.WALL, "", "", orders), does.toString(), """
                      [ -d "$D/wall" ] || return 0
                      for f in /etc/ufw/user.rules /etc/ufw/user6.rules /lib/ufw/user.rules /lib/ufw/user6.rules; do
                        [ ! -f "$D/wall/$(echo "$f" | tr / _)" ] || cat "$D/wall/$(echo "$f" | tr / _)" > "$f" || return 1
                      done
                      ufw reload
                    """);
        }

        /** Each order is given for now, then for after a restart; only what it really changed is taken back. */
        private void zones(List<ZoneOrders.Order> orders) {
            if (orders.isEmpty()) {
                return;
            }
            StringBuilder does = new StringBuilder("""
                      zone() {
                        n=$1; shift
                        w=$(LC_ALL=C firewall-cmd "$@" 2>&1) || { echo "$w"; return 1; }
                        case $w in *ALREADY_ENABLED*|*NOT_ENABLED*) ;; *) echo "$n now" >> "$D/zones";; esac
                        w=$(LC_ALL=C firewall-cmd --permanent "$@" 2>&1) || { echo "$w"; return 1; }
                        case $w in *ALREADY_ENABLED*|*NOT_ENABLED*) ;; *) echo "$n kept" >> "$D/zones";; esac
                      }
                    """);
            StringBuilder undo = new StringBuilder("""
                      [ -f "$D/zones" ] || return 0
                      awk '{ l[NR] = $0 } END { for (i = NR; i > 0; i--) print l[i] }' "$D/zones" | { u=0; while read -r n k; do
                        p=; [ "$k" = now ] || p=--permanent
                        case $n in
                    """);
            List<String> told = new ArrayList<>();
            for (int i = 0; i < orders.size(); i++) {
                ZoneOrders.Order order = orders.get(i);
                told.add(order.both());
                does.append("  zone ").append(i + 1).append(' ').append(order.arguments()).append(" || return 1\n");
                undo.append("      ").append(i + 1).append(") firewall-cmd $p ").append(order.back().arguments()).append(";;\n");
            }
            step(new Step(What.WALL, "", "", told), does.toString(), undo.append("    esac < /dev/null || u=1\n  done; return $u; }\n").toString());
        }

        private static String unit(Door door, String net) {
            return WiringCommands.LINK + door.port() + "-" + net;
        }

        /** The relays that come, or those that go. */
        private void relays(boolean come) {
            for (Shift shift : shifts) {
                if (!(shift instanceof Shift.Let its) || !its.door().within() || its.in() != come) {
                    continue;
                }
                Net net = now.net(its.net()) == null ? was.net(its.net()) : now.net(its.net());
                String unit = unit(its.door(), its.net());
                String socket = WiringCommands.UNITS + unit + ".socket";
                String service = WiringCommands.UNITS + unit + ".service";
                String told = "[Unit]\nDescription=Kubo: " + net.name() + " to 127.0.0.1:" + its.door().port() + "\n";
                int number = steps.size() + 1;
                String up = "up_" + number;
                String down = "down_" + number;
                functions.append(file("socket" + number, "# kubo " + net.name() + " " + its.door().port() + "\n" + told + "\n[Socket]\nListenStream="
                                + net.gate() + ":" + its.door().port() + "\nFreeBind=yes\n\n[Install]\nWantedBy=sockets.target\n"))
                        .append(file("service" + number, told + "Requires=" + unit + ".socket\nAfter=" + unit + ".socket\n\n[Service]\nExecStart="
                                + kit.relay() + " 127.0.0.1:" + its.door().port() + "\nDynamicUser=yes\nPrivateTmp=yes\n"))
                        .append(up).append("() {\n  cat \"$D/socket").append(number).append("\" > ").append(quote(socket))
                        .append(" && cat \"$D/service")
                        .append(number).append("\" > ").append(quote(service)).append(" && systemctl daemon-reload && systemctl enable --now ")
                        .append(quote(unit + ".socket")).append("\n}\n").append(down).append("() {\n  systemctl disable --now ")
                        .append(quote(unit + ".socket")).append(" 2>/dev/null; systemctl stop ").append(quote(unit + ".service"))
                        .append(" 2>/dev/null\n  rm -f ").append(quote(socket)).append(' ').append(quote(service))
                        .append(" && systemctl daemon-reload\n}\n");
                step(new Step(come ? What.RELAY : What.CLOSE, its.node().name(), its.net(),
                        List.of(come ? "systemctl enable --now " + unit + ".socket"
                        : "systemctl disable --now " + unit + ".socket")), "  " + (come ? up : down) + "\n", "  " + (come ? down : up) + "\n");
            }
        }

        // Trying

        private void knock() {
            StringBuilder does = new StringBuilder("""
                      knock() {
                        p=$(docker inspect -f '{{.State.Pid}}' "$1" 2>/dev/null); [ "${p:-0}" -gt 0 ] || { echo untried; return; }
                        command -v nsenter >/dev/null 2>&1 && command -v bash >/dev/null 2>&1 && command -v timeout >/dev/null 2>&1 || { echo untried; return; }
                        for t in 1 2 3; do
                          timeout 3 nsenter -t "$p" -n bash -c 'exec 3<>"/dev/tcp/$0/$1"' "$2" "$3" 2>/dev/null && { echo yes; return; }
                          sleep 1
                        done
                        echo no
                      }
                    """);
            List<String> orders = new ArrayList<>();
            StringBuilder tries = new StringBuilder();
            for (Call call : now.calls()) {
                Node from = now.node(call.from());
                Node to = now.node(call.to());
                Path path = Fallout.path(now, call);
                if (call.port() == 0 || !call.drawn() && Fallout.path(was, call).equals(path)) {
                    continue;
                }
                Door door = to == null ? null : to.door(call.port(), "tcp");
                if (from == null || door == null || !path.there() || !from.container() || from.bodies().isEmpty() || !from.runs()) {
                    continue;
                }
                String address = path.way() == Way.NET ? "\"$(at " + quote(path.net()) + " " + quote(to.bodies().get(0).name()) + ")\""
                        : quote(path.address());
                orders.add(call.from() + " " + path.where());
                tries.append("  echo \"@@knock ").append(orders.size()).append(" $(knock ").append(quote(from.bodies().get(0).name())).append(' ')
                        .append(address).append(' ').append(path.port()).append(")\" >> \"$D/out\"\n");
            }
            if (!orders.isEmpty()) {
                step(new Step(What.KNOCK, "", "", orders), does.append(tries).append("  :\n").toString(), "");
            }
        }
    }
}
