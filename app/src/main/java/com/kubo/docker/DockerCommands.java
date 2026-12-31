package com.kubo.docker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.files.ShellQuote;
import com.kubo.model.docker.ContainerDetails;
import com.kubo.model.docker.ContainerInside;
import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.ContainerStats;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerStatus;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.DockerImage;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.DockerStatus.Availability;
import com.kubo.model.docker.EnvVar;
import com.kubo.model.docker.Health;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.PortMapping;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Docker CLI commands Kubo runs and the reading of their answers. Every value uses {@code --format '{{json .}}'}
 * so the output is one JSON object per line, robust to spaces in names, images and status.
 */
public final class DockerCommands {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private DockerCommands() {
    }

    /**
     * Tells whether Docker is installed and reachable. Prints "ABSENT", "OK &lt;version&gt;", or "NO" followed by
     * what Docker said, which tells a refused account from a daemon that does not run. An account that is refused hears nothing else
     * while Docker is stopped, for its door stays where it was: systemd says it then, with "DOWN".
     */
    public static final String STATUS = "if ! command -v docker >/dev/null 2>&1; then echo ABSENT; exit 0; fi; "
            + "V=$(docker version --format '{{.Server.Version}}' 2>/dev/null) && printf 'OK %s\\n' \"$V\" "
            + "|| { echo NO; docker version --format '{{.Server.Version}}' 2>&1 | tail -n 3; "
            + "s() { systemctl show -p LoadState -p ActiveState \"$1\" 2>/dev/null | tr '\\n' ' '; }; "
            + "case $(s docker.service) in *=loaded*=inactive*|*=loaded*=failed*) case $(s docker.socket) in *=active*) ;; *) echo DOWN;; esac;; esac; }";

    public static final String LIST = "docker ps -a --no-trunc --format '{{json .}}'";

    /** The containers Compose started from this folder, running or not. */
    public static String listIn(String folder) {
        return "docker ps -a --no-trunc --filter " + ShellQuote.quote("label=com.docker.compose.project.working_dir="
                + folder) + " --format '{{json .}}'";
    }

    /** Where the stacks that have containers were started from, one a line: the folder, then the stack. */
    public static final String STACK_FOLDERS = "docker ps -a --filter label=com.docker.compose.project "
            + "--format '{{.Label \"com.docker.compose.project.working_dir\"}}|"
            + "{{.Label \"com.docker.compose.project\"}}' | sort -u";
    public static final String STATS = "docker stats --no-stream --no-trunc --format '{{json .}}'";

    public static DockerStatus parseStatus(String output, boolean needsRoot) {
        String text = output.strip();
        if (text.startsWith("OK")) {
            return new DockerStatus(Availability.USABLE, text.substring(2).strip(), needsRoot);
        }
        if (text.isEmpty()) {
            return new DockerStatus(Availability.NO_ANSWER, "", needsRoot);
        }
        if (text.equals("NOPERM")) {
            return new DockerStatus(Availability.NO_PERMISSION, "", needsRoot);
        }
        if (text.equals("ABSENT")) {
            return new DockerStatus(Availability.ABSENT, "", false);
        }
        String said = text.startsWith("NO") ? text.substring(2).strip() : text;
        if (said.equals("DOWN") || said.endsWith("\nDOWN")) {
            return new DockerStatus(Availability.STOPPED, "", needsRoot);
        }
        String lower = said.toLowerCase(Locale.ROOT);
        if (said.isEmpty() || lower.contains("permission denied")) {
            return new DockerStatus(Availability.NO_PERMISSION, "", needsRoot);
        }
        if (lower.contains("cannot connect to the docker daemon") || lower.contains("is the docker daemon running")
                || lower.contains("no such file or directory")) {
            return new DockerStatus(Availability.STOPPED, "", needsRoot);
        }
        String first = said.lines().map(String::strip).filter(line -> !line.isEmpty()).reduce((a, b) -> b).orElse("");
        return new DockerStatus(Availability.OTHER, "", needsRoot, first);
    }

    public static String inspect(String id) {
        return "docker inspect " + ShellQuote.quote(id);
    }

    /**
     * The last {@code lines} lines of a container's logs, output and errors together, without following.
     */
    public static String logs(String id, int lines) {
        return "docker logs --tail " + Math.max(1, lines) + " --timestamps " + ShellQuote.quote(id) + " 2>&1";
    }

    public static String start(String id) {
        return "docker start " + ShellQuote.quote(id);
    }

    public static String stop(String id) {
        return "docker stop " + ShellQuote.quote(id);
    }

    public static String restart(String id) {
        return "docker restart " + ShellQuote.quote(id);
    }

    /** One verb for several containers at once: start, stop or restart. */
    public static String each(String verb, List<String> ids) {
        if (!List.of("start", "stop", "restart").contains(verb) || ids.isEmpty()) {
            throw new IllegalArgumentException("Not asked of containers: " + verb);
        }
        StringBuilder command = new StringBuilder("docker ").append(verb);
        ids.forEach(id -> command.append(' ').append(ShellQuote.quote(id)));
        return command.toString();
    }

    public static String unpause(String id) {
        return "docker unpause " + ShellQuote.quote(id);
    }

    /**
     * Removes a container, stopping it first if it is running.
     */
    public static String remove(String id) {
        return "docker rm -f " + ShellQuote.quote(id);
    }

    /**
     * Runs one command inside a container through its shell; not interactive.
     */
    public static String exec(String id, String command) {
        return "docker exec " + ShellQuote.quote(id) + " /bin/sh -c " + ShellQuote.quote(command);
    }

    /** Removes these containers and nothing else; one that started meanwhile is refused by Docker and stays. */
    public static String removeStopped(List<String> ids) {
        return "docker rm " + quoted(ids);
    }

    /** Removes these images and nothing else; one that is in use is refused by Docker and stays. */
    public static String removeImages(List<String> references) {
        return "docker rmi " + quoted(references);
    }

    private static String quoted(List<String> names) {
        if (names.isEmpty()) {
            throw new IllegalArgumentException("Nothing to remove");
        }
        return String.join(" ", names.stream().map(ShellQuote::quote).toList());
    }

    /**
     * The space a prune reclaimed, in bytes: its "Total reclaimed space" line, or "Total" as the builder writes it.
     */
    public static long parseReclaimed(String output) {
        for (String line : output.split("\\R")) {
            String lower = line.strip().toLowerCase(Locale.ROOT);
            if (lower.contains("reclaimed space") || lower.startsWith("total:")) {
                int colon = line.indexOf(':');
                if (colon >= 0) {
                    return parseSize(line.substring(colon + 1));
                }
            }
        }
        return 0;
    }

    // Images

    public static final String IMAGES = "docker images --format '{{json .}}'";

    public static List<DockerImage> parseImages(String output) {
        List<DockerImage> images = new ArrayList<>();
        for (String line : output.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            try {
                JsonNode node = MAPPER.readTree(line);
                String id = node.path("ID").asText("");
                if (id.isEmpty()) {
                    continue;
                }
                String repository = node.path("Repository").asText("");
                String tag = node.path("Tag").asText("");
                boolean dangling = repository.equals("<none>") || repository.isEmpty();
                images.add(new DockerImage(id, repository, tag, parseSize(node.path("Size").asText("0B")),
                        node.path("CreatedSince").asText(""), dangling || tag.equals("<none>")));
            } catch (com.fasterxml.jackson.core.JacksonException ignored) {
                // Skip.
            }
        }
        return images;
    }

    /**
     * Everything Docker keeps on the disk, with what each image shares and which volumes are linked. One object, not
     * a line per thing; slower than a listing, because Docker measures before it answers. It names each image once, by the first of
     * its names: they are all listed after it.
     */
    public static final String DISK = "docker system df -v --format '{{json .}}' || exit $?\n"
            // The object comes without an end of line.
            + "echo; echo '@@names'\n"
            + "docker images --no-trunc --format '{{.ID}} {{.Repository}}:{{.Tag}}'";

    /** Reads {@link #DISK}; null when it is not the answer expected, such as from a Docker too old for it. */
    public static DockerDisk parseDisk(String output) {
        String[] parts = output.split("(?m)^@@names$", 2);
        JsonNode root;
        try {
            root = MAPPER.readTree(parts[0].strip());
        } catch (com.fasterxml.jackson.core.JacksonException e) {
            return null;
        }
        if (root == null || !root.isObject() || !root.path("Images").isArray()) {
            return null;
        }
        List<DockerImage> images = new ArrayList<>();
        for (JsonNode node : root.path("Images")) {
            String id = node.path("ID").asText("");
            if (id.isEmpty()) {
                continue;
            }
            String repository = node.path("Repository").asText("");
            String tag = node.path("Tag").asText("");
            String unique = node.path("UniqueSize").asText("");
            images.add(new DockerImage(id, repository, tag, parseSize(node.path("Size").asText("0B")),
                    node.path("CreatedSince").asText(""), repository.equals("<none>") || repository.isEmpty()
                    || tag.equals("<none>"), unique.isEmpty() || unique.equals("N/A") ? -1 : parseSize(unique)));
        }
        images.sort((a, b) -> Long.compare(b.sizeBytes(), a.sizeBytes()));
        if (parts.length > 1) {
            images.replaceAll(image -> image.named(others(image, parts[1])));
        }
        List<DockerDisk.Volume> volumes = new ArrayList<>();
        for (JsonNode node : root.path("Volumes")) {
            String name = node.path("Name").asText("");
            if (!name.isEmpty()) {
                volumes.add(new DockerDisk.Volume(name, parseSize(node.path("Size").asText("0B")),
                        number(node.path("Links").asText(""))));
            }
        }
        volumes.sort((a, b) -> Long.compare(b.size(), a.size()));
        long cache = 0;
        long idle = 0;
        for (JsonNode node : root.path("BuildCache")) {
            long size = parseSize(node.path("Size").asText("0B"));
            // A shared layer is counted with the image it is shared with.
            if (!node.path("Shared").asText("false").equals("true")) {
                cache += size;
                if (!node.path("InUse").asText("false").equals("true")) {
                    idle += size;
                }
            }
        }
        return new DockerDisk(images, volumes, cache, idle, true);
    }

    private static List<String> others(DockerImage image, String listed) {
        return listed.lines().map(line -> line.strip().split(" ", 2)).filter(one -> one.length == 2 && !one[1].contains("<none>")
                && image.is(one[0]) && !one[1].equals(image.reference())).map(one -> one[1]).distinct().toList();
    }

    /** One line for each image, where a listing has one for each of its names. */
    static List<DockerImage> once(List<DockerImage> listed) {
        Map<String, DockerImage> all = new LinkedHashMap<>();
        for (DockerImage one : listed) {
            all.merge(one.id(), one, (first, next) -> first.named(java.util.stream.Stream.concat(first.others().stream(),
                    java.util.stream.Stream.of(next.reference())).toList()));
        }
        return List.copyOf(all.values());
    }

    private static int number(String text) {
        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Removes the build cache no build is using. */
    public static final String PRUNE_CACHE = "docker builder prune -f";

    public static String removeVolume(String name) {
        return "docker volume rm " + ShellQuote.quote(name);
    }

    // Networks

    /** Every network with its addresses and who is on it, in one answer. */
    public static final String NETWORK_DETAILS =
            "docker network ls -q | xargs -r docker network inspect 2>/dev/null";

    /** Reads {@link #NETWORK_DETAILS}; empty when it could not be read. */
    public static List<DockerNetwork> parseNetworkDetails(String output) {
        List<DockerNetwork> networks = new ArrayList<>();
        JsonNode root;
        try {
            root = MAPPER.readTree(output.strip());
        } catch (com.fasterxml.jackson.core.JacksonException e) {
            return networks;
        }
        if (root == null || !root.isArray()) {
            return networks;
        }
        for (JsonNode node : root) {
            String name = node.path("Name").asText("");
            String id = node.path("Id").asText("");
            if (name.isEmpty() || id.isEmpty()) {
                continue;
            }
            JsonNode config = node.path("IPAM").path("Config");
            JsonNode pool = config.isArray() && config.size() > 0 ? config.get(0) : null;
            List<String> members = new ArrayList<>();
            Map<String, String> addresses = new LinkedHashMap<>();
            node.path("Containers").fields().forEachRemaining(entry -> {
                String member = entry.getValue().path("Name").asText("");
                if (!member.isEmpty()) {
                    members.add(member);
                    String address = entry.getValue().path("IPv4Address").asText("");
                    int slash = address.indexOf('/');
                    addresses.put(member, slash < 0 ? address : address.substring(0, slash));
                }
            });
            networks.add(new DockerNetwork(id, name, node.path("Driver").asText(""), node.path("Scope").asText(""),
                    members, pool == null ? "" : pool.path("Subnet").asText(""),
                    pool == null ? "" : pool.path("Gateway").asText(""), node.path("Internal").asBoolean(false),
                    addresses, node.path("Options").path("com.docker.network.bridge.name").asText("")));
        }
        return networks;
    }

    public static String connect(String network, String container) {
        return "docker network connect " + ShellQuote.quote(network) + " " + ShellQuote.quote(container);
    }

    public static String disconnect(String network, String container) {
        return "docker network disconnect " + ShellQuote.quote(network) + " " + ShellQuote.quote(container);
    }

    /** @param internal nothing on it reaches the outside */
    public static String createNetwork(String name, boolean internal) {
        return "docker network create " + (internal ? "--internal " : "") + ShellQuote.quote(name);
    }

    public static String removeNetwork(String name) {
        return "docker network rm " + ShellQuote.quote(name);
    }

    /** True for a name Docker takes for a network. */
    public static boolean validNetworkName(String name) {
        return name != null && name.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,62}");
    }

    /** What Docker does with a container when the server starts again: "unless-stopped" or "no". */
    public static String restartPolicy(String id, boolean comesBack) {
        return "docker update --restart " + (comesBack ? "unless-stopped" : "no") + " " + ShellQuote.quote(id);
    }

    /** What is left out stays as it is: Docker takes no word for "no limit" once there is one. */
    public static String limits(String id, long memory, double cores, String policy) {
        return "docker update" + (memory > 0 ? " --memory " + memory + " --memory-swap " + memory * 2 : "")
                + (cores > 0 ? " --cpus " + Recipe.figure(cores) : "") + (policy.isEmpty() ? "" : " --restart " + ShellQuote.quote(policy))
                + " " + ShellQuote.quote(id);
    }

    public static final String NETWORKS = "docker network ls --format '{{json .}}'";

    public static List<DockerNetwork> parseNetworks(String output) {
        List<DockerNetwork> networks = new ArrayList<>();
        for (String line : output.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            try {
                JsonNode node = MAPPER.readTree(line);
                String id = node.path("ID").asText("");
                String name = node.path("Name").asText("");
                if (id.isEmpty() || name.isEmpty()) {
                    continue;
                }
                networks.add(new DockerNetwork(id, name, node.path("Driver").asText(""),
                        node.path("Scope").asText(""), List.of()));
            } catch (com.fasterxml.jackson.core.JacksonException ignored) {
                // Skip.
            }
        }
        return networks;
    }

    // Run a new container

    /**
     * Starts a new detached container from an image, with optional published ports and a name.
     *
     * @param ports each entry a "hostPort:containerPort" mapping
     */
    public static String run(String image, String name, List<String> ports) {
        StringBuilder command = new StringBuilder("docker run -d");
        if (name != null && !name.isBlank()) {
            command.append(" --name ").append(ShellQuote.quote(name));
        }
        if (ports != null) {
            for (String port : ports) {
                command.append(" -p ").append(ShellQuote.quote(port));
            }
        }
        command.append(' ').append(ShellQuote.quote(image));
        return command.toString();
    }

    /**
     * Why an image reference cannot be used, or empty when it can.
     */
    public static java.util.Optional<String> imageProblem(String image) {
        String value = image == null ? "" : image.strip();
        if (value.isEmpty()) {
            return java.util.Optional.of("Type an image, e.g. redis:alpine");
        }
        if (!value.matches("[A-Za-z0-9][A-Za-z0-9._/:@-]*")) {
            return java.util.Optional.of("An image name uses letters, digits and . _ - / : @");
        }
        return java.util.Optional.empty();
    }

    /**
     * A "hostPort:containerPort" mapping from two ports, or empty when either is out of range.
     */
    public static java.util.Optional<String> portMapping(String hostPort, String containerPort) {
        return portMapping(hostPort, containerPort, false);
    }

    /**
     * The same, bound to 127.0.0.1 when {@code local}: only this server reaches it, such as Nginx in front of it.
     * Docker writes its own firewall rules for a published port, so binding is what keeps it in, not UFW.
     */
    public static java.util.Optional<String> portMapping(String hostPort, String containerPort, boolean local) {
        try {
            int host = Integer.parseInt(hostPort.strip());
            int container = Integer.parseInt(containerPort.strip());
            if (host < 1 || host > 65535 || container < 1 || container > 65535) {
                return java.util.Optional.empty();
            }
            return java.util.Optional.of((local ? "127.0.0.1:" : "") + host + ":" + container);
        } catch (NumberFormatException e) {
            return java.util.Optional.empty();
        }
    }

    public static List<DockerContainer> parseList(String output) {
        List<DockerContainer> containers = new ArrayList<>();
        for (String line : output.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            try {
                JsonNode node = MAPPER.readTree(line);
                String id = node.path("ID").asText("");
                if (id.isEmpty()) {
                    continue;
                }
                String status = node.path("Status").asText("");
                String networks = node.path("Networks").asText("");
                Map<String, String> labels = parseLabels(node.path("Labels").asText(""));
                containers.add(new DockerContainer(id, node.path("Names").asText(""), node.path("Image").asText(""),
                        ContainerState.parse(node.path("State").asText("")), Health.fromStatus(status), status,
                        labels.getOrDefault("com.docker.compose.project", ""),
                        labels.getOrDefault("com.docker.compose.service", ""),
                        parsePorts(node.path("Ports").asText("")), null, networks.isBlank() ? List.of()
                        : List.of(networks.split(","))));
            } catch (com.fasterxml.jackson.core.JacksonException ignored) {
                // A line that is not the JSON we asked for is skipped.
            }
        }
        return containers;
    }

    /**
     * The networks each container is on, container name to its network names, read from the same {@code docker ps}.
     */
    public static Map<String, List<String>> parseNetworkMembership(String output) {
        Map<String, List<String>> membership = new LinkedHashMap<>();
        for (String line : output.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            try {
                JsonNode node = MAPPER.readTree(line);
                String name = node.path("Names").asText("");
                String networks = node.path("Networks").asText("");
                if (!name.isEmpty() && !networks.isBlank()) {
                    membership.put(name, List.of(networks.split(",")));
                }
            } catch (com.fasterxml.jackson.core.JacksonException ignored) {
                // Skip.
            }
        }
        return membership;
    }

    private static Map<String, String> parseLabels(String labels) {
        Map<String, String> map = new LinkedHashMap<>();
        for (String pair : labels.split(",")) {
            int equals = pair.indexOf('=');
            if (equals > 0) {
                map.put(pair.substring(0, equals).strip(), pair.substring(equals + 1).strip());
            }
        }
        return map;
    }

    /**
     * Container id (short or full) to its live figures.
     */
    public static Map<String, ContainerStats> parseStats(String output) {
        Map<String, ContainerStats> stats = new LinkedHashMap<>();
        for (String line : output.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            try {
                JsonNode node = MAPPER.readTree(line);
                String id = node.hasNonNull("ID") ? node.get("ID").asText() : node.path("Container").asText("");
                if (id.isEmpty()) {
                    continue;
                }
                String[] memory = node.path("MemUsage").asText("0B / 0B").split("/");
                stats.put(id, new ContainerStats(
                        parsePercent(node.path("CPUPerc").asText("0%")),
                        parseSize(memory[0]),
                        memory.length > 1 ? parseSize(memory[1]) : 0,
                        parsePercent(node.path("MemPerc").asText("0%"))));
            } catch (com.fasterxml.jackson.core.JacksonException ignored) {
                // Skip an unexpected line.
            }
        }
        return stats;
    }

    /**
     * The result of {@code docker inspect}: a one-element JSON array.
     */
    public static ContainerDetails parseInspect(String output) {
        try {
            JsonNode root = MAPPER.readTree(output);
            JsonNode c = root.isArray() && root.size() > 0 ? root.get(0) : root;
            if (c == null || !c.isObject()) {
                return null;
            }
            JsonNode config = c.path("Config");
            JsonNode hostConfig = c.path("HostConfig");
            String command = joinArray(c.path("Path"), c.path("Args"));
            String restart = hostConfig.path("RestartPolicy").path("Name").asText("no");

            return new ContainerDetails(
                    c.path("Id").asText(""),
                    stripSlash(c.path("Name").asText("")),
                    config.path("Image").asText(""),
                    ContainerState.parse(c.path("State").path("Status").asText("")),
                    command,
                    restart.isBlank() ? "no" : restart,
                    c.path("Created").asText(""),
                    parseInspectPorts(c.path("NetworkSettings").path("Ports")),
                    parseMounts(c.path("Mounts")),
                    parseEnv(config.path("Env")), parseInside(c, config, hostConfig));
        } catch (com.fasterxml.jackson.core.JacksonException e) {
            return null;
        }
    }

    private static ContainerInside parseInside(JsonNode c, JsonNode config, JsonNode hostConfig) {
        JsonNode state = c.path("State");
        JsonNode health = state.path("Health");
        JsonNode log = health.path("Log");
        String output = log.isArray() && log.size() > 0 ? log.get(log.size() - 1).path("Output").asText("") : "";
        List<ContainerInside.Plug> plugs = new ArrayList<>();
        c.path("NetworkSettings").path("Networks").fields().forEachRemaining(entry -> plugs.add(
                new ContainerInside.Plug(entry.getKey(), entry.getValue().path("IPAddress").asText(""))));
        return new ContainerInside(state.path("ExitCode").asInt(0), state.path("OOMKilled").asBoolean(false),
                state.path("Error").asText("").strip(), moment(state.path("StartedAt").asText("")),
                moment(state.path("FinishedAt").asText("")), c.path("RestartCount").asInt(0),
                health.path("FailingStreak").asInt(0), output.strip(), hostConfig.path("Memory").asLong(0),
                hostConfig.path("Privileged").asBoolean(false), hostConfig.path("NetworkMode").asText(""),
                config.path("User").asText(""), plugs,
                config.path("Labels").path("com.docker.compose.project.working_dir").asText(""));
    }

    /** Docker writes the year 1 for what never happened. */
    private static String moment(String written) {
        return written.startsWith("0001-") ? "" : written;
    }

    // Ports

    /**
     * Reads the "Ports" column: "0.0.0.0:8080-&gt;8080/tcp, :::8080-&gt;8080/tcp, 5432/tcp".
     */
    static List<PortMapping> parsePorts(String text) {
        Map<String, PortMapping> byPort = new LinkedHashMap<>();
        for (String token : text.split(",")) {
            String part = token.strip();
            if (part.isEmpty()) {
                continue;
            }
            PortMapping mapping = parsePort(part);
            if (mapping == null) {
                continue;
            }
            String key = mapping.containerPort() + "/" + mapping.protocol();
            PortMapping existing = byPort.get(key);
            // Prefer a published mapping, and among those an IPv4 host over "::".
            if (existing == null || !existing.isPublished() && mapping.isPublished()
                    || existing.isPublished() && mapping.isPublished() && existing.hostIp().contains(":")
                    && !mapping.hostIp().contains(":")) {
                byPort.put(key, mapping);
            }
        }
        return List.copyOf(byPort.values());
    }

    private static PortMapping parsePort(String token) {
        int arrow = token.indexOf("->");
        try {
            if (arrow < 0) {
                String[] inside = token.split("/");
                return PortMapping.exposedOnly(Integer.parseInt(inside[0].strip()),
                        inside.length > 1 ? inside[1].strip() : "tcp");
            }
            String host = token.substring(0, arrow).strip();
            String[] inside = token.substring(arrow + 2).strip().split("/");
            int colon = host.lastIndexOf(':');
            String ip = colon < 0 ? "" : host.substring(0, colon);
            int hostPort = Integer.parseInt(host.substring(colon + 1).strip());
            return PortMapping.published(ip, hostPort, Integer.parseInt(inside[0].strip()),
                    inside.length > 1 ? inside[1].strip() : "tcp");
        } catch (NumberFormatException | IndexOutOfBoundsException e) {
            return null;
        }
    }

    static List<PortMapping> parseInspectPorts(JsonNode ports) {
        List<PortMapping> result = new ArrayList<>();
        if (!ports.isObject()) {
            return result;
        }
        ports.fields().forEachRemaining(entry -> {
            String[] portProto = entry.getKey().split("/");
            int containerPort;
            try {
                containerPort = Integer.parseInt(portProto[0]);
            } catch (NumberFormatException e) {
                return;
            }
            String proto = portProto.length > 1 ? portProto[1] : "tcp";
            JsonNode bindings = entry.getValue();
            if (bindings.isArray() && bindings.size() > 0) {
                for (JsonNode binding : bindings) {
                    try {
                        result.add(PortMapping.published(binding.path("HostIp").asText(""),
                                Integer.parseInt(binding.path("HostPort").asText("0")), containerPort, proto));
                    } catch (NumberFormatException ignored) {
                        // A binding without a numeric host port is skipped.
                    }
                }
            } else {
                result.add(PortMapping.exposedOnly(containerPort, proto));
            }
        });
        return result;
    }

    private static List<EnvVar> parseEnv(JsonNode env) {
        List<EnvVar> result = new ArrayList<>();
        if (env.isArray()) {
            for (JsonNode line : env) {
                result.add(EnvVar.parse(line.asText()));
            }
        }
        return result;
    }

    static List<Mount> parseMounts(JsonNode mounts) {
        List<Mount> result = new ArrayList<>();
        if (mounts.isArray()) {
            for (JsonNode mount : mounts) {
                String source = mount.hasNonNull("Source") ? mount.get("Source").asText()
                        : mount.path("Name").asText("");
                result.add(new Mount(mount.path("Type").asText("volume"), source,
                        mount.path("Destination").asText(""), mount.path("RW").asBoolean(true)));
            }
        }
        return result;
    }

    private static String joinArray(JsonNode path, JsonNode args) {
        StringBuilder command = new StringBuilder(path.asText(""));
        if (args.isArray()) {
            for (JsonNode arg : args) {
                command.append(' ').append(arg.asText());
            }
        }
        return command.toString().strip();
    }

    private static String stripSlash(String name) {
        return name.startsWith("/") ? name.substring(1) : name;
    }

    static double parsePercent(String value) {
        try {
            return Double.parseDouble(value.replace("%", "").strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Reads a humanised size such as "25.5MiB", "1.945GiB" or "0B" into bytes.
     */
    static long parseSize(String value) {
        String text = value.strip();
        int i = 0;
        while (i < text.length() && (Character.isDigit(text.charAt(i)) || text.charAt(i) == '.')) {
            i++;
        }
        if (i == 0) {
            return 0;
        }
        try {
            double number = Double.parseDouble(text.substring(0, i));
            String unit = text.substring(i).strip().toLowerCase(Locale.ROOT);
            double factor = switch (unit) {
                case "b", "" -> 1;
                case "kb" -> 1_000d;
                case "kib" -> 1024d;
                case "mb" -> 1_000_000d;
                case "mib" -> 1024d * 1024;
                case "gb" -> 1_000_000_000d;
                case "gib" -> 1024d * 1024 * 1024;
                case "tb" -> 1_000_000_000_000d;
                case "tib" -> 1024d * 1024 * 1024 * 1024;
                default -> 1;
            };
            return Math.round(number * factor);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
