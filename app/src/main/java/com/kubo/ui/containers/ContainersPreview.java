package com.kubo.ui.containers;

import com.kubo.kubernetes.Kube;
import com.kubo.machines.Vm;
import com.kubo.ui.Doors;
import com.kubo.ui.docker.DockerScope;
import com.kubo.ui.kubernetes.KubeScope;
import com.kubo.ui.look.Scenery;
import com.kubo.ui.machines.MachinesScope;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

/** Offline renders of the cluster and of the virtual machines of the containers window, with made up servers. */
public final class ContainersPreview {

    private static final Instant NOW = Instant.now();
    private static final long MB = 1024L * 1024;
    private static final long GB = MB * 1024;

    private ContainersPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.startup(() -> {
            try {
                render(output);
            } catch (Throwable exception) {
                failure.set(exception);
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
        if (failure.get() != null) {
            throw new IllegalStateException("Containers preview failed", failure.get());
        }
    }

    private static void render(Path output) throws Exception {
        KubeScope wide = kube("shop/deployment/worker", "", "");
        snap(output, "kubernetes", wide, 1365, 767);
        snap(output, "kubernetes-narrow", kube("shop/deployment/shop-api", "", ""), 1040, 700);
        snap(output, "kubernetes-pod", kube("", "shop/shop-api-7d9f8b6c4-b7m2q", ""), 1365, 767);
        snap(output, "kubernetes-no-room", kube("shop/deployment/search", "", ""), 1365, 767);
        snap(output, "kubernetes-node", kube("", "", "node-b"), 1365, 767);
        KubeScope warnings = kube("shop/deployment/worker", "", "");
        warnings.viewForPreview("WARNINGS");
        snap(output, "kubernetes-warnings", warnings, 1365, 767);
        KubeScope memory = kube("shop/deployment/worker", "", "");
        memory.memoryForPreview();
        snap(output, "kubernetes-memory", memory, 1365, 767);
        KubeScope one = new KubeScope(null, () -> { }, DockerScope.ATTENTION, "");
        one.setDoors(doors("kubernetes"));
        one.showForPreview(single(), "", "", "");
        snap(output, "kubernetes-one-node", one, 1365, 767);
        KubeScope many = new KubeScope(null, () -> { }, DockerScope.ATTENTION, "");
        many.setDoors(doors("kubernetes"));
        many.showForPreview(many(), "", "", "node-07");
        snap(output, "kubernetes-many", many, 1365, 767);

        Vm.Detail detail = new Vm.Detail(true, List.of("192.0.2.40"), List.of(new Vm.Snapshot("before-upgrade",
                NOW.minus(Duration.ofDays(3))), new Vm.Snapshot("clean", NOW.minus(Duration.ofDays(41)))),
                List.of(new Vm.Disk("scsi0", "local-zfs:vm-101-disk-0,size=120G")));
        snap(output, "machines", machines("101", "", detail), 1365, 767);
        snap(output, "machines-narrow", machines("101", "", detail), 1040, 700);
        snap(output, "machines-host", machines("", "pve1", null), 1365, 767);
        snap(output, "machines-small", shelf(small(), "110"), 1365, 732);
        snap(output, "machines-small-narrow", shelf(small(), ""), 1100, 640);
        snap(output, "machines-many", shelf(many(44, 128), ""), 1365, 732);
        snap(output, "machines-many-narrow", shelf(many(44, 128), ""), 1100, 640);
        snap(output, "machines-many-over", shelf(many(30, 32), ""), 1365, 732);
        MachinesScope missing = new MachinesScope(null, "");
        missing.setDoors(doors("machines"));
        missing.showMissingForPreview();
        snap(output, "machines-empty", missing, 1365, 767);
    }

    private static javafx.scene.Node doors(String open) {
        Doors doors = new Doors(key -> { });
        List<Doors.Door> all = new ArrayList<>();
        for (String name : List.of("docker", "kubernetes", "machines")) {
            all.add(new Doors.Door(name, com.kubo.i18n.Words.t(name), ""));
        }
        doors.show(all, open);
        return doors.row();
    }

    private static KubeScope kube(String strand, String pod, String node) {
        KubeScope scope = new KubeScope(null, () -> { }, DockerScope.ATTENTION, "");
        scope.setDoors(doors("kubernetes"));
        scope.showForPreview(cluster(), strand, pod, node);
        scope.knownForPreview("shop/worker-6b9d7c5f4-x2kqp/14", List.of("loading 120000 prices",
                        "connecting to redis:6379", "Traceback (most recent call last):",
                        "MemoryError: cannot allocate 48000000 bytes"), "shop/deployment/shop-api/7",
                List.of(new Kube.Version(7, List.of("ghcr.io/acme/shop-api:1.42"), NOW.minus(Duration.ofHours(5)), true),
                        new Kube.Version(6, List.of("ghcr.io/acme/shop-api:1.41"), NOW.minus(Duration.ofDays(6)), false),
                        new Kube.Version(5, List.of("ghcr.io/acme/shop-api:1.40"), NOW.minus(Duration.ofDays(19)),
                                false)));
        return scope;
    }

    private static MachinesScope machines(String machine, String host, Vm.Detail detail) {
        MachinesScope scope = new MachinesScope(null, "");
        scope.setDoors(doors("machines"));
        scope.setOnSession(address -> { });
        scope.showForPreview(List.of(Vm.Platform.PROXMOX), proxmox(), machine, host, detail);
        return scope;
    }

    private static MachinesScope shelf(Vm.Inventory inventory, String machine) {
        MachinesScope scope = new MachinesScope(null, "");
        scope.setDoors(doors("machines"));
        scope.showForPreview(List.of(Vm.Platform.PROXMOX), inventory, machine, "", null);
        return scope;
    }

    private static Vm.Machine box(int id, String name, long memory, double used, boolean container) {
        return new Vm.Machine(String.valueOf(id), name, container ? Vm.Kind.CONTAINER : Vm.Kind.VM, Vm.State.RUNNING, "pve", 0.08, container ? 1 : 4,
                (long) (memory * used), memory, 0, 8 * GB, 86400L * 12, false, -1);
    }

    /** A small server at home: one large machine, and containers of next to nothing beside it. */
    private static Vm.Inventory small() {
        List<Vm.Machine> all = new ArrayList<>(List.of(box(100, "nas", 32 * GB, 0.7, false), box(101, "home-assistant", 4 * GB, 0.5, false)));
        String[] names = {"pihole", "nginx-proxy", "vaultwarden", "gitea", "uptime", "wireguard", "paperless", "mqtt", "grafana"};
        for (int i = 0; i < names.length; i++) {
            all.add(box(110 + i, names[i], (i % 3 == 0 ? 256 : i % 3 == 1 ? 512 : 1024) * MB, 0.2 + 0.08 * i, true));
        }
        return new Vm.Inventory(Vm.Platform.PROXMOX, List.of(new Vm.Host("pve", true, 0.2, 16, 40 * GB, 64 * GB, 0, 0)), all, List.of());
    }

    private static Vm.Inventory many(int count, long has) {
        List<Vm.Machine> all = new ArrayList<>(List.of(box(100, "shop-db", 24 * GB, 0.8, false), box(101, "shop-search", 16 * GB, 0.6, false)));
        for (int i = 0; i < count; i++) {
            all.add(box(200 + i, "customer-" + (i + 1), (i % 4 == 0 ? 2048 : i % 4 == 1 ? 1024 : 512) * MB, 0.3 + 0.015 * i, true));
        }
        return new Vm.Inventory(Vm.Platform.PROXMOX, List.of(new Vm.Host("pve", true, 0.4, 32, has * GB / 2, has * GB, 0, 0)), all, List.of());
    }

    private static void snap(Path output, String name, Parent root, int width, int height) throws Exception {
        Scene scene = new Scene(Scenery.behind(root), width, height, Color.web("#050508"));
        root.getScene().getRoot().applyCss();
        root.getScene().getRoot().layout();
        root.getScene().getRoot().layout();
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png",
                output.resolve(name + ".png").toFile());
    }

    // A cluster

    private static Kube.Node node(String name, String roles, long cpuUsed, long memoryUsed, boolean closed) {
        return new Kube.Node(name, true, closed, roles, "v1.31.5+k3s1", "192.0.2.1" + name.charAt(name.length() - 1),
                4000, 16 * GB, 110, cpuUsed, memoryUsed, List.of(), NOW.minus(Duration.ofDays(120)));
    }

    private static Kube.Workload workload(String kind, String namespace, String name, int desired, int ready,
                                          String image, Kube.Share share, int revision) {
        return new Kube.Workload(kind, namespace, name, desired, ready, desired, List.of(new Kube.Box(name, image,
                share)), NOW.minus(Duration.ofDays(60)), Map.of("app", name), kind.equals("deployment"), revision, null);
    }

    private static Kube.Share share(long cpu, long asked, long most) {
        return new Kube.Share(cpu, asked, -1, most);
    }

    private static Kube.Pod runs(String namespace, String owner, String name, String node, long cpu, long memory,
                                 Kube.Share share) {
        return new Kube.Pod(namespace, name, "Running", 1, 1, 0, "", "", node, NOW.minus(Duration.ofHours(5)), owner,
                cpu, memory, null, share, false);
    }

    private static Kube.Cluster cluster() {
        Kube.Share api = share(250, 256 * MB, 512 * MB);
        Kube.Share web = share(100, 64 * MB, 128 * MB);
        Kube.Share worker = share(200, 48 * MB, 64 * MB);
        Kube.Share cache = share(100, 256 * MB, -1);
        Kube.Share search = share(2000, 24 * GB, 32 * GB);
        Kube.Share small = share(50, 32 * MB, 64 * MB);
        List<Kube.Workload> workloads = List.of(
                workload("deployment", "shop", "shop-api", 3, 3, "ghcr.io/acme/shop-api:1.42", api, 7),
                workload("deployment", "shop", "shop-web", 4, 4, "ghcr.io/acme/shop-web:3.1", web, 1),
                workload("deployment", "shop", "worker", 2, 1, "ghcr.io/acme/worker:1.42", worker, 2),
                workload("deployment", "shop", "search", 1, 0, "opensearchproject/opensearch:2", search, 1),
                workload("statefulset", "shop", "redis", 1, 1, "redis:7-alpine", cache, 0),
                new Kube.Workload("cronjob", "shop", "nightly-report", 0, 0, 0, List.of(new Kube.Box("report",
                        "ghcr.io/acme/report:1.0", small)), NOW.minus(Duration.ofDays(60)), Map.of(), false, 0,
                        new Kube.Run("0 3 * * *", false, NOW.minus(Duration.ofHours(12)), 0, 0)),
                workload("deployment", "monitoring", "grafana", 1, 0, "grafana/grafana:11.9", small, 3),
                workload("daemonset", "monitoring", "node-exporter", 3, 3, "prom/node-exporter:v1.8", small, 0),
                workload("deployment", "kube-system", "coredns", 2, 2, "coredns:1.11", small, 1),
                workload("deployment", "kube-system", "traefik", 1, 1, "traefik:3.1", small, 1));
        Kube.Exit memory = new Kube.Exit("worker", "OOMKilled", 137, NOW.minus(Duration.ofMinutes(2)));
        List<Kube.Pod> pods = List.of(
                runs("shop", "deployment/shop-api", "shop-api-7d9f8b6c4-2xk9p", "node-a", 180, 230 * MB, api),
                runs("shop", "deployment/shop-api", "shop-api-7d9f8b6c4-b7m2q", "node-b", 640, 471 * MB, api),
                runs("shop", "deployment/shop-api", "shop-api-7d9f8b6c4-w8zq1", "node-c", 120, 210 * MB, api),
                runs("shop", "deployment/shop-web", "shop-web-5c8f7d9b-7hk2v", "node-a", 20, 40 * MB, web),
                runs("shop", "deployment/shop-web", "shop-web-5c8f7d9b-m4tq9", "node-a", 22, 41 * MB, web),
                runs("shop", "deployment/shop-web", "shop-web-5c8f7d9b-k2k2v", "node-b", 18, 44 * MB, web),
                runs("shop", "deployment/shop-web", "shop-web-5c8f7d9b-p0dq9", "node-c", 25, 39 * MB, web),
                runs("shop", "deployment/worker", "worker-6b9d7c5f4-8jw4n", "node-a", 90, 58 * MB, worker),
                new Kube.Pod("shop", "worker-6b9d7c5f4-x2kqp", "Running", 0, 1, 14, "CrashLoopBackOff",
                        "back-off 5m0s restarting failed container", "node-b", NOW.minus(Duration.ofHours(1)),
                        "deployment/worker", -1, -1, memory, worker, false),
                new Kube.Pod("shop", "search-8c9754b78-7dz49", "Pending", 0, 1, 0, "",
                        "0/3 nodes are available: 3 Insufficient memory.", "", NOW.minus(Duration.ofMinutes(20)),
                        "deployment/search", -1, -1, null, search, false),
                runs("shop", "statefulset/redis", "redis-0", "node-b", 40, 180 * MB, cache),
                new Kube.Pod("monitoring", "grafana-7c5d9f9b8-q2n4m", "Pending", 0, 1, 0, "ImagePullBackOff",
                        "Back-off pulling image \"grafana/grafana:11.9\": not found", "node-c",
                        NOW.minus(Duration.ofMinutes(12)), "deployment/grafana", -1, -1, null, small, false),
                runs("monitoring", "daemonset/node-exporter", "node-exporter-5kq2r", "node-a", 4, 12 * MB, small),
                runs("monitoring", "daemonset/node-exporter", "node-exporter-vv8c7", "node-b", 5, 12 * MB, small),
                runs("monitoring", "daemonset/node-exporter", "node-exporter-aa1c7", "node-c", 5, 13 * MB, small),
                runs("kube-system", "deployment/coredns", "coredns-ccb96694c-mdb9g", "node-a", 4, 20 * MB, small),
                runs("kube-system", "deployment/coredns", "coredns-ccb96694c-zz19g", "node-b", 4, 21 * MB, small),
                runs("kube-system", "deployment/traefik", "traefik-5d45fc8cc9-ktzml", "node-a", 9, 30 * MB, small));
        List<Kube.Service> services = List.of(
                new Kube.Service("shop", "shop-api", "ClusterIP", "10.43.12.8", "80/tcp", "", Map.of("app", "shop-api")),
                new Kube.Service("shop", "shop-web", "ClusterIP", "10.43.40.2", "80/tcp", "", Map.of("app", "shop-web")),
                new Kube.Service("shop", "redis", "ClusterIP", "None", "6379/tcp", "", Map.of("app", "redis")),
                new Kube.Service("monitoring", "grafana", "ClusterIP", "10.43.9.1", "3000/tcp", "",
                        Map.of("app", "grafana")),
                new Kube.Service("kube-system", "traefik", "LoadBalancer", "10.43.8.8", "80:31980/tcp, 443:31443/tcp",
                        "203.0.113.24", Map.of("app", "traefik")));
        List<Kube.Ingress> ingresses = List.of(
                new Kube.Ingress("shop", "shop", "shop.example.com", "/", "shop-web", true),
                new Kube.Ingress("shop", "shop", "shop.example.com", "/api", "shop-api", true),
                new Kube.Ingress("monitoring", "grafana", "graphs.example.com", "/", "grafana", true));
        List<Kube.Event> events = List.of(
                new Kube.Event("shop", "Pod", "worker-6b9d7c5f4-x2kqp", "BackOff",
                        "Back-off restarting failed container worker in pod worker-6b9d7c5f4-x2kqp", 61,
                        NOW.minus(Duration.ofMinutes(1))),
                new Kube.Event("monitoring", "Pod", "grafana-7c5d9f9b8-q2n4m", "Failed",
                        "Failed to pull image \"grafana/grafana:11.9\": not found", 7, NOW.minus(Duration.ofMinutes(4))),
                new Kube.Event("shop", "Pod", "search-8c9754b78-7dz49", "FailedScheduling",
                        "0/3 nodes are available: 3 Insufficient memory.", 4, NOW.minus(Duration.ofMinutes(9))),
                new Kube.Event("shop", "Pod", "shop-api-7d9f8b6c4-b7m2q", "Unhealthy",
                        "Readiness probe failed: HTTP probe failed with statuscode: 503", 3,
                        NOW.minus(Duration.ofMinutes(38))));
        return new Kube.Cluster("production", List.of(node("node-a", "control-plane", 1200, (long) (9.6 * GB), false),
                node("node-b", "", 2900, (long) (13.8 * GB), false), node("node-c", "", 400, (long) (5.1 * GB), true)),
                workloads, pods, services, ingresses, events, true, Set.of());
    }

    /** What most people have: one machine, a few things on it, nothing measured. */
    private static Kube.Cluster single() {
        Kube.Cluster whole = cluster();
        List<Kube.Pod> pods = whole.pods().stream().filter(one -> !one.owner().endsWith("search")
                && !one.owner().endsWith("worker") && !one.owner().endsWith("grafana")).map(one ->
                new Kube.Pod(one.namespace(), one.name(), one.phase(), one.ready(), one.containers(), one.restarts(),
                        one.reason(), one.message(), "vps", one.created(), one.owner(), -1, -1, one.last(),
                        one.share(), false)).toList();
        return new Kube.Cluster("default", List.of(new Kube.Node("vps", true, false, "control-plane", "v1.31.5+k3s1",
                "203.0.113.24", 4000, 8 * GB, 110, -1, -1, List.of(), NOW)), whole.workloads().stream()
                .filter(one -> !List.of("search", "worker", "grafana").contains(one.name())).toList(), pods,
                whole.services(), whole.ingresses(), List.of(), false, Set.of());
    }

    private static Kube.Cluster many() {
        List<Kube.Node> nodes = new ArrayList<>();
        List<Kube.Pod> pods = new ArrayList<>();
        List<Kube.Workload> workloads = new ArrayList<>();
        Kube.Share share = share(100, 512 * MB, GB);
        for (int i = 1; i <= 14; i++) {
            nodes.add(node(String.format("node-%02d", i), i < 4 ? "control-plane" : "", 300L * (i % 11), GB * (2 + i % 13),
                    i == 9));
        }
        for (int i = 0; i < 24; i++) {
            String name = "service-" + (char) ('a' + i);
            int count = 1 + i * 7 % 9;
            workloads.add(workload("deployment", i < 15 ? "production" : "staging", name, count, count,
                    "ghcr.io/acme/" + name + ":2", share, 1));
            for (int p = 0; p < count; p++) {
                pods.add(runs(i < 15 ? "production" : "staging", "deployment/" + name, name + "-5c8f7d9b-" + p,
                        nodes.get((i * 3 + p * 5) % 14).name(), 50, MB * (200 + 90L * (p % 9)), share));
            }
        }
        return new Kube.Cluster("big", nodes, workloads, pods, List.of(), List.of(), List.of(), true, Set.of());
    }

    // Virtual machines

    private static Vm.Machine machine(String id, String name, Vm.Kind kind, Vm.State state, String node, double cpu,
                                      int cpus, double used, double given, long days) {
        boolean runs = state == Vm.State.RUNNING;
        return new Vm.Machine(id, name, kind, state, node, runs ? cpu : 0, cpus, runs ? (long) (used * GB) : -1,
                (long) (given * GB), 0, 120 * GB, runs ? days * 86_400 : -1, false, -1);
    }

    private static Vm.Inventory proxmox() {
        List<Vm.Machine> machines = List.of(
                machine("101", "web-front", Vm.Kind.VM, Vm.State.RUNNING, "pve1", 0.31, 8, 9.2, 16, 41),
                machine("102", "database", Vm.Kind.VM, Vm.State.RUNNING, "pve1", 0.94, 8, 23.4, 24, 41),
                machine("103", "mail", Vm.Kind.CONTAINER, Vm.State.RUNNING, "pve1", 0.02, 2, 1.1, 4, 12),
                machine("104", "ci-runner", Vm.Kind.VM, Vm.State.RUNNING, "pve1", 0.55, 12, 10.2, 16, 3),
                machine("105", "dns", Vm.Kind.CONTAINER, Vm.State.RUNNING, "pve1", 0.01, 1, 0.1, 1, 200),
                machine("110", "windows-test", Vm.Kind.VM, Vm.State.PAUSED, "pve1", 0, 4, 0, 8, 0),
                machine("120", "old-shop", Vm.Kind.VM, Vm.State.STOPPED, "pve1", 0, 4, 0, 8, 0),
                machine("121", "build-arm", Vm.Kind.VM, Vm.State.STOPPED, "pve1", 0, 8, 0, 16, 0),
                new Vm.Machine("900", "debian-13", Vm.Kind.VM, Vm.State.STOPPED, "pve1", 0, 2, -1, 2 * GB, 0, 8 * GB, -1,
                        true, -1),
                machine("201", "backup", Vm.Kind.VM, Vm.State.RUNNING, "pve2", 0.12, 4, 5.8, 8, 77),
                machine("202", "monitoring", Vm.Kind.CONTAINER, Vm.State.RUNNING, "pve2", 0.22, 4, 2.9, 4, 77));
        return new Vm.Inventory(Vm.Platform.PROXMOX, List.of(
                new Vm.Host("pve1", true, 0.47, 24, 51 * GB, 64 * GB, 60 * GB, 94 * GB),
                new Vm.Host("pve2", true, 0.08, 8, 11 * GB, 32 * GB, 20 * GB, 94 * GB)), machines, List.of(
                new Vm.Storage("local-zfs", "pve1", 1630 * GB, 1800 * GB), new Vm.Storage("local", "pve1", 60 * GB,
                        94 * GB), new Vm.Storage("local", "pve2", 20 * GB, 94 * GB)));
    }
}
