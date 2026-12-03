package com.kubo.model.users;

import java.util.List;
import java.util.Map;

/**
 * A group of the server, as {@code getent group} prints it: its name, its number and the accounts in it.
 *
 * @param members the accounts that have it as a supplementary group; the ones whose primary group it is are not
 *                listed, as getent does not list them
 */
public record Group(String name, int gid, List<String> members) {

    /** What a group is for, which is what decides where it is drawn and in which colour. */
    public enum Kind {
        /** Being in it is being root: sudo, docker, lxd, the disks. */
        ROOT,
        /** It opens part of the system: the logs, the web files, the keys of the certificates. */
        ACCESS,
        /** A group people made to share something, number 1000 and up. */
        PROJECT,
        /** The group of one account alone, made with it and named after it. */
        PRIVATE,
        /** One of the system's own groups that Kubo has nothing to say about. */
        SYSTEM
    }

    /** What some groups give, said once: the reason a person would put an account in them. */
    private static final Map<String, String> MEANING = Map.ofEntries(
            Map.entry("sudo", "root after its own password"),
            Map.entry("wheel", "root after its own password"),
            Map.entry("admin", "root after its own password"),
            Map.entry("docker", "runs containers"),
            Map.entry("lxd", "runs containers"),
            Map.entry("disk", "reads and writes the disks"),
            Map.entry("adm", "reads the system logs"),
            Map.entry("systemd-journal", "reads the whole journal"),
            Map.entry("www-data", "shares the web files"),
            Map.entry("ssl-cert", "reads the tls private keys"),
            Map.entry("shadow", "reads the password hashes"),
            Map.entry("libvirt", "runs virtual machines"),
            Map.entry("kvm", "uses /dev/kvm"),
            Map.entry("staff", "writes in /usr/local"),
            Map.entry("users", "ordinary accounts"));

    /** What being in it opens, in two or three words, for the drawing of an account. */
    private static final Map<String, String> OPENS = Map.ofEntries(
            Map.entry("adm", "the logs"),
            Map.entry("systemd-journal", "the journal"),
            Map.entry("www-data", "the web files"),
            Map.entry("ssl-cert", "the tls keys"),
            Map.entry("shadow", "the password hashes"),
            Map.entry("libvirt", "the vms"),
            Map.entry("kvm", "the vm device"),
            Map.entry("staff", "/usr/local"),
            Map.entry("disk", "the disks"));

    private static final List<String> ROOT_STRONG = List.of("sudo", "wheel", "admin", "docker", "lxd", "disk");

    public Group {
        name = name == null ? "" : name;
        members = members == null ? List.of() : List.copyOf(members);
    }

    /** What being in it gives, or empty for a group Kubo has no word for. */
    public String meaning() {
        return MEANING.getOrDefault(name, "");
    }

    /** What being in it opens, in two or three words, or empty. */
    public String opens() {
        return OPENS.getOrDefault(name, "");
    }

    /** True for a group worth offering: one that means something, or one people made (number 1000 and up). */
    public boolean offered() {
        return MEANING.containsKey(name) || gid >= 1000 && gid < 65534;
    }

    /** True for a group that makes its members as strong as root. */
    public boolean asRoot() {
        return ROOT_STRONG.contains(name);
    }

    /** True for the groups through which sudo itself makes root: sudo, wheel, admin. */
    public boolean sudoGroup() {
        return name.equals("sudo") || name.equals("wheel") || name.equals("admin");
    }

    /**
     * What it is for, among these accounts: the private group of an account is the one named after it whose number
     * is its primary group's.
     */
    public Kind kind(List<Account> accounts) {
        if (asRoot()) {
            return Kind.ROOT;
        }
        if (MEANING.containsKey(name) && !name.equals("users")) {
            return Kind.ACCESS;
        }
        for (Account account : accounts) {
            if (account.name().equals(name) && (account.gid() == gid || account.gid() < 0)) {
                return Kind.PRIVATE;
            }
        }
        if (gid >= 1000 && gid < 65534) {
            return Kind.PROJECT;
        }
        return Kind.SYSTEM;
    }
}
