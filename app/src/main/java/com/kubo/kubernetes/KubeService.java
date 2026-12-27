package com.kubo.kubernetes;

import com.kubo.command.CommandEntry;
import com.kubo.command.OnlyReading;
import com.kubo.command.RemoteRunner;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * A Kubernetes cluster as kubectl on the server sees it.
 *
 * <p>kubectl is asked as the signed in account first. When that account has no access to the cluster, as with
 * k3s whose settings only root can read, and root is on, it is asked as root from then on. Methods block: call them
 * off the UI thread.
 */
public final class KubeService {

    private static final Duration READ = Duration.ofSeconds(45);
    private static final Duration ACT = Duration.ofSeconds(60);
    private static final Duration EMPTY = Duration.ofSeconds(115);

    private final RemoteRunner runner;
    private volatile boolean asRoot;
    private volatile boolean lastRefused;

    public KubeService(RemoteRunner runner) {
        this.runner = runner;
    }

    /** True when the cluster refused this account and root would be the way in. */
    public boolean needsRoot() {
        return lastRefused && !runner.elevated();
    }

    public Kube.Cluster read() {
        return OnlyReading.of(() -> readNow());
    }

    private Kube.Cluster readNow() {
        CommandEntry entry = run(KubeCommands.read(), READ);
        Kube.Cluster cluster = Kube.parse(entry.output());
        boolean answered = !cluster.nodes().isEmpty() || !cluster.pods().isEmpty();
        if (!answered && !asRoot && runner.elevated()) {
            asRoot = true;
            entry = run(KubeCommands.read(), READ);
            cluster = Kube.parse(entry.output());
            answered = !cluster.nodes().isEmpty() || !cluster.pods().isEmpty();
        }
        lastRefused = !answered && !asRoot;
        if (!answered) {
            String problem = Kube.problem(entry.output() + "\n" + entry.error());
            throw new IllegalStateException(problem.isEmpty() ? com.kubo.i18n.Words.t("the cluster did not answer")
                    : problem);
        }
        return cluster;
    }

    public CommandEntry restart(Kube.Workload workload) {
        return run(KubeCommands.restart(workload.namespace(), workload.kind(), workload.name()), ACT);
    }

    public CommandEntry scale(Kube.Workload workload, int replicas) {
        return run(KubeCommands.scale(workload.namespace(), workload.kind(), workload.name(), replicas), ACT);
    }

    public CommandEntry deletePod(Kube.Pod pod) {
        return run(KubeCommands.deletePod(pod.namespace(), pod.name()), ACT);
    }

    /** The versions this deployment can go back to, with the one it runs. */
    public List<Kube.Version> versions(Kube.Workload workload) {
        return OnlyReading.of(() -> versionsNow(workload));
    }

    private List<Kube.Version> versionsNow(Kube.Workload workload) {
        CommandEntry entry = run(KubeCommands.versions(workload.namespace()), READ);
        List<Kube.Version> versions = Kube.versions(entry.output(), workload.name());
        if (versions.isEmpty()) {
            String problem = Kube.problem(entry.output() + "\n" + entry.error());
            if (!problem.isEmpty()) {
                throw new IllegalStateException(problem);
            }
        }
        return versions;
    }

    public CommandEntry goBack(Kube.Workload workload, int revision) {
        return run(KubeCommands.goBack(workload.namespace(), workload.name(), revision), ACT);
    }

    /** @param asked megabytes it asks, 0 to leave that as it is; {@code most} the same for its limit */
    public CommandEntry memory(Kube.Workload workload, String container, long asked, long most) {
        return run(KubeCommands.memory(workload.namespace(), workload.kind(), workload.name(), container, asked,
                most), ACT);
    }

    public CommandEntry runNow(Kube.Workload timer) {
        return run(KubeCommands.runNow(timer.namespace(), timer.name(), Instant.now().getEpochSecond()), ACT);
    }

    public CommandEntry pause(Kube.Workload timer, boolean paused) {
        return run(KubeCommands.pause(timer.namespace(), timer.name(), paused), ACT);
    }

    public CommandEntry close(Kube.Node node, boolean closed) {
        return run(KubeCommands.close(node.name(), closed), ACT);
    }

    public CommandEntry empty(Kube.Node node) {
        return run(KubeCommands.empty(node.name()), EMPTY);
    }

    /** What these pods of one namespace wrote, in the order it was written. */
    public List<KubeLog.Line> logs(String namespace, List<String> pods, boolean previous, Instant since) {
        return OnlyReading.of(() -> logsNow(namespace, pods, previous, since));
    }

    private List<KubeLog.Line> logsNow(String namespace, List<String> pods, boolean previous, Instant since) {
        CommandEntry entry = run(KubeCommands.logs(namespace, pods, previous, since), READ);
        return KubeLog.parse(entry.output(), since);
    }

    public CommandEntry verify(com.kubo.privilege.Privilege.Command command) {
        return runner.verify(command);
    }

    /** Root was turned off: ask as the account again. */
    public void forgetRoot() {
        asRoot = false;
    }

    private CommandEntry run(String command, Duration timeout) {
        boolean root = asRoot && runner.elevated();
        return (root ? runner.asRoot(command, timeout) : runner.run(command, timeout)).answered();
    }
}
