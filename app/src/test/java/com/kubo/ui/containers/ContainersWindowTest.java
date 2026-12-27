package com.kubo.ui.containers;

import com.kubo.kubernetes.KubeCommands;
import com.kubo.machines.VmCommands;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ContainersWindowTest {

    @Test
    void theJournalNamesEachRead() {
        assertEquals("docker, kubernetes, kvm", ContainersWindow.words(ContainersView.LOOK));
        assertEquals("cluster", ContainersWindow.words(KubeCommands.read()));
        assertEquals("logs", ContainersWindow.words(KubeCommands.logs("default", List.of("web-1"), false, null)));
        assertEquals("libvirt", ContainersWindow.words(VmCommands.libvirt()));
        assertEquals("proxmox", ContainersWindow.words(VmCommands.PROXMOX));
        assertNull(ContainersWindow.words("uptime"));
    }

    @Test
    void whatChangesTheClusterIsNotPassedForARead() {
        assertNull(ContainersWindow.words(KubeCommands.restart("shop", "deployment", "api")));
        assertNull(ContainersWindow.words(KubeCommands.empty("node-a")));
    }
}
