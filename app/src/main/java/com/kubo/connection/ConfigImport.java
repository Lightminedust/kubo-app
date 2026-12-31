package com.kubo.connection;

import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.ssh.SshTarget;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What the servers of an ssh config file become once they are saved here: which are new, which are there already and what the file says
 * differently of those, and through which ones each is reached.
 */
public final class ConfigImport {

    /** What an import does with one server. */
    public enum State {
        /** Not saved yet. */
        NEW,
        /** Imported under this name before, and the file now gives it another address. */
        MOVED,
        /** Saved with this address, under another name or behind other servers than the file says. */
        OTHERWISE,
        /** Saved as the file has it. */
        THERE,
        /** A place for code: no session is opened there. */
        CODE,
        /** Reached by a command that Kubo does not run. */
        COMMAND
    }

    /**
     * One server of the file.
     *
     * @param also  its other names in the file
     * @param named false for one the file only goes through, with no Host of its own
     * @param was   how it is saved now, or null
     * @param under the place in the list of the one it is reached from, or -1 when this computer reaches it itself
     */
    public record Line(SshConfig.Host host, List<String> also, boolean named, State state, SavedSession was, int under) {

        public boolean can() {
            return state == State.NEW || state == State.MOVED || state == State.OTHERWISE;
        }

        /** Whether it is taken unless somebody says no: nothing that is saved changes its name without being asked. */
        public boolean first() {
            return state == State.NEW || state == State.MOVED;
        }

        /** True when the file does not say what signs in there. */
        public boolean open() {
            return host.identityFile().isEmpty() && host.byAgent() == null;
        }
    }

    /** What signs in to the servers whose file names nothing. @param key as a session keeps it, or empty for a password */
    public record Opener(Auth auth, String key) {
    }

    private final List<Line> lines;

    private ConfigImport(List<Line> lines) {
        this.lines = List.copyOf(lines);
    }

    public List<Line> lines() {
        return lines;
    }

    public static ConfigImport of(SshConfig.Reading reading, List<SavedSession> saved) {
        List<SshConfig.Server> servers = new ArrayList<>(SshConfig.servers(reading.hosts()));
        int named = servers.size();
        // Those the file goes through without a Host of their own: each keeps the key its line gave it.
        for (SshConfig.Server server : List.copyOf(servers)) {
            List<SshTarget> hops = hops(server.host());
            for (int i = 0; i < hops.size(); i++) {
                SshTarget hop = hops.get(i);
                if (servers.stream().noneMatch(one -> same(one.host().target(), hop))) {
                    servers.add(new SshConfig.Server(new SshConfig.Host("", hop.host(), hop.username(), hop.port(),
                            i == hops.size() - 1 ? server.host().jumpKey() : "", Hops.text(hops.subList(0, i)), "", false, "", ""), List.of()));
                }
            }
        }
        List<Line> lines = new ArrayList<>();
        for (int i = 0; i < servers.size(); i++) {
            SshConfig.Host host = servers.get(i).host();
            List<SshTarget> hops = hops(host);
            int under = -1;
            for (int at = 0; at < servers.size() && !hops.isEmpty(); at++) {
                if (at != i && same(servers.get(at).host().target(), hops.get(hops.size() - 1))) {
                    under = at;
                }
            }
            SavedSession was = was(host, saved);
            lines.add(new Line(host, servers.get(i).also(), i < named, state(host, was), was, under));
        }
        return new ConfigImport(lines);
    }

    private static List<SshTarget> hops(SshConfig.Host host) {
        return Hops.targets(host.jump(), host.user());
    }

    private static boolean same(SshTarget one, SshTarget other) {
        return one.username().equals(other.username()) && one.host().equalsIgnoreCase(other.host()) && one.port() == other.port();
    }

    private static SavedSession was(SshConfig.Host host, List<SavedSession> saved) {
        SavedSession there = null;
        for (SavedSession one : saved) {
            if (same(one.target(), host.target()) && (there == null || one.alias().equals(host.alias()))) {
                there = one;
            }
        }
        // Its name is what tells that a server moved, and only when the file gave that name.
        return there != null || host.alias().isEmpty() ? there
                : saved.stream().filter(one -> one.alias().equals(host.alias())).findFirst().orElse(null);
    }

    private static State state(SshConfig.Host host, SavedSession was) {
        if (host.forge()) {
            return State.CODE;
        }
        if (!host.note().isEmpty()) {
            return State.COMMAND;
        }
        if (was == null) {
            return State.NEW;
        }
        if (!same(was.target(), host.target())) {
            return State.MOVED;
        }
        return host.alias().isEmpty() || was.title().equals(host.alias()) && Hops.text(was.hops()).equals(Hops.text(hops(host))) ? State.THERE
                : State.OTHERWISE;
    }

    /** Those that are taken with this one: itself, and the servers it goes through that are not saved. */
    public Set<Integer> with(int line) {
        Set<Integer> all = new LinkedHashSet<>();
        for (int at = line; at >= 0 && all.add(at); at = lines.get(at).under()) {
            // Up to the one this computer reaches itself.
        }
        all.removeIf(one -> one != line && !lines.get(one).first());
        return all;
    }

    /** Those that are left with this one: itself, and what is reached through it. */
    public Set<Integer> without(int line) {
        Set<Integer> all = new LinkedHashSet<>(Set.of(line));
        if (lines.get(line).state() != State.NEW) {
            return all;
        }
        for (boolean more = true; more; ) {
            more = false;
            for (int i = 0; i < lines.size(); i++) {
                if (all.contains(lines.get(i).under())) {
                    more |= all.add(i);
                }
            }
        }
        return all;
    }

    /** The servers to save: these lines, in the order of the file. @param opener what signs in where the file does not say it */
    public List<SavedSession> sessions(Collection<Integer> taken, Opener opener) {
        List<SavedSession> all = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            if (!taken.contains(i) || !line.can()) {
                continue;
            }
            SshConfig.Host host = line.host();
            String jump = Hops.text(hops(host));
            if (line.was() != null) {
                all.add(line.was().moved(host.target(), jump, host.alias()));
                continue;
            }
            // A key that is not there is kept as it is named: the map says so, and it can be shown where it is.
            String agent = host.opensWithFile() ? null : host.byAgent();
            Auth auth = agent != null ? Auth.AGENT : !host.identityFile().isEmpty() ? Auth.KEY : opener.auth();
            String key = agent != null ? agent : !host.identityFile().isEmpty() ? host.identityFile() : opener.key();
            all.add(new SavedSession(UUID.randomUUID().toString(), host.user(), host.hostName(), host.port(), auth, key, "", 0, jump, "", "",
                    host.alias()));
        }
        return all;
    }
}
