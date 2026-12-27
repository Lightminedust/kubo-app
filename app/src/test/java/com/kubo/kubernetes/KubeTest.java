package com.kubo.kubernetes;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class KubeTest {

    private static final String OUTPUT = String.join("\n",
            "@@context", "production",
            "@@nodes", """
                    {"items":[{"metadata":{"name":"node-a","labels":{"node-role.kubernetes.io/control-plane":"true"}},
                     "status":{"conditions":[{"type":"Ready","status":"True"}],"nodeInfo":{"kubeletVersion":"v1.30.4"},
                     "capacity":{"cpu":"4","memory":"16374972Ki"},"allocatable":{"cpu":"4","memory":"16374972Ki"}}}]}""",
            "@@workloads", """
                    {"items":[{"kind":"Deployment","metadata":{"namespace":"shop","name":"api",
                     "creationTimestamp":"2026-11-01T10:00:00Z"},"spec":{"replicas":3,"template":{"metadata":
                     {"labels":{"app":"api"}},"spec":{"containers":[{"image":"ghcr.io/acme/api:1.4"}]}}},
                     "status":{"readyReplicas":2,"updatedReplicas":3}},
                     {"kind":"DaemonSet","metadata":{"namespace":"monitoring","name":"exporter"},"spec":{"template":
                     {"spec":{"containers":[{"image":"prom/node-exporter"}]}}},"status":{"desiredNumberScheduled":2,
                     "numberReady":2}}]}""",
            "@@pods", """
                    {"items":[{"metadata":{"namespace":"shop","name":"api-7d9f8b6c4-2xk9p","labels":
                     {"pod-template-hash":"7d9f8b6c4"},"ownerReferences":[{"kind":"ReplicaSet","name":"api-7d9f8b6c4"}]},
                     "spec":{"nodeName":"node-a","containers":[{}]},"status":{"phase":"Running","containerStatuses":
                     [{"ready":false,"restartCount":14,"state":{"waiting":{"reason":"CrashLoopBackOff"}}}]}},
                     {"metadata":{"namespace":"shop","name":"redis-0","ownerReferences":[{"kind":"StatefulSet",
                     "name":"redis"}]},"spec":{"containers":[{}]},"status":{"phase":"Running","containerStatuses":
                     [{"ready":true,"restartCount":0,"state":{"running":{}}}]}}]}""",
            "@@services", """
                    {"items":[{"metadata":{"namespace":"shop","name":"api"},"spec":{"type":"LoadBalancer",
                     "clusterIP":"10.43.1.2","selector":{"app":"api"},"ports":[{"port":443,"nodePort":31443,
                     "protocol":"TCP"}]},"status":{"loadBalancer":{"ingress":[{"ip":"203.0.113.24"}]}}}]}""",
            "@@top-nodes", "node-a   1200m   30%   9600Mi   61%",
            "@@top-pods", "shop   api-7d9f8b6c4-2xk9p   3m   40Mi",
            "@@end");

    @Test
    void readsTheWholeCluster() {
        Kube.Cluster cluster = Kube.parse(OUTPUT);
        assertEquals("production", cluster.context());
        assertTrue(cluster.metrics());

        Kube.Node node = cluster.nodes().get(0);
        assertTrue(node.ready());
        assertEquals("control-plane", node.roles());
        assertEquals(0.3, node.cpuShare(), 0.001);
        assertEquals(0.6, node.memoryShare(), 0.01);
        assertEquals(4000, node.cpu());

        Kube.Workload api = cluster.workloads().get(0);
        assertEquals("deployment", api.kind());
        assertEquals(3, api.desired());
        assertEquals(2, api.ready());
        assertFalse(api.healthy());
        Kube.Workload exporter = cluster.workloads().get(1);
        assertEquals("daemonset", exporter.kind());
        assertFalse(exporter.scalable());
        assertTrue(exporter.healthy());

        Kube.Pod crashing = cluster.pods().get(0);
        assertEquals("deployment/api", crashing.owner(), "a replicaset's pod belongs to its deployment");
        assertEquals(Kube.Health.FAILING, crashing.health());
        assertEquals(14, crashing.restarts());
        assertEquals(3, crashing.cpu());
        assertEquals(40L << 20, crashing.memory());
        Kube.Pod redis = cluster.pods().get(1);
        assertEquals("statefulset/redis", redis.owner());
        assertEquals(Kube.Health.RUNNING, redis.health());

        Kube.Service service = cluster.services().get(0);
        assertEquals("443:31443/tcp", service.ports());
        assertEquals("203.0.113.24", service.external());
        assertTrue(service.serves(api));
        assertFalse(service.serves(exporter));
    }

    @Test
    void aBrokenSectionLeavesTheOthersReadable() {
        Kube.Cluster cluster = Kube.parse("@@nodes\nerror: the server doesn't have a resource type\n@@pods\n"
                + "{\"items\":[]}\n@@end");
        assertTrue(cluster.nodes().isEmpty());
        assertTrue(cluster.pods().isEmpty());
        assertFalse(cluster.metrics());
        assertEquals("error: the server doesn't have a resource type",
                Kube.problem("error: the server doesn't have a resource type"));
    }

    @Test
    void namesAreCheckedBeforeTheyReachKubectl() {
        assertTrue(KubeCommands.restart("shop", "deployment", "api").contains("k -n 'shop' rollout restart "
                + "'deployment/api'"));
        assertTrue(KubeCommands.scale("shop", "statefulset", "redis", 3).endsWith("--replicas=3 2>&1"));
        assertTrue(KubeCommands.deletePod("shop", "api-7d9f8b6c4-2xk9p").contains("delete pod "
                + "'api-7d9f8b6c4-2xk9p' --wait=false"));
        assertThrows(IllegalArgumentException.class, () -> KubeCommands.scale("shop", "daemonset", "x", 2));
        assertThrows(IllegalArgumentException.class, () -> KubeCommands.scale("shop", "deployment", "x", 51));
        assertThrows(IllegalArgumentException.class, () -> KubeCommands.restart("shop", "pod", "x"));
        for (String bad : List.of("Shop", "-x", "a b", "a;b", "", "a_b")) {
            assertThrows(IllegalArgumentException.class, () -> KubeCommands.logs(bad, List.of("x"), false, null), bad);
            assertThrows(IllegalArgumentException.class, () -> KubeCommands.logs("shop", List.of(bad), false, null),
                    bad);
            assertThrows(IllegalArgumentException.class, () -> KubeCommands.close(bad, true), bad);
            assertThrows(IllegalArgumentException.class, () -> KubeCommands.pause("shop", bad, true), bad);
        }
        assertThrows(IllegalArgumentException.class, () -> KubeCommands.memory("shop", "deployment", "api", "c", 64, 32));
        assertThrows(IllegalArgumentException.class, () -> KubeCommands.memory("shop", "deployment", "api", "c;x", 1, 2));
        assertTrue(KubeCommands.memory("shop", "deployment", "api", "web", 0, 256).endsWith("set resources "
                + "'deployment/api' -c 'web' --limits=memory=256Mi 2>&1"));
        assertThrows(IllegalArgumentException.class, () -> KubeCommands.goBack("shop", "api", 0));
        assertThrows(IllegalArgumentException.class, () -> KubeCommands.logs("shop", List.of(), false, null));
        String timer = "a-timer-with-a-name-much-longer-than-a-job-may-have";
        assertTrue(KubeCommands.runNow("shop", timer, 1797949809L).contains("'a-timer-with-a-name-much-longer-than-a-j"
                + "-1797949809' --from='cronjob/" + timer + "'"));
        assertTrue(KubeCommands.read().startsWith("k() {"));
    }

    @Test
    void healthSaysWhatAPodIsDoing() {
        assertEquals(Kube.Health.STARTING, pod("Pending", 0, "ContainerCreating").health());
        assertEquals(Kube.Cause.NO_IMAGE, pod("Pending", 0, "ImagePullBackOff").cause());
        assertEquals(Kube.Cause.OUT_OF_MEMORY, pod("Running", 0, "OOMKilled").cause());
        assertEquals(Kube.Cause.EXITS, pod("Running", 0, "CrashLoopBackOff").cause());
        assertEquals(Kube.Cause.CONFIG, pod("Pending", 0, "CreateContainerConfigError").cause());
        assertEquals(Kube.Cause.EVICTED, pod("Failed", 0, "Evicted").cause());
        assertEquals(Kube.Health.DONE, pod("Succeeded", 0, "Completed").health());
        assertEquals(Kube.Cause.NOT_READY, pod("Running", 0, "").cause());
        assertEquals(Kube.Health.RUNNING, pod("Running", 1, "").health());
    }

    /** The answer of a real k3s of two nodes, compressed as the server sends it. */
    @Test
    void readsARealClusterAndWhyEachThingFails() throws IOException {
        Kube.Cluster cluster = Kube.parse(real());
        assertEquals(List.of(), List.copyOf(cluster.refused()));
        assertEquals(2, cluster.nodes().size());
        assertTrue(cluster.metrics());
        assertEquals(Kube.Cause.EXITS, only(cluster, "worker").cause());
        assertEquals(3, only(cluster, "worker").last().code());
        assertEquals(Kube.Cause.OUT_OF_MEMORY, only(cluster, "reports").cause());
        assertEquals(Kube.Cause.NO_MEMORY, only(cluster, "search").cause());
        assertEquals("", only(cluster, "search").node());
        assertEquals(Kube.Cause.NO_IMAGE, only(cluster, "grafana").cause());
        Kube.Strand api = strand(cluster, "shop-api");
        assertEquals(Kube.Health.RUNNING, api.health());
        assertEquals("shop.example.com", cluster.addresses(api.workload()).get(0).host());
        assertEquals("0 3 * * *", strand(cluster, "nightly-report").workload().run().schedule());
        List<Kube.Strand> strands = cluster.strands();
        assertEquals("kube-system", strands.get(strands.size() - 1).workload().namespace(), "its own things are last");
        assertEquals(cluster.pods().size(), strands.stream().mapToInt(one -> one.pods().size()).sum(),
                "no pod is left out");
    }

    @Test
    void logsOfSeveralPodsAreInTheOrderOfTime() {
        List<KubeLog.Line> lines = KubeLog.parse("""
                [pod/web-1/app] 2026-12-22T14:28:38.2Z second
                [pod/web-1/app] 2026-12-22T14:28:40Z   third, kept as written
                [pod/web-2/app] 2026-12-22T15:28:36+01:00 first
                error: previous terminated container not found
                """, null);
        assertEquals(List.of("first", "error: previous terminated container not found", "second",
                "  third, kept as written"), lines.stream().map(KubeLog.Line::text).toList());
        assertEquals("web-2", lines.get(0).pod());
        assertEquals(1, KubeLog.parse("[pod/a/b] 2026-12-22T14:28:38Z one\n[pod/a/b] 2026-12-22T14:28:39Z two",
                Instant.parse("2026-12-22T14:28:38Z")).size(), "what was read before is left out");
    }

    private static String real() throws IOException {
        try (var in = KubeTest.class.getResourceAsStream("k3s.txt")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Kube.Strand strand(Kube.Cluster cluster, String name) {
        return cluster.strands().stream().filter(one -> one.workload().name().equals(name)).findFirst().orElseThrow();
    }

    private static Kube.Pod only(Kube.Cluster cluster, String workload) {
        return strand(cluster, workload).pods().get(0);
    }

    private static Kube.Pod pod(String phase, int ready, String reason) {
        return new Kube.Pod("ns", "p", phase, ready, 1, 0, reason, "", "node-a", Instant.parse("2026-01-01T00:00:00Z"),
                "", -1, -1, null, Kube.Share.NONE, false);
    }
}
