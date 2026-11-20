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

    /** What some groups give, said once: the reason a person would put an account in them. */
    private static final Map<String, String> MEANING = Map.ofEntries(
            Map.entry("sudo", "becomes root with its own password"),
            Map.entry("wheel", "becomes root with its own password"),
            Map.entry("admin", "becomes root with its own password"),
            Map.entry("docker", "runs containers: as much as root"),
            Map.entry("adm", "reads the system logs"),
            Map.entry("systemd-journal", "reads the whole journal"),
            Map.entry("www-data", "shares the web server's files"),
            Map.entry("lxd", "runs containers: as much as root"),
            Map.entry("libvirt", "runs virtual machines"),
            Map.entry("kvm", "uses the virtualisation device"),
            Map.entry("ssl-cert", "reads the private keys of certificates"),
            Map.entry("staff", "writes in /usr/local"),
            Map.entry("users", "the group of ordinary accounts"));

    public Group {
        name = name == null ? "" : name;
        members = members == null ? List.of() : List.copyOf(members);
    }

    /** What being in it gives, or empty for a group Kubo has no word for. */
    public String meaning() {
        return MEANING.getOrDefault(name, "");
    }

    /** True for a group worth offering: one that means something, or one people made (number 1000 and up). */
    public boolean offered() {
        return MEANING.containsKey(name) || gid >= 1000 && gid < 65534;
    }

    /** True for a group that makes its members as strong as root. */
    public boolean asRoot() {
        return List.of("sudo", "wheel", "admin", "docker", "lxd").contains(name);
    }
}
