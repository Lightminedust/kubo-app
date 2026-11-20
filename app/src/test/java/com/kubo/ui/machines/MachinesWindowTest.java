package com.kubo.ui.machines;

import com.kubo.machines.VmCommands;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MachinesWindowTest {

    @Test
    void theJournalNamesEachRead() {
        assertEquals("proxmox or libvirt", MachinesWindow.words(VmCommands.DETECT));
        assertEquals("the proxmox cluster and its machines", MachinesWindow.words(VmCommands.PROXMOX));
        assertEquals("the host and libvirt's machines", MachinesWindow.words(VmCommands.libvirt()));
        assertNull(MachinesWindow.words("uptime"));
    }
}
