package com.kubo.kubernetes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.GZIPInputStream;

/**
 * What kubectl said about a cluster, read from its JSON. Every parser keeps what it can read and leaves the rest
 * out: a cluster that answers half is shown half, never not at all, and what it refused to say is named.
 */
public final class Kube {

    private Kube() {
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    /** A pod that is not ready is starting for this long, and only not ready after. */
    private static final Duration STARTING = Duration.ofMinutes(2);

    /**
     * What something asks the cluster to keep for it, and the most it may take: thousandths of a processor and
     * bytes, -1 for what it does not say.
     */
    public record Share(long cpu, long memory, long cpuLimit, long memoryLimit) {

        public static final Share NONE = new Share(-1, -1, -1, -1);

        Share plus(Share other) {
            return new Share(sum(cpu, other.cpu), sum(memory, other.memory), sum(cpuLimit, other.cpuLimit),
                    sum(memoryLimit, other.memoryLimit));
        }

        private static long sum(long a, long b) {
            return a < 0 ? b : b < 0 ? a : a + b;
        }
    }

    /**
     * One machine of the cluster.
     *
     * @param closed     no new pod is placed on it, someone asked so
     * @param cpu        what pods may use of it, in thousandths of a processor
     * @param memory     what pods may use of it, in bytes
     * @param most       how many pods it takes
     * @param cpuUsed    what is used, -1 when the cluster does not measure
     * @param pressures  what it lacks, as Kubernetes says it: MemoryPressure, DiskPressure, PIDPressure
     */
    public record Node(String name, boolean ready, boolean closed, String roles, String version, String address,
                       long cpu, long memory, int most, long cpuUsed, long memoryUsed, List<String> pressures,
                       Instant created) {

        public double cpuShare() {
            return cpuUsed < 0 || cpu <= 0 ? -1 : cpuUsed / (double) cpu;
        }

        public double memoryShare() {
            return memoryUsed < 0 || memory <= 0 ? -1 : memoryUsed / (double) memory;
        }

        public boolean troubled() {
            return !ready || !pressures.isEmpty();
        }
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

    /** Why a pod is not running, once what Kubernetes says of it is put together. */
    public enum Cause {
        NONE, STARTING,
        /** Placed nowhere: every machine is full, closed to it, or lacks its volume. */
        NO_MEMORY, NO_CPU, NO_NODE, NO_VOLUME,
        NO_IMAGE,
        /** A secret or a setting it needs is not there. */
        CONFIG,
        OUT_OF_MEMORY, EXITS,
        /** It runs and its own check says no. */
        NOT_READY,
        EVICTED, NODE_LOST, OTHER
    }

    /** One container of a pod: the image it runs and what it asks. */
    public record Box(String name, String image, Share share) {
    }

    /** How a container ended the last time it did. */
    public record Exit(String container, String reason, int code, Instant at) {

        public boolean outOfMemory() {
            return reason.equals("OOMKilled");
        }
    }

    /**
     * What runs on a timer or once.
     *
     * @param schedule the cron line, empty for a job started once
     * @param paused   the timer is stopped
     * @param last     when it last started, null when it never did or that is not said
     */
    public record Run(String schedule, boolean paused, Instant last, int active, int failed) {
    }

    /**
     * What keeps pods alive: a deployment, statefulset, daemonset, cronjob or job. A pod nothing manages, or that
     * something Kubo does not know manages, gets one of its own.
     *
     * @param template the labels its pods carry, which a service selects them by
     * @param boxes    the containers of one copy
     * @param rolls    a restart replaces its pods one at a time while the others answer
     * @param revision its version, counted from 1; 0 when it keeps none
     * @param run      for a cronjob or a job, null for the rest
     */
    public record Workload(String kind, String namespace, String name, int desired, int ready, int updated,
                           List<Box> boxes, Instant created, Map<String, String> template, boolean rolls,
                           int revision, Run run) {

        public String key() {
            return namespace + "/" + kind + "/" + name;
        }

        public List<String> images() {
            return boxes.stream().map(Box::image).toList();
        }

        /** What one copy asks. */
        public Share share() {
            return boxes.stream().map(Box::share).reduce(Share.NONE, Share::plus);
        }

        public boolean scalable() {
            return kind.equals("deployment") || kind.equals("statefulset");
        }

        /** Whether Kubo can restart it: it keeps its pods running. */
        public boolean lasting() {
            return scalable() || kind.equals("daemonset");
        }

        public boolean timer() {
            return kind.equals("cronjob");
        }

        public boolean healthy() {
            return run != null ? run.failed() == 0 || run.active() > 0 : ready >= desired;
        }
    }

    /**
     * One pod.
     *
     * @param reason  why it is not running, as Kubernetes says it (CrashLoopBackOff, OOMKilled), empty when it is
     * @param message the sentence that comes with the reason
     * @param owner   what manages it, "kind/name", empty for a pod nothing manages
     * @param cpu     what it uses, in thousandths of a processor, -1 when not measured
     * @param last    how it ended before the current start, null when it never did
     * @param leaving it is being stopped
     */
    public record Pod(String namespace, String name, String phase, int ready, int containers, int restarts,
                      String reason, String message, String node, Instant created, String owner, long cpu,
                      long memory, Exit last, Share share, boolean leaving) {

        public Health health() {
            return switch (cause()) {
                case NONE -> phase.equals("Succeeded") || reason.equals("Completed") ? Health.DONE : Health.RUNNING;
                case STARTING, NOT_READY -> Health.STARTING;
                default -> Health.FAILING;
            };
        }

        public Cause cause() {
            if (phase.equals("Succeeded") || reason.equals("Completed")) {
                return Cause.NONE;
            }
            if (reason.equals("Evicted")) {
                return Cause.EVICTED;
            }
            if (reason.equals("NodeLost") || phase.equals("Unknown")) {
                return Cause.NODE_LOST;
            }
            if (node.isEmpty() && phase.equals("Pending") && !message.isEmpty()) {
                String why = message.toLowerCase(Locale.ROOT);
                return why.contains("insufficient memory") ? Cause.NO_MEMORY : why.contains("insufficient cpu")
                        ? Cause.NO_CPU : why.contains("volume") ? Cause.NO_VOLUME : Cause.NO_NODE;
            }
            if (reason.contains("Image")) {
                return Cause.NO_IMAGE;
            }
            if (reason.startsWith("CreateContainer")) {
                return Cause.CONFIG;
            }
            boolean down = reason.equals("CrashLoopBackOff") || reason.equals("Error") || reason.equals("OOMKilled")
                    || reason.equals("RunContainerError") || reason.equals("StartError")
                    || reason.equals("ContainerCannotRun") || phase.equals("Failed");
            if (down) {
                return reason.equals("OOMKilled") || last != null && last.outOfMemory() ? Cause.OUT_OF_MEMORY
                        : Cause.EXITS;
            }
            if (phase.equals("Running") && ready >= containers) {
                return Cause.NONE;
            }
            if (phase.equals("Running") && reason.isEmpty() && created != null
                    && created.isBefore(Instant.now().minus(STARTING))) {
                return Cause.NOT_READY;
            }
            return reason.isEmpty() || reason.equals("ContainerCreating") || reason.equals("PodInitializing")
                    || phase.equals("Pending") ? Cause.STARTING : Cause.OTHER;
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

        /** Reached from outside the cluster by itself, without an ingress. */
        public boolean open() {
            return type.equals("LoadBalancer") || type.equals("NodePort");
        }
    }

    /** One address the cluster answers to, and the service behind it. */
    public record Ingress(String namespace, String name, String host, String path, String service, boolean tls) {

        /** As it is typed: the host, and the path when there is one. */
        public String address() {
            return (host.isEmpty() ? "*" : host) + (path.isEmpty() || path.equals("/") ? "" : path);
        }
    }

    /** Something Kubernetes warned about, and how many times. */
    public record Event(String namespace, String kind, String name, String reason, String message, int count,
                        Instant last) {
    }

    /** One thing that keeps pods, and its pods. */
    public record Strand(Workload workload, List<Pod> pods) {

        public Health health() {
            Health worst = pods.isEmpty() && !workload.healthy() ? Health.STARTING : Health.RUNNING;
            for (Pod pod : pods) {
                Health one = pod.health();
                if (one == Health.FAILING) {
                    return Health.FAILING;
                }
                if (one == Health.STARTING) {
                    worst = Health.STARTING;
                }
            }
            return workload.run() != null && workload.run().failed() > 0 && workload.run().active() == 0
                    ? Health.FAILING : worst == Health.RUNNING && !workload.healthy() ? Health.STARTING : worst;
        }

        /** Told to run no copy at all: stopped on purpose. */
        public boolean stopped() {
            return workload.lasting() && workload.desired() == 0 && pods.isEmpty() || workload.run() != null
                    && workload.run().paused();
        }
    }

    /**
     * The cluster as the screen shows it.
     *
     * @param refused what this account may not read: nodes, services and so on
     */
    public record Cluster(String context, List<Node> nodes, List<Workload> workloads, List<Pod> pods,
                          List<Service> services, List<Ingress> ingresses, List<Event> events, boolean metrics,
                          Set<String> refused) {

        /**
         * Everything that keeps pods with the pods it keeps, by namespace: the ones in trouble first, the
         * cluster's own last.
         */
        public List<Strand> strands() {
            Map<String, Workload> known = new LinkedHashMap<>();
            workloads.forEach(one -> known.put(one.key(), one));
            Map<String, List<Pod>> kept = new LinkedHashMap<>();
            known.keySet().forEach(key -> kept.put(key, new ArrayList<>()));
            for (Pod pod : pods) {
                String owner = pod.owner().isEmpty() || pod.owner().startsWith("node/") ? "pod/" + pod.name()
                        : pod.owner();
                String key = pod.namespace() + "/" + owner;
                if (!known.containsKey(key)) {
                    int cut = owner.indexOf('/');
                    int all = (int) pods.stream().filter(one -> one.namespace().equals(pod.namespace())
                            && one.owner().equals(pod.owner())).count();
                    int up = (int) pods.stream().filter(one -> one.namespace().equals(pod.namespace())
                            && one.owner().equals(pod.owner()) && one.health() == Health.RUNNING).count();
                    boolean alone = owner.startsWith("pod/");
                    boolean done = pod.health() == Health.DONE;
                    known.put(key, new Workload(owner.substring(0, cut), pod.namespace(), owner.substring(cut + 1),
                            done ? 0 : alone ? 1 : all, done ? 0 : alone ? pod.health() == Health.RUNNING ? 1 : 0 : up,
                            0, List.of(), pod.created(), Map.of(), false, 0, null));
                    kept.put(key, new ArrayList<>());
                }
                kept.get(key).add(pod);
            }
            List<Strand> strands = new ArrayList<>();
            known.forEach((key, workload) -> strands.add(new Strand(workload, List.copyOf(kept.get(key)))));
            Map<String, Integer> worst = new HashMap<>();
            strands.forEach(one -> worst.merge(one.workload().namespace(), rank(one.health()), Math::min));
            strands.sort(Comparator.comparing((Strand one) -> system(one.workload().namespace()))
                    .thenComparing(one -> worst.get(one.workload().namespace()))
                    .thenComparing(one -> one.workload().namespace())
                    .thenComparing(one -> one.workload().run() != null)
                    .thenComparing(one -> rank(one.health()))
                    .thenComparing(one -> one.workload().name()));
            return List.copyOf(strands);
        }

        private static int rank(Health health) {
            return health == Health.FAILING ? 0 : health == Health.STARTING ? 1 : 2;
        }

        public List<Pod> on(Node node) {
            return pods.stream().filter(one -> one.node().equals(node.name())).toList();
        }

        /** What the pods of a machine ask it to keep for them: what fills it up as far as placing goes. */
        public Share asked(Node node) {
            Share asked = new Share(0, 0, 0, 0);
            for (Pod pod : on(node)) {
                if (pod.health() != Health.DONE) {
                    asked = asked.plus(pod.share());
                }
            }
            return asked;
        }

        public List<Service> serving(Workload workload) {
            return services.stream().filter(one -> one.serves(workload)).toList();
        }

        /** The addresses that end at this workload, through one of its services. */
        public List<Ingress> addresses(Workload workload) {
            List<Service> serving = serving(workload);
            return ingresses.stream().filter(one -> serving.stream().anyMatch(service ->
                    service.namespace().equals(one.namespace()) && service.name().equals(one.service()))).toList();
        }

        /** Memory still to be asked for on a machine, by the one that has most left; -1 when that cannot be told. */
        public long mostFree() {
            return nodes.stream().filter(one -> one.ready() && !one.closed())
                    .mapToLong(one -> Math.max(0, one.memory() - Math.max(0, asked(one).memory()))).max().orElse(-1);
        }

        /** What was warned about this workload or its pods, the latest first. */
        public List<Event> events(Strand strand) {
            Workload workload = strand.workload();
            return events.stream().filter(one -> one.namespace().equals(workload.namespace())
                    && (one.name().equals(workload.name()) && one.kind().equalsIgnoreCase(workload.kind())
                    || strand.pods().stream().anyMatch(pod -> pod.name().equals(one.name())))).toList();
        }

        public List<Event> events(Pod pod) {
            return events.stream().filter(one -> one.namespace().equals(pod.namespace())
                    && one.name().equals(pod.name())).toList();
        }

        public List<Event> events(Node node) {
            return events.stream().filter(one -> one.kind().equals("Node") && one.name().equals(node.name()))
                    .toList();
        }
    }

    /** One version a deployment ran, what it ran and since when. */
    public record Version(int revision, List<String> images, Instant created, boolean current) {
    }

    /** The namespaces Kubernetes keeps for itself. */
    public static boolean system(String namespace) {
        return namespace.startsWith("kube-");
    }

    /** The answer to {@link KubeCommands#read()}. */
    public static Cluster parse(String output) {
        Set<String> refused = new TreeSet<>();
        Map<String, String> read = new HashMap<>();
        for (String name : List.of("nodes", "workloads", "jobs", "pods", "services", "ingresses", "events")) {
            String text = unpack(section(output, name));
            read.put(name, text);
            if (text.contains("(Forbidden)")) {
                refused.add(name);
            }
        }
        Map<String, long[]> podTop = new HashMap<>();
        for (String line : section(output, "top-pods").split("\\R")) {
            String[] f = line.strip().split("\\s+");
            if (f.length >= 4) {
                podTop.put(f[0] + "/" + f[1], new long[]{cpu(f[2]), bytes(f[3])});
            }
        }
        Map<String, long[]> nodeTop = new HashMap<>();
        for (String line : section(output, "top-nodes").split("\\R")) {
            String[] f = line.strip().split("\\s+");
            if (f.length >= 5) {
                nodeTop.put(f[0], new long[]{cpu(f[1]), bytes(f[3])});
            }
        }
        String context = section(output, "context").strip();
        if (context.contains(" ") || context.length() > 120) {
            context = "";
        }
        Map<String, String> timers = new HashMap<>();
        List<Workload> workloads = new ArrayList<>(workloads(read.get("workloads")));
        workloads.addAll(jobs(read.get("jobs"), timers));
        return new Cluster(context, nodes(read.get("nodes"), nodeTop), List.copyOf(workloads),
                pods(read.get("pods"), podTop, timers), services(read.get("services")),
                ingresses(read.get("ingresses")), events(read.get("events")),
                !nodeTop.isEmpty() || !podTop.isEmpty(), Set.copyOf(refused));
    }

    static List<Node> nodes(String json, Map<String, long[]> top) {
        List<Node> nodes = new ArrayList<>();
        for (JsonNode item : items(json)) {
            JsonNode status = item.path("status");
            String name = item.path("metadata").path("name").asText("");
            boolean ready = false;
            List<String> pressures = new ArrayList<>();
            for (JsonNode condition : status.path("conditions")) {
                String type = condition.path("type").asText();
                boolean on = condition.path("status").asText().equals("True");
                if (type.equals("Ready")) {
                    ready = on;
                } else if (on) {
                    pressures.add(type);
                }
            }
            List<String> roles = new ArrayList<>();
            item.path("metadata").path("labels").fieldNames().forEachRemaining(label -> {
                if (label.startsWith("node-role.kubernetes.io/")) {
                    roles.add(label.substring("node-role.kubernetes.io/".length()));
                }
            });
            String address = "";
            for (JsonNode one : status.path("addresses")) {
                if (one.path("type").asText().equals("InternalIP") && address.isEmpty()) {
                    address = one.path("address").asText("");
                }
            }
            JsonNode room = status.has("allocatable") ? status.path("allocatable") : status.path("capacity");
            long[] used = top.getOrDefault(name, new long[]{-1, -1});
            nodes.add(new Node(name, ready, item.path("spec").path("unschedulable").asBoolean(false),
                    String.join(", ", roles), status.path("nodeInfo").path("kubeletVersion").asText(""), address,
                    cpu(room.path("cpu").asText("")), bytes(room.path("memory").asText("")),
                    room.path("pods").asInt(0), used[0], used[1], List.copyOf(pressures),
                    instant(item.path("metadata").path("creationTimestamp").asText(""))));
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
            boolean rolls;
            if (kind.equals("daemonset")) {
                desired = status.path("desiredNumberScheduled").asInt(0);
                ready = status.path("numberReady").asInt(0);
                updated = status.path("updatedNumberScheduled").asInt(0);
                rolls = false;
            } else if (kind.equals("deployment") || kind.equals("statefulset")) {
                desired = spec.path("replicas").asInt(1);
                ready = status.path("readyReplicas").asInt(0);
                updated = status.path("updatedReplicas").asInt(0);
                rolls = kind.equals("deployment")
                        && !spec.path("strategy").path("type").asText("").equals("Recreate");
            } else {
                continue;
            }
            JsonNode meta = item.path("metadata");
            workloads.add(new Workload(kind, meta.path("namespace").asText(""), meta.path("name").asText(""),
                    desired, ready, updated, boxes(spec.path("template")),
                    instant(meta.path("creationTimestamp").asText("")),
                    strings(spec.path("template").path("metadata").path("labels")), rolls,
                    meta.path("annotations").path("deployment.kubernetes.io/revision").asInt(0), null));
        }
        return List.copyOf(workloads);
    }

    /**
     * What runs on a timer or once. A job a timer started is the timer's: it is not listed, and its pods are given
     * to the timer.
     *
     * @param timers filled with the timer of each job, both as "namespace/name"
     */
    static List<Workload> jobs(String json, Map<String, String> timers) {
        List<Workload> found = new ArrayList<>();
        List<JsonNode> items = items(json);
        Map<String, Integer> failed = new HashMap<>();
        Map<String, Instant> latest = new HashMap<>();
        for (JsonNode item : items) {
            if (!item.path("kind").asText().equals("Job")) {
                continue;
            }
            JsonNode meta = item.path("metadata");
            JsonNode owner = meta.path("ownerReferences").path(0);
            if (owner.path("kind").asText("").equals("CronJob")) {
                String key = meta.path("namespace").asText("") + "/" + owner.path("name").asText("");
                timers.put(meta.path("namespace").asText("") + "/" + meta.path("name").asText(""), key);
                Instant started = instant(meta.path("creationTimestamp").asText(""));
                // Only its latest run says whether the timer works.
                if (started != null && (latest.get(key) == null || started.isAfter(latest.get(key)))) {
                    latest.put(key, started);
                    failed.put(key, gaveUp(item) ? 1 : 0);
                }
            }
        }
        for (JsonNode item : items) {
            JsonNode meta = item.path("metadata");
            JsonNode spec = item.path("spec");
            JsonNode status = item.path("status");
            String namespace = meta.path("namespace").asText("");
            String name = meta.path("name").asText("");
            Instant created = instant(meta.path("creationTimestamp").asText(""));
            if (item.path("kind").asText().equals("CronJob")) {
                JsonNode template = spec.path("jobTemplate").path("spec").path("template");
                found.add(new Workload("cronjob", namespace, name, 0, 0, 0, boxes(template), created, Map.of(),
                        false, 0, new Run(spec.path("schedule").asText(""),
                        spec.path("suspend").asBoolean(false),
                        instant(status.path("lastScheduleTime").asText("")), status.path("active").size(),
                        failed.getOrDefault(namespace + "/" + name, 0))));
            } else if (item.path("kind").asText().equals("Job") && !timers.containsKey(namespace + "/" + name)) {
                JsonNode template = spec.path("template");
                found.add(new Workload("job", namespace, name, spec.path("completions").asInt(1),
                        status.path("succeeded").asInt(0), 0, boxes(template), created, Map.of(),
                        false, 0, new Run("", spec.path("suspend").asBoolean(false),
                        instant(status.path("startTime").asText("")), status.path("active").asInt(0),
                        gaveUp(item) ? 1 : 0)));
            }
        }
        return List.copyOf(found);
    }

    /** True when Kubernetes stopped trying this job. */
    private static boolean gaveUp(JsonNode job) {
        for (JsonNode condition : job.path("status").path("conditions")) {
            if (condition.path("type").asText().equals("Failed") && condition.path("status").asText().equals("True")) {
                return true;
            }
        }
        return false;
    }

    static List<Pod> pods(String json, Map<String, long[]> top, Map<String, String> timers) {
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
            String message = "";
            Exit last = null;
            for (JsonNode container : status.path("containerStatuses")) {
                containers++;
                boolean fine = container.path("ready").asBoolean();
                if (fine) {
                    ready++;
                }
                restarts += container.path("restartCount").asInt(0);
                Exit ended = exit(container, container.path("lastState").path("terminated"));
                if (ended == null) {
                    ended = exit(container, container.path("state").path("terminated"));
                }
                if (ended != null && (last == null || last.at() == null || ended.at() != null
                        && ended.at().isAfter(last.at()))) {
                    last = ended;
                }
                JsonNode why = container.path("state").path("waiting");
                if (why.isMissingNode()) {
                    why = container.path("state").path("terminated");
                }
                // One container done while another crashes: the one that crashes is why.
                if (!why.path("reason").asText("").isEmpty() && (reason.isEmpty() || reason.equals("Completed"))) {
                    reason = why.path("reason").asText("");
                    message = why.path("message").asText("");
                }
            }
            for (JsonNode container : status.path("initContainerStatuses")) {
                JsonNode why = container.path("state").path("waiting");
                String said = why.path("reason").asText("");
                // While an init container fails, the others only say they wait.
                if (!said.isEmpty() && !said.equals("PodInitializing") && (reason.isEmpty()
                        || reason.equals("PodInitializing") || reason.equals("ContainerCreating"))) {
                    reason = said;
                    message = why.path("message").asText("");
                    restarts += container.path("restartCount").asInt(0);
                    Exit ended = exit(container, container.path("lastState").path("terminated"));
                    last = ended == null ? last : ended;
                }
            }
            if (containers == 0) {
                containers = item.path("spec").path("containers").size();
            }
            // A pod that runs again with one container done is not done.
            if (reason.equals("Completed") && !status.path("phase").asText("").equals("Succeeded") && ready > 0) {
                reason = "";
                message = "";
            }
            if (reason.isEmpty()) {
                reason = status.path("reason").asText("");
                message = status.path("message").asText("");
            }
            if (message.isEmpty() && reason.isEmpty()) {
                for (JsonNode condition : status.path("conditions")) {
                    if (condition.path("type").asText().equals("PodScheduled")
                            && condition.path("status").asText().equals("False")) {
                        message = condition.path("message").asText("");
                    }
                }
            }
            String owner = "";
            JsonNode reference = meta.path("ownerReferences").path(0);
            if (!reference.isMissingNode()) {
                String kind = reference.path("kind").asText("").toLowerCase(Locale.ROOT);
                String ownerName = reference.path("name").asText("");
                String hash = meta.path("labels").path("pod-template-hash").asText("");
                String timer = timers.get(namespace + "/" + ownerName);
                if (kind.equals("replicaset") && !hash.isEmpty() && ownerName.endsWith("-" + hash)) {
                    owner = "deployment/" + ownerName.substring(0, ownerName.length() - hash.length() - 1);
                } else if (kind.equals("job") && timer != null) {
                    owner = "cronjob/" + timer.substring(timer.indexOf('/') + 1);
                } else {
                    owner = kind + "/" + ownerName;
                }
            }
            long[] used = top.getOrDefault(namespace + "/" + name, new long[]{-1, -1});
            pods.add(new Pod(namespace, name, status.path("phase").asText(""), ready, containers, restarts, reason,
                    message, item.path("spec").path("nodeName").asText(""),
                    instant(meta.path("creationTimestamp").asText("")), owner, used[0], used[1], last,
                    share(item.path("spec")), meta.has("deletionTimestamp")));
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

    static List<Ingress> ingresses(String json) {
        List<Ingress> found = new ArrayList<>();
        for (JsonNode item : items(json)) {
            String namespace = item.path("metadata").path("namespace").asText("");
            String name = item.path("metadata").path("name").asText("");
            JsonNode spec = item.path("spec");
            Set<String> sealed = new TreeSet<>();
            for (JsonNode tls : spec.path("tls")) {
                for (JsonNode host : tls.path("hosts")) {
                    sealed.add(host.asText(""));
                }
            }
            String fallback = spec.path("defaultBackend").path("service").path("name").asText("");
            if (!fallback.isEmpty()) {
                found.add(new Ingress(namespace, name, "", "", fallback, spec.path("tls").size() > 0));
            }
            for (JsonNode rule : spec.path("rules")) {
                String host = rule.path("host").asText("");
                for (JsonNode path : rule.path("http").path("paths")) {
                    found.add(new Ingress(namespace, name, host, path.path("path").asText(""),
                            path.path("backend").path("service").path("name").asText(""), sealed.contains(host)));
                }
            }
        }
        return List.copyOf(found);
    }

    static List<Event> events(String json) {
        List<Event> events = new ArrayList<>();
        for (JsonNode item : items(json)) {
            JsonNode about = item.path("involvedObject");
            Instant last = instant(item.path("lastTimestamp").asText(""));
            if (last == null) {
                last = instant(item.path("series").path("lastObservedTime").asText(""));
            }
            if (last == null) {
                last = instant(item.path("eventTime").asText(""));
            }
            if (last == null) {
                last = instant(item.path("metadata").path("creationTimestamp").asText(""));
            }
            events.add(new Event(about.path("namespace").asText(item.path("metadata").path("namespace").asText("")),
                    about.path("kind").asText(""), about.path("name").asText(""), item.path("reason").asText(""),
                    item.path("message").asText("").strip(), Math.max(1, Math.max(item.path("count").asInt(0),
                    item.path("series").path("count").asInt(0))), last));
        }
        events.sort(Comparator.comparing(Event::last, Comparator.nullsFirst(Comparator.naturalOrder())).reversed());
        return List.copyOf(events);
    }

    /** The versions of one deployment that can still be gone back to, the latest first. */
    public static List<Version> versions(String output, String deployment) {
        List<Version> versions = new ArrayList<>();
        int newest = 0;
        for (JsonNode item : items(unpack(output == null ? "" : output.strip()))) {
            JsonNode owner = item.path("metadata").path("ownerReferences").path(0);
            if (!owner.path("kind").asText("").equals("Deployment")
                    || !owner.path("name").asText("").equals(deployment)) {
                continue;
            }
            int revision = item.path("metadata").path("annotations").path("deployment.kubernetes.io/revision")
                    .asInt(0);
            newest = Math.max(newest, revision);
            versions.add(new Version(revision, boxes(item.path("spec").path("template")).stream().map(Box::image).toList(),
                    instant(item.path("metadata").path("creationTimestamp").asText("")), false));
        }
        int now = newest;
        return versions.stream().sorted(Comparator.comparingInt(Version::revision).reversed())
                .map(one -> new Version(one.revision(), one.images(), one.created(), one.revision() == now)).toList();
    }

    /** The first thing kubectl said went wrong, or empty. */
    public static String problem(String output) {
        if (output == null) {
            return "";
        }
        for (String raw : output.split("\\R")) {
            String line = raw.strip();
            String text = line.startsWith(PACKED) ? unpack(line).lines().findFirst().orElse("").strip() : line;
            if (text.startsWith("error:") || text.startsWith("Error from server") || text.startsWith("E")
                    && text.contains("memcache.go") || text.contains("connection to the server")
                    || text.contains("permission denied") || text.startsWith("Unable to connect")) {
                return text.replaceFirst("^E\\d{4} [0-9:.]+\\s+\\d+ memcache.go:\\d+\\] ", "");
            }
        }
        return "";
    }

    /** How a compressed answer starts once written in base64. */
    private static final String PACKED = "H4sI";

    /** What {@link KubeCommands} sent compressed, as it was; anything else is given back untouched. */
    static String unpack(String text) {
        String stripped = text == null ? "" : text.strip();
        if (!stripped.startsWith(PACKED)) {
            return stripped;
        }
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(
                Base64.getMimeDecoder().decode(stripped)))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException | IllegalArgumentException unreadable) {
            return "";
        }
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
        } catch (IOException unreadable) {
            return items;
        }
        return items;
    }

    private static List<Box> boxes(JsonNode template) {
        return boxesOf(template.path("spec"));
    }

    private static List<Box> boxesOf(JsonNode spec) {
        List<Box> boxes = new ArrayList<>();
        for (JsonNode container : spec.path("containers")) {
            JsonNode asks = container.path("resources").path("requests");
            JsonNode most = container.path("resources").path("limits");
            boxes.add(new Box(container.path("name").asText(""), container.path("image").asText(""),
                    new Share(cpu(asks.path("cpu").asText("")), bytes(asks.path("memory").asText("")),
                            cpu(most.path("cpu").asText("")), bytes(most.path("memory").asText("")))));
        }
        return List.copyOf(boxes);
    }

    private static Share share(JsonNode spec) {
        return boxesOf(spec).stream().map(Box::share).reduce(Share.NONE, Share::plus);
    }

    private static Exit exit(JsonNode container, JsonNode ended) {
        if (ended.isMissingNode() || ended.path("reason").asText("").equals("Completed")
                && ended.path("exitCode").asInt(0) == 0) {
            return null;
        }
        return new Exit(container.path("name").asText(""), ended.path("reason").asText(""), ended.path("exitCode").asInt(-1),
                instant(ended.path("finishedAt").asText("")));
    }

    private static Map<String, String> strings(JsonNode node) {
        Map<String, String> values = new LinkedHashMap<>();
        node.fields().forEachRemaining(entry -> values.put(entry.getKey(), entry.getValue().asText("")));
        return Map.copyOf(values);
    }

    private static Instant instant(String text) {
        try {
            return text.isBlank() || text.equals("null") ? null : Instant.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** "250m", "2" or "0.5" in thousandths of a processor, -1 when it says nothing. */
    static long cpu(String quantity) {
        try {
            String text = quantity.strip();
            if (text.isEmpty()) {
                return -1;
            }
            char unit = text.charAt(text.length() - 1);
            double value = Double.parseDouble(Character.isDigit(unit) ? text : text.substring(0, text.length() - 1));
            return Math.round(switch (unit) {
                case 'm' -> value;
                case 'u' -> value / 1_000;
                case 'n' -> value / 1_000_000;
                default -> value * 1_000;
            });
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** "16374972Ki", "512Mi" or "1G" in bytes, -1 when it says nothing. */
    static long bytes(String quantity) {
        String text = quantity.strip();
        int end = text.length();
        while (end > 0 && !Character.isDigit(text.charAt(end - 1))) {
            end--;
        }
        double by = switch (text.substring(end)) {
            case "" -> 1;
            case "m" -> 0.001;
            case "Ki" -> 1L << 10;
            case "Mi" -> 1L << 20;
            case "Gi" -> 1L << 30;
            case "Ti" -> 1L << 40;
            case "k" -> 1e3;
            case "M" -> 1e6;
            case "G" -> 1e9;
            case "T" -> 1e12;
            default -> -1;
        };
        try {
            return end == 0 || by < 0 ? -1 : Math.round(Double.parseDouble(text.substring(0, end)) * by);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String section(String output, String name) {
        return com.kubo.network.LinkCommands.section(output, name);
    }
}
