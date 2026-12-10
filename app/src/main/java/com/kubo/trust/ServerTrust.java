package com.kubo.trust;

import com.kubo.model.users.AuthorizedKey;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What one server said of its keys and doors: the private keys its accounts hold, the lines of their
 * authorized_keys files, how far each of those accounts reaches, and what sshd lets through.
 *
 * @param me       the account the reading ran as
 * @param root     true when it ran as root, so every account was read
 * @param free     true when the reading account itself has sudo without a password
 * @param keygen   false when ssh-keygen is missing, so a key without its .pub file has no fingerprint
 * @param accounts every account that was read, by name
 * @param groups   the groups of each account that holds a key or has a door
 * @param sudo     what sudo lets each account run, as {@code sudo -l} lists it: read as root only
 * @param shut     accounts whose folders this reading could not enter: unknown, never "nothing there"
 * @param closed   files that exist and could not be read: a key, or an authorized_keys file
 * @param complete false when the reading stopped before its end
 */
public record ServerTrust(String me, String hostname, boolean root, Gate gate, boolean free, boolean keygen,
                          List<Held> held, List<Door> doors, Map<String, Account> accounts,
                          Map<String, Set<String>> groups, Map<String, List<String>> sudo, Set<String> shut,
                          List<String> closed, boolean complete) {

    /** An account of the server, as getent printed it. */
    public record Account(String name, int uid, String home, String shell) {
    }

    private static final Pattern ALL = Pattern.compile("^\\(ALL(\\s*:\\s*ALL)?\\)\\s+(NOPASSWD:\\s*)?ALL$");
    private static final Pattern FREE_ALL = Pattern.compile("^\\(ALL(\\s*:\\s*ALL)?\\)\\s+NOPASSWD:\\s*ALL$");
    private static final Set<String> ROOT_GROUPS = Set.of("docker", "lxd");
    private static final Set<String> SUDO_GROUPS = Set.of("sudo", "wheel", "admin");

    public ServerTrust {
        held = List.copyOf(held);
        doors = List.copyOf(doors);
        accounts = Map.copyOf(accounts);
        groups = Map.copyOf(groups);
        sudo = Map.copyOf(sudo);
        shut = Set.copyOf(shut);
        closed = List.copyOf(closed);
    }

    /** How far this account reaches once someone is in it. */
    public Power power(String account) {
        Account known = accounts.get(account);
        if (known != null && known.uid() == 0) {
            return Power.ROOT;
        }
        if (free && account.equals(me)) {
            return Power.SUDO_FREE;
        }
        List<String> rules = sudo.getOrDefault(account, List.of());
        if (rules.stream().anyMatch(rule -> FREE_ALL.matcher(rule.strip()).matches())) {
            return Power.SUDO_FREE;
        }
        Set<String> theirs = groups.getOrDefault(account, Set.of());
        if (theirs.stream().anyMatch(ROOT_GROUPS::contains)) {
            return Power.DOCKER;
        }
        // As root, sudo -l is what counts: a sudo group with no rule, or no sudo at all, gives nothing.
        if (root ? !rules.isEmpty() : theirs.stream().anyMatch(SUDO_GROUPS::contains)) {
            return Power.SUDO;
        }
        return Power.PLAIN;
    }

    /** True when sudo -l gave this account root for everything, password asked or not. */
    public boolean sudoAll(String account) {
        return sudo.getOrDefault(account, List.of()).stream().anyMatch(rule -> ALL.matcher(rule.strip()).matches());
    }

    /** Why sshd keeps this door shut, empty when it lets it through, null when sshd could not be read. */
    public String shutBySshd(Door door) {
        Account known = accounts.get(door.account());
        return gate.shut(door.account(), known != null && known.uid() == 0, groups.get(door.account()), door);
    }

    /** Reads what {@code kubo_trust} printed. Lines it does not know are skipped. */
    public static ServerTrust parse(String output) {
        String me = "";
        String hostname = "";
        boolean root = false;
        boolean sshdRead = false;
        boolean free = false;
        boolean keygen = true;
        boolean complete = false;
        Map<String, List<String>> sshd = new LinkedHashMap<>();
        List<Held> held = new ArrayList<>();
        List<Door> doors = new ArrayList<>();
        Map<String, Account> accounts = new LinkedHashMap<>();
        Map<String, Set<String>> groups = new LinkedHashMap<>();
        Map<String, List<String>> sudo = new LinkedHashMap<>();
        Set<String> shut = new LinkedHashSet<>();
        List<String> closed = new ArrayList<>();
        for (String line : (output == null ? "" : output).split("\n")) {
            String[] parts = line.replace("\r", "").split("\t", -1);
            switch (parts[0]) {
                case "ME" -> {
                    if (parts.length >= 4) {
                        me = parts[1];
                        hostname = parts[2];
                        root = parts[3].strip().equals("0");
                    }
                }
                case "SSHDREAD" -> sshdRead = true;
                case "SSHD" -> {
                    if (parts.length >= 2) {
                        String[] setting = parts[1].strip().split("\\s+", 2);
                        if (setting.length == 2) {
                            sshd.computeIfAbsent(setting[0].toLowerCase(Locale.ROOT), name -> new ArrayList<>())
                                    .add(setting[1]);
                        }
                    }
                }
                case "FREE" -> free = true;
                case "NOKEYGEN" -> keygen = false;
                case "SHUT" -> {
                    if (parts.length >= 2) {
                        shut.add(parts[1]);
                    }
                }
                case "ACCOUNT" -> {
                    if (parts.length >= 5) {
                        accounts.put(parts[1], new Account(parts[1], number(parts[2]), parts[3], parts[4]));
                    }
                }
                case "HELD" -> {
                    if (parts.length >= 7) {
                        Held one = held(parts);
                        if (one != null) {
                            held.add(one);
                        }
                    }
                }
                case "HELDSHUT", "DOORSHUT" -> {
                    if (parts.length >= 3) {
                        closed.add(parts[2]);
                    }
                }
                case "DOOR" -> {
                    if (parts.length >= 5) {
                        String text = String.join(" ", List.of(parts).subList(4, parts.length));
                        AuthorizedKey key = AuthorizedKey.parse(number(parts[3]), text);
                        if (key != null) {
                            doors.add(new Door(parts[1], parts[2], key));
                        }
                    }
                }
                case "GROUPS" -> {
                    if (parts.length >= 3) {
                        Set<String> theirs = new LinkedHashSet<>();
                        for (String group : parts[2].strip().split("\\s+")) {
                            if (!group.isBlank()) {
                                theirs.add(group);
                            }
                        }
                        groups.put(parts[1], theirs);
                    }
                }
                case "SUDO" -> {
                    if (parts.length >= 3) {
                        sudo.computeIfAbsent(parts[1], account -> new ArrayList<>()).add(parts[2].strip());
                    }
                }
                case "END" -> complete = true;
                default -> {
                }
            }
        }
        Gate gate = sshdRead ? Gate.of(sshd) : Gate.UNREAD;
        return new ServerTrust(me, hostname, root, gate, free, keygen, held, doors, accounts, groups, sudo, shut,
                closed, complete);
    }

    /**
     * A key's record: its owner, file, mode, lock, then its .pub line or what ssh-keygen -l printed, one of the two.
     */
    private static Held held(String[] parts) {
        String account = parts[1];
        String file = parts[2];
        String mode = parts[3].strip();
        boolean sealed = parts[4].strip().equals("sealed");
        String pub = parts[5].strip();
        String print = parts[6].strip();
        String fingerprint = "";
        String type = "";
        String comment = "";
        if (!pub.isEmpty()) {
            String[] words = pub.split("\\s+", 3);
            if (words.length >= 2 && AuthorizedKey.TYPES.contains(words[0])) {
                String found = AuthorizedKey.fingerprint(words[1]);
                if (found != null) {
                    fingerprint = found;
                    type = words[0];
                    comment = words.length > 2 ? words[2] : "";
                }
            }
        } else if (!print.isEmpty()) {
            // "256 SHA256:abc… the comment (ED25519)"
            String[] words = print.split("\\s+");
            if (words.length >= 2 && words[1].startsWith("SHA256:")) {
                fingerprint = words[1];
                String last = words[words.length - 1];
                if (last.startsWith("(") && last.endsWith(")")) {
                    type = last.substring(1, last.length() - 1).toLowerCase(Locale.ROOT);
                    comment = String.join(" ", List.of(words).subList(2, words.length - 1));
                } else {
                    comment = String.join(" ", List.of(words).subList(2, words.length));
                }
                if (comment.equals("no comment")) {
                    comment = "";
                }
            }
        }
        return new Held(account, file, mode, sealed, fingerprint, type, comment);
    }

    private static int number(String text) {
        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException unreadable) {
            return -1;
        }
    }
}
