package com.kubo.kubernetes;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Book;
import com.kubo.docker.Hints;
import com.kubo.kubernetes.Manifest.Container;
import com.kubo.kubernetes.Manifest.Role;
import com.kubo.kubernetes.Manifest.Thing;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** What can be written where somebody is in a file of Kubernetes: the keys of that object, and the names the others have. */
public final class ManifestHints extends Hints {

    private static final Book BOOK = Book.kubernetes();
    private static final Pattern KIND = Pattern.compile("(?m)^kind:[ \\t]*[\"']?(\\w+)");
    private static final Pattern NAME = Pattern.compile("(?m)^metadata:[ \\t]*\\r?\\n(?:[ \\t]+.*\\r?\\n)*?[ \\t]+name:[ \\t]*[\"']?([\\w.-]+)");

    private final Manifest manifest;
    /** The kind and the name of the object the caret is in, empty while they are not written. */
    private final String kind;
    private final String name;
    private final String document;

    private ManifestHints(String text, int caret, Manifest manifest, Function<String, List<String>> versions) {
        super(BOOK, false, text, caret, versions);
        this.manifest = manifest;
        this.document = around(text, caret);
        this.kind = first(KIND, document);
        this.name = first(NAME, document);
    }

    /**
     * What fits at the caret.
     *
     * @param manifest what the files said the last time they could be read
     * @param versions the tags of an image, null for one nobody asked for yet
     * @return null where nothing can be proposed
     */
    public static Ask of(String text, int caret, Manifest manifest, Function<String, List<String>> versions) {
        return new ManifestHints(text, caret, manifest, versions).ask();
    }

    /** @return null on a line that sets nothing known */
    public static Said said(String text, int caret) {
        String kind = first(KIND, around(text, caret));
        return said(BOOK, text, caret, path -> ManifestPlaces.key(kind, path));
    }

    /** The object the caret is in: what stands between two lines of dashes. */
    private static String around(String text, int caret) {
        int from = 0;
        Matcher parted = Pattern.compile("(?m)^---.*$").matcher(text);
        while (parted.find()) {
            if (parted.start() >= caret) {
                return text.substring(from, parted.start());
            }
            from = parted.end();
        }
        return text.substring(Math.min(from, text.length()));
    }

    private static String first(Pattern pattern, String text) {
        Matcher found = pattern.matcher(text);
        return found.find() ? found.group(1) : "";
    }

    @Override
    protected List<String> where(List<String> path) {
        return ManifestPlaces.of(kind, path);
    }

    @Override
    protected List<String> key(List<String> path) {
        return ManifestPlaces.key(kind, path);
    }

    private Thing self() {
        return manifest.things().stream().filter(one -> one.kind().equals(kind) && one.name().equals(name)).findFirst().orElse(null);
    }

    private Stream<String> named(Role role) {
        return manifest.of(role).stream().map(Thing::name).filter(one -> !one.isEmpty()).distinct();
    }

    // The names of the others

    @Override
    protected void names(List<Hint> all, List<String> path, String typed) {
        List<String> its = where(path);
        if (path.isEmpty() && kind.isEmpty()) {
            whole(all, typed);
            return;
        }
        boolean service = kind.equals("Service") && path.equals(List.of("spec", "selector"));
        if (service) {
            // The labels of those that run, a pair for each.
            for (Thing work : manifest.of(Role.WORK)) {
                (work.work().chosen().isEmpty() ? work.work().labels() : work.work().chosen())
                        .forEach((key, value) -> name(all, key + ": " + value, key + ": " + value, work.name(), typed));
            }
            return;
        }
        if (its.equals(List.of("container", "ports", "[]")) || its.equals(List.of("container", "env", "[]"))) {
            return;
        }
        super.names(all, path, typed);
    }

    /** Whole objects, while the file or what follows the dashes says nothing yet. */
    private void whole(List<Hint> all, String typed) {
        if (!document.strip().equals(typed.strip())) {
            return;
        }
        String space = manifest.things().stream().map(Thing::space).filter(one -> !one.isEmpty()).findFirst().orElse("");
        String to = named(Role.SERVICE).findFirst().orElse("app");
        ready(all, "deployment", t("a program and the service that leads to it"), ManifestMade.program(space, CARET + "app", "nginx:1.30-alpine", 80),
                typed);
        ready(all, "ingress", t("an address people come in by"), ManifestMade.door(space, to, CARET + "app.example.com", to, "80"), typed);
        ready(all, "configmap", t("values kept apart"), ManifestMade.config(space, CARET + "config"), typed);
        ready(all, "secret", t("values nobody should read"), ManifestMade.secret(space, CARET + "secrets", List.of("PASSWORD", "")), typed);
        ready(all, "persistentvolumeclaim", t("room on a disk that stays"), ManifestMade.claim(space, CARET + "data", "10Gi"), typed);
        ready(all, "cronjob", t("something that runs now and then"), ManifestMade.job(space, CARET + "job", "alpine:3.22", "0 3 * * *"), typed);
    }

    private static void ready(List<Hint> all, String label, String said, String text, String typed) {
        if (starts(label, typed)) {
            // The caret goes to the first place only.
            int at = text.indexOf(CARET);
            all.add(new Hint(text.substring(0, at + 1) + text.substring(at + 1).replace(String.valueOf(CARET), "").stripTrailing(), label, said,
                    Kind.READY));
        }
    }

    // What is usually written whole

    @Override
    protected List<Hint> ready(List<String> path, String key, int column) {
        if (!where(path).equals(List.of("container"))) {
            return List.of();
        }
        String one = "\n" + " ".repeat(column + 2);
        String two = one + "  ";
        String port = port();
        return switch (key) {
            case "resources" -> List.of(new Hint("resources:" + one + "requests:" + two + "memory: 128Mi" + one + "limits:" + two + "memory: 256Mi",
                    "resources 256Mi", t("it cannot take all the memory"), Kind.READY));
            case "readinessProbe" -> List.of(new Hint("readinessProbe:" + one + "httpGet:" + two + "path: /" + CARET + two + "port: " + port,
                    "readinessProbe http",
                    t("nobody calls it before it is ready"), Kind.READY), new Hint("readinessProbe:" + one + "tcpSocket:" + two + "port: " + port,
                    "readinessProbe port", t("nobody calls it before it is ready"), Kind.READY));
            case "livenessProbe" -> List.of(new Hint("livenessProbe:" + one + "httpGet:" + two + "path: /" + CARET + two + "port: " + port + one
                    + "initialDelaySeconds: 10",
                    "livenessProbe http", t("started again when it hangs"), Kind.READY));
            default -> List.of();
        };
    }

    /** The first port of the object the caret is in. */
    private String port() {
        Thing self = self();
        return self == null || self.work() == null ? "http" : self.work().containers().stream().flatMap(one -> one.ports().stream())
                .map(one -> one.name().isEmpty() ? String.valueOf(one.number()) : one.name()).findFirst().orElse("http");
    }

    // Values

    @Override
    protected String values(List<Hint> all, List<String> path, String typed) {
        String key = path.get(path.size() - 1);
        List<String> its = key(path);
        String place = String.join(".", its.subList(0, its.size() - 1));
        if (place.equals("container") && key.equals("image")) {
            return images(all, manifest.of(Role.WORK).stream().flatMap(one -> one.work().containers().stream()).map(Container::image).toList(),
                    typed);
        }
        List<String> found = switch (place) {
            case "container.env.[].valueFrom.secretKeyRef" -> key.equals("name") ? named(Role.SECRET).toList() : key.equals("key") ? keys(Role.SECRET)
                    : List.of();
            case "container.env.[].valueFrom.configMapKeyRef" -> key.equals("name") ? named(Role.CONFIG).toList() : key.equals("key")
                    ? keys(Role.CONFIG) : List.of();
            case "container.envFrom.[].secretRef" -> named(Role.SECRET).toList();
            case "container.envFrom.[].configMapRef", "pod.volumes.[].configMap" -> key.equals("name") ? named(Role.CONFIG).toList() : List.of();
            case "pod.volumes.[].secret", "Ingress.spec.tls.[]" -> key.equals("secretName") ? named(Role.SECRET).toList() : List.of();
            case "pod.volumes.[].persistentVolumeClaim" -> key.equals("claimName") ? named(Role.CLAIM).toList() : List.of();
            case "backend.service" -> key.equals("name") ? named(Role.SERVICE).toList() : List.of();
            case "backend.service.port" -> ways(key);
            case "container.volumeMounts.[]" -> key.equals("name") ? volumes() : List.of();
            case "probe.httpGet", "probe.tcpSocket" -> key.equals("port") ? List.of(port()) : List.of();
            case "Service.spec.ports.[]" -> key.equals("targetPort") ? targets() : List.of();
            case "HorizontalPodAutoscaler.spec.scaleTargetRef" -> key.equals("name") ? named(Role.WORK).toList() : List.of();
            default -> List.of();
        };
        if (place.isEmpty() && key.equals("apiVersion") && !kind.isEmpty()) {
            found = api(kind).isEmpty() ? List.of() : List.of(api(kind));
        }
        found.forEach(one -> name(all, one, one, "", typed));
        return found.isEmpty() ? super.values(all, path, typed) : "";
    }

    /** What the cluster reads an object of a kind as, empty when it is not known here. */
    static String api(String kind) {
        return switch (kind) {
            case "Deployment", "StatefulSet", "DaemonSet", "ReplicaSet" -> "apps/v1";
            case "Job", "CronJob" -> "batch/v1";
            case "Ingress", "NetworkPolicy", "IngressClass" -> "networking.k8s.io/v1";
            case "HorizontalPodAutoscaler" -> "autoscaling/v2";
            case "PodDisruptionBudget" -> "policy/v1";
            case "Role", "ClusterRole", "RoleBinding", "ClusterRoleBinding" -> "rbac.authorization.k8s.io/v1";
            case "Service", "ConfigMap", "Secret", "PersistentVolumeClaim", "Namespace", "Pod", "ServiceAccount", "PersistentVolume" -> "v1";
            default -> "";
        };
    }

    /** What is written beside the caret under a key, as the name of the secret whose value is asked for. */
    private String beside(String key) {
        String before = text.substring(0, place.from());
        String after = text.substring(caret);
        Pattern its = Pattern.compile("^[ \\t]*(?:- )?" + key + ":[ \\t]*[\"']?([\\w.-]+)");
        List<String> lines = new ArrayList<>(before.lines().toList());
        for (int i = lines.size() - 1; i >= Math.max(0, lines.size() - 3); i--) {
            Matcher found = its.matcher(lines.get(i));
            if (found.find()) {
                return found.group(1);
            }
        }
        return after.lines().skip(1).limit(2).map(its::matcher).filter(Matcher::find).map(one -> one.group(1)).findFirst().orElse("");
    }

    private List<String> keys(Role role) {
        String from = beside("name");
        return manifest.of(role).stream().filter(one -> one.name().equals(from)).flatMap(one -> ManifestCheck.keys(one).stream()).distinct().toList();
    }

    private List<String> ways(String key) {
        String before = text.substring(0, place.from());
        Matcher found = Pattern.compile("(?s).*service:[^\\n]*\\n\\s*name:[ \\t]*[\"']?([\\w.-]+).*").matcher(before);
        String service = found.matches() ? found.group(1) : "";
        return manifest.of(Role.SERVICE).stream().filter(one -> one.name().equals(service)).flatMap(one -> one.service().ways().stream())
                .map(one -> key.equals("name") ? one.name() : String.valueOf(one.port())).filter(one -> !one.isEmpty()).distinct().toList();
    }

    /** The ports of those the service leads to, of everybody while it leads to nobody. */
    private List<String> targets() {
        Thing self = self();
        List<Thing> behind = self == null ? List.of() : manifest.behind(self);
        return (behind.isEmpty() ? manifest.of(Role.WORK) : behind).stream().flatMap(one -> one.work().containers().stream())
                .flatMap(one -> one.ports().stream())
                .map(one -> one.name().isEmpty() ? String.valueOf(one.number()) : one.name()).distinct().toList();
    }

    /** The volumes of the pod, and those each copy gets for itself. */
    private List<String> volumes() {
        List<String> all = new ArrayList<>();
        Matcher block = Pattern.compile("(?m)^([ \\t]*)(?:volumes|volumeClaimTemplates):[ \\t]*\\r?\\n((?:\\1[ \\t-].*(?:\\r?\\n|$))*)")
                .matcher(document);
        while (block.find()) {
            Matcher name = Pattern.compile("(?m)^[ \\t]*(?:- )?(?:metadata:[ \\t]*\\{?)?[ \\t]*name:[ \\t]*[\"']?([\\w.-]+)").matcher(block.group(2));
            while (name.find()) {
                all.add(name.group(1));
            }
        }
        return all.stream().distinct().toList();
    }
}
