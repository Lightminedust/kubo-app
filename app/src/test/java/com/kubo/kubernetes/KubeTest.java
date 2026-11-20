package com.kubo.kubernetes;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class KubeTest {

    private static final String OUTPUT = String.join("\n",
            "@@context", "production",
            "@@nodes", """
                    {"items":[{"metadata":{"name":"node-a","labels":{"node-role.kubernetes.io/control-plane":"true"}},
                     "status":{"conditions":[{"type":"Ready","status":"True"}],"nodeInfo":{"kubeletVersion":"v1.30.4"},
                     "capacity":{"cpu":"4","memory":"16374972Ki"}}}]}""",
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
        assertEquals(30, node.cpuPercent());
        assertEquals(61, node.memoryPercent());
        assertEquals("1200m of 4 cores", node.cpu());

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
        assertEquals("3m", crashing.cpu());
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
            assertThrows(IllegalArgumentException.class, () -> KubeCommands.logs(bad, "x"), bad);
            assertThrows(IllegalArgumentException.class, () -> KubeCommands.logs("shop", bad), bad);
        }
        assertTrue(KubeCommands.read().startsWith("k() {"));
    }

    @Test
    void healthSaysWhatAPodIsDoing() {
        assertEquals(Kube.Health.STARTING, pod("Pending", 0, 1, "ContainerCreating").health());
        assertEquals(Kube.Health.FAILING, pod("Pending", 0, 1, "ImagePullBackOff").health());
        assertEquals(Kube.Health.FAILING, pod("Running", 0, 1, "OOMKilled").health());
        assertEquals(Kube.Health.DONE, pod("Succeeded", 0, 1, "Completed").health());
        assertEquals(Kube.Health.STARTING, pod("Running", 0, 1, "").health());
        assertEquals(Kube.Health.RUNNING, pod("Running", 1, 1, "").health());
        assertEquals(Map.of(), Map.<String, String>of());
    }

    private static Kube.Pod pod(String phase, int ready, int containers, String reason) {
        return new Kube.Pod("ns", "p", phase, ready, containers, 0, reason, "", null, "", "", "");
    }
}
