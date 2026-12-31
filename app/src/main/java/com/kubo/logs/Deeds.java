package com.kubo.logs;

import com.kubo.logs.Deed.Sort;
import com.kubo.logs.ShellSteps.Step;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Says what a command does from its text: which of its programs changes something, and what it changes.
 *
 * <p>A program that is not known is said to be run, never to have only read: better one line too many than something done and
 * not shown.
 */
public final class Deeds {

    /** The same few hundred commands come back all day: what each does is worked out once. */
    private static final Map<String, Deed> KNOWN = new ConcurrentHashMap<>();
    private static final int MOST_KNOWN = 20_000;

    private static final Pattern LONG_ID = Pattern.compile("\\b(?:sha256:)?([0-9a-f]{12})[0-9a-f]{52}\\b");
    private static final Pattern STUCK = Pattern.compile("-[a-zA-Z]*O(.*)");
    private static final Pattern TRASH = Pattern.compile("/(Trash|\\.Trash[^/]*)/(\\d+/)?files(/|$)");
    private static final Deed NOTHING = new Deed(Sort.LOOK, "read", "");

    /** Words of the shell that neither read nor change anything. */
    private static final Set<String> NEUTRAL = Set.of("echo", "printf", "test", "[", "[[", "true", "false", ":", "exit", "return", "local",
            "export", "set", "unset", "read", "shift", "trap", "umask", "wait", "sleep", "command", "type", "which", "hash", "let", "break",
            "continue", "]", "]]", "readonly", "declare", "typeset", "alias", "ulimit", "shopt", "cd", "pushd", "popd", "in", "times", "mktemp",
            "yes", "seq", "basename", "dirname", "getopts", "clear", "logout", "help", "history", "sync");
    /** Programs that only read, and what they read. */
    private static final Map<String, String> READERS = Map.ofEntries(Map.entry("ps", "processes"), Map.entry("top", "processes"),
            Map.entry("htop", "processes"), Map.entry("btop", "processes"), Map.entry("pgrep", "processes"), Map.entry("pidof", "processes"),
            Map.entry("pstree", "processes"), Map.entry("df", "disks"), Map.entry("lsblk", "disks"), Map.entry("blkid", "disks"),
            Map.entry("findmnt", "disks"), Map.entry("iostat", "disks"), Map.entry("free", "memory"), Map.entry("vmstat", "memory"),
            Map.entry("ss", "connections"), Map.entry("netstat", "connections"), Map.entry("lsof", "open files"), Map.entry("fuser", "open files"),
            Map.entry("journalctl", "journals"), Map.entry("dmesg", "journals"), Map.entry("id", "accounts"), Map.entry("who", "accounts"),
            Map.entry("w", "accounts"), Map.entry("whoami", "accounts"), Map.entry("last", "accounts"), Map.entry("lastb", "accounts"),
            Map.entry("lastlog", "accounts"), Map.entry("getent", "accounts"), Map.entry("groups", "accounts"), Map.entry("uname", "machine"),
            Map.entry("hostname", "machine"), Map.entry("nproc", "machine"), Map.entry("uptime", "machine"), Map.entry("lscpu", "machine"),
            Map.entry("lspci", "machine"), Map.entry("lsusb", "machine"), Map.entry("dmidecode", "machine"), Map.entry("sensors", "machine"),
            Map.entry("lsmod", "machine"), Map.entry("systemd-detect-virt", "machine"), Map.entry("systemd-analyze", "start-up"),
            Map.entry("apt-cache", "packages"), Map.entry("dpkg-query", "packages"), Map.entry("apt-config", "packages"),
            Map.entry("rpm", "packages"), Map.entry("dig", "addresses"), Map.entry("host", "addresses"), Map.entry("nslookup", "addresses"),
            Map.entry("resolvectl", "addresses"), Map.entry("ping", "addresses"), Map.entry("traceroute", "addresses"),
            Map.entry("mtr", "addresses"), Map.entry("arp", "addresses"), Map.entry("nvidia-smi", "machine"), Map.entry("atq", "crontabs"));
    /** Programs that only read the file they are given, or what comes to them. */
    private static final Set<String> FILE_READERS = Set.of("cat", "head", "tail", "less", "more", "grep", "egrep", "fgrep", "zgrep", "rg", "awk",
            "gawk", "mawk", "ls", "ll", "la", "dir", "tree", "stat", "file", "wc", "sort", "uniq", "cut", "tr", "rev", "tac", "nl", "od", "xxd",
            "hexdump",
            "base64", "md5sum", "sha1sum", "sha256sum", "sha512sum", "cksum", "b2sum", "diff", "cmp", "comm", "join", "paste", "column", "fold",
            "fmt", "readlink", "realpath", "namei", "du", "strings", "jq", "yq", "zcat", "bzcat", "xzcat", "zstdcat", "zless", "getfacl", "lsattr",
            "getcap", "date", "env", "printenv", "locale", "iconv", "numfmt", "expr", "bc", "pwd", "tput", "man", "watch", "logger", "cal",
            "locate", "whereis", "getconf", "tee", "expand", "shuf", "zipinfo", "openssl", "visudo", "sshd", "timeout", "xargs", "nice");
    /** Those that run the command after them, with their options that take a value. */
    private static final Map<String, String> PREFIXES = Map.ofEntries(Map.entry("sudo", "ugpCrtThD"), Map.entry("doas", "uC"),
            Map.entry("nice", "n"), Map.entry("ionice", "cnp"), Map.entry("nohup", ""), Map.entry("exec", "a"), Map.entry("builtin", ""),
            Map.entry("stdbuf", "ioe"), Map.entry("timeout", "sk"), Map.entry("xargs", "nIPLdsaE"), Map.entry("setsid", ""),
            Map.entry("env", "uCS"), Map.entry("time", ""), Map.entry("unbuffer", ""), Map.entry("chronic", ""), Map.entry("runuser", "ug"),
            Map.entry("busybox", ""), Map.entry("eatmydata", ""), Map.entry("flock", "w"));

    /** What scripts sent on the standard input are known by: they are named after a "#". */
    private static final String NAMED = "sh -s  # kubo ";
    private static final Map<String, String> SCRIPTS = Map.of("machine", "machine", "use", "processor, memory, network", "ports", "listening ports",
            "vitals", "machine", "updates", "packages", "space", "disk", "trust", "links between servers", "pulse", "machine");

    /** "500 entries" or "(500)", where Kubo names what it did to more than it could name. */
    private static final Pattern SEVERAL = Pattern.compile("(?<=^(?:mv|rm)[^\n]{0,20}? )(\\d+) entries\\b|\\((\\d+)\\)$");

    /** What was found so far in one line, and how much it says of what the line is for. */
    private record Found(Deed deed, int weight) {
    }

    private Deeds() {
    }

    /** What this command does. */
    public static Deed of(String command) {
        Deed known = KNOWN.get(command);
        if (known != null) {
            return known;
        }
        Deed deed;
        try {
            deed = read(command, 0);
        } catch (RuntimeException unreadable) {
            // Not shell that this reads: then it is only known to have been run.
            deed = new Deed(Sort.RUN, "run", first(command));
        }
        if (KNOWN.size() < MOST_KNOWN) {
            KNOWN.put(command, deed);
        }
        return deed;
    }

    private static Deed read(String command, int deep) {
        String line = command.strip();
        if (line.startsWith(NAMED)) {
            return script(line.substring(NAMED.length()).strip());
        }
        Matcher several = SEVERAL.matcher(line);
        if (several.find()) {
            // Too many to name them: the line says how many.
            Deed deed = read(line.substring(0, several.start()) + "many" + line.substring(several.end()), deep + 1);
            return new Deed(deed.sort(), deed.verb(), "", Integer.parseInt(several.group(1) == null ? several.group(2) : several.group(1)));
        }
        Found best = null;
        String folder = "";
        for (Step step : ShellSteps.of(line)) {
            if (step.words().size() > 1 && step.words().getFirst().equals("cd")) {
                folder = step.words().getLast();
            }
            Found found = step.words().isEmpty() ? null : program(step.words(), deep);
            for (String file : step.written()) {
                if (lasting(file)) {
                    found = heavier(found, new Found(new Deed(Sort.FILE, "write", file), 40));
                }
            }
            if (found != null && found.deed().sort() == Sort.GIT && found.deed().object().isEmpty() && !folder.contains(ShellSteps.UNKNOWN)) {
                found = new Found(new Deed(Sort.GIT, found.deed().verb(), folder), found.weight());
            }
            best = heavier(best, found);
        }
        return best == null ? NOTHING : best.deed();
    }

    private static Found heavier(Found one, Found other) {
        return one == null || other != null && other.weight() > one.weight() ? other : one;
    }

    private static Deed script(String name) {
        String[] parts = name.split(": ", 2);
        if (parts.length == 2 && !parts[1].equals("read")) {
            return new Deed(Sort.PEOPLE, parts[1].split("[ ,]")[0].isEmpty() ? "change" : "change", "links between servers");
        }
        if (name.equals("bridge")) {
            return new Deed(Sort.DOOR, "change", "bridge between servers");
        }
        return look(name.startsWith("hardware") ? "machine" : name.startsWith("bridge") || name.startsWith("links") ? "links between servers"
                : SCRIPTS.getOrDefault(name, name));
    }

    /** The same, with what completes it. */
    private static Found told(Found found, String with) {
        return with.contains(ShellSteps.UNKNOWN) ? found : new Found(found.deed().with(with), found.weight());
    }

    private static Deed look(String what) {
        return new Deed(Sort.LOOK, "read", what);
    }

    private static Found seen(String what) {
        return new Found(look(what), what.isEmpty() ? 1 : what.startsWith("/") ? 3 : 4);
    }

    private static Found did(Sort sort, int weight, String verb, String object) {
        return new Found(new Deed(sort, verb, named(object)), weight);
    }

    /** The same for several things: the first one is named, the others are counted. */
    private static Found did(Sort sort, int weight, String verb, List<String> objects) {
        List<String> told = objects.stream().filter(one -> !one.equals(ShellSteps.UNKNOWN)).toList();
        if (told.isEmpty()) {
            return did(sort, weight, verb, "");
        }
        return new Found(new Deed(sort, verb, named(told.getFirst()), told.size() - 1), weight);
    }

    /** As it is shown: docker's long names are told by their beginning, the way docker does. */
    private static String named(String object) {
        return LONG_ID.matcher(object.replace(ShellSteps.UNKNOWN, "\u2026").strip()).replaceAll("$1");
    }

    /** True for a file that is still there afterwards: not a device, nor one the command made for itself. */
    private static boolean lasting(String file) {
        String name = file.substring(file.lastIndexOf('/') + 1);
        return !file.isEmpty() && !file.startsWith("/dev/") && !file.startsWith("/proc/") && !file.startsWith(ShellSteps.UNKNOWN)
                && !name.startsWith(".kubo") && !name.endsWith(".kubo") && !file.startsWith("/tmp/kubo") && !file.startsWith("/tmp/.kubo")
                && !file.startsWith("/run/kubo") && !name.equals(ShellSteps.UNKNOWN);
    }

    /** What follows a command without its options; those of {@code valued} take the word after them too. */
    private static List<String> bare(List<String> words, int from, String... valued) {
        Set<String> takes = Set.of(valued);
        List<String> left = new ArrayList<>();
        boolean over = false;
        for (int i = from; i < words.size(); i++) {
            String word = words.get(i);
            if (over || !word.startsWith("-") || word.equals("-")) {
                left.add(word);
            } else if (word.equals("--")) {
                over = true;
            } else if (takes.contains(word)) {
                i++;
            }
        }
        return left;
    }

    private static String at(List<String> words, int index) {
        return index < words.size() ? words.get(index) : "";
    }

    private static boolean has(List<String> words, String... any) {
        for (String one : any) {
            if (words.contains(one)) {
                return true;
            }
        }
        return false;
    }

    /** What comes after an option, as its next word or stuck to it. */
    private static String value(List<String> words, String... options) {
        for (int i = 1; i < words.size(); i++) {
            for (String option : options) {
                if (words.get(i).equals(option)) {
                    return at(words, i + 1);
                }
                if (words.get(i).startsWith(option + "=")) {
                    return words.get(i).substring(option.length() + 1);
                }
            }
        }
        return "";
    }

    private static String first(String command) {
        String[] words = command.strip().split("\\s+", 2);
        return words[0].length() > 60 ? words[0].substring(0, 60) : words[0];
    }

    /** The words past "sudo -u x", "nice -n 19" and the like. */
    private static List<String> naked(List<String> words) {
        List<String> left = words;
        for (int turn = 0; turn < 6 && !left.isEmpty(); turn++) {
            String name = name(left.getFirst());
            if (name.equals("command") && left.size() > 1 && !left.get(1).startsWith("-")) {
                left = left.subList(1, left.size());
                continue;
            }
            String valued = PREFIXES.get(name);
            if (valued == null) {
                return left;
            }
            int i = 1;
            for (; i < left.size(); i++) {
                String word = left.get(i);
                if (word.equals("--")) {
                    i++;
                    break;
                }
                if (word.startsWith("-") && word.length() > 1) {
                    if (word.length() == 2 && valued.indexOf(word.charAt(1)) >= 0) {
                        i++;
                    }
                } else if (!word.matches("[A-Za-z_][A-Za-z0-9_]*=(?s:.*)")
                        && !(name.equals("timeout") && word.matches("[0-9.]+[smhd]?|" + ShellSteps.UNKNOWN))
                        && !(name.equals("flock") && word.startsWith("/"))) {
                    break;
                }
            }
            if (i >= left.size()) {
                return name.equals("sudo") || name.equals("env") || name.equals("xargs") || name.equals("timeout") ? List.of("true") : left;
            }
            left = left.subList(i, left.size());
        }
        return left;
    }

    private static String name(String program) {
        return program.substring(program.lastIndexOf('/') + 1);
    }

    private static Found program(List<String> all, int deep) {
        List<String> words = naked(all);
        if (words.isEmpty()) {
            return null;
        }
        String name = name(words.getFirst());
        if (NEUTRAL.contains(name) || name.isEmpty()) {
            return name.equals("cd") && words.size() > 1 ? new Found(new Deed(Sort.LOOK, "go to", at(words, 1).replace(ShellSteps.UNKNOWN, "\u2026")),
                    2) : null;
        }
        if (words.size() == 2 && Set.of("--version", "-V", "version").contains(words.get(1))) {
            return seen(name);
        }
        return switch (name) {
            case "systemctl" -> systemctl(words);
            case "service" -> words.size() > 2 && !at(words, 2).equals("status") ? did(Sort.POWER, 70, verb(at(words, 2)), at(words, 1))
                    : seen("services");
            case "initctl", "rc-service" -> did(Sort.POWER, 60, "run", at(words, 1));
            case "reboot", "poweroff", "halt" -> did(Sort.POWER, 100, name.equals("reboot") ? "restart" : "turn off", "machine");
            case "shutdown" -> has(words, "-c") ? did(Sort.POWER, 60, "cancel the stop of", "machine")
                    : did(Sort.POWER, 100, has(words, "-r") ? "restart" : "turn off", "machine");
            case "docker", "podman" -> docker(words, deep);
            case "docker-compose" -> compose(words, 0);
            case "kubectl", "k3s", "microk8s", "oc" -> kubectl(words);
            case "helm" -> helm(words);
            case "apt", "apt-get", "aptitude", "dnf", "yum", "zypper", "apk", "snap", "flatpak", "brew", "pip", "pip3", "npm", "pnpm", "yarn", "gem",
                 "cargo" -> packages(name, words);
            case "apt-mark" -> Set.of("hold", "unhold").contains(at(words, 1)) ? did(Sort.PACKAGE, 60, at(words, 1).equals("hold") ? "hold back"
                    : "let go", bare(words, 2)) : at(words, 1).startsWith("show") ? seen("packages")
                            : did(Sort.PACKAGE, 50, "change", bare(words, 2));
            // How Kubo names it in its journal.
            case "add" -> at(words, 1).contains("://") ? did(Sort.PACKAGE, 60, "add the source", at(words, 1)) : did(Sort.RUN, 5, "run", name);
            case "add-apt-repository", "apt-add-repository" -> did(Sort.PACKAGE, 60, "add the source", bare(words, 1));
            case "dpkg" -> dpkg(words);
            case "rm", "rmdir", "unlink", "shred" -> gone(bare(words, 1, "-n", "--iterations"));
            case "mv", "cp", "ln", "rsync", "scp", "install" -> moved(name, words);
            case "mkdir" -> made("create", bare(words, 1, "-m"), 25);
            case "touch" -> made("create", bare(words, 1, "-r", "-d", "-t"), 26);
            case "truncate" -> made("empty", bare(words, 1, "-s", "--size"), 45);
            case "mkfifo", "mknod" -> made("create", bare(words, 1), 15);
            case "chmod", "chown", "chgrp", "setfacl", "chattr", "setcap" -> rights(name, words);
            case "tee" -> made("write", bare(words, 1), 41);
            case "dd" -> dd(words);
            case "sed", "perl" -> has(words, "-i") || words.stream().anyMatch(word -> word.matches("-[a-zE]*i(\\..*)?|--in-place.*"))
                    ? edited(words) : seen(path(words));
            case "tar", "bsdtar" -> tar(words);
            case "zip", "7z", "7za", "7zz" -> name.equals("zip") || at(words, 1).equals("a")
                    ? did(Sort.FILE, 50, "pack", at(bare(words, name.equals("zip") ? 1 : 2), 0))
                    : at(words, 1).matches("[xe]") ? did(Sort.FILE, 50, "unpack", at(bare(words, 2), 0)) : seen(path(words));
            case "unzip" -> words.stream().anyMatch(word -> word.matches("-[lvtpZz].*")) ? seen(path(words))
                    : did(Sort.FILE, 50, "unpack", at(bare(words, 1, "-d"), 0));
            case "gzip", "gunzip", "bzip2", "bunzip2", "xz", "unxz", "zstd", "unzstd", "lz4" -> {
                List<String> files = bare(words, 1);
                yield files.isEmpty() || files.getFirst().equals("-") || words.stream()
                        .anyMatch(word -> word.matches("-[a-z0-9]*[clt][a-z0-9]*|--stdout|--test|--list"))
                        ? null : did(Sort.FILE, 45, name.startsWith("un") || name.startsWith("gun") || name.startsWith("bun") || has(words, "-d")
                        ? "unpack" : "pack", files);
            }
            case "find" -> found(words, deep);
            case "curl", "wget" -> fetched(name, words);
            case "nano", "vi", "vim", "emacs", "micro", "ed", "editor", "sudoedit" -> did(Sort.FILE, 45, "edit", bare(words, 1));
            case "useradd", "adduser" -> did(Sort.PEOPLE, 62, "add the account", last(words));
            case "userdel", "deluser" -> did(Sort.PEOPLE, 63, "delete the account", last(words));
            case "usermod", "gpasswd", "chsh", "chfn", "chage" -> has(words, "-l") && name.equals("chage") ? seen("accounts") : account(name, words);
            case "passwd" -> has(words, "-S", "--status") ? seen("accounts") : did(Sort.PEOPLE, 57, has(words, "-l", "--lock") ? "lock the account"
                    : has(words, "-u", "--unlock") ? "unlock the account" : "change the password of", last(words));
            case "chpasswd" -> did(Sort.PEOPLE, 57, "change the password of", "");
            case "groupadd", "addgroup" -> did(Sort.PEOPLE, 50, "add the group", last(words));
            case "groupdel", "delgroup" -> did(Sort.PEOPLE, 51, "delete the group", last(words));
            case "loginctl" -> at(words, 1).matches("terminate.*|kill.*") ? did(Sort.PEOPLE, 60, "close the session of", at(words, 2))
                    : at(words, 1).matches("enable.*|disable.*") ? did(Sort.PEOPLE, 30, "change the account", at(words, 2)) : seen("accounts");
            case "ssh-keygen" -> has(words, "-l", "-lf", "-y", "-F", "-E", "-yf") || words.size() == 1 ? seen("keys")
                    : did(Sort.PEOPLE, 55, has(words, "-R") ? "forget the host" : has(words, "-p") ? "lock the key" : "create the key",
                    has(words, "-R") ? value(words, "-R") : value(words, "-f"));
            case "crontab" -> crontab(words);
            case "at", "batch" -> did(Sort.TASK, 55, "plan", "");
            case "ufw" -> ufw(words);
            case "firewall-cmd" -> firewalld(words);
            case "iptables", "ip6tables" -> words.stream().anyMatch(word -> word.matches("-[ADIRFXPNZ]|--(append|delete|insert|flush|policy).*"))
                    ? did(Sort.DOOR, 60, "change the rule", String.join(" ", words.subList(1, words.size()))) : seen("firewall");
            case "iptables-restore", "ip6tables-restore", "netfilter-persistent" -> did(Sort.DOOR, 58, "change", "firewall");
            case "iptables-save", "ip6tables-save", "nft" -> name.equals("nft")
                    && words.stream().anyMatch(word -> word.matches("add|delete|insert|flush|-f|destroy"))
                    ? did(Sort.DOOR, 60, "change", "firewall") : seen("firewall");
            case "fail2ban-client" -> fail2ban(words);
            case "conntrack" -> has(words, "-D") ? did(Sort.DOOR, 55, "cut the connections of", value(words, "-s", "-d")) : seen("connections");
            case "ss" -> words.stream().anyMatch(word -> word.matches("-K|--kill")) ? did(Sort.DOOR, 55, "cut the connections of", last(words))
                    : seen("connections");
            case "ip" -> has(words, "add", "del", "delete", "set", "replace", "flush", "change") ? did(Sort.DOOR, 50, "change the network",
                    String.join(" ", words.subList(1, words.size()))) : seen("addresses");
            case "wg" -> has(words, "set", "setconf", "syncconf", "addconf") ? did(Sort.DOOR, 55, "change the bridge", at(words, 2))
                    : seen("links between servers");
            case "wg-quick" -> did(Sort.DOOR, 58, at(words, 1).equals("down") ? "close the bridge" : "open the bridge", at(words, 2));
            case "nmcli", "ifconfig", "netplan" -> words.size() < 3 || has(words, "show", "status", "get") ? seen("addresses")
                    : did(Sort.DOOR, 50, "change the network", String.join(" ", words.subList(1, words.size())));
            case "kill", "pkill", "killall", "skill" -> killed(name, words);
            case "renice" -> did(Sort.POWER, 40, "change the rank of", last(words));
            case "sysctl" -> has(words, "-w", "-p", "--system") || words.stream().skip(1).anyMatch(word -> word.contains("="))
                    ? did(Sort.SETTING, 55, "set", at(bare(words, 1), 0)) : seen("machine");
            case "swapon", "swapoff", "mkswap" -> has(words, "--show", "-s") || words.size() == 1 ? seen("memory")
                    : did(Sort.SETTING, 52, name.equals("swapoff") ? "stop" : "start", last(words));
            case "fallocate" -> made("create", List.of(last(words)), 40);
            case "mount", "umount" -> words.size() < 2 || has(words, "-l") ? seen("disks")
                    : did(Sort.SETTING, 55, name.equals("mount") ? "mount" : "unmount",
                    last(words));
            case "hostnamectl", "timedatectl", "localectl" -> at(words, 1).startsWith("set-") ? did(Sort.SETTING, 55, "set",
                    at(words, 1).substring(4) + " " + at(words, 2)) : name.equals("hostnamectl") && at(words, 1).equals("hostname")
                            && words.size() > 2
                    ? did(Sort.SETTING, 55, "set", "hostname " + at(words, 2)) : seen("machine");
            case "modprobe", "rmmod", "insmod" -> did(Sort.SETTING, 50, name.equals("rmmod") ? "stop" : "start", last(words));
            case "journalctl" -> words.stream().anyMatch(word -> word.startsWith("--vacuum") || word.equals("--rotate"))
                    ? did(Sort.GONE, 58, "empty", "journals") : seen("journals");
            case "nginx" -> has(words, "-s") ? did(Sort.POWER, 65, value(words, "-s").equals("reload") ? "reload" : "stop", "nginx")
                    : words.stream().anyMatch(word -> word.matches("-[tTvV]+q?")) ? seen("nginx") : did(Sort.POWER, 60, "start", "nginx");
            case "apachectl", "apache2ctl", "httpd", "caddy", "haproxy" -> has(words, "configtest", "-t", "-S", "-M", "validate", "version", "-v",
                    "adapt", "-c")
                    ? seen(name) : has(words, "restart", "graceful", "reload", "stop", "start") ? did(Sort.POWER, 65, verb(at(words, 1)), name)
                            : seen(name);
            case "a2ensite", "a2dissite", "a2enmod", "a2dismod" -> did(Sort.SETTING, 55, name.startsWith("a2en") ? "enable" : "disable", last(words));
            case "certbot" -> has(words, "certificates") || words.size() < 2 ? seen("certificates") : did(Sort.PEOPLE, 58, "renew", "certificates");
            case "pm2" -> apps(words, Set.of("jlist", "list", "ls", "l", "status", "logs", "log", "describe", "show", "info", "prettylist", "pid",
                    "ping", "monit",
                    "conf", "report", "env", "id"), "pm2");
            case "supervisorctl" -> apps(words, Set.of("status", "pid", "avail", "version", "tail", "maintail"), "supervisor");
            case "git" -> git(words);
            case "gh" -> github(words);
            case "psql", "mysql", "mariadb", "sqlite3", "mongosh", "mongo" -> sql(name, words);
            case "redis-cli", "valkey-cli" -> redis(words);
            case "pg_dump", "pg_dumpall", "mysqldump", "mariadb-dump", "mongodump" -> did(Sort.DATA, 48, "back up", last(words));
            case "pg_restore", "mongorestore" -> did(Sort.DATA, 60, "restore the base", value(words, "-d", "--dbname", "--db", "--nsInclude"));
            case "createdb", "dropdb", "createuser", "dropuser" -> did(name.startsWith("drop") ? Sort.GONE : Sort.DATA, 60,
                    name.startsWith("drop") ? "delete" : "create", last(words));
            case "virsh", "qm", "pct", "pvesh" -> machine(name, words);
            case "smartctl" -> has(words, "-t", "-X") ? did(Sort.SETTING, 50, "test the disk", last(words)) : seen("disks");
            case "mdadm", "zpool", "zfs", "lvs", "vgs", "pvs" -> has(words, "--detail", "--examine", "status", "list", "get", "-D", "iostat")
                    || name.endsWith("s") && name.length() == 3 && !name.equals("zfs") ? seen("disks")
                    : did(Sort.SETTING, 58, "change the disk", last(words));
            case "tune2fs", "resize2fs", "lvextend", "lvresize", "parted", "fdisk", "growpart", "fsck", "mkfs", "mkfs.ext4", "mkfs.xfs", "wipefs" ->
                    has(words, "-l") ? seen("disks") : did(Sort.SETTING, 60, "change the disk", last(words));
            case "sh", "bash", "dash", "zsh", "su", "ash" -> shell(words, deep);
            case "ssh" -> words.stream().anyMatch(word -> word.contains("BatchMode=yes")) ? seen("keys")
                    : did(Sort.RUN, 12, "open a session on", at(bare(words, 1, "-i", "-p", "-l", "-o", "-F", "-J", "-L", "-R", "-D"), 0));
            case "gpg" -> has(words, "--import", "--delete-keys", "--gen-key", "--full-gen-key", "--dearmor", "--delete-secret-keys")
                    ? did(Sort.PEOPLE, 28, "change", "keys") : seen("keys");
            case "gpg-connect-agent", "ssh-add", "ssh-agent", "ssh-keyscan" -> seen("keys");
            case "tailscale", "headscale", "cloudflared" -> has(words, "up", "down", "set", "logout", "login", "create", "delete", "run", "route",
                    "expire", "register",
                    "install", "uninstall") ? did(Sort.DOOR, 55, "change the bridge", name) : seen("links between servers");
            default -> {
                String read = READERS.get(name);
                if (read != null) {
                    yield seen(read);
                }
                if (FILE_READERS.contains(name)) {
                    yield seen(path(words));
                }
                if (name.contains(ShellSteps.UNKNOWN) || words.getFirst().contains(ShellSteps.UNKNOWN)) {
                    yield null;
                }
                yield did(Sort.RUN, 5, "run", name.length() > 60 ? name.substring(0, 60) : name);
            }
        };
    }

    /** The word for what a service manager is asked. */
    private static String verb(String asked) {
        return switch (asked) {
            case "restart", "try-restart", "force-restart" -> "restart";
            case "reload", "reload-or-restart", "force-reload", "try-reload-or-restart", "graceful", "gracefulReload" -> "reload";
            case "start" -> "start";
            case "stop", "graceful-stop" -> "stop";
            case "kill" -> "stop at once";
            case "enable" -> "start with the server";
            case "disable" -> "no longer start with the server";
            case "delete", "remove", "del", "rm" -> "delete";
            case "pause", "suspend" -> "pause";
            case "unpause", "resume" -> "resume";
            case "scale" -> "scale";
            case "mask" -> "lock";
            case "unmask" -> "unlock";
            case "create" -> "create";
            case "" -> "run";
            default -> "change";
        };
    }

    private static Found account(String name, List<String> words) {
        String who = name.equals("gpasswd") ? value(words, "-a", "-d") : last(words);
        String group = name.equals("gpasswd") ? last(words) : value(words, "-aG", "-Ga", "-G", "--groups", "-g", "--gid");
        if (name.equals("gpasswd") || !group.isEmpty()) {
            return told(did(Sort.PEOPLE, 59, name.equals("gpasswd") && has(words, "-d") ? "take out of the group" : "add to the group", who), group);
        }
        String shell = value(words, "-s", "--shell");
        String login = value(words, "-l", "--login");
        String end = value(words, "-E", "--expiredate", "-e");
        if (name.equals("chage") && !end.isEmpty()) {
            return told(did(Sort.PEOPLE, 58, end.equals("-1") ? "no end any more for" : end.equals("1") || end.equals("0") ? "close the account"
                    : "set the end of", who), end.length() > 3 ? end : "");
        }
        return !shell.isEmpty() ? told(did(Sort.PEOPLE, 58, "change the shell of", who), shell)
                : name.equals("usermod") && !login.isEmpty() ? told(did(Sort.PEOPLE, 60, "rename the account", who), login)
                : did(Sort.PEOPLE, 58, has(words, "-L", "--lock") ? "lock the account" : has(words, "-U", "--unlock") ? "unlock the account"
                : "change the account", who);
    }

    private static Found systemctl(List<String> words) {
        List<String> left = bare(words, 1, "-H", "-M", "-t", "--type", "-p", "--property", "-n", "-o", "--state", "-s", "--signal", "--kill-whom");
        String asked = at(left, 0);
        List<String> units = left.isEmpty() ? List.of() : left.subList(1, left.size());
        return switch (asked) {
            case "restart", "try-restart", "reload", "reload-or-restart", "try-reload-or-restart", "start", "stop", "kill", "mask", "unmask" ->
                    did(Sort.POWER, asked.equals("start") ? 69 : 70, verb(asked), units);
            case "enable", "disable" -> did(Sort.POWER, has(words, "--now") ? 71 : 56, has(words, "--now") ? asked.equals("enable")
                    ? "start" : "stop" : verb(asked), units);
            case "daemon-reload", "daemon-reexec" -> did(Sort.SETTING, 10, "reload", "systemd");
            case "reset-failed" -> did(Sort.SETTING, 15, "clear the failure of", units);
            case "set-property" -> told(did(Sort.SETTING, 57, "limit", at(units, 0)),
                    String.join(" ", units.subList(Math.min(1, units.size()), units.size())));
            case "edit", "revert", "link", "add-wants", "set-default", "set-environment",
                    "import-environment" -> did(Sort.SETTING, 50, "change", units);
            case "reboot", "soft-reboot", "kexec" -> did(Sort.POWER, 100, "restart", "machine");
            case "poweroff", "halt", "suspend", "hibernate" -> did(Sort.POWER, 100, "turn off", "machine");
            default -> seen("services");
        };
    }

    // Docker

    private static Found docker(List<String> words, int deep) {
        int from = 1;
        while (from < words.size() && words.get(from).startsWith("-")) {
            from += Set.of("-H", "--host", "-c", "--context", "--config", "-l", "--log-level").contains(words.get(from)) ? 2 : 1;
        }
        String asked = at(words, from);
        List<String> rest = words.subList(Math.min(words.size(), from + 1), words.size());
        return switch (asked) {
            case "compose" -> compose(words, from);
            case "container" -> container(at(rest, 0), rest, deep);
            case "image" -> switch (at(rest, 0)) {
                case "rm", "prune" -> did(Sort.GONE, 60, "delete", at(rest, 0).equals("prune") ? List.of("unused images") : bare(rest, 1));
                case "pull", "build", "tag", "push", "load", "import" -> container(at(rest, 0), rest, deep);
                default -> seen("images");
            };
            case "network", "volume" -> switch (at(rest, 0)) {
                case "create" -> did(Sort.BOX, 55, asked.equals("network") ? "create the network" : "create the volume", last(rest));
                case "rm", "prune" -> did(Sort.GONE, 60, asked.equals("network") ? "delete the network" : "delete the volume", bare(rest, 1));
                case "connect", "disconnect" -> did(Sort.BOX, 55, at(rest, 0).equals("connect") ? "plug in" : "unplug", last(rest));
                default -> seen(asked.equals("network") ? "networks" : "volumes");
            };
            case "system" -> at(rest, 0).equals("prune") ? did(Sort.GONE, 62, "delete", "what docker no longer uses") : seen("containers");
            case "builder", "buildx" -> has(rest, "prune", "rm") ? did(Sort.GONE, 55, "empty", "build cache")
                    : has(rest, "build", "bake", "create", "use")
                    ? did(Sort.BOX, 55, "build", "") : seen("images");
            case "login", "logout" -> did(Sort.PEOPLE, 50, asked.equals("login") ? "sign in to" : "sign out of", at(bare(rest, 0, "-u", "-p"), 0));
            case "stack", "service", "swarm", "node", "secret", "config", "plugin", "context", "manifest",
                    "trust" -> has(rest, "ls", "ps", "inspect", "show")
                    ? seen("containers") : did(Sort.BOX, 55, "change", last(rest));
            default -> container(asked, words.subList(Math.min(words.size(), from), words.size()), deep);
        };
    }

    /** @param words starting with what is asked */
    private static Found container(String asked, List<String> words, int deep) {
        return switch (asked) {
            case "restart", "start", "stop", "kill", "pause", "unpause" -> did(Sort.BOX, 70, verb(asked),
                    bare(words, 1, "-t", "--time", "-s", "--signal"));
            case "rm" -> did(Sort.GONE, 66, "delete", bare(words, 1));
            case "prune" -> did(Sort.GONE, 60, "delete", "stopped containers");
            case "rmi" -> did(Sort.GONE, 60, "delete", bare(words, 1));
            case "run", "create" -> {
                String name = value(words, "--name");
                yield has(words, "--rm") && name.isEmpty() ? did(Sort.RUN, 30, "run", image(words))
                        : did(Sort.BOX, 72, asked.equals("run") ? "start" : "create",
                        name.isEmpty() ? image(words) : name);
            }
            case "update" -> told(did(Sort.BOX, 60, "limit", last(words)),
                    String.join(" ", words.subList(1, Math.max(1, words.size() - 1))).replace("--", ""));
            case "rename" -> did(Sort.BOX, 60, "rename", at(bare(words, 1), 0));
            case "commit" -> did(Sort.BOX, 55, "make an image of", at(bare(words, 1), 0));
            case "cp" -> did(Sort.FILE, 45, "copy", at(bare(words, 1), 0));
            case "pull" -> did(Sort.BOX, 50, "fetch the image", last(words));
            case "push" -> did(Sort.BOX, 50, "send the image", last(words));
            case "build" -> did(Sort.BOX, 58, "build", value(words, "-t", "--tag"));
            case "tag" -> did(Sort.BOX, 40, "name the image", last(words));
            case "load", "import" -> did(Sort.BOX, 50, "fetch the image", "");
            case "exec" -> {
                List<String> inner = bare(words, 1, "-u", "--user", "-w", "--workdir", "-e", "--env", "--env-file");
                if (inner.size() < 2 || deep > 3) {
                    yield did(Sort.RUN, 12, "enter", at(inner, 0));
                }
                // What runs in it, from the first word that is not an option on.
                int start = words.indexOf(inner.getFirst()) + 1;
                Found found = program(words.subList(start, words.size()), deep + 1);
                yield found == null ? seen("containers") : found.deed().sort() == Sort.LOOK ? new Found(found.deed(), 4)
                        : new Found(new Deed(found.deed().sort(), found.deed().verb(), found.deed().object().isEmpty() ? named(inner.getFirst())
                        : found.deed().object(), found.deed().more(), found.deed().with()), found.weight());
            }
            case "images", "history" -> seen("images");
            case "logs", "attach" -> seen("logs");
            case "stats", "top" -> seen("figures");
            default -> seen("containers");
        };
    }

    private static String image(List<String> words) {
        List<String> left = bare(words, 1, "-p", "--publish", "-v", "--volume", "-e", "--env", "--network", "--name", "-w", "-u", "--user",
                "--restart",
                "--entrypoint", "-l", "--label", "--mount", "--env-file", "-m", "--memory", "--cpus", "-h", "--hostname", "--log-opt", "--log-driver",
                "--gpus",
                "--cap-add", "--cap-drop", "--device", "--pull", "--platform", "--add-host", "--health-cmd", "--security-opt", "--tmpfs", "--net");
        return at(left, 0);
    }

    private static Found compose(List<String> words, int from) {
        String project = "";
        int i = from + 1;
        for (; i < words.size() && words.get(i).startsWith("-"); i++) {
            String word = words.get(i);
            if (Set.of("-f", "--file", "-p", "--project-name", "--project-directory", "--env-file", "--profile", "--ansi", "--progress", "--parallel")
                    .contains(word)) {
                i++;
                boolean named = word.equals("-p") || word.equals("--project-name");
                if (named || project.isEmpty() && (word.equals("-f") || word.equals("--file") || word.equals("--project-directory"))) {
                    project = at(words, i);
                }
            }
        }
        String asked = at(words, i);
        List<String> services = bare(words, i + 1, "-t", "--timeout", "--scale", "-e", "--env", "--name", "--pull", "-s", "--signal");
        String object = services.isEmpty() ? project : String.join(", ", services);
        return switch (asked) {
            case "up", "create" -> did(Sort.BOX, 75, "start", object);
            case "down" -> did(Sort.BOX, 75, "take down", project);
            case "restart", "start", "stop", "kill", "pause", "unpause" -> did(Sort.BOX, 70, verb(asked), object);
            case "rm" -> did(Sort.GONE, 66, "delete", object);
            case "pull", "build", "push" -> did(Sort.BOX, 55, asked.equals("build") ? "build" : asked.equals("pull") ? "fetch the image"
                    : "send the image", object);
            case "exec", "run" -> did(Sort.RUN, 30, "run in", at(services, 0));
            default -> seen("containers");
        };
    }

    private static Found kubectl(List<String> words) {
        List<String> left = bare(words, 1, "-n", "--namespace", "--context", "--kubeconfig", "-o", "--output", "-l", "--selector", "-f",
                "--filename", "-c",
                "--container", "--tail", "--since", "--replicas", "-p", "--patch", "--type", "--grace-period", "--timeout", "--limit");
        int from = at(left, 0).equals("kubectl") ? 1 : 0;
        String asked = at(left, from);
        String object = left.size() > from + 1 ? String.join(" ", left.subList(from + 1, left.size())) : value(words, "-f", "--filename");
        return switch (asked) {
            case "delete" -> did(Sort.GONE, 66, "delete", object);
            case "apply", "create", "replace", "run", "expose" -> did(Sort.BOX, 65, "deploy", object);
            case "scale", "autoscale" -> did(Sort.BOX, 65, "scale", object);
            case "rollout" -> Set.of("status", "history").contains(at(left, from + 1)) ? seen("cluster")
                    : did(Sort.BOX, 65, verb(at(left, from + 1)), last(left));
            case "set", "patch", "edit", "label", "annotate", "taint" -> did(Sort.BOX, 60, "change", object);
            case "cordon", "drain" -> did(Sort.BOX, 60, "take out of service", object);
            case "uncordon" -> did(Sort.BOX, 60, "put back in service", object);
            case "exec", "cp", "port-forward", "attach", "debug" -> did(Sort.RUN, 30, "run in", at(left, from + 1));
            default -> seen("cluster");
        };
    }

    private static Found helm(List<String> words) {
        return switch (at(words, 1)) {
            case "install", "upgrade", "rollback" -> did(Sort.BOX, 65, "deploy", at(bare(words, 2), 0));
            case "uninstall", "delete" -> did(Sort.GONE, 66, "delete", at(bare(words, 2), 0));
            default -> seen("cluster");
        };
    }

    // Packages

    private static Found packages(String tool, List<String> words) {
        if (has(words, "-s", "--simulate", "--dry-run", "--just-print", "--assumeno", "--print-uris")) {
            return seen("packages");
        }
        if (has(words, "-f", "--fix-broken") && tool.startsWith("apt") && bare(words, 1).size() < 2) {
            return did(Sort.PACKAGE, 90, "repair", "packages");
        }
        List<String> left = bare(words, 1, "-o", "-t", "-c", "--target-release", "-r", "--prefix", "--index-url");
        String asked = at(left, 0);
        List<String> names = left.size() > 1 ? left.subList(1, left.size()) : List.of();
        return switch (asked) {
            case "install", "reinstall", "add", "i", "ci", "build-dep" -> did(Sort.PACKAGE, 90, "install", names.isEmpty() ? List.of(tool) : names);
            case "remove", "purge", "uninstall", "erase", "del", "autoremove", "autopurge", "rm", "un" ->
                    did(Sort.PACKAGE, 91, "uninstall", names.isEmpty() ? List.of("unused packages") : names);
            case "upgrade", "dist-upgrade", "full-upgrade", "safe-upgrade", "refresh", "up", "distro-sync", "system-upgrade" ->
                    did(Sort.PACKAGE, 92, "update", names.isEmpty() ? List.of("packages") : names);
            // The lists of what exists, not the packages.
            case "update", "makecache" -> Set.of("npm", "pnpm", "yarn", "gem", "cargo", "dnf", "yum", "flatpak").contains(tool)
                    && !asked.equals("makecache")
                    ? did(Sort.PACKAGE, 92, "update", names.isEmpty() ? List.of("packages") : names)
                            : did(Sort.PACKAGE, 30, "read again", "list of packages");
            case "clean", "autoclean", "cache" -> did(Sort.GONE, 40, "empty", "package cache");
            case "run", "start", "test", "exec", "build", "publish" -> did(Sort.RUN, 20, "run", tool + " " + String.join(" ", left));
            default -> seen("packages");
        };
    }

    private static Found dpkg(List<String> words) {
        if (has(words, "-i", "--install", "--unpack")) {
            return did(Sort.PACKAGE, 88, "install", bare(words, 1));
        }
        if (has(words, "-r", "-P", "--remove", "--purge")) {
            return did(Sort.PACKAGE, 88, "uninstall", bare(words, 1));
        }
        return has(words, "--configure") ? did(Sort.PACKAGE, 70, "finish", "installs under way") : seen("packages");
    }

    // Files

    private static Found gone(List<String> files) {
        List<String> left = files.stream().filter(Deeds::lasting).toList();
        return left.isEmpty() ? null : did(Sort.GONE, 60, "delete", left);
    }

    private static Found made(String verb, List<String> files, int weight) {
        List<String> left = files.stream().filter(Deeds::lasting).toList();
        return left.isEmpty() ? null : did(Sort.FILE, weight, verb, left);
    }

    private static Found edited(List<String> words) {
        List<String> left = bare(words, 1, "-e", "-f");
        return made("edit", left.size() > 1 && !has(words, "-e") ? left.subList(1, left.size()) : left, 42);
    }

    private static Found moved(String name, List<String> words) {
        List<String> files = bare(words, 1, "-m", "-o", "-g", "-t", "--mode", "--owner", "--group", "-S", "-e", "--exclude", "-P", "-i",
                "--rsync-path");
        String to = has(words, "-t") ? value(words, "-t") : files.isEmpty() ? "" : files.getLast();
        String source = at(files, 0);
        if (name.equals("install") && has(words, "-d")) {
            return made("create", files, 25);
        }
        if (!lasting(to) || files.size() < 2 && !has(words, "-t")) {
            return null;
        }
        if (TRASH.matcher(to).find()) {
            return did(Sort.GONE, 61, "throw away", has(words, "-t") ? files : files.subList(0, files.size() - 1));
        }
        if (TRASH.matcher(source).find()) {
            return did(Sort.FILE, 61, "put back", to);
        }
        if (!lasting(source) || name.equals("install")) {
            // Made aside first, then put in its place.
            return did(Sort.FILE, name.equals("cp") ? 41 : name.equals("install") ? 61 : 55, "write", to);
        }
        return switch (name) {
            case "mv" -> did(Sort.FILE, 56, "move", files.subList(0, Math.max(1, files.size() - 1)));
            case "ln" -> did(Sort.FILE, 44, "create the link", to);
            default -> did(Sort.FILE, 50, "copy", files.subList(0, Math.max(1, files.size() - 1)));
        };
    }

    private static Found rights(String name, List<String> words) {
        List<String> left = bare(words, 1, "-m", "-x", "--reference", "-M", "-X");
        boolean plain = words.stream().noneMatch(word -> word.startsWith("--reference")) && !has(words, "-m", "-x", "-b", "-k");
        // "chmod go-rwx file" starts with the rights; "chmod -x file" looks like an option.
        List<String> files = plain && left.size() > 1 ? left.subList(1, left.size()) : left;
        List<String> lasting = files.stream().filter(Deeds::lasting).toList();
        return lasting.isEmpty() ? null : did(Sort.FILE, 30, name.equals("chown") || name.equals("chgrp") ? "change the owner of"
                : "change the rights of", lasting);
    }

    private static Found dd(List<String> words) {
        String to = words.stream().filter(word -> word.startsWith("of=")).findFirst().orElse("of=").substring(3);
        return lasting(to) ? did(Sort.FILE, 42, "write", to) : null;
    }

    private static Found tar(List<String> words) {
        String asked = at(words, 1);
        String letters = asked.startsWith("--") ? "" : asked;
        String file = value(words, "-f", "--file");
        if (file.isEmpty() && letters.contains("f")) {
            file = at(words, 2);
        }
        for (String word : words.subList(1, words.size())) {
            if (word.matches("-[a-zA-Z]*f") && file.isEmpty()) {
                file = at(words, words.indexOf(word) + 1);
            }
        }
        boolean out = has(words, "-x", "--extract") || letters.contains("x") || words.stream().anyMatch(word -> word.matches("-[a-zA-Z]*x[a-zA-Z]*"));
        boolean in = has(words, "-c", "--create") || letters.contains("c") && !letters.contains("x") && !letters.contains("t");
        if (out && words.stream().noneMatch(word -> word.matches("-?[a-zA-Z]*O[a-zA-Z]*|--to-stdout"))) {
            String where = value(words, "-C", "--directory");
            return did(Sort.FILE, 50, "unpack", file.isEmpty() || file.equals("-") ? where : file);
        }
        return in && !file.isEmpty() && !file.equals("-") && lasting(file) ? did(Sort.FILE, 50, "pack", file) : seen(path(words));
    }

    private static Found found(List<String> words, int deep) {
        String where = at(bare(words, 1), 0);
        if (has(words, "-delete")) {
            return did(Sort.GONE, 58, "delete", where);
        }
        for (String exec : List.of("-exec", "-execdir", "-ok")) {
            int at = words.indexOf(exec);
            if (at > 0 && deep < 3 && at + 1 < words.size()) {
                List<String> inner = new ArrayList<>(words.subList(at + 1, words.size()));
                inner.removeIf(word -> word.equals("+") || word.equals(";") || word.equals("{}"));
                inner.add(where);
                Found found = program(inner, deep + 1);
                if (found != null && found.deed().acts()) {
                    return found;
                }
            }
        }
        return seen(where.startsWith("/") ? where : "folders");
    }

    private static Found fetched(String name, List<String> words) {
        String file = name.equals("curl") ? value(words, "-o", "--output") : value(words, "-O", "--output-document");
        String from = words.stream().skip(1).filter(word -> word.contains("://")).findFirst().orElse("");
        if (name.equals("wget") && file.isEmpty()) {
            // "-qO-" and "-qO file"
            for (int i = 1; i < words.size(); i++) {
                Matcher stuck = STUCK.matcher(words.get(i));
                if (stuck.matches()) {
                    file = stuck.group(1).isEmpty() ? at(words, i + 1) : stuck.group(1);
                }
            }
        }
        if (name.equals("wget") && file.isEmpty() && !from.isEmpty() && !has(words, "--spider")
                || name.equals("curl") && has(words, "-O", "--remote-name") || lasting(file) && !file.equals("-")) {
            return did(Sort.FILE, 45, "download", from.isEmpty() ? file : from);
        }
        String sent = value(words, "-X", "--request").toUpperCase(Locale.ROOT);
        return Set.of("POST", "PUT", "PATCH", "DELETE").contains(sent) ? did(Sort.RUN, 30, "call", from) : seen(from.isEmpty() ? "addresses" : from);
    }

    /** The first file a reading command names. */
    private static String path(List<String> words) {
        for (String word : words.subList(1, words.size())) {
            if (word.startsWith("/") && !word.contains(ShellSteps.UNKNOWN) && !word.startsWith("/dev/null") && word.length() > 1) {
                return word.startsWith("/proc/meminfo") ? "memory" : word.startsWith("/proc/stat") || word.startsWith("/proc/loadavg") ? "processor"
                        : word;
            }
        }
        return "";
    }

    private static String last(List<String> words) {
        List<String> left = bare(words, 1);
        return left.isEmpty() ? "" : left.getLast();
    }

    // The network

    private static Found ufw(List<String> words) {
        List<String> left = bare(words, 1);
        String asked = at(left, 0);
        if (asked.isEmpty() || Set.of("status", "version", "show", "app", "help").contains(asked)) {
            return seen("firewall");
        }
        int from = asked.equals("insert") ? 2 : asked.equals("prepend") || asked.equals("route") ? 1 : 0;
        List<String> its = left.subList(Math.min(left.size(), from + 1), left.size());
        // What it was called when it was made is not what it lets through.
        String rule = String.join(" ", its.contains("comment") ? its.subList(0, its.indexOf("comment")) : its)
                .replaceFirst("^from (\\S+)( to any)?$", "$1");
        return switch (at(left, from)) {
            case "allow", "limit" -> did(Sort.DOOR, 64, "allow", rule);
            case "deny", "reject" -> did(Sort.DOOR, 64, "block", rule);
            case "delete" -> did(Sort.DOOR, 64, "take off the rule", rule);
            case "enable", "reload" -> did(Sort.DOOR, 66, asked.equals("enable") ? "turn on" : "reload", "firewall");
            case "disable", "reset" -> did(Sort.DOOR, 67, asked.equals("reset") ? "empty" : "turn off", "firewall");
            default -> did(Sort.DOOR, 60, "change", "firewall");
        };
    }

    private static final Pattern RICH_PORT = Pattern.compile("\\bport port=\"([^\"]+)\" protocol=\"([^\"]+)\"");
    private static final Pattern RICH_NAME = Pattern.compile("\\bservice name=\"([^\"]+)\"");
    private static final Pattern RICH_FROM = Pattern.compile("\\bsource (?:address|ipset|mac)=\"([^\"]+)\"");

    /** A rule in the words of firewalld: what it is about, from where, and whether it lets it in. */
    private static Found rich(String rule, boolean add) {
        Matcher port = RICH_PORT.matcher(rule);
        Matcher name = RICH_NAME.matcher(rule);
        Matcher from = RICH_FROM.matcher(rule);
        String what = port.find() ? port.group(1) + "/" + port.group(2) : name.find() ? name.group(1) : "";
        String who = from.find() ? from.group(1) : "";
        Found found = did(Sort.DOOR, 64, !add ? "take off the rule" : rule.matches(".*\\baccept\\b.*") ? "allow" : "block",
                !what.isEmpty() ? what : who.isEmpty() ? "firewall" : who);
        return what.isEmpty() ? found : told(found, who);
    }

    private static Found firewalld(List<String> words) {
        for (String word : words) {
            if (word.startsWith("--add-") || word.startsWith("--remove-")) {
                boolean add = word.startsWith("--add-");
                String rule = word.substring(word.indexOf('-', 3) + 1);
                return rule.startsWith("rich-rule=") ? rich(rule, add) : did(Sort.DOOR, 64, add ? "allow" : "take off the rule",
                        rule.replace('=', ' '));
            }
        }
        return has(words, "--reload", "--runtime-to-permanent") ? did(Sort.DOOR, 40, "reload", "firewall")
                : words.stream().anyMatch(word -> word.startsWith("--set-")) ? did(Sort.DOOR, 60, "change", "firewall") : seen("firewall");
    }

    private static Found fail2ban(List<String> words) {
        int set = words.indexOf("set");
        String asked = at(words, set + 2);
        if (set > 0 && asked.equals("banip")) {
            return did(Sort.DOOR, 64, "ban", words.subList(Math.min(words.size(), set + 3), words.size()));
        }
        if (set > 0 && asked.equals("unbanip") || has(words, "unban")) {
            return did(Sort.DOOR, 64, "lift the ban of", last(words));
        }
        return set > 0 ? did(Sort.DOOR, 55, "set", "fail2ban") : has(words, "reload", "restart", "start", "stop", "add") ? did(Sort.DOOR, 60,
                verb(words.stream().filter(word -> Set.of("reload", "restart", "start", "stop").contains(word)).findFirst().orElse("change")),
                "fail2ban")
                : seen("fail2ban");
    }

    // The rest

    private static Found killed(String name, List<String> words) {
        if (has(words, "-0", "-l")) {
            return null;
        }
        List<String> left = bare(words, 1, "-s", "-u", "-U", "-g", "-t", "--signal", "-n").stream().map(one -> one.replaceFirst("^\\[(.)]", "$1"))
                .toList();
        if (left.stream().allMatch(one -> one.equals(ShellSteps.UNKNOWN) || one.startsWith("%") || one.startsWith("-" + ShellSteps.UNKNOWN))) {
            // What it started itself.
            return null;
        }
        String user = value(words, "-u", "-U");
        return did(Sort.POWER, 55, "end", left.isEmpty() ? List.of(user) : left);
    }

    private static Found crontab(List<String> words) {
        if (has(words, "-l")) {
            return seen("crontabs");
        }
        String user = value(words, "-u");
        return has(words, "-r") ? did(Sort.GONE, 60, "delete the crontab of", user) : did(Sort.TASK, 60, "change the crontab of", user);
    }

    private static Found apps(List<String> words, Set<String> looks, String tool) {
        List<String> left = bare(words, 1, "-n", "--name", "-i", "-c", "--lines", "-u", "--hp");
        String asked = at(left, 0);
        String called = value(words, "--name", "-n");
        if (asked.isEmpty() || looks.contains(asked)) {
            return seen("apps");
        }
        List<String> names = left.subList(1, left.size());
        return switch (asked) {
            case "scale" -> told(did(Sort.POWER, 70, "scale", at(names, 0)), at(names, 1));
            case "start" -> did(Sort.POWER, 70, "start", !called.isEmpty() ? List.of(called) : names.isEmpty() ? List.of(tool) : names);
            case "save", "dump" -> did(Sort.SETTING, 20, "keep the list of", tool);
            case "startup" -> did(Sort.POWER, 56, "start with the server", tool);
            case "restart", "reload", "gracefulReload", "stop", "delete", "remove" ->
                    did(asked.equals("delete") ? Sort.GONE : Sort.POWER, 70, verb(asked), names.isEmpty() ? List.of(tool) : names);
            case "unstartup", "resurrect", "update", "reread", "set", "flush", "install" -> did(Sort.SETTING, 40, "change", tool);
            default -> did(Sort.RUN, 30, "run", tool + " " + asked);
        };
    }

    private static Found git(List<String> words) {
        String folder = "";
        int i = 1;
        for (; i < words.size() && words.get(i).startsWith("-"); i++) {
            String word = words.get(i);
            if (word.equals("-c") || word.equals("-C") || word.equals("--git-dir") || word.equals("--work-tree")) {
                i++;
                folder = word.equals("-C") ? at(words, i) : folder;
            }
        }
        String asked = at(words, i);
        List<String> rest = words.subList(Math.min(words.size(), i + 1), words.size());
        List<String> left = bare(rest, 0, "-m", "-b", "-c", "-u", "--depth", "-F");
        boolean lists = left.isEmpty();
        return switch (asked) {
            case "commit" -> told(did(Sort.GIT, 62, "commit in", folder), value(rest, "-m", "--message").lines().findFirst().orElse(""));
            case "push" -> did(Sort.GIT, 64, "push", folder);
            case "pull" -> did(Sort.GIT, 63, "pull", folder);
            case "fetch" -> did(Sort.GIT, 32, "fetch", folder);
            case "clone" -> told(did(Sort.GIT, 65, "clone", at(left, 0)), at(left, 1));
            case "checkout", "switch" -> did(Sort.GIT, 58, has(rest, "--") ? "put back a file of" : "change the branch of", folder);
            case "restore" -> did(Sort.GIT, has(rest, "--staged") && !has(rest, "--worktree") ? 20 : 59, "put back a file of", folder);
            case "merge", "rebase", "cherry-pick", "revert", "am", "apply" -> has(rest, "--check", "--numstat", "--stat") ? seen(folder)
                    : did(Sort.GIT, 61, "merge in", folder);
            case "reset" -> did(Sort.GIT, has(rest, "--hard") ? 60 : 31, "go back in", folder);
            case "stash" -> Set.of("list", "show").contains(at(left, 0)) ? seen(folder) : did(Sort.GIT, 55, "put aside in", folder);
            case "add", "rm", "mv", "update-index" -> did(Sort.GIT, 21, "get ready in", folder);
            case "clean" -> has(rest, "-n", "--dry-run") ? seen(folder) : did(Sort.GONE, 60, "delete what git does not follow in", folder);
            case "init" -> did(Sort.GIT, 50, "start following", folder.isEmpty() ? at(left, 0) : folder);
            case "gc", "prune", "repack" -> did(Sort.GIT, 30, "tidy", folder);
            case "tag", "branch" -> lists && !has(rest, "-d", "-D", "-m", "-M") ? seen(folder)
                    : rest.stream().anyMatch(word -> word.matches("--(list|contains|merged|show-current|points-at|format|sort).*|-l|-a|-r|-v+"))
                    ? seen(folder) : did(Sort.GIT, 50, has(rest, "-d", "-D") ? asked.equals("tag") ? "delete a tag of" : "delete a branch of"
                    : asked.equals("tag") ? "tag" : "create a branch in", folder);
            case "remote" -> Set.of("add", "remove", "rm", "set-url", "rename", "prune").contains(at(left, 0))
                    ? did(Sort.GIT, 50, "change the address of", folder)
                    : seen(folder);
            case "config" -> rest.stream().anyMatch(word -> word.matches("--get.*|--list|-l|--name-only|get|list")) || left.size() < 2
                    && !has(rest, "--unset")
                    ? seen(folder.isEmpty() ? "git" : folder) : did(Sort.GIT, 24, "set git in", folder);
            case "worktree", "submodule", "notes", "lfs" -> lists || Set.of("list", "status", "show").contains(at(left, 0)) ? seen(folder)
                    : did(Sort.GIT, 50, "change", folder);
            default -> seen(folder.isEmpty() ? "git" : folder);
        };
    }

    private static Found github(List<String> words) {
        String asked = at(words, 1) + " " + at(words, 2);
        return switch (asked) {
            case "auth login", "auth refresh" -> has(words, "--help") ? seen("github") : did(Sort.GIT, 62, "sign in to", "github");
            case "auth logout" -> did(Sort.GIT, 62, "sign out of", "github");
            case "auth setup-git" -> did(Sort.GIT, 22, "set git in", "github");
            case "repo clone" -> did(Sort.GIT, 65, "clone", at(words, 3));
            default -> asked.matches("(repo|pr|issue|release|run|workflow|secret|variable|ssh-key|gist|label|cache) "
                    + "(create|delete|edit|close|reopen|merge|rerun|cancel|run|enable|disable|set|remove|add|fork|sync|rename|archive|upload)")
                    || asked.startsWith("api") && value(words, "-X", "--method").matches("POST|PUT|PATCH|DELETE")
                    ? did(Sort.GIT, 60, "change on github", asked.startsWith("api") ? at(words, 2) : asked) : seen("github");
        };
    }

    private static final String CHANGES = "(?is).*\\b(insert|update|delete|drop|create|alter|truncate|grant|revoke|replace|vacuum|optimize|reindex|kill|set global"
            + "|pg_terminate_backend|pg_cancel_backend)\\b.*";

    private static Found sql(String tool, List<String> words) {
        String asked = value(words, "-c", "--command", "-e", "--execute", "--eval");
        if (tool.equals("sqlite3")) {
            asked = String.join(" ", words.subList(1, words.size()));
        }
        if (asked.matches(CHANGES)) {
            String[] verb = asked.strip().split("\\s+");
            return did(Sort.DATA, 56, "write in", verb.length > 2 ? tool + "  " + verb[0].toLowerCase(Locale.ROOT) + " "
                    + verb[1].toLowerCase(Locale.ROOT) : tool);
        }
        return new Found(look("databases"), 6);
    }

    private static final Set<String> REDIS_READS = Set.of("", "PING", "INFO", "GET", "MGET", "SCAN", "HSCAN", "SSCAN", "ZSCAN", "TYPE", "TTL", "PTTL",
            "HGETALL",
            "HGET", "HLEN", "LRANGE", "LLEN", "SMEMBERS", "SCARD", "ZRANGE", "ZCARD", "XRANGE", "XREVRANGE", "XLEN", "XINFO", "EXISTS", "DBSIZE",
            "KEYS", "MEMORY",
            "SLOWLOG", "STRLEN", "OBJECT", "COMMAND", "TIME", "ROLE", "LASTSAVE", "PUBSUB", "LATENCY", "MONITOR", "ECHO", "GETRANGE", "MODULE",
            "RANDOMKEY", "EXPIRETIME",
            "ZREVRANGE", "AUTH", "SELECT", "HELLO", "DUMP", "SUBSCRIBE", "PSUBSCRIBE");

    private static Found redis(List<String> words) {
        List<String> left = bare(words, 1, "-h", "-p", "-a", "-n", "-s", "-u", "--user", "--pass", "-i", "-r", "-t", "--cacert", "--cert", "--key",
                "--pattern",
                "--count", "-x");
        String asked = at(left, 0).toUpperCase(Locale.ROOT);
        String then = at(left, 1).toUpperCase(Locale.ROOT);
        boolean gets = Set.of("CONFIG", "CLIENT", "ACL", "SCRIPT", "FUNCTION", "CLUSTER").contains(asked)
                && Set.of("", "GET", "LIST", "INFO", "ID", "GETNAME", "WHOAMI", "CAT", "NODES", "SLOTS", "EXISTS", "SETNAME").contains(then);
        if (REDIS_READS.contains(asked) && !(asked.equals("SLOWLOG") && then.equals("RESET")) || gets || asked.contains(ShellSteps.UNKNOWN)) {
            return new Found(look("redis"), 6);
        }
        return switch (asked) {
            case "DEL", "UNLINK" -> did(Sort.GONE, 60, "delete the key", at(left, 1));
            case "FLUSHALL", "FLUSHDB" -> did(Sort.GONE, 64, "empty", "redis");
            case "EXPIRE", "PEXPIRE", "EXPIREAT", "PERSIST" -> did(Sort.DATA, 55, "change how long lives", at(left, 1));
            case "CONFIG", "CLIENT", "ACL", "SAVE", "BGSAVE", "BGREWRITEAOF", "SHUTDOWN", "SCRIPT",
                    "SLOWLOG" -> did(Sort.DATA, 55, "change", "redis  "
                    + (asked + " " + then).strip().toLowerCase(Locale.ROOT));
            default -> did(Sort.DATA, 55, "write the key", at(left, 1));
        };
    }

    private static Found machine(String tool, List<String> words) {
        List<String> left = bare(words, 1, "-c", "--connect");
        String asked = at(left, 0);
        return switch (asked) {
            case "start", "stop", "shutdown", "reboot", "reset", "suspend", "resume", "destroy",
                    "managedsave" -> did(Sort.POWER, 70, asked.matches("reboot|reset")
                    ? "restart" : asked.equals("shutdown") ? "turn off" : asked.equals("destroy") && !tool.equals("virsh") ? "delete"
                    : asked.equals("destroy") ? "stop at once" : verb(asked), at(left, 1));
            case "snapshot", "snapshot-create", "snapshot-create-as", "listsnapshot", "snapshot-list" -> asked.contains("list") ? seen("machines")
                    : did(Sort.BOX, 60, "take a snapshot of", at(left, 1));
            case "undefine" -> did(Sort.GONE, 66, "delete", at(left, 1));
            case "create", "set", "delete" -> did(Sort.BOX, 60, asked.equals("create") ? "change" : verb(asked), at(left, 1));
            default -> seen("machines");
        };
    }

    private static Found shell(List<String> words, int deep) {
        for (int i = 1; i < words.size(); i++) {
            if (words.get(i).matches("-[a-z]*c") && i + 1 < words.size() && deep < 4) {
                Deed deed = read(words.get(i + 1), deep + 1);
                return new Found(deed, deed.acts() ? 50 : 3);
            }
        }
        String script = at(bare(words, 1, "-o"), 0);
        return script.isEmpty() || script.equals("-") ? did(Sort.RUN, 6, "run", "a script") : did(Sort.RUN, 20, "run", script);
    }
}
