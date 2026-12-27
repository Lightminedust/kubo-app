package com.kubo.kubernetes;

import java.util.ArrayList;
import java.util.List;

/**
 * Where a key of an object stands in what is known of Kubernetes. The same things are written at other depths by the kind of the object:
 * a container is the same one under a Deployment and under a CronJob.
 */
final class ManifestPlaces {

    private ManifestPlaces() {
    }

    /** Where the pods of an object are told, null for one that has none. */
    private static List<String> pods(String kind) {
        return switch (kind) {
            case "Pod" -> List.of("spec");
            case "CronJob" -> List.of("spec", "jobTemplate", "spec", "template", "spec");
            case "Deployment", "StatefulSet", "DaemonSet", "ReplicaSet", "Job" -> List.of("spec", "template", "spec");
            default -> null;
        };
    }

    /** @param path the keys over a place, {@code []} for one thing of a list */
    static List<String> of(String kind, List<String> path) {
        if (path.isEmpty()) {
            return switch (kind) {
                case "ConfigMap" -> List.of("values");
                case "Secret" -> List.of("secret");
                case "Role", "ClusterRole", "RoleBinding", "ClusterRoleBinding" -> List.of("rights");
                default -> path;
            };
        }
        if (path.size() == 1 && !path.get(0).equals("spec") && !path.get(0).equals("metadata")) {
            // A key at the top is one of those its kind has there.
            List<String> top = new ArrayList<>(of(kind, List.of()));
            top.addAll(path);
            return top;
        }
        if (path.get(0).equals("metadata")) {
            return path;
        }
        List<String> pods = pods(kind);
        if (pods != null && begins(path, pods)) {
            return pod(path.subList(pods.size(), path.size()));
        }
        if (pods != null && pods.size() > 1) {
            // The template itself, over the pods.
            List<String> template = pods.subList(0, pods.size() - 1);
            if (path.equals(template)) {
                return List.of("template");
            }
            if (begins(path, template)) {
                List<String> rest = path.subList(template.size(), path.size());
                return rest.get(0).equals("metadata") ? List.copyOf(rest) : with("template", rest);
            }
        }
        if (kind.equals("Job")) {
            return selector(with("job", path.subList(1, path.size())));
        }
        if (kind.equals("CronJob") && begins(path, List.of("spec", "jobTemplate", "spec"))) {
            return selector(with("job", path.subList(3, path.size())));
        }
        if (kind.equals("PersistentVolumeClaim")) {
            return selector(with("claim", path.subList(1, path.size())));
        }
        if (kind.equals("StatefulSet") && begins(path, List.of("spec", "volumeClaimTemplates", "[]")) && path.size() > 3) {
            List<String> rest = path.subList(3, path.size());
            return rest.get(0).equals("metadata") ? List.copyOf(rest) : rest.get(0).equals("spec") ? with("claim", rest.subList(1, rest.size()))
                    : path;
        }
        int backend = Math.max(path.indexOf("backend"), path.indexOf("defaultBackend"));
        if (kind.equals("Ingress") && backend > 0) {
            return with("backend", path.subList(backend + 1, path.size()));
        }
        List<String> all = new ArrayList<>(List.of(kind.isEmpty() ? "?" : kind));
        all.addAll(path);
        return selector(all);
    }

    /** What a key is, where the key itself is the last of the path: what it holds is told elsewhere. */
    static List<String> key(String kind, List<String> path) {
        if (path.isEmpty()) {
            return path;
        }
        List<String> over = new ArrayList<>(of(kind, path.subList(0, path.size() - 1)));
        over.add(path.get(path.size() - 1));
        return over;
    }

    private static List<String> pod(List<String> rest) {
        if (rest.size() > 1 && (rest.get(0).equals("containers") || rest.get(0).equals("initContainers")) && rest.get(1).equals("[]")) {
            List<String> its = rest.subList(2, rest.size());
            if (its.size() > 1 && its.get(0).equals("resources") && (its.get(1).equals("limits") || its.get(1).equals("requests"))) {
                return with("limits", its.subList(2, its.size()));
            }
            if (!its.isEmpty() && List.of("readinessProbe", "livenessProbe", "startupProbe").contains(its.get(0))) {
                return with("probe", its.subList(1, its.size()));
            }
            return with("container", its);
        }
        return with("pod", rest);
    }

    /** What chooses pods by their labels is written the same everywhere, but in a service, which has the labels alone. */
    private static List<String> selector(List<String> path) {
        int at = Math.max(path.indexOf("podSelector"), path.get(0).equals("Service") ? -1 : path.indexOf("selector"));
        return at > 0 ? with("selector", path.subList(at + 1, path.size())) : path;
    }

    private static List<String> with(String place, List<String> rest) {
        List<String> all = new ArrayList<>(List.of(place));
        all.addAll(rest);
        return all;
    }

    private static boolean begins(List<String> path, List<String> with) {
        return path.size() >= with.size() && path.subList(0, with.size()).equals(with);
    }
}
