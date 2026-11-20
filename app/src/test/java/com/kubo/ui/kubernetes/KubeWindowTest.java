package com.kubo.ui.kubernetes;

import com.kubo.kubernetes.KubeCommands;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class KubeWindowTest {

    @Test
    void theJournalNamesEachRead() {
        assertEquals("kubectl, k3s or microk8s", KubeWindow.words(KubeCommands.DETECT));
        assertEquals("nodes, workloads, pods, services, what they use", KubeWindow.words(KubeCommands.read()));
        assertEquals("a pod's logs", KubeWindow.words(KubeCommands.logs("default", "web-1")));
        assertNull(KubeWindow.words("uptime"));
    }
}
