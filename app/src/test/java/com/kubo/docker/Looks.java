package com.kubo.docker;

import com.kubo.model.docker.Around;
import com.kubo.model.docker.Yard;
import com.kubo.model.network.Firewall;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** What a server answers when its containers are looked at, written by hand: one line of Docker's list and one of its facts for each. */
final class Looks {

    static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    /** One container, as Docker tells it. Everything that is not said is what Docker says of a plain one. */
    static final class One {
        private final String name;
        private final int pid;
        private String stack = "";
        private String service = "";
        private String image = "base:1";
        private String state = "running";
        private String status = "Up 2 days";
        private String ports = "";
        private String inside = "";
        private String needs = "";
        private String plugs = "";
        private String mounts = "";
        private String more = "";
        private String policy = "unless-stopped";
        private String mode = "shop_default";
        private long memory;
        private int restarts;
        private int code;
        private boolean killed;
        private Instant created = NOW.minusSeconds(172_800);
        private Instant started = NOW.minusSeconds(172_799);
        private Instant finished;

        private One(String name, int pid) {
            this.name = name;
            this.pid = pid;
        }

        One in(String its, String as) {
            stack = its;
            service = as;
            return this;
        }

        One of(String its) {
            image = its;
            return this;
        }

        One state(String its, String said) {
            state = its;
            status = said;
            return this;
        }

        One started(Instant at) {
            started = at;
            return this;
        }

        One created(Instant at) {
            created = at;
            return this;
        }

        One ended(Instant at, int with) {
            finished = at;
            code = with;
            return this;
        }

        One restarts(int times) {
            restarts = times;
            return this;
        }

        One killed() {
            killed = true;
            return this;
        }

        One policy(String its) {
            policy = its;
            return this;
        }

        One memory(long most) {
            memory = most;
            return this;
        }

        One needs(String... services) {
            needs = String.join(",", java.util.Arrays.stream(services).map(one -> one + ":service_started:false").toList());
            return this;
        }

        One plug(String network, String address, String gateway) {
            plugs += "[\"" + network + "\",\"" + address + "\",\"\",\"" + gateway + "\"],";
            return this;
        }

        One mode(String its) {
            mode = its;
            return this;
        }

        One port(String outside, int from, int to) {
            ports += (ports.isEmpty() ? "" : ", ") + outside + ":" + from + "->" + to + "/tcp";
            inside += (inside.isEmpty() ? "" : ",") + "\"" + to + "/tcp\":[{\"HostIp\":\"" + outside + "\",\"HostPort\":\"" + from + "\"}]";
            return this;
        }

        One volume(String its, String at) {
            mounts += (mounts.isEmpty() ? "" : ",") + "{\"Type\":\"volume\",\"Name\":\"" + its + "\",\"Source\":\"/var/lib/docker/volumes/" + its
                    + "/_data\",\"Destination\":\"" + at + "\",\"RW\":true}";
            return this;
        }

        One bind(String from, String at) {
            mounts += (mounts.isEmpty() ? "" : ",") + "{\"Type\":\"bind\",\"Source\":\"" + from + "\",\"Destination\":\"" + at + "\",\"RW\":true}";
            return this;
        }

        /** Something else Docker says of it, as it writes it. */
        One and(String json) {
            more += "," + json;
            return this;
        }

        String id() {
            return Looks.id(name);
        }

        private String listed() {
            return "{\"ID\":\"" + id() + "\",\"Names\":\"" + name + "\",\"Image\":\"" + image + "\",\"State\":\"" + state + "\",\"Status\":\""
                    + status
                    + "\",\"Ports\":\"" + ports + "\",\"Labels\":\"" + (stack.isEmpty() ? "" : "com.docker.compose.project=" + stack
                    + ",com.docker.compose.service=" + service) + "\"}";
        }

        private String facts() {
            return pid + " " + id() + " " + mode + " {\"name\":\"/" + name + "\",\"image\":\"" + image + "\",\"from\":\"sha256:" + "1".repeat(64)
                    + "\""
                    + (stack.isEmpty() ? "" : ",\"project\":\"" + stack + "\",\"service\":\"" + service + "\",\"folder\":\"/srv/" + stack
                    + "\",\"files\":\"/srv/"
                    + stack + "/compose.yml\",\"needs\":\"" + needs + "\",\"job\":\"False\"") + ",\"created\":\"" + created + "\",\"started\":\""
                    + (started == null ? "0001-01-01T00:00:00Z" : started) + "\",\"finished\":\""
                    + (finished == null ? "0001-01-01T00:00:00Z" : finished)
                    + "\",\"code\":" + code + ",\"killed\":" + killed + ",\"error\":\"\",\"again\":" + restarts + ",\"policy\":\"" + policy
                    + "\",\"memory\":"
                    + memory + ",\"nano\":0,\"quota\":0,\"period\":0,\"privileged\":false,\"user\":\"\",\"env\":3,\"driver\":\"json-file\",\"path\":\""
                    + "/var/lib/docker/containers/x-json.log\"" + more + ",\"plugs\":[" + plugs + "[]],\"mounts\":[" + mounts + "],\"ports\":{"
                    + inside + "}}";
        }
    }

    private Looks() {
    }

    static One box(String name, int pid) {
        return new One(name, pid);
    }

    static String id(String name) {
        return String.format("%064x", new java.math.BigInteger(1, name.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    /** @param seconds how long the server has been up: what is counted is counted since then */
    static String look(double seconds, List<String> work, List<String> talk, One... all) {
        List<String> lines = new ArrayList<>(List.of("@@list"));
        for (One one : all) {
            lines.add(one.listed());
        }
        lines.addAll(List.of("@@key", "12-34", "@@facts"));
        for (One one : all) {
            lines.add(one.facts());
        }
        lines.addAll(List.of("@@machine", "MemTotal: 8000000 kB", "MemAvailable: 5000000 kB", "cores 4",
                "cpu " + Math.round(seconds * 100) + " 0 0 900 0 0 0 0",
                "up " + seconds + " 1.0", "@@work"));
        lines.addAll(work);
        lines.add("@@talk");
        lines.addAll(talk);
        lines.add("@@heard");
        return String.join("\n", lines) + "\n";
    }

    static Yard yard(One... all) {
        return new BoxBook().take(PulseCommands.parse(look(100, List.of(), List.of(), all)), NOW);
    }

    /** The same with what stands around them. */
    static Yard yard(Around around, One... all) {
        BoxBook book = new BoxBook();
        book.take(PulseCommands.parse(look(100, List.of(), List.of(), all)), NOW);
        book.around(around);
        return book.yard();
    }

    static Around around(Firewall wall, Map<String, Long> logs, Instant booted, List<Around.Event> events) {
        return new Around(true, wall, false, logs, "/var/lib/docker", 80_000_000_000L, 30_000_000_000L, List.of("203.0.113.7"), booted, events);
    }
}
