package com.kubo.ui;

import com.kubo.KuboApp;
import com.kubo.databases.Db;
import com.kubo.kubernetes.Kube;
import com.kubo.machines.Vm;
import com.kubo.ui.databases.DatabaseScope;
import com.kubo.ui.kubernetes.KubeScope;
import com.kubo.ui.machines.MachinesScope;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Parent;
import javafx.scene.Scene;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

/** Offline renders of the databases, Kubernetes and virtual machines screens, with made up servers. */
public final class ServersPreview {

    private static final Instant NOW = Instant.now();
    private static final long MB = 1024L * 1024;
    private static final long GB = MB * 1024;

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.startup(() -> {
            try {
                DatabaseScope databases = new DatabaseScope(null, () -> { }, "deploy@production");
                Db.Instance postgres = new Db.Instance(Db.Engine.POSTGRES, "");
                databases.showForPreview(List.of(postgres, new Db.Instance(Db.Engine.MYSQL, "wordpress-db")),
                        postgres, overview(), "shop", tables());
                snap(output, "databases", databases);
                DatabaseScope none = new DatabaseScope(null, () -> { }, "deploy@production");
                none.showEmptyForPreview();
                snap(output, "databases-empty", none);
                DatabaseScope opening = new DatabaseScope(null, () -> { }, "deploy@production");
                opening.journalForPreview("deploy@production", "the postgres and mysql servers, their sizes, "
                        + "who is connected", com.kubo.ui.databases.DatabasesWindow::words, List.of(
                        new com.kubo.command.CommandEntry(java.time.Instant.now(), com.kubo.databases.DbCommands.DETECT,
                                false, 0, "", "", java.time.Duration.ofMillis(184))));
                snap(output, "databases-opening", opening);

                KubeScope kube = new KubeScope(null, () -> { }, "deploy@production");
                kube.showForPreview(cluster(), "shop-api", null, null);
                snap(output, "kubernetes", kube);
                KubeScope logs = new KubeScope(null, () -> { }, "deploy@production");
                logs.showForPreview(cluster(), null, "worker-6b9d7c5f4-x2kqp", LOGS);
                snap(output, "kubernetes-pod", logs);

                MachinesScope machines = new MachinesScope(null, "root@pve1");
                machines.showForPreview(List.of(Vm.Platform.PROXMOX), proxmox(), "104");
                snap(output, "machines", machines);
                MachinesScope missing = new MachinesScope(null, "deploy@production");
                missing.showMissingForPreview();
                snap(output, "machines-empty", missing);
            } catch (Throwable exception) {
                failure.set(exception);
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
        if (failure.get() != null) {
            throw new IllegalStateException("Servers preview failed", failure.get());
        }
    }

    private static void snap(Path output, String name, Parent root) throws Exception {
        Scene scene = new Scene(root, 1440, 880);
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        root.applyCss();
        root.layout();
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png",
                output.resolve(name + ".png").toFile());
    }

    private static Db.Overview overview() {
        return new Db.Overview("16.4", 86_400L * 23 + 3600 * 5, 100,
                List.of(new Db.Database("shop", 18 * GB / 10 * 10 / 10, -1, 9, false),
                        new Db.Database("analytics", 6 * GB, -1, 2, false),
                        new Db.Database("auth", 412 * MB, -1, 4, false),
                        new Db.Database("postgres", 9 * MB, -1, 1, true)),
                List.of(new Db.Session(48211, "shop", "shop", "10.0.0.12", "active", 38,
                                "SELECT o.id, o.total, c.email FROM orders o JOIN customers c ON c.id = o.customer_id "
                                        + "WHERE o.created_at > now() - interval '30 days' ORDER BY o.total DESC"),
                        new Db.Session(48190, "shop", "shop", "10.0.0.12", "idle in transaction", 412,
                                "UPDATE carts SET touched_at = now() WHERE id = $1"),
                        new Db.Session(48244, "auth", "auth", "local", "active", 2,
                                "SELECT * FROM sessions WHERE token = $1"),
                        new Db.Session(48102, "analytics", "analytics", "10.0.0.31", "idle", 1830, ""),
                        new Db.Session(48103, "shop", "shop", "10.0.0.12", "idle", 95, ""),
                        new Db.Session(48104, "shop", "shop", "10.0.0.13", "idle", 64, ""),
                        new Db.Session(48105, "auth", "auth", "local", "idle", 12, "")),
                List.of(new Db.Slow(12_430, 3_420_000, 275.2, "SELECT o.id, o.total, c.email FROM orders o JOIN "
                                + "customers c ON c.id = o.customer_id WHERE o.created_at > now() - interval $1"),
                        new Db.Slow(980_112, 1_204_000, 1.2, "SELECT * FROM products WHERE slug = $1"),
                        new Db.Slow(3_204, 640_000, 199.8, "UPDATE stock SET quantity = quantity - $1 WHERE "
                                + "product_id = $2"),
                        new Db.Slow(41, 220_000, 5365.9, "REFRESH MATERIALIZED VIEW daily_sales"),
                        new Db.Slow(220_400, 98_000, 0.4, "SELECT * FROM sessions WHERE token = $1")),
                true);
    }

    private static List<Db.Table> tables() {
        return List.of(new Db.Table("public", "order_lines", 7 * GB / 10 * 10, 41_200_000),
                new Db.Table("public", "orders", 3 * GB, 8_400_000),
                new Db.Table("public", "events", 2 * GB, 22_000_000),
                new Db.Table("public", "products", 640 * MB, 120_000),
                new Db.Table("public", "customers", 410 * MB, 310_000),
                new Db.Table("public", "carts", 96 * MB, 41_000),
                new Db.Table("audit", "price_changes", 12 * MB, 18_000));
    }

    private static Kube.Cluster cluster() {
        Map<String, String> api = Map.of("app", "shop-api");
        Map<String, String> web = Map.of("app", "shop-web");
        Map<String, String> worker = Map.of("app", "worker");
        return new Kube.Cluster("production",
                List.of(new Kube.Node("node-a", true, "control-plane", "v1.30.4+k3s1", "1.2 of 4 cores",
                                "9.4 of 15.6 GiB", 31, 61),
                        new Kube.Node("node-b", true, "worker", "v1.30.4+k3s1", "2.9 of 4 cores", "13.8 of 15.6 GiB",
                                74, 88)),
                List.of(new Kube.Workload("deployment", "shop", "shop-api", 3, 3, 3, List.of("ghcr.io/acme/shop-api:1.42"),
                                NOW.minusSeconds(86_400 * 12), api),
                        new Kube.Workload("deployment", "shop", "shop-web", 2, 2, 2, List.of("ghcr.io/acme/shop-web:3.1"),
                                NOW.minusSeconds(86_400 * 30), web),
                        new Kube.Workload("deployment", "shop", "worker", 2, 1, 2, List.of("ghcr.io/acme/worker:1.42"),
                                NOW.minusSeconds(86_400 * 12), worker),
                        new Kube.Workload("statefulset", "shop", "redis", 1, 1, 1, List.of("redis:7-alpine"),
                                NOW.minusSeconds(86_400 * 60), Map.of("app", "redis")),
                        new Kube.Workload("deployment", "monitoring", "grafana", 1, 0, 1, List.of("grafana/grafana:11"),
                                NOW.minusSeconds(3600 * 2), Map.of("app", "grafana")),
                        new Kube.Workload("daemonset", "monitoring", "node-exporter", 2, 2, 2,
                                List.of("prom/node-exporter:v1.8"), NOW.minusSeconds(86_400 * 60), Map.of("app", "ne"))),
                List.of(pod("shop", "shop-api-7d9f8b6c4-2xk9p", "Running", 1, 1, 0, "", "node-a", "deployment/shop-api",
                                "48m", "212Mi"),
                        pod("shop", "shop-api-7d9f8b6c4-8q2lm", "Running", 1, 1, 0, "", "node-b", "deployment/shop-api",
                                "61m", "230Mi"),
                        pod("shop", "shop-api-7d9f8b6c4-mm4vt", "Running", 1, 1, 1, "", "node-b", "deployment/shop-api",
                                "39m", "198Mi"),
                        pod("shop", "shop-web-5c7d8f9b6-p7n2q", "Running", 1, 1, 0, "", "node-a", "deployment/shop-web",
                                "4m", "88Mi"),
                        pod("shop", "shop-web-5c7d8f9b6-z9w4r", "Running", 1, 1, 0, "", "node-b", "deployment/shop-web",
                                "6m", "91Mi"),
                        pod("shop", "worker-6b9d7c5f4-x2kqp", "Running", 0, 1, 14, "CrashLoopBackOff", "node-b",
                                "deployment/worker", "1m", "40Mi"),
                        pod("shop", "worker-6b9d7c5f4-k8d3f", "Running", 1, 1, 2, "", "node-a", "deployment/worker",
                                "120m", "310Mi"),
                        pod("shop", "redis-0", "Running", 1, 1, 0, "", "node-a", "statefulset/redis", "9m", "64Mi"),
                        pod("monitoring", "grafana-6f7c9d8b5-vx2pl", "Pending", 0, 1, 0, "ImagePullBackOff", "node-b",
                                "deployment/grafana", "", ""),
                        pod("monitoring", "node-exporter-4kq9z", "Running", 1, 1, 0, "", "node-a",
                                "daemonset/node-exporter", "3m", "18Mi"),
                        pod("monitoring", "node-exporter-h7t2c", "Running", 1, 1, 0, "", "node-b",
                                "daemonset/node-exporter", "3m", "17Mi")),
                List.of(new Kube.Service("shop", "shop-api", "ClusterIP", "10.43.12.8", "80/tcp", "", api),
                        new Kube.Service("shop", "shop-web", "LoadBalancer", "10.43.40.2", "443:31443/tcp",
                                "203.0.113.24", web),
                        new Kube.Service("shop", "redis", "ClusterIP", "None", "6379/tcp", "", Map.of("app", "redis"))),
                true);
    }

    private static Kube.Pod pod(String namespace, String name, String phase, int ready, int containers, int restarts,
                                String reason, String node, String owner, String cpu, String memory) {
        return new Kube.Pod(namespace, name, phase, ready, containers, restarts, reason, node,
                NOW.minusSeconds(3600L * (2 + name.length() % 30)), owner, cpu, memory);
    }

    private static final String LOGS = """
            [worker] 2026-11-19T08:52:01Z info  connecting to redis at redis.shop:6379
            [worker] 2026-11-19T08:52:01Z info  picking up jobs from queue "emails"
            [worker] 2026-11-19T08:52:03Z warn  job 88213 took 2.4 s, more than the 2 s budget
            [worker] 2026-11-19T08:52:04Z error SMTP_PASSWORD is not set: cannot send the receipt for order 77120
            [worker] 2026-11-19T08:52:04Z fatal giving up after 3 tries
            """;

    private static Vm.Inventory proxmox() {
        return new Vm.Inventory(Vm.Platform.PROXMOX,
                List.of(new Vm.Host("pve1", true, 0.37, 16, 41 * GB, 64 * GB, 380 * GB, 900 * GB),
                        new Vm.Host("pve2", true, 0.12, 8, 14 * GB, 32 * GB, 120 * GB, 450 * GB)),
                List.of(machine("101", "gateway", Vm.Kind.CONTAINER, Vm.State.RUNNING, "pve1", 0.03, 1, 180 * MB,
                                512 * MB, 86_400L * 40),
                        machine("102", "web-1", Vm.Kind.VM, Vm.State.RUNNING, "pve1", 0.42, 4, 5 * GB, 8 * GB,
                                86_400L * 12),
                        machine("103", "web-2", Vm.Kind.VM, Vm.State.RUNNING, "pve2", 0.36, 4, 5 * GB, 8 * GB,
                                86_400L * 12),
                        machine("104", "database", Vm.Kind.VM, Vm.State.RUNNING, "pve1", 0.71, 8, 29 * GB, 32 * GB,
                                86_400L * 40),
                        machine("105", "ci-runner", Vm.Kind.VM, Vm.State.STOPPED, "pve2", -1, 4, -1, 8 * GB, -1),
                        machine("106", "backups", Vm.Kind.CONTAINER, Vm.State.RUNNING, "pve2", 0.01, 2, 300 * MB,
                                2 * GB, 86_400L * 3),
                        machine("107", "windows-test", Vm.Kind.VM, Vm.State.PAUSED, "pve2", 0, 4, 6 * GB, 8 * GB, 3600),
                        new Vm.Machine("9000", "debian-13-template", Vm.Kind.VM, Vm.State.STOPPED, "pve1", -1, 2, -1,
                                2 * GB, 0, 32 * GB, -1, true)));
    }

    private static Vm.Machine machine(String id, String name, Vm.Kind kind, Vm.State state, String node, double cpu,
                                      int cpus, long memory, long maxMemory, long uptime) {
        return new Vm.Machine(id, name, kind, state, node, cpu, cpus, memory, maxMemory, -1, 32 * GB, uptime, false);
    }

    private ServersPreview() {
    }
}
