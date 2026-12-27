package com.kubo.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.users.Account;
import com.kubo.model.users.AccountChange;
import com.kubo.model.users.AccountChange.Kind;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Comings;
import com.kubo.model.users.Group;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.Standing;
import com.kubo.model.users.Standing.Sudo;
import com.kubo.model.users.UsersReport;
import com.kubo.vault.LocalSeal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

class KnownAccountsTest {

    private static final Instant NOW = Instant.parse("2026-12-25T10:00:00Z");
    private static final LocalDate DAY = LocalDate.of(2026, 11, 2);

    @TempDir
    Path folder;

    private static Account account(String name, int uid, String shell, Account.Password password, AuthorizedKey... keys) {
        return new Account(name, uid, "/home/" + name, shell, false, false, password, List.of(keys), true, "", uid);
    }

    private static Standing sudo(Sudo sudo, String... commands) {
        return new Standing(Standing.Expiry.NEVER, null, sudo, List.of(commands));
    }

    /** The server as it is: some accounts, who is in docker and in sudo, what sudo does. */
    private static UsersReport report(List<Account> people, List<String> docker, List<String> inSudo, Map<String, Standing> standings,
                                      LocalDate day, Account... services) {
        Map<String, LocalDate> days = new HashMap<>();
        people.forEach(one -> days.put(one.name(), day));
        return new UsersReport(NOW, ZoneOffset.UTC, "deploy", null, people, SshdSettings.UNKNOWN, List.of(), List.of(), true, "sudo",
                List.of(), true, "sshd's log", List.of(new Group("docker", 998, docker), new Group("sudo", 27, inSudo),
                new Group("alex", 1000, List.of())), List.of(), standings, List.of(services), Map.of(), true, null,
                new Comings(List.of(), List.of(), true, day == null ? Map.of() : days, 907));
    }

    private static List<Kind> kinds(KnownAccounts.News news) {
        return news.changes().stream().map(AccountChange::kind).toList();
    }

    private static Account alex(AuthorizedKey... keys) {
        return account("alex", 1000, "/bin/bash", Account.Password.SET, keys);
    }

    private static final Account NELL = account("nell", 1001, "/bin/bash", Account.Password.LOCKED, KeyLimitsTest.key("", "nell@laptop"));

    @Test
    @DisplayName("a key, an account, a group and a right that came since are told, the ones that let in first, until they are accepted")
    void whatCameSince() throws Exception {
        KnownAccounts known = new KnownAccounts(folder.resolve("accounts.json"), LocalSeal.PLAIN);
        UsersReport before = report(List.of(alex(KeyLimitsTest.key("", "alex@laptop")), NELL), List.of(), List.of(),
                Map.of("alex", sudo(Sudo.NONE), "nell", sudo(Sudo.NONE)), DAY);
        assertTrue(known.compare("shop-1:22", before, one -> false).changes().isEmpty(), "the first reading is what is known");

        UsersReport after = report(List.of(alex(KeyLimitsTest.key("", "alex@laptop"), KeyLimitsTest.key("", "unknown@host")),
                account("support", 1002, "/bin/bash", Account.Password.SET)), List.of("alex"), List.of(),
                Map.of("alex", sudo(Sudo.FREE_ALL, "ALL"), "support", sudo(Sudo.NONE)), DAY.plusDays(40));
        KnownAccounts.News news = known.compare("shop-1:22", after, one -> false);

        assertEquals(NOW, news.since());
        assertEquals(List.of(Kind.KEY, Kind.PASSWORD_CHANGED, Kind.GROUP, Kind.SUDO, Kind.ACCOUNT, Kind.ACCOUNT_GONE), kinds(news));
        assertEquals("unknown@host", news.changes().get(0).what());
        assertEquals("support", news.changes().get(4).account());
        assertEquals("nell", news.changes().get(5).account());
        assertEquals(news, known.compare("shop-1:22", after, one -> false), "still told the next time");
        assertTrue(known.compare("shop-2:22", after, one -> false).changes().isEmpty(), "each server is its own");

        known.accept("shop-1:22", after);
        assertTrue(known.compare("shop-1:22", after, one -> false).changes().isEmpty());
    }

    @Test
    @DisplayName("what Kubo changed is no news, and hides nothing of what came beside it")
    void whatWasChangedFromHere() throws Exception {
        KnownAccounts known = new KnownAccounts(folder.resolve("accounts.json"), LocalSeal.PLAIN);
        Map<String, Standing> standings = Map.of("alex", sudo(Sudo.NONE));
        known.compare("s", report(List.of(alex()), List.of(), List.of(), standings, DAY), one -> false);
        AuthorizedKey mine = KeyLimitsTest.key("", "mine");
        AuthorizedKey other = KeyLimitsTest.key("", "other");
        UsersReport after = report(List.of(alex(mine, other)), List.of("alex"), List.of(), standings, DAY);

        KnownAccounts.News news = known.compare("s", after, KnownAccounts.among(List.of(new AccountChange(Kind.KEY, "alex", "mine",
                mine.fingerprint(), true), new AccountChange(Kind.GROUP, "alex", "docker", "docker", true))));
        assertEquals(List.of("other"), news.changes().stream().map(AccountChange::what).toList());
        assertEquals(List.of("other"), known.compare("s", after, one -> false).changes().stream().map(AccountChange::what).toList(),
                "it was noted as known");

        UsersReport given = report(List.of(alex(mine, other)), List.of("alex"), List.of("alex"), Map.of("alex", sudo(Sudo.ASKS)), DAY);
        assertEquals(List.of(Kind.KEY, Kind.GROUP), kinds(known.compare("s", given, one -> false)), "sudo comes with its group: said once");
        assertEquals(List.of(Kind.KEY), kinds(known.compare("s", given, KnownAccounts.among(List.of(new AccountChange(Kind.GROUP, "alex",
                "sudo", "sudo", true))))));
        assertEquals(List.of(Kind.KEY), kinds(known.compare("s", given, one -> false)), "and what sudo then does is known with it");
    }

    @Test
    void whatASimpleAccountCannotReadIsNeitherGoneNorNew() throws Exception {
        KnownAccounts known = new KnownAccounts(folder.resolve("accounts.json"), LocalSeal.PLAIN);
        AuthorizedKey key = KeyLimitsTest.key("", "alex@laptop");
        UsersReport blind = new UsersReport(NOW, ZoneOffset.UTC, "deploy", null, List.of(new Account("alex", 1000, "/home/alex",
                "/bin/bash", false, false, Account.Password.UNKNOWN, List.of(), false, "")), SshdSettings.UNKNOWN, List.of(), List.of(),
                false, "sudo", List.of());
        UsersReport whole = report(List.of(alex(key)), List.of(), List.of(), Map.of("alex", sudo(Sudo.ASKS)), DAY);

        known.compare("s", blind, one -> false);
        assertTrue(known.compare("s", whole, one -> false).changes().isEmpty(), "seen for the first time: noted");
        assertTrue(known.compare("s", blind, one -> false).changes().isEmpty());
        known.accept("s", blind);
        UsersReport more = report(List.of(alex(key, KeyLimitsTest.key("", "late"))), List.of(), List.of(), Map.of("alex",
                sudo(Sudo.ASKS)), DAY);
        assertEquals(List.of("late"), known.compare("s", more, one -> false).changes().stream().map(AccountChange::what).toList(),
                "accepting what a simple account sees keeps what root had seen");
    }

    @Test
    void theAccountAPackageBringsIsNoNewsUnlessItOpens() throws Exception {
        KnownAccounts known = new KnownAccounts(folder.resolve("accounts.json"), LocalSeal.PLAIN);
        List<Account> people = List.of(alex());
        Map<String, Standing> standings = Map.of("alex", sudo(Sudo.NONE));
        known.compare("s", report(people, List.of(), List.of(), standings, DAY), one -> false);

        Account quiet = account("redis", 110, "/usr/sbin/nologin", Account.Password.LOCKED);
        assertTrue(known.compare("s", report(people, List.of(), List.of(), standings, DAY, quiet), one -> false).changes().isEmpty());
        Account open = account("redis", 110, "/bin/bash", Account.Password.LOCKED, KeyLimitsTest.key("", "hidden"));
        assertEquals(List.of(Kind.SHELL, Kind.KEY), kinds(known.compare("s", report(people, List.of(), List.of(), standings, DAY, open),
                one -> false)));
        Account twin = account("sysop", 0, "/usr/sbin/nologin", Account.Password.LOCKED);
        List<Account> with = new ArrayList<>(people);
        with.add(twin);
        assertEquals(List.of(Kind.ACCOUNT), kinds(known.compare("s", report(with, List.of(), List.of(), standings, DAY, quiet),
                one -> false)), "another name for root is always told");
    }

    @Test
    void aDamagedFileIsStartedAgain() throws Exception {
        Path file = folder.resolve("accounts.json");
        Files.writeString(file, "{ not json");
        KnownAccounts known = new KnownAccounts(file, LocalSeal.PLAIN);
        UsersReport report = report(List.of(alex()), List.of(), List.of(), Map.of(), DAY);

        assertTrue(known.compare("s", report, one -> false).changes().isEmpty());
        assertFalse(Files.readString(file).contains("not json"));
        assertTrue(known.compare("s", UsersReport.EMPTY, one -> false).changes().isEmpty(), "a reading that failed says nothing");
    }
}
