package com.kubo.model.network;

import static com.kubo.i18n.Words.t;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The firewall standing in front of this server: which tool runs it, whether it is enforcing, and the rules it
 * holds.
 *
 * <p>Linux servers do not agree on a firewall. Ubuntu and Debian usually run UFW, Red Hat and its family run
 * firewalld, and plenty of machines have nothing but raw nftables or iptables. Kubo reads whichever it finds, and
 * where it cannot read one it says so rather than guessing — claiming "nothing is filtered" on a server that is in
 * fact filtered is the one mistake this screen must not make.
 */
public record Firewall(Kind kind, State state, List<FirewallRule> rules, Defaults defaults, List<Zone> zones) {

    /**
     * A zone of firewalld that has somebody in it. Whoever comes is in one only: the one of their address, else the one of
     * the interface they come by.
     *
     * @param links   the interfaces that are in it
     * @param sources the addresses that are, wherever they come by
     * @param outside whether it is the one everybody comes by
     */
    public record Zone(String name, List<String> links, List<String> sources, boolean outside) {

        public Zone {
            links = List.copyOf(links);
            sources = List.copyOf(sources);
        }
    }

    /**
     * What happens to traffic no rule names. Half the answer to "is this port open", and the half the rule list
     * does not show.
     *
     * @param incoming "deny", "reject" or "allow", empty when it was not read
     */
    public record Defaults(String incoming, String outgoing, String routed) {

        public Defaults {
            incoming = incoming == null ? "" : incoming.strip().toLowerCase(Locale.ROOT);
            outgoing = outgoing == null ? "" : outgoing.strip().toLowerCase(Locale.ROOT);
            routed = routed == null ? "" : routed.strip().toLowerCase(Locale.ROOT);
        }

        public static Defaults unknown() {
            return new Defaults("", "", "");
        }

        public boolean known() {
            return !incoming.isEmpty();
        }

        /** True when anything no rule names is let in, which turns every rule list into a list of exceptions. */
        public boolean letsEverythingIn() {
            return incoming.equals("allow");
        }
    }

    /**
     * One rule as a person thinks of it: UFW writes most rules twice, once for IPv4 and once for IPv6, and a list
     * of eleven lines is really six decisions.
     *
     * @param v4 the IPv4 half, or null for a rule that exists for IPv6 only
     * @param v6 the IPv6 half, or null
     */
    public record RuleGroup(FirewallRule v4, FirewallRule v6) {

        /** Whichever half there is, for what both halves share. */
        public FirewallRule rule() {
            return v4 != null ? v4 : v6;
        }

        /** "v4 + v6", "v4 only", "v6 only". */
        public String families() {
            if (v4 != null && v6 != null || rule().place().both()) {
                return "v4 + v6";
            }
            return v4 != null ? t("v4 only") : t("v6 only");
        }

        /** The numbers to delete for this group, highest first: UFW renumbers after each one goes. */
        public List<Integer> numbers() {
            List<Integer> numbers = new java.util.ArrayList<>();
            if (v4 != null) {
                numbers.add(v4.index());
            }
            if (v6 != null) {
                numbers.add(v6.index());
            }
            numbers.sort(java.util.Comparator.reverseOrder());
            return List.copyOf(numbers);
        }

        List<FirewallRule> halves() {
            List<FirewallRule> halves = new java.util.ArrayList<>();
            if (v4 != null) {
                halves.add(v4);
            }
            if (v6 != null) {
                halves.add(v6);
            }
            return halves;
        }
    }

    /**
     * What deleting some rules would do to the SSH port Kubo itself came in on.
     *
     * @param risky  true when, once they are gone, nothing lets that port through any more
     * @param reason what to tell somebody before they do it, empty when there is nothing to say
     */
    public record Lockout(boolean risky, String reason) {
    }

    /** Which tool is in charge of the filtering. */
    public enum Kind {
        UFW("UFW"),
        FIREWALLD("FIREWALLD"),
        NFTABLES("NFTABLES"),
        IPTABLES("IPTABLES"),
        /** The one of Windows, on the computer Kubo runs on: it is asked and told as UFW is. */
        WINDOWS("WINDOWS"),
        /** The one of macOS, which lets programs in and not ports: it can be switched, and has no rule Kubo could write. */
        MAC("MACOS"),
        /** No firewall tool was found at all. */
        NONE("FIREWALL");

        private final String title;

        Kind(String title) {
            this.title = title;
        }

        public String title() {
            return title;
        }
    }

    public enum State {
        /** Running and enforcing rules Kubo could read. */
        ACTIVE,
        /** Installed but switched off, or its default policy accepts everything: nothing is filtered. */
        INACTIVE,
        /** No firewall tool is installed on this server. */
        ABSENT,
        /** A firewall is there but its status could not be read, which usually needs root. */
        UNREADABLE,
        /** A firewall is running with rules Kubo does not know how to read. */
        UNRECOGNISED,
        /**
         * The look for a firewall did not come back.
         *
         * <p>Separate from {@link #ABSENT} on purpose. A command that failed and a command that answered
         * "nothing installed" look the same from here, and reading the first as the second is how a screen
         * ends up telling somebody their server is unprotected when it is not.
         */
        UNCHECKED
    }

    public Firewall {
        kind = kind == null ? Kind.NONE : kind;
        rules = List.copyOf(rules == null ? List.of() : rules);
        defaults = defaults == null ? Defaults.unknown() : defaults;
        zones = List.copyOf(zones == null ? List.of() : zones);
    }

    public Firewall(Kind kind, State state, List<FirewallRule> rules, Defaults defaults) {
        this(kind, state, rules, defaults, List.of());
    }

    public Firewall(Kind kind, State state, List<FirewallRule> rules) {
        this(kind, state, rules, Defaults.unknown());
    }

    /**
     * The rules paired into their IPv4 and IPv6 halves, in the order of the first half of each.
     *
     * <p>Two rules are halves of one when they say the same thing apart from the family: the same destination,
     * the same action, the same source.
     */
    public List<RuleGroup> grouped() {
        java.util.Map<String, FirewallRule[]> byKey = new java.util.LinkedHashMap<>();
        for (FirewallRule rule : rules) {
            String key = bare(rule.to()) + "|" + rule.action() + "|" + bare(rule.from()) + "|" + rule.place().way() + "|" + rule.place().zone();
            FirewallRule[] pair = byKey.computeIfAbsent(key, any -> new FirewallRule[2]);
            if (rule.v6() && pair[1] == null) {
                pair[1] = rule;
            } else if (!rule.v6() && pair[0] == null) {
                pair[0] = rule;
            } else {
                // A second rule identical to one already paired: kept on its own line rather than lost.
                byKey.put(key + "|" + rule.index(), rule.v6() ? new FirewallRule[]{null, rule}
                        : new FirewallRule[]{rule, null});
            }
        }
        List<RuleGroup> groups = new java.util.ArrayList<>();
        for (FirewallRule[] pair : byKey.values()) {
            groups.add(new RuleGroup(pair[0], pair[1]));
        }
        return List.copyOf(groups);
    }

    private static String bare(String text) {
        return text.replace("(v6)", "").strip().replaceAll("\\s+", " ");
    }

    /**
     * Whether deleting these rules would close the port Kubo is connected through.
     *
     * <p>UFW keeps an established connection open when a rule goes, so the session doing the deleting survives.
     * The next one does not: the reconnect after a network blip, tomorrow's login, Kubo's next start. That is
     * how a server ends up reachable only from its provider's console.
     *
     * <p>Safe when the firewall is off, when anything not named is let in anyway, or when another rule still lets
     * the port through for every family being deleted. Two rules for SSH is common: OpenSSH and 22/tcp both. One that
     * lets it in by a single interface keeps nobody else in.
     */
    public Lockout ifDeleted(RuleGroup doomed, int sshPort) {
        List<FirewallRule> going = doomed.halves();
        boolean opensIt = going.stream().anyMatch(rule -> rule.action().letsThrough() && rule.covers(sshPort));
        if (!opensIt || !isEnforcing()) {
            return new Lockout(false, "");
        }
        if (defaults.letsEverythingIn()) {
            return new Lockout(false, t("The default lets everything in: {0} stays open.", sshPort));
        }
        for (FirewallRule half : going) {
            java.util.Optional<FirewallRule> other = rules.stream()
                    .filter(rule -> !going.contains(rule) && (rule.v6() == half.v6() || rule.place().both())
                            && rule.action().letsThrough() && rule.covers(sshPort) && rule.anybody())
                    .findFirst();
            if (other.isEmpty() && !half.v6()) {
                return new Lockout(true, t("Nothing else lets {0} in: the next SSH connection will be refused.", sshPort));
            }
            if (other.isEmpty()) {
                return new Lockout(true, t("Nothing else lets {0} in over IPv6.", sshPort));
            }
        }
        FirewallRule other = rules.stream()
                .filter(rule -> !going.contains(rule) && rule.action().letsThrough() && rule.covers(sshPort) && rule.anybody())
                .findFirst().orElseThrow();
        return new Lockout(false, t("{0} still lets {1} in.", bare(other.to()), sshPort));
    }

    /** The look did not come back. Not the same thing as nothing being there. */
    public static Firewall unchecked() {
        return new Firewall(Kind.NONE, State.UNCHECKED, List.of());
    }

    public static Firewall absent() {
        return new Firewall(Kind.NONE, State.ABSENT, List.of());
    }

    public static Firewall of(Kind kind, State state) {
        return new Firewall(kind, state, List.of());
    }

    public boolean isEnforcing() {
        return state == State.ACTIVE;
    }

    /** True when a firewall may be there but what it lets in could not be read: usually it needs root. */
    public boolean unread() {
        return state == State.UNREADABLE || state == State.UNRECOGNISED || state == State.UNCHECKED;
    }

    /**
     * Whether Kubo can switch this firewall on and off at all.
     *
     * <p>UFW and firewalld have one switch each and Kubo knows where it is. Raw nftables and iptables do not:
     * there is no "off" for them, only a ruleset that may or may not be loaded by something else at boot, and
     * guessing which something is how a server comes back from a reboot with no filtering at all.
     */
    public boolean canBeSwitched() {
        return takesRules() || kind == Kind.MAC;
    }

    /** Whether Kubo can change its rules: the two that keep them by themselves, a number or a zone for each. */
    public boolean takesRules() {
        return kind == Kind.UFW || kind == Kind.FIREWALLD || kind == Kind.WINDOWS;
    }

    /**
     * What switching it off would mean.
     *
     * <p>Always worth a confirmation while it is enforcing. Turning a firewall off does not open one port, it
     * opens every port anything on the machine is listening on, to whoever can come as far as the server, in one
     * command. There is no partial version of this to be careless about.
     *
     * @param behind true when a router is in front of the server, so that whoever is the local network
     */
    public Lockout ifSwitchedOff(boolean behind) {
        if (!isEnforcing()) {
            return new Lockout(false, "");
        }
        // As many as the list shows: the v4 and the v6 half of a rule are one.
        int kept = grouped().size();
        String counted = kept == 0 ? "" : " " + (kept == 1 ? t("1 rule kept.") : t("{0} rules kept.", kept));
        return new Lockout(true, (behind ? t("Every listening port opens to the local network.")
                : t("Every listening port opens to the internet.")) + counted);
    }

    /**
     * What switching it on would mean, which is the more dangerous direction.
     *
     * <p>A firewall that comes up denying incoming traffic, with nothing in it that lets SSH through, refuses
     * the next connection. The session open now survives, because it is already established, so nothing appears
     * to go wrong until the moment somebody needs to get back in.
     *
     * <p>UFW asks about this itself and Kubo passes {@code --force} to get past its prompt, which a
     * non-interactive session cannot answer. That makes asking here not a nicety but the replacement for a
     * question that was being skipped.
     *
     * @param sshPort the port this session came in on
     */
    public Lockout ifSwitchedOn(int sshPort) {
        if (isEnforcing()) {
            return new Lockout(false, "");
        }
        if (rules.isEmpty()) {
            // Switched off, UFW prints no rules, and there is no honest way to promise anything about them.
            return new Lockout(true, t("Rules unreadable while off: port {0} may be refused.", sshPort));
        }
        if (defaults.known() && defaults.letsEverythingIn()) {
            return new Lockout(false, t("The default lets everything in: {0} stays open.", sshPort));
        }
        // An address may be this computer's; an interface is one it did not come by.
        boolean allowed = rules.stream().anyMatch(rule -> rule.action().letsThrough() && rule.covers(sshPort)
                && (rule.anybody() || !rule.anySource()));
        if (allowed) {
            return new Lockout(false, "");
        }
        return new Lockout(true, t("Nothing lets port {0} in: the next SSH connection will be refused.", sshPort));
    }

    /**
     * True when Kubo can actually answer the question "is this port filtered?". When it cannot — the status needed
     * root, or the rules are in a form it does not read — every answer below is a guess, and the screen says so
     * instead of showing one.
     */
    public boolean isKnown() {
        return state == State.ACTIVE || state == State.INACTIVE || state == State.ABSENT;
    }

    /** The tool's name, for anything shown to the user. */
    public String title() {
        return kind.title();
    }

    /**
     * The rules that let this port in for some only, by their address or by where they come: what makes a port trusted
     * rather than open. Each once, v4 and v6 of the same rule counted as one.
     */
    public java.util.List<FirewallRule> trusted(int port) {
        if (!isEnforcing()) {
            return java.util.List.of();
        }
        java.util.List<FirewallRule> found = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (FirewallRule rule : rules) {
            if (rule.trusts(port) && seen.add(rule.whom())) {
                found.add(rule);
            }
        }
        return found;
    }

    /** The rules Kubo opened for a time whose time is up, by their numbers. */
    public java.util.List<FirewallRule> expired(java.time.Instant now) {
        return rules.stream().filter(rule -> rule.expiresAt() != null && !rule.expiresAt().isAfter(now)).toList();
    }

    /**
     * The rule that decides this port's fate for whoever comes, if any: the first one about it that is about everybody.
     * One for an address or for an interface says nothing of the others.
     */
    public Optional<FirewallRule> ruleFor(int port) {
        return rules.stream().filter(rule -> rule.anybody() && rule.covers(port)).findFirst();
    }

    /**
     * True when the firewall certainly stops the internet reaching this port. A firewall that is off or absent stops
     * nothing; one Kubo could not read is not counted as protection either, but {@link #isKnown()} says which of
     * those two it is so the screen can word it honestly.
     */
    public boolean blocks(int port) {
        if (!isEnforcing()) {
            return false;
        }
        // With the firewall enforcing and no rule naming the port, the default incoming policy decides. It is
        // deny on every install Kubo has seen, and read when it can be; a server set to let everything in is not
        // blocking anything its rules do not name.
        return ruleFor(port).map(rule -> !rule.action().letsThrough()).orElse(!defaults.letsEverythingIn());
    }

    /**
     * How the state reads in one word, for a readout.
     */
    public String shortState() {
        return switch (state) {
            case ACTIVE -> "ON";
            case INACTIVE -> "OFF";
            case ABSENT -> "NONE";
            case UNREADABLE, UNRECOGNISED, UNCHECKED -> "?";
        };
    }

    /**
     * Why the firewall cannot be counted on, worded for the user, or empty when it can.
     */
    public String problem() {
        return switch (state) {
            case ACTIVE -> "";
            case INACTIVE -> t("{0} is off.", title());
            case ABSENT -> t("No firewall.");
            case UNREADABLE -> t("{0}: rules need ROOT.", title());
            case UNRECOGNISED -> kind == Kind.MAC ? t("{0}: on, it lets programs in and not ports", title()) : t("{0}: rules unreadable, try ROOT.", title());
            case UNCHECKED -> t("Firewall not checked.");
        };
    }
}
