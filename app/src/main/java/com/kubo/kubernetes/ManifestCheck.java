package com.kubo.kubernetes;

import com.kubo.docker.Book;
import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.ImageName;
import com.kubo.docker.Known;
import com.kubo.docker.YamlPen;
import com.kubo.docker.YamlPlace;
import com.kubo.kubernetes.Manifest.Container;
import com.kubo.kubernetes.Manifest.Port;
import com.kubo.kubernetes.Manifest.Role;
import com.kubo.kubernetes.Manifest.Rule;
import com.kubo.kubernetes.Manifest.Take;
import com.kubo.kubernetes.Manifest.Thing;
import com.kubo.kubernetes.Manifest.Variable;
import com.kubo.kubernetes.Manifest.Way;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What is wrong in files of Kubernetes, seen from the files alone: what leads nowhere, what the cluster refuses, what will hurt later. */
public final class ManifestCheck {

    public enum Kind {
        BROKEN, NO_NAME, TWICE,
        /** A key the cluster does not know there: {@code other} is the one that was meant. */
        UNKNOWN_KEY,
        /** Written for a cluster older than those there are: {@code what} is the version that stopped reading it. */
        OLD_API,
        /** It does not know its own pods, which the cluster refuses. */
        LABELS,
        /** A service that leads to nobody. */
        NOBODY,
        /** A way in to a service that is not in the files. */
        NO_SERVICE,
        /** A way in to a port its service does not have. */
        NO_PORT,
        /** A service that leads to a port nobody listens on. */
        NO_TARGET,
        /** A value taken from another object that does not hold it. */
        NO_KEY,
        NOT_ENCODED, NO_IMAGE, EVERY_RIGHT,
        /** A folder of the machine: another machine has another one. */
        MACHINE_FOLDER,
        SECRET, NO_VERSION,
        /** It is called before it is ready. */
        NO_PROBE,
        NO_LIMIT
    }

    /** What puts a file right. */
    public interface Cure {
        void on(YamlPen pen) throws Refused;
    }

    /**
     * @param thing the object it is about, null for the whole file
     * @param what  what is wrong of it: a name, a port, a key
     * @param other what it should be, or what else there is to say
     * @param line  counted from 1 in its file
     * @param cure  null when somebody has to choose
     */
    public record Flaw(Kind kind, boolean grave, Thing thing, String what, String other, int file, int line, Cure cure) {
    }

    /** What the cluster no longer reads: by the old name, the version that dropped it and what it is called now. */
    private record Old(String kind, String api, String since, String now) {
    }

    private static final List<Old> OLD = List.of(new Old("Deployment", "extensions/v1beta1", "1.16", "apps/v1"),
            new Old("Deployment", "apps/v1beta1", "1.16", "apps/v1"), new Old("Deployment", "apps/v1beta2", "1.16", "apps/v1"),
            new Old("StatefulSet", "apps/v1beta1", "1.16", "apps/v1"), new Old("StatefulSet", "apps/v1beta2", "1.16", "apps/v1"),
            new Old("DaemonSet", "extensions/v1beta1", "1.16", "apps/v1"), new Old("DaemonSet", "apps/v1beta2", "1.16", "apps/v1"),
            new Old("Ingress", "extensions/v1beta1", "1.22", ""), new Old("Ingress", "networking.k8s.io/v1beta1", "1.22", ""),
            new Old("CronJob", "batch/v1beta1", "1.25", "batch/v1"), new Old("PodDisruptionBudget", "policy/v1beta1", "1.25", "policy/v1"),
            new Old("PodSecurityPolicy", "policy/v1beta1", "1.25", ""), new Old("HorizontalPodAutoscaler", "autoscaling/v2beta1", "1.25", ""),
            new Old("HorizontalPodAutoscaler", "autoscaling/v2beta2", "1.26", "autoscaling/v2"));

    private final Manifest manifest;
    private final List<YamlPen> pens;
    private final List<Flaw> all = new ArrayList<>();

    private ManifestCheck(Manifest manifest, List<YamlPen> pens) {
        this.manifest = manifest;
        this.pens = pens;
    }

    /** @param texts the files the manifest was read from */
    public static List<Flaw> of(Manifest manifest, List<String> texts) {
        if (manifest.broken() != null) {
            return List.of(new Flaw(Kind.BROKEN, true, null, manifest.broken().why(), "", manifest.broken().file(), manifest.broken().line(), null));
        }
        List<YamlPen> pens = new ArrayList<>();
        for (String text : texts) {
            try {
                pens.add(YamlPen.of(text));
            } catch (Refused e) {
                return List.of();
            }
        }
        ManifestCheck check = new ManifestCheck(manifest, pens);
        Set<String> names = new HashSet<>();
        for (Thing one : manifest.things()) {
            check.thing(one, names);
        }
        for (int i = 0; i < texts.size(); i++) {
            check.keys(i, YamlPlace.documents(texts.get(i)));
        }
        List<Flaw> told = new ArrayList<>(check.all);
        told.sort(Comparator.comparingInt((Flaw one) -> one.grave() ? 0 : 1).thenComparing(Flaw::kind));
        return List.copyOf(told);
    }

    private int line(Thing thing, Object... path) {
        YamlPen pen = pens.get(thing.where().file()).document(thing.where().document());
        for (int i = path.length; i > 0; i--) {
            int line = pen.line(java.util.Arrays.copyOf(path, i));
            if (line > 0) {
                return line;
            }
        }
        return thing.where().line();
    }

    private void add(Kind kind, boolean grave, Thing thing, String what, String other, Cure cure, Object... path) {
        int document = thing.where().document();
        all.add(new Flaw(kind, grave, thing, what, other, thing.where().file(), line(thing, path), cure == null ? null : pen ->
                cure.on(pen.document(document))));
    }

    private void thing(Thing one, Set<String> names) {
        if (one.name().isEmpty()) {
            add(Kind.NO_NAME, true, one, one.kind(), "", null, "metadata");
        } else if (!names.add(one.kind() + "/" + one.space() + "/" + one.name())) {
            add(Kind.TWICE, true, one, one.kind() + " " + one.name(), "", null, "metadata", "name");
        }
        for (Old old : OLD) {
            if (old.kind().equals(one.kind()) && old.api().equals(one.api())) {
                add(Kind.OLD_API, true, one, old.since(), old.now(), old.now().isEmpty() ? null : pen -> pen.set(old.now(), "apiVersion"),
                        "apiVersion");
            }
        }
        switch (one.role()) {
            case WORK -> work(one);
            case SERVICE -> service(one);
            case DOOR -> door(one);
            case SECRET -> secret(one);
            default -> {
            }
        }
    }

    /** Only those that look like one that is known: a cluster may be newer than what Kubo knows of it. */
    private void keys(int file, List<List<YamlPlace.Key>> documents) {
        Book book = Book.kubernetes();
        for (Thing one : manifest.things()) {
            if (one.where().file() != file || one.where().document() >= documents.size()) {
                continue;
            }
            for (YamlPlace.Key key : documents.get(one.where().document())) {
                List<String> path = ManifestPlaces.key(one.kind(), key.path());
                String near = book.wrong(path) ? book.nearest(path) : "";
                if (!near.isEmpty()) {
                    String name = path.get(path.size() - 1);
                    all.add(new Flaw(Kind.UNKNOWN_KEY, true, one, name, near, file, key.line(), pen -> pen.rename(key.line(), name, near)));
                }
            }
        }
    }

    // What runs

    /** Where the pods are told in an object of this kind. */
    public static Object[] pod(String kind, Object... more) {
        List<Object> path = new ArrayList<>(kind.equals("Pod") ? List.of("spec") : kind.equals("CronJob")
                ? List.of("spec", "jobTemplate", "spec", "template", "spec")
                : List.of("spec", "template", "spec"));
        path.addAll(List.of(more));
        return path.toArray();
    }

    /** Where one of its containers is told. */
    public static Object[] container(String kind, Container one, Object... more) {
        List<Object> path = new ArrayList<>(List.of(one.first() ? "initContainers" : "containers", one.index()));
        path.addAll(List.of(more));
        return pod(kind, path.toArray());
    }

    private void work(Thing one) {
        String kind = one.kind();
        Map<String, String> chosen = one.work().chosen();
        if (!chosen.isEmpty() && !Manifest.fits(chosen, one.work().labels())) {
            add(Kind.LABELS, true, one, one.name(), "", pen -> {
                for (Map.Entry<String, String> label : chosen.entrySet()) {
                    pen.put(label.getValue(), "spec", "template", "metadata", "labels", label.getKey());
                }
            }, "spec", "selector", "matchLabels");
        }
        boolean lasts = !kind.equals("Job") && !kind.equals("CronJob");
        for (Container its : one.work().containers()) {
            if (its.image().isEmpty()) {
                add(Kind.NO_IMAGE, true, one, its.name(), "", null, container(kind, its));
                continue;
            }
            ImageName image = ImageName.of(its.image());
            if (image != null && !its.image().contains("@") && (image.tag().isEmpty() || image.tag().equals("latest"))) {
                add(Kind.NO_VERSION, false, one, its.name(), "", null, container(kind, its, "image"));
            }
            if (its.everyRight()) {
                add(Kind.EVERY_RIGHT, true, one, its.name(), "", pen -> pen.set(false, container(kind, its, "securityContext", "privileged")),
                        container(kind, its, "securityContext", "privileged"));
            }
            if (lasts && !its.first() && its.memory() == 0) {
                add(Kind.NO_LIMIT, false, one, its.name(), "", null, container(kind, its, "resources"));
            }
            if (lasts && !its.first() && its.ready().isEmpty() && !its.ports().isEmpty() && !manifest.before(one).isEmpty()) {
                Port port = its.ports().get(0);
                Object to = port.name().isEmpty() ? (Object) port.number() : port.name();
                add(Kind.NO_PROBE, false, one, its.name(), String.valueOf(to),
                        pen -> pen.put(Map.of("tcpSocket", Map.of("port", to)), container(kind, its, "readinessProbe")),
                        container(kind, its, "ports"));
            }
            for (int i = 0; i < its.variables().size(); i++) {
                Variable variable = its.variables().get(i);
                if (variable.value() != null && !variable.value().isEmpty() && Known.secret(variable.name(), variable.value())) {
                    add(Kind.SECRET, false, one, variable.name(), "", null, container(kind, its, "env", i));
                }
            }
        }
        for (Take take : one.work().takes()) {
            if (take.role() == Role.OTHER) {
                add(Kind.MACHINE_FOLDER, false, one, take.name(), "", null, pod(kind, "volumes"));
            } else if (!take.key().isEmpty() && !take.optional()) {
                Thing from = manifest.named(take.role(), take.name(), one);
                Collection<String> keys = from == null ? List.of() : keys(from);
                if (from != null && !keys.isEmpty() && !keys.contains(take.key())) {
                    add(Kind.NO_KEY, true, one, take.key(), take.name(), null, where(one, take));
                }
            }
        }
    }

    /** The variable that takes a value from another object. */
    private static Object[] where(Thing one, Take take) {
        for (Container its : one.work().containers()) {
            for (int i = 0; i < its.variables().size(); i++) {
                if (its.variables().get(i).from().equals(take.name() + " / " + take.key())) {
                    return container(one.kind(), its, "env", i);
                }
            }
        }
        return pod(one.kind());
    }

    /** What a config or a secret holds. */
    public static Collection<String> keys(Thing one) {
        List<String> all = new ArrayList<>();
        for (String place : List.of("data", "stringData", "binaryData")) {
            all.addAll(ManifestRead.map(one.raw().get(place)).keySet());
        }
        return all;
    }

    // Who leads to it

    private void service(Thing one) {
        List<Thing> behind = manifest.behind(one);
        List<Thing> works = manifest.of(Role.WORK).stream().filter(one::near).toList();
        Map<String, String> chosen = one.service().chosen();
        if (!chosen.isEmpty() && behind.isEmpty() && !works.isEmpty()) {
            Thing meant = works.size() == 1 ? works.get(0) : works.stream().filter(its -> its.name().equals(one.name())
                    || Book.near(its.name(), String.join(" ", chosen.values()))).findFirst().orElse(null);
            Map<String, String> labels = meant == null ? Map.of() : meant.work().chosen().isEmpty() ? meant.work().labels() : meant.work().chosen();
            add(Kind.NOBODY, true, one, one.name(), meant == null ? "" : meant.name(),
                    meant == null || labels.isEmpty() ? null : pen -> pen.put(new java.util.TreeMap<>(labels), "spec", "selector"), "spec",
                    "selector");
        }
        for (Way way : one.service().ways()) {
            for (Thing work : behind) {
                target(one, way, work);
            }
        }
    }

    private void target(Thing one, Way way, Thing work) {
        List<Port> ports = work.work().containers().stream().filter(its -> !its.first()).flatMap(its -> its.ports().stream()).toList();
        boolean number = way.target().matches("\\d+");
        boolean there = ports.stream().anyMatch(its -> number ? String.valueOf(its.number()).equals(way.target()) : its.name().equals(way.target()));
        if (there || number && ports.isEmpty()) {
            return;
        }
        Port only = ports.size() == 1 ? ports.get(0) : null;
        Object to = only == null ? "" : only.name().isEmpty() ? (Object) only.number() : only.name();
        add(Kind.NO_TARGET, !number, one, way.target(), String.valueOf(to), only == null ? null : pen ->
                pen.put(to, "spec", "ports", way.index(), "targetPort"),
                "spec", "ports", way.index(), "targetPort");
    }

    private void door(Thing one) {
        for (Rule rule : one.door().rules()) {
            Object[] path = one.kind().equals("Ingress") && rule.at()[0] >= 0
                    ? new Object[]{"spec", "rules", rule.at()[0], "http", "paths", rule.at()[1], "backend", "service"} : new Object[]{"spec"};
            boolean can = path.length > 1 && one.api().equals("networking.k8s.io/v1");
            Thing service = manifest.named(Role.SERVICE, rule.service(), one);
            if (service == null) {
                String meant = manifest.of(Role.SERVICE).stream().map(Thing::name).filter(its -> Book.near(its, rule.service())).findFirst()
                        .orElse("");
                add(Kind.NO_SERVICE, !meant.isEmpty(), one, rule.service(), meant, !can || meant.isEmpty() ? null : pen ->
                        pen.set(meant, with(path, "name")),
                        with(path, "name"));
                continue;
            }
            List<Way> ways = service.service().ways();
            if (!rule.port().isEmpty() && ways.stream().noneMatch(its -> String.valueOf(its.port()).equals(rule.port())
                    || its.name().equals(rule.port()))) {
                Way only = ways.size() == 1 ? ways.get(0) : null;
                add(Kind.NO_PORT, true, one, rule.port(), only == null ? "" : String.valueOf(only.port()),
                        !can || only == null ? null : pen -> pen.put(Map.of("number", only.port()), with(path, "port")), with(path, "port"));
            }
        }
    }

    private static Object[] with(Object[] path, Object more) {
        Object[] all = java.util.Arrays.copyOf(path, path.length + 1);
        all[path.length] = more;
        return all;
    }

    /** The values of a secret are encoded, or written apart: a plain one is refused. */
    private void secret(Thing one) {
        if (!one.kind().equals("Secret")) {
            return;
        }
        Map<String, Object> data = ManifestRead.map(one.raw().get("data"));
        List<String> plain = data.entrySet().stream().filter(its -> !encoded(String.valueOf(its.getValue()))).map(Map.Entry::getKey).toList();
        if (!plain.isEmpty()) {
            add(Kind.NOT_ENCODED, true, one, plain.get(0), "", pen -> {
                for (String key : plain) {
                    String value = String.valueOf(data.get(key));
                    pen.drop(0, "data", key);
                    pen.put(value, "stringData", key);
                }
            }, "data", plain.get(0));
        }
    }

    /** As strict as the cluster is: whole groups of four, and nothing in between but the ends of the lines. */
    static boolean encoded(String value) {
        String its = value.replaceAll("[\\r\\n]", "");
        return its.length() % 4 == 0 && its.matches("[A-Za-z0-9+/]*={0,2}");
    }
}
