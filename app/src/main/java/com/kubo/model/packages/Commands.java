package com.kubo.model.packages;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The package to install for a command that has another name than it: what is typed first on a server that does not have it. The
 * server itself says whether its sources have that package.
 */
public final class Commands {

    private static final Map<String, String> PACKAGES = new HashMap<>();

    static {
        in("bind9-dnsutils", "dig", "nslookup", "nsupdate", "delv");
        in("bind9-host", "host");
        in("net-tools", "ifconfig", "netstat", "route", "arp");
        in("iproute2", "ip", "ss", "tc", "bridge");
        in("iputils-ping", "ping");
        in("netcat-openbsd", "nc", "netcat");
        in("inetutils-telnet", "telnet");
        in("mtr-tiny", "mtr");
        in("psmisc", "killall", "pstree", "fuser");
        in("procps", "ps", "top", "free", "watch", "pgrep", "pkill", "uptime", "vmstat");
        in("sysstat", "iostat", "sar", "mpstat", "pidstat");
        in("build-essential", "make", "gcc", "g++", "cc");
        in("python3-pip", "pip", "pip3");
        in("python3-venv", "venv");
        in("default-mysql-client", "mysql", "mysqldump");
        in("postgresql-client", "psql", "pg_dump");
        in("redis-tools", "redis-cli");
        in("apache2-utils", "ab", "htpasswd");
        in("gettext-base", "envsubst");
        in("uuid-runtime", "uuidgen");
        in("openssh-client", "scp", "sftp", "ssh-keygen", "ssh-copy-id");
        in("acl", "setfacl", "getfacl");
        in("default-jre-headless", "java");
        in("default-jdk-headless", "javac");
        in("bsd-mailx", "mail");
        in("plocate", "locate", "updatedb");
        in("software-properties-common", "add-apt-repository");
        in("p7zip-full", "7z", "7za");
        in("cron", "crontab");
        in("lm-sensors", "sensors");
        in("smartmontools", "smartctl");
        in("wireguard-tools", "wg", "wg-quick");
        in("ripgrep", "rg");
        in("fd-find", "fd", "fdfind");
        in("vim", "vi");
        in("xz-utils", "xz", "unxz");
        in("bzip2", "bunzip2");
        in("passwd", "useradd", "chpasswd");
        in("docker-compose-v2", "docker-compose");
        in("ncal", "cal");
        in("fail2ban", "fail2ban-client");
    }

    private Commands() {
    }

    private static void in(String pack, String... commands) {
        for (String command : commands) {
            PACKAGES.put(command, pack);
        }
    }

    /** The package that has this command, empty when it is not known or when it has the same name. */
    public static String packageOf(String command) {
        return PACKAGES.getOrDefault(command.strip().toLowerCase(Locale.ROOT), "");
    }
}
