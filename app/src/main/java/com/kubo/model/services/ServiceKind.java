package com.kubo.model.services;

import java.util.List;
import java.util.Locale;

/** What a service is for, told by its name: the sign it is drawn with and the shelf it stands on. */
public enum ServiceKind {
    WEB, DATA, CONTAINERS, APP, MAIL, WAY_IN, GUARD, SYSTEM, OTHER;

    private static final List<String> WEBS = List.of("nginx", "apache2", "httpd", "caddy", "haproxy", "traefik",
            "lighttpd", "varnish", "php-fpm", "tomcat");
    private static final List<String> DATAS = List.of("postgresql", "mysql", "mysqld", "mariadb", "redis",
            "redis-server", "valkey", "mongod", "mongodb", "memcached", "elasticsearch", "opensearch", "rabbitmq",
            "rabbitmq-server", "influxdb", "clickhouse-server", "minio", "etcd", "cassandra");
    private static final List<String> HOLDERS = List.of("docker", "containerd", "podman", "libvirtd", "k3s",
            "kubelet", "lxd", "incus", "crio");
    private static final List<String> APPS = List.of("supervisor", "supervisord", "gunicorn", "uwsgi");
    private static final List<String> MAILS = List.of("exim4", "postfix", "dovecot", "opendkim", "rspamd", "sendmail");
    private static final List<String> WAYS_IN = List.of("ssh", "sshd", "openvpn", "wg-quick", "tailscaled",
            "cloudflared", "networkmanager", "systemd-networkd", "networking");
    private static final List<String> GUARDS = List.of("fail2ban", "ufw", "firewalld", "nftables", "iptables",
            "netfilter-persistent", "crowdsec", "apparmor", "auditd");
    private static final List<String> SYSTEMS = List.of("dbus", "dbus-broker", "polkit", "cron", "crond", "atd",
            "rsyslog", "getty", "serial-getty", "console-getty", "user", "user-runtime-dir", "udisks2",
            "accounts-daemon", "chrony", "chronyd", "ntp", "ntpd", "networkd-dispatcher", "unattended-upgrades",
            "packagekit", "upower", "irqbalance", "multipathd", "qemu-guest-agent", "open-vm-tools", "haveged",
            "rtkit-daemon", "modemmanager", "thermald", "acpid", "smartd", "smartmontools", "lvm2-monitor",
            "snapd", "uuidd", "fwupd", "wpa_supplicant", "keyboard-setup", "console-setup", "kmod-static-nodes",
            "e2scrub_reap", "e2scrub_all", "logrotate", "man-db", "dpkg-db-backup", "fstrim", "apt-daily",
            "apt-daily-upgrade", "sysstat", "procps", "grub-common", "setvtrgb", "motd-news", "emergency", "rescue");

    public static ServiceKind of(String unit) {
        String name = bare(unit);
        String base = name.contains("@") ? name.substring(0, name.indexOf('@')) : name;
        if (WEBS.contains(base) || base.matches("php[0-9.]*-fpm")) {
            return WEB;
        }
        if (DATAS.contains(base)) {
            return DATA;
        }
        if (HOLDERS.contains(base)) {
            return CONTAINERS;
        }
        if (APPS.contains(base) || base.startsWith("pm2-")) {
            return APP;
        }
        if (MAILS.contains(base)) {
            return MAIL;
        }
        if (WAYS_IN.contains(base)) {
            return WAY_IN;
        }
        if (GUARDS.contains(base)) {
            return GUARD;
        }
        if (SYSTEMS.contains(base) || base.startsWith("systemd-") || base.startsWith("dbus-")
                || base.startsWith("initrd-") || base.startsWith("plymouth") || base.startsWith("getty-")
                || base.startsWith("modprobe")) {
            return SYSTEM;
        }
        return OTHER;
    }

    private static String bare(String unit) {
        String name = unit == null ? "" : unit.toLowerCase(Locale.ROOT);
        return name.endsWith(".service") ? name.substring(0, name.length() - ".service".length()) : name;
    }
}
