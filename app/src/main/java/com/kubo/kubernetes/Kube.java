package com.kubo.kubernetes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What kubectl said about a cluster, read from its JSON. Every parser keeps what it can read and leaves the rest
 * out: a cluster that answers half is shown half, never not at all.
 */
public final class Kube {

    private Kube() {
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    /** One machine of the cluster, with what it uses when metrics-server answers (-1 when it does not). */
    public record Node(String name, boolean ready, String roles, String version, String cpu, String memory,
                       int cpuPercent, int memoryPercent) {
    }

    /** How a pod is doing, in one word. */
    public enum Health {
        RUNNING("running"), STARTING("starting"), FAILING("failing"), DONE("done");

        private final String word;

        Health(String word) {
            this.word = word;
        }

        public String word() {
            return word;
        }
    }

    /**
     * A deployment, statefulset or daemonset.
     *
     * @param template the labels its pods carry, which a service selects them by
     */
    public record Workload(String kind, String namespace, String name, int desired, int ready, int updated,
                           List<String> images, Instant created, Map<String, String> template) {

        public String key() {
            return namespace + "/" + kind + "/" + name;
        }

        public boolean scalable() {
            return !kind.equals("daemonset");
        }

        public boolean healthy() {
            return ready >= desired;
        }
    }

    /**
     * One pod.
     *
     * @param reason why it is not running, as Kubernetes says it (CrashLoopBackOff, OOMKilled), empty when it is
     * @param owner  the workload it belongs to, "kind/name", empty for a pod nothing manages
     */
    public record Pod(String namespace, String name, String phase, int ready, int containers, int restarts,
                      String reason, String node, Instant created, String owner, String cpu, String memory) {

        public Health health() {
            String why = reason.toLowerCase(Locale.ROOT);
            if (phase.equals("Succeeded") || why.equals("completed")) {
                return Health.DONE;
            }
            if (phase.equals("Failed") || why.contains("backoff") || why.contains("err") || why.contains("oom")
                    || why.contains("error") || why.contains("invalid")) {
                return Health.FAILING;
            }
            if (phase.equals("Running") && ready == containers) {
                return Health.RUNNING;
            }
            return Health.STARTING;
        }
    }

    /** One service, and what it opens. */
    public record Service(String namespace, String name, String type, String clusterIp, String ports,
                          String external, Map<String, String> selector) {

        /** True when it sends traffic to the pods of this workload. */
        public boolean serves(Workload workload) {
            return namespace.equals(workload.namespace()) && !selector.isEmpty()
                    && selector.entrySet().stream().allMatch(entry ->
                    entry.getValue().equals(workload.template().get(entry.getKey())));
        }
    }

    /** The cluster as the screen shows it. */
    public record Cluster(String context, List<Node> nodes, List<Workload> workloads, List<Pod> pods,
                          List<Service> services, boolean metrics) {
    }

    /** The answer to {@link KubeCommands#read(String)}. */
    public static Cluster parse(String output) {
        Map<String, String[]> podTop = new HashMap<>();
        for (String line : section(output, "top-pods").split("\\R")) {
            String[] f = line.strip().split("\\s+");
            if (f.length >= 4) {
                podTop.put(f[0] + "/" + f[1], new String[]{f[2], f[3]});
            }
        }
        Map<String, int[]> nodeTop = new HashMap<>();
        Map<String, String[]> nodeUse = new HashMap<>();
        for (String line : section(output, "top-nodes").split("\\R")) {
            String[] f = line.strip().split("\\s+");
            if (f.length >= 5) {
                nodeTop.put(f[0], new int[]{percent(f[2]), percent(f[4])});
                nodeUse.put(f[0], new String[]{f[1], f[3]});
            }
        }
        String context = section(output, "context").strip();
        if (context.contains(" ") || context.length() > 120) {
            context = "";
        }
        return new Cluster(context, nodes(section(output, "nodes"), nodeTop, nodeUse),
                workloads(section(output, "workloads")), pods(section(output, "pods"), podTop),
                services(section(output, "services")), !nodeTop.isEmpty() || !podTop.isEmpty());
    }

    static List<Node> nodes(String json, Map<String, int[]> top, Map<String, String[]> use) {
        List<Node> nodes = new ArrayList<>();
        for (JsonNode item : items(json)) {
            String name = item.path("metadata").path("name").asText("");
            boolean ready = false;
            for (JsonNode condition : item.path("status").path("conditions")) {
                if (condition.path("type").asText().equals("Ready")) {
                    ready = condition.path("status").asText().equals("True");
                }
            }
            List<String> roles = new ArrayList<>();
            item.path("metadata").path("labels").fieldNames().forEachRemaining(label -> {
                if (label.startsWith("node-role.kubernetes.io/")) {
                    roles.add(label.substring("node-role.kubernetes.io/".length()));
                }
            });
            int[] percent = top.getOrDefault(name, new int[]{-1, -1});
            String[] used = use.get(name);
            JsonNode capacity = item.path("status").path("capacity");
            nodes.add(new Node(name, ready, roles.isEmpty() ? "worker" : String.join(", ", roles),
                    item.path("status").path("nodeInfo").path("kubeletVersion").asText(""),
                    used == null ? capacity.path("cpu").asText("") + " cores" : used[0] + " of "
                            + capacity.path("cpu").asText("?") + " cores",
                    used == null ? memory(capacity.path("memory").asText("")) : used[1] + " of "
                            + memory(capacity.path("memory").asText("")), percent[0], percent[1]));
        }
        return List.copyOf(nodes);
    }

    static List<Workload> workloads(String json) {
        List<Workload> workloads = new ArrayList<>();
        for (JsonNode item : items(json)) {
            String kind = item.path("kind").asText("").toLowerCase(Locale.ROOT);
            JsonNode spec = item.path("spec");
            JsonNode status = item.path("status");
            int desired;
            int ready;
            int updated;
            if (kind.equals("daemonset")) {
                desired = status.path("desiredNumberScheduled").asInt(0);
                ready = status.path("numberReady").asInt(0);
                updated = status.path("updatedNumberScheduled").asInt(0);
            } else if (kind.equals("deployment") || kind.equals("statefulset")) {
                desired = spec.path("replicas").asInt(1);
                ready = status.path("readyReplicas").asInt(0);
                updated = status.path("updatedReplicas").asInt(0);
            } else {
                continue;
            }
            List<String> images = new ArrayList<>();
            for (JsonNode container : spec.path("template").path("spec").path("containers")) {
                images.add(container.path("image").asText(""));
            }
            workloads.add(new Workload(kind, item.path("metadata").path("namespace").asText(""),
                    item.path("metadata").path("name").asText(""), desired, ready, updated, List.copyOf(images),
                    instant(item.path("metadata").path("creationTimestamp").asText("")),
                    strings(spec.path("template").path("metadata").path("labels"))));
        }
        return List.copyOf(workloads);
    }

    static List<Pod> pods(String json, Map<String, String[]> top) {
        List<Pod> pods = new ArrayList<>();
        for (JsonNode item : items(json)) {
            JsonNode meta = item.path("metadata");
            JsonNode status = item.path("status");
            String namespace = meta.path("namespace").asText("");
            String name = meta.path("name").asText("");
            int ready = 0;
            int containers = 0;
            int restarts = 0;
            String reason = "";
            for (JsonNode container : status.path("containerStatuses")) {
                containers++;
                if (container.path("ready").asBoolean()) {
                    ready++;
                }
                restarts += container.path("restartCount").asInt(0);
                JsonNode state = container.path("state");
                String why = state.path("waiting").path("reason").asText(
                        state.path("terminated").path("reason").asText(""));
                if (reason.isEmpty() && !why.isEmpty()) {
                    reason = why;
                }
            }
            if (containers == 0) {
                containers = item.path("spec").path("containers").size();
            }
            if (reason.isEmpty()) {
                reason = status.path("reason").asText("");
            }
            String owner = "";
            JsonNode reference = meta.path("ownerReferences").path(0);
            if (!reference.isMissingNode()) {
                String kind = reference.path("kind").asText("").toLowerCase(Locale.ROOT);
                String ownerName = reference.path("name").asText("");
                String hash = meta.path("labels").path("pod-template-hash").asText("");
                if (kind.equals("replicaset") && !hash.isEmpty() && ownerName.endsWith("-" + hash)) {
                    owner = "deployment/" + ownerName.substring(0, ownerName.length() - hash.length() - 1);
                } else {
                    owner = kind + "/" + ownerName;
                }
            }
            String[] used = top.getOrDefault(namespace + "/" + name, new String[]{"", ""});
            pods.add(new Pod(namespace, name, status.path("phase").asText(""), ready, containers, restarts, reason,
                    item.path("spec").path("nodeName").asText(""), instant(meta.path("creationTimestamp").asText("")),
                    owner, used[0], used[1]));
        }
        return List.copyOf(pods);
    }

    static List<Service> services(String json) {
        List<Service> services = new ArrayList<>();
        for (JsonNode item : items(json)) {
            JsonNode spec = item.path("spec");
            List<String> ports = new ArrayList<>();
            for (JsonNode port : spec.path("ports")) {
                String text = port.path("port").asText("") + (port.has("nodePort") ? ":" + port.path("nodePort")
                        .asText() : "") + "/" + port.path("protocol").asText("TCP").toLowerCase(Locale.ROOT);
                ports.add(text);
            }
            List<String> external = new ArrayList<>();
            for (JsonNode ingress : item.path("status").path("loadBalancer").path("ingress")) {
                external.add(ingress.path("ip").asText(ingress.path("hostname").asText("")));
            }
            services.add(new Service(item.path("metadata").path("namespace").asText(""),
                    item.path("metadata").path("name").asText(""), spec.path("type").asText("ClusterIP"),
                    spec.path("clusterIP").asText(""), String.join(", ", ports), String.join(", ", external),
                    strings(spec.path("selector"))));
        }
        return List.copyOf(services);
    }

    /** The first thing kubectl said went wrong, or empty. */
    public static String problem(String output) {
        if (output == null) {
            return "";
        }
        for (String line : output.split("\\R")) {
            String text = line.strip();
            if (text.startsWith("error:") || text.startsWith("Error from server") || text.startsWith("E")
                    && text.contains("memcache.go") || text.contains("connection to the server")
                    || text.contains("permission denied") || text.startsWith("Unable to connect")) {
                return text.replaceFirst("^E\\d{4} [0-9:.]+\\s+\\d+ memcache.go:\\d+\\] ", "");
            }
        }
        return "";
    }

    private static List<JsonNode> items(String json) {
        List<JsonNode> items = new ArrayList<>();
        String text = json == null ? "" : json.strip();
        int start = text.indexOf('{');
        if (start < 0) {
            return items;
        }
        try {
            JsonNode root = JSON.readTree(text.substring(start));
            for (JsonNode item : root.path("items")) {
                if (item.isObject()) {
                    items.add(item);
                }
            }
        } catch (java.io.IOException unreadable) {
            return items;
        }
        return items;
    }

    private static Map<String, String> strings(JsonNode node) {
        Map<String, String> values = new LinkedHashMap<>();
        node.fields().forEachRemaining(entry -> values.put(entry.getKey(), entry.getValue().asText("")));
        return Map.copyOf(values);
    }

    private static Instant instant(String text) {
        try {
            return text.isBlank() ? null : Instant.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static int percent(String text) {
        try {
            return Integer.parseInt(text.replace("%", "").strip());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** "16374972Ki" becomes "15.6 GiB". */
    static String memory(String quantity) {
        try {
            long value;
            if (quantity.endsWith("Ki")) {
                value = Long.parseLong(quantity.substring(0, quantity.length() - 2)) * 1024;
            } else if (quantity.endsWith("Mi")) {
                value = Long.parseLong(quantity.substring(0, quantity.length() - 2)) * 1024 * 1024;
            } else if (quantity.endsWith("Gi")) {
                value = Long.parseLong(quantity.substring(0, quantity.length() - 2)) * 1024 * 1024 * 1024;
            } else {
                value = Long.parseLong(quantity);
            }
            return String.format(Locale.ROOT, "%.1f GiB", value / (1024.0 * 1024 * 1024));
        } catch (NumberFormatException e) {
            return quantity;
        }
    }

    private static String section(String output, String name) {
        return com.kubo.network.LinkCommands.section(output, name);
    }
}
