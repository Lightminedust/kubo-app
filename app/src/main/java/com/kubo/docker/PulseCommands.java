package com.kubo.docker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.model.docker.BoxFacts;
import com.kubo.model.docker.Pulse;
import com.kubo.monitor.parse.Sections;
import com.kubo.network.TalkCommands;
import com.kubo.files.ShellQuote;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One look at every container of a server in one command: the list, what Docker says of each, what each takes and whom it talks to.
 *
 * <p>What they take is read where the kernel counts it, not asked of {@code docker stats}, which keeps everybody waiting two seconds
 * each time. What Docker says of them is long and rarely changes: the server says it under a short key, and sends it only when the
 * key is not the one Kubo has.
 */
public final class PulseCommands {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String COMPOSE = "com.docker.compose.";

    private static String label(String name) {
        return "{{json (index . \"" + name + "\")}}";
    }

    /**
     * One line for each: its process, its id, its network mode, then the rest.
     *
     * <p>Docker runs this over its answer as it is written, where asking for what is not there is a mistake that loses the whole
     * line: what may be missing is asked for with {@code with} or {@code index}.
     */
    private static final String FACTS = "{{.State.Pid}} {{.Id}} {{if .HostConfig.NetworkMode}}{{.HostConfig.NetworkMode}}{{else}}-{{end}} "
            + "{\"name\":{{json .Name}},\"image\":{{json .Config.Image}},\"from\":{{json .Image}}"
            + "{{with .Config.Labels}},\"version\":" + label("org.opencontainers.image.version")
            + ",\"project\":" + label(COMPOSE + "project") + ",\"service\":" + label(COMPOSE + "service")
            + ",\"folder\":" + label(COMPOSE + "project.working_dir") + ",\"files\":" + label(COMPOSE + "project.config_files")
            + ",\"needs\":" + label(COMPOSE + "depends_on") + ",\"job\":" + label(COMPOSE + "oneoff") + "{{end}}"
            + ",\"created\":{{json .Created}},\"started\":{{json .State.StartedAt}},\"finished\":{{json .State.FinishedAt}}"
            + ",\"code\":{{.State.ExitCode}},\"killed\":{{.State.OOMKilled}},\"error\":{{json .State.Error}}"
            + ",\"again\":{{.RestartCount}}"
            + "{{with index .State \"Health\"}},\"failing\":{{.FailingStreak}}{{$o := \"\"}}{{with index . \"Log\"}}"
            + "{{range .}}{{if .ExitCode}}{{$o = .Output}}{{end}}{{end}}{{end}}{{if .FailingStreak}},\"said\":{{json (printf \"%.400s\" $o)}}"
            + "{{end}}{{end}}"
            + ",\"policy\":{{json .HostConfig.RestartPolicy.Name}},\"memory\":{{.HostConfig.Memory}}"
            + ",\"nano\":{{.HostConfig.NanoCpus}},\"quota\":{{.HostConfig.CpuQuota}},\"period\":{{.HostConfig.CpuPeriod}}"
            + ",\"privileged\":{{.HostConfig.Privileged}},\"user\":{{json .Config.User}}{{with .Config.Env}},\"env\":{{len .}}{{end}}"
            + ",\"driver\":{{json .HostConfig.LogConfig.Type}}{{with .HostConfig.LogConfig.Config}},\"most\":"
            + "{{json (index . \"max-size\")}},\"files\":{{json (index . \"max-file\")}}{{end}},\"path\":{{json .LogPath}}"
            + ",\"plugs\":[{{with .NetworkSettings.Networks}}{{range $n, $v := .}}[{{json $n}},{{json $v.IPAddress}},"
            + "{{json $v.GlobalIPv6Address}},{{json $v.Gateway}}],"
            + "{{end}}{{end}}[]],\"mounts\":{{json .Mounts}},\"ports\":{{json .NetworkSettings.Ports}}}";

    /**
     * What one container takes, in the two ways the kernel counts it. A process that was put in a group of its own inside its
     * container still counts with the whole of it.
     */
    private static final String WORK = "g=; c=; u=; [ -r /proc/$p/cgroup ] || continue\n"
            + "while IFS=: read -r n s q; do case $q in *\"$i\".scope*) q=${q%%\"$i\"*}$i.scope;; *\"$i\"*) q=${q%%\"$i\"*}$i;; esac\n"
            + "case \",$s,\" in *,memory,*) g=$q;; *,cpuacct,*) c=$q;; ,,) u=$q;; esac; done < /proc/$p/cgroup\n"
            + "if [ -n \"$g\" ]; then d=/sys/fs/cgroup/memory$g; f=memory.usage_in_bytes; k=total_inactive_file\n"
            + "else d=/sys/fs/cgroup$u; f=memory.current; k=inactive_file; fi\n"
            + "a=; x=0; t=0\n"
            + "[ -r \"$d/$f\" ] && read -r a < \"$d/$f\"\n"
            + "[ -r \"$d/memory.stat\" ] && while read -r n q; do [ \"$n\" = $k ] && { x=$q; break; }; done < \"$d/memory.stat\"\n"
            + "if [ -n \"$c\" ]; then for e in /sys/fs/cgroup/cpu,cpuacct /sys/fs/cgroup/cpuacct; do\n"
            + "[ -r \"$e$c/cpuacct.usage\" ] && { read -r t < \"$e$c/cpuacct.usage\"; break; }; done\n"
            + "elif [ -r \"$d/cpu.stat\" ]; then read -r n t < \"$d/cpu.stat\"; t=${t}000; fi\n"
            + "read -r w n < /proc/uptime\n"
            + "[ -z \"$a\" ] || echo \"$i $a $x $t $w\"\n";

    /** The connections of all of them at once: who came, whom they called, how many are open and how many are not answered. */
    private static final String TALK = "awk 'FNR == 1 { split(FILENAME, f, \"/\"); p = f[3] }"
            + " $4 == \"0A\" { split($2, a, \":\"); held[p \" \" a[2]] = 1 }"
            + " $4 == \"01\" || $4 == \"02\" || $4 == \"06\" { pair[p \" \" $2 \" \" $3] = $4 }"
            + " END { for (k in pair) { split(k, e, /[: ]/);"
            + " w = e[1] \" \" (((e[1] \" \" e[3]) in held) ? \"in \" e[3] \" \" e[4] : \"out \" e[5] \" \" e[4]);"
            + " seen[w] += 0; if (pair[k] == \"01\") open[w]++; if (pair[k] == \"02\") wait[w]++ }"
            + " for (w in seen) print w, open[w] + 0, wait[w] + 0 }' \"$@\"";

    private PulseCommands() {
    }

    /** @param known the key of what Kubo has already, or empty */
    public static String read(String known) {
        return "P=$(" + DockerCommands.LIST + ") || exit $?\n"
                + "echo '@@list'; printf '%s\\n' \"$P\"\n"
                + "ids=$(printf '%s\\n' \"$P\" | sed -n 's/.*\"ID\":\"\\([0-9a-f]*\\)\".*/\\1/p')\n"
                + "F=; [ -z \"$ids\" ] || F=$(docker inspect --format " + ShellQuote.quote(FACTS) + " $ids 2>/dev/null)\n"
                + "K=$(printf '%s' \"$F\" | cksum | tr ' ' -)\n"
                + "echo '@@key'; echo \"$K\"\n"
                + "[ \"$K\" = " + ShellQuote.quote(known) + " ] || { echo '@@facts'; printf '%s\\n' \"$F\"; }\n"
                + "echo '@@machine'; grep -E '^(MemTotal|MemAvailable):' /proc/meminfo\n"
                + "echo \"cores $(nproc 2>/dev/null || grep -c ^processor /proc/cpuinfo)\"\n"
                + "read -r l < /proc/stat; echo \"$l\"; read -r l < /proc/uptime; echo \"up $l\"\n"
                + "echo '@@work'; set --\n"
                + "while read -r p i m j; do [ \"${p:-0}\" != 0 ] || continue\n"
                + "case $m in host|container:*) ;; *) for e in tcp tcp6; do [ -r /proc/$p/net/$e ] && set -- \"$@\" /proc/$p/net/$e; done;; esac\n"
                + WORK
                + "done <<KUBO\n$F\nKUBO\n"
                + "echo '@@talk'; { [ $# -eq 0 ] || " + TALK + "; } && echo '@@heard'\n"
                + "true";
    }

    public static Pulse parse(String output) {
        Map<String, List<String>> parts = Sections.split(output);
        List<String> lines = parts.get("facts");
        Map<String, BoxFacts> facts = null;
        if (lines != null) {
            facts = new LinkedHashMap<>();
            for (String line : lines) {
                BoxFacts one = facts(line);
                if (one != null) {
                    facts.put(one.id(), one);
                }
            }
        }
        Map<String, Pulse.Work> work = new LinkedHashMap<>();
        for (String line : parts.getOrDefault("work", List.of())) {
            String[] part = line.strip().split("\\s+");
            if (part.length == 5) {
                long used = number(part[1]);
                long kept = number(part[2]);
                work.put(part[0], new Pulse.Work(used > kept ? used - kept : used, number(part[3]), decimal(part[4])));
            }
        }
        return new Pulse(DockerCommands.parseList(String.join("\n", parts.getOrDefault("list", List.of()))),
                String.join("", parts.getOrDefault("key", List.of())).strip(), facts, machine(parts.getOrDefault("machine", List.of())),
                work, parts.containsKey("heard") ? sockets(parts.getOrDefault("talk", List.of())) : null);
    }

    private static Pulse.Machine machine(List<String> lines) {
        long memory = 0;
        long free = 0;
        int cores = 0;
        double busy = 0;
        double up = 0;
        for (String line : lines) {
            String[] part = line.strip().split("\\s+");
            if (part.length < 2) {
                continue;
            }
            switch (part[0]) {
                case "MemTotal:" -> memory = number(part[1]) * 1024;
                case "MemAvailable:" -> free = number(part[1]) * 1024;
                case "cores" -> cores = (int) number(part[1]);
                case "up" -> up = decimal(part[1]);
                // user nice system idle iowait irq softirq steal, in hundredths of a second
                case "cpu" -> {
                    for (int i = 1; i < part.length && i <= 8; i++) {
                        busy += i == 4 || i == 5 ? 0 : number(part[i]) / 100.0;
                    }
                }
                default -> { }
            }
        }
        return new Pulse.Machine(memory, memory == 0 ? 0 : memory - free, cores, busy, up);
    }

    private static List<Pulse.Socket> sockets(List<String> lines) {
        List<Pulse.Socket> sockets = new ArrayList<>();
        for (String line : lines) {
            String[] part = line.strip().split("\\s+");
            if (part.length != 6) {
                continue;
            }
            try {
                sockets.add(new Pulse.Socket(Integer.parseInt(part[0]), part[1].equals("in"), Integer.parseInt(part[2], 16),
                        TalkCommands.address(part[3]), Integer.parseInt(part[4]), Integer.parseInt(part[5])));
            } catch (NumberFormatException ignored) {
                // A line in a shape this does not read.
            }
        }
        return sockets;
    }

    /** One line of {@link #FACTS}; null for one that is none. */
    static BoxFacts facts(String line) {
        String[] part = line.strip().split(" ", 4);
        if (part.length < 4 || !part[3].startsWith("{")) {
            return null;
        }
        JsonNode one;
        try {
            one = MAPPER.readTree(part[3]);
        } catch (com.fasterxml.jackson.core.JacksonException notOurs) {
            return null;
        }
        String name = text(one, "name");
        double cores = one.path("nano").asDouble(0) / 1e9;
        long quota = one.path("quota").asLong(0);
        long period = one.path("period").asLong(0);
        if (cores == 0 && quota > 0) {
            cores = quota / (double) (period > 0 ? period : 100_000);
        }
        List<BoxFacts.Plug> plugs = new ArrayList<>();
        for (JsonNode plug : one.path("plugs")) {
            if (plug.size() == 4) {
                plugs.add(new BoxFacts.Plug(plug.get(0).asText(""), plug.get(1).asText(""), plug.get(2).asText(""),
                        plug.get(3).asText("")));
            }
        }
        String policy = text(one, "policy");
        return new BoxFacts(part[1], name.startsWith("/") ? name.substring(1) : name, (int) number(part[0]), text(one, "image"),
                text(one, "from"), text(one, "version"),
                new BoxFacts.Place(text(one, "project"), text(one, "service"), text(one, "folder"), split(text(one, "files")),
                        split(text(one, "needs")).stream().map(need -> need.split(":")[0]).toList(),
                        text(one, "job").equalsIgnoreCase("true")),
                new BoxFacts.Life(moment(text(one, "created")), moment(text(one, "started")), moment(text(one, "finished")),
                        one.path("code").asInt(0), one.path("killed").asBoolean(false), text(one, "error").strip(),
                        one.path("again").asInt(0), one.path("failing").asInt(0), text(one, "said").strip(),
                        policy.isEmpty() ? "no" : policy),
                new BoxFacts.Rights(one.path("memory").asLong(0), cores, one.path("privileged").asBoolean(false),
                        part[2].equals("-") ? "" : part[2], text(one, "user")),
                plugs, DockerCommands.parseMounts(one.path("mounts")), DockerCommands.parseInspectPorts(one.path("ports")),
                one.path("env").asInt(0), new BoxFacts.Log(text(one, "driver"), text(one, "most"), text(one, "files"), text(one, "path")));
    }

    private static String text(JsonNode node, String key) {
        String text = node.path(key).asText("");
        return text.equals("null") || text.equals("<no value>") ? "" : text;
    }

    private static List<String> split(String text) {
        List<String> words = new ArrayList<>();
        for (String word : text.split(",")) {
            if (!word.isBlank()) {
                words.add(word.strip());
            }
        }
        return words;
    }

    /** Docker writes a year 1 for what never was. */
    static Instant moment(String written) {
        if (written.isEmpty() || written.startsWith("0001-")) {
            return null;
        }
        try {
            return java.time.OffsetDateTime.parse(written).toInstant();
        } catch (DateTimeParseException unknown) {
            return null;
        }
    }

    private static long number(String text) {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static double decimal(String text) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
