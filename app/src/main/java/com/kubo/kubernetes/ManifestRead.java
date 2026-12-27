package com.kubo.kubernetes;

import com.kubo.kubernetes.Manifest.Broken;
import com.kubo.kubernetes.Manifest.Container;
import com.kubo.kubernetes.Manifest.Door;
import com.kubo.kubernetes.Manifest.Mount;
import com.kubo.kubernetes.Manifest.Port;
import com.kubo.kubernetes.Manifest.Role;
import com.kubo.kubernetes.Manifest.Rule;
import com.kubo.kubernetes.Manifest.Service;
import com.kubo.kubernetes.Manifest.Take;
import com.kubo.kubernetes.Manifest.Thing;
import com.kubo.kubernetes.Manifest.Variable;
import com.kubo.kubernetes.Manifest.Way;
import com.kubo.kubernetes.Manifest.Where;
import com.kubo.kubernetes.Manifest.Work;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.Node;

/** Reads files of Kubernetes. What cannot be understood of an object is left out of it: it is still told by its kind and its name. */
public final class ManifestRead {

    private ManifestRead() {
    }

    /** @param texts the files, the first one being the one that is looked at */
    public static Manifest of(List<String> texts) {
        List<Thing> things = new ArrayList<>();
        Broken broken = null;
        for (int file = 0; file < texts.size(); file++) {
            try {
                things.addAll(one(texts.get(file), file));
            } catch (MarkedYAMLException wrong) {
                int line = wrong.getProblemMark() == null ? 0 : wrong.getProblemMark().getLine() + 1;
                broken = broken == null ? new Broken(file, line, wrong.getProblem() == null ? "" : wrong.getProblem()) : broken;
            } catch (YAMLException wrong) {
                broken = broken == null ? new Broken(file, 0, wrong.getMessage() == null ? "" : wrong.getMessage().lines().findFirst().orElse(""))
                        : broken;
            }
        }
        return new Manifest(things, broken);
    }

    private static List<Thing> one(String text, int file) {
        LoaderOptions options = new LoaderOptions();
        options.setCodePointLimit(4_000_000);
        options.setAllowDuplicateKeys(false);
        List<int[]> lines = new ArrayList<>();
        for (Node node : new Yaml(options).composeAll(new StringReader(text))) {
            lines.add(new int[]{node.getStartMark().getLine() + 1, node.getEndMark().getColumn() == 0 ? node.getEndMark().getLine()
                    : node.getEndMark().getLine() + 1});
        }
        List<Thing> all = new ArrayList<>();
        int document = 0;
        for (Object its : new Yaml(new SafeConstructor(options)).loadAll(text)) {
            int[] at = document < lines.size() ? lines.get(document) : new int[]{0, 0};
            if (its instanceof Map<?, ?> raw && raw.get("kind") != null) {
                Map<String, Object> what = map(raw);
                if (text(what, "kind").equals("List")) {
                    for (Object one : list(what.get("items"))) {
                        all.add(thing(map(one), new Where(file, document, at[0], at[1])));
                    }
                } else {
                    all.add(thing(what, new Where(file, document, at[0], at[1])));
                }
            }
            document++;
        }
        return all;
    }

    private static Thing thing(Map<String, Object> raw, Where where) {
        String kind = text(raw, "kind");
        Map<String, Object> about = map(raw.get("metadata"));
        Map<String, Object> spec = map(raw.get("spec"));
        Role role = role(kind);
        return new Thing(role, kind, text(raw, "apiVersion"), text(about, "name").isEmpty() ? text(about, "generateName") : text(about, "name"),
                text(about, "namespace"), raw, where, role == Role.WORK ? work(kind, spec, map(about.get("labels"))) : null,
                role == Role.SERVICE ? service(spec) : null,
                role == Role.DOOR ? door(kind, spec) : null);
    }

    static Role role(String kind) {
        return switch (kind) {
            case "Deployment", "StatefulSet", "DaemonSet", "ReplicaSet", "Job", "CronJob", "Pod" -> Role.WORK;
            case "Service" -> Role.SERVICE;
            case "Ingress", "IngressRoute", "HTTPRoute" -> Role.DOOR;
            case "ConfigMap" -> Role.CONFIG;
            case "Secret", "SealedSecret", "ExternalSecret" -> Role.SECRET;
            case "PersistentVolumeClaim" -> Role.CLAIM;
            case "HorizontalPodAutoscaler" -> Role.SCALER;
            default -> Role.OTHER;
        };
    }

    // What runs

    private static Work work(String kind, Map<String, Object> spec, Map<String, Object> own) {
        Map<String, Object> job = kind.equals("CronJob") ? map(map(spec.get("jobTemplate")).get("spec")) : spec;
        Map<String, Object> template = map(job.get("template"));
        Map<String, Object> pod = kind.equals("Pod") ? spec : map(template.get("spec"));
        Map<String, String> labels = texts(kind.equals("Pod") ? own : map(map(template.get("metadata")).get("labels")));
        List<Container> containers = new ArrayList<>();
        List<Take> takes = new ArrayList<>();
        Map<String, String> places = new LinkedHashMap<>();
        for (String list : List.of("initContainers", "containers")) {
            int index = 0;
            for (Object one : list(pod.get(list))) {
                Container its = container(map(one), index++, list.equals("initContainers"), takes);
                containers.add(its);
                its.mounts().forEach(mount -> places.putIfAbsent(mount.volume(), mount.at()));
            }
        }
        for (Object one : list(pod.get("volumes"))) {
            volume(map(one), places, takes);
        }
        for (Object one : list(spec.get("volumeClaimTemplates"))) {
            String name = text(map(map(one).get("metadata")), "name");
            takes.add(new Take(Role.CLAIM, name, "", places.getOrDefault(name, ""), true));
        }
        int copies = kind.equals("DaemonSet") ? -1 : spec.containsKey("replicas") ? (int) number(spec.get("replicas")) : 1;
        return new Work(copies, labels, texts(map(map(spec.get("selector")).get("matchLabels"))), containers, takes, text(spec, "schedule"));
    }

    private static void volume(Map<String, Object> one, Map<String, String> places, List<Take> takes) {
        String at = places.getOrDefault(text(one, "name"), "");
        Map<String, Object> config = map(one.get("configMap"));
        Map<String, Object> secret = map(one.get("secret"));
        Map<String, Object> claim = map(one.get("persistentVolumeClaim"));
        Map<String, Object> host = map(one.get("hostPath"));
        if (!config.isEmpty()) {
            takes.add(new Take(Role.CONFIG, text(config, "name"), "", at, yes(config, "optional")));
        } else if (!secret.isEmpty()) {
            takes.add(new Take(Role.SECRET, text(secret, "secretName"), "", at, yes(secret, "optional")));
        } else if (!claim.isEmpty()) {
            takes.add(new Take(Role.CLAIM, text(claim, "claimName"), "", at, false));
        } else if (!host.isEmpty()) {
            takes.add(new Take(Role.OTHER, text(host, "path"), "", at, true));
        }
    }

    private static Container container(Map<String, Object> one, int index, boolean first, List<Take> takes) {
        List<Port> ports = new ArrayList<>();
        for (Object port : list(one.get("ports"))) {
            Map<String, Object> its = map(port);
            ports.add(new Port(text(its, "name"), (int) number(its.get("containerPort")), text(its, "protocol")));
        }
        Map<String, Object> resources = map(one.get("resources"));
        Map<String, Object> limits = map(resources.get("limits"));
        Map<String, Object> asked = map(resources.get("requests"));
        List<Variable> variables = new ArrayList<>();
        for (Object its : list(one.get("env"))) {
            variables.add(variable(map(its), takes));
        }
        for (Object its : list(one.get("envFrom"))) {
            Map<String, Object> config = map(map(its).get("configMapRef"));
            Map<String, Object> secret = map(map(its).get("secretRef"));
            Map<String, Object> from = config.isEmpty() ? secret : config;
            if (!from.isEmpty()) {
                takes.add(new Take(config.isEmpty() ? Role.SECRET : Role.CONFIG, text(from, "name"), "", "", yes(from, "optional")));
            }
        }
        List<Mount> mounts = new ArrayList<>();
        for (Object its : list(one.get("volumeMounts"))) {
            mounts.add(new Mount(text(map(its), "name"), text(map(its), "mountPath"), yes(map(its), "readOnly")));
        }
        return new Container(index, first, text(one, "name"), text(one, "image"), ports, size(limits.get("memory")), cores(limits.get("cpu")),
                size(asked.get("memory")), cores(asked.get("cpu")), probe(map(one.get("readinessProbe"))), probe(map(one.get("livenessProbe"))),
                variables, mounts,
                yes(map(one.get("securityContext")), "privileged"));
    }

    private static Variable variable(Map<String, Object> one, List<Take> takes) {
        Map<String, Object> from = map(one.get("valueFrom"));
        String name = text(one, "name");
        if (from.isEmpty()) {
            return new Variable(name, one.get("value") == null ? "" : text(one, "value"), "");
        }
        Map<String, Object> config = map(from.get("configMapKeyRef"));
        Map<String, Object> secret = map(from.get("secretKeyRef"));
        Map<String, Object> its = config.isEmpty() ? secret : config;
        if (its.isEmpty()) {
            return new Variable(name, null, text(map(from.get("fieldRef")), "fieldPath"));
        }
        takes.add(new Take(config.isEmpty() ? Role.SECRET : Role.CONFIG, text(its, "name"), text(its, "key"), "", yes(its, "optional")));
        return new Variable(name, null, text(its, "name") + " / " + text(its, "key"));
    }

    private static String probe(Map<String, Object> one) {
        Map<String, Object> http = map(one.get("httpGet"));
        if (!http.isEmpty()) {
            return (text(http, "path").isEmpty() ? "/" : text(http, "path")) + " " + text(http, "port");
        }
        if (one.get("exec") != null) {
            return String.join(" ", list(map(one.get("exec")).get("command")).stream().map(String::valueOf).toList());
        }
        return one.get("tcpSocket") != null ? text(map(one.get("tcpSocket")), "port") : one.get("grpc") != null ? "grpc "
                + text(map(one.get("grpc")), "port") : "";
    }

    // Who leads to it

    private static Service service(Map<String, Object> spec) {
        List<Way> ways = new ArrayList<>();
        for (Object one : list(spec.get("ports"))) {
            Map<String, Object> its = map(one);
            int port = (int) number(its.get("port"));
            String target = text(its, "targetPort");
            ways.add(new Way(ways.size(), text(its, "name"), port, target.isEmpty() ? String.valueOf(port) : target,
                    (int) number(its.get("nodePort"))));
        }
        String type = text(spec, "type");
        return new Service(type.isEmpty() ? "ClusterIP" : type, texts(map(spec.get("selector"))), ways, text(spec, "clusterIP").equals("None"));
    }

    private static Door door(String kind, Map<String, Object> spec) {
        List<Rule> rules = new ArrayList<>();
        List<String> secrets = new ArrayList<>();
        if (!kind.equals("Ingress")) {
            routes(kind, spec, rules);
        }
        Map<String, Object> left = map(spec.containsKey("defaultBackend") ? spec.get("defaultBackend") : spec.get("backend"));
        if (!left.isEmpty()) {
            rules.add(rule("", "", left, new int[]{-1, -1}));
        }
        List<?> all = kind.equals("Ingress") ? list(spec.get("rules")) : List.of();
        for (int i = 0; i < all.size(); i++) {
            Map<String, Object> its = map(all.get(i));
            List<?> paths = list(map(its.get("http")).get("paths"));
            for (int j = 0; j < paths.size(); j++) {
                rules.add(rule(text(its, "host"), text(map(paths.get(j)), "path"), map(map(paths.get(j)).get("backend")), new int[]{i, j}));
            }
        }
        for (Object one : list(spec.get("tls"))) {
            if (!text(map(one), "secretName").isEmpty()) {
                secrets.add(text(map(one), "secretName"));
            }
        }
        return new Door(rules, secrets);
    }

    /** The doors of Traefik and of the Gateway API, which say the same in other words. */
    private static void routes(String kind, Map<String, Object> spec, List<Rule> rules) {
        List<?> all = list(spec.get(kind.equals("HTTPRoute") ? "rules" : "routes"));
        List<String> hosts = list(spec.get("hostnames")).stream().map(String::valueOf).toList();
        for (int i = 0; i < all.size(); i++) {
            Map<String, Object> its = map(all.get(i));
            List<?> to = list(its.get(kind.equals("HTTPRoute") ? "backendRefs" : "services"));
            String host = kind.equals("HTTPRoute") ? hosts.isEmpty() ? "" : hosts.get(0) : inside(text(its, "match"), "Host");
            String path = kind.equals("HTTPRoute") ? list(its.get("matches")).isEmpty() ? ""
                    : text(map(map(list(its.get("matches")).get(0)).get("path")), "value") : inside(text(its, "match"), "PathPrefix");
            for (int j = 0; j < to.size(); j++) {
                rules.add(new Rule(host, path, text(map(to.get(j)), "name"), text(map(to.get(j)), "port"), new int[]{i, j}));
            }
        }
    }

    private static String inside(String match, String word) {
        java.util.regex.Matcher found = java.util.regex.Pattern.compile(word + "\\(`([^`]*)`").matcher(match);
        return found.find() ? found.group(1) : "";
    }

    private static Rule rule(String host, String path, Map<String, Object> to, int[] at) {
        Map<String, Object> service = map(to.get("service"));
        if (!service.isEmpty()) {
            Map<String, Object> port = map(service.get("port"));
            return new Rule(host, path, text(service, "name"), text(port, "number").isEmpty() ? text(port, "name") : text(port, "number"), at);
        }
        return new Rule(host, path, text(to, "serviceName"), text(to, "servicePort"), at);
    }

    // What YAML gives

    static Map<String, Object> map(Object value) {
        Map<String, Object> all = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> its) {
            its.forEach((key, one) -> all.put(String.valueOf(key), one));
        }
        return all;
    }

    static List<?> list(Object value) {
        return value instanceof List<?> its ? its : List.of();
    }

    static String text(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value == null || value instanceof Map || value instanceof List ? "" : String.valueOf(value);
    }

    private static Map<String, String> texts(Map<String, Object> map) {
        Map<String, String> all = new LinkedHashMap<>();
        map.forEach((key, value) -> all.put(key, String.valueOf(value)));
        return all;
    }

    private static boolean yes(Map<String, Object> map, String key) {
        return Boolean.TRUE.equals(map.get(key));
    }

    private static double number(Object value) {
        try {
            return value == null ? 0 : Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The room a claim asks for, 0 when it is not said. */
    public static long room(Thing claim) {
        return size(map(map(map(claim.raw().get("spec")).get("resources")).get("requests")).get("storage"));
    }

    /** The room each copy of a stateful set asks for under a name, -1 when it asks nothing under it. */
    public static long own(Thing work, String volume) {
        for (Object one : list(map(work.raw().get("spec")).get("volumeClaimTemplates"))) {
            if (text(map(map(one).get("metadata")), "name").equals(volume)) {
                return size(map(map(map(map(one).get("spec")).get("resources")).get("requests")).get("storage"));
            }
        }
        return -1;
    }

    /** Bytes as Kubernetes writes them: {@code 512Mi}, {@code 1G}, {@code 128974848}. */
    static long size(Object value) {
        java.util.regex.Matcher its = java.util.regex.Pattern.compile("([0-9.]+)([EPTGMkK]i?)?")
                .matcher(value == null ? "" : String.valueOf(value).strip());
        if (!its.matches()) {
            return 0;
        }
        String unit = its.group(2) == null ? "" : its.group(2);
        double base = unit.endsWith("i") ? 1024 : 1000;
        int power = unit.isEmpty() ? 0 : "kMGTPE".indexOf(unit.charAt(0)) + 1;
        if (unit.equals("Ki")) {
            power = 1;
        }
        return (long) (number(its.group(1)) * Math.pow(base, power));
    }

    /** Cores as Kubernetes writes them: {@code 500m} is half of one. */
    static double cores(Object value) {
        String its = value == null ? "" : String.valueOf(value).strip();
        return its.endsWith("m") ? number(its.substring(0, its.length() - 1)) / 1000 : number(its);
    }
}
