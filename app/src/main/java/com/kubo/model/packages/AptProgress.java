package com.kubo.model.packages;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How far apt is with what it was asked, from the lines it writes for programs and those it writes for people.
 *
 * <p>Nothing is guessed: what it does not say is not known, and its figures are its own.
 */
public final class AptProgress {

    public enum Phase {
        /** Nothing came back yet. */
        ASKING,
        /** Another program holds the packages of the server: apt waits for it to end. */
        WAITING, READING, FETCHING, INSTALLING,
        /** Apt is done: the services that were to start again do. */
        SERVICES,
        /** The whole server starts again. */
        SERVER, DONE, FAILED
    }

    private static final int TAIL = 400;
    /** {@code dlstatus:3:12.5:Retrieving file 3 of 40 (6 MB/s 8s remaining)} */
    private static final Pattern FETCHING = Pattern.compile("^dlstatus:(\\d+):([\\d.]+):(.*)$");
    private static final Pattern PART = Pattern.compile("(\\d+) of (\\d+)");
    /** {@code pmstatus:nginx:35.7:Unpacking nginx (amd64)}: the percentage is that of the whole. */
    private static final Pattern INSTALLING = Pattern.compile("^pmstatus:([^:]+)(?::[a-z0-9-]+)?:([\\d.]+):(.*)$");
    private static final Pattern WRONG = Pattern.compile("^pmerror:([^:]+)(?::[a-z0-9-]+)?:([\\d.]+):(.*)$");
    private static final Pattern STUCK = Pattern.compile("^dpkg: error processing (?:package|archive) (\\S+)");
    private static final Pattern HOLDER = Pattern.compile("held by process (\\d+)(?: \\(([^)]+)\\))?");
    private static final Pattern FETCHED = Pattern.compile("^Fetched ([\\d.,]+ ?[kKMGi]*B) in (.+?) \\(([^)]+)\\)");
    private static final Pattern HIT = Pattern.compile("^(?:Get|Hit|Ign|Err):\\d+ \\S+?://([^/\\s]+)\\S* (\\S+)");

    private Phase phase = Phase.ASKING;
    private double share = -1;
    private String about = "";
    private String holder = "";
    private String speed = "";
    private int file;
    private int files;
    private final Set<String> opened = new LinkedHashSet<>();
    private final Set<String> ready = new LinkedHashSet<>();
    private final Map<String, Boolean> hosts = new LinkedHashMap<>();
    private final Map<String, Boolean> services = new LinkedHashMap<>();
    private String starting = "";
    /** What could not be set up, and what was said of it. */
    private final Map<String, String> stuck = new LinkedHashMap<>();
    private final List<String> problems = new ArrayList<>();
    private final Deque<String> lines = new ArrayDeque<>();

    /** One line, as the server wrote it. */
    public void accept(String line) {
        String text = line == null ? "" : line.strip();
        if (text.isEmpty()) {
            return;
        }
        Matcher fetching = FETCHING.matcher(text);
        Matcher installing = INSTALLING.matcher(text);
        Matcher wrong = WRONG.matcher(text);
        if (fetching.matches()) {
            fetching(Double.parseDouble(fetching.group(2)), fetching.group(3));
        } else if (installing.matches()) {
            installing(installing.group(1), Double.parseDouble(installing.group(2)), installing.group(3));
        } else if (wrong.matches()) {
            stuck.putIfAbsent(wrong.group(1), wrong.group(3).strip());
        } else if (text.startsWith("pmconffile:")) {
            return;
        } else if (text.startsWith("@")) {
            own(text);
        } else {
            said(text);
        }
    }

    private void fetching(double percent, String words) {
        phase = Phase.FETCHING;
        share = percent / 100;
        Matcher part = PART.matcher(words);
        if (part.find()) {
            file = Integer.parseInt(part.group(1));
            files = Integer.parseInt(part.group(2));
        }
        int open = words.indexOf('(');
        speed = open < 0 ? speed : words.substring(open + 1).replaceFirst("\\).*$", "").replaceFirst("(/s) .*$", "$1");
    }

    private void installing(String name, double percent, String words) {
        phase = Phase.INSTALLING;
        share = percent / 100;
        String said = words.strip();
        // "dpkg-exec" and "dpkg-db" are steps of dpkg itself, and not packages.
        if (name.startsWith("dpkg-")) {
            return;
        }
        about = name;
        if (said.startsWith("Unpacking") || said.startsWith("Preparing to configure")) {
            opened.add(name);
        } else if (said.startsWith("Installed") || said.startsWith("Removed") || said.startsWith("Completely removed")) {
            opened.add(name);
            ready.add(name);
        }
    }

    /** What Kubo's own steps say, after apt is done. */
    private void own(String text) {
        String[] words = text.split(" ", 2);
        String unit = words.length < 2 ? "" : words[1];
        switch (words[0]) {
            case "@again" -> {
                phase = Phase.SERVICES;
                starting = unit;
            }
            case "@up", "@down" -> {
                services.put(unit, words[0].equals("@up"));
                starting = "";
            }
            case "@server" -> phase = Phase.SERVER;
            default -> { }
        }
    }

    private void said(String text) {
        Matcher blocked = STUCK.matcher(text);
        if (blocked.find()) {
            blocked(blocked.group(1).replaceFirst(":.*$", ""));
        }
        lines.addLast(text);
        while (lines.size() > TAIL) {
            lines.removeFirst();
        }
        if (text.startsWith("E: ") && !text.startsWith("E: Sub-process ")) {
            problem(text.substring(3));
        }
        Matcher held = HOLDER.matcher(text);
        Matcher hit = HIT.matcher(text);
        Matcher fetched = FETCHED.matcher(text);
        if (text.startsWith("Waiting for cache lock") || text.contains("Could not get lock")) {
            holder = held.find() ? held.group(2) == null ? held.group(1) : held.group(2) : holder;
            phase = Phase.WAITING;
        } else if (hit.find()) {
            phase = Phase.FETCHING;
            hosts.merge(hit.group(1), !text.startsWith("Err:"), Boolean::logicalAnd);
        } else if (fetched.find()) {
            speed = fetched.group(3);
        } else if (text.startsWith("Reading package lists") && phase != Phase.INSTALLING) {
            phase = Phase.READING;
        }
    }

    /** Its own script said why before dpkg gave up on it: these are the words that help. */
    private void blocked(String pack) {
        List<String> own = new ArrayList<>();
        for (Iterator<String> before = lines.descendingIterator(); before.hasNext(); ) {
            String line = before.next();
            if (line.startsWith("Setting up ") || line.startsWith("Preparing to ") || line.startsWith("Unpacking ")
                    || line.startsWith("Removing ") || line.startsWith("dpkg: ") || own.size() == 6) {
                break;
            }
            own.add(0, line);
        }
        if (!own.isEmpty()) {
            stuck.put(pack, String.join("\n", own));
        }
    }

    private void problem(String text) {
        String clean = text.strip();
        if (!clean.isEmpty() && !problems.contains(clean)) {
            problems.add(clean);
        }
    }

    public void finish(boolean worked) {
        phase = worked ? phase == Phase.SERVER ? Phase.SERVER : Phase.DONE : Phase.FAILED;
        starting = "";
    }

    public Phase phase() {
        return phase;
    }

    /** From 0 to 1 within the phase, less than 0 while apt gives no figure. */
    public double share() {
        return phase == Phase.DONE ? 1 : phase == Phase.FETCHING || phase == Phase.INSTALLING ? share : -1;
    }

    /** The package it is about now, empty when it is about none. */
    public String about() {
        return phase == Phase.INSTALLING ? about : "";
    }

    /** What holds the packages of the server while apt waits, empty when it does not. */
    public String holder() {
        return phase == Phase.WAITING ? holder : "";
    }

    public String speed() {
        return phase == Phase.FETCHING ? speed : "";
    }

    public int file() {
        return file;
    }

    public int files() {
        return files;
    }

    /** Its files are on the disk. */
    public boolean opened(String pack) {
        return opened.contains(pack);
    }

    /** It is in place and set up. */
    public boolean ready(String pack) {
        return ready.contains(pack);
    }

    public Set<String> ready() {
        return Set.copyOf(ready);
    }

    /** The places that were asked, and whether each of them answered. */
    public Map<String, Boolean> hosts() {
        return new LinkedHashMap<>(hosts);
    }

    /** The services that were started again, and whether each came back. */
    public Map<String, Boolean> services() {
        return new LinkedHashMap<>(services);
    }

    /** The service that is starting again now, empty when none is. */
    public String starting() {
        return starting;
    }

    /** What could not be set up, and what was said of it. */
    public Map<String, String> stuck() {
        return new LinkedHashMap<>(stuck);
    }

    /** What apt itself found wrong, in its own words. */
    public List<String> problems() {
        return List.copyOf(problems);
    }

    /** What the server wrote for people, the oldest first. */
    public List<String> lines() {
        return List.copyOf(lines);
    }
}
