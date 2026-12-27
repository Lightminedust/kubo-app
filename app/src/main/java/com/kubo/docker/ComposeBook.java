package com.kubo.docker;

import static com.kubo.docker.Book.one;
import static com.kubo.i18n.Words.t;

import com.kubo.docker.Book.Kind;

/** What a Compose file may say. */
final class ComposeBook {

    private ComposeBook() {
    }

    static Book book() {
        Book book = new Book();
        top(book);
        services(book);
        servicesBuild(book);
        servicesHealthcheck(book);
        servicesLogging(book);
        servicesLoggingOptions(book);
        servicesDeploy(book);
        servicesDeployResources(book);
        servicesDeployResourcesLimits(book);
        servicesDeployResourcesReservations(book);
        servicesDeployRestartPolicy(book);
        servicesDeployUpdateConfig(book);
        servicesDependsOn(book);
        servicesNetworks(book);
        servicesPortsItem(book);
        servicesVolumesItem(book);
        servicesEnvFileItem(book);
        servicesExtends(book);
        servicesDevelop(book);
        networks(book);
        networksIpam(book);
        networksIpamConfigItem(book);
        volumes(book);
        secrets(book);
        configs(book);
        return book;
    }

    private static void top(Book book) {
        book.place("",
                one("name", Kind.WORD, t("the name of the stack")),
                one("services", Kind.NAMED, t("the programs")),
                one("networks", Kind.NAMED, t("the networks between them")),
                one("volumes", Kind.NAMED, t("what is kept on the server")),
                one("configs", Kind.NAMED, t("files they are given to read")),
                one("secrets", Kind.NAMED, t("secrets they are given as files")),
                one("include", Kind.LIST, t("other files brought in")),
                one("models", Kind.NAMED, t("the models they call")),
                one("version", Kind.WORD, t("no longer used by compose")),
                one("jobs", Kind.NAMED, ""));
    }

    private static void services(Book book) {
        book.place("services.*",
                one("image", Kind.WORD, t("the image it is made from")),
                one("build", Kind.PARTS, t("made here, from a folder")),
                one("container_name", Kind.WORD, t("the name of its container")),
                one("hostname", Kind.WORD, t("the name it gives itself")),
                one("domainname", Kind.WORD, t("the domain it says it is in")),
                one("platform", Kind.CHOICE, t("the processor it is made for"), "linux/amd64", "linux/arm64"),
                one("pull_policy", Kind.CHOICE, t("when its image is fetched again"), "always", "missing", "never", "build", "daily", "weekly"),
                one("restart", Kind.CHOICE, t("whether it comes back by itself"), "unless-stopped", "always", "on-failure", "no"),
                one("profiles", Kind.LIST, t("started only when one of these is asked for")),
                one("entrypoint", Kind.WORD, t("the program its command is given to")),
                one("command", Kind.WORD, t("what it runs")),
                one("working_dir", Kind.WORD, t("the folder it works in"), "/app"),
                one("user", Kind.WORD, t("the account it runs as"), "1000:1000"),
                one("group_add", Kind.LIST, t("the other groups it is in")),
                one("env_file", Kind.LIST, t("the files its variables come from"), ".env"),
                one("environment", Kind.PAIRS, t("its variables")),
                one("ports", Kind.LIST, t("the ports of the server that lead to it"), "8080:80", "127.0.0.1:8080:80"),
                one("expose", Kind.LIST, t("the ports the others may call")),
                one("volumes", Kind.LIST, t("what it keeps, and the folders it is given"), "data:/data", "./conf:/etc/conf:ro"),
                one("volumes_from", Kind.LIST, t("given all that another one has")),
                one("tmpfs", Kind.LIST, t("folders it has in memory only"), "/tmp"),
                one("networks", Kind.LIST, t("the networks it is on")),
                one("network_mode", Kind.CHOICE, t("the network it takes in place of one of its own"), "host", "none", "bridge"),
                one("depends_on", Kind.LIST, t("who starts before it")),
                one("links", Kind.LIST, t("an old way to reach the others")),
                one("external_links", Kind.LIST, t("an old way to reach those of another stack")),
                one("extra_hosts", Kind.LIST, t("names it knows, with their address"), "host.docker.internal:host-gateway"),
                one("dns", Kind.LIST, t("who gives it the address of a name"), "1.1.1.1"),
                one("dns_search", Kind.LIST, t("the domain added to a short name")),
                one("dns_opt", Kind.LIST, t("how names are asked for")),
                one("mac_address", Kind.WORD, t("the address of its network card")),
                one("healthcheck", Kind.PARTS, t("how docker knows that it is well")),
                one("logging", Kind.PARTS, t("what becomes of its log")),
                one("mem_limit", Kind.SIZE, t("the most memory it may take"), "512m", "1g", "2g"),
                one("mem_reservation", Kind.SIZE, t("the memory kept for it"), "256m"),
                one("memswap_limit", Kind.SIZE, t("its memory and its swap together")),
                one("mem_swappiness", Kind.FIGURE, t("how soon its memory goes to the disk, 0 to 100")),
                one("cpus", Kind.CORES, t("the most cores it may take"), "0.5", "1", "2"),
                one("cpuset", Kind.WORD, t("the cores it stays on"), "0-1"),
                one("cpu_shares", Kind.FIGURE, t("its share when the cores are all taken, 1024 for one like the others")),
                one("shm_size", Kind.SIZE, t("the memory its processes share"), "256m", "1g"),
                one("pids_limit", Kind.FIGURE, t("the most processes it may have"), "200"),
                one("oom_kill_disable", Kind.TRUTH, t("not stopped when memory runs out")),
                one("oom_score_adj", Kind.FIGURE, t("who is stopped first when memory runs out")),
                one("ulimits", Kind.PAIRS, t("how many files and processes it may open")),
                one("deploy", Kind.PARTS, t("its limits and how many of it run")),
                one("scale", Kind.FIGURE, t("how many of it run")),
                one("labels", Kind.PAIRS, t("words other programs read on it")),
                one("label_file", Kind.LIST, t("the files its labels come from")),
                one("annotations", Kind.PAIRS, t("words for what runs it")),
                one("init", Kind.TRUTH, t("a small first process that clears what the others leave")),
                one("tty", Kind.TRUTH, t("writes as in a terminal")),
                one("stdin_open", Kind.TRUTH, t("keeps waiting for what is typed")),
                one("stop_signal", Kind.CHOICE, t("how it is asked to stop"), "SIGTERM", "SIGINT", "SIGQUIT"),
                one("stop_grace_period", Kind.TIME, t("how long it has to stop by itself"), "30s", "1m"),
                one("privileged", Kind.TRUTH, t("every right on the server")),
                one("cap_add", Kind.LIST, t("the rights it is given"), "NET_ADMIN", "NET_RAW", "SYS_TIME", "SYS_PTRACE", "SYS_ADMIN"),
                one("cap_drop", Kind.LIST, t("the rights that are taken from it"), "ALL"),
                one("security_opt", Kind.LIST, t("how tightly it is held"), "no-new-privileges:true"),
                one("read_only", Kind.TRUTH, t("cannot write in its own files")),
                one("devices", Kind.LIST, t("the devices of the server it may use"), "/dev/dri:/dev/dri"),
                one("device_cgroup_rules", Kind.LIST, t("which devices it may open")),
                one("gpus", Kind.WORD, t("the graphics cards it may use"), "all"),
                one("runtime", Kind.WORD, t("what runs it"), "nvidia"),
                one("sysctls", Kind.PAIRS, t("settings of the kernel, for it alone")),
                one("pid", Kind.CHOICE, t("sees the processes of the server"), "host"),
                one("ipc", Kind.CHOICE, t("whose memory it shares"), "host", "shareable", "private"),
                one("uts", Kind.CHOICE, t("takes the name of the server"), "host"),
                one("userns_mode", Kind.CHOICE, t("its accounts are those of the server"), "host"),
                one("secrets", Kind.LIST, t("the secrets it may read")),
                one("configs", Kind.LIST, t("the files it may read")),
                one("extends", Kind.PARTS, t("starts from what another one says")),
                one("develop", Kind.PARTS, t("what happens when its code changes")),
                one("attach", Kind.TRUTH, t("its log is shown with the others")),
                one("post_start", Kind.LIST, t("what is done just after it starts")),
                one("pre_stop", Kind.LIST, t("what is done just before it stops")),
                one("use_api_socket", Kind.TRUTH, t("may command docker")),
                one("models", Kind.LIST, t("the models it calls")),
                one("provider", Kind.PARTS, ""),
                one("blkio_config", Kind.PARTS, t("how fast it may read and write the disk")),
                one("cgroup", Kind.CHOICE, "", "host", "private"),
                one("cgroup_parent", Kind.WORD, ""),
                one("cpu_count", Kind.FIGURE, ""),
                one("cpu_percent", Kind.FIGURE, ""),
                one("cpu_period", Kind.FIGURE, ""),
                one("cpu_quota", Kind.FIGURE, ""),
                one("cpu_rt_period", Kind.FIGURE, ""),
                one("cpu_rt_runtime", Kind.FIGURE, ""),
                one("driver_opts", Kind.PAIRS, ""),
                one("isolation", Kind.WORD, ""),
                one("storage_opt", Kind.PAIRS, ""),
                one("pre_start", Kind.LIST, ""),
                one("pull_refresh_after", Kind.TIME, ""),
                one("umask", Kind.WORD, ""));
    }

    private static void servicesBuild(Book book) {
        book.place("services.*.build",
                one("context", Kind.WORD, t("the folder it is made from"), "."),
                one("dockerfile", Kind.WORD, t("the file that says how"), "Dockerfile"),
                one("dockerfile_inline", Kind.WORD, t("how, written here")),
                one("target", Kind.WORD, t("the stage it stops at")),
                one("args", Kind.PAIRS, t("values given while it is made")),
                one("cache_from", Kind.LIST, t("where layers made before are taken from")),
                one("cache_to", Kind.LIST, t("where its layers are kept")),
                one("no_cache", Kind.TRUTH, t("made from nothing each time")),
                one("pull", Kind.TRUTH, t("fetches what it starts from again")),
                one("network", Kind.WORD, t("the network while it is made")),
                one("platforms", Kind.LIST, t("the processors it is made for"), "linux/amd64", "linux/arm64"),
                one("secrets", Kind.LIST, t("the secrets read while it is made")),
                one("ssh", Kind.LIST, t("the keys used while it is made")),
                one("shm_size", Kind.SIZE, t("the memory its processes share")),
                one("tags", Kind.LIST, t("the names it is given")),
                one("labels", Kind.PAIRS, t("words other programs read on it")),
                one("additional_contexts", Kind.PAIRS, t("other folders it takes from")),
                one("extra_hosts", Kind.LIST, t("names it knows, with their address")),
                one("privileged", Kind.TRUTH, t("every right on the server")),
                one("entitlements", Kind.LIST, ""),
                one("isolation", Kind.WORD, ""),
                one("provenance", Kind.WORD, ""),
                one("sbom", Kind.WORD, ""),
                one("ulimits", Kind.PAIRS, t("how many files and processes it may open")),
                one("no_cache_filter", Kind.LIST, ""));
    }

    private static void servicesHealthcheck(Book book) {
        book.place("services.*.healthcheck",
                one("test", Kind.WORD, t("the command that tells whether it is well")),
                one("interval", Kind.TIME, t("how often it is asked"), "10s", "30s", "1m"),
                one("timeout", Kind.TIME, t("how long it has to answer"), "5s"),
                one("retries", Kind.FIGURE, t("how many failures before it is not well"), "3", "5"),
                one("start_period", Kind.TIME, t("how long it has to start"), "30s"),
                one("start_interval", Kind.TIME, t("how often while it starts"), "2s"),
                one("disable", Kind.TRUTH, t("nobody asks")));
    }

    private static void servicesLogging(Book book) {
        book.place("services.*.logging",
                one("driver", Kind.CHOICE, t("where its log goes"),
                        "json-file", "local", "journald", "syslog", "none", "fluentd", "gelf", "awslogs", "gcplogs", "splunk"),
                one("options", Kind.PARTS, t("how much of it is kept")));
    }

    private static void servicesLoggingOptions(Book book) {
        book.place("services.*.logging.options",
                one("max-size", Kind.SIZE, t("how big a file of it may grow"), "10m", "50m"),
                one("max-file", Kind.FIGURE, t("how many of these files are kept"), "3", "5"),
                one("compress", Kind.TRUTH, t("the older files are packed")),
                one("mode", Kind.CHOICE, t("whether it waits until its line is written"), "blocking", "non-blocking"),
                one("max-buffer-size", Kind.SIZE, t("the lines kept in memory meanwhile"), "4m"),
                one("tag", Kind.WORD, t("the name its lines are given")),
                one("labels", Kind.WORD, ""),
                one("labels-regex", Kind.WORD, ""),
                one("env", Kind.WORD, ""),
                one("env-regex", Kind.WORD, ""));
    }

    private static void servicesDeploy(Book book) {
        book.place("services.*.deploy",
                one("replicas", Kind.FIGURE, t("how many of it run")),
                one("resources", Kind.PARTS, t("what it may take, what is kept for it")),
                one("restart_policy", Kind.PARTS, t("when it is started again")),
                one("update_config", Kind.PARTS, t("how a new one takes its place")),
                one("rollback_config", Kind.PARTS, t("how the one before comes back")),
                one("placement", Kind.PARTS, t("on which servers")),
                one("mode", Kind.CHOICE, t("how many of it run, or one for each server"), "replicated", "global", "replicated-job", "global-job"),
                one("endpoint_mode", Kind.CHOICE, "", "vip", "dnsrr"),
                one("labels", Kind.PAIRS, t("words other programs read on it")));
    }

    private static void servicesDeployResources(Book book) {
        book.place("services.*.deploy.resources",
                one("limits", Kind.PARTS, t("the most it may take")),
                one("reservations", Kind.PARTS, t("what is kept for it")));
    }

    private static void servicesDeployResourcesLimits(Book book) {
        book.place("services.*.deploy.resources.limits",
                one("memory", Kind.SIZE, t("the most memory it may take"), "512M", "1G"),
                one("cpus", Kind.CORES, t("the most cores it may take"), "0.5", "1"),
                one("pids", Kind.FIGURE, t("the most processes it may have")));
    }

    private static void servicesDeployResourcesReservations(Book book) {
        book.place("services.*.deploy.resources.reservations",
                one("memory", Kind.SIZE, t("the memory kept for it")),
                one("cpus", Kind.CORES, t("the cores kept for it")),
                one("devices", Kind.LIST, t("the graphics cards it may use")),
                one("generic_resources", Kind.LIST, ""));
    }

    private static void servicesDeployRestartPolicy(Book book) {
        book.place("services.*.deploy.restart_policy",
                one("condition", Kind.CHOICE, t("whether it comes back by itself"), "any", "on-failure", "none"),
                one("delay", Kind.TIME, t("how long before it is started again"), "5s"),
                one("max_attempts", Kind.FIGURE, t("how many times it is tried")),
                one("window", Kind.TIME, t("how long before it is said to hold")));
    }

    private static void servicesDeployUpdateConfig(Book book) {
        book.place("services.*.deploy.update_config",
                one("parallelism", Kind.FIGURE, t("how many at a time")),
                one("delay", Kind.TIME, t("how long between two")),
                one("failure_action", Kind.CHOICE, t("what is done when it does not hold"), "pause", "continue", "rollback"),
                one("monitor", Kind.TIME, t("how long before it is said to hold")),
                one("max_failure_ratio", Kind.CORES, ""),
                one("order", Kind.CHOICE, t("the old one stops first, or the new one starts first"), "stop-first", "start-first"));
    }

    private static void servicesDependsOn(Book book) {
        book.place("services.*.depends_on.*",
                one("condition", Kind.CHOICE, t("what is waited for"), "service_started", "service_healthy", "service_completed_successfully"),
                one("restart", Kind.TRUTH, t("starts again when that one does")),
                one("required", Kind.TRUTH, t("false: starts even without that one")));
    }

    private static void servicesNetworks(Book book) {
        book.place("services.*.networks.*",
                one("aliases", Kind.LIST, t("the other names it answers to there")),
                one("ipv4_address", Kind.WORD, t("its address there")),
                one("ipv6_address", Kind.WORD, t("its address there")),
                one("mac_address", Kind.WORD, t("the address of its network card")),
                one("priority", Kind.FIGURE, t("which network comes first")),
                one("gw_priority", Kind.FIGURE, t("which network leads outside")),
                one("link_local_ips", Kind.LIST, ""),
                one("driver_opts", Kind.PAIRS, ""),
                one("interface_name", Kind.WORD, ""),
                one("use_service_name_alias", Kind.TRUTH, ""));
    }

    private static void servicesPortsItem(Book book) {
        book.place("services.*.ports.[]",
                one("target", Kind.FIGURE, t("the port it answers on, inside")),
                one("published", Kind.FIGURE, t("the port of the server")),
                one("host_ip", Kind.WORD, t("127.0.0.1: only this server comes in"), "127.0.0.1"),
                one("protocol", Kind.CHOICE, "", "tcp", "udp"),
                one("mode", Kind.CHOICE, "", "host", "ingress"),
                one("name", Kind.WORD, ""),
                one("app_protocol", Kind.WORD, ""));
    }

    private static void servicesVolumesItem(Book book) {
        book.place("services.*.volumes.[]",
                one("type", Kind.CHOICE, t("a volume, a folder of the server, or memory only"), "volume", "bind", "tmpfs"),
                one("source", Kind.WORD, t("the volume, or the folder of the server")),
                one("target", Kind.WORD, t("where it finds it")),
                one("read_only", Kind.TRUTH, t("reads it and cannot write in it")),
                one("bind", Kind.PARTS, ""),
                one("volume", Kind.PARTS, ""),
                one("tmpfs", Kind.PARTS, ""),
                one("image", Kind.PARTS, ""),
                one("consistency", Kind.WORD, ""));
    }

    private static void servicesEnvFileItem(Book book) {
        book.place("services.*.env_file.[]",
                one("path", Kind.WORD, t("the files its variables come from")),
                one("required", Kind.TRUTH, t("false: starts even without that file")),
                one("format", Kind.CHOICE, "", "raw"));
    }

    private static void servicesExtends(Book book) {
        book.place("services.*.extends",
                one("file", Kind.WORD, t("the file that one is in")),
                one("service", Kind.WORD, t("the one it starts from")));
    }

    private static void servicesDevelop(Book book) {
        book.place("services.*.develop",
                one("watch", Kind.LIST, t("the folders that are followed")));
    }

    private static void networks(Book book) {
        book.place("networks.*",
                one("driver", Kind.CHOICE, t("the kind of network"), "bridge", "overlay", "macvlan", "ipvlan", "host", "none"),
                one("external", Kind.TRUTH, t("made elsewhere: this file only uses it")),
                one("internal", Kind.TRUTH, t("closed: nobody on it reaches the internet")),
                one("name", Kind.WORD, t("its name for docker")),
                one("attachable", Kind.TRUTH, t("others may be put on it by hand")),
                one("enable_ipv6", Kind.TRUTH, t("with ipv6 too")),
                one("enable_ipv4", Kind.TRUTH, ""),
                one("driver_opts", Kind.PAIRS, t("settings of that kind of network")),
                one("ipam", Kind.PARTS, t("the addresses it gives")),
                one("labels", Kind.PAIRS, t("words other programs read on it")));
    }

    private static void networksIpam(Book book) {
        book.place("networks.*.ipam",
                one("driver", Kind.WORD, ""),
                one("config", Kind.LIST, t("the addresses it gives")),
                one("options", Kind.PAIRS, ""));
    }

    private static void networksIpamConfigItem(Book book) {
        book.place("networks.*.ipam.config.[]",
                one("subnet", Kind.WORD, t("all its addresses"), "172.28.0.0/16"),
                one("gateway", Kind.WORD, t("the address that leads outside")),
                one("ip_range", Kind.WORD, t("those it gives by itself")),
                one("aux_addresses", Kind.PAIRS, ""));
    }

    private static void volumes(Book book) {
        book.place("volumes.*",
                one("driver", Kind.WORD, t("the kind of volume"), "local"),
                one("driver_opts", Kind.PAIRS, t("settings of that kind of volume")),
                one("external", Kind.TRUTH, t("made elsewhere: this file only uses it")),
                one("name", Kind.WORD, t("its name for docker")),
                one("labels", Kind.PAIRS, t("words other programs read on it")));
    }

    private static void secrets(Book book) {
        book.place("secrets.*",
                one("file", Kind.WORD, t("the file of the server it is read from")),
                one("environment", Kind.WORD, t("the variable it is taken from")),
                one("external", Kind.TRUTH, t("made elsewhere: this file only uses it")),
                one("name", Kind.WORD, t("its name for docker")),
                one("labels", Kind.PAIRS, ""),
                one("driver", Kind.WORD, ""),
                one("driver_opts", Kind.PAIRS, ""),
                one("template_driver", Kind.WORD, ""));
    }

    private static void configs(Book book) {
        book.place("configs.*",
                one("file", Kind.WORD, t("the file of the server it is read from")),
                one("content", Kind.WORD, t("what it holds, written here")),
                one("environment", Kind.WORD, t("the variable it is taken from")),
                one("external", Kind.TRUTH, t("made elsewhere: this file only uses it")),
                one("name", Kind.WORD, t("its name for docker")),
                one("labels", Kind.PAIRS, ""),
                one("template_driver", Kind.WORD, ""));
    }
}
