package com.kubo.model.tools;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * A program Kubo can add to a server: each screen draws more once the ones it works with are there. All of them are optional, none is
 * installed without a click, and the names of the packages are constants here, never typed.
 */
public enum Helper {

    UNZIP("unzip", same("unzip"), use("files", ".zip archives")),
    ZIP("zip", same("zip"), use("files", "makes a .zip")),
    XZ("xz", "xz", with("xz", "apt", "xz-utils"), use("files", ".tar.xz archives")),
    ZSTD("zstd", same("zstd"), use("files", ".tar.zst archives")),
    BZIP2("bzip2", same("bzip2"), use("files", ".tar.bz2 archives")),
    LSOF("lsof", same("lsof"), use("files", "who holds a file open")),
    ACL("getfacl", "acl", same("acl"), use("files", "rights given to one person")),
    FILE("file", same("file"), use("files", "what a file really is")),
    SHELLCHECK("shellcheck", "shellcheck", Map.of("apt", "shellcheck", "dnf", "ShellCheck", "yum", "ShellCheck", "pacman", "shellcheck",
            "zypper", "ShellCheck", "apk", "shellcheck"), use("files", "mistakes of a script")),

    NGINX("nginx", same("nginx"), "80", use("network", "serves sites")),
    UFW("ufw", "ufw", Map.of("apt", "ufw", "dnf", "ufw", "pacman", "ufw", "apk", "ufw"), use("network", "firewall")),
    FAIL2BAN("fail2ban-client", "fail2ban", same("fail2ban"), "", use("network", "bans who guesses passwords")),
    DIG("dig", "dig", Map.of("apt", "bind9-dnsutils", "dnf", "bind-utils", "yum", "bind-utils", "pacman", "bind", "zypper", "bind-utils",
            "apk", "bind-tools"), use("network", "asks a dns server")),
    PING("ping", "ping", with("iputils", "apt", "iputils-ping"), use("network", "does it answer")),
    MTR("mtr", "mtr", with("mtr", "apt", "mtr-tiny"), use("network", "where packets stop")),
    WHOIS("whois", same("whois"), use("network", "whose address it is")),

    DOCKER("docker", "docker", Map.of("apt", "docker.io", "dnf", "moby-engine", "yum", "docker", "pacman", "docker", "zypper", "docker",
            "apk", "docker"), "", use("docker", "runs containers")),
    COMPOSE("docker compose", "compose", Map.of("apt", "docker-compose-v2", "pacman", "docker-compose", "zypper", "docker-compose",
            "apk", "docker-cli-compose"), use("docker", "projects of several containers")),

    POSTGRES("psql", "postgresql", with("postgresql-server", "apt", "postgresql", "pacman", "postgresql", "apk", "postgresql"), "5432",
            use("databases", "sql database")),
    MARIADB("mariadb", "mariadb", with("mariadb", "apt", "mariadb-server", "dnf", "mariadb-server", "yum", "mariadb-server"), "3306",
            use("databases", "the open mysql")),
    REDIS("redis-server", "redis", with("redis", "apt", "redis-server"), "6379", use("databases", "keys kept in memory")),
    SQLITE("sqlite3", "sqlite3", with("sqlite", "apt", "sqlite3", "zypper", "sqlite3"), use("databases", "opens .db files"),
            use("network", "history of the bans")),

    GIT("git", same("git"), use("github", "clones, commits, pushes"), use("files", "what changed in a clone")),
    GH("gh", "gh", with("gh", "pacman", "github-cli", "apk", "github-cli"), use("github", "pull requests and runs")),

    NODE("node", "node.js", Map.of("apt", "nodejs npm", "dnf", "nodejs npm", "yum", "nodejs npm", "pacman", "nodejs npm", "apk",
            "nodejs npm"), use("apps", "javascript apps")),
    PIP("pip3", "pip", with("python3-pip", "apt", "python3-pip python3-venv", "pacman", "python-pip", "apk", "py3-pip"),
            use("apps", "python apps")),
    SUPERVISOR("supervisord", "supervisor", Map.of("apt", "supervisor", "dnf", "supervisor", "yum", "supervisor", "pacman", "supervisor",
            "apk", "supervisor"), "", use("apps", "keeps programs running")),

    SMART("smartctl", "smartmontools", same("smartmontools"), "", use("hardware", "health of the disks")),
    WIREGUARD("wg", "wireguard", same("wireguard-tools"), use("servers", "bridges between servers")),

    CURL("curl", same("curl"), use("shell", "fetches an address")),
    WGET("wget", same("wget"), use("shell", "downloads a file")),
    JQ("jq", same("jq"), use("shell", "reads json")),
    RSYNC("rsync", same("rsync"), use("shell", "copies only what changed")),
    HTOP("htop", same("htop"), use("shell", "processes, live")),
    TMUX("tmux", same("tmux"), use("shell", "survives a disconnect")),
    NETHOGS("nethogs", same("nethogs"), use("shell", "traffic of each program")),
    IFTOP("iftop", same("iftop"), use("shell", "traffic of each connection")),
    ETHTOOL("ethtool", same("ethtool"), use("shell", "speed of a cable")),
    NETSTAT("netstat", "net-tools", same("net-tools"), use("shell", "netstat, ifconfig")),
    CONNTRACK("conntrack", "conntrack", with("conntrack-tools", "apt", "conntrack"), use("shell", "connections through nat"));

    /** What one of Kubo's screens does with it. @param words said with {@code t()} */
    public record Use(String screen, String words) {
    }

    /** The screens in the order they are drawn, the terminal last: Kubo itself calls none of those. */
    public static final List<String> SCREENS = List.of("files", "network", "docker", "databases", "github", "apps", "hardware", "servers",
            "shell");

    private final String binary;
    private final String title;
    private final Map<String, String> packages;
    /** Where it answers once it runs, empty when it answers nowhere; null when nothing is started. */
    private final String port;
    private final List<Use> uses;

    Helper(String binary, Map<String, String> packages, Use... uses) {
        this(binary, binary, packages, null, uses);
    }

    Helper(String binary, Map<String, String> packages, String port, Use... uses) {
        this(binary, binary, packages, port, uses);
    }

    Helper(String binary, String title, Map<String, String> packages, Use... uses) {
        this(binary, title, packages, null, uses);
    }

    Helper(String binary, String title, Map<String, String> packages, String port, Use... uses) {
        this.binary = binary;
        this.title = title;
        this.packages = packages;
        this.port = port;
        this.uses = List.of(uses);
    }

    /** What is looked for on the server. */
    public String binary() {
        return binary;
    }

    public String title() {
        return title;
    }

    /** What it is for, the screen it matters most to first. */
    public List<Use> uses() {
        return uses;
    }

    /** The screen it is drawn beside. */
    public String screen() {
        return uses.getFirst().screen();
    }

    /** Installing it starts something, now and with the server. */
    public boolean starts() {
        return port != null;
    }

    /** Where that answers, empty when nowhere. */
    public String port() {
        return port == null ? "" : port;
    }

    /** The packages to install with this manager, empty when Kubo does not know them. */
    public String packageFor(PackageManager manager) {
        return manager.known() ? packages.getOrDefault(manager.name().toLowerCase(Locale.ROOT), "") : "";
    }

    public static List<Helper> of(String screen) {
        return Arrays.stream(values()).filter(helper -> helper.screen().equals(screen)).toList();
    }

    public static Optional<Helper> called(String binary) {
        return Arrays.stream(values()).filter(helper -> helper.binary.equals(binary)).findFirst();
    }

    private static Use use(String screen, String words) {
        return new Use(screen, words);
    }

    private static Map<String, String> same(String name) {
        return with(name);
    }

    /** The same name everywhere, but for the managers named after it, each followed by its own. */
    private static Map<String, String> with(String name, String... others) {
        Map<String, String> names = new java.util.HashMap<>();
        for (String manager : List.of("apt", "dnf", "yum", "pacman", "zypper", "apk")) {
            names.put(manager, name);
        }
        for (int i = 0; i < others.length; i += 2) {
            names.put(others[i], others[i + 1]);
        }
        return Map.copyOf(names);
    }
}
