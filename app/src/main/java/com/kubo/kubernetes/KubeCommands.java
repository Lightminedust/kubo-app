package com.kubo.kubernetes;

import com.kubo.files.ShellQuote;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The kubectl commands Kubo sends. kubectl itself, k3s's or microk8s's: the first one the server has.
 *
 * <p>Every name in a command is checked against what Kubernetes allows for it, then quoted. The changes are the
 * ordinary ones of a day running a cluster: restart a workload the way a new rollout does, change how many copies
 * it runs, go back to a version it ran, delete a pod so its workload makes a fresh one, start or pause what runs on a
 * timer, take a machine out of the cluster and put it back. Nothing here deletes a workload.
 */
public final class KubeCommands {

    /** A namespace: a DNS label. */
    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9]([-a-z0-9]{0,61}[a-z0-9])?");
    /** A pod or a workload: a DNS subdomain. */
    private static final Pattern NAME = Pattern.compile("[a-z0-9]([-a-z0-9.]{0,251}[a-z0-9])?");
    private static final Set<String> KINDS = Set.of("deployment", "statefulset", "daemonset");
    public static final int MOST_REPLICAS = 50;

    /** What tells a command of this screen from any other. */
    public static final String MARK = "k3s kubectl \"$@\"";

    /** The kubectl this server has, defined once at the start of every command. */
    static final String KUBECTL = "k() { if command -v kubectl >/dev/null 2>&1; then kubectl \"$@\"; "
            + "elif command -v k3s >/dev/null 2>&1; then k3s kubectl \"$@\"; "
            + "elif command -v microk8s >/dev/null 2>&1; then microk8s kubectl \"$@\"; "
            + "else echo 'no kubectl' >&2; return 127; fi; }; ";

    /**
     * Sends an answer compressed when the server can: a cluster of a few hundred pods prints megabytes, read again
     * every few seconds. {@link Kube#unpack} reads both.
     */
    private static final String PACK = "z() { if command -v gzip >/dev/null 2>&1 && command -v base64 >/dev/null 2>&1; "
            + "then gzip -c | base64 | tr -d '\\n'; echo; else cat; fi; }; ";

    private KubeCommands() {
    }

    /** The whole cluster in one round trip: what it runs, what it opens, what it warned about, what is used. */
    public static String read() {
        return KUBECTL + PACK + "echo '@@context'; k config current-context 2>/dev/null; "
                + "echo '@@nodes'; k get nodes -o json 2>&1 | z; "
                + "echo '@@workloads'; k get deployments,statefulsets,daemonsets -A -o json 2>&1 | z; "
                + "echo '@@jobs'; k get cronjobs,jobs -A -o json 2>&1 | z; "
                + "echo '@@pods'; k get pods -A -o json 2>&1 | z; "
                + "echo '@@services'; k get services -A -o json 2>&1 | z; "
                + "echo '@@ingresses'; k get ingresses -A -o json 2>&1 | z; "
                + "echo '@@events'; k get events -A --field-selector type=Warning -o json 2>&1 | z; "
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

    /** The versions a deployment ran and that the cluster still keeps. */
    public static String versions(String namespace) {
        return KUBECTL + PACK + "k -n " + ns(namespace) + " get replicasets -o json 2>&1 | z";
    }

    /** Puts a deployment back to one of the versions it ran. */
    public static String goBack(String namespace, String name, int revision) {
        if (revision < 1) {
            throw new IllegalArgumentException("Not a version: " + revision);
        }
        return KUBECTL + "k -n " + ns(namespace) + " rollout undo " + ShellQuote.quote("deployment/" + name(name))
                + " --to-revision=" + revision + " 2>&1";
    }

    private static final Pattern CONTAINER = Pattern.compile("[a-z0-9]([-a-z0-9]{0,61}[a-z0-9])?");

    /** Gives one container more or less memory: what it asks, and the most it may take, in megabytes. */
    public static String memory(String namespace, String kind, String name, String container, long asked, long most) {
        if (container == null || !CONTAINER.matcher(container).matches()) {
            throw new IllegalArgumentException("Not a container name: " + container);
        }
        if (asked < 0 || most < 0 || asked == 0 && most == 0 || most > 0 && asked > most) {
            throw new IllegalArgumentException("Not an amount of memory: " + asked + " / " + most);
        }
        return KUBECTL + "k -n " + ns(namespace) + " set resources " + ShellQuote.quote(kind(kind) + "/" + name(name))
                + " -c " + ShellQuote.quote(container) + (asked > 0 ? " --requests=memory=" + asked + "Mi" : "")
                + (most > 0 ? " --limits=memory=" + most + "Mi" : "") + " 2>&1";
    }

    /** Starts what a timer runs, now, without touching the timer. */
    public static String runNow(String namespace, String timer, long moment) {
        String job = name(timer);
        job = (job.length() > 40 ? job.substring(0, 40).replaceAll("[-.]+$", "") : job) + "-" + moment;
        return KUBECTL + "k -n " + ns(namespace) + " create job " + ShellQuote.quote(name(job)) + " --from="
                + ShellQuote.quote("cronjob/" + timer) + " 2>&1";
    }

    /** Stops a timer, or lets it run again. */
    public static String pause(String namespace, String timer, boolean paused) {
        return KUBECTL + "k -n " + ns(namespace) + " patch cronjob " + ShellQuote.quote(name(timer))
                + " -p '{\"spec\":{\"suspend\":" + paused + "}}' 2>&1";
    }

    /** No new pod is placed on this machine, or pods may be again. */
    public static String close(String node, boolean closed) {
        return KUBECTL + "k " + (closed ? "cordon" : "uncordon") + " " + ShellQuote.quote(name(node)) + " 2>&1";
    }

    /** Closes a machine and moves its pods to the others, a few at a time as their budgets allow. */
    public static String empty(String node) {
        return KUBECTL + "k drain " + ShellQuote.quote(name(node))
                + " --ignore-daemonsets --delete-emptydir-data --timeout=100s 2>&1";
    }

    /** How many pods the logs of one workload are read from at once. */
    public static final int MOST_LOGS = 8;

    /**
     * What these pods wrote, every container's, each line with its time.
     *
     * @param previous what they wrote before they last ended, which is where the reason of a crash is
     * @param since    only what came after this moment, or null for the last lines
     */
    public static String logs(String namespace, List<String> pods, boolean previous, Instant since) {
        if (pods.isEmpty() || pods.size() > MOST_LOGS) {
            throw new IllegalArgumentException("Between 1 and " + MOST_LOGS + " pods");
        }
        String asked = " --all-containers=true --prefix=true --timestamps=true" + (previous ? " --previous=true" : "")
                + (since == null ? " --tail=" + (pods.size() == 1 ? 500 : 200) : " --since-time="
                + ShellQuote.quote(since.toString()) + " --tail=2000");
        StringBuilder names = new StringBuilder();
        pods.forEach(pod -> names.append(' ').append(ShellQuote.quote(name(pod))));
        return KUBECTL + "for p in" + names + "; do k -n " + ns(namespace) + " logs \"$p\"" + asked
                + " 2>&1 | tail -c 300000; done";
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
