package com.kubo.ui.packages;

import com.kubo.model.packages.PackageBook;
import com.kubo.model.packages.PackageLook;
import com.kubo.model.packages.PackagesReport;
import com.kubo.model.packages.Trust;
import com.kubo.model.packages.Uses;
import com.kubo.packages.PackageReading;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * The servers the previews are drawn with. What dpkg, apt and gpg would answer is written out and read by the same parsers as a
 * real answer.
 */
final class PackagesSample {

    /** @param looks what is read of each package that is picked, by name */
    record Server(PackagesReport report, Uses uses, Map<String, PackageLook> looks, Trust trust) {

        PackageBook book() {
            return new PackageBook(report, uses);
        }

        /** The same one, for an account that may not see what the others run. */
        Server unseen() {
            return new Server(report, Uses.UNREAD, looks, trust);
        }

        /** The same one, asked before what runs was looked at. */
        PackageBook early() {
            return new PackageBook(report, Uses.UNREAD);
        }
    }

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm:ss");
    /** The clock of these servers, in their own time. */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 25, 14, 20, 0);

    private PackagesSample() {
    }

    // What a server says, written as it says it

    /** One server being written. */
    private static final class Written {

        private final Map<String, StringBuilder> parts = new LinkedHashMap<>();
        private final Map<String, String> versions = new HashMap<>();
        private final Random random = new Random(7);
        private String suite = "noble";
        private long fetched;
        private final List<String> newer = new ArrayList<>();
        private final List<String> along = new ArrayList<>();
        private final List<String> spare = new ArrayList<>();
        private final List<String> back = new ArrayList<>();
        private final StringBuilder addresses = new StringBuilder();
        private String problem = "";

        Written(String system, String id, String code, String kernel) {
            suite = code;
            for (String part : List.of("now", "support", "room", "downloads", "packages", "written", "automatic", "apt", "units", "active",
                    "scripts", "containers", "ports", "restart", "aside", "busy", "index", "habits", "sources", "history")) {
                parts.put(part, new StringBuilder());
            }
            say("now", "%d +0100", epoch(NOW)).say("now", "apt 2.8.3").say("now", "arch amd64").say("now", "kernel %s", kernel)
                    .say("now", "up %d", 23 * 86400 + 5200).say("now", "born %d", epoch(NOW.minusDays(412))).say("now", "systemd yes")
                    .say("now", "os %s", system).say("now", "id %s", id).say("now", "code %s", code);
            say("index", "%d /var/lib/apt/periodic/update-success-stamp", epoch(NOW.minusHours(5)));
        }

        Written say(String part, String line, Object... values) {
            parts.get(part).append(values.length == 0 ? line : String.format(Locale.ROOT, line, values)).append('\n');
            return this;
        }

        Written support(String columns, String line) {
            return say("support", columns).say("support", line);
        }

        Written disk(long total, long free) {
            for (String path : List.of("/", "/usr", "/var", "/var/cache/apt/archives")) {
                say("room", "/dev/vda1 %d %d %s", total << 20, free << 10, path);
            }
            return this;
        }

        /**
         * A package.
         *
         * @param written what goes before it: "asked" for one that was asked for, "rc", "hi", "iF" for how it is; "needed" otherwise
         * @param needs   what it cannot do without, as dpkg writes it
         */
        Written pack(String written, String name, String source, String version, long kb, String section, String needs, String about) {
            boolean asked = written.contains("asked");
            String status = written.contains("rc") ? "rc " : written.contains("held") ? "hi " : written.contains("half") ? "iF " : "ii ";
            String priority = written.contains("core") ? "important" : "optional";
            say("packages", name + "\tamd64\t" + version + "\t" + kb + "\t" + section + "\t" + priority + "\t" + (written.contains("essential")
                    ? "yes" : "no") + "\t" + status + "\t" + source + "\t\t" + needs + "\t\t\t" + about);
            LocalDateTime at = written.contains("core") ? NOW.minusDays(420) : NOW.minusDays(300 - versions.size() % 180);
            say("written", "%d %s", epoch(at), name);
            if (!asked) {
                say("automatic", name + " amd64");
            }
            versions.put(name, version);
            if (!status.startsWith("rc")) {
                say("apt", "L %s/%s,now %s amd64 [installed%s]", name, suite, version, written.contains("local") ? ",local" : asked ? ""
                        : ",automatic");
            }
            return this;
        }

        /** Libraries and pieces of the system nobody picks: their names, and sizes that go with them. */
        Written pieces(String section, String names, String about) {
            for (String name : names.strip().split("\\s+")) {
                pack("core", name, name.replaceFirst("(t64|\\d+(-\\d+)?)$", ""), (1 + random.nextInt(9)) + "." + random.nextInt(20) + "."
                        + random.nextInt(9) + "-" + (1 + random.nextInt(6)) + "ubuntu" + random.nextInt(4), 60 + random.nextInt(random
                        .nextInt(6) == 0 ? 9000 : 700), section, "", about);
            }
            return this;
        }

        /** A new version one of its sources has. */
        Written newer(String name, String to, String suites, String address, long bytes) {
            say("apt", "L %s/%s %s amd64 [upgradable from: %s]", name, suites, to, versions.get(name));
            newer.add(name);
            return fetch(name, to, address, bytes);
        }

        Written along(String name, String to, String address, long bytes) {
            along.add(name);
            return fetch(name, to, address, bytes);
        }

        private Written fetch(String name, String to, String address, long bytes) {
            fetched += bytes;
            addresses.append("P '").append(address).append('/').append(name).append('_').append(to.replace(":", "%3a").replace("~", "%7e"))
                    .append("_amd64.deb' ").append(name).append('_').append(to.replace(":", "%3a")).append("_amd64.deb ").append(bytes)
                    .append(" SHA256:0\n");
            return this;
        }

        /** A former version its source still has. */
        Written former(String name, String version) {
            return say("apt", "L %s/%s %s amd64", name, suite, version);
        }

        Written back(String name, String to, String suites) {
            say("apt", "L %s/%s %s amd64 [upgradable from: %s]", name, suites, to, versions.get(name));
            back.add(name);
            return this;
        }

        Written spare(String... names) {
            spare.addAll(List.of(names));
            return this;
        }

        Written problem(String words) {
            problem = words;
            return this;
        }

        Written service(String pack, String unit, boolean active, boolean again) {
            say("units", "%s %s.service", pack, unit);
            if (active) {
                say("active", "%s.service", unit.endsWith("@") ? unit + "16-main" : unit);
            }
            if (again) {
                say("scripts", "%s.postinst _dh_action=restart", pack).say("scripts", "%s.postinst deb-systemd-invoke $_dh_action '%s.service'",
                        pack, unit);
            }
            return this;
        }

        Written port(int port, String unit, String program, boolean near) {
            return say("ports", "tcp LISTEN 0 511 %s:%d 0.0.0.0:* users:((\"%s\",pid=%d,fd=5)) ino:%d sk:1 cgroup:/system.slice/%s.service <->",
                    near ? "127.0.0.1" : "0.0.0.0", port, program, 900 + port % 97, 13000 + port, unit);
        }

        /** @param words "Install", "Upgrade" or "Remove", then the packages as apt writes them, one after the other */
        Written did(LocalDateTime at, String command, String by, String error, String... words) {
            say("history", "").say("history", "Start-Date: %s", STAMP.format(at)).say("history", "Commandline: %s", command);
            if (!by.isEmpty()) {
                say("history", "Requested-By: %s (1000)", by);
            }
            for (int i = 0; i + 1 < words.length; i += 2) {
                say("history", words[i] + ": " + words[i + 1]);
            }
            if (!error.isEmpty()) {
                say("history", "Error: %s", error);
            }
            return say("history", "End-Date: %s", STAMP.format(at.plusSeconds(20)));
        }

        PackagesReport read() {
            StringBuilder plan = parts.get("apt");
            for (String line : List.of("Reading package lists...", "Building dependency tree...", "Reading state information...",
                    "Calculating upgrade...")) {
                plan.append("P ").append(line).append('\n');
            }
            named(plan, "The following packages were automatically installed and are no longer required:", spare);
            named(plan, "The following packages have been kept back:", back);
            named(plan, "The following NEW packages will be installed:", along);
            named(plan, "The following packages will be upgraded:", newer);
            plan.append(String.format(Locale.ROOT, "P %d upgraded, %d newly installed, 0 to remove and %d not upgraded.%n", newer.size(), along
                    .size(), back.size()).replace("\r", ""));
            plan.append(String.format(Locale.ROOT, "P Need to get %.1f MB of archives.\n", fetched / 1e6));
            plan.append(String.format(Locale.ROOT, "P After this operation, %.0f MB of additional disk space will be used.\n",
                    along.isEmpty() ? fetched / 9e6 : fetched / 1e6 * 1.7));
            plan.append(addresses);
            if (!problem.isEmpty()) {
                plan.append("P E: ").append(problem).append('\n');
            }
            StringBuilder all = new StringBuilder();
            parts.forEach((name, text) -> all.append("@@").append(name).append('\n').append(text));
            return PackageReading.report(all.append("@@end\n").toString());
        }

        private static void named(StringBuilder plan, String title, List<String> names) {
            if (!names.isEmpty()) {
                plan.append("P ").append(title).append('\n');
                names.forEach(name -> plan.append("P   ").append(name).append('\n'));
            }
        }
    }

    private static long epoch(LocalDateTime at) {
        return at.toEpochSecond(ZoneOffset.ofHours(1));
    }

    private static final String ARCHIVE = "http://archive.ubuntu.com/ubuntu/pool/main/";
    private static final String DOCKER = "https://download.docker.com/linux/ubuntu/dists/noble/pool/stable/amd64";
    private static final String COLUMNS = "version,codename,series,created,release,eol,eol-server,eol-esm";
    private static final String NOBLE = "24.04 LTS,Noble Numbat,noble,2023-10-12,2024-04-25,2029-05-31,2029-05-31,2034-04-25";

    private static final String LIBRARIES = "libacl1 libattr1 libaudit1 libblkid1 libbz2-1.0 libcap2 libcap-ng0 libcom-err2 libcrypt1 "
            + "libdb5.3t64 libdebconfclient0 libelf1t64 libevent-core-2.1-7t64 libexpat1 libext2fs2t64 libfdisk1 libffi8 libgcrypt20 "
            + "libgdbm6t64 libgmp10 libgpg-error0 libhogweed6t64 libicu74 libidn2-0 libjansson4 libjson-c5 libkeyutils1 libkmod2 "
            + "liblz4-1 liblzma5 libmnl0 libmount1 libncursesw6 libnettle8t64 libnewt0.52 libnftables1 libnghttp2-14 libnl-3-200 "
            + "libp11-kit0 libpam-modules libpam-runtime libpam0g libpcap0.8t64 libpcre2-8-0 libpng16-16t64 libpopt0 libproc2-0 libpsl5t64 "
            + "libreadline8t64 librtmp1 libsasl2-2 libseccomp2 libselinux1 libsemanage2 libsepol2 libslang2 libsmartcols1 libsqlite3-0 "
            + "libss2 libssh-4 libtasn1-6 libtinfo6 libtirpc3t64 libudev1 libunistring5 liburcu8t64 libuuid1 libuv1t64 libwrap0 libxtables12 "
            + "libxxhash0 libyaml-0-2 libzstd1 libbrotli1 libpq5 libxslt1.1 libgd3 libjemalloc2 liblua5.1-0 libhiredis1.1.0 libsodium23 "
            + "libmaxminddb0 libnginx-mod-http-geoip2 libslirp0 libltdl7 libxml2 libgnutls30t64 libsystemd0 libcares2 libperl5.38t64";
    private static final String SYSTEM = "adduser apparmor base-passwd bash-completion bsdutils busybox-initramfs ca-certificates "
            + "console-setup cron cron-daemon-common dash dbus dbus-daemon debconf debianutils diffutils distro-info-data dmsetup "
            + "e2fsprogs efibootmgr fdisk file findutils fuse3 gawk gettext-base gpgv grep groff-base grub-common grub-efi-amd64-bin gzip "
            + "hostname init init-system-helpers initramfs-tools iproute2 iptables iputils-ping kbd keyboard-configuration kmod less "
            + "linux-base locales login logrotate logsave lsb-release lshw lsof lvm2 man-db mawk mount multipath-tools ncurses-base "
            + "ncurses-bin netbase netcat-openbsd netplan.io networkd-dispatcher nftables openssh-client packagekit parted passwd "
            + "pciutils perl-base polkitd procps psmisc rsync rsyslog sed sensible-utils sg3-utils sudo sysvinit-utils tar thermald "
            + "tzdata-legacy udev usbutils util-linux uuid-runtime wget whiptail xz-utils zlib1g zstd ubuntu-minimal ubuntu-standard "
            + "ubuntu-server ubuntu-keyring update-manager-core snapd squashfs-tools ssh-import-id sosreport strace tcpdump time tnftp";
    private static final String PYTHON = "python3-apt python3-attr python3-blinker python3-certifi python3-cffi-backend python3-chardet "
            + "python3-click python3-colorama python3-configobj python3-cryptography python3-dbus python3-distro python3-distupgrade "
            + "python3-gi python3-idna python3-jinja2 python3-json-pointer python3-jsonpatch python3-jsonschema python3-jwt python3-launchpadlib "
            + "python3-lazr.uri python3-markupsafe python3-netplan python3-oauthlib python3-openssl python3-parsedatetime python3-pkg-resources "
            + "python3-problem-report python3-requests python3-rich python3-serial python3-six python3-software-properties python3-systemd "
            + "python3-tz python3-update-manager python3-urllib3 python3-wadllib python3-yaml python3-acme python3-josepy python3-certbot";

    /** What every one of them has: the system, and what it is reached through. */
    private static Written ubuntu(String kernel) {
        Written server = new Written("Ubuntu 24.04.3 LTS", "ubuntu", "noble", kernel).support(COLUMNS, NOBLE);
        server.pieces("libs", LIBRARIES, "shared library").pieces("admin", SYSTEM, "part of the system").pieces("python", PYTHON,
                "Python 3 module");
        return server.pack("core essential", "libc6", "glibc", "2.39-0ubuntu8.6", 13580, "libs", "", "GNU C Library: Shared libraries")
                .pack("core", "libssl3t64", "openssl", "3.0.13-0ubuntu3.6", 7016, "libs", "libc6", "Secure Sockets Layer toolkit - shared libraries")
                .pack("core", "openssl", "openssl", "3.0.13-0ubuntu3.6", 2048, "utils", "libc6, libssl3t64",
                        "Secure Sockets Layer toolkit - cryptographic utility")
                .pack("core", "systemd", "systemd", "255.4-1ubuntu8.11", 11240, "admin", "libc6, libssl3t64", "system and service manager")
                .pack("core", "bash", "bash", "5.2.21-2ubuntu4", 1896, "shells", "libc6", "GNU Bourne Again SHell")
                .pack("core", "apt", "apt", "2.8.3", 4320, "admin", "libc6", "commandline package manager")
                .pack("core", "python3.12-minimal", "python3.12", "3.12.3-1ubuntu0.8", 9012, "python", "libc6, libssl3t64",
                        "Minimal subset of the Python language (version 3.12)")
                .pack("core", "python3.12", "python3.12", "3.12.3-1ubuntu0.8", 640, "python", "python3.12-minimal",
                        "Interactive high-level object-oriented language (version 3.12)")
                .pack("core", "tzdata", "tzdata", "2026b-0ubuntu0.24.04", 1340, "localization", "", "time zone and daylight-saving time data")
                .pack("asked core", "openssh-server", "openssh", "1:9.6p1-3ubuntu13.14", 1840, "net", "libc6, libssl3t64",
                        "secure shell (SSH) server, for secure access from remote machines")
                .service("openssh-server", "ssh", true, true).service("systemd", "systemd-journald", true, false)
                .service("systemd", "systemd-resolved", true, false).service("systemd", "systemd-networkd", true, false)
                .service("cron", "cron", true, true).service("rsyslog", "rsyslog", true, true).service("dbus", "dbus", true, false)
                .port(22, "ssh", "sshd", false);
    }

    private static final String SOURCES = """
            @@file /etc/apt/sources.list.d/ubuntu.sources
            Types: deb
            URIs: http://archive.ubuntu.com/ubuntu
            Suites: noble noble-updates noble-backports
            Components: main restricted universe multiverse
            Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg

            Types: deb
            URIs: http://security.ubuntu.com/ubuntu
            Suites: noble-security
            Components: main restricted universe multiverse
            Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg

            """;
    private static final String MORE_SOURCES = """
            @@file /etc/apt/sources.list.d/docker.list
            deb [arch=amd64 signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu noble stable

            @@file /etc/apt/sources.list.d/nodesource.list
            deb [signed-by=/etc/apt/keyrings/nodesource.gpg] https://deb.nodesource.com/node_22.x nodistro main

            @@file /etc/apt/sources.list.d/git-core.list
            deb https://ppa.launchpadcontent.net/git-core/ppa/ubuntu jammy main

            @@file /etc/apt/sources.list.d/grafana.list
            deb [signed-by=/etc/apt/keyrings/grafana.gpg] https://apt.grafana.com stable main

            @@file /etc/apt/sources.list.d/pgdg.list
            # deb [signed-by=/etc/apt/keyrings/pgdg.asc] https://apt.postgresql.org/pub/repos/apt noble-pgdg main

            """;

    /** The one most previews are drawn with: a small company runs its shop on it, and nobody looked at it for a while. */
    static Server shop() {
        Written server = programs(ubuntu("6.8.0-87-generic").disk(80, 31 * 1024));
        server.newer("libssl3t64", "3.0.13-0ubuntu3.7", "noble-updates,noble-security", ARCHIVE + "o/openssl", 1_940_000)
                .newer("openssl", "3.0.13-0ubuntu3.7", "noble-updates,noble-security", ARCHIVE + "o/openssl", 1_002_000)
                .newer("curl", "8.5.0-2ubuntu10.7", "noble-updates,noble-security", ARCHIVE + "c/curl", 226_800)
                .newer("libcurl4t64", "8.5.0-2ubuntu10.7", "noble-updates,noble-security", ARCHIVE + "c/curl", 341_500)
                .newer("linux-image-generic", "6.8.0-90.91", "noble-updates,noble-security", ARCHIVE + "l/linux-meta", 9_900)
                .newer("linux-headers-generic", "6.8.0-90.91", "noble-updates,noble-security", ARCHIVE + "l/linux-meta", 9_800)
                .newer("linux-generic", "6.8.0-90.91", "noble-updates,noble-security", ARCHIVE + "l/linux-meta", 1_700)
                .along("linux-image-6.8.0-90-generic", "6.8.0-90.91", ARCHIVE + "l/linux-signed", 14_800_000)
                .along("linux-modules-6.8.0-90-generic", "6.8.0-90.91", ARCHIVE + "l/linux", 39_600_000)
                .along("linux-headers-6.8.0-90-generic", "6.8.0-90.91", ARCHIVE + "l/linux", 3_700_000)
                .newer("nginx", "1.24.0-2ubuntu7.6", "noble-updates", ARCHIVE + "n/nginx", 521_000)
                .newer("nginx-common", "1.24.0-2ubuntu7.6", "noble-updates", ARCHIVE + "n/nginx", 43_500)
                .newer("docker-ce", "5:29.1.3-1~ubuntu.24.04~noble", "noble", DOCKER, 21_300_000)
                .newer("docker-ce-cli", "5:29.1.3-1~ubuntu.24.04~noble", "noble", DOCKER, 16_200_000)
                .newer("containerd.io", "2.2.1-1~ubuntu.24.04~noble", "noble", DOCKER, 23_400_000)
                .newer("tzdata", "2026c-0ubuntu0.24.04", "noble-updates", ARCHIVE + "t/tzdata", 276_000)
                .newer("vim", "2:9.1.0016-1ubuntu7.10", "noble-updates", ARCHIVE + "v/vim", 1_880_000)
                .newer("vim-runtime", "2:9.1.0016-1ubuntu7.10", "noble-updates", ARCHIVE + "v/vim", 7_280_000)
                .back("nodejs", "22.22.0-1nodesource1", "nodistro");
        server.say("restart", "asked").say("restart", "linux-image-6.8.0-88-generic").say("restart", "linux-base");
        server.say("aside", "%d /etc/nginx/nginx.conf.dpkg-dist", epoch(NOW.minusDays(40)))
                .say("aside", "%d /etc/ssh/sshd_config.ucf-dist", epoch(NOW.minusDays(131)));
        server.spare("linux-image-6.8.0-79-generic", "linux-modules-6.8.0-79-generic", "linux-headers-6.8.0-79-generic", "libllvm17t64",
                "libmysqlclient21");
        server.pack("rc", "apache2", "apache2", "2.4.58-1ubuntu8.7", 540, "httpd", "", "Apache HTTP Server")
                .pack("rc", "php8.3-fpm", "php8.3", "8.3.6-0ubuntu0.24.04.5", 5120, "php", "", "server-side, HTML-embedded scripting language");
        List<String> fetched = List.of((LIBRARIES + " " + SYSTEM).split("\\s+")).subList(20, 58);
        for (int i = 0; i < fetched.size(); i++) {
            server.say("downloads", "%d %s_2.%d.%d-1ubuntu%d_amd64.deb", 3_000_000L + i * 460_000L, fetched.get(i), i % 9, i % 5, i % 4 + 1);
        }
        return new Server(server.read(), uses(), looks(), trust());
    }

    /** What the company put on it. */
    private static Written programs(Written server) {
        server.pack("asked", "nginx", "nginx", "1.24.0-2ubuntu7.5", 1470, "httpd", "libc6, libssl3t64, libpcre2-8-0, nginx-common",
                        "small, powerful, scalable web/proxy server")
                .pack("needed", "nginx-common", "nginx", "1.24.0-2ubuntu7.5", 250, "httpd", "",
                        "small, powerful, scalable web/proxy server - common files")
                .pack("asked", "docker-ce", "docker-ce", "5:29.1.2-1~ubuntu.24.04~noble", 98_100, "admin", "containerd.io, iptables, libc6",
                        "Docker: the open-source application container engine")
                .pack("asked", "docker-ce-cli", "docker-ce-cli", "5:29.1.2-1~ubuntu.24.04~noble", 42_600, "admin", "libc6",
                        "Docker CLI: the open-source application container engine")
                .pack("asked", "containerd.io", "containerd.io", "2.2.0-2~ubuntu.24.04~noble", 108_000, "devel", "libc6, libseccomp2",
                        "An open and reliable container runtime")
                .pack("asked", "docker-compose-plugin", "docker-compose-plugin", "5.0.0-1~ubuntu.24.04~noble", 73_200, "admin", "",
                        "Docker Compose (V2) plugin for the Docker CLI.")
                .pack("asked", "postgresql", "postgresql-common", "16+257build1.1", 70, "database", "postgresql-16",
                        "object-relational SQL database (supported version)")
                .pack("needed", "postgresql-16", "postgresql-16", "16.11-0ubuntu0.24.04.1", 45_300, "database",
                        "postgresql-client-16, postgresql-common, libc6, libssl3t64, libpq5, libxml2",
                        "The World's Most Advanced Open Source Relational Database")
                .pack("needed", "postgresql-client-16", "postgresql-16", "16.11-0ubuntu0.24.04.1", 3_900, "database", "libpq5",
                        "front-end programs for PostgreSQL 16")
                .pack("needed", "postgresql-common", "postgresql-common", "257build1.1", 730, "database", "",
                        "manager for PostgreSQL database clusters")
                .pack("asked", "redis-server", "redis", "5:7.0.15-1ubuntu0.24.04.2", 200, "database", "redis-tools",
                        "Persistent key-value database with network interface")
                .pack("needed", "redis-tools", "redis", "5:7.0.15-1ubuntu0.24.04.2", 7_400, "database", "libc6, libssl3t64, libhiredis1.1.0",
                        "Persistent key-value database with network interface (client)")
                .pack("asked held", "nodejs", "nodejs", "22.21.1-1nodesource1", 121_000, "web", "libc6",
                        "Node.js event-based server-side javascript engine")
                .pack("asked", "fail2ban", "fail2ban", "1.0.2-3ubuntu0.1", 2_400, "net", "python3.12",
                "ban hosts that cause multiple authentication errors")
                .pack("asked", "certbot", "python-certbot", "2.9.0-1", 70, "web", "python3-certbot",
                "automatically configure HTTPS using Let's Encrypt")
                .pack("asked", "python3-certbot-nginx", "python-certbot-nginx", "2.9.0-1", 190, "python", "certbot, nginx",
                "Nginx plugin for Certbot")
                .pack("asked", "ufw", "ufw", "0.36.2-6", 870, "admin", "iptables", "program for managing a Netfilter firewall")
                .pack("asked", "git", "git", "1:2.43.0-1ubuntu7.3", 21_800, "vcs", "libc6, libcurl4t64",
                "fast, scalable, distributed revision control system")
                .pack("asked", "curl", "curl", "8.5.0-2ubuntu10.6", 534, "web", "libc6, libcurl4t64",
                "command line tool for transferring data with URL syntax")
                .pack("needed", "libcurl4t64", "curl", "8.5.0-2ubuntu10.6", 940, "libs", "libc6, libssl3t64",
                        "easy-to-use client-side URL transfer library (OpenSSL flavour)")
                .pack("asked", "htop", "htop", "3.3.0-4build1", 440, "utils", "libc6, libncursesw6", "interactive processes viewer")
                .pack("asked", "jq", "jq", "1.7.1-3ubuntu0.24.04.1", 110, "utils", "libc6", "lightweight and flexible command-line JSON processor")
                .pack("asked", "borgbackup", "borgbackup", "1.2.8-1", 3_300, "admin", "python3.12, libssl3t64",
                "deduplicating and compressing backup program")
                .pack("asked", "wireguard-tools", "wireguard", "1.0.20210914-1ubuntu4", 330, "net", "libc6",
                        "fast, modern, secure kernel VPN tunnel (userland utilities)")
                .pack("asked", "build-essential", "build-essential", "12.10ubuntu1", 20, "devel", "gcc-13, make",
                "Informational list of build-essential packages")
                .pack("needed", "gcc-13", "gcc-13", "13.3.0-6ubuntu2~24.04", 71_600, "devel", "libc6", "GNU C compiler")
                .pack("needed", "make", "make-dfsg", "4.3-4.1build2", 430, "devel", "libc6", "utility for directing compilation")
                .pack("asked local", "shop-agent", "shop-agent", "0.9.4", 18_300, "admin", "libc6", "Reports what the shop sells to its warehouse")
                .pack("core", "vim", "vim", "2:9.1.0016-1ubuntu7.9", 4_100, "editors", "vim-runtime", "Vi IMproved - enhanced vi editor")
                .pack("core", "vim-runtime", "vim", "2:9.1.0016-1ubuntu7.9", 37_500, "editors", "", "Vi IMproved - Runtime files");
        for (String version : List.of("79", "87", "88")) {
            server.pack("needed", "linux-image-6.8.0-" + version + "-generic", "linux-signed", "6.8.0-" + version + "." + (Integer.parseInt(
                            version) + 1), 14_900, "kernel", "", "Signed kernel image generic")
                    .pack("needed", "linux-modules-6.8.0-" + version + "-generic", "linux", "6.8.0-" + version + "." + (Integer.parseInt(version)
                            + 1), 130_000, "kernel", "", "Linux kernel extra modules for version 6.8.0 on DESKTOP")
                    .pack("needed", "linux-headers-6.8.0-" + version + "-generic", "linux", "6.8.0-" + version + "." + (Integer.parseInt(version)
                            + 1), 28_000, "devel", "", "Linux kernel headers for version 6.8.0");
        }
        server.pack("core", "linux-image-generic", "linux-meta", "6.8.0-88.89", 20, "kernel", "linux-image-6.8.0-88-generic",
                "Generic Linux kernel image")
                .pack("core", "linux-headers-generic", "linux-meta", "6.8.0-88.89", 20, "kernel", "linux-headers-6.8.0-88-generic",
                        "Generic Linux kernel headers")
                .pack("core", "linux-generic", "linux-meta", "6.8.0-88.89", 20, "kernel", "linux-image-generic, linux-headers-generic",
                        "Complete Generic Linux kernel and headers")
                .pack("needed", "libllvm17t64", "llvm-toolchain-17", "1:17.0.6-9ubuntu1", 118_000, "libs", "",
                "Modular compiler and toolchain technologies, runtime library")
                .pack("needed", "libmysqlclient21", "mysql-8.0", "8.0.44-0ubuntu0.24.04.1", 7_100, "libs", "", "MySQL database client library");
        for (String each : List.of("nginx nginx nginx 443 out again", "docker-ce docker dockerd 8080 out again",
                "postgresql-common postgresql@ postgres 5432 near again",
                "redis-server redis-server redis-server 6379 near again", "fail2ban fail2ban fail2ban-server 0 near again",
                "shop-agent shop-agent shop-agent 0 near keeps", "containerd.io containerd containerd 0 near keeps")) {
            String[] words = each.split(" ");
            String unit = words[1].endsWith("@") ? words[1] + "16-main" : words[1];
            server.service(words[0], words[1], true, words[5].equals("again"));
            if (!words[3].equals("0")) {
                server.port(Integer.parseInt(words[3]), unit, words[2], words[4].equals("near"));
            }
        }
        server.say("containers", "6");
        server.former("nginx", "1.24.0-2ubuntu7").former("nginx-common", "1.24.0-2ubuntu7").former("docker-ce",
                "5:29.1.1-1~ubuntu.24.04~noble").former("docker-ce",
                "5:29.0.4-1~ubuntu.24.04~noble").former("docker-ce-cli", "5:29.1.1-1~ubuntu.24.04~noble").former("jq", "1.7.1-3build1");
        server.say("habits", "APT::Periodic::Update-Package-Lists \"1\";").say("habits", "APT::Periodic::Unattended-Upgrade \"1\";")
                .say("habits", "Unattended-Upgrade::Allowed-Origins:: \"${distro_id}:${distro_codename}-security\";").say("habits", "tool yes")
                .say("habits", "Id=apt-daily-upgrade.timer").say("habits", "ActiveState=active")
                .say("habits", "NextElapseUSecRealtime=Sat 2026-12-26 06:31:10 UTC").say("habits", "LastTriggerUSec=Fri 2026-12-25 06:12:44 UTC");
        server.parts.get("sources").append(SOURCES).append(MORE_SOURCES);
        history(server);
        return server;
    }

    private static void history(Written server) {
        String unattended = "/usr/bin/unattended-upgrade";
        server.did(NOW.minusDays(411).withHour(10), "apt install nginx certbot python3-certbot-nginx", "nell", "", "Install",
                        "nginx:amd64 (1.24.0-2ubuntu7), nginx-common:amd64 (1.24.0-2ubuntu7, automatic), certbot:amd64 (2.9.0-1), "
                                + "python3-certbot-nginx:amd64 (2.9.0-1), python3-certbot:amd64 (2.9.0-1, automatic)")
                .did(NOW.minusDays(410).withHour(9), "apt install postgresql redis-server", "nell", "", "Install",
                        "postgresql:amd64 (16+257build1.1), postgresql-16:amd64 (16.9-0ubuntu0.24.04.1, automatic), "
                                + "redis-server:amd64 (5:7.0.15-1ubuntu0.24.04.1), redis-tools:amd64 (5:7.0.15-1ubuntu0.24.04.1, automatic)")
                .did(NOW.minusDays(74).withHour(6), unattended, "", "", "Upgrade",
                        "postgresql-16:amd64 (16.10-0ubuntu0.24.04.1, 16.11-0ubuntu0.24.04.1), postgresql-client-16:amd64 (16.10-0ubuntu0.24.04.1, "
                                + "16.11-0ubuntu0.24.04.1)")
                .did(NOW.minusDays(68).withHour(16), "apt install borgbackup htop jq", "alex", "", "Install",
                        "borgbackup:amd64 (1.2.8-1), htop:amd64 (3.3.0-4build1), jq:amd64 (1.7.1-3build1)")
                .did(NOW.minusDays(61).withHour(6), unattended, "", "", "Upgrade", "jq:amd64 (1.7.1-3build1, 1.7.1-3ubuntu0.24.04.1)")
                .did(NOW.minusDays(52).withHour(15), "apt remove apache2 php8.3-fpm", "nell", "", "Remove",
                        "apache2:amd64 (2.4.58-1ubuntu8.7), php8.3-fpm:amd64 (8.3.6-0ubuntu0.24.04.5)")
                .did(NOW.minusDays(40).withHour(11), "apt upgrade", "nell", "", "Upgrade",
                        "nginx:amd64 (1.24.0-2ubuntu7, 1.24.0-2ubuntu7.5), nginx-common:amd64 (1.24.0-2ubuntu7, 1.24.0-2ubuntu7.5), "
                                + "git:amd64 (1:2.43.0-1ubuntu7.2, 1:2.43.0-1ubuntu7.3), redis-server:amd64 (5:7.0.15-1ubuntu0.24.04.1, "
                                + "5:7.0.15-1ubuntu0.24.04.2), redis-tools:amd64 (5:7.0.15-1ubuntu0.24.04.1, 5:7.0.15-1ubuntu0.24.04.2)")
                .did(NOW.minusDays(33).withHour(6), unattended, "", "", "Install",
                        "linux-image-6.8.0-88-generic:amd64 (6.8.0-88.89, automatic), linux-modules-6.8.0-88-generic:amd64 (6.8.0-88.89, automatic)",
                        "Upgrade", "linux-image-generic:amd64 (6.8.0-87.88, 6.8.0-88.89), linux-generic:amd64 (6.8.0-87.88, 6.8.0-88.89)")
                .did(NOW.minusDays(24).withHour(17), "apt install ./shop-agent_0.9.4_amd64.deb", "alex", "", "Install", "shop-agent:amd64 (0.9.4)")
                .did(NOW.minusDays(19).withHour(18), "apt install docker-ce", "deploy", "Sub-process /usr/bin/dpkg returned an error code (1)",
                "Upgrade",
                        "docker-ce:amd64 (5:29.1.1-1~ubuntu.24.04~noble, 5:29.1.2-1~ubuntu.24.04~noble)")
                .did(NOW.minusDays(19).withHour(19), "apt install --fix-broken", "deploy", "", "Reinstall",
                        "docker-ce:amd64 (5:29.1.2-1~ubuntu.24.04~noble)")
                .did(NOW.minusDays(9).withHour(14), "apt install wireguard-tools", "nell", "", "Install",
                        "wireguard-tools:amd64 (1.0.20210914-1ubuntu4)")
                .did(NOW.minusDays(3).withHour(6), unattended, "", "", "Upgrade",
                        "libxml2:amd64 (2.9.14+dfsg-1.3ubuntu3.5, 2.9.14+dfsg-1.3ubuntu3.6), python3.12-minimal:amd64 (3.12.3-1ubuntu0.7, "
                                + "3.12.3-1ubuntu0.8), python3.12:amd64 (3.12.3-1ubuntu0.7, 3.12.3-1ubuntu0.8)");
    }

    /** What each service has in memory, the files that were replaced under it with a mark. */
    private static Uses uses() {
        Map<String, String> packs = new LinkedHashMap<>();
        packs.put("nginx", "nginx libssl3t64 libpcre2-8-0 zlib1g");
        packs.put("postgresql@16-main", "postgresql-16 libssl3t64 libxml2! zlib1g libicu74");
        packs.put("redis-server", "redis-tools libssl3t64 libjemalloc2");
        packs.put("fail2ban", "python3.12-minimal! libssl3t64 libsqlite3-0");
        packs.put("ssh", "openssh-server libssl3t64 libpam0g");
        packs.put("docker", "docker-ce");
        packs.put("containerd", "containerd.io libseccomp2");
        packs.put("shop-agent", "shop-agent");
        packs.put("shop-api", "nodejs libssl3t64");
        packs.put("shop-worker", "python3.12-minimal! libssl3t64 libpq5");
        packs.put("systemd-resolved", "systemd libssl3t64");
        packs.put("systemd-journald", "systemd liblz4-1");
        packs.put("unattended-upgrades", "python3.12-minimal! python3-apt");
        packs.put("cron", "cron");
        packs.put("rsyslog", "rsyslog");
        return uses(packs, "u user:1000 1!", "1000 nell");
    }

    private static Uses uses(Map<String, String> packs, String more, String people) {
        Map<String, Integer> numbers = new LinkedHashMap<>();
        StringBuilder files = new StringBuilder("@@uses\n");
        StringBuilder owners = new StringBuilder("@@owners\n");
        StringBuilder units = new StringBuilder();
        packs.forEach((unit, names) -> {
            units.append("u ").append(unit).append(".service");
            for (String name : (names + " libc6").split(" ")) {
                String plain = name.replace("!", "");
                if (!numbers.containsKey(plain)) {
                    numbers.put(plain, numbers.size() + 1);
                    files.append("f ").append(numbers.get(plain)).append(" /usr/lib/files/").append(plain).append('\n');
                    owners.append(plain).append(": /usr/lib/files/").append(plain).append('\n');
                }
                units.append(' ').append(numbers.get(plain)).append(name.endsWith("!") ? "!" : "");
            }
            units.append('\n');
        });
        return PackageReading.uses(files.append(units).append(more).append('\n').append(owners).append("@@users\n").append(people).append(
                "\n@@end\n").toString(), "amd64");
    }

    private static Map<String, PackageLook> looks() {
        Map<String, PackageLook> looks = new HashMap<>();
        looks.put("nginx", look("""
                nginx:
                  Installed: 1.24.0-2ubuntu7.5
                  Candidate: 1.24.0-2ubuntu7.6
                  Version table:
                     1.24.0-2ubuntu7.6 500
                        500 http://archive.ubuntu.com/ubuntu noble-updates/main amd64 Packages
                 *** 1.24.0-2ubuntu7.5 100
                        100 /var/lib/dpkg/status
                     1.24.0-2ubuntu7 500
                        500 http://archive.ubuntu.com/ubuntu noble/main amd64 Packages
                """, "https://nginx.org", "1.24.0-2ubuntu7.6", """
                small, powerful, scalable web/proxy server
                 Nginx ("engine X") is a high-performance web and reverse proxy server
                 created by Igor Sysoev. It can be used both as a standalone web server
                 and as a proxy to reduce the load on back-end HTTP or mail servers.""", """
                d /etc/nginx
                f /etc/nginx/nginx.conf
                f /etc/logrotate.d/nginx
                f /usr/sbin/nginx
                f /usr/lib/systemd/system/nginx.service
                """, """
                goes 184320 /var/log/nginx
                goes 12 /var/lib/nginx
                stays 40960 /var/www/html
                """));
        looks.put("docker-ce", look("""
                docker-ce:
                  Installed: 5:29.1.2-1~ubuntu.24.04~noble
                  Candidate: 5:29.1.3-1~ubuntu.24.04~noble
                  Version table:
                     5:29.1.3-1~ubuntu.24.04~noble 500
                        500 https://download.docker.com/linux/ubuntu noble/stable amd64 Packages
                 *** 5:29.1.2-1~ubuntu.24.04~noble 500
                        500 https://download.docker.com/linux/ubuntu noble/stable amd64 Packages
                        100 /var/lib/dpkg/status
                     5:29.1.1-1~ubuntu.24.04~noble 500
                        500 https://download.docker.com/linux/ubuntu noble/stable amd64 Packages
                     5:29.0.4-1~ubuntu.24.04~noble 500
                        500 https://download.docker.com/linux/ubuntu noble/stable amd64 Packages
                     5:28.5.2-1~ubuntu.24.04~noble 500
                        500 https://download.docker.com/linux/ubuntu noble/stable amd64 Packages
                     5:28.5.1-1~ubuntu.24.04~noble 500
                        500 https://download.docker.com/linux/ubuntu noble/stable amd64 Packages
                     5:28.4.0-1~ubuntu.24.04~noble 500
                        500 https://download.docker.com/linux/ubuntu noble/stable amd64 Packages
                """, "https://www.docker.com", "5:29.1.3-1~ubuntu.24.04~noble", """
                Docker: the open-source application container engine
                 Docker is a product for you to build, ship and run any application as a
                 lightweight container.""", """
                f /etc/init.d/docker
                f /usr/bin/dockerd
                f /usr/bin/docker-proxy
                f /usr/lib/systemd/system/docker.service
                """, "stays 41943040 /var/lib/docker\n"));
        looks.put("postgresql-16", look("""
                postgresql-16:
                  Installed: 16.11-0ubuntu0.24.04.1
                  Candidate: 16.11-0ubuntu0.24.04.1
                  Version table:
                 *** 16.11-0ubuntu0.24.04.1 500
                        500 http://archive.ubuntu.com/ubuntu noble-updates/main amd64 Packages
                        500 http://security.ubuntu.com/ubuntu noble-security/main amd64 Packages
                        100 /var/lib/dpkg/status
                     16.2-1ubuntu4 500
                        500 http://archive.ubuntu.com/ubuntu noble/main amd64 Packages
                """, "http://www.postgresql.org/", "16.11-0ubuntu0.24.04.1", """
                The World's Most Advanced Open Source Relational Database
                 PostgreSQL, also known as Postgres, is a free and open-source relational
                 database management system emphasizing extensibility and SQL compliance.""", """
                d /etc/postgresql
                d /etc/postgresql-common
                f /etc/postgresql-common/createcluster.conf
                f /usr/bin/psql
                f /usr/bin/pg_dump
                f /usr/bin/pg_lsclusters
                """, """
                goes 6291456 /var/lib/postgresql/16
                goes 2048 /var/log/postgresql
                """));
        looks.put("libssl3t64", look("""
                libssl3t64:
                  Installed: 3.0.13-0ubuntu3.6
                  Candidate: 3.0.13-0ubuntu3.7
                  Version table:
                     3.0.13-0ubuntu3.7 500
                        500 http://archive.ubuntu.com/ubuntu noble-updates/main amd64 Packages
                        500 http://security.ubuntu.com/ubuntu noble-security/main amd64 Packages
                 *** 3.0.13-0ubuntu3.6 100
                        100 /var/lib/dpkg/status
                """, "https://www.openssl.org/", "3.0.13-0ubuntu3.7", """
                Secure Sockets Layer toolkit - shared libraries
                 This package is part of the OpenSSL project's implementation of the SSL
                 and TLS cryptographic protocols for secure communication over the
                 Internet.""", "", ""));
        looks.put("shop-agent", look("""
                shop-agent:
                  Installed: 0.9.4
                  Candidate: 0.9.4
                  Version table:
                 *** 0.9.4 100
                        100 /var/lib/dpkg/status
                """, "", "0.9.4", "Reports what the shop sells to its warehouse", """
                d /etc/shop-agent
                f /etc/shop-agent/agent.toml
                f /usr/bin/shop-agent
                f /usr/lib/systemd/system/shop-agent.service
                """, "stays 5120 /var/lib/shop-agent\n"));
        looks.put("caddy", look("""
                caddy:
                  Installed: (none)
                  Candidate: 2.6.2-6ubuntu0.24.04.3
                  Version table:
                     2.6.2-6ubuntu0.24.04.3 500
                        500 http://archive.ubuntu.com/ubuntu noble-updates/universe amd64 Packages
                     2.6.2-6 500
                        500 http://archive.ubuntu.com/ubuntu noble/universe amd64 Packages
                """, "https://caddyserver.com/", "2.6.2-6ubuntu0.24.04.3", """
                Fast and extensible multi-platform HTTP/1-2-3 web server with automatic HTTPS
                 Caddy is an extensible server platform that uses TLS by default. It gets
                 and renews its certificates by itself.""", "", ""));
        return looks;
    }

    private static PackageLook look(String policy, String site, String version, String about, String files, String kept) {
        return PackageReading.look("@@policy\n" + policy + "@@show\nPackage: it\nVersion: " + version + "\nMaintainer: Ubuntu Developers "
                + "<ubuntu-devel-discuss@lists.ubuntu.com>\nInstalled-Size: 1470\nHomepage: " + site + "\nDescription-en: " + about
                + "\n@@files\n" + files + "@@kept\n" + kept + "@@end\n");
    }

    /** Whom it all comes from: one key ends soon, one source was written for the version of the system before this one. */
    private static Trust trust() {
        return trust("", "");
    }

    /** @param keys more of them, and {@code published} when the lists of what they sign were written */
    private static Trust trust(String keys, String published) {
        long soon = epoch(NOW.plusDays(19));
        String archive = "/usr/share/keyrings/ubuntu-archive-keyring.gpg";
        return PackageReading.trust("@@keys\n" + key(archive, "871920D1991BC93C", "Ubuntu Archive Automatic Signing Key (2018)", "")
                + key("/etc/apt/keyrings/docker.asc", "8D81803C0EBFCD88", "Docker Release (CE deb)", "")
                + key("/etc/apt/keyrings/nodesource.gpg", "2F59B5F99B1BE0B4", "NSolid <nsolid-gpg@nodesource.com>", "")
                + key("/etc/apt/keyrings/grafana.gpg", "963FA27710458545", "Grafana Labs <engineering@grafana.com>", String.valueOf(soon))
                + key("/etc/apt/trusted.gpg.d/git-core.gpg", "A1715D88E1DF1F24", "Launchpad PPA for Ubuntu Git Maintainers", "") + keys
                + "@@published\n" + published + """
                archive.ubuntu.com_ubuntu_dists_noble_InRelease Thu, 25 Apr 2024 15:10:33 UTC
                archive.ubuntu.com_ubuntu_dists_noble-updates_InRelease Fri, 25 Dec 2026  9:14:26 UTC
                archive.ubuntu.com_ubuntu_dists_noble-backports_InRelease Fri, 25 Dec 2026  8:02:11 UTC
                security.ubuntu.com_ubuntu_dists_noble-security_InRelease Fri, 25 Dec 2026  9:12:07 UTC
                download.docker.com_linux_ubuntu_dists_noble_InRelease Tue, 22 Dec 2026 17:40:00 UTC
                deb.nodesource.com_node%5f22.x_dists_nodistro_InRelease Thu, 17 Dec 2026 12:00:00 UTC
                ppa.launchpadcontent.net_git-core_ppa_ubuntu_dists_jammy_InRelease Mon, 30 Nov 2026 10:00:00 UTC
                apt.grafana.com_dists_stable_InRelease Wed, 23 Dec 2026 15:20:00 UTC
                @@origins
                http://archive.ubuntu.com/ubuntu noble/main bash htop git borgbackup certbot python3-certbot python3-certbot-nginx ufw wireguard-tools build-essential make fail2ban adduser cron dash
                http://archive.ubuntu.com/ubuntu noble-updates/main nginx nginx-common openssl libssl3t64 curl libcurl4t64 tzdata vim vim-runtime jq redis-server redis-tools postgresql-16 linux-generic
                http://security.ubuntu.com/ubuntu noble-security/main openssl libssl3t64 curl libcurl4t64 linux-generic postgresql-16 python3.12
                https://download.docker.com/linux/ubuntu noble/stable docker-ce docker-ce-cli containerd.io docker-compose-plugin
                https://deb.nodesource.com/node_22.x nodistro/main nodejs
                @@end
                """);
    }

    private static String key(String file, String id, String name, String ends) {
        return "@@keyring " + file + "\npub:-:4096:1:" + id + ":1537196506:" + ends + "::-:::scSC::::::23::0:\nuid:-::::1537196506::0::" + name
                + "::::::::::0:\n";
    }

    // Other servers

    /** One where nothing is to be done. */
    static Server quiet() {
        Written server = ubuntu("6.8.0-90-generic").disk(40, 28 * 1024);
        server.pack("asked", "nginx", "nginx", "1.24.0-2ubuntu7.6", 1470, "httpd", "libc6, libssl3t64", "small, powerful, scalable web/proxy server")
                .pack("asked", "ufw", "ufw", "0.36.2-6", 870, "admin", "", "program for managing a Netfilter firewall")
                .service("nginx", "nginx", true, true).port(80, "nginx", "nginx", false);
        server.say("containers", "0");
        server.say("habits", "APT::Periodic::Update-Package-Lists \"1\";").say("habits", "tool yes");
        server.parts.get("sources").append(SOURCES);
        server.did(NOW.minusDays(2), "apt upgrade", "nell", "", "Upgrade", "nginx:amd64 (1.24.0-2ubuntu7.5, 1.24.0-2ubuntu7.6)");
        Map<String, String> packs = new LinkedHashMap<>();
        packs.put("nginx", "nginx libssl3t64");
        packs.put("ssh", "openssh-server libssl3t64");
        return new Server(server.read(), uses(packs, "", ""), looks(), trust());
    }

    /** One whose way in and whose bus still run a former version. */
    static Server late() {
        Written server = programs(ubuntu("6.8.0-88-generic").disk(80, 31 * 1024));
        Map<String, String> packs = new LinkedHashMap<>();
        packs.put("ssh", "openssh-server libssl3t64! libpam0g");
        packs.put("dbus", "dbus-daemon!");
        packs.put("nginx", "nginx libssl3t64! libpcre2-8-0 zlib1g");
        packs.put("cron", "cron");
        return new Server(server.read(), uses(packs, "", ""), looks(), trust());
    }

    /** One that still trusts a key its owner gave up, because somebody else has it. */
    static Server stolen() {
        Written server = programs(ubuntu("6.8.0-90-generic").disk(80, 31 * 1024));
        server.parts.get("sources").append("""
                @@file /etc/apt/sources.list.d/redis.list
                deb [signed-by=/usr/share/keyrings/redis-archive-keyring.gpg] https://packages.redis.io/deb noble main

                """);
        return new Server(server.read(), uses(), looks(), trust(key("/usr/share/keyrings/redis-archive-keyring.gpg", "5F4349D6BF53AA0C",
                "Redis Labs, Inc. (Redis packages) <redis@redis.io>", ""),
                "packages.redis.io_deb_dists_noble_InRelease Tue, 08 Dec 2026  9:00:00 UTC\n"));
    }

    /** One where an installation stopped half way: nothing else can be done before it is finished. */
    static Server half() {
        Written server = programs(ubuntu("6.8.0-88-generic").disk(80, 31 * 1024));
        server.pack("asked half", "mysql-server-8.0", "mysql-8.0", "8.0.44-0ubuntu0.24.04.1", 1_560, "database", "libc6",
                "MySQL database server binaries and system database setup");
        server.say("containers", "0");
        return new Server(server.read(), uses(), looks(), trust());
    }

    /** One without the room for what waits, on a system nobody corrects any more. */
    static Server full() {
        Written server = new Written("Ubuntu 23.10", "ubuntu", "mantic", "6.5.0-44-generic").support(COLUMNS,
                "23.10,Mantic Minotaur,mantic,2023-04-27,2023-10-12,2024-07-11,2024-07-11,");
        server.pieces("libs", LIBRARIES, "shared library").pieces("admin", SYSTEM, "part of the system");
        programs(server.disk(20, 74));
        server.newer("docker-ce", "5:29.1.3-1~ubuntu.23.10~mantic", "mantic", DOCKER, 21_300_000)
                .newer("containerd.io", "2.2.1-1~ubuntu.23.10~mantic", "mantic", DOCKER, 63_400_000);
        server.back("nodejs", "22.22.0-1nodesource1", "nodistro");
        return new Server(server.read(), uses(), looks(), trust());
    }

    /** One with eighteen hundred packages and a hundred and forty that wait. */
    static Server large() {
        Written server = programs(ubuntu("6.8.0-88-generic").disk(900, 412 * 1024));
        StringBuilder names = new StringBuilder();
        String[] roots = "ansible apache arrow avahi boost cairo ceph clang cups devscripts dovecot erlang ffmpeg freetype gdal glib gnome gstreamer haproxy harfbuzz imagemagick java kafka ldap lua mariadb memcached mono netdata octave opencv openldap pango php postfix prometheus qemu rabbitmq ruby rust samba spice tcl texlive varnish virt x11 xen".split(" ");
        for (String root : roots) {
            for (String part : List.of("common", "core", "data", "dev", "doc", "utils", "tools", "plugins", "locale", "runtime", "modules", "extra",
                    "bin",
                    "client", "server", "examples", "tests", "fonts", "headers", "scripts", "static", "shared", "daemon", "cli", "config", "i18n")) {
                names.append(root).append('-').append(part).append(' ');
            }
        }
        server.pieces("misc", names.toString(), "part of a larger program");
        for (int i = 0; i < 46; i++) {
            for (String part : List.of("common", "core", "data")) {
                String name = roots[i] + "-" + part;
                server.newer(name, "10." + i + ".1-1ubuntu1", i % 5 == 0 ? "noble-updates,noble-security" : "noble-updates",
                        ARCHIVE + roots[i].charAt(0)
                        + "/" + roots[i], 90_000L + i * 71_000L);
            }
        }
        return new Server(server.read(), uses(), looks(), trust());
    }

    /** One whose programs come in another way. */
    static Server other() {
        return new Server(PackageReading.report("@@manager\ndnf\n@@end\n"), Uses.UNREAD, Map.of(), Trust.UNREAD);
    }
}
