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
                "Domain: 'web-1'", "  state.state=1", "  cpu.time=780000000", "  balloon.current=4194304",
                "  balloon.maximum=4194304", "  balloon.usable=1048576", "  balloon.available=4000000",
                "  vcpu.current=2", "  vcpu.maximum=8", "  block.0.path=/var/lib/libvirt/images/web.qcow2",
                "  block.0.allocation=8589934592", "  block.0.capacity=21474836480",
                "  block.1.path=/var/lib/libvirt/boot/debian.iso", "  block.1.allocation=700000000",
                "  block.1.capacity=700000000",
                "",
                "Domain: '104'", "  state.state=1", "  balloon.current=2097152", "  balloon.maximum=2097152",
                "  vcpu.maximum=1",
                "",
                "Domain: 'old-test'", "  state.state=5", "  balloon.maximum=2097152", "  vcpu.maximum=1",
                "@@names", "dd28b821-ca47-47c5-b199-7ba35841cd16 web-1",
                "33c8713f-b3e1-4c60-bada-14696aaad295 104", "@@end");
        Vm.Inventory inventory = Vm.parseLibvirt(output);
        assertEquals("kvm-host", inventory.hosts().get(0).name());
        assertEquals(8, inventory.hosts().get(0).cpus());
        assertEquals(16318216L * 1024, inventory.hosts().get(0).maxMemory());
        assertEquals((16318216L - 4194304 - 102400 - 2097152) * 1024, inventory.hosts().get(0).memory());
        assertEquals(3, inventory.machines().size());
        Vm.Machine web = inventory.machines().get(0);
        assertEquals("web-1", web.id());
        assertEquals(Vm.State.RUNNING, web.state());
        assertEquals(2, web.cpus(), "what it was given, not the most it could be");
        assertEquals((4000000L - 1048576) * 1024, web.memory(), "what the guest uses, not what the balloon holds");
        assertEquals(4194304L * 1024, web.maxMemory());
        assertEquals(21474836480L, web.maxDisk(), "a disc in its drive is not one of its disks");
        assertEquals(780000000L, web.spent());
        Vm.Machine numbered = inventory.machines().get(1);
        assertEquals("33c8713f-b3e1-4c60-bada-14696aaad295", numbered.id(),
                "virsh takes a number for the rank of a running machine");
        assertEquals("104", numbered.label());
        assertEquals(-1, numbered.memory(), "a guest that says nothing is not measured");
        Vm.Machine old = inventory.machines().get(2);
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
        for (String bad : List.of("-x", "a/b", " a", "a\nb", "")) {
            assertThrows(IllegalArgumentException.class, () -> VmCommands.virsh(bad, VmCommands.Verb.START), bad);
            assertThrows(IllegalArgumentException.class, () -> VmCommands.virshKeep(bad, "clean"), bad);
        }
        assertTrue(VmCommands.virsh("Windows 11; test", VmCommands.Verb.START).endsWith("start -- 'Windows 11; test' "
                + "2>&1"), "a name may hold anything but it stays one word");
        for (String bad : List.of("-x", "a b", "a;b", "")) {
            assertThrows(IllegalArgumentException.class, () -> VmCommands.proxmox(bad, Vm.Kind.VM, "104",
                    VmCommands.Verb.START), bad);
        }
        for (String bad : List.of("a", "2a", "a b", "a;b", "current", "")) {
            assertFalse(VmCommands.named(bad), bad);
        }
        assertTrue(VmCommands.named("before-upgrade_2"));
    }

    @Test
    void saysWhyRatherThanWhat() {
        String refused = "error: failed to connect to the hypervisor\nerror: authentication unavailable: no polkit "
                + "agent available to authenticate action 'org.libvirt.unix.manage'";
        assertTrue(Vm.problem(refused).startsWith("authentication unavailable"));
        assertTrue(Vm.refused(refused));
        String down = "error: failed to connect to the hypervisor\nerror: Failed to connect socket to "
                + "'/var/run/libvirt/libvirt-sock': No such file or directory";
        assertTrue(Vm.problem(down).startsWith("Failed to connect socket"));
        assertFalse(Vm.refused(down), "not running is not refused");
        assertEquals("", Vm.problem("Domain 'a' started"));
    }

    @Test
    void readsWhatALibvirtMachineKeeps() {
        Vm.Detail known = Vm.parseLibvirtDetail("""
                @@info
                Autostart:      enable
                Autostart Once: disable
                @@addresses
                 Name       MAC address          Protocol     Address
                -------------------------------------------------------------------------------
                 vnet1      52:54:00:aa:bb:cc    ipv4         192.168.122.40/24
                 lo         00:00:00:00:00:00    ipv4         127.0.0.1/8
                 vnet1      52:54:00:aa:bb:cc    ipv6         fe80::5054:ff:feaa:bbcc/64
                @@snapshots
                 Name    Creation Time               State
                ----------------------------------------------
                 clean   2026-12-20 14:31:34 +0000   shutoff
                 first   2026-12-22 14:31:32 +0000   running
                @@disks
                 Target   Source
                ---------------------------------------------------
                 vda      /var/lib/libvirt/images/old shop.qcow2
                 sda      -
                @@end
                """);
        assertEquals(Boolean.TRUE, known.starts());
        assertEquals(List.of("192.168.122.40"), known.addresses());
        assertEquals(List.of("first", "clean"), known.snapshots().stream().map(Vm.Snapshot::name).toList());
        assertEquals("/var/lib/libvirt/images/old shop.qcow2", known.disks().get(0).source());
        assertEquals("", known.disks().get(1).source());
    }

    @Test
    void readsWhatAProxmoxMachineKeeps() {
        Vm.Detail known = Vm.parseProxmoxDetail("""
                @@config
                {"onboot":1,"scsi0":"local-zfs:vm-101-disk-0,size=120G","ide2":"none,media=cdrom","cores":8}
                @@snapshots
                [{"name":"before-upgrade","snaptime":1797690000},{"name":"current"}]
                @@addresses
                {"result":[{"name":"lo","ip-addresses":[{"ip-address":"127.0.0.1"}]},
                 {"name":"eth0","ip-addresses":[{"ip-address":"192.0.2.40"},{"ip-address":"fe80::1"}]}]}
                @@end
                """);
        assertEquals(Boolean.TRUE, known.starts());
        assertEquals(List.of("192.0.2.40"), known.addresses());
        assertEquals(1, known.snapshots().size());
        assertEquals(List.of("scsi0"), known.disks().stream().map(Vm.Disk::name).toList());
    }
}
