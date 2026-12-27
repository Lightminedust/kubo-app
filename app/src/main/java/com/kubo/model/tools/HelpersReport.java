package com.kubo.model.tools;

import com.kubo.model.packages.DebVersion;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Which programs a server has among those Kubo works with, and what was found on it that one it has not would open.
 *
 * @param here    those that are there
 * @param system  what the server calls itself
 * @param lists   when what can be installed was last asked for, in seconds since 1970; 0 when it is not known
 * @param free    what is left where programs go, in bytes; -1 when it is not known
 * @param compose the package that brings compose here, empty when none is offered
 * @param reasons why some of the others would be of use here, the most pressing first
 */
public record HelpersReport(Map<Helper, Here> here, PackageManager manager, String system, long lists, long free, String compose,
                            List<Reason> reasons) {

    /** @param version empty when it came with no package; @param from its package, empty then too */
    public record Here(String path, String from, String version) {
    }

    /** What was found on the server. */
    public enum Found {
        /** Ports anybody can reach, and nothing that keeps anybody out. */
        OPEN,
        /** Passwords that were refused in a day. */
        GUESSES,
        /** Disks nobody ever asked how they are. */
        DISKS,
        /** Docker without compose. */
        ALONE,
        /** Files that describe containers. */
        CONTAINERS,
        CLONES,
        /** Clones that come from github. */
        GITHUB,
        NODE,
        PYTHON,
        ARCHIVES,
        /** Files that are databases. */
        BASES,
        /** What fail2ban keeps of the bans. */
        BANS,
        SCRIPTS
    }

    /** @param where the first of them, empty when it says nothing more */
    public record Reason(Helper helper, Found found, int many, String where) {
    }

    public HelpersReport {
        here = Map.copyOf(here);
        reasons = List.copyOf(reasons);
    }

    public boolean has(Helper helper) {
        return here.containsKey(helper);
    }

    public Optional<Reason> reason(Helper helper) {
        return reasons.stream().filter(reason -> reason.helper() == helper).findFirst();
    }

    /** The package that brings it here, empty when there is none. */
    public String packageFor(Helper helper) {
        return helper == Helper.COMPOSE && manager == PackageManager.APT ? compose : helper.packageFor(manager);
    }

    /** It is missing and could be installed. */
    public boolean offered(Helper helper) {
        return !has(helper) && !packageFor(helper).isEmpty();
    }

    /** What the server answered to {@code look.sh}. */
    public static HelpersReport read(String output) {
        Map<Helper, String> paths = new EnumMap<>(Helper.class);
        Map<String, String[]> owners = new java.util.HashMap<>();
        PackageManager manager = PackageManager.NONE;
        String system = "";
        String compose = "";
        long lists = 0;
        long free = -1;
        List<Reason> reasons = new ArrayList<>();
        for (String line : output.lines().toList()) {
            String[] words = line.split("\t", -1);
            if (words.length < 2) {
                continue;
            }
            switch (words[0]) {
                case "here" -> Helper.called(words[1]).ifPresent(helper -> paths.put(helper, words.length > 2 ? words[2] : ""));
                case "from" -> owners.putIfAbsent(words[1], words);
                case "manager" -> manager = manager.known() ? manager : PackageManager.of(words[1]);
                case "system" -> system = words[1];
                case "compose" -> compose = words[1].matches("docker-compose(-v2|-plugin)?") ? words[1] : "";
                case "lists" -> lists = number(words[1], 0);
                case "free" -> free = number(words[1], -1);
                case "found" -> found(words).ifPresent(reasons::add);
                default -> { }
            }
        }
        Map<Helper, Here> here = new EnumMap<>(Helper.class);
        paths.forEach((helper, path) -> {
            String[] owner = owners.get(path);
            here.put(helper, new Here(path, owner == null || owner.length < 4 ? "" : owner[2],
                    owner == null || owner.length < 4 ? "" : DebVersion.upstream(owner[3])));
        });
        reasons.removeIf(reason -> here.containsKey(reason.helper()));
        reasons.sort(Comparator.comparing(Reason::found));
        // One that has two reasons is said once, with the first of them.
        java.util.Set<Helper> said = java.util.EnumSet.noneOf(Helper.class);
        reasons.removeIf(reason -> !said.add(reason.helper()));
        return new HelpersReport(here, manager, system, lists, free, compose, reasons);
    }

    private static long number(String words, long otherwise) {
        try {
            return Long.parseLong(words.strip());
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    private static Optional<Reason> found(String[] words) {
        int many = words.length < 3 ? 0 : (int) number(words[2], 0);
        if (many <= 0) {
            return Optional.empty();
        }
        String where = words.length < 4 ? "" : words[3];
        return switch (words[1]) {
            case "open" -> reason(Helper.UFW, Found.OPEN, many, where);
            case "guesses" -> reason(Helper.FAIL2BAN, Found.GUESSES, many, where);
            case "disks" -> reason(Helper.SMART, Found.DISKS, many, where);
            case "alone" -> reason(Helper.COMPOSE, Found.ALONE, many, where);
            case "containers" -> reason(Helper.DOCKER, Found.CONTAINERS, many, where);
            case "clones" -> reason(Helper.GIT, Found.CLONES, many, where);
            case "github" -> reason(Helper.GH, Found.GITHUB, many, where);
            case "node" -> reason(Helper.NODE, Found.NODE, many, where);
            case "python" -> reason(Helper.PIP, Found.PYTHON, many, where);
            case "zip" -> reason(Helper.UNZIP, Found.ARCHIVES, many, where);
            case "xz" -> reason(Helper.XZ, Found.ARCHIVES, many, where);
            case "zst" -> reason(Helper.ZSTD, Found.ARCHIVES, many, where);
            case "bz2" -> reason(Helper.BZIP2, Found.ARCHIVES, many, where);
            case "bases" -> reason(Helper.SQLITE, Found.BASES, many, where);
            case "bans" -> reason(Helper.SQLITE, Found.BANS, many, where);
            case "scripts" -> reason(Helper.SHELLCHECK, Found.SCRIPTS, many, where);
            default -> Optional.empty();
        };
    }

    private static Optional<Reason> reason(Helper helper, Found found, int many, String where) {
        return Optional.of(new Reason(helper, found, many, where));
    }
}
