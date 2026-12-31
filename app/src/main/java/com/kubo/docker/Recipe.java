package com.kubo.docker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.PortMapping;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * How a container was made, so that it can be made again with one thing changed: another image, one more port, less memory.
 *
 * <p>Docker is given back what it says of the container itself, whole. What Kubo has never heard of is kept too, where writing the
 * command somebody typed again would lose it. Only what the image brought is taken out, or the next image would be given the
 * variables of the one before.
 */
public final class Recipe {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern NAMELESS = Pattern.compile("[0-9a-f]{64}");

    /** Another network than the one it is made on, with what it is called and its address there. */
    public record Plug(String network, List<String> aliases, String address) {
    }

    private final ObjectNode config;
    private final ObjectNode host;
    private final JsonNode mounts;
    private final Map<String, JsonNode> networks = new LinkedHashMap<>();
    private final String id;
    private String name;
    private String image = "";

    private Recipe(String id, String name, ObjectNode config, ObjectNode host, JsonNode mounts) {
        this.id = id;
        this.name = name;
        this.config = config;
        this.host = host;
        this.mounts = mounts;
    }

    /**
     * @param container what {@code docker inspect} says of it
     * @param image     what it says of the image it was made from, empty when that one is gone
     * @return null when that cannot be read
     */
    public static Recipe of(String container, String image) {
        JsonNode one = first(container);
        if (one == null || !one.path("Config").isObject() || !one.path("HostConfig").isObject()) {
            return null;
        }
        String id = one.path("Id").asText("");
        Recipe recipe = new Recipe(id, one.path("Name").asText("").replaceFirst("^/", ""), one.path("Config").deepCopy(),
                one.path("HostConfig").deepCopy(), one.path("Mounts"));
        one.path("NetworkSettings").path("Networks").fields().forEachRemaining(entry -> recipe.networks.put(entry.getKey(), entry.getValue()));
        recipe.image = one.path("Config").path("Image").asText("");
        JsonNode from = first(image);
        recipe.clean(from == null ? MAPPER.createObjectNode() : from.path("Config"));
        return recipe;
    }

    /** The image a container is made from, by its own number, as its inspection tells it; empty when it does not. */
    static String from(String container) {
        JsonNode one = first(container);
        return one == null ? "" : one.path("Image").asText("");
    }

    /** The image it was asked to run. */
    public String image() {
        return image;
    }

    /** The same, to be changed on its own. */
    public Recipe copy() {
        Recipe other = new Recipe(id, name, config.deepCopy(), host.deepCopy(), mounts);
        other.networks.putAll(networks);
        other.image = image;
        return other;
    }

    private static JsonNode first(String output) {
        try {
            JsonNode root = MAPPER.readTree(output == null ? "" : output);
            JsonNode one = root != null && root.isArray() ? root.get(0) : root;
            return one != null && one.isObject() ? one : null;
        } catch (com.fasterxml.jackson.core.JacksonException notOurs) {
            return null;
        }
    }

    // What the image brought

    private void clean(JsonNode image) {
        if (config.path("Hostname").asText("").equals(id.length() > 12 ? id.substring(0, 12) : id)) {
            config.remove("Hostname");
        }
        config.remove(List.of("Image", "MacAddress", "ArgsEscaped", "OnBuild"));
        for (String key : List.of("Cmd", "Entrypoint", "WorkingDir", "User", "Healthcheck", "StopSignal", "Shell")) {
            if (config.path(key).equals(image.path(key)) || empty(config.path(key))) {
                config.remove(key);
            }
        }
        for (String key : List.of("Labels", "ExposedPorts", "Volumes")) {
            if (config.path(key).isObject()) {
                ObjectNode own = (ObjectNode) config.path(key);
                List<String> brought = new ArrayList<>();
                own.fields().forEachRemaining(entry -> {
                    if (image.path(key).path(entry.getKey()).equals(entry.getValue())) {
                        brought.add(entry.getKey());
                    }
                });
                own.remove(brought);
            }
        }
        Set<String> given = new HashSet<>();
        image.path("Env").forEach(line -> given.add(line.asText()));
        ArrayNode env = MAPPER.createArrayNode();
        config.path("Env").forEach(line -> {
            if (!given.contains(line.asText())) {
                env.add(line.asText());
            }
        });
        config.set("Env", env);
        ArrayNode links = MAPPER.createArrayNode();
        // Told as /db:/web/db, asked for as db:db.
        host.path("Links").forEach(link -> {
            String[] pair = link.asText().split(":");
            links.add(pair.length == 2 ? pair[0].replaceFirst("^/", "") + ":" + pair[1].substring(pair[1].lastIndexOf('/') + 1)
                    : link.asText());
        });
        if (!links.isEmpty()) {
            host.set("Links", links);
        }
        keepNameless();
    }

    /** The volumes the image asked for and nobody named: the next one is given the same, or it would start without its data. */
    private void keepNameless() {
        for (JsonNode mount : mounts) {
            String volume = mount.path("Name").asText("");
            if (mount.path("Type").asText("").equals("volume") && NAMELESS.matcher(volume).matches()) {
                String at = mount.path("Destination").asText("");
                if (binds().stream().noneMatch(bind -> bind.at().equals(at))) {
                    array("Binds").add(volume + ":" + at + (mount.path("RW").asBoolean(true) ? "" : ":ro"));
                }
            }
        }
    }

    private static boolean empty(JsonNode node) {
        return node.isMissingNode() || node.isNull() || node.isContainerNode() && node.isEmpty() || node.isTextual() && node.asText().isEmpty()
                || node.isNumber() && node.asDouble() == 0 || node.isBoolean() && !node.asBoolean();
    }

    private ArrayNode array(String key) {
        if (!host.path(key).isArray()) {
            host.set(key, MAPPER.createArrayNode());
        }
        return (ArrayNode) host.path(key);
    }

    private ObjectNode object(ObjectNode of, String key) {
        if (!of.path(key).isObject()) {
            of.set(key, MAPPER.createObjectNode());
        }
        return (ObjectNode) of.path(key);
    }

    // What it is

    public String name() {
        return name;
    }

    public String id() {
        return id;
    }

    /** It goes away by itself once it stops: there would be nothing to go back to. */
    public boolean passing() {
        return host.path("AutoRemove").asBoolean(false);
    }

    /** One folder or volume it is given. */
    public record Bind(String source, String at, boolean readOnly) {
        public boolean nameless() {
            return NAMELESS.matcher(source).matches();
        }

        public boolean volume() {
            return !source.startsWith("/");
        }
    }

    public List<Bind> binds() {
        List<Bind> all = new ArrayList<>();
        for (JsonNode one : host.path("Binds")) {
            Bind bind = bind(one.asText());
            if (bind != null) {
                all.add(bind);
            }
        }
        for (JsonNode one : host.path("Mounts")) {
            all.add(new Bind(one.path("Source").asText(""), one.path("Target").asText(""), one.path("ReadOnly").asBoolean(false)));
        }
        return all;
    }

    private static Bind bind(String written) {
        String[] part = written.split(":");
        return part.length < 2 ? null : new Bind(part[0], part[1], part.length > 2 && List.of(part[2].split(",")).contains("ro"));
    }

    /** Its variables, without those its image brings. */
    public Map<String, String> variables() {
        Map<String, String> all = new LinkedHashMap<>();
        config.path("Env").forEach(line -> {
            int equals = line.asText().indexOf('=');
            if (equals > 0) {
                all.put(line.asText().substring(0, equals), line.asText().substring(equals + 1));
            }
        });
        return all;
    }

    // What is changed

    public Recipe called(String another) {
        name = another;
        return this;
    }

    /** On these networks and no other, the first of them being the one it is made on; on none when there is none. */
    public Recipe on(List<String> nets) {
        Map<String, JsonNode> kept = new LinkedHashMap<>();
        nets.forEach(net -> kept.put(net, networks.getOrDefault(net, MAPPER.createObjectNode())));
        networks.clear();
        networks.putAll(kept);
        host.put("NetworkMode", nets.isEmpty() ? "none" : nets.get(0));
        return this;
    }

    public Recipe variables(Map<String, String> all) {
        ArrayNode env = MAPPER.createArrayNode();
        all.forEach((key, value) -> env.add(key + "=" + value));
        config.set("Env", env);
        return this;
    }

    /** @param address where it may be reached from: empty for everybody, 127.0.0.1 for this server only */
    public Recipe open(String address, int port, int inside, String protocol) {
        String key = inside + "/" + protocol;
        ObjectNode bindings = object(host, "PortBindings");
        ArrayNode its = bindings.path(key).isArray() ? (ArrayNode) bindings.path(key) : MAPPER.createArrayNode();
        its.addObject().put("HostIp", address).put("HostPort", String.valueOf(port));
        bindings.set(key, its);
        object(config, "ExposedPorts").putObject(key);
        return this;
    }

    /** Closes a port of the server, wherever it leads. */
    public Recipe close(int port, String protocol) {
        ObjectNode bindings = object(host, "PortBindings");
        List<String> none = new ArrayList<>();
        bindings.fields().forEachRemaining(entry -> {
            if (entry.getKey().endsWith("/" + protocol) && entry.getValue().isArray()) {
                for (Iterator<JsonNode> it = entry.getValue().iterator(); it.hasNext(); ) {
                    if (it.next().path("HostPort").asText("").equals(String.valueOf(port))) {
                        it.remove();
                    }
                }
                if (entry.getValue().isEmpty()) {
                    none.add(entry.getKey());
                }
            }
        });
        bindings.remove(none);
        return this;
    }

    public Recipe give(String source, String at, boolean readOnly) {
        take(at);
        array("Binds").add(source + ":" + at + (readOnly ? ":ro" : ""));
        return this;
    }

    /** Takes back what it is given at this place. */
    public Recipe take(String at) {
        for (Iterator<JsonNode> it = host.path("Binds").iterator(); it.hasNext(); ) {
            Bind bind = bind(it.next().asText());
            if (bind != null && bind.at().equals(at)) {
                it.remove();
            }
        }
        for (Iterator<JsonNode> it = host.path("Mounts").iterator(); it.hasNext(); ) {
            if (it.next().path("Target").asText("").equals(at)) {
                it.remove();
            }
        }
        return this;
    }

    /** @param memory in bytes; no limit is 0, for both */
    public Recipe limit(long memory, double cores) {
        host.put("Memory", memory);
        host.put("MemorySwap", memory == 0 ? 0 : memory * 2);
        if (host.path("MemoryReservation").asLong(0) > memory && memory > 0) {
            host.put("MemoryReservation", 0);
        }
        host.put("NanoCpus", Math.round(cores * 1e9));
        host.put("CpuQuota", 0);
        host.put("CpuPeriod", 0);
        return this;
    }

    public Recipe policy(String policy) {
        ObjectNode its = object(host, "RestartPolicy");
        its.put("Name", policy);
        if (!policy.equals("on-failure")) {
            its.put("MaximumRetryCount", 0);
        }
        return this;
    }

    /** @param most how big one file of its log may grow, 10m, and {@code files} how many are kept; empty for no limit */
    public Recipe log(String most, String files) {
        ObjectNode log = object(host, "LogConfig");
        if (log.path("Type").asText("").equals("none")) {
            log.put("Type", "json-file");
        }
        ObjectNode options = object(log, "Config");
        if (most.isEmpty()) {
            options.remove(List.of("max-size", "max-file"));
        } else {
            options.put("max-size", most).put("max-file", files);
        }
        return this;
    }

    /** Nothing it writes is kept. */
    public Recipe mute() {
        ObjectNode log = object(host, "LogConfig");
        log.put("Type", "none");
        log.putObject("Config");
        return this;
    }

    // What Docker is told

    /** The network it is made on; none when it uses another's. */
    private String home() {
        String mode = host.path("NetworkMode").asText("");
        return networks.containsKey(mode) ? mode : mode.equals("default") && networks.containsKey("bridge") ? "bridge" : "";
    }

    private static boolean plain(String network) {
        return List.of("bridge", "host", "none", "default").contains(network);
    }

    /** What it is called on a network, without the name Docker makes out of its id. */
    private List<String> aliases(JsonNode end) {
        List<String> all = new ArrayList<>();
        end.path("Aliases").forEach(alias -> {
            String one = alias.asText("");
            if (!one.isEmpty() && !id.startsWith(one) && !all.contains(one)) {
                all.add(one);
            }
        });
        return all;
    }

    /** What is sent to Docker to make it. */
    public String create(String image) {
        ObjectNode body = config.deepCopy();
        body.put("Image", image);
        body.set("HostConfig", host.deepCopy());
        String home = home();
        if (!home.isEmpty() && !plain(home)) {
            JsonNode its = networks.get(home);
            ObjectNode end = body.putObject("NetworkingConfig").putObject("EndpointsConfig").putObject(home);
            ArrayNode called = end.putArray("Aliases");
            aliases(its).forEach(called::add);
            if (its.path("IPAMConfig").isObject() && !its.path("IPAMConfig").isEmpty()) {
                end.set("IPAMConfig", its.path("IPAMConfig").deepCopy());
            }
            if (its.path("DriverOpts").isObject() && !its.path("DriverOpts").isEmpty()) {
                end.set("DriverOpts", its.path("DriverOpts").deepCopy());
            }
        }
        return body.toString();
    }

    /** The networks to plug it on once it is made. */
    public List<Plug> others() {
        List<Plug> all = new ArrayList<>();
        String home = home();
        networks.forEach((network, end) -> {
            if (network.equals("bridge") && !home.equals("bridge")) {
                // The usual one takes neither names nor an address that is asked for.
                all.add(new Plug(network, List.of(), ""));
            } else if (!network.equals(home) && !plain(network)) {
                all.add(new Plug(network, aliases(end), end.path("IPAMConfig").path("IPv4Address").asText("")));
            }
        });
        return all;
    }

    // The same as a Compose file

    /** What of it a Compose file made here does not carry, each by the name Docker gives it. */
    public List<String> left() {
        List<String> left = new ArrayList<>();
        host.fields().forEachRemaining(entry -> {
            if (!CARRIED.contains(entry.getKey()) && !empty(entry.getValue()) && !usual(entry.getKey(), entry.getValue())) {
                left.add(entry.getKey());
            }
        });
        for (JsonNode mount : host.path("Mounts")) {
            if (!Set.of("volume", "bind").contains(mount.path("Type").asText(""))) {
                left.add("Mounts");
            }
        }
        return left.stream().distinct().toList();
    }

    private static final Set<String> CARRIED = Set.of("Binds", "Mounts", "PortBindings", "RestartPolicy", "NetworkMode", "LogConfig",
            "Privileged", "CapAdd", "CapDrop", "Dns", "DnsSearch", "DnsOptions", "ExtraHosts", "GroupAdd", "SecurityOpt", "ReadonlyRootfs",
            "Init", "ShmSize", "Sysctls", "Tmpfs", "Memory", "MemorySwap", "MemoryReservation", "NanoCpus", "CpuShares", "CpusetCpus",
            "PidsLimit", "Devices", "PidMode", "IpcMode", "UTSMode", "UsernsMode", "Ulimits");

    /** What Docker writes for every container that asked for nothing. */
    private static boolean usual(String key, JsonNode value) {
        return switch (key) {
            case "ConsoleSize", "MaskedPaths", "ReadonlyPaths", "CgroupnsMode", "ContainerIDFile", "Isolation", "OomKillDisable" -> true;
            case "Runtime" -> value.asText().equals("runc") || value.asText().equals("io.containerd.runc.v2");
            case "CpuPeriod" -> value.asLong() == 100_000;
            case "MemorySwappiness" -> value.asLong() == -1;
            default -> false;
        };
    }

    /**
     * The same container as a service of a Compose file. Its volumes are those it has now: they are named as they are, and Compose is
     * told not to make others.
     *
     * @param service what it is called there
     */
    public String compose(String image, String service) {
        Yaml yaml = new Yaml();
        yaml.line(0, "services:").line(1, service + ":").pair(2, "image", image).pair(2, "container_name", name);
        String policy = host.path("RestartPolicy").path("Name").asText("");
        int times = host.path("RestartPolicy").path("MaximumRetryCount").asInt(0);
        yaml.pair(2, "restart", policy.isEmpty() || policy.equals("no") ? "" : policy + (times > 0 ? ":" + times : ""));
        yaml.pair(2, "hostname", config.path("Hostname").asText("")).pair(2, "user", config.path("User").asText(""))
                .pair(2, "working_dir", config.path("WorkingDir").asText(""));
        yaml.list(2, "entrypoint", texts(config.path("Entrypoint"))).list(2, "command", texts(config.path("Cmd")));
        List<String> ports = new ArrayList<>();
        host.path("PortBindings").fields().forEachRemaining(entry -> entry.getValue().forEach(one -> {
            String at = one.path("HostIp").asText("");
            String inside = entry.getKey().replaceFirst("/tcp$", "");
            String port = one.path("HostPort").asText("");
            ports.add((at.isEmpty() || at.equals("0.0.0.0") ? "" : (at.contains(":") ? "[" + at + "]" : at) + ":")
                    + (port.isEmpty() ? "" : port + ":") + inside);
        }));
        yaml.list(2, "ports", ports);
        if (!variables().isEmpty()) {
            yaml.line(2, "environment:");
            variables().forEach((key, value) -> yaml.pair(3, key, value, true));
        }
        Map<String, String> volumes = new LinkedHashMap<>();
        List<String> given = new ArrayList<>();
        for (Bind bind : binds()) {
            String source = bind.source();
            if (bind.volume()) {
                source = bind.nameless() ? "data" + (volumes.isEmpty() ? "" : String.valueOf(volumes.size() + 1)) : key(bind.source());
                volumes.put(source, bind.source());
            }
            given.add(source + ":" + bind.at() + (bind.readOnly() ? ":ro" : ""));
        }
        yaml.list(2, "volumes", given);
        String mode = host.path("NetworkMode").asText("");
        List<String> others = networks.keySet().stream().filter(network -> !plain(network)).toList();
        if (mode.equals("host") || mode.equals("none") || mode.startsWith("container:")) {
            yaml.pair(2, "network_mode", mode);
        } else if (others.isEmpty()) {
            yaml.pair(2, "network_mode", "bridge");
        } else {
            yaml.list(2, "networks", others.stream().map(Recipe::key).toList());
        }
        more(yaml);
        if (!volumes.isEmpty()) {
            yaml.line(0, "volumes:");
            volumes.forEach((key, volume) -> yaml.line(1, key + ":").pair(2, "name", volume).line(2, "external: true"));
        }
        if (!others.isEmpty() && !mode.equals("host")) {
            yaml.line(0, "networks:");
            others.forEach(network -> yaml.line(1, key(network) + ":").pair(2, "name", network).line(2, "external: true"));
        }
        return yaml.toString();
    }

    private void more(Yaml yaml) {
        long memory = host.path("Memory").asLong(0);
        long swap = host.path("MemorySwap").asLong(0);
        double cores = host.path("NanoCpus").asDouble(0) / 1e9;
        long shm = host.path("ShmSize").asLong(0);
        long pids = host.path("PidsLimit").asLong(0);
        yaml.pair(2, "mem_limit", memory == 0 ? "" : bytes(memory))
                .pair(2, "memswap_limit", memory == 0 || swap == 0 || swap == 2 * memory ? "" : swap < 0 ? "-1" : bytes(swap))
                .pair(2, "mem_reservation", host.path("MemoryReservation").asLong(0) == 0 ? "" : bytes(host.path("MemoryReservation").asLong()))
                .pair(2, "cpus", cores == 0 ? "" : figure(cores)).pair(2, "cpu_shares", number("CpuShares"))
                .pair(2, "cpuset", host.path("CpusetCpus").asText("")).pair(2, "pids_limit", pids <= 0 ? "" : String.valueOf(pids))
                .pair(2, "shm_size", shm == 0 || shm == 67_108_864 ? "" : bytes(shm))
                .pair(2, "privileged", yes("Privileged")).pair(2, "read_only", yes("ReadonlyRootfs")).pair(2, "init", yes("Init"))
                .pair(2, "pid", host.path("PidMode").asText("")).pair(2, "uts", host.path("UTSMode").asText(""))
                .pair(2, "userns_mode", host.path("UsernsMode").asText(""))
                .pair(2, "ipc", Set.of("", "private", "shareable").contains(host.path("IpcMode").asText("")) ? "" : host.path("IpcMode").asText(""))
                .pair(2, "stop_signal", config.path("StopSignal").asText(""))
                .pair(2, "stop_grace_period", config.path("StopTimeout").asLong(0) == 0 ? "" : config.path("StopTimeout").asLong() + "s")
                .pair(2, "tty", config.path("Tty").asBoolean(false) ? "true" : "")
                .pair(2, "stdin_open", config.path("OpenStdin").asBoolean(false) ? "true" : "");
        yaml.list(2, "cap_add", texts(host.path("CapAdd"))).list(2, "cap_drop", texts(host.path("CapDrop")))
                .list(2, "dns", texts(host.path("Dns"))).list(2, "dns_search", texts(host.path("DnsSearch")))
                .list(2, "dns_opt", texts(host.path("DnsOptions"))).list(2, "extra_hosts", texts(host.path("ExtraHosts")))
                .list(2, "group_add", texts(host.path("GroupAdd"))).list(2, "security_opt", texts(host.path("SecurityOpt")));
        List<String> devices = new ArrayList<>();
        host.path("Devices").forEach(one -> devices.add(one.path("PathOnHost").asText("") + ":" + one.path("PathInContainer").asText("")
                + (one.path("CgroupPermissions").asText("rwm").equals("rwm") ? "" : ":" + one.path("CgroupPermissions").asText(""))));
        yaml.list(2, "devices", devices);
        List<String> tmpfs = new ArrayList<>();
        host.path("Tmpfs").fields().forEachRemaining(one -> tmpfs.add(one.getKey() + (one.getValue().asText("").isEmpty() ? "" : ":"
                + one.getValue().asText())));
        yaml.list(2, "tmpfs", tmpfs);
        if (!empty(host.path("Sysctls"))) {
            yaml.line(2, "sysctls:");
            host.path("Sysctls").fields().forEachRemaining(one -> yaml.pair(3, one.getKey(), one.getValue().asText(""), true));
        }
        if (!empty(host.path("Ulimits"))) {
            yaml.line(2, "ulimits:");
            host.path("Ulimits").forEach(one -> yaml.line(3, one.path("Name").asText("") + ":").line(4, "soft: " + one.path("Soft").asLong())
                    .line(4, "hard: " + one.path("Hard").asLong()));
        }
        JsonNode log = host.path("LogConfig");
        boolean usual = log.path("Type").asText("json-file").equals("json-file");
        if (!usual || !empty(log.path("Config"))) {
            yaml.line(2, "logging:").pair(3, "driver", usual ? "" : log.path("Type").asText(""));
            if (!empty(log.path("Config"))) {
                yaml.line(3, "options:");
                log.path("Config").fields().forEachRemaining(one -> yaml.pair(4, one.getKey(), one.getValue().asText(""), true));
            }
        }
        JsonNode check = config.path("Healthcheck");
        if (!empty(check.path("Test"))) {
            yaml.line(2, "healthcheck:").list(3, "test", texts(check.path("Test"))).pair(3, "interval", time(check, "Interval"))
                    .pair(3, "timeout", time(check, "Timeout")).pair(3, "start_period", time(check, "StartPeriod"))
                    .pair(3, "retries", check.path("Retries").asInt(0) == 0 ? "" : check.path("Retries").asText());
        }
        Map<String, String> labels = new LinkedHashMap<>();
        config.path("Labels").fields().forEachRemaining(one -> {
            if (!one.getKey().startsWith("com.docker.compose.") && !one.getKey().startsWith("desktop.docker.io/")) {
                labels.put(one.getKey(), one.getValue().asText(""));
            }
        });
        if (!labels.isEmpty()) {
            yaml.line(2, "labels:");
            labels.forEach((key, value) -> yaml.pair(3, key, value, true));
        }
    }

    private String number(String key) {
        return host.path(key).asLong(0) == 0 ? "" : String.valueOf(host.path(key).asLong());
    }

    private String yes(String key) {
        return host.path(key).asBoolean(false) ? "true" : "";
    }

    private static String time(JsonNode check, String key) {
        long nano = check.path(key).asLong(0);
        return nano == 0 ? "" : nano % 1_000_000_000 == 0 ? nano / 1_000_000_000 + "s" : nano / 1_000_000 + "ms";
    }

    /** 512m, 2g: written the way people write it, whole or not at all. */
    public static String bytes(long value) {
        long mega = 1024 * 1024;
        return value % (1024 * mega) == 0 ? value / (1024 * mega) + "g" : value % mega == 0 ? value / mega + "m" : value + "b";
    }

    static String figure(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    /** What a volume or a network is called inside a Compose file. */
    static String key(String name) {
        String key = name.replaceAll("[^A-Za-z0-9._-]", "-");
        return key.isEmpty() ? "data" : key;
    }

    private static List<String> texts(JsonNode array) {
        List<String> all = new ArrayList<>();
        array.forEach(one -> all.add(one.asText("")));
        return all;
    }

    /** The ports it publishes, as the screens tell them. */
    public List<PortMapping> ports() {
        return DockerCommands.parseInspectPorts(host.path("PortBindings"));
    }

    /** The name a stack made of it is given: its own, in the letters Compose takes. */
    public static String project(String name) {
        String kept = name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_-]", "-").replaceFirst("^[_-]+", "");
        return kept.isEmpty() ? "app" : kept;
    }

    /** What an image is called, for a container whose name says nothing. */
    public static String service(String image) {
        return project(Box.program(image));
    }

    /** Writes a Compose file, a line at a time. A word that YAML would read as something else is put between quotes. */
    static final class Yaml {
        private static final Pattern PLAIN = Pattern.compile("[A-Za-z0-9/][A-Za-z0-9 _./:@+=,-]*");
        private static final Pattern OTHER = Pattern.compile("(?i)(?:y|yes|n|no|true|false|on|off|null|~)|[-+]?[0-9][0-9_]*(?:[.:][0-9]*)*(?:e[-+]?\\d+)?|0x[0-9a-f]+");
        private final StringBuilder text = new StringBuilder();

        Yaml line(int depth, String words) {
            text.append("  ".repeat(depth)).append(words).append('\n');
            return this;
        }

        /** Nothing for an empty value. */
        Yaml pair(int depth, String key, String value) {
            return value.isEmpty() ? this : pair(depth, key, value, !key.equals("cpus") && !value.equals("true") && !value.matches("-?\\d+"));
        }

        /** @param words it is words, whatever it looks like */
        Yaml pair(int depth, String key, String value, boolean words) {
            return line(depth, (PLAIN.matcher(key).matches() && !key.contains(": ") ? key : quoted(key)) + ": " + (words ? word(value) : value));
        }

        Yaml list(int depth, String key, List<String> values) {
            if (!values.isEmpty()) {
                line(depth, key + ":");
                values.forEach(value -> line(depth + 1, "- " + word(value)));
            }
            return this;
        }

        static String word(String value) {
            boolean plain = PLAIN.matcher(value).matches() && !OTHER.matcher(value).matches() && !value.contains(": ") && !value.endsWith(":")
                    && !value.endsWith(" ");
            return plain ? value : quoted(value);
        }

        /** A dollar starts a variable for Compose, unless it is doubled. */
        private static String quoted(String value) {
            StringBuilder out = new StringBuilder("\"");
            for (char c : value.toCharArray()) {
                switch (c) {
                    case '"' -> out.append("\\\"");
                    case '\\' -> out.append("\\\\");
                    case '\n' -> out.append("\\n");
                    case '\r' -> out.append("\\r");
                    case '\t' -> out.append("\\t");
                    case '$' -> out.append("$$");
                    default -> {
                        if (c < 0x20) {
                            out.append(String.format("\\x%02x", (int) c));
                        } else {
                            out.append(c);
                        }
                    }
                }
            }
            return out.append('"').toString();
        }

        @Override
        public String toString() {
            return text.toString();
        }
    }
}
