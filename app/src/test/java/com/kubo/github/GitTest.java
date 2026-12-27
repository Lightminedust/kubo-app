package com.kubo.github;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GitTest {

    @Test
    void pathsAreAbsoluteAndQuoted() {
        assertThrows(IllegalArgumentException.class, () -> GitCommands.read("--help"));
        assertThrows(IllegalArgumentException.class, () -> GitCommands.read("/srv/a\nb"));
        assertThrows(IllegalArgumentException.class, () -> GitCommands.read("/srv/a\0b"));
        assertTrue(GitCommands.read("/srv/it's $(touch bad)").contains("'/srv/it'\\''s $(touch bad)'"));
        assertTrue(GitCommands.pull("/srv/app").contains("GIT_TERMINAL_PROMPT=0"));
        assertTrue(GitCommands.pull("/srv/app").contains("pull --ff-only"));
    }

    @Test
    void branchesThatCouldBeReadAsOptionsOrRangesAreRefused() {
        for (String good : List.of("main", "feature/saved-cards", "release-1.2", "v2_fix")) {
            assertTrue(GitCommands.validBranch(good), good);
        }
        for (String bad : List.of("-f", "--orphan", "a..b", "a b", "a;b", "/main", "main/", "x.lock", "a//b",
                "$(x)", "", "a/.hidden")) {
            assertFalse(GitCommands.validBranch(bad), bad);
            assertThrows(IllegalArgumentException.class, () -> GitCommands.switchTo("/srv/app", bad));
        }
        assertTrue(GitCommands.switchTo("/srv/app", "main").endsWith("switch 'main' 2>&1"));
    }

    @Test
    void filesInADiffStayInsideTheRepository() {
        assertTrue(GitCommands.diff("/srv/app", "src/a b.js").contains("-- 'src/a b.js'"));
        for (String bad : List.of("/etc/passwd", "../x", "a/../../x", "-p", "")) {
            assertThrows(IllegalArgumentException.class, () -> GitCommands.diff("/srv/app", bad), bad);
        }
    }

    @Test
    void aCommitTakesOnlyTheFilesThatWereChosen() {
        String some = GitCommands.commit("/srv/app", List.of(new Git.Change("src/a b.js", Git.Kind.MODIFIED, false),
                new Git.Change("new $(x).txt", Git.Kind.UNTRACKED, false), new Git.Change("after.md", Git.Kind.RENAMED, true, "before.md")));
        assertTrue(some.contains("add --intent-to-add -- 'new $(x).txt' 2>&1 && "), some);
        assertTrue(some.endsWith("commit --only -F - -- 'src/a b.js' 'new $(x).txt' 'after.md' 'before.md' 2>&1"), some);
        assertTrue(some.contains("GIT_LITERAL_PATHSPECS=1"), "a file named *.js is that file");
        String all = GitCommands.commit("/srv/app", (List<Git.Change>) null);
        assertTrue(all.contains("add -A 2>&1 && ") && all.endsWith("commit -F - 2>&1"), all);
        assertThrows(IllegalArgumentException.class, () -> GitCommands.commit("/srv/app", List.of()));
        for (String bad : List.of("/etc/passwd", "../x", "a/../../x", "")) {
            assertThrows(IllegalArgumentException.class, () -> GitCommands.commit("/srv/app",
                    List.of(new Git.Change(bad, Git.Kind.MODIFIED, false))), bad);
        }
        List<Git.Change> many = new ArrayList<>();
        for (int i = 0; i < 3_000; i++) {
            many.add(new Git.Change("node_modules/some-package/lib/file-" + i + ".js", Git.Kind.UNTRACKED, false));
        }
        assertThrows(IllegalArgumentException.class, () -> GitCommands.commit("/srv/app", many));
    }

    @Test
    void aPushNamesItsBranchAndIsNeverForced() {
        String push = GitCommands.push("/srv/app", "feature/x");
        assertTrue(push.contains("push --set-upstream origin 'refs/heads/feature/x:refs/heads/feature/x'"), push);
        assertFalse(push.contains("--force") || push.contains(" -f ") || push.contains("'+"), push);
        assertThrows(IllegalArgumentException.class, () -> GitCommands.push("/srv/app", "--mirror"));
        assertThrows(IllegalArgumentException.class, () -> GitCommands.newBranch("/srv/app", "-f"));
        assertTrue(GitCommands.uncommit("/srv/app").contains("reset --soft HEAD~1"), "the files stay as they are");
    }

    @Test
    void joiningBothSidesRewritesNothingAndLeavesNoMergeHalfDone() {
        String join = GitCommands.join("/srv/app", true);
        assertTrue(join.contains("pull --no-rebase --ff --no-edit"), join);
        assertTrue(join.indexOf("MERGE_HEAD") < join.indexOf("pull "), "a merge somebody else began is not touched");
        assertTrue(join.indexOf("diff --quiet HEAD") < join.indexOf("pull "), join);
        assertTrue(join.contains("merge --abort"), join);
        assertFalse(join.contains("user.name"), join);
        assertTrue(GitCommands.join("/srv/app", false).contains("-c user.name="));
    }

    @Test
    void whoCommitsIsWrittenInTheRepositoryOnly() {
        String author = GitCommands.author("/srv/app", "Nadia O'Hara", "nadia@example.com");
        assertTrue(author.contains("config user.name 'Nadia O'\\''Hara'") && author.contains("config user.email 'nadia@example.com'"), author);
        assertFalse(author.contains("--global"));
        for (String bad : List.of("", "nadia", "a b@c", "a@b\nc", "<a@b>")) {
            assertThrows(IllegalArgumentException.class, () -> GitCommands.author("/srv/app", "Nadia", bad), bad);
        }
        assertThrows(IllegalArgumentException.class, () -> GitCommands.author("/srv/app", " ", "a@b.c"));
        assertTrue(GitCommands.useAccount("/srv/app", "acme/api").contains("set-url origin 'https://github.com/acme/api.git'"));
        assertThrows(IllegalArgumentException.class, () -> GitCommands.useAccount("/srv/app", "acme/api;x"));
    }

    @Test
    void theAuthorAndAMergeAreRead() {
        Git.Repository repo = Git.parseRepository("/srv/x",
                "@@status\n# branch.head main\n@@name\nNadia\n@@email\nnadia@example.com\n@@merging\nyes\n@@end");
        assertEquals(new Git.Author("Nadia", "nadia@example.com", true), repo.author());
        assertTrue(repo.author().known());
        assertFalse(Git.parseRepository("/srv/x", "@@status\n# branch.head main\n@@name\n@@email\n@@merging\n@@end").author().known());
    }

    @Test
    void cloneUsesFixedUrlsAndPinsGitHubsHostKey() {
        String open = GitCommands.cloneInto("acme/api", "/srv/api", "", false);
        assertTrue(open.contains("-- 'https://github.com/acme/api.git' '/srv/api'"));
        assertFalse(open.contains("GIT_SSH_COMMAND"));
        String keyed = GitCommands.cloneInto("acme/api", "/srv/api", "main", true);
        assertTrue(keyed.contains("'git@github.com:acme/api.git'"));
        assertTrue(keyed.contains("--branch 'main'"));
        assertTrue(keyed.contains("kubo_acme_api"));
        assertTrue(keyed.contains("StrictHostKeyChecking=yes"));
        assertTrue(keyed.contains(GitCommands.GITHUB_HOST_KEY));
        assertTrue(keyed.contains("config core.sshCommand"));
        assertThrows(IllegalArgumentException.class, () -> GitCommands.cloneInto("acme/api;x", "/srv/a", "", false));
        assertThrows(IllegalArgumentException.class, () -> GitCommands.cloneInto("acme/api", "srv/a", "", false));
        assertThrows(IllegalArgumentException.class, () -> GitCommands.cloneInto("acme/api", "/srv/a", "-x", false));
    }

    @Test
    void deployKeysAreMadeOncePerRepositoryWithNoPassphrasePrompt() {
        String command = GitCommands.deployKey("acme/api");
        assertTrue(command.contains("test -f \"$HOME/.ssh/kubo_acme_api\" || ssh-keygen -q -t ed25519 -N ''"));
        assertTrue(command.endsWith("cat \"$HOME/.ssh/kubo_acme_api\".pub"));
        assertTrue(command.startsWith("umask 077;"));
    }

    @Test
    void anotherAccountGetsItsOwnHomeAndRootIsLeftAlone() {
        String as = GitCommands.asOwner("www-data", "git status");
        assertTrue(as.contains("runuser -u 'www-data' -- env HOME=\"$h\" sh -c 'git status'"));
        assertEquals("git status", GitCommands.asOwner("root", "git status"));
        assertThrows(IllegalArgumentException.class, () -> GitCommands.asOwner("a b", "x"));
        assertThrows(IllegalArgumentException.class, () -> GitCommands.asOwner("$(id)", "x"));
    }

    @Test
    void readsTheSearch() {
        String output = String.join("\n",
                "@@repo\t/srv/shop-api",
                "owner\tdeploy",
                "# branch.oid 4c1d2e9a0b1c2d3e4f",
                "# branch.head main",
                "# branch.upstream origin/main",
                "# branch.ab +1 -3",
                "changes\t2",
                "conflicts\t0",
                "origin\thttps://token:x@github.com/acme/shop-api.git",
                "last\t1763000000\u001fCache the product list",
                "fetched\t1763100000",
                "@@repo\t/home/deploy/notes",
                "owner\tdeploy",
                "# branch.oid (initial)",
                "# branch.head master",
                "changes\t0",
                "conflicts\t0",
                "origin\t",
                "last\t",
                "fetched\t");
        List<Git.Summary> found = Git.parseFound(output);
        assertEquals(2, found.size());
        Git.Summary api = found.getFirst();
        assertEquals("shop-api", api.name());
        assertEquals("main", api.branch());
        assertEquals("origin/main", api.upstream());
        assertEquals(1, api.ahead());
        assertEquals(3, api.behind());
        assertEquals(2, api.changes());
        assertEquals("https://github.com/acme/shop-api.git", api.origin());
        assertEquals("acme/shop-api", api.github());
        assertEquals("Cache the product list", api.lastSubject());
        assertEquals(Git.State.CHANGED, api.state());
        Git.Summary notes = found.get(1);
        assertEquals("", notes.upstream());
        assertNull(notes.last());
        assertNull(notes.fetched());
        assertEquals(Git.State.ALONE, notes.state());
        assertTrue(Git.parseFound(null).isEmpty());
        assertTrue(Git.parseFound("garbage\n@@nothing").isEmpty());
    }

    @Test
    void readsOneRepository() {
        String output = String.join("\n",
                "@@status",
                "# branch.oid 4c1d2e9a0b1c",
                "# branch.head main",
                "# branch.upstream origin/main",
                "1 .M N... 100644 100644 100644 aaa bbb src/server.js",
                "1 A. N... 000000 100644 100644 aaa bbb src/new file.js",
                "2 R. N... 100644 100644 100644 aaa bbb R100 docs/after.md\tdocs/before.md",
                "u UU N... 100644 100644 100644 100644 aaa bbb ccc merge.txt",
                "? \"odd\\tname.txt\"",
                "@@log",
                "4c1d2e9\u001fNadia\u001f1763000000\u001fCache the product list",
                "b81f0aa\u001fTom\u001f1762900000\u001fLog: slow queries",
                "@@incoming",
                "@@outgoing",
                "4c1d2e9\u001fNadia\u001f1763000000\u001fCache the product list",
                "@@branches",
                "refs/heads/main\u001forigin/main\u001f1763000000\u001fCache",
                "refs/remotes/origin/HEAD\u001f\u001f1763000000\u001fCache",
                "refs/remotes/origin/feature/x\u001f\u001f1762000000\u001fX",
                "@@origin",
                "git@github.com:acme/shop-api.git",
                "@@stash",
                "      2",
                "@@owner",
                "www-data",
                "@@fetched",
                "@@key",
                "ssh -i /var/www/.ssh/kubo_acme_shop-api -o IdentitiesOnly=yes",
                "@@end");
        Git.Repository repo = Git.parseRepository("/srv/shop-api", output);
        assertEquals("main", repo.branch());
        assertEquals("4c1d2e9", repo.head());
        assertTrue(repo.upstreamGone(), "an upstream with no ahead and behind line is gone");
        assertEquals(5, repo.changes().size());
        assertEquals(new Git.Change("src/server.js", Git.Kind.MODIFIED, false), repo.changes().get(0));
        assertEquals(new Git.Change("src/new file.js", Git.Kind.ADDED, true), repo.changes().get(1));
        assertEquals(new Git.Change("docs/after.md", Git.Kind.RENAMED, true, "docs/before.md"), repo.changes().get(2));
        assertEquals(Git.Kind.CONFLICT, repo.changes().get(3).kind());
        assertEquals("odd\tname.txt", repo.changes().get(4).file());
        assertEquals(1, repo.conflicts());
        assertEquals(2, repo.history().size());
        assertEquals("Log: slow queries", repo.history().get(1).subject());
        assertEquals(1, repo.outgoing().size());
        assertEquals(2, repo.branches().size());
        assertTrue(repo.branches().get(1).remote());
        assertEquals("feature/x", repo.branches().get(1).local());
        assertEquals("acme/shop-api", repo.github());
        assertEquals(2, repo.stashes());
        assertEquals("www-data", repo.owner());
        assertNull(repo.fetched());
        assertTrue(repo.kubosKey());
        assertEquals("", repo.problem());
    }

    @Test
    void aFolderThatIsNotARepositorySaysWhy() {
        Git.Repository repo = Git.parseRepository("/srv/x", "@@status\nfatal: not a git repository (or any of the "
                + "parent directories): .git\n@@log\n@@end");
        assertEquals("not a git repository (or any of the parent directories): .git", repo.problem());
        assertTrue(repo.changes().isEmpty());
    }

    @Test
    void anotherAccountsRepositoryIsWorkedOnAsItsOwnerOnlyWithRoot() {
        List<String> sent = new ArrayList<>();
        CommandService log = new CommandService();
        GitService plain = new GitService((command, input, watch, timeout) -> {
            sent.add(command);
            return new CommandEntry(Instant.now(), command, false, 0, "", "", Duration.ZERO);
        }, log, null, "deploy");
        plain.pull("/var/www/site", "www-data", line -> { });
        assertFalse(sent.getFirst().contains("runuser"), "without root git runs as the account signed in");
        assertEquals(1, log.getHistory().size());
        assertFalse(log.getHistory().getFirst().asRoot());
    }

    @Test
    void graphCommandsTakeOnlyHashes() {
        assertTrue(GitCommands.graph("/srv/app", true).contains("--branches --remotes --tags HEAD"));
        assertTrue(GitCommands.graph("/srv/app", false).endsWith("HEAD 2>/dev/null"));
        assertTrue(GitCommands.graph("/srv/app", true).contains("--decorate=full"));
        assertTrue(GitCommands.commit("/srv/app", "4c1d2e9").contains(" 4c1d2e9 "));
        for (String bad : List.of("HEAD", "main", "-p", "4c1d2e9;id", "4C1D2E9", "abc", "")) {
            assertThrows(IllegalArgumentException.class, () -> GitCommands.commit("/srv/app", bad), bad);
        }
        assertTrue(GitCommands.commitDiff("/srv/app", "4c1d2e9", "src/a.js").contains("-- 'src/a.js'"));
        assertThrows(IllegalArgumentException.class, () -> GitCommands.commitDiff("/srv/app", "4c1d2e9", "../x"));
    }

    @Test
    void readsTheGraphAndTheNamesOnEachCommit() {
        String a = "a".repeat(40);
        String b = "b".repeat(40);
        String c = "c".repeat(40);
        String output = String.join("\n",
                a + "\u001f" + b + " " + c + "\u001fNadia\u001f1763000000\u001fHEAD -> refs/heads/main, "
                        + "refs/remotes/origin/main, refs/remotes/origin/HEAD, tag: refs/tags/v1.4.0\u001fMerge staging",
                b + "\u001f\u001fTom\u001f1762000000\u001f\u001fFirst",
                "not a commit line");
        List<Git.GraphCommit> commits = Git.parseGraph(output);
        assertEquals(2, commits.size());
        Git.GraphCommit merge = commits.getFirst();
        assertTrue(merge.merge());
        assertEquals("aaaaaaa", merge.shortHash());
        assertEquals(List.of(b, c), merge.parents());
        assertEquals(List.of(new Git.Ref("main", Git.RefKind.LOCAL, true),
                new Git.Ref("origin/main", Git.RefKind.REMOTE, false),
                new Git.Ref("v1.4.0", Git.RefKind.TAG, false)), merge.refs());
        assertTrue(commits.get(1).parents().isEmpty());
        assertTrue(commits.get(1).refs().isEmpty());
        assertEquals(List.of(new Git.Ref("HEAD", Git.RefKind.HEAD, true)), Git.refs("HEAD"));
    }

    @Test
    void lanesFollowBranchesAndJoinWhereTheyMeet() {
        // m merges s into b; b and s both come from r.
        Git.GraphCommit m = graphCommit("m", "b", "s");
        Git.GraphCommit b = graphCommit("b", "r");
        Git.GraphCommit s = graphCommit("s", "r");
        Git.GraphCommit r = graphCommit("r");
        List<GitGraph.Row> rows = GitGraph.layout(List.of(m, b, s, r));
        assertEquals(0, rows.get(0).lane());
        assertEquals(List.of(), rows.get(0).into(), "a tip has nothing above it");
        assertEquals(List.of(0, 1), rows.get(0).out(), "a merge leaves for both parents");
        assertEquals(0, rows.get(1).lane());
        assertEquals(List.of(1), rows.get(1).through(), "the merged branch passes beside it");
        assertEquals(1, rows.get(2).lane());
        assertEquals(List.of(0), rows.get(2).out(), "a branch rejoins the line already waiting for its parent");
        assertEquals(0, rows.get(3).lane());
        assertEquals(List.of(0), rows.get(3).into());
        assertEquals(List.of(), rows.get(3).out());
        assertEquals(2, rows.get(0).width());
    }

    @Test
    void twoTipsTakeTwoLanesAndAFreedLaneIsTakenAgain() {
        List<GitGraph.Row> rows = GitGraph.layout(List.of(graphCommit("x", "p"), graphCommit("y", "q"),
                graphCommit("p"), graphCommit("q"), graphCommit("z", "w"), graphCommit("w")));
        assertEquals(0, rows.get(0).lane());
        assertEquals(1, rows.get(1).lane());
        assertEquals(0, rows.get(2).lane());
        assertEquals(1, rows.get(3).lane());
        assertEquals(0, rows.get(4).lane(), "the first free lane is used again");
    }

    @Test
    void reachableFollowsParentsAmongTheLoadedCommits() {
        List<Git.GraphCommit> commits = List.of(graphCommit("m", "b", "s"), graphCommit("b", "r"),
                graphCommit("s", "r"), graphCommit("r"), graphCommit("other", "gone"));
        assertEquals(java.util.Set.of(hash("m"), hash("b"), hash("s"), hash("r")),
                GitGraph.reachable(commits, hash("m")));
        assertEquals(java.util.Set.of(hash("other")), GitGraph.reachable(commits, hash("other")));
        assertTrue(GitGraph.reachable(commits, null).isEmpty());
    }

    @Test
    void readsACommitWithItsFiles() {
        String a = "a".repeat(40);
        String output = a + "\u001f" + "b".repeat(40) + "\u001fNadia\u001fn@x.io\u001f1763000000\u001f"
                + "Pay with a saved card\n\nThe card is never stored.\n\u001e\n\n"
                + "48\t3\tsrc/cards.js\n-\t-\tdocs/cards.png\n2\t2\tsrc/{old => new}/index.js\n1\t0\ta.txt => b.txt\n";
        Git.CommitDetail detail = Git.parseCommit(output);
        assertNotNull(detail);
        assertEquals("Pay with a saved card", detail.subject());
        assertEquals("The card is never stored.", detail.body());
        assertEquals(4, detail.files().size());
        assertEquals(48, detail.files().get(0).added());
        assertTrue(detail.files().get(1).binary());
        assertEquals("src/new/index.js", detail.files().get(2).file());
        assertEquals("src/{old => new}/index.js", detail.files().get(2).shown());
        assertEquals("b.txt", detail.files().get(3).file());
        assertNull(Git.parseCommit("garbage"));
        assertNull(Git.parseCommit(null));
    }

    private static Git.GraphCommit graphCommit(String name, String... parents) {
        return new Git.GraphCommit(hash(name), java.util.Arrays.stream(parents).map(GitTest::hash).toList(), "a",
                null, List.of(), name);
    }

    private static String hash(String name) {
        return String.format("%040x", new java.math.BigInteger(1, name.getBytes()));
    }

    @Test
    void ageIsSaidInWords() {
        Instant now = Instant.parse("2026-11-18T12:00:00Z");
        assertEquals("never", Git.age(null, now));
        assertEquals("just now", Git.age(now.minusSeconds(30), now));
        assertEquals("5 min ago", Git.age(now.minusSeconds(300), now));
        assertEquals("3 h ago", Git.age(now.minusSeconds(3 * 3600), now));
        assertEquals("4 days ago", Git.age(now.minusSeconds(4 * 86_400), now));
        assertEquals("3 months ago", Git.age(now.minusSeconds(90L * 86_400), now));
    }

    @Test
    void theLineWorthShowingIsWhereGitSaysWhy() {
        CommandEntry entry = new CommandEntry(Instant.now(), "git pull", false, 128,
                "hint: Diverging branches can't be fast-forwarded\nfatal: Not possible to fast-forward, aborting.\n",
                "", Duration.ZERO);
        assertEquals("Not possible to fast-forward, aborting.", GitService.firstLine(entry));
    }
}
