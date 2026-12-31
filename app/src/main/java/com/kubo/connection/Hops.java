package com.kubo.connection;

import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.ssh.SshTarget;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * The servers a connection goes through, the nearest first, as {@code ssh -J a,b} names them: each by its address, by the name it is saved
 * under or by the one ~/.ssh/config gives it, and each signed in to the way it is when it is opened by itself.
 */
public final class Hops {

    /** As many as anybody has a use for: a list longer than that goes round in circles. */
    static final int MOST = 8;
    /** What stands for an identity in an access that belongs to no saved server. */
    static final String CONFIG = "config:";

    private Hops() {
    }

    /**
     * One server in between.
     *
     * @param title what to call it
     * @param by    what signs in to it, or null when it is the same thing as for the server at the end
     * @param saved true when that is how it is saved
     */
    public record Between(SshTarget target, String title, SavedSession by, boolean saved) {

        /** The same one, signed in to by something else. */
        public Between with(SavedSession other) {
            return new Between(target, title, other, false);
        }

        public Reach.Asks asks() {
            return by == null ? Reach.Asks.NOTHING : Reach.asks(by);
        }
    }

    /**
     * The servers a text names, and before them those the first of them is itself reached through.
     *
     * @param said   "a", "user@a:2222,b", or empty to go straight
     * @param user   who signs in where the text does not say it
     * @param saved  the saved servers, the last used first
     * @param config the hosts of ~/.ssh/config
     * @throws IllegalArgumentException when one of them cannot be read
     */
    public static List<Between> read(String said, String user, List<SavedSession> saved, List<SshConfig.Host> config) {
        List<Between> all = new ArrayList<>();
        String rest = said.strip();
        boolean named = true;
        while (!rest.isEmpty() && all.size() < MOST) {
            List<Between> some = new ArrayList<>();
            String before = "";
            for (String word : rest.split(",", -1)) {
                Found found = find(word.strip(), user, saved, config);
                if (some.isEmpty()) {
                    before = found.jump();
                }
                some.add(found.between());
            }
            if (!named && some.stream().anyMatch(one -> all.stream().anyMatch(other -> same(one.target(), other.target())))) {
                // Each through the other: only what was asked for is kept.
                break;
            }
            all.addAll(0, some);
            rest = before;
            named = false;
        }
        return all.size() > MOST ? all.subList(all.size() - MOST, all.size()) : List.copyOf(all);
    }

    /** As they are kept with the server at the end: their addresses, which stay true when a name changes. */
    public static String text(List<SshTarget> hops) {
        return hops.stream().map(Hops::address).collect(Collectors.joining(","));
    }

    /** The addresses of a text that is kept, those that can be read. */
    public static List<SshTarget> targets(String kept, String user) {
        List<SshTarget> all = new ArrayList<>();
        for (String word : kept.split(",")) {
            try {
                if (!word.isBlank()) {
                    all.add(SshTarget.parse(word.contains("@") ? word.strip() : user + "@" + word.strip()));
                }
            } catch (IllegalArgumentException unreadable) {
                // Written by hand: the others still say something.
            }
        }
        return all;
    }

    /** user@host, and the port when it is not the usual one. */
    public static String address(SshTarget one) {
        String all = one.toString();
        return one.port() == SshTarget.DEFAULT_PORT ? all.substring(0, all.lastIndexOf(':')) : all;
    }

    private static boolean same(SshTarget one, SshTarget other) {
        return one.host().equalsIgnoreCase(other.host()) && one.port() == other.port();
    }

    /** @param jump what the one that was found is itself reached through */
    private record Found(Between between, String jump) {
    }

    private static Found find(String word, String user, List<SavedSession> saved, List<SshConfig.Host> config) {
        if (word.isEmpty()) {
            throw new IllegalArgumentException("A server is missing");
        }
        if (word.indexOf('@') < 0) {
            for (SavedSession one : saved) {
                if (one.title().equalsIgnoreCase(word)) {
                    return of(one);
                }
            }
            for (SshConfig.Host one : config) {
                if (one.alias().toLowerCase(Locale.ROOT).equals(word.toLowerCase(Locale.ROOT))) {
                    return known(one.target(), saved, config);
                }
            }
        }
        SshTarget its = SshTarget.parse(word.indexOf('@') < 0 ? user + "@" + word : word);
        if (word.indexOf('@') < 0) {
            for (SavedSession one : saved) {
                if (same(one.target(), its)) {
                    return of(one);
                }
            }
        }
        for (SshConfig.Host one : config) {
            if (one.alias().equalsIgnoreCase(its.host())) {
                its = new SshTarget(its.username(), one.hostName(), its.port() == SshTarget.DEFAULT_PORT ? one.port() : its.port());
                break;
            }
        }
        return known(its, saved, config);
    }

    private static Found known(SshTarget target, List<SavedSession> saved, List<SshConfig.Host> config) {
        for (SavedSession one : saved) {
            if (one.username().equals(target.username()) && same(one.target(), target)) {
                return of(one);
            }
        }
        for (SshConfig.Host one : config) {
            if (one.user().equals(target.username()) && same(one.target(), target)) {
                return new Found(new Between(target, one.alias(), access(one), false), one.jump());
            }
        }
        return new Found(new Between(target, target.host(), null, false), "");
    }

    private static Found of(SavedSession one) {
        return new Found(new Between(one.target(), one.title(), one, true), one.jump());
    }

    /** Whether it is the very key that signs in to the server at the end: its passphrase is typed once. */
    public static boolean shares(SavedSession by, Auth own, String key) {
        try {
            return by != null && by.auth() == Auth.KEY && own == Auth.KEY && Path.of(by.keyFile()).normalize().equals(Path.of(key).normalize());
        } catch (InvalidPathException broken) {
            return false;
        }
    }

    /** What the file says signs in there, or null when it says nothing of it. */
    private static SavedSession access(SshConfig.Host host) {
        String agent = host.byAgent();
        return host.opensWithFile() ? access(host.target(), Auth.KEY, host.identityFile()) : agent != null ? access(host.target(), Auth.AGENT, agent)
                : null;
    }

    /** What signs in to a server that is not saved. @param key as a session keeps it, or empty for a password */
    public static SavedSession access(SshTarget target, Auth auth, String key) {
        return new SavedSession(CONFIG + target, target.username(), target.host(), target.port(), auth, key, "", 0);
    }
}
