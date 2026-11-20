package com.kubo.kubernetes;

import com.kubo.command.CommandEntry;
import com.kubo.command.RemoteRunner;

import java.time.Duration;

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

    private final RemoteRunner runner;
    private boolean asRoot;

    public KubeService(RemoteRunner runner) {
        this.runner = runner;
    }

    /** True when kubectl, k3s or microk8s is on the server. */
    public boolean present() {
        return !runner.run(KubeCommands.DETECT, READ).output().isBlank();
    }

    /** True when the cluster refused this account and root would be the way in. */
    public boolean needsRoot() {
        return lastRefused && !runner.elevated();
    }

    private boolean lastRefused;

    public Kube.Cluster read() {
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
            throw new IllegalStateException(problem.isEmpty() ? "the cluster did not answer" : problem);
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

    public String logs(Kube.Pod pod) {
        CommandEntry entry = run(KubeCommands.logs(pod.namespace(), pod.name()), READ);
        if (!entry.ran()) {
            throw new IllegalStateException("the server did not answer");
        }
        return entry.output();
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
        CommandEntry entry = root ? runner.asRoot(command, timeout) : runner.run(command, timeout);
        if (!entry.ran()) {
            throw new IllegalStateException("the server did not answer");
        }
        return entry;
    }
}
