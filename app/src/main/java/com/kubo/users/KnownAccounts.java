package com.kubo.users;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.model.users.Account;
import com.kubo.model.users.AccountChange;
import com.kubo.model.users.AccountChange.Kind;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Group;
import com.kubo.model.users.Standing;
import com.kubo.model.users.UsersReport;
import com.kubo.vault.DeviceSeal;
import com.kubo.vault.LocalSeal;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * How the accounts of each server were when somebody last said that all was as it should be, kept on this computer. A key,
 * an account or a right that came since without Kubo is told until somebody says it is theirs: who breaks into a server
 * leaves a door behind, and nothing on the server itself can be trusted to tell.
 *
 * <p>What a reading could not see is not compared: it is kept as it was, and noted the first time it is seen.
 */
public final class KnownAccounts {

    /**
     * One account. What was not read is null.
     *
     * @param day  the one its password was last changed, since 1970
     * @param keys what each key is held to and called, by its fingerprint
     * @param sudo how sudo treats it, and {@code commands} what it runs for it without a password
     */
    public record Known(int uid, boolean shell, String password, Long day, Map<String, String> keys, List<String> groups, String sudo,
                        List<String> commands) {
    }

    /** @param at when it was last said to be as it should be, in milliseconds */
    public record Kept(long at, Map<String, Known> accounts) {
    }

    public record Document(Map<String, Kept> servers) {
    }

    /** What came since, and since when. */
    public record News(Instant since, List<AccountChange> changes) {

        public static final News NONE = new News(null, List.of());
    }

    private static final int MOST = 200;
    /** Between the options of a key and its name, which holds none. */
    private static final String THEN = "\t";
    private static final Object LOCK = new Object();
    private final Path file;
    private final LocalSeal seal;
    private final ObjectMapper mapper = new ObjectMapper();

    public KnownAccounts(Path file, LocalSeal seal) {
        this.file = file;
        this.seal = seal;
    }

    public static KnownAccounts standard() {
        return new KnownAccounts(LocalSeal.HOME.resolve("accounts.json"), DeviceSeal.standard());
    }

    /**
     * What is not as it was. The first reading of a server is what the next ones are compared with.
     *
     * @param ours what was changed from here since the last reading, which is no news
     */
    public News compare(String server, UsersReport report, Predicate<AccountChange> ours) throws IOException {
        if (report.accounts().isEmpty()) {
            return News.NONE;
        }
        synchronized (LOCK) {
            Map<String, Kept> all = read();
            Kept kept = all.get(server);
            Map<String, Known> now = state(report);
            if (kept == null) {
                write(all, server, new Kept(report.now().toEpochMilli(), now));
                return News.NONE;
            }
            Map<String, Known> before = new TreeMap<>(kept.accounts());
            List<AccountChange> news = new ArrayList<>();
            for (AccountChange change : changes(before, now, report)) {
                if (ours.test(change)) {
                    settle(before, now, change);
                } else {
                    news.add(change);
                }
            }
            fill(before, now, report);
            if (!before.equals(kept.accounts())) {
                write(all, server, new Kept(kept.at(), before));
            }
            return new News(Instant.ofEpochMilli(kept.at()), List.copyOf(news));
        }
    }

    /** All is as it should be: what comes next is compared with this. */
    public void accept(String server, UsersReport report) throws IOException {
        synchronized (LOCK) {
            Map<String, Kept> all = read();
            Kept kept = all.get(server);
            Map<String, Known> now = state(report);
            // What this reading could not see is still as it was known.
            Map<String, Known> next = new TreeMap<>();
            now.forEach((name, one) -> next.put(name, kept == null || !kept.accounts().containsKey(name) ? one
                    : seen(kept.accounts().get(name), one)));
            write(all, server, new Kept(report.now().toEpochMilli(), next));
        }
    }

    // What there is to compare

    private static Map<String, Known> state(UsersReport report) {
        Map<String, Known> all = new TreeMap<>();
        for (Account account : report.everyone()) {
            Map<String, String> keys = null;
            if (account.keysReadable()) {
                keys = new TreeMap<>();
                for (AuthorizedKey key : account.keys()) {
                    keys.put(key.fingerprint(), key.options() + THEN + key.label());
                }
            }
            Standing standing = report.standing(account.name());
            boolean told = standing.sudo() != Standing.Sudo.UNKNOWN;
            LocalDate day = report.comings().passwordDays().get(account.name());
            List<String> groups = report.groups().stream().filter(group -> group.members().contains(account.name())
                    && report.kindOf(group) != Group.Kind.PRIVATE).map(Group::name).sorted().toList();
            all.put(account.name(), new Known(account.uid(), account.canSignIn(), account.password() == Account.Password.UNKNOWN ? null
                    : account.password().name(), day == null ? null : day.toEpochDay(), keys, groups, !told ? null
                    : standing.sudo().name() + (standing.asksAll() ? "+" : ""), told ? standing.freeCommands().stream().sorted().toList()
                    : null));
        }
        return all;
    }

    /** Takes from a reading what it could see, and the rest from what was known. */
    private static Known seen(Known before, Known now) {
        return new Known(now.uid(), now.shell(), first(now.password(), before.password()), now.day() == null ? before.day() : now.day(),
                first(now.keys(), before.keys()), now.groups(), first(now.sudo(), before.sudo()), first(now.commands(),
                before.commands()));
    }

    private static <T> T first(T one, T other) {
        return one != null ? one : other;
    }

    /** Notes what is seen for the first time, and the programs of the system that nobody can sign in as. */
    private static void fill(Map<String, Known> before, Map<String, Known> now, UsersReport report) {
        now.forEach((name, one) -> {
            Known known = before.get(name);
            if (known == null) {
                if (quiet(name, one, report)) {
                    before.put(name, one);
                }
                return;
            }
            before.put(name, new Known(known.uid(), known.shell(), first(known.password(), one.password()), first(known.day(),
                    one.day()), first(known.keys(), one.keys()), known.groups(), first(known.sudo(), one.sudo()),
                    first(known.commands(), one.commands())));
        });
        before.keySet().removeIf(name -> !now.containsKey(name) && !before.get(name).shell()
                && (before.get(name).keys() == null || before.get(name).keys().isEmpty()));
    }

    /** One that a package brought for itself: nothing gets in as it. */
    private static boolean quiet(String name, Known one, UsersReport report) {
        Account account = report.account(name);
        return account != null && report.service(account) && !one.shell() && (one.keys() == null || one.keys().isEmpty())
                && one.uid() != 0;
    }

    private static List<AccountChange> changes(Map<String, Known> before, Map<String, Known> now, UsersReport report) {
        List<AccountChange> all = new ArrayList<>();
        now.forEach((name, one) -> {
            Known known = before.get(name);
            if (known == null) {
                if (!quiet(name, one, report)) {
                    all.add(new AccountChange(Kind.ACCOUNT, name, String.valueOf(one.uid()), "", true));
                }
                return;
            }
            changes(all, name, known, one, report);
        });
        before.forEach((name, known) -> {
            if (!now.containsKey(name) && known.shell()) {
                all.add(new AccountChange(Kind.ACCOUNT_GONE, name, String.valueOf(known.uid()), "", false));
            }
        });
        all.sort(Comparator.comparing(AccountChange::grave).reversed());
        return all;
    }

    private static void changes(List<AccountChange> all, String name, Known known, Known one, UsersReport report) {
        if (known.uid() != one.uid()) {
            all.add(new AccountChange(Kind.NUMBER, name, String.valueOf(one.uid()), "", true));
        }
        if (known.shell() != one.shell()) {
            all.add(new AccountChange(one.shell() ? Kind.SHELL : Kind.SHELL_GONE, name, "", "", one.shell()));
        }
        if (known.keys() != null && one.keys() != null) {
            one.keys().forEach((print, words) -> {
                String was = known.keys().get(print);
                if (was == null) {
                    all.add(new AccountChange(Kind.KEY, name, called(words), print, true));
                } else if (!held(was).equals(held(words))) {
                    all.add(new AccountChange(Kind.KEY_LIMITS, name, called(words), print, true));
                }
            });
            known.keys().forEach((print, words) -> {
                if (!one.keys().containsKey(print)) {
                    all.add(new AccountChange(Kind.KEY_GONE, name, called(words), print, false));
                }
            });
        }
        if (known.password() != null && one.password() != null && !known.password().equals(one.password())) {
            boolean locked = one.password().equals(Account.Password.LOCKED.name());
            all.add(new AccountChange(locked ? Kind.PASSWORD_GONE : Kind.PASSWORD, name, "", "", !locked));
        } else if (known.day() != null && one.day() != null && one.day() > known.day() && !Account.Password.LOCKED.name()
                .equals(one.password())) {
            all.add(new AccountChange(Kind.PASSWORD_CHANGED, name, String.valueOf(one.day()), "", true));
        }
        boolean through = false;
        for (String group : one.groups()) {
            if (!known.groups().contains(group)) {
                Group its = report.group(group);
                through |= its != null && its.sudoGroup();
                all.add(new AccountChange(Kind.GROUP, name, group, group, its != null && its.asRoot()));
            }
        }
        for (String group : known.groups()) {
            if (!one.groups().contains(group)) {
                Group its = report.group(group);
                through |= its != null && its.sudoGroup();
                all.add(new AccountChange(Kind.GROUP_GONE, name, group, group, false));
            }
        }
        if (!through && known.sudo() != null && one.sudo() != null && !(known.sudo().equals(one.sudo())
                && Objects.equals(known.commands(), one.commands()))) {
            boolean more = strength(one) > strength(known) || strength(one) == strength(known) && one.commands() != null
                    && known.commands() != null && !known.commands().containsAll(one.commands());
            all.add(new AccountChange(more ? Kind.SUDO : Kind.SUDO_LESS, name, "", "", more));
        }
    }

    private static int strength(Known one) {
        return switch (one.sudo()) {
            case "FREE_ALL" -> 3;
            case "ASKS", "ASKS+", "FREE_SOME+" -> 2;
            case "FREE_SOME" -> 1;
            default -> 0;
        };
    }

    private static String held(String words) {
        return words.substring(0, Math.max(0, words.indexOf(THEN)));
    }

    private static String called(String words) {
        return words.substring(words.indexOf(THEN) + 1);
    }

    /** Takes one change as known, and nothing else of that account. */
    private static void settle(Map<String, Known> before, Map<String, Known> now, AccountChange change) {
        String name = change.account();
        Known one = now.get(name);
        if (change.kind() == Kind.ACCOUNT_GONE || one == null) {
            before.remove(name);
            return;
        }
        Known was = before.get(name);
        if (change.kind() == Kind.ACCOUNT || was == null) {
            before.put(name, one);
            return;
        }
        Map<String, String> keys = was.keys() == null ? null : new TreeMap<>(was.keys());
        List<String> groups = new ArrayList<>(was.groups());
        switch (change.kind()) {
            case KEY, KEY_LIMITS -> keys.put(change.id(), one.keys().get(change.id()));
            case KEY_GONE -> keys.remove(change.id());
            case GROUP -> groups.add(change.id());
            case GROUP_GONE -> groups.remove(change.id());
            default -> {
            }
        }
        boolean sudo = change.kind() == Kind.SUDO || change.kind() == Kind.SUDO_LESS || sudoGroup(change);
        boolean word = change.kind().name().startsWith("PASSWORD");
        before.put(name, new Known(change.kind() == Kind.NUMBER ? one.uid() : was.uid(), change.kind().name().startsWith("SHELL")
                ? one.shell() : was.shell(), word ? one.password() : was.password(), word ? one.day() : was.day(), keys,
                groups.stream().sorted().toList(), sudo ? one.sudo() : was.sudo(), sudo ? one.commands() : was.commands()));
    }

    private static boolean sudoGroup(AccountChange change) {
        return change.kind().name().startsWith("GROUP") && new Group(change.id(), 0, List.of()).sudoGroup();
    }

    // On this computer

    /** What cannot be read counts for nothing: it is only what the next reading is compared with. */
    private Map<String, Kept> read() throws IOException {
        byte[] content;
        try {
            content = seal.read(file);
        } catch (LocalSeal.Unavailable later) {
            throw later;
        } catch (IOException damaged) {
            return new LinkedHashMap<>();
        }
        try {
            Document read = content == null ? null : mapper.readValue(content, Document.class);
            return read == null || read.servers() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(read.servers());
        } catch (IOException unreadable) {
            return new LinkedHashMap<>();
        }
    }

    private void write(Map<String, Kept> all, String server, Kept kept) throws IOException {
        all.remove(server);
        all.put(server, kept);
        while (all.size() > MOST) {
            all.remove(all.keySet().iterator().next());
        }
        seal.write(file, mapper.writeValueAsBytes(new Document(all)));
    }

    /** Whether one of these is what this change is. */
    public static Predicate<AccountChange> among(Collection<AccountChange> expected) {
        return change -> expected.stream().anyMatch(one -> one.kind() == change.kind() && one.account().equals(change.account())
                && (one.id().isEmpty() || one.id().equals(change.id())));
    }
}
