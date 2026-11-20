package com.kubo.model.tools;

import java.util.List;
import java.util.Map;

/**
 * Software Kubo offers to add to a server: what its own screens drive, and a few things people install on day one.
 *
 * <p>All of it is optional. Kubo installs nothing on its own, one click installs one thing, and the package name is
 * always a constant here, never typed.
 *
 * @param binary  what {@code command -v} is asked for
 * @param name    what people call it
 * @param does    what it is for, in a line
 * @param caveat  what installing it changes beyond itself, empty when nothing
 * @param screen  the Kubo screen it brings to life, NONE when it is only handy
 */
public enum Software {

    GIT("git", "git", Group.KUBO, Screen.GITHUB,
            "clone and pull code from github",
            "",
            same("git")),

    GH("gh", "github cli", Group.KUBO, Screen.GITHUB,
            "pull requests and runs, read from the server",
            "needs gh auth login on the server",
            Map.of("apt", "gh", "dnf", "gh", "pacman", "github-cli", "zypper", "gh", "apk", "github-cli")),

    DOCKER("docker", "docker", Group.KUBO, Screen.DOCKER,
            "apps in containers",
            "starts now and at every boot",
            Map.of("apt", "docker.io", "dnf", "moby-engine", "yum", "docker", "pacman", "docker", "zypper", "docker",
                    "apk", "docker")),

    REDIS("redis-server", "redis", Group.KUBO, Screen.REDIS,
            "a fast key value store",
            "starts now, listens on 127.0.0.1 only",
            Map.of("apt", "redis-server", "dnf", "redis", "yum", "redis", "pacman", "redis", "zypper", "redis",
                    "apk", "redis")),

    POSTGRES("psql", "postgresql", Group.KUBO, Screen.DATABASES,
            "the database most apps ask for",
            "starts now, listens on 127.0.0.1 only",
            Map.of("apt", "postgresql", "dnf", "postgresql-server", "yum", "postgresql-server",
                    "pacman", "postgresql", "zypper", "postgresql-server", "apk", "postgresql")),

    MARIADB("mariadb", "mariadb", Group.KUBO, Screen.DATABASES,
            "the open mysql, for wordpress and its kind",
            "starts now, root signs in through the socket only",
            Map.of("apt", "mariadb-server", "dnf", "mariadb-server", "yum", "mariadb-server", "pacman", "mariadb",
                    "zypper", "mariadb", "apk", "mariadb")),

    NGINX("nginx", "nginx", Group.KUBO, Screen.NETWORK,
            "serves sites, stands in front of apps",
            "starts now and answers on port 80",
            same("nginx")),

    SUPERVISOR("supervisord", "supervisor", Group.KUBO, Screen.APPS,
            "keeps programs running",
            "",
            Map.of("apt", "supervisor", "dnf", "supervisor", "yum", "supervisor", "pacman", "supervisor",
                    "apk", "supervisor")),

    UFW("ufw", "ufw", Group.SAFETY, Screen.NETWORK,
            "a firewall kubo draws and edits",
            "installed switched off: nothing is blocked yet",
            Map.of("apt", "ufw", "dnf", "ufw", "pacman", "ufw", "apk", "ufw")),

    FAIL2BAN("fail2ban-client", "fail2ban", Group.SAFETY, Screen.NETWORK,
            "bans who keeps guessing passwords",
            "starts now with a jail for ssh",
            same("fail2ban")),

    NODE("node", "node.js", Group.RUNTIMES, Screen.NONE,
            "javascript apps, npm with it",
            "the version of the distribution, often not the newest",
            Map.of("apt", "nodejs npm", "dnf", "nodejs npm", "yum", "nodejs npm", "pacman", "nodejs npm",
                    "apk", "nodejs npm")),

    PIP("pip3", "python pip", Group.RUNTIMES, Screen.NONE,
            "python packages and venvs",
            "",
            Map.of("apt", "python3-pip python3-venv", "dnf", "python3-pip", "yum", "python3-pip",
                    "pacman", "python-pip", "zypper", "python3-pip", "apk", "py3-pip")),

    HTOP("htop", "htop", Group.HANDY, Screen.NONE,
            "processes, live, in a terminal",
            "",
            same("htop")),

    CURL("curl", "curl", Group.HANDY, Screen.NONE,
            "fetch a url from the server",
            "",
            same("curl")),

    UNZIP("unzip", "unzip", Group.HANDY, Screen.NONE,
            "open zip archives",
            "",
            same("unzip")),

    RSYNC("rsync", "rsync", Group.HANDY, Screen.NONE,
            "copy folders, only what changed",
            "",
            same("rsync")),

    TMUX("tmux", "tmux", Group.HANDY, Screen.NONE,
            "a terminal that survives a disconnect",
            "",
            same("tmux"));

    /** What a group is for, so the page reads as four answers rather than fifteen packages. */
    public enum Group {
        KUBO("for kubo's screens", "each one turns a screen of kubo on"),
        SAFETY("safety", "the firewall and the bans the network screen shows"),
        RUNTIMES("to run apps", "what most apps need before pm2 or supervisor can keep them up"),
        HANDY("handy", "small tools people reach for in a terminal");

        private final String title;
        private final String why;

        Group(String title, String why) {
            this.title = title;
            this.why = why;
        }

        public String title() {
            return title;
        }

        public String why() {
            return why;
        }
    }

    /** The screen a piece of software brings to life. */
    public enum Screen { GITHUB, DOCKER, REDIS, NETWORK, APPS, DATABASES, NONE }

    private final String binary;
    private final String name;
    private final Group group;
    private final Screen screen;
    private final String does;
    private final String caveat;
    private final Map<String, String> packages;

    Software(String binary, String name, Group group, Screen screen, String does, String caveat,
             Map<String, String> packages) {
        this.binary = binary;
        this.name = name;
        this.group = group;
        this.screen = screen;
        this.does = does;
        this.caveat = caveat;
        this.packages = packages;
    }

    private static Map<String, String> same(String name) {
        return Map.of("apt", name, "dnf", name, "yum", name, "pacman", name, "zypper", name, "apk", name);
    }

    public String binary() {
        return binary;
    }

    public String title() {
        return name;
    }

    public Group group() {
        return group;
    }

    public Screen screen() {
        return screen;
    }

    public String does() {
        return does;
    }

    public String caveat() {
        return caveat;
    }

    /** The packages to install with this manager, or empty when Kubo does not know them. */
    public String packageFor(PackageManager manager) {
        return manager.known()
                ? packages.getOrDefault(manager.name().toLowerCase(java.util.Locale.ROOT), "")
                : "";
    }

    public static List<Software> of(Group group) {
        return java.util.Arrays.stream(values()).filter(software -> software.group == group).toList();
    }
}
