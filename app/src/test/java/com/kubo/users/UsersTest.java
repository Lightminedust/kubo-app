package com.kubo.users;

import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Lockout;
import com.kubo.model.users.Login;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.UsersReport;
import net.schmizz.sshj.common.Buffer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UsersTest {

    private static final ZoneOffset PARIS = ZoneOffset.ofHours(1);

    /** A real public key in the form an authorized_keys line carries it. */
    private static String publicKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(1024);
        PublicKey key = generator.generateKeyPair().getPublic();
        return Base64.getEncoder().encodeToString(new Buffer.PlainBuffer().putPublicKey(key).getCompactData());
    }

    private static String output(String keyA, String keyB) {
        return "@@now\n1763380800\n+0100\n@@login\nxana\n"
                + "@@passwd\nroot:x:0:0:root:/root:/bin/bash\ndaemon:x:1:1:daemon:/usr/sbin:/usr/sbin/nologin\n"
                + "xana:x:1000:1000:Xana:/home/xana:/bin/bash\ndeploy:x:1001:1001::/home/deploy:/bin/bash\n"
                + "backup:x:1002:1002::/home/backup:/usr/sbin/nologin\nnobody:x:65534:65534::/nonexistent:/usr/sbin/nologin\n"
                + "@@group\nsudo:x:27:xana\ndocker:x:998:xana,deploy\n"
                + "@@shadow\nroot:*\nxana:$\ndeploy:\nbackup:!\n"
                + "@@keys\n@@@ xana\n# laptop\nssh-rsa " + keyA + " xana@laptop\n"
                + "from=\"10.0.0.0/8\",no-pty ssh-rsa " + keyB + " ci runner\n\n@@! deploy\n"
                + "@@sshd\nport 22\npermitrootlogin prohibit-password\npasswordauthentication yes\n"
                + "pubkeyauthentication yes\nkbdinteractiveauthentication no\n"
                + "@@include\nInclude /etc/ssh/sshd_config.d/*.conf\n@@kubo\n"
                + "@@last\nxana     pts/0        203.0.113.42     Tue Nov 17 09:12:33 2026 - Tue Nov 17 10:01:02 2026  (00:48)\n"
                + "reboot   system boot  6.1.0-27-amd64   Mon Nov 16 22:00:01 2026   still running\n"
                + "deploy   pts/1        198.51.100.7     Mon Nov 16 18:40:00 2026 - Mon Nov 16 18:41:00 2026  (00:01)\n\n"
                + "wtmp begins Sun Nov  1 00:00:01 2026\n"
                + "@@lastb\nadmin    ssh:notty    45.12.1.9        Tue Nov 17 13:58:12 2026 - Tue Nov 17 13:58:12 2026  (00:00)\n"
                + "@@end\n";
    }

    @Test
    void rootReadsWhenEachAccountExpiresAndWhatSudoLetsItDoWithoutAPassword() {
        // 20 409 days after 1970 is in 2025, gone; 20 800 is 2026-12-13, to come.
        String read = "@@shadow\nroot:*:\nxana:$:\ndeploy:$:20800\nbackup:!:20409\n"
                + "@@sudo\n@@@ xana\nUser xana may run the following commands on srv:\n    (ALL : ALL) ALL\n"
                + "@@@ deploy\nUser deploy may run the following commands on srv:\n"
                + "    (ALL) NOPASSWD: /usr/bin/systemctl restart nginx, /usr/bin/journalctl\n"
                + "@@@ ops\nUser ops may run the following commands on srv:\n    (ALL : ALL) NOPASSWD: ALL\n"
                + "@@@ backup\nUser backup is not allowed to run sudo on srv.\n@@end\n";
        java.util.Map<String, com.kubo.model.users.Standing> standings =
                UserCommands.standings(read, java.time.LocalDate.of(2026, 12, 1));

        assertEquals(com.kubo.model.users.Standing.Expiry.NEVER, standings.get("xana").expiry());
        assertEquals(com.kubo.model.users.Standing.Expiry.ON, standings.get("deploy").expiry());
        assertEquals(java.time.LocalDate.of(2026, 12, 13), standings.get("deploy").expires());
        assertEquals(com.kubo.model.users.Standing.Expiry.EXPIRED, standings.get("backup").expiry());
        assertEquals(com.kubo.model.users.Standing.Sudo.ASKS, standings.get("xana").sudo());
        assertEquals(com.kubo.model.users.Standing.Sudo.FREE_SOME, standings.get("deploy").sudo());
        assertEquals(List.of("/usr/bin/systemctl restart nginx", "/usr/bin/journalctl"),
                standings.get("deploy").freeCommands());
        assertEquals(com.kubo.model.users.Standing.Sudo.FREE_ALL, standings.get("ops").sudo());
        assertEquals(com.kubo.model.users.Standing.Sudo.NONE, standings.get("backup").sudo());
        assertEquals(com.kubo.model.users.Standing.Sudo.UNKNOWN, standings.get("root").sudo(), "not asked for root");
        assertTrue(UserCommands.standings("@@shadow\n@@end\n", java.time.LocalDate.of(2026, 12, 1)).isEmpty(),
                "without root nothing is known");
    }

    @Test
    void anEndIsSetOrTakenAwayAndAHomeIsArchivedBeforeItsAccountGoes() {
        assertEquals("chage -E '2027-01-31' 'deploy'", UserCommands.expire("deploy", java.time.LocalDate.of(2027, 1, 31)));
        assertEquals("chage -E -1 'deploy'", UserCommands.expire("deploy", null));
        String delete = UserCommands.archiveAndDelete("olivier", "/home/olivier", "20261201-1830");
        assertEquals("mkdir -p /var/backups/kubo && chmod 700 /var/backups/kubo && if [ -d '/home/olivier' ]; then"
                + " tar -czf '/var/backups/kubo/olivier-20261201-1830.tar.gz' -C '/home' 'olivier'"
                + " && chmod 600 '/var/backups/kubo/olivier-20261201-1830.tar.gz'; fi && userdel -r 'olivier'", delete);
        assertThrows(IllegalArgumentException.class, () -> UserCommands.archiveAndDelete("olivier", "/", "20261201-1830"));
        assertThrows(IllegalArgumentException.class, () -> UserCommands.archiveOf("olivier", "now; reboot"));
    }

    @Test
    void theAccountsPeopleSignInWithAreReadWithTheirKeysAndPasswordsButNeverAHash() throws Exception {
        String keyA = publicKey();
        String keyB = publicKey();
        List<Account> accounts = UserCommands.accounts(output(keyA, keyB));
        assertEquals(List.of("root", "xana", "deploy", "backup"), accounts.stream().map(Account::name).toList(),
                "system accounts and nobody are left out");
        Account xana = accounts.get(1);
        assertTrue(xana.sudo());
        assertTrue(xana.docker());
        assertEquals(Account.Password.SET, xana.password());
        assertEquals(2, xana.keys().size());
        assertEquals("xana@laptop", xana.keys().get(0).label());
        assertEquals(1, xana.keys().get(0).line(), "the comment above is line 0");
        assertEquals("from=\"10.0.0.0/8\",no-pty", xana.keys().get(1).options());
        assertEquals("ci runner", xana.keys().get(1).comment());
        Account deploy = accounts.get(2);
        assertEquals(Account.Password.EMPTY, deploy.password());
        assertFalse(deploy.keysReadable(), "the file is there and closed: root reads it");
        assertEquals(Account.Password.LOCKED, accounts.get(3).password());
        assertFalse(accounts.get(3).canSignIn());
        assertEquals("sudo", UserCommands.sudoGroup(UserCommands.groups(output(keyA, keyB))));
        assertFalse(UserCommands.READ.contains("getent shadow;"), "the shadow entries never come over whole");
        assertTrue(UserCommands.READ.contains("substr($2, 1, 1)"));
    }

    @Test
    @DisplayName("A folder nobody else enters is unread, never an account without a key: the script itself, run")
    void aClosedFolderIsNotTakenForAnAccountWithoutAKey(@TempDir Path homes) throws Exception {
        Assumptions.assumeFalse(System.getProperty("os.name").startsWith("Windows"), "needs a POSIX shell");
        Files.writeString(Files.createDirectories(homes.resolve("nell/.ssh")).resolve("authorized_keys"),
                "ssh-ed25519 AAAA nell@laptop\n");
        Files.createDirectories(homes.resolve("sam"));
        Path home = Files.createDirectories(homes.resolve("ci"));
        Path ssh = Files.createDirectories(homes.resolve("lea/.ssh"));
        StringBuilder passwd = new StringBuilder("odd:x:1009:1009:::/bin/sh\n");
        for (String name : List.of("nell", "sam", "ci", "lea", "gone")) {
            passwd.append(name).append(":x:1000:1000::").append(homes.resolve(name)).append(":/bin/bash\n");
        }
        Path list = homes.resolve("passwd");
        Files.writeString(list, passwd);
        try {
            for (Path closed : List.of(home, ssh)) {
                Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString("---------"));
            }
            Assumptions.assumeFalse(Files.isExecutable(home), "root enters every folder");
            Process process = new ProcessBuilder("sh", "-c", "getent() { cat '" + list + "'; }; " + UserCommands.KEYS)
                    .redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(process.waitFor(60, TimeUnit.SECONDS));
            assertEquals(List.of("@@keys", "@@@ nell", "ssh-ed25519 AAAA nell@laptop", "@@! ci", "@@! lea"),
                    output.lines().filter(line -> !line.isEmpty()).toList(),
                    "a home that is open without a key, or not there at all, has none");
        } finally {
            for (Path closed : List.of(home, ssh)) {
                Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString("rwx------"));
            }
        }
    }

    @Test
    void theFingerprintIsTheOneSshKeygenAndTheConnectionWrite() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(1024);
        PublicKey key = generator.generateKeyPair().getPublic();
        String blob = Base64.getEncoder().encodeToString(new Buffer.PlainBuffer().putPublicKey(key).getCompactData());
        byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                .digest(new Buffer.PlainBuffer().putPublicKey(key).getCompactData());
        assertEquals("SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(hash),
                AuthorizedKey.fingerprint(blob));
    }

    @Test
    void aKeyToAddIsCheckedBeforeItGoesAnywhere() throws Exception {
        String key = publicKey();
        assertNull(AuthorizedKey.problem("ssh-rsa " + key + " xana@laptop"));
        assertTrue(AuthorizedKey.problem("-----BEGIN OPENSSH PRIVATE KEY-----").contains("private key"));
        assertTrue(AuthorizedKey.problem("ssh-ed25519 " + key).contains("does not match"),
                "an rsa key labelled as ed25519");
        assertTrue(AuthorizedKey.problem("ssh-rsa notbase64!! x").contains("not readable"));
        assertTrue(AuthorizedKey.problem("ssh-rsa " + key + " $(reboot)").contains("comment"));
        assertTrue(AuthorizedKey.problem("command=\"rm -rf /\" ssh-rsa " + key).contains("start with its type"));
    }

    @Test
    void signInsAreReadAndRebootsLeftOut() {
        List<Login> logins = UserCommands.logins(UserCommands.section(output("AAAA", "AAAA"), "last"), true, PARIS);
        assertEquals(2, logins.size());
        assertEquals("203.0.113.42", logins.get(0).from());
        assertEquals(LocalDateTime.parse("2026-11-17T09:12:33").toInstant(PARIS), logins.get(0).at());
        List<Login> failed = UserCommands.logins(UserCommands.section(output("AAAA", "AAAA"), "lastb"), false, PARIS);
        assertEquals("admin", failed.get(0).user());
        assertFalse(failed.get(0).ok());
    }

    @Test
    void sshdsLogSaysWhoGotInWithWhichKeyAndCountsEachStrangerOnce() {
        Instant now = LocalDateTime.parse("2026-11-17T14:32:00").toInstant(PARIS);
        String log = String.join("\n",
                // The journal, short-unix.
                "1794917553.204118 vps sshd-session[4411]: Accepted publickey for xana from 203.0.113.42 port 51234 "
                        + "ssh2: RSA SHA256:u6KW11gx5beq3/9oY4Fabc",
                "1794918000.000001 vps sshd[4500]: Invalid user admin from 45.12.1.9 port 40022",
                "1794918001.000001 vps sshd[4500]: Failed password for invalid user admin from 45.12.1.9 port 40022 ssh2",
                "1794918002.000001 vps sshd[4500]: Failed password for invalid user admin from 45.12.1.9 port 40022 ssh2",
                "1794918300.000001 vps sshd-session[4600]: Connection closed by authenticating user root 61.177.172.140 "
                        + "port 50112 [preauth]",
                // A typo, then the right password: a sign in, not a failure.
                "1794918600.000001 vps sshd[4700]: Failed password for deploy from 198.51.100.7 port 1 ssh2",
                "1794918601.000001 vps sshd[4700]: Accepted password for deploy from 198.51.100.7 port 1 ssh2",
                // auth.log in the form rsyslog writes since Debian 12, and the older one without a year.
                "2026-11-16T22:01:02.123456+01:00 vps sshd[3000]: Accepted publickey for root from 192.0.2.5 port 2 "
                        + "ssh2: ED25519 SHA256:abc",
                "Nov 15 08:00:00 vps sshd[2000]: Invalid user test from 193.32.162.14 port 3",
                "Nov 15 08:00:01 vps CRON[2001]: pam_unix(cron:session): session opened");
        UserCommands.SshLog read = UserCommands.sshLog(log, now, PARIS);
        assertTrue(read.any());
        assertEquals(List.of("deploy", "xana", "root"), read.logins().stream().map(Login::user).toList(),
                "newest first");
        Login xana = read.logins().get(1);
        assertEquals("SHA256:u6KW11gx5beq3/9oY4Fabc", xana.key());
        assertEquals("publickey", xana.method());
        assertEquals(Instant.ofEpochSecond(1794917553), xana.at());
        assertEquals("password", read.logins().get(0).method());
        assertEquals(LocalDateTime.parse("2026-11-16T22:01:02").toInstant(PARIS), read.logins().get(2).at());
        assertEquals(List.of("root", "admin", "test"), read.failures().stream().map(Login::user).toList(),
                "one per connection: admin tried three times in one");
        assertEquals("193.32.162.14", read.failures().get(2).from());
        assertEquals(LocalDateTime.parse("2026-11-15T08:00:00").toInstant(PARIS), read.failures().get(2).at());
        assertFalse(UserCommands.sshLog("", now, PARIS).any());
    }

    @Test
    void accountChangesAreFixedTemplatesAndAPasswordNeverEntersTheCommand() {
        assertEquals("usermod -l 'olive' 'olivier' && usermod -d '/home/olive' -m 'olive' && if getent group "
                + "'olivier' >/dev/null; then groupmod -n 'olive' 'olivier'; fi", UserCommands.rename("olivier", "olive", true));
        assertThrows(IllegalArgumentException.class, () -> UserCommands.rename("olivier", "x;reboot", false));
        assertEquals("usermod -aG 'www-data' 'deploy'", UserCommands.member("deploy", "www-data", true));
        assertEquals("gpasswd -d 'deploy' 'docker'", UserCommands.member("deploy", "docker", false));
        assertThrows(IllegalArgumentException.class, () -> UserCommands.member("deploy", "a b", true));
        assertEquals("groupadd 'devs'", UserCommands.createGroup("devs"));
        assertEquals("groupdel 'devs'", UserCommands.deleteGroup("devs"));
        assertThrows(IllegalArgumentException.class, () -> UserCommands.createGroup("devs; rm -rf /"));
        assertEquals("usermod -s '/usr/sbin/nologin' 'backup'", UserCommands.shell("backup", "/usr/sbin/nologin"));
        assertThrows(IllegalArgumentException.class, () -> UserCommands.shell("backup", "/bin/sh -c id"));
        assertEquals("userdel -r 'olivier'", UserCommands.delete("olivier", true));
        assertEquals("chpasswd", UserCommands.SET_PASSWORD);
        assertEquals("deploy:s3cret pass\n", new String(UserCommands.passwordInput("deploy", "s3cret pass".toCharArray()),
                java.nio.charset.StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> UserCommands.passwordInput("deploy", "a\nroot:x".toCharArray()),
                "a second line would set another account's password");
    }

    @Test
    void theGroupsAndShellsOfTheServerAreRead() {
        String output = "@@allgroups\nroot:x:0:\nsudo:x:27:xana,olivier\ndocker:x:998:xana\nxana:x:1000:\n"
                + "devs:x:1004:olivier\n@@shells\n# /etc/shells: valid login shells\n/bin/sh\n/usr/bin/sh\n/bin/bash\n"
                + "/usr/bin/bash\n/bin/zsh\n@@end\n";
        List<com.kubo.model.users.Group> groups = UserCommands.allGroups(output);
        assertEquals(5, groups.size());
        assertEquals(List.of("xana", "olivier"), groups.get(1).members());
        assertTrue(groups.get(4).offered(), "a group people made");
        assertFalse(groups.get(0).offered(), "root's own group is not offered");
        assertEquals(List.of("/bin/sh", "/bin/bash", "/bin/zsh"), UserCommands.shells(output),
                "one of each, the /usr/bin twins left out");
    }

    @Test
    void theAccountKuboIsAsIsNeitherRenamedNorDeletedNorShutOut() throws Exception {
        List<Account> accounts = UserCommands.accounts(output(publicKey(), publicKey()));
        UsersReport report = report("xana", null, accounts);
        Account xana = accounts.get(1);
        assertNotNull(Lockout.renaming(report, xana));
        assertNotNull(Lockout.deleting(report, xana));
        assertNotNull(Lockout.shell(report, xana, "/usr/sbin/nologin"));
        assertNull(Lockout.shell(report, xana, "/bin/zsh"));
        assertNotNull(Lockout.leaving(report, xana, "sudo"));
        assertNull(Lockout.leaving(report, xana, "docker"));
        assertNotNull(Lockout.renaming(report, accounts.get(0)), "root");
        assertNull(Lockout.deleting(report, accounts.get(2)), "deploy");
    }

    @Test
    void anEmptyShellIsBinShAndSignsIn() {
        Account account = new Account("xana", 1000, "/home/xana", "", true, false, Account.Password.SET, List.of(),
                true, "");
        assertTrue(account.canSignIn());
        assertEquals("/bin/sh", account.shellShown());
        assertFalse(new Account("backup", 1002, "/srv", "/usr/sbin/nologin", false, false, Account.Password.LOCKED,
                List.of(), true, "").canSignIn());
    }

    @Test
    void aKeyFileLosesOneLineAndKeepsTheRest() {
        String file = "# laptop\nssh-ed25519 AAAA a\nssh-ed25519 BBBB b\n";
        assertEquals("# laptop\nssh-ed25519 BBBB b\n", UserCommands.withoutLine(file, 1));
        assertEquals("", UserCommands.withoutLine("ssh-ed25519 AAAA a\n", 0));
    }

    @Test
    void kubosSshSettingsChangeOneLineAndSayWhoWroteThem() {
        String first = UserCommands.withSetting("", "PasswordAuthentication", "no");
        assertEquals("# Written by Kubo. Read before the other files, so these values win.\nPasswordAuthentication no\n",
                first);
        String second = UserCommands.withSetting(first, "PermitRootLogin", "no");
        assertTrue(second.contains("PasswordAuthentication no\nPermitRootLogin no"));
        assertEquals(second, UserCommands.withSetting(second, "permitrootlogin", "no").replace("permitrootlogin", "PermitRootLogin"));
    }

    @Test
    void namesAndFoldersFromTheServerAreCheckedBeforeTheyAreSent() {
        assertTrue(UserCommands.addKey("deploy", "/home/deploy", false).startsWith("u='deploy'; h='/home/deploy';"));
        assertThrows(IllegalArgumentException.class, () -> UserCommands.addKey("x;id", "/home/x", false));
        assertThrows(IllegalArgumentException.class, () -> UserCommands.addKey("x", "/home/../etc", false));
        assertThrows(IllegalArgumentException.class, () -> UserCommands.sudo("x", "root", true));
        assertEquals("gpasswd -d 'deploy' 'sudo'", UserCommands.sudo("deploy", "sudo", false));
    }

    // What would shut the person out

    private static UsersReport report(String login, String sessionKey, List<Account> accounts) {
        return new UsersReport(Instant.now(), PARIS, login, sessionKey, accounts,
                SshdSettings.of(java.util.Map.of("passwordauthentication", "yes"), true, ""), List.of(), List.of(),
                true, "sudo", List.of());
    }

    @Test
    void theWayInBeingUsedIsNeverTakenAway() throws Exception {
        String keyA = publicKey();
        List<Account> accounts = UserCommands.accounts(output(keyA, publicKey()));
        Account xana = accounts.get(1);
        AuthorizedKey used = xana.keys().get(0);

        UsersReport withKey = report("xana", used.fingerprint(), accounts);
        assertNotNull(Lockout.removingKey(withKey, xana, used), "the key this session signed in with");
        assertNull(Lockout.removingKey(withKey, xana, xana.keys().get(1)));
        assertNull(Lockout.passwordsOff(withKey), "signed in with a key that is in the file");
        assertNotNull(Lockout.removingSudo(withKey, xana));
        assertNotNull(Lockout.locking(withKey, xana));
        assertNull(Lockout.removingSudo(withKey, accounts.get(2)));

        UsersReport withPassword = report("xana", null, accounts);
        assertNotNull(Lockout.passwordsOff(withPassword), "this session signed in with a password");
        assertNotNull(Lockout.rootLoginOff(report("root", null, accounts)));
        assertNull(Lockout.rootLoginOff(withKey));
    }
}
