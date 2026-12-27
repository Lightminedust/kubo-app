package com.kubo.kubernetes;

import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.ComposeEdit.Why;
import com.kubo.docker.YamlPen;
import com.kubo.kubernetes.Manifest.Container;
import com.kubo.kubernetes.Manifest.Mount;
import com.kubo.kubernetes.Manifest.Port;
import com.kubo.kubernetes.Manifest.Role;
import com.kubo.kubernetes.Manifest.Rule;
import com.kubo.kubernetes.Manifest.Thing;
import com.kubo.kubernetes.Manifest.Variable;
import com.kubo.kubernetes.Manifest.Way;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Changes a file of Kubernetes: only the lines that have to be, and what follows from it in the other objects of the same file. An
 * object of another file is not touched.
 */
public final class ManifestEdit {

    /** The one of the files that is written, among those the manifest was read from. */
    private final int file;
    private final Manifest manifest;
    private final YamlPen pen;

    public ManifestEdit(Manifest manifest, int file, String text) throws Refused {
        this.manifest = manifest;
        this.file = file;
        this.pen = YamlPen.of(text);
    }

    public String text() {
        return pen.text();
    }

    private YamlPen at(Thing one) throws Refused {
        if (one.where().file() != file) {
            throw new Refused(Why.ABSENT, one.name());
        }
        return pen.document(one.where().document());
    }

    /** A dollar is one like any other here: nothing takes the place of what follows it. */
    private static void set(YamlPen pen, Object value, Object... path) throws Refused {
        try {
            pen.set(value, path);
        } catch (Refused refused) {
            if (refused.why() != Why.VARIABLE) {
                throw refused;
            }
            pen.put(value, path);
        }
    }

    private static Object[] in(Thing one, Container its, Object... more) {
        return ManifestCheck.container(one.kind(), its, more);
    }

    private static Map<String, Object> pairs(Object... all) {
        Map<String, Object> pairs = new LinkedHashMap<>();
        for (int i = 0; i < all.length; i += 2) {
            if (all[i + 1] != null) {
                pairs.put(String.valueOf(all[i]), all[i + 1]);
            }
        }
        return pairs;
    }

    // What runs

    public void image(Thing one, Container its, String image) throws Refused {
        set(at(one), image, in(one, its, "image"));
    }

    /** The kinds that are of the whole cluster, and stand in no namespace. */
    private static final java.util.Set<String> EVERYWHERE = java.util.Set.of("Namespace", "Node", "PersistentVolume", "StorageClass", "ClusterRole",
            "ClusterRoleBinding", "CustomResourceDefinition", "IngressClass", "GatewayClass", "PriorityClass", "ClusterIssuer");

    /** All the objects of the file stand in a namespace, the usual one when it has no name. */
    public void space(String name) throws Refused {
        for (Thing one : manifest.things()) {
            if (one.where().file() != file || EVERYWHERE.contains(one.kind())) {
                continue;
            }
            if (!name.isEmpty()) {
                set(at(one), name, "metadata", "namespace");
            } else if (at(one).has("metadata", "namespace")) {
                at(one).drop(1, "metadata", "namespace");
            }
        }
    }

    public void copies(Thing one, int many) throws Refused {
        set(at(one), many, "spec", "replicas");
    }

    public void schedule(Thing one, String when) throws Refused {
        set(at(one), when, "spec", "schedule");
    }

    /** As Kubernetes writes it. */
    public static String size(long bytes) {
        long mega = Math.max(1, bytes >> 20);
        return mega % 1024 == 0 ? mega / 1024 + "Gi" : mega + "Mi";
    }

    /** Half a core is 500m. */
    static Object cores(double cores) {
        return cores == Math.rint(cores) ? (Object) (int) cores : Math.round(cores * 1000) + "m";
    }

    /** What is kept for it can never be more than what it may take: it follows. @param bytes 0 for no limit */
    public void memory(Thing one, Container its, long bytes) throws Refused {
        limit(one, its, "memory", bytes == 0 ? null : size(bytes), bytes > 0 && its.asked() > bytes);
    }

    /** @param cores 0 for no limit */
    public void cores(Thing one, Container its, double cores) throws Refused {
        limit(one, its, "cpu", cores == 0 ? null : cores(cores), cores > 0 && its.askedCores() > cores);
    }

    /** The memory that is kept for it whatever the others take. @param size as Kubernetes writes it, empty for none */
    public void kept(Thing one, Container its, String size) throws Refused {
        YamlPen pen = at(one);
        Object[] path = in(one, its, "resources", "requests", "memory");
        if (!size.isEmpty()) {
            set(pen, size, path);
        } else if (pen.has(path)) {
            pen.drop(in(one, its).length, path);
        }
    }

    private void limit(Thing one, Container its, String what, Object most, boolean lower) throws Refused {
        YamlPen pen = at(one);
        Object[] path = in(one, its, "resources", "limits", what);
        if (most == null) {
            if (pen.has(path)) {
                pen.drop(in(one, its).length, path);
            }
            return;
        }
        set(pen, most, path);
        if (lower) {
            set(pen, most, in(one, its, "resources", "requests", what));
        }
    }

    /** @param before null for a new one, @param after null for one that is closed: whoever is led to it follows it */
    public void port(Thing one, Container its, Port before, Port after) throws Refused {
        YamlPen pen = at(one);
        int which = before == null ? -1 : its.ports().indexOf(before);
        if (before == null) {
            pen.add(pairs("name", after.name().isEmpty() ? null : after.name(), "containerPort", after.number()), in(one, its, "ports"));
            return;
        }
        if (after == null) {
            pen.drop(in(one, its).length, in(one, its, "ports", which));
            return;
        }
        if (before.number() != after.number()) {
            set(pen, after.number(), in(one, its, "ports", which, "containerPort"));
        }
        if (!before.name().equals(after.name())) {
            if (after.name().isEmpty()) {
                pen.drop(in(one, its).length, in(one, its, "ports", which, "name"));
            } else {
                set(pen, after.name(), in(one, its, "ports", which, "name"));
            }
        }
        for (String probe : List.of("readinessProbe", "livenessProbe", "startupProbe")) {
            for (String way : List.of("httpGet", "tcpSocket")) {
                follow(pen, before, after, in(one, its, probe, way, "port"));
            }
        }
        for (Thing service : manifest.before(one)) {
            if (service.where().file() != file) {
                continue;
            }
            for (Way way : service.service().ways()) {
                YamlPen there = at(service);
                Object[] path = {"spec", "ports", way.index(), "targetPort"};
                if (there.has(path)) {
                    follow(there, before, after, path);
                } else if (way.port() == before.number() && before.number() != after.number()) {
                    // It led to the port of the same number, which is not the same any more.
                    there.put(after.number(), path);
                }
            }
        }
    }

    private static void follow(YamlPen pen, Port before, Port after, Object... path) throws Refused {
        String now = pen.value(path);
        if (now == null) {
            return;
        }
        if (now.equals(String.valueOf(before.number())) && before.number() != after.number()) {
            set(pen, after.number(), path);
        } else if (!before.name().isEmpty() && now.equals(before.name()) && !after.name().equals(before.name())) {
            set(pen, after.name().isEmpty() ? (Object) after.number() : after.name(), path);
        }
    }

    // What it is told

    /** @param which its place, -1 for a new one */
    public void variable(Thing one, Container its, int which, String name, String value) throws Refused {
        YamlPen pen = at(one);
        if (which < 0) {
            pen.add(pairs("name", name, "value", value), in(one, its, "env"));
            return;
        }
        Variable now = its.variables().get(which);
        if (!now.name().equals(name)) {
            set(pen, name, in(one, its, "env", which, "name"));
        }
        if (now.value() == null || !now.value().equals(value)) {
            set(pen, value, in(one, its, "env", which, "value"));
        }
    }

    public void drop(Thing one, Container its, int variable) throws Refused {
        at(one).drop(in(one, its).length, in(one, its, "env", variable));
    }

    /** A variable that takes its value from a config or a secret from now on. */
    public void from(Thing one, Container its, int which, Thing from, String key) throws Refused {
        String way = from.role() == Role.SECRET ? "secretKeyRef" : "configMapKeyRef";
        at(one).put(pairs("name", its.variables().get(which).name(), "valueFrom", pairs(way, pairs("name", from.name(), "key", key))),
                in(one, its, "env", which));
    }

    /**
     * What is written plain in a variable goes into a secret, where the variable takes it.
     *
     * @param into null for one that is made: it is called after what runs
     */
    public void hide(Thing one, Container its, int which, Thing into) throws Refused {
        Variable now = its.variables().get(which);
        String name = into == null ? one.name() + "-secrets" : into.name();
        at(one).put(pairs("name", now.name(), "valueFrom", pairs("secretKeyRef", pairs("name", name, "key", now.name()))),
                in(one, its, "env", which));
        if (into != null) {
            value(into, now.name(), now.value());
        }
    }

    /** All that a config or a secret holds becomes its variables, or no longer is. */
    public void whole(Thing one, Container its, Thing from, boolean on) throws Refused {
        YamlPen pen = at(one);
        String way = from.role() == Role.SECRET ? "secretRef" : "configMapRef";
        Object[] all = in(one, its, "envFrom");
        if (on) {
            pen.add(pairs(way, pairs("name", from.name())), all);
            return;
        }
        for (int i = pen.size(all) - 1; i >= 0; i--) {
            if (from.name().equals(pen.value(in(one, its, "envFrom", i, way, "name")))) {
                pen.drop(in(one, its).length, in(one, its, "envFrom", i));
            }
        }
    }

    // What it finds in its folders

    /** It finds a claim, a config or a secret in a folder of its own. */
    public void mount(Thing one, Container its, Thing from, String at) throws Refused {
        YamlPen pen = at(one);
        Object[] volumes = ManifestCheck.pod(one.kind(), "volumes");
        String name = from.name().replace('.', '-');
        List<String> there = new ArrayList<>();
        for (int i = 0; i < pen.size(volumes); i++) {
            there.add(pen.value(ManifestCheck.pod(one.kind(), "volumes", i, "name")));
        }
        for (int i = 2; there.contains(name); i++) {
            name = from.name().replace('.', '-') + "-" + i;
        }
        Object what = switch (from.role()) {
            case CONFIG -> pairs("name", from.name());
            case SECRET -> pairs("secretName", from.name());
            default -> pairs("claimName", from.name());
        };
        String way = from.role() == Role.CONFIG ? "configMap" : from.role() == Role.SECRET ? "secret" : "persistentVolumeClaim";
        pen.add(pairs("name", name, way, what), volumes);
        pen.add(pairs("name", name, "mountPath", at, "readOnly", from.role() == Role.CLAIM ? null : true), in(one, its, "volumeMounts"));
    }

    public void mountAt(Thing one, Container its, Mount mount, String at) throws Refused {
        set(at(one), at, in(one, its, "volumeMounts", its.mounts().indexOf(mount), "mountPath"));
    }

    /** A folder it does not find any more; what was in it goes too when no other container finds it. */
    public void unmount(Thing one, Container its, Mount mount) throws Refused {
        YamlPen pen = at(one);
        pen.drop(in(one, its).length, in(one, its, "volumeMounts", its.mounts().indexOf(mount)));
        long others = one.work().containers().stream().flatMap(other -> other.mounts().stream())
                .filter(other -> other.volume().equals(mount.volume())).count();
        Object[] volumes = ManifestCheck.pod(one.kind(), "volumes");
        for (int i = pen.size(volumes) - 1; others < 2 && i >= 0; i--) {
            if (mount.volume().equals(pen.value(ManifestCheck.pod(one.kind(), "volumes", i, "name")))) {
                pen.drop(volumes.length - 1, ManifestCheck.pod(one.kind(), "volumes", i));
            }
        }
    }

    // How one knows it is well

    /** What is asked of it. */
    public enum Probe {
        READY("readinessProbe"), ALIVE("livenessProbe");

        private final String key;

        Probe(String key) {
            this.key = key;
        }
    }

    /**
     * @param path the page that is asked for, empty when it only has to answer
     * @param port a number or a name, empty for no question at all
     */
    public void probe(Thing one, Container its, Probe which, String path, String port) throws Refused {
        YamlPen pen = at(one);
        Object[] at = in(one, its, which.key);
        if (port.isEmpty()) {
            if (pen.has(at)) {
                pen.drop(in(one, its).length, at);
            }
            return;
        }
        Object to = port.matches("\\d+") ? (Object) Integer.parseInt(port) : port;
        for (String old : List.of("httpGet", "tcpSocket", "exec", "grpc")) {
            boolean same = old.equals(path.isEmpty() ? "tcpSocket" : "httpGet");
            if (!same && pen.has(in(one, its, which.key, old))) {
                // Another way to ask takes the place of the one before, the times stay.
                Map<String, Object> next = path.isEmpty() ? pairs("port", to) : pairs("path", path, "port", to);
                String way = path.isEmpty() ? "tcpSocket" : "httpGet";
                if (pen.size(at) == 1) {
                    pen.put(pairs(way, next), at);
                } else {
                    pen.drop(at.length, in(one, its, which.key, old));
                    pen.put(next, in(one, its, which.key, way));
                }
                return;
            }
        }
        if (path.isEmpty()) {
            putOrSet(pen, at, pairs("tcpSocket", pairs("port", to)), to, in(one, its, which.key, "tcpSocket", "port"));
        } else if (pen.has(in(one, its, which.key, "httpGet"))) {
            set(pen, path, in(one, its, which.key, "httpGet", "path"));
            set(pen, to, in(one, its, which.key, "httpGet", "port"));
        } else {
            pen.put(pairs("httpGet", pairs("path", path, "port", to)), at);
        }
    }

    private static void putOrSet(YamlPen pen, Object[] whole, Map<String, Object> made, Object value, Object[] path) throws Refused {
        if (pen.has(path)) {
            set(pen, value, path);
        } else {
            pen.put(made, whole);
        }
    }

    // Who leads to it

    public void type(Thing service, String type) throws Refused {
        YamlPen pen = at(service);
        if (type.equals("ClusterIP") && pen.has("spec", "type")) {
            pen.drop(1, "spec", "type");
        } else if (!type.equals("ClusterIP")) {
            set(pen, type, "spec", "type");
        }
        if (type.equals("ClusterIP")) {
            // The port of the machines goes with the way that needed it: the cluster refuses it.
            for (Way way : service.service().ways()) {
                if (way.node() > 0) {
                    pen.drop(4, "spec", "ports", way.index(), "nodePort");
                }
            }
        }
    }

    /** @param before null for a new one, @param after null for one that is closed: the doors that lead to it follow it */
    public void way(Thing service, Way before, Way after) throws Refused {
        YamlPen pen = at(service);
        Object target = after == null ? null : after.target().matches("\\d+") ? (Object) Integer.parseInt(after.target()) : after.target();
        if (before == null) {
            boolean named = !service.service().ways().isEmpty();
            if (named) {
                // With more than one of them the cluster wants each one to have a name.
                for (Way one : service.service().ways()) {
                    if (one.name().isEmpty()) {
                        pen.put("port-" + one.port(), "spec", "ports", one.index(), "name");
                    }
                }
            }
            pen.add(pairs("name", named ? "port-" + after.port() : null, "port", after.port(), "targetPort", target), "spec", "ports");
            return;
        }
        if (after == null) {
            pen.drop(1, "spec", "ports", before.index());
            return;
        }
        if (before.port() != after.port()) {
            boolean same = !pen.has("spec", "ports", before.index(), "targetPort");
            set(pen, after.port(), "spec", "ports", before.index(), "port");
            if (same && after.target().equals(before.target())) {
                pen.put(target, "spec", "ports", before.index(), "targetPort");
            }
        }
        if (!before.target().equals(after.target())) {
            set(pen, target, "spec", "ports", before.index(), "targetPort");
        }
        if (before.node() != after.node()) {
            if (after.node() == 0) {
                pen.drop(4, "spec", "ports", before.index(), "nodePort");
            } else {
                set(pen, after.node(), "spec", "ports", before.index(), "nodePort");
            }
        }
        if (before.port() == after.port()) {
            return;
        }
        for (Thing door : manifest.of(Role.DOOR)) {
            for (Rule rule : door.door().rules()) {
                if (door.where().file() == file && door.near(service) && rule.service().equals(service.name())
                        && rule.port().equals(String.valueOf(before.port()))) {
                    Object[] path = backend(door, rule, "port");
                    if (path != null) {
                        set(at(door), after.port(), path);
                    }
                }
            }
        }
    }

    /** A service leads to something that runs: by the labels it knows its own pods by. */
    public void lead(Thing service, Thing work) throws Refused {
        Map<String, String> labels = work.work().chosen().isEmpty() ? work.work().labels() : work.work().chosen();
        at(service).put(new java.util.TreeMap<>(labels), "spec", "selector");
    }

    // By where people come in

    /** Where a door says to which service a rule leads. @param what {@code name} or {@code port}; null when it is written in another way */
    private static Object[] backend(Thing door, Rule rule, String what) {
        if (!door.kind().equals("Ingress") || rule.at()[0] < 0 && !door.api().equals("networking.k8s.io/v1")) {
            return null;
        }
        List<Object> path = new ArrayList<>(rule.at()[0] < 0 ? List.of("spec", "defaultBackend")
                : List.of("spec", "rules", rule.at()[0], "http", "paths", rule.at()[1], "backend"));
        if (door.api().equals("networking.k8s.io/v1")) {
            path.addAll(what.equals("name") ? List.of("service", "name") : List.of("service", "port",
                    rule.port().matches("\\d+") ? "number" : "name"));
        } else {
            path.add(what.equals("name") ? "serviceName" : "servicePort");
        }
        return path.toArray();
    }

    /** Whether a rule can be changed here, and not only in the text. */
    public static boolean easy(Thing door, Rule rule) {
        return backend(door, rule, "name") != null;
    }

    /** @param after null for one that is taken out */
    public void rule(Thing door, Rule before, Rule after) throws Refused {
        YamlPen pen = at(door);
        if (before == null) {
            Map<String, Object> to = pairs("service", pairs("name", after.service(), "port", pairs(after.port().matches("\\d+") ? "number" : "name",
                    after.port().matches("\\d+") ? (Object) Integer.parseInt(after.port()) : after.port())));
            Map<String, Object> path = pairs("path", after.path(), "pathType", "Prefix", "backend", to);
            for (Rule other : door.door().rules()) {
                if (other.at()[0] >= 0 && other.host().equals(after.host())) {
                    pen.add(path, "spec", "rules", other.at()[0], "http", "paths");
                    return;
                }
            }
            pen.add(pairs("host", after.host().isEmpty() ? null : after.host(), "http", pairs("paths", List.of(path))), "spec", "rules");
            return;
        }
        int rule = before.at()[0];
        if (after == null) {
            if (pen.size("spec", "rules", rule, "http", "paths") == 1) {
                pen.drop(1, "spec", "rules", rule);
            } else {
                pen.drop(4, "spec", "rules", rule, "http", "paths", before.at()[1]);
            }
            return;
        }
        if (!before.host().equals(after.host())) {
            if (after.host().isEmpty()) {
                pen.drop(3, "spec", "rules", rule, "host");
            } else {
                set(pen, after.host(), "spec", "rules", rule, "host");
            }
            hosts(pen, before.host(), after.host());
        }
        if (!before.path().equals(after.path())) {
            set(pen, after.path(), "spec", "rules", rule, "http", "paths", before.at()[1], "path");
        }
        if (!before.service().equals(after.service())) {
            set(pen, after.service(), backend(door, before, "name"));
        }
        if (!before.port().equals(after.port())) {
            Object to = after.port().matches("\\d+") ? (Object) Integer.parseInt(after.port()) : after.port();
            Object[] path = backend(door, before, "port");
            if (before.port().matches("\\d+") == after.port().matches("\\d+") || !door.api().equals("networking.k8s.io/v1")) {
                set(pen, to, path);
            } else {
                pen.put(pairs(after.port().matches("\\d+") ? "number" : "name", to), Arrays.copyOf(path, path.length - 1));
            }
        }
    }

    /** The secret that holds the certificate a door shows, for all its names. @param name empty for no certificate */
    public void certificate(Thing door, String name) throws Refused {
        YamlPen pen = at(door);
        if (name.isEmpty()) {
            pen.drop(1, "spec", "tls");
        } else if (pen.has("spec", "tls", 0, "secretName")) {
            set(pen, name, "spec", "tls", 0, "secretName");
        } else {
            List<String> hosts = door.door().rules().stream().map(Rule::host).filter(one -> !one.isEmpty()).distinct().toList();
            pen.add(pairs("hosts", hosts.isEmpty() ? null : hosts, "secretName", name), "spec", "tls");
        }
    }

    /** The certificate is asked for the same name. */
    private static void hosts(YamlPen pen, String before, String after) throws Refused {
        for (int i = 0; i < pen.size("spec", "tls"); i++) {
            for (int j = 0; j < pen.size("spec", "tls", i, "hosts"); j++) {
                if (!before.isEmpty() && !after.isEmpty() && before.equals(pen.value("spec", "tls", i, "hosts", j))) {
                    set(pen, after, "spec", "tls", i, "hosts", j);
                }
            }
        }
    }

    // What is written apart

    /** One value of a config or of a secret, encoded when it has to be. */
    public void value(Thing one, String key, String value) throws Refused {
        YamlPen pen = at(one);
        boolean secret = one.role() == Role.SECRET;
        boolean plain = !secret || pen.has("stringData", key) || !pen.has("data", key) && (pen.has("stringData") || !pen.has("data"));
        String place = secret && plain ? "stringData" : "data";
        set(pen, plain ? value : Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8)), place, key);
    }

    /** Whoever asks for it by its name in the same file follows. */
    public void rename(Thing one, String key, String name) throws Refused {
        YamlPen pen = at(one);
        for (String place : List.of("data", "stringData")) {
            if (pen.has(place, key)) {
                String value = pen.value(place, key);
                try {
                    pen.rename(pen.line(place, key), key, name);
                } catch (Refused written) {
                    // Between brackets, all on one line.
                    if (value == null) {
                        throw written;
                    }
                    pen.put(value, place, name);
                    pen.drop(0, place, key);
                }
            }
        }
        String way = one.role() == Role.SECRET ? "secretKeyRef" : "configMapKeyRef";
        for (Thing work : manifest.of(Role.WORK)) {
            if (work.where().file() != file || !work.near(one)) {
                continue;
            }
            for (Container its : work.work().containers()) {
                for (int i = 0; i < its.variables().size(); i++) {
                    if (its.variables().get(i).from().equals(one.name() + " / " + key)) {
                        set(at(work), name, in(work, its, "env", i, "valueFrom", way, "key"));
                    }
                }
            }
        }
    }

    public void drop(Thing one, String key) throws Refused {
        YamlPen pen = at(one);
        for (String place : List.of("data", "stringData", "binaryData")) {
            if (pen.has(place, key)) {
                pen.drop(0, place, key);
            }
        }
    }

    /** What a secret or a config holds under a name, as it is meant; null when it is not text. */
    public static String said(Thing one, String key) {
        Object plain = ManifestRead.map(one.raw().get("stringData")).get(key);
        Object data = ManifestRead.map(one.raw().get("data")).get(key);
        if (plain != null || one.role() != Role.SECRET || data == null) {
            return plain != null ? String.valueOf(plain) : data == null ? null : String.valueOf(data);
        }
        String value = String.valueOf(data);
        if (!one.kind().equals("Secret") || !ManifestCheck.encoded(value)) {
            return one.kind().equals("Secret") ? value : null;
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(value.replaceAll("\\s", ""));
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            return text.chars().anyMatch(letter -> letter < 9) ? null : text;
        } catch (CharacterCodingException | IllegalArgumentException e) {
            return null;
        }
    }

    public void room(Thing claim, long bytes) throws Refused {
        set(at(claim), size(bytes), "spec", "resources", "requests", "storage");
    }

    /** How many of it there may be. */
    public void between(Thing scaler, int least, int most) throws Refused {
        set(at(scaler), least, "spec", "minReplicas");
        set(at(scaler), most, "spec", "maxReplicas");
    }

    // Whole objects

    /** Another one after those that are there. */
    public static String with(String text, String more) {
        String end = text.contains("\r\n") ? "\r\n" : "\n";
        String its = text.stripTrailing();
        String made = more.strip().replace("\r\n", "\n").replace("\n", end) + end;
        return its.isEmpty() ? made : its + end + (its.endsWith("---") ? "" : "---" + end) + made;
    }

    /** The text without one of its objects, and without the dashes that parted it from the others. */
    public static String without(String text, Thing one) {
        List<String> lines = new ArrayList<>(List.of(text.split("(?<=\n)", -1)));
        int from = one.where().line() - 1;
        int to = Math.min(one.where().end(), lines.size());
        // What is put aside with a hash right over it is about it.
        while (from > 0 && lines.get(from - 1).startsWith("#")) {
            from--;
        }
        while (to < lines.size() && !lines.get(to).startsWith("---")) {
            to++;
        }
        boolean first = lines.subList(0, from).stream().allMatch(line -> line.isBlank() || line.startsWith("---") || line.startsWith("#"));
        if (first) {
            to = to < lines.size() ? to + 1 : to;
        } else {
            while (from > 0 && lines.get(from - 1).isBlank()) {
                from--;
            }
            if (from > 0 && lines.get(from - 1).startsWith("---")) {
                from--;
            }
        }
        lines.subList(from, to).clear();
        return String.join("", lines);
    }
}
