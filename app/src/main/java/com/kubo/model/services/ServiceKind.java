package com.kubo.model.services;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** What a service is for, told by its name: the sign it is drawn with and the shelf it stands on. */
public enum ServiceKind {
    WEB, DATA, CONTAINERS, APP, MAIL,
    /** What others put files on, or take them from. */
    FILES,
    /** What gives names and addresses, or carries the traffic of others. */
    NETWORK,
    /** What keeps measures and shows them. */
    WATCH,
    /** What only measures the server it stands on, for somebody else to look at. */
    GAUGE, WAY_IN, GUARD, SYSTEM, OTHER;

    private static final List<String> WEBS = List.of("nginx", "apache2", "httpd", "caddy", "haproxy", "traefik",
            "lighttpd", "varnish", "varnishd", "php-fpm", "tomcat", "envoy", "openresty", "litespeed", "lshttpd",
            "nginx-proxy-manager", "nginx-unprivileged", "nginx-proxy", "swag");
    private static final List<String> DATAS = List.of("postgresql", "postgres", "postmaster", "postgis", "pgvector",
            "timescaledb", "pgbouncer", "pgpool", "pgpool2", "patroni", "mysql", "mysqld", "mariadb", "mariadbd",
            "percona", "percona-server", "proxysql", "maxscale", "redis", "redis-server", "redis-sentinel",
            "redis-stack", "redis-stack-server", "valkey", "valkey-server", "keydb", "keydb-server", "dragonfly",
            "mongod", "mongos", "mongo", "mongodb", "mongodb-community-server", "memcached", "elasticsearch",
            "opensearch", "solr", "meilisearch", "typesense", "rabbitmq", "rabbitmq-server", "kafka", "zookeeper",
            "nats", "nats-server", "mosquitto", "eclipse-mosquitto", "emqx", "influxdb", "influxd", "questdb",
            "clickhouse", "clickhouse-server", "minio", "etcd", "cassandra", "scylla", "cockroach", "cockroachdb",
            "couchdb", "neo4j", "arangodb", "rethinkdb", "qdrant", "weaviate", "milvus", "mssql-server", "sqlservr");
    private static final List<String> HOLDERS = List.of("docker", "dockerd", "docker-proxy", "containerd", "podman",
            "libvirtd", "k3s", "k3s-agent", "k3s-server", "kubelet", "kubelite", "kube-apiserver", "kube-proxy",
            "kube-scheduler", "kube-controller", "kube-controller-manager", "lxd", "incus", "incusd", "crio",
            "cri-dockerd", "portainer", "portainer-ce", "portainer-ee", "registry", "docker-registry", "harbor");
    private static final List<String> APPS = List.of("supervisor", "supervisord", "gunicorn", "uwsgi");
    private static final List<String> MAILS = List.of("exim4", "exim", "postfix", "dovecot", "opendkim", "opendmarc",
            "rspamd", "sendmail", "spamd", "spamassassin", "amavis", "amavisd", "clamd", "clamav-daemon", "postgrey",
            "cyrus-imapd", "stalwart", "stalwart-mail", "maddy", "docker-mailserver");
    private static final List<String> FILE_KEEPERS = List.of("smbd", "smb", "samba", "nmbd", "nfs-server",
            "nfs-kernel-server", "nfsd", "vsftpd", "proftpd", "pure-ftpd", "sftpgo", "rsync", "rsyncd", "syncthing",
            "rest-server", "tgtd", "netatalk", "afpd", "seafile", "filebrowser");
    private static final List<String> NETWORKS = List.of("named", "bind", "bind9", "unbound", "dnsmasq", "pihole",
            "pihole-ftl", "adguardhome", "coredns", "pdns", "pdns-server", "pdns-recursor", "knot", "nsd", "coturn",
            "turnserver", "isc-dhcp-server", "kea-dhcp4-server", "squid", "tor", "zerotier-one", "headscale",
            "netbird", "wg-easy", "freeradius", "frps", "frpc", "keepalived");
    private static final List<String> GAUGES = List.of("node-exporter", "zabbix-agent", "zabbix-agent2",
            "zabbix-agentd", "netdata", "telegraf", "promtail", "alloy", "grafana-agent", "datadog-agent",
            "newrelic-infra", "nrpe", "nagios-nrpe-server", "munin-node", "check-mk-agent", "cadvisor", "collectd",
            "filebeat", "metricbeat", "fluentd", "fluent-bit", "td-agent", "otelcol", "snmpd", "monit", "glances",
            "beszel-agent", "wazuh-agent", "pmcd");
    private static final Pattern EXPORTER = Pattern.compile(".*-export(er?)?(-.*)?");
    private static final List<String> WATCHERS = List.of("grafana", "grafana-server", "prometheus", "alertmanager",
            "prometheus-alertmanager", "pushgateway", "loki", "tempo", "mimir", "thanos", "victoria-metrics",
            "victoriametrics", "vmagent", "vmalert", "zabbix-server", "nagios", "icinga2", "uptime-kuma", "gatus",
            "statping", "healthchecks", "kibana", "graylog", "jaeger", "zipkin", "logstash", "beszel", "scrutiny",
            "dozzle", "librenms");
    private static final List<String> WAYS_IN = List.of("ssh", "sshd", "openvpn", "wg-quick", "tailscaled",
            "cloudflared", "networkmanager", "systemd-networkd", "networking");
    private static final List<String> GUARDS = List.of("fail2ban", "ufw", "firewalld", "nftables", "iptables",
            "netfilter-persistent", "crowdsec", "apparmor", "auditd");
    private static final List<String> SYSTEMS = List.of("dbus", "dbus-broker", "polkit", "cron", "crond", "atd",
            "rsyslog", "getty", "serial-getty", "console-getty", "user", "user-runtime-dir", "udisks2",
            "accounts-daemon", "chrony", "chronyd", "ntp", "ntpd", "networkd-dispatcher", "unattended-upgrades",
            "packagekit", "upower", "irqbalance", "multipathd", "qemu-guest-agent", "open-vm-tools", "haveged",
            "rtkit-daemon", "modemmanager", "thermald", "acpid", "smartd", "smartmontools", "lvm2-monitor",
            "snapd", "uuidd", "fwupd", "wpa-supplicant", "keyboard-setup", "console-setup", "kmod-static-nodes",
            "e2scrub-reap", "e2scrub-all", "logrotate", "man-db", "dpkg-db-backup", "fstrim", "apt-daily",
            "apt-daily-upgrade", "sysstat", "procps", "grub-common", "setvtrgb", "motd-news", "emergency", "rescue",
            "cups", "cupsd", "cups-browsed", "rpcbind", "rpc-statd", "rpc.statd", "avahi-daemon", "xinetd", "inetd",
            "epmd");

    public static ServiceKind of(String unit) {
        // The one Windows holds its registry in, with its capital: the store of images is written without.
        if ("Registry".equals(unit)) {
            return SYSTEM;
        }
        String base = base(unit);
        if (WEBS.contains(base) || base.matches("php[0-9.]*-fpm[0-9.]*") || base.matches("tomcat[0-9]+")) {
            return WEB;
        }
        if (GAUGES.contains(base) || EXPORTER.matcher(base).matches()) {
            return GAUGE;
        }
        if (WATCHERS.contains(base)) {
            return WATCH;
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
        if (FILE_KEEPERS.contains(base)) {
            return FILES;
        }
        if (NETWORKS.contains(base)) {
            return NETWORK;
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

    /** What a container is for, told by its image: "docker.io/library/postgres:16-alpine" is a database. */
    public static ServiceKind ofImage(String image) {
        String name = image == null ? "" : image.strip().replaceFirst("@.*$", "");
        name = name.substring(name.lastIndexOf('/') + 1);
        int tag = name.indexOf(':');
        return of(tag < 0 ? name : name.substring(0, tag));
    }

    /** "postgresql" for "postgresql@17-main.service", and for "postgresql-17" as Red Hat calls it. */
    private static String base(String unit) {
        String name = unit == null ? "" : unit.toLowerCase(Locale.ROOT);
        name = name.endsWith(".service") ? name.substring(0, name.length() - ".service".length()) : name;
        name = name.contains("@") ? name.substring(0, name.indexOf('@')) : name;
        return name.replace('_', '-').replaceFirst("(?<=[a-z])-[0-9][0-9.]*$", "");
    }
}
