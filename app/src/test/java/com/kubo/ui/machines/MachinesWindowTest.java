package com.kubo.ui.machines;

import com.kubo.machines.VmCommands;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MachinesWindowTest {

    @Test
    void theJournalNamesEachRead() {
        assertEquals("proxmox or libvirt", MachinesWindow.words(VmCommands.DETECT));
        assertEquals("proxmox", MachinesWindow.words(VmCommands.PROXMOX));
        assertEquals("libvirt", MachinesWindow.words(VmCommands.libvirt()));
        assertNull(MachinesWindow.words("uptime"));
    }
}
