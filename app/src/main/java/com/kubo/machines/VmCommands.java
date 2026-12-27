package com.kubo.machines;

import com.kubo.files.ShellQuote;

import java.util.regex.Pattern;

/**
 * The commands Kubo sends to Proxmox and to libvirt.
 *
 * <p>Proxmox is driven through pvesh, its own API on the command line, so a machine on another node of a cluster
 * is reached from here. libvirt is driven through virsh on the system connection. Every name and number is checked
 * against what each platform allows, then quoted: a libvirt name may hold spaces.
 */
public final class VmCommands {

    private static final Pattern NODE = Pattern.compile("[A-Za-z0-9]([A-Za-z0-9.-]{0,62})");
    private static final Pattern VMID = Pattern.compile("[1-9][0-9]{2,8}");
    private static final Pattern DOMAIN = Pattern.compile("[^\\p{Cntrl}/ -][^\\p{Cntrl}/]{0,200}");

    /** What can be asked of a machine. */
    public enum Verb {
        START("start", "start"), SHUTDOWN("shutdown", "shutdown"), REBOOT("reboot", "reboot"),
        STOP("stop", "destroy"), PAUSE("suspend", "suspend"), RESUME("resume", "resume");

        private final String proxmox;
        private final String virsh;

        Verb(String proxmox, String virsh) {
            this.proxmox = proxmox;
            this.virsh = virsh;
        }
    }

    /** What a snapshot may be called: what both platforms take. */
    private static final Pattern SNAPSHOT = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{1,39}");

    /** In English whatever the server speaks: its answers are read. */
    private static final String VIRSH = "LC_ALL=C virsh -c qemu:///system ";

    private VmCommands() {
    }

    /** Which platform is here. */
    public static final String DETECT = "command -v pvesh >/dev/null 2>&1 && echo proxmox; "
            + "command -v virsh >/dev/null 2>&1 && echo libvirt; true";

    /** Every node, virtual machine and container of the Proxmox cluster. */
    public static final String PROXMOX = "pvesh get /cluster/resources --output-format json 2>&1";

    /** The host and every libvirt domain, running or not. */
    public static String libvirt() {
        return "echo '@@host'; hostname; echo '@@node'; " + VIRSH + "nodeinfo 2>&1; echo '@@mem'; " + VIRSH
                + "nodememstats 2>&1; echo '@@stats'; " + VIRSH
                + "domstats --raw --state --cpu-total --balloon --vcpu --block 2>&1; echo '@@names'; " + VIRSH
                + "list --all --uuid --name 2>/dev/null; echo '@@end'; true";
    }

    /** Where Proxmox keeps one machine, on whichever node it lives. */
    private static String path(String node, Vm.Kind kind, String vmid, String rest) {
        if (node == null || !NODE.matcher(node).matches()) {
            throw new IllegalArgumentException("Not a Proxmox node: " + node);
        }
        if (vmid == null || !VMID.matcher(vmid).matches()) {
            throw new IllegalArgumentException("Not a Proxmox id: " + vmid);
        }
        return ShellQuote.quote("/nodes/" + node + "/" + (kind == Vm.Kind.CONTAINER ? "lxc" : "qemu") + "/" + vmid
                + rest);
    }

    private static String domain(String domain) {
        if (domain == null || !DOMAIN.matcher(domain).matches()) {
            throw new IllegalArgumentException("Not a libvirt domain name: " + domain);
        }
        return ShellQuote.quote(domain);
    }

    private static String snapshot(String name) {
        if (!named(name)) {
            throw new IllegalArgumentException("Not a snapshot name: " + name);
        }
        return name;
    }

    /** Whether both platforms take this name for a snapshot. */
    public static boolean named(String snapshot) {
        return snapshot != null && SNAPSHOT.matcher(snapshot).matches() && !snapshot.equals("current");
    }

    /** Asks Proxmox to do something to a machine. */
    public static String proxmox(String node, Vm.Kind kind, String vmid, Verb verb) {
        if (verb == Verb.PAUSE && kind == Vm.Kind.CONTAINER) {
            throw new IllegalArgumentException("A container is not paused this way");
        }
        return "pvesh create " + path(node, kind, vmid, "/status/" + verb.proxmox) + " 2>&1";
    }

    /** Asks libvirt to do something to a domain. */
    public static String virsh(String domain, Verb verb) {
        return VIRSH + verb.virsh + " -- " + domain(domain) + " 2>&1";
    }

    /** Whether a machine starts with its host, its addresses, its snapshots and its disks. */
    public static String proxmoxDetail(String node, Vm.Kind kind, String vmid) {
        String json = " --output-format json 2>/dev/null; ";
        return "echo '@@config'; pvesh get " + path(node, kind, vmid, "/config") + json
                + "echo '@@snapshots'; pvesh get " + path(node, kind, vmid, "/snapshot") + json
                + "echo '@@addresses'; pvesh get " + path(node, kind, vmid, kind == Vm.Kind.CONTAINER ? "/interfaces"
                : "/agent/network-get-interfaces") + json + "echo '@@end'; true";
    }

    /** The same for a libvirt domain; its addresses come from its agent, the leases of the host, or its neighbours. */
    public static String libvirtDetail(String domain) {
        String name = domain(domain);
        return "echo '@@info'; " + VIRSH + "dominfo " + name + " 2>/dev/null; echo '@@addresses'; "
                + "for s in lease agent arp; do " + VIRSH + "domifaddr " + name + " --source \"$s\" 2>/dev/null; done; "
                + "echo '@@snapshots'; " + VIRSH + "snapshot-list " + name + " 2>/dev/null; echo '@@disks'; " + VIRSH
                + "domblklist " + name + " 2>/dev/null; echo '@@end'; true";
    }

    /** Starts a machine with its host, or no longer. */
    public static String proxmoxBoot(String node, Vm.Kind kind, String vmid, boolean starts) {
        return "pvesh set " + path(node, kind, vmid, "/config") + " --onboot " + (starts ? 1 : 0) + " 2>&1";
    }

    public static String virshBoot(String domain, boolean starts) {
        return VIRSH + "autostart " + domain(domain) + (starts ? "" : " --disable") + " 2>&1";
    }

    /** Has the guest say what it uses of its memory, every five seconds, now and after its next start. */
    public static String virshMeasure(String domain) {
        return VIRSH + "dommemstat " + domain(domain) + " --period 5 --live --config 2>&1";
    }

    /** Keeps the state a machine is in, to come back to it. */
    public static String proxmoxKeep(String node, Vm.Kind kind, String vmid, String snapshot) {
        return "pvesh create " + path(node, kind, vmid, "/snapshot") + " --snapname "
                + ShellQuote.quote(snapshot(snapshot)) + " 2>&1";
    }

    public static String virshKeep(String domain, String snapshot) {
        return VIRSH + "snapshot-create-as " + domain(domain) + " " + ShellQuote.quote(snapshot(snapshot)) + " 2>&1";
    }

    /** Puts a machine back in a state that was kept: what it wrote since is lost. */
    public static String proxmoxBack(String node, Vm.Kind kind, String vmid, String snapshot) {
        return "pvesh create " + path(node, kind, vmid, "/snapshot/" + snapshot(snapshot) + "/rollback") + " 2>&1";
    }

    public static String virshBack(String domain, String snapshot) {
        return VIRSH + "snapshot-revert " + domain(domain) + " " + ShellQuote.quote(snapshot(snapshot)) + " 2>&1";
    }

    /** Lets go of a state that was kept; the machine itself stays as it is. */
    public static String proxmoxForget(String node, Vm.Kind kind, String vmid, String snapshot) {
        return "pvesh delete " + path(node, kind, vmid, "/snapshot/" + snapshot(snapshot)) + " 2>&1";
    }

    public static String virshForget(String domain, String snapshot) {
        return VIRSH + "snapshot-delete " + domain(domain) + " " + ShellQuote.quote(snapshot(snapshot)) + " 2>&1";
    }
}
