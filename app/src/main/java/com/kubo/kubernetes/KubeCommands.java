package com.kubo.kubernetes;

import com.kubo.files.ShellQuote;

import java.util.Set;
import java.util.regex.Pattern;

/**
 * The kubectl commands Kubo sends. kubectl itself, k3s's or microk8s's: the first one the server has.
 *
 * <p>Every name in a command is checked against what Kubernetes allows for it, then quoted. The changes are the
 * ordinary ones of a day running a cluster: restart a workload the way a new rollout does, change how many copies
 * it runs, delete a pod so its workload makes a fresh one. Nothing here deletes a workload.
 */
public final class KubeCommands {

    /** A namespace: a DNS label. */
    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9]([-a-z0-9]{0,61}[a-z0-9])?");
    /** A pod or a workload: a DNS subdomain. */
    private static final Pattern NAME = Pattern.compile("[a-z0-9]([-a-z0-9.]{0,251}[a-z0-9])?");
    private static final Set<String> KINDS = Set.of("deployment", "statefulset", "daemonset");
    public static final int MOST_REPLICAS = 50;

    /** The kubectl this server has, defined once at the start of every command. */
    static final String KUBECTL = "k() { if command -v kubectl >/dev/null 2>&1; then kubectl \"$@\"; "
            + "elif command -v k3s >/dev/null 2>&1; then k3s kubectl \"$@\"; "
            + "elif command -v microk8s >/dev/null 2>&1; then microk8s kubectl \"$@\"; "
            + "else echo 'no kubectl' >&2; return 127; fi; }; ";

    private KubeCommands() {
    }

    /** Whether a cluster tool is here at all. */
    public static final String DETECT = "command -v kubectl k3s microk8s 2>/dev/null; true";

    /** The whole cluster in one round trip: its nodes, workloads, pods, services, and what they use. */
    public static String read() {
        return KUBECTL + "echo '@@context'; k config current-context 2>/dev/null; "
                + "echo '@@nodes'; k get nodes -o json 2>&1; "
                + "echo '@@workloads'; k get deployments,statefulsets,daemonsets -A -o json 2>&1; "
                + "echo '@@pods'; k get pods -A -o json 2>&1; "
                + "echo '@@services'; k get services -A -o json 2>&1; "
                + "echo '@@top-nodes'; k top nodes --no-headers 2>/dev/null; "
                + "echo '@@top-pods'; k top pods -A --no-headers 2>/dev/null; "
                + "echo '@@end'; true";
    }

    /** Restarts every pod of a workload, one after the other, the way a new rollout would. */
    public static String restart(String namespace, String kind, String name) {
        return KUBECTL + "k -n " + ns(namespace) + " rollout restart " + ShellQuote.quote(kind(kind) + "/"
                + name(name)) + " 2>&1";
    }

    /** Asks a deployment or a statefulset to run this many copies. */
    public static String scale(String namespace, String kind, String name, int replicas) {
        if (replicas < 0 || replicas > MOST_REPLICAS) {
            throw new IllegalArgumentException("Between 0 and " + MOST_REPLICAS + " copies");
        }
        if (kind(kind).equals("daemonset")) {
            throw new IllegalArgumentException("A daemonset runs one copy per node; it cannot be scaled");
        }
        return KUBECTL + "k -n " + ns(namespace) + " scale " + ShellQuote.quote(kind + "/" + name(name))
                + " --replicas=" + replicas + " 2>&1";
    }

    /** Deletes one pod; its workload makes a new one. */
    public static String deletePod(String namespace, String pod) {
        return KUBECTL + "k -n " + ns(namespace) + " delete pod " + ShellQuote.quote(name(pod)) + " --wait=false 2>&1";
    }

    /** The last lines a pod wrote, every container's. */
    public static String logs(String namespace, String pod) {
        return KUBECTL + "k -n " + ns(namespace) + " logs " + ShellQuote.quote(name(pod))
                + " --all-containers=true --prefix=true --tail=200 2>&1 | tail -c 300000";
    }

    static String ns(String namespace) {
        if (namespace == null || !NAMESPACE.matcher(namespace).matches()) {
            throw new IllegalArgumentException("Not a namespace: " + namespace);
        }
        return ShellQuote.quote(namespace);
    }

    static String name(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Not a Kubernetes name: " + name);
        }
        return name;
    }

    static String kind(String kind) {
        if (kind == null || !KINDS.contains(kind)) {
            throw new IllegalArgumentException("Not a workload kind Kubo acts on: " + kind);
        }
        return kind;
    }
}
