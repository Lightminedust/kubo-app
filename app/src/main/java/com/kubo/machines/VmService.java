package com.kubo.machines;

import com.kubo.command.CommandEntry;
import com.kubo.command.OnlyReading;
import com.kubo.command.RemoteRunner;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The virtual machines of a server, through Proxmox or libvirt.
 *
 * <p>Proxmox answers to root only. libvirt answers an account in the libvirt group, and root otherwise: Kubo asks
 * as the account first and through root when that is refused and root is on. Methods block: call them off the UI
 * thread.
 */
public final class VmService {

    private static final Duration READ = Duration.ofSeconds(30);
    private static final Duration ACT = Duration.ofSeconds(90);
    /** A snapshot writes the memory of the machine to the disk. */
    private static final Duration KEEP = Duration.ofMinutes(5);

    private final RemoteRunner runner;
    private List<Vm.Platform> platforms = List.of();
    private volatile boolean libvirtAsRoot;
    /** libvirt refused the account while root was off. */
    private volatile boolean refused;

    public VmService(RemoteRunner runner) {
        this.runner = runner;
    }

    /** Which platforms are here; empty when none. */
    public List<Vm.Platform> detect() {
        return OnlyReading.of(() -> detectNow());
    }

    private List<Vm.Platform> detectNow() {
        String output = runner.run(VmCommands.DETECT, READ).answered().output();
        List<Vm.Platform> found = new ArrayList<>();
        if (output.contains("proxmox")) {
            found.add(Vm.Platform.PROXMOX);
        }
        if (output.contains("libvirt")) {
            found.add(Vm.Platform.LIBVIRT);
        }
        platforms = List.copyOf(found);
        return platforms;
    }

    /** True when reading this platform needs root and root is off. */
    public boolean needsRoot(Vm.Platform platform) {
        return !runner.elevated() && (platform == Vm.Platform.PROXMOX || refused);
    }

    public Vm.Inventory read(Vm.Platform platform) {
        return OnlyReading.of(() -> readNow(platform));
    }

    private Vm.Inventory readNow(Vm.Platform platform) {
        if (platform == Vm.Platform.PROXMOX) {
            CommandEntry entry = run(VmCommands.PROXMOX, true, READ);
            Vm.Inventory inventory = Vm.parseProxmox(entry.output());
            if (inventory.hosts().isEmpty() && inventory.machines().isEmpty()) {
                throw new IllegalStateException(problem(entry, com.kubo.i18n.Words.t("{0} did not answer",
                        platform.word())));
            }
            return inventory;
        }
        CommandEntry entry = run(VmCommands.libvirt(), libvirtAsRoot, READ);
        Vm.Inventory inventory = Vm.parseLibvirt(entry.output());
        if (inventory.machines().isEmpty() && !libvirtAsRoot && runner.elevated()
                && !Vm.problem(entry.output()).isEmpty()) {
            libvirtAsRoot = true;
            entry = run(VmCommands.libvirt(), true, READ);
            inventory = Vm.parseLibvirt(entry.output());
        }
        String problem = Vm.problem(entry.output());
        if (inventory.machines().isEmpty() && !problem.isEmpty()) {
            refused = !runner.elevated() && Vm.refused(entry.output());
            throw new IllegalStateException(problem);
        }
        return measured(inventory);
    }

    /** What each libvirt machine had spent at the last reading, and when that was. */
    private final Map<String, long[]> spent = new HashMap<>();

    /** libvirt counts the processor time of a machine: how busy it is comes from two readings. */
    private Vm.Inventory measured(Vm.Inventory read) {
        long now = System.nanoTime();
        List<Vm.Machine> machines = new ArrayList<>();
        synchronized (spent) {
            for (Vm.Machine one : read.machines()) {
                long[] before = one.spent() < 0 ? spent.remove(one.id()) : spent.put(one.id(),
                        new long[]{one.spent(), now});
                boolean known = before != null && one.spent() >= before[0] && now - before[1] > 1_000_000_000L
                        && one.cpus() > 0;
                machines.add(known ? one.busy(Math.min(1, (one.spent() - before[0]) / (double) (now - before[1])
                        / one.cpus())) : one);
            }
        }
        return new Vm.Inventory(read.platform(), read.hosts(), List.copyOf(machines), read.storages());
    }

    /** What is read of one machine once it is picked. */
    public Vm.Detail detail(Vm.Platform platform, Vm.Machine one) {
        return OnlyReading.of(() -> detailNow(platform, one));
    }

    private Vm.Detail detailNow(Vm.Platform platform, Vm.Machine one) {
        return platform == Vm.Platform.PROXMOX ? Vm.parseProxmoxDetail(run(VmCommands.proxmoxDetail(one.node(),
                one.kind(), one.id()), true, READ).output()) : Vm.parseLibvirtDetail(run(VmCommands.libvirtDetail(
                one.id()), libvirtAsRoot, READ).output());
    }

    /** Whether a machine starts with its host. */
    public CommandEntry boot(Vm.Platform platform, Vm.Machine one, boolean starts) {
        return platform == Vm.Platform.PROXMOX ? run(VmCommands.proxmoxBoot(one.node(), one.kind(), one.id(), starts),
                true, ACT) : run(VmCommands.virshBoot(one.id(), starts), libvirtAsRoot, ACT);
    }

    /** libvirt only: a machine says what it uses of its memory once it is asked to. */
    public CommandEntry measure(Vm.Machine one) {
        return run(VmCommands.virshMeasure(one.id()), libvirtAsRoot, ACT);
    }

    /** Keeps the state it is in under a name. */
    public CommandEntry keep(Vm.Platform platform, Vm.Machine one, String snapshot) {
        return platform == Vm.Platform.PROXMOX ? run(VmCommands.proxmoxKeep(one.node(), one.kind(), one.id(),
                snapshot), true, KEEP) : run(VmCommands.virshKeep(one.id(), snapshot), libvirtAsRoot, KEEP);
    }

    public CommandEntry back(Vm.Platform platform, Vm.Machine one, String snapshot) {
        return platform == Vm.Platform.PROXMOX ? run(VmCommands.proxmoxBack(one.node(), one.kind(), one.id(),
                snapshot), true, KEEP) : run(VmCommands.virshBack(one.id(), snapshot), libvirtAsRoot, KEEP);
    }

    public CommandEntry forget(Vm.Platform platform, Vm.Machine one, String snapshot) {
        return platform == Vm.Platform.PROXMOX ? run(VmCommands.proxmoxForget(one.node(), one.kind(), one.id(),
                snapshot), true, KEEP) : run(VmCommands.virshForget(one.id(), snapshot), libvirtAsRoot, KEEP);
    }

    public CommandEntry act(Vm.Platform platform, Vm.Machine machine, VmCommands.Verb verb) {
        if (platform == Vm.Platform.PROXMOX) {
            return run(VmCommands.proxmox(machine.node(), machine.kind(), machine.id(), verb), true, ACT);
        }
        return run(VmCommands.virsh(machine.id(), verb), libvirtAsRoot, ACT);
    }

    public CommandEntry verify(com.kubo.privilege.Privilege.Command command) {
        return runner.verify(command);
    }

    /** Root changed: libvirt is asked as the account again first. */
    public void forgetRoot() {
        libvirtAsRoot = false;
        refused = false;
    }

    private CommandEntry run(String command, boolean asRoot, Duration timeout) {
        if (asRoot && !runner.elevated()) {
            throw new IllegalStateException(com.kubo.i18n.Words.t("this needs root: turn root on"));
        }
        return (asRoot ? runner.asRoot(command, timeout) : runner.run(command, timeout)).answered();
    }

    private static String problem(CommandEntry entry, String otherwise) {
        String problem = Vm.problem(entry.output() + "\n" + entry.error());
        return problem.isEmpty() ? otherwise : problem;
    }
}
