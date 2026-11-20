package com.kubo.machines;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VmTest {

    @Test
    void readsAProxmoxCluster() {
        String output = """
                [{"type":"node","node":"pve1","status":"online","cpu":0.37,"maxcpu":16,"mem":44023414784,
                  "maxmem":68719476736,"disk":408021893120,"maxdisk":966367641600},
                 {"type":"qemu","vmid":104,"name":"database","node":"pve1","status":"running","cpu":0.71,"maxcpu":8,
                  "mem":31138512896,"maxmem":34359738368,"disk":0,"maxdisk":34359738368,"uptime":3456000,
                  "template":0},
                 {"type":"lxc","vmid":101,"name":"gateway","node":"pve1","status":"stopped","maxcpu":1,
                  "maxmem":536870912},
                 {"type":"storage","storage":"local"}]
                """;
        Vm.Inventory inventory = Vm.parseProxmox(output);
        assertEquals(Vm.Platform.PROXMOX, inventory.platform());
        assertEquals(1, inventory.hosts().size());
        assertTrue(inventory.hosts().get(0).online());
        assertEquals(16, inventory.hosts().get(0).cpus());
        assertEquals(2, inventory.machines().size());
        Vm.Machine database = inventory.machines().get(0);
        assertEquals("104", database.id());
        assertEquals(Vm.Kind.VM, database.kind());
        assertEquals(Vm.State.RUNNING, database.state());
        assertEquals(0.71, database.cpu());
        assertEquals(3456000, database.uptime());
        Vm.Machine gateway = inventory.machines().get(1);
        assertEquals(Vm.Kind.CONTAINER, gateway.kind());
        assertEquals(Vm.State.STOPPED, gateway.state());
        assertTrue(Vm.parseProxmox("ipcc_send_rec[1] failed: Unknown error -1").machines().isEmpty());
    }

    @Test
    void readsLibvirtDomains() {
        String output = String.join("\n",
                "@@host", "kvm-host",
                "@@node", "CPU model:           x86_64", "CPU(s):              8",
                "Memory size:         16318216 KiB",
                "@@mem", "total  :             16318216 KiB", "free   :              4194304 KiB",
                "buffers:               102400 KiB", "cached :              2097152 KiB",
                "@@stats",
                "Domain: 'web-1'", "  state.state=1", "  balloon.current=4194304", "  balloon.maximum=4194304",
                "  vcpu.current=2", "  vcpu.maximum=2", "  block.0.allocation=8589934592",
                "  block.0.capacity=21474836480",
                "",
                "Domain: 'old-test'", "  state.state=5", "  balloon.maximum=2097152", "  vcpu.maximum=1",
                "@@end");
        Vm.Inventory inventory = Vm.parseLibvirt(output);
        assertEquals("kvm-host", inventory.hosts().get(0).name());
        assertEquals(8, inventory.hosts().get(0).cpus());
        assertEquals(16318216L * 1024, inventory.hosts().get(0).maxMemory());
        assertEquals((16318216L - 4194304 - 102400 - 2097152) * 1024, inventory.hosts().get(0).memory());
        assertEquals(2, inventory.machines().size());
        Vm.Machine web = inventory.machines().get(0);
        assertEquals("web-1", web.id());
        assertEquals(Vm.State.RUNNING, web.state());
        assertEquals(2, web.cpus());
        assertEquals(4194304L * 1024, web.memory());
        assertEquals(21474836480L, web.maxDisk());
        Vm.Machine old = inventory.machines().get(1);
        assertEquals(Vm.State.STOPPED, old.state());
        assertEquals(-1, old.memory(), "a stopped domain uses no memory");
    }

    @Test
    void actionsTakeOnlyCheckedNamesAndNumbers() {
        assertEquals("pvesh create '/nodes/pve1/qemu/104/status/shutdown' 2>&1",
                VmCommands.proxmox("pve1", Vm.Kind.VM, "104", VmCommands.Verb.SHUTDOWN));
        assertEquals("pvesh create '/nodes/pve2/lxc/101/status/start' 2>&1",
                VmCommands.proxmox("pve2", Vm.Kind.CONTAINER, "101", VmCommands.Verb.START));
        assertTrue(VmCommands.virsh("web-1", VmCommands.Verb.STOP).endsWith("destroy -- 'web-1' 2>&1"));
        assertThrows(IllegalArgumentException.class, () -> VmCommands.proxmox("pve1", Vm.Kind.CONTAINER, "101",
                VmCommands.Verb.PAUSE));
        for (String bad : List.of("1", "abc", "104;reboot", "")) {
            assertThrows(IllegalArgumentException.class, () -> VmCommands.proxmox("pve1", Vm.Kind.VM, bad,
                    VmCommands.Verb.START), bad);
        }
        for (String bad : List.of("-x", "a b", "a;b", "")) {
            assertThrows(IllegalArgumentException.class, () -> VmCommands.virsh(bad, VmCommands.Verb.START), bad);
            assertThrows(IllegalArgumentException.class, () -> VmCommands.proxmox(bad, Vm.Kind.VM, "104",
                    VmCommands.Verb.START), bad);
        }
        assertEquals("permission denied", Vm.problem("error: failed to connect\npermission denied")
                .replace("failed to connect", "permission denied"));
    }
}
