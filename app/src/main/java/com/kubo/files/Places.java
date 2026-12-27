package com.kubo.files;

import com.kubo.command.Script;
import com.kubo.model.files.Place;
import com.kubo.model.files.Place.Kind;
import com.kubo.model.files.Place.State;
import com.kubo.model.files.PlaceBook;
import com.kubo.model.files.RemoteEntry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads what the folders of a server are for: which site is served from one, which service or program runs in it, which
 * containers use it, which task runs a script of it, which disk is mounted there. Only what the account may read is
 * known: nothing said of a folder does not mean that nothing uses it.
 */
public final class Places {

    static final String COMMAND = Script.of(Places.class, "places.sh");

    /** Programs a person runs by being there, which say nothing of the folder they stand in. */
    private static final Set<String> PEOPLE = Set.of("bash", "sh", "dash", "zsh", "fish", "sshd", "sshd-session",
            "sftp-server", "sudo", "su", "systemd", "(sd-pam)", "tmux", "tmux: server", "screen", "ssh-agent",
            "gpg-agent", "dbus-daemon", "vim", "nano", "less", "top", "htop", "find", "ps", "awk", "docker", "login");
    /** Files of the system every other container is given, which are not for it. */
    private static final Set<String> COMMON = Set.of("/", "/var/run/docker.sock", "/run/docker.sock", "/etc/localtime",
            "/etc/timezone", "/etc/hosts", "/etc/passwd", "/etc/group", "/etc/resolv.conf", "/proc", "/sys", "/dev", "/run",
            "/var/run", "/etc", "/usr", "/var", "/home", "/root", "/tmp");
    private static final Pattern PATH = Pattern.compile("(?<![>\\w./-])/[^\\s;|&\"'<>()$`*?]+");
    private static final Pattern WRITTEN = Pattern.compile(">\\s*/\\S+");

    private static final String HOME = "/home/[^/]+|/root";
    /** Services that only start what others asked for: a program under them is known by its own name. */
    private static final Set<String> HOSTS = Set.of("ssh.service", "sshd.service", "cron.service", "crond.service",
            "atd.service");

    private Places() {
    }

    public static PlaceBook parse(String output) {
        Map<String, List<String>> read = FileFacts.sections(output);
        Map<String, String> ports = new HashMap<>();
        for (String line : read.getOrDefault("ports", List.of())) {
            String[] parts = line.strip().split(" ");
            if (parts.length == 2) {
                ports.putIfAbsent(parts[0], parts[1]);
            }
        }
        Map<String, String> groups = new HashMap<>();
        for (String line : read.getOrDefault("groups", List.of())) {
            int space = line.indexOf(' ');
            if (space > 0) {
                groups.put(line.substring(0, space), line.substring(space + 1).strip());
            }
        }
        Map<String, String> folders = new LinkedHashMap<>();
        for (String line : read.getOrDefault("folders", List.of())) {
            int tab = line.indexOf('\t');
            // A program in a container names a folder of its container.
            if (tab > 0 && line.startsWith("/", tab + 1) && !"!".equals(groups.get(line.substring(0, tab)))) {
                folders.put(line.substring(0, tab), line.substring(tab + 1).replaceAll(" \\(deleted\\)$", ""));
            }
        }
        Map<String, String> programs = new HashMap<>();
        for (String line : read.getOrDefault("programs", List.of())) {
            String[] parts = line.strip().split("\\s+", 2);
            if (parts.length == 2) {
                programs.put(parts[0], parts[1]);
            }
        }

        List<Place> places = new ArrayList<>();
        sites(read.getOrDefault("sites", List.of()), ports, folders, places);
        Map<String, State> units = units(read.getOrDefault("units", List.of()), places);
        for (Map.Entry<String, String> one : folders.entrySet()) {
            String folder = one.getValue();
            String unit = groups.get(one.getKey());
            if (unit != null && !HOSTS.contains(unit)) {
                // Standing in somebody's home says nothing of it.
                if (!folder.matches(HOME)) {
                    add(places, Kind.SERVICE, folder, plain(unit), "", units.getOrDefault(unit, State.RUNNING));
                }
                continue;
            }
            String program = programs.get(one.getKey());
            String port = ports.entrySet().stream().filter(entry -> entry.getValue().equals(one.getKey()))
                    .map(Map.Entry::getKey).findFirst().orElse("");
            if (program != null && !PEOPLE.contains(program) && ours(folder)
                    && (!port.isEmpty() || !folder.matches(HOME))) {
                add(places, Kind.PROGRAM, folder, program, port, State.RUNNING);
            }
        }
        containers(read.getOrDefault("containers", List.of()), places);
        tasks(read.getOrDefault("cron", List.of()), places);
        for (String line : read.getOrDefault("disks", List.of())) {
            String[] parts = line.split("\\|", 4);
            if (parts.length == 4 && !parts[3].startsWith("/boot") && !parts[3].startsWith("/etc/")
                    && !parts[3].startsWith("/snap/")) {
                add(places, Kind.DISK, parts[3], RemoteEntry.folder(parts[2]).name(), parts[0].replace("%", ""),
                        State.UNKNOWN);
            }
        }
        return new PlaceBook(places);
    }

    private static void sites(List<String> lines, Map<String, String> ports, Map<String, String> folders,
                              List<Place> places) {
        for (String line : lines) {
            String[] parts = line.split("\\|", 4);
            if (parts.length < 4) {
                continue;
            }
            String name = parts[0].equals("_") ? "" : parts[0];
            if (parts[1].startsWith("/") && !parts[1].contains("$")) {
                add(places, Kind.SITE, parts[1], name, parts[3], State.UNKNOWN);
            }
            // Handed to a program of this server: the site is what runs in that program's folder.
            String folder = folders.get(ports.getOrDefault(parts[2], ""));
            if (folder != null && ours(folder) && !name.isEmpty()) {
                add(places, Kind.SITE, folder, name, parts[3], State.UNKNOWN);
            }
        }
    }

    private static Map<String, State> units(List<String> lines, List<Place> places) {
        Map<String, State> states = new HashMap<>();
        Map<String, String> unit = new HashMap<>();
        List<String> all = new ArrayList<>(lines);
        all.add("@@@");
        for (String line : all) {
            if (!line.equals("@@@")) {
                int equals = line.indexOf('=');
                if (equals > 0) {
                    unit.putIfAbsent(line.substring(0, equals), line.substring(equals + 1));
                }
                continue;
            }
            String id = unit.getOrDefault("Id", "");
            if (!id.isEmpty()) {
                State state = switch (unit.getOrDefault("ActiveState", "")) {
                    case "active", "reloading", "activating" -> State.RUNNING;
                    case "failed" -> State.FAILED;
                    case "inactive", "deactivating" -> State.STOPPED;
                    default -> State.UNKNOWN;
                };
                states.put(id, state);
                String folder = unit.getOrDefault("WorkingDirectory", "").replaceFirst("^[-!]", "");
                if (folder.startsWith("/") && folder.length() > 1 && !folder.matches(HOME)) {
                    add(places, Kind.SERVICE, folder, plain(id), "", state);
                }
                for (String word : unit.getOrDefault("Exec", "").strip().split("\\s+")) {
                    if (word.startsWith("/") && ours(word)) {
                        add(places, Kind.SERVICE, word, plain(id), "", state);
                    }
                }
            }
            unit.clear();
        }
        return states;
    }

    private static void containers(List<String> lines, List<Place> places) {
        Map<String, int[]> projects = new LinkedHashMap<>();
        for (String line : lines) {
            String[] parts = line.split("\\|", 4);
            if (parts.length < 4 || !parts[1].startsWith("/")) {
                continue;
            }
            boolean running = parts[3].equals("running");
            String name = parts[2].replaceFirst("^/", "");
            if (parts[0].equals("compose")) {
                int[] count = projects.computeIfAbsent(parts[1] + "\n" + name, key -> new int[2]);
                count[0] += running ? 1 : 0;
                count[1]++;
            } else if (!COMMON.contains(parts[1])) {
                String path = parts[1].endsWith("/_data") ? parts[1].substring(0, parts[1].length() - 6) : parts[1];
                add(places, Kind.CONTAINER, path, name, "", running ? State.RUNNING : State.STOPPED);
            }
        }
        projects.forEach((key, count) -> {
            int cut = key.indexOf('\n');
            add(places, Kind.COMPOSE, key.substring(0, cut), key.substring(cut + 1), count[0] + "/" + count[1],
                    count[0] == 0 ? State.STOPPED : State.RUNNING);
        });
    }

    private static void tasks(List<String> lines, List<Place> places) {
        for (String line : lines) {
            String text = line.strip();
            Matcher when = Pattern.compile("^(@\\w+|(\\S+\\s+){4}\\S+)\\s+(.*)$").matcher(text);
            if (!when.matches()) {
                continue;
            }
            Matcher path = PATH.matcher(WRITTEN.matcher(when.group(3)).replaceAll(""));
            while (path.find()) {
                if (ours(path.group())) {
                    add(places, Kind.TASK, path.group(), RemoteEntry.folder(path.group()).name(),
                            when.group(1).replaceAll("\\s+", " "), State.UNKNOWN);
                }
            }
        }
    }

    /** Where people put what is theirs, as opposed to where the packages of the system put their own. */
    static boolean ours(String path) {
        return path.startsWith("/srv/") || path.startsWith("/home/") || path.startsWith("/opt/")
                || path.startsWith("/var/www/") || path.startsWith("/usr/local/") || path.startsWith("/root/")
                || path.startsWith("/data/") || path.startsWith("/mnt/") || path.startsWith("/media/")
                || path.equals("/srv") || path.equals("/root") || path.equals("/var/www");
    }

    private static String plain(String unit) {
        return unit.endsWith(".service") ? unit.substring(0, unit.length() - 8) : unit;
    }

    private static void add(List<Place> places, Kind kind, String path, String name, String detail, State state) {
        if (path.startsWith("/") && path.length() > 1) {
            places.add(new Place(kind, path, name, detail, state));
        }
    }
}
