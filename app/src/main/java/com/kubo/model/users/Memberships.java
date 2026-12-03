package com.kubo.model.users;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Who is in which group, as links between an account and a group, read both ways: the groups of an account, or the
 * accounts of a group.
 *
 * <p>An account's own private group is not a link: it is in it by being itself. Another account put in that group
 * is one, and the only way it would be seen.
 */
public record Memberships(UsersReport report, List<Link> links) {

    /** The order groups are read in: what gives root first, the system's own last. */
    public static final List<Group.Kind> KINDS = List.of(Group.Kind.ROOT, Group.Kind.ACCESS, Group.Kind.PROJECT,
            Group.Kind.PRIVATE, Group.Kind.SYSTEM);

    /** How an account is in a group. */
    public enum State {
        /** Listed in it. */
        MEMBER,
        /** Its primary group: in it without being listed. */
        PRIMARY,
        /** Listed in it, and its open sessions do not hold it yet. */
        WAITS,
        /** Not listed any more, and a running process of it still holds it. */
        LINGERING
    }

    /** One account in one group. */
    public record Link(Account account, Group group, Group.Kind kind, State state) {
    }

    public Memberships {
        links = List.copyOf(links);
    }

    public static Memberships of(UsersReport report) {
        List<Link> links = new ArrayList<>();
        for (Group group : report.groups()) {
            Group.Kind kind = report.kindOf(group);
            for (Account account : report.everyone()) {
                if (kind == Group.Kind.PRIVATE && account.name().equals(group.name())) {
                    continue;
                }
                State state = state(report, account, group);
                if (state != null) {
                    links.add(new Link(account, group, kind, state));
                }
            }
        }
        links.sort(Comparator.comparingInt((Link link) -> KINDS.indexOf(link.kind()))
                .thenComparing(link -> link.group().name()).thenComparingInt(link -> link.account().uid()));
        return new Memberships(report, links);
    }

    private static State state(UsersReport report, Account account, Group group) {
        if (report.primary(account, group)) {
            return State.PRIMARY;
        }
        if (group.members().contains(account.name())) {
            return report.waitsForSignIn(account, group) ? State.WAITS : State.MEMBER;
        }
        return report.keepsAfterLeaving(account, group) ? State.LINGERING : null;
    }

    /** The groups of an account. */
    public List<Link> of(Account account) {
        return links.stream().filter(link -> link.account().name().equals(account.name())).toList();
    }

    /** The accounts of a group. */
    public List<Link> of(Group group) {
        return links.stream().filter(link -> link.group().name().equals(group.name())).toList();
    }

    /**
     * The services whose groups say something: one in a group that gives root or part of the system, in a project,
     * or in another account's group. The others only have the group made with them.
     */
    public List<Account> telling() {
        return report.services().stream().filter(account -> of(account).stream()
                .anyMatch(link -> link.kind() != Group.Kind.SYSTEM)).toList();
    }

    /** The services left out of {@link #telling()}. */
    public List<Account> silent() {
        List<Account> telling = telling();
        return report.services().stream().filter(account -> !telling.contains(account)).toList();
    }

    /** The groups of one kind that have somebody in them. */
    public List<Group> occupied(Group.Kind kind) {
        return sorted(kind).stream().filter(group -> !of(group).isEmpty()).toList();
    }

    /** The groups of one kind with nobody in them; a private group is its account's, never empty. */
    public List<Group> empty(Group.Kind kind) {
        return kind == Group.Kind.PRIVATE ? List.of()
                : sorted(kind).stream().filter(group -> of(group).isEmpty()).toList();
    }

    private List<Group> sorted(Group.Kind kind) {
        return report.groups().stream().filter(group -> report.kindOf(group) == kind)
                .sorted(Comparator.comparing(Group::name)).toList();
    }

    /** The groups an account could be put in: the ones that give something, and the ones people made. */
    public List<Group> openTo(Account account) {
        if (account.root()) {
            return List.of();
        }
        List<Group> open = new ArrayList<>();
        for (Group.Kind kind : List.of(Group.Kind.ROOT, Group.Kind.ACCESS, Group.Kind.PROJECT)) {
            for (Group group : sorted(kind)) {
                if (of(account).stream().noneMatch(link -> link.group().name().equals(group.name())
                        && link.state() != State.LINGERING)) {
                    open.add(group);
                }
            }
        }
        return open;
    }

    /** The accounts that could be put in a group: people, root aside, and the services that run something. */
    public List<Account> openTo(Group group) {
        List<Account> open = new ArrayList<>();
        for (Account account : report.everyone()) {
            boolean offered = report.service(account) ? report.activity(account.name()).running() : !account.root();
            if (offered && of(group).stream().noneMatch(link -> link.account().name().equals(account.name())
                    && link.state() != State.LINGERING)) {
                open.add(account);
            }
        }
        return open;
    }
}
