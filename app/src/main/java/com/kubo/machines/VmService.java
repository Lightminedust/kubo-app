package com.kubo.machines;

import com.kubo.command.CommandEntry;
import com.kubo.command.RemoteRunner;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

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

    private final RemoteRunner runner;
    private List<Vm.Platform> platforms = List.of();
    private boolean libvirtAsRoot;

    public VmService(RemoteRunner runner) {
        this.runner = runner;
    }

    /** Which platforms are here; empty when none. */
    public List<Vm.Platform> detect() {
        String output = runner.run(VmCommands.DETECT, READ).output();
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
        return platform == Vm.Platform.PROXMOX && !runner.elevated();
    }

    public Vm.Inventory read(Vm.Platform platform) {
        if (platform == Vm.Platform.PROXMOX) {
            CommandEntry entry = run(VmCommands.PROXMOX, true, READ);
            Vm.Inventory inventory = Vm.parseProxmox(entry.output());
            if (inventory.hosts().isEmpty() && inventory.machines().isEmpty()) {
                throw new IllegalStateException(problem(entry, "proxmox did not answer"));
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
            throw new IllegalStateException(problem);
        }
        return inventory;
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
    }

    private CommandEntry run(String command, boolean asRoot, Duration timeout) {
        if (asRoot && !runner.elevated()) {
            throw new IllegalStateException("this needs root: turn root on");
        }
        CommandEntry entry = asRoot ? runner.asRoot(command, timeout) : runner.run(command, timeout);
        if (!entry.ran()) {
            throw new IllegalStateException("the server did not answer");
        }
        return entry;
    }

    private static String problem(CommandEntry entry, String otherwise) {
        String problem = Vm.problem(entry.output() + "\n" + entry.error());
        return problem.isEmpty() ? otherwise : problem;
    }
}
