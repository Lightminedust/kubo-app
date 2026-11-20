package com.kubo.machines;

import com.kubo.files.ShellQuote;

import java.util.regex.Pattern;

/**
 * The commands Kubo sends to Proxmox and to libvirt.
 *
 * <p>Proxmox is driven through pvesh, its own API on the command line, so a machine on another node of a cluster
 * is reached from here. libvirt is driven through virsh on the system connection. Every name and number is checked
 * against what each platform allows, then quoted.
 */
public final class VmCommands {

    private static final Pattern NODE = Pattern.compile("[A-Za-z0-9]([A-Za-z0-9.-]{0,62})");
    private static final Pattern VMID = Pattern.compile("[1-9][0-9]{2,8}");
    private static final Pattern DOMAIN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.+-]{0,63}");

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

    private static final String VIRSH = "virsh -c qemu:///system ";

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
                + "domstats --raw --state --balloon --vcpu --block 2>&1; echo '@@end'; true";
    }

    /** Asks Proxmox to do something to a machine, on whichever node it lives. */
    public static String proxmox(String node, Vm.Kind kind, String vmid, Verb verb) {
        if (node == null || !NODE.matcher(node).matches()) {
            throw new IllegalArgumentException("Not a Proxmox node: " + node);
        }
        if (vmid == null || !VMID.matcher(vmid).matches()) {
            throw new IllegalArgumentException("Not a Proxmox id: " + vmid);
        }
        if (verb == Verb.PAUSE && kind == Vm.Kind.CONTAINER) {
            throw new IllegalArgumentException("A container is not paused this way");
        }
        String type = kind == Vm.Kind.CONTAINER ? "lxc" : "qemu";
        return "pvesh create " + ShellQuote.quote("/nodes/" + node + "/" + type + "/" + vmid + "/status/"
                + verb.proxmox) + " 2>&1";
    }

    /** Asks libvirt to do something to a domain. */
    public static String virsh(String domain, Verb verb) {
        if (domain == null || !DOMAIN.matcher(domain).matches()) {
            throw new IllegalArgumentException("Not a libvirt domain name: " + domain);
        }
        return VIRSH + verb.virsh + " -- " + ShellQuote.quote(domain) + " 2>&1";
    }
}
