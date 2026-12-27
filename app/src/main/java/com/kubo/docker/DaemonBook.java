package com.kubo.docker;

import static com.kubo.docker.Book.one;
import static com.kubo.i18n.Words.t;

import com.kubo.docker.Book.Kind;

/** What the file of docker itself may say, /etc/docker/daemon.json: for every container that is made after it is read. */
final class DaemonBook {

    private DaemonBook() {
    }

    static Book book() {
        Book book = new Book();
        top(book);
        logOpts(book);
        builder(book);
        return book;
    }

    private static void top(Book book) {
        book.place("",
                one("log-driver", Kind.CHOICE, t("where the log of every new container goes"),
                        "json-file", "local", "journald", "syslog", "none", "fluentd", "gelf", "awslogs", "gcplogs", "splunk"),
                one("log-opts", Kind.PARTS, t("how much of it is kept")),
                one("data-root", Kind.WORD, t("where images, volumes and containers are"), "/var/lib/docker"),
                one("live-restore", Kind.TRUTH, t("containers go on while docker restarts")),
                one("registry-mirrors", Kind.LIST, t("asked before docker hub")),
                one("insecure-registries", Kind.LIST, t("registries reached without encryption")),
                one("dns", Kind.LIST, t("who gives containers the address of a name"), "1.1.1.1"),
                one("dns-search", Kind.LIST, t("the domain added to a short name")),
                one("dns-opts", Kind.LIST, t("how names are asked for")),
                one("default-address-pools", Kind.LIST, t("the addresses new networks are given")),
                one("bip", Kind.WORD, t("the address of the bridge docker makes"), "172.17.0.1/16"),
                one("ip", Kind.WORD, t("who may come in when a port does not say: 127.0.0.1 for this server only"), "127.0.0.1"),
                one("iptables", Kind.TRUTH, t("false: docker opens no port by itself, and containers lose the internet")),
                one("ip6tables", Kind.TRUTH, ""),
                one("ip-forward", Kind.TRUTH, ""),
                one("ip-masq", Kind.TRUTH, ""),
                one("ipv6", Kind.TRUTH, t("with ipv6 too")),
                one("fixed-cidr", Kind.WORD, ""),
                one("fixed-cidr-v6", Kind.WORD, ""),
                one("default-gateway", Kind.WORD, ""),
                one("icc", Kind.TRUTH, t("containers with no network of their own reach each other")),
                one("userland-proxy", Kind.TRUTH, t("a process for each port that is open")),
                one("userns-remap", Kind.WORD, t("root inside is nobody outside"), "default"),
                one("no-new-privileges", Kind.TRUTH, t("no container gains rights while it runs")),
                one("storage-driver", Kind.CHOICE, t("how the layers are kept on the disk"), "overlay2", "btrfs", "zfs", "vfs"),
                one("storage-opts", Kind.LIST, ""),
                one("exec-opts", Kind.LIST, t("how it is run"), "native.cgroupdriver=systemd"),
                one("default-ulimits", Kind.PAIRS, t("how many files and processes each one may open")),
                one("default-shm-size", Kind.SIZE, t("the memory its processes share")),
                one("default-runtime", Kind.WORD, t("what runs them")),
                one("runtimes", Kind.NAMED, t("what may run them")),
                one("max-concurrent-downloads", Kind.FIGURE, t("how many layers are fetched at a time"), "3"),
                one("max-concurrent-uploads", Kind.FIGURE, t("how many layers are sent at a time")),
                one("max-download-attempts", Kind.FIGURE, t("how many times it is tried")),
                one("shutdown-timeout", Kind.FIGURE, t("how many seconds containers have to stop with docker"), "15"),
                one("hosts", Kind.LIST, t("where docker takes its orders")),
                one("group", Kind.WORD, t("the group that may command docker"), "docker"),
                one("tls", Kind.TRUTH, ""),
                one("tlsverify", Kind.TRUTH, t("only those with a certificate command docker")),
                one("tlscacert", Kind.WORD, ""),
                one("tlscert", Kind.WORD, ""),
                one("tlskey", Kind.WORD, ""),
                one("debug", Kind.TRUTH, t("docker tells more in its own log")),
                one("log-level", Kind.CHOICE, t("how much docker tells of itself"), "debug", "info", "warn", "error"),
                one("metrics-addr", Kind.WORD, t("where its figures are read"), "127.0.0.1:9323"),
                one("experimental", Kind.TRUTH, t("with what is not finished yet")),
                one("features", Kind.PAIRS, t("parts of docker turned on or off")),
                one("builder", Kind.PARTS, t("how much of the build cache is kept")),
                one("labels", Kind.LIST, t("words other programs read on it")),
                one("cgroup-parent", Kind.WORD, ""),
                one("containerd", Kind.WORD, ""),
                one("containerd-namespace", Kind.WORD, ""),
                one("default-cgroupns-mode", Kind.CHOICE, "", "private", "host"),
                one("default-ipc-mode", Kind.CHOICE, "", "private", "shareable"),
                one("exec-root", Kind.WORD, ""),
                one("init", Kind.TRUTH, t("a small first process that clears what the others leave")),
                one("init-path", Kind.WORD, ""),
                one("node-generic-resources", Kind.LIST, ""),
                one("pidfile", Kind.WORD, ""),
                one("proxies", Kind.PARTS, t("the proxy docker goes through")),
                one("raw-logs", Kind.TRUTH, ""),
                one("registry", Kind.WORD, ""),
                one("seccomp-profile", Kind.WORD, ""),
                one("selinux-enabled", Kind.TRUTH, ""),
                one("swarm-default-advertise-addr", Kind.WORD, ""),
                one("allow-nondistributable-artifacts", Kind.LIST, ""),
                one("api-cors-header", Kind.WORD, ""),
                one("authorization-plugins", Kind.LIST, ""),
                one("bridge", Kind.WORD, ""),
                one("cdi-spec-dirs", Kind.LIST, ""),
                one("host-gateway-ip", Kind.WORD, ""),
                one("http-proxy", Kind.WORD, ""));
    }

    private static void logOpts(Book book) {
        book.place("log-opts",
                one("max-size", Kind.SIZE, t("how big a file of it may grow"), "10m", "50m"),
                one("max-file", Kind.FIGURE, t("how many of these files are kept"), "3", "5"),
                one("compress", Kind.TRUTH, t("the older files are packed")),
                one("mode", Kind.CHOICE, t("whether it waits until its line is written"), "blocking", "non-blocking"),
                one("tag", Kind.WORD, t("the name its lines are given")),
                one("labels", Kind.WORD, ""),
                one("env", Kind.WORD, ""));
    }

    private static void builder(Book book) {
        book.place("builder",
                one("gc", Kind.PARTS, t("how much of the build cache is kept")),
                one("entitlements", Kind.PARTS, ""));
    }
}
