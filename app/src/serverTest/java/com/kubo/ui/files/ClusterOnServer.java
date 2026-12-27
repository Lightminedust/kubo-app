package com.kubo.ui.files;

import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.note;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.kubernetes.Kube;
import com.kubo.kubernetes.KubeCommands;
import com.kubo.kubernetes.KubeLog;
import com.kubo.kubernetes.KubeService;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * A real k3s cluster of two machines reached through kubectl on a server, where only root may ask it: read with and
 * without root, each thing that does not run told apart from the others, logs, copies, memory changed and put back,
 * a timer run and paused, a machine emptied and opened again.
 *
 * <p>Run with {@code gradlew clusterTest}, which needs Docker. The lab is started by {@link DataLab}.
 */
public final class ClusterOnServer {

    private static KubeService service;

    private ClusterOnServer() {
    }

    public static void main(String[] args) throws Exception {
        ScreenDriver.reportInto(Path.of(args[0]));
        DataLab lab = new DataLab(Path.of(args[1]));
        try {
            lab.cluster();
            try (SshConnection connection = SshConnection.open(new SshTarget("deploy", "127.0.0.1", DataLab.PORT),
                    new SshCredentials.Password(DataLab.PASSWORD.toCharArray()), hostKey -> true)) {
                CommandService commands = new CommandService();
                RootSession root = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
                RemoteRunner runner = new RemoteRunner(connection, commands, root, CommandService.Origin.KUBERNETES);
                service = new KubeService(runner);
                check("kubectl is found", connection.exec("command -v kubectl >/dev/null 2>&1").success());
                step("without root", ClusterOnServer::refused);
                root.privilege().setPassword(DataLab.PASSWORD.toCharArray());
                step("read", () -> read(runner, Path.of(args[0])));
                step("why each one does not run", ClusterOnServer::causes);
                step("logs", ClusterOnServer::logs);
                step("copies", ClusterOnServer::copies);
                step("memory and versions", ClusterOnServer::memory);
                step("a timer", ClusterOnServer::timer);
                step("a pod replaced", ClusterOnServer::replaced);
                step("a machine emptied", ClusterOnServer::emptied);
            }
        } catch (Throwable why) {
            broke(why);
        } finally {
            if (!Boolean.getBoolean("kubo.keepServers")) {
                lab.down();
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.exit(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void step(String name, Runnable part) {
        note("== " + name);
        try {
            part.run();
        } catch (RuntimeException why) {
            broke(why);
        }
    }

    private static void refused() {
        String said = "";
        try {
            service.read();
        } catch (IllegalStateException why) {
            said = why.getMessage();
        }
        check("the account alone is refused: " + said, !said.isEmpty());
        check("root is what is missing", service.needsRoot());
    }

    private static void read(RemoteRunner runner, Path report) {
        long before = System.nanoTime();
        Kube.Cluster cluster = service.read();
        note("read in " + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - before) + " ms");
        CommandEntry raw = runner.asRoot(KubeCommands.read(), Duration.ofSeconds(30));
        note(raw.output().length() + " characters sent");
        try {
            Files.writeString(report.resolve("cluster.txt"), raw.output());
        } catch (java.io.IOException unwritten) {
            broke(unwritten);
        }
        check("two machines, ready", cluster.nodes().size() == 2 && cluster.nodes().stream().allMatch(Kube.Node::ready));
        Kube.Node a = nodeA(cluster);
        note(a.toString());
        check("node-a leads", a.roles().contains("control-plane"));
        check("what it has is read", a.cpu() >= 1000 && a.memory() > 1L << 30 && a.most() > 10);
        // A cluster that has just started has measured nothing yet: Kubernetes takes about a minute to.
        Kube.Node measured = nodeA(until("node-a measured", one -> one.metrics() && nodeA(one).memoryShare() > 0, 120));
        check("what it uses is measured: " + measured.memoryShare(), measured.memoryShare() > 0
                && measured.memoryShare() < 1 && measured.cpuShare() >= 0);
        check("nothing is refused to root: " + cluster.refused(), cluster.refused().isEmpty());
        List<Kube.Strand> strands = cluster.strands();
        note(strands.stream().map(one -> one.workload().key() + " " + one.health()).toList().toString());
        check("kubernetes' own namespace is last", Kube.system(strands.get(strands.size() - 1).workload().namespace())
                && !Kube.system(strands.get(0).workload().namespace()));
        check("every pod has its place", strands.stream().mapToInt(one -> one.pods().size()).sum()
                == cluster.pods().size());
        Kube.Strand api = strand(cluster, "shop-api");
        check("the address of shop-api: " + cluster.addresses(api.workload()), cluster.addresses(api.workload())
                .stream().anyMatch(one -> one.host().equals("shop.example.com") && one.tls()));
        check("redis is reached from inside", cluster.serving(strand(cluster, "redis").workload()).size() == 1);
        check("a finished job is done", strand(cluster, "import-prices").health() == Kube.Health.RUNNING
                && strand(cluster, "import-prices").pods().stream().allMatch(one -> one.health() == Kube.Health.DONE));
        check("the cluster warned: " + cluster.events().size(), !cluster.events().isEmpty()
                && cluster.events().get(0).last() != null);
    }

    private static Kube.Node nodeA(Kube.Cluster cluster) {
        return cluster.nodes().stream().filter(one -> one.name().equals("node-a")).findFirst().orElseThrow();
    }

    private static void causes() {
        Kube.Cluster cluster = until("the crashes seen", one -> pod(one, "reports").cause() == Kube.Cause.OUT_OF_MEMORY
                && pod(one, "worker").cause() == Kube.Cause.EXITS, 90);
        for (String name : List.of("worker", "reports", "search", "grafana")) {
            Kube.Pod pod = pod(cluster, name);
            note(name + ": " + pod.cause() + "  " + pod.reason() + "  " + pod.message() + "  " + pod.last());
        }
        check("worker stops by itself", pod(cluster, "worker").cause() == Kube.Cause.EXITS
                && pod(cluster, "worker").last().code() > 0);
        check("reports ran out of memory", pod(cluster, "reports").cause() == Kube.Cause.OUT_OF_MEMORY
                && pod(cluster, "reports").last().container().equals("reports"));
        check("search finds no room", pod(cluster, "search").cause() == Kube.Cause.NO_MEMORY);
        check("what search asks is more than any machine has", pod(cluster, "search").share().memory()
                > cluster.mostFree() && cluster.mostFree() > 0);
        check("grafana has no image", pod(cluster, "grafana").cause() == Kube.Cause.NO_IMAGE);
    }

    private static void logs() {
        Kube.Cluster cluster = service.read();
        Kube.Pod worker = pod(cluster, "worker");
        List<KubeLog.Line> before = service.logs("shop", List.of(worker.name()), true, null);
        // It ends every few seconds at first: between two runs, Kubernetes has thrown away what the last one wrote.
        for (int tries = 0; tries < 20 && (before.isEmpty() || before.get(0).when() == null); tries++) {
            sleep(1_500);
            before = service.logs("shop", List.of(worker.name()), true, null);
        }
        note(before.toString());
        check("what worker wrote before it ended", !before.isEmpty() && before.get(0).pod().equals(worker.name())
                && before.get(0).when() != null);
        List<String> pods = strand(cluster, "shop-api").pods().stream().map(Kube.Pod::name).toList();
        List<KubeLog.Line> all = service.logs("shop", pods, false, null);
        note(all.size() + " lines of " + pods.size() + " pods");
        boolean sorted = true;
        for (int i = 1; i < all.size(); i++) {
            sorted &= all.get(i).when() == null || all.get(i - 1).when() == null
                    || !all.get(i).when().isBefore(all.get(i - 1).when());
        }
        check("the logs of several pods are in the order of time", sorted && all.stream().map(KubeLog.Line::pod)
                .distinct().count() == pods.size());
        Instant last = all.get(all.size() - 1).when();
        check("asked again, nothing comes twice", service.logs("shop", pods, false, last).stream()
                .noneMatch(one -> one.when() != null && !one.when().isAfter(last)));
    }

    private static void copies() {
        Kube.Workload web = strand(service.read(), "shop-web").workload();
        done("three copies asked for", () -> service.scale(web, 3));
        until("three run", one -> strand(one, "shop-web").workload().ready() == 3, 40);
        done("two again", () -> service.scale(web, 2));
        until("two run", one -> strand(one, "shop-web").workload().desired() == 2
                && strand(one, "shop-web").pods().stream().filter(pod -> !pod.leaving()).count() == 2, 40);
        done("a restart", () -> service.restart(web));
        until("new ones answer", one -> strand(one, "shop-web").workload().healthy(), 60);
    }

    private static void memory() {
        Kube.Workload reports = strand(service.read(), "reports").workload();
        long limit = reports.share().memoryLimit();
        done("reports may take 40 MB", () -> service.memory(reports, "reports", 0, 40));
        Kube.Cluster now = until("the cluster keeps it", one -> strand(one, "reports").workload().share().memoryLimit()
                == 40L << 20, 20);
        check("what it asks is left as it was", strand(now, "reports").workload().share().memory()
                == reports.share().memory());
        List<Kube.Version> versions = service.versions(strand(now, "reports").workload());
        note(versions.toString());
        check("both versions are kept, the new one in place", versions.size() >= 2 && versions.get(0).current()
                && versions.get(0).revision() > versions.get(1).revision());
        done("back to the one before", () -> service.goBack(reports, versions.get(1).revision()));
        until("its memory is what it was", one -> strand(one, "reports").workload().share().memoryLimit() == limit, 20);
        CommandEntry wrong = service.memory(new Kube.Workload("deployment", "shop", "nothing-here", 1, 1, 1, List.of(),
                null, java.util.Map.of(), true, 1, null), "x", 0, 64);
        check("a refusal is told: " + Kube.problem(wrong.output()), !wrong.success()
                && !Kube.problem(wrong.output()).isEmpty());
    }

    private static void timer() {
        Kube.Workload timer = strand(service.read(), "nightly-report").workload();
        note(timer.toString());
        check("its hour is read", timer.timer() && timer.run().schedule().equals("0 3 * * *"));
        done("run now", () -> service.runNow(timer));
        Kube.Cluster ran = until("its run is over", one -> strand(one, "nightly-report").pods().stream()
                .anyMatch(pod -> pod.health() == Kube.Health.DONE), 40);
        check("its run is under it, not apart", ran.strands().stream().noneMatch(one -> one.workload().name()
                .startsWith("nightly-report-")));
        done("paused", () -> service.pause(timer, true));
        until("it says so", one -> strand(one, "nightly-report").stopped(), 15);
        done("on time again", () -> service.pause(timer, false));
    }

    private static void replaced() {
        Kube.Pod old = strand(service.read(), "shop-api").pods().get(0);
        done("one pod of shop-api replaced", () -> service.deletePod(old));
        until("another in its place", one -> strand(one, "shop-api").workload().healthy() && one.pods().stream()
                .noneMatch(pod -> pod.name().equals(old.name())), 60);
    }

    private static void emptied() {
        Kube.Node b = service.read().nodes().stream().filter(one -> one.name().equals("node-b")).findFirst()
                .orElseThrow();
        done("node-b emptied", () -> service.empty(b));
        Kube.Cluster now = service.read();
        Kube.Node after = now.nodes().stream().filter(one -> one.name().equals("node-b")).findFirst().orElseThrow();
        check("it is closed", after.closed());
        check("only what belongs to every machine stays: " + now.on(after).stream().map(Kube.Pod::owner).toList(),
                now.on(after).stream().filter(one -> !one.leaving() && one.health() != Kube.Health.DONE)
                        .allMatch(one -> one.owner().startsWith("daemonset/")));
        done("opened again", () -> service.close(b, false));
        until("it takes pods again", one -> one.nodes().stream().noneMatch(Kube.Node::closed), 15);
        until("shop-api answers in full", one -> strand(one, "shop-api").workload().healthy(), 60);
    }

    // Pieces

    private static Kube.Strand strand(Kube.Cluster cluster, String name) {
        return cluster.strands().stream().filter(one -> one.workload().name().equals(name)).findFirst()
                .orElseThrow(() -> new IllegalStateException("no " + name));
    }

    /** The latest pod of a workload that has one. */
    private static Kube.Pod pod(Kube.Cluster cluster, String name) {
        return strand(cluster, name).pods().stream().filter(one -> !one.leaving())
                .max(java.util.Comparator.comparing(Kube.Pod::created)).orElseThrow();
    }

    private static void done(String what, Supplier<CommandEntry> act) {
        CommandEntry entry = act.get();
        String said = entry.output().strip();
        check(what + ": " + said.lines().reduce((first, second) -> second).orElse(""), entry.success());
    }

    private static Kube.Cluster until(String what, Predicate<Kube.Cluster> true_, int seconds) {
        long start = System.nanoTime();
        Kube.Cluster last = null;
        while (System.nanoTime() - start < seconds * 1_000_000_000L) {
            last = service.read();
            boolean good;
            try {
                good = true_.test(last);
            } catch (RuntimeException notYet) {
                good = false;
            }
            if (good) {
                check(what, true);
                return last;
            }
            sleep(700);
        }
        check(what + ", not after " + seconds + " s", false);
        return last;
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException stop) {
            throw new IllegalStateException(stop);
        }
    }
}
