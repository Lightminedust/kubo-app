package com.kubo.github.file;

import static org.junit.jupiter.api.Assertions.*;

import com.kubo.github.file.Flaw.What;
import com.kubo.github.file.Rules.Item;
import com.kubo.github.file.Rules.State;
import java.util.List;
import org.junit.jupiter.api.Test;

class GitLinesTest {

    private static Item held(String path) {
        return new Item(path.replaceFirst("/$", ""), path.endsWith("/"), State.HELD);
    }

    private static Item followed(String path) {
        return new Item(path, false, State.FOLLOWED);
    }

    private static Item fresh(String path) {
        return new Item(path, false, State.NEW);
    }

    private static String rule(String text, Item file) {
        Rules rules = Rules.of(GitKind.IGNORE, text);
        return rules.about(List.of(file)).entrySet().stream().filter(one -> !one.getValue().isEmpty()).map(one -> one.getKey().written()).findFirst()
                .orElse("");
    }

    @Test
    void patternsAreAboutTheFilesGitSaysTheyAre() {
        assertEquals("*.log", rule("*.log\n", held("a/b/api.log")));
        assertEquals("", rule("/*.log\n", held("a/api.log")));
        assertEquals("node_modules/", rule("node_modules/\n", held("web/node_modules/")));
        assertEquals("", rule("node_modules/\n", held("node_modules")), "only a folder");
        assertEquals("doc/*.txt", rule("doc/*.txt\n", held("doc/a.txt")));
        assertEquals("", rule("doc/*.txt\n", held("doc/a/b.txt")));
        assertEquals("doc/**/b.txt", rule("doc/**/b.txt\n", held("doc/a/c/b.txt")));
        assertEquals("**/tmp", rule("**/tmp\n", held("a/tmp/")));
        assertEquals("a[0-9].txt", rule("a[0-9].txt\n", held("a5.txt")));
        assertEquals("!keep.log", rule("*.log\n!keep.log\n", followed("keep.log")));
        assertEquals("build/", rule("build/\n!build/keep.txt\n", held("build/keep.txt")), "git does not look into a folder that is held back");
        assertEquals("uploads/*", rule("uploads/*\n", held("uploads/")), "git tells the folder when all in it is held back");
        assertEquals("", rule("# *.log\n\n", held("api.log")));
    }

    private static Flaw flaw(GitKind kind, String text, What what, Item... files) {
        return RuleCheck.of(Rules.of(kind, text), List.of(files)).stream().filter(one -> one.what() == what).findFirst().orElse(null);
    }

    @Test
    void whatIsWrongInAnIgnoreFile() throws Exception {
        String text = "*.log\ndist/\ndist/\nbuild/\n!build/keep.txt\ntmp # what is thrown away\n";
        assertEquals("*.log\ndist/\nbuild/\n!build/keep.txt\ntmp # what is thrown away\n", flaw(GitKind.IGNORE, text, What.TWICE).cure().of(text));
        String under = flaw(GitKind.IGNORE, text, What.UNDER_HELD).cure().of(text);
        assertTrue(under.contains("build/*\n!build/keep.txt"), under);
        assertTrue(Rules.of(GitKind.IGNORE, under).rule("build/keep.txt", false).not());
        String apart = flaw(GitKind.IGNORE, text, What.SPACE).cure().of(text);
        assertTrue(apart.endsWith("# what is thrown away\ntmp\n"), apart);
        Flaw followed = flaw(GitKind.IGNORE, text, What.FOLLOWED, followed("api.log"));
        assertEquals("api.log", followed.said());
        assertNull(followed.cure(), "it is asked first");
        Flaw open = flaw(GitKind.IGNORE, text, What.NOT_HELD, fresh("keys/deploy.pem"), fresh("notes.txt"));
        assertTrue(open.grave());
        assertTrue(open.cure().of(text).endsWith("\ndeploy.pem\n"));
        assertNull(flaw(GitKind.IGNORE, text, What.NOT_HELD, fresh(".env.example"), fresh("id_ed25519.pub"), fresh("key.txt")));
        assertNotNull(flaw(GitKind.IGNORE, text, What.NOT_HELD, fresh(".env")));
    }

    @Test
    void usualLinesAreNotWrittenTwice() {
        String text = Rules.add("node_modules/\r\n", GitKind.IGNORE, "node", List.of("node_modules/", "dist/"));
        assertEquals("node_modules/\r\n\r\n# node\r\ndist/\r\n", text);
        assertEquals(text, Rules.add(text, GitKind.IGNORE, "node", List.of("dist/")));
    }

    @Test
    void whoIsAsked() throws Exception {
        String text = "/src/ @alex\n* @nell\ndocs/ alex\n";
        Rules rules = Rules.of(GitKind.OWNERS, text);
        assertEquals(List.of("@nell"), rules.rule("src/pay.js", false).said(), "the last one counts");
        Flaw covered = flaw(GitKind.OWNERS, text, What.COVERED);
        assertEquals("* @nell\n/src/ @alex\ndocs/ alex\n", covered.cure().of(text));
        assertEquals("/src/ @alex\n* @nell\ndocs/ @alex\n", flaw(GitKind.OWNERS, text, What.BAD_OWNER).cure().of(text));
        assertNull(flaw(GitKind.OWNERS, "/docs/\n", What.BAD_OWNER));
    }

    private static final String SETTINGS = """
            [remote "origin"]
            \turl = https://nell:%s@github.com/acme/shop.git
            \tfetch = +refs/heads/*:refs/remotes/origin/*
            [branch "main"]
            \tremote = upstream
            \tmerge = refs/heads/main
            [http]
            \tsslVerify = false
            [credential]
            \thelper = store ; kept
            """.formatted("not-a-" + "real-one");

    @Test
    void settingsAreReadAndPutRight() throws Exception {
        GitSettings its = GitSettings.of(SETTINGS);
        assertEquals("github.com", its.remotes().get(0).host());
        assertEquals("acme/shop", its.remotes().get(0).path());
        assertEquals("main", its.branches().get(0).there());
        assertEquals("store", its.value("credential", "", "helper"));
        String next = SETTINGS;
        List<What> all = SettingsCheck.of(its).stream().map(Flaw::what).toList();
        assertTrue(all.containsAll(List.of(What.TOKEN, What.NO_REMOTE, What.NO_CHECK, What.KEPT_OPEN)), all::toString);
        for (int turn = 0; turn < 8 && !SettingsCheck.of(GitSettings.of(next)).isEmpty(); turn++) {
            next = SettingsCheck.of(GitSettings.of(next)).get(0).cure().of(next);
        }
        assertEquals(List.of(), SettingsCheck.of(GitSettings.of(next)), next);
        assertTrue(next.contains("url = https://github.com/acme/shop.git"), next);
        assertFalse(next.contains("real-one"), next);
        assertTrue(SettingsCheck.of(GitSettings.of("[remote \"a\"]\n\turl = http://localhost:3000/a/b.git\n")).isEmpty());
        assertEquals(What.BROKEN, SettingsCheck.of(GitSettings.of("[user\nname = x\n")).get(0).what());
    }

    @Test
    void oneSettingIsWrittenWhereItBelongs() {
        String text = "[user]\n\tname = Nell\n[core]\n\tbare = false\n";
        assertEquals("[user]\n\tname = Alex\n[core]\n\tbare = false\n", GitSettings.set(text, "user", "", "name", "Alex"));
        assertEquals("nell@example.com", GitSettings.of(GitSettings.set(text, "user", "", "email", "nell@example.com")).value("user", "", "email"));
        String more = GitSettings.set(text, "remote", "backup", "url", "git@git.example.com:acme/shop.git");
        assertEquals("backup", GitSettings.of(more).remotes().get(0).name());
        assertTrue(GitSettings.of(more).remotes().get(0).key());
        assertEquals("https://git.example.com/acme/shop.git", GitSettings.of(more).remotes().get(0).by(false));
        assertEquals("", GitSettings.of(GitSettings.set(text, "user", "", "name", "")).value("user", "", "name"));
        assertTrue(GitSettings.of(GitSettings.drop(more, "remote", "backup")).remotes().isEmpty());
        GitSettings modules = GitSettings.of("[submodule \"t\"]\n\tpath = web/theme\n\turl = ../theme.git\n");
        assertEquals("t", modules.modules().get("web/theme").name());
        assertEquals("a # b", GitSettings.of(GitSettings.set(text, "alias", "", "x", "a # b")).value("alias", "", "x"),
                "what would be a remark is quoted");
    }

    @Test
    void whatDependabotLooksAfter() throws Exception {
        String text = Dependabot.add("", "npm", "/");
        assertEquals(List.of(), DependabotCheck.of(text, Dependabot.of(text)));
        text = Dependabot.add(text, "docker", "/worker");
        Dependabot its = Dependabot.of(text);
        assertEquals(List.of("npm", "docker"), its.all().stream().map(Dependabot.Watch::kind).toList());
        List<String> files = List.of("package.json", "worker/Dockerfile", "Dockerfile", ".github/workflows/ci.yml", "api/go.mod");
        assertEquals(List.of("github-actions /", "docker /", "gomod /api"), its.missing(files).stream().map(one -> one.kind() + " " + one.folder())
                .toList());
        text = Dependabot.folders(text, 1, List.of("/", "/worker"));
        assertEquals(List.of("/", "/worker"), Dependabot.of(text).all().get(1).folders());
        assertEquals(List.of("/"), Dependabot.of(Dependabot.folders(text, 1, List.of("/"))).all().get(1).folders());
        text = Dependabot.together(text, 0, "npm", true);
        assertTrue(Dependabot.of(text).all().get(0).grouped(), text);
        assertFalse(Dependabot.of(Dependabot.together(text, 0, "npm", false)).all().get(0).grouped());
        text = Dependabot.set(text, 0, "friday", "schedule", "day");
        assertEquals("friday", Dependabot.of(text).all().get(0).day());
        assertEquals(List.of(), DependabotCheck.of(text, Dependabot.of(text)), text);
        assertEquals(1, Dependabot.of(Dependabot.drop(text, 0)).all().size());
        String wrong = "version: 2\nupdates:\n  - package-ecosystem: npm\n    schedule:\n      interval: often\n  - package-ecosystem: pip\n"
                + "    directory: /\n    schedule:\n      intervall: daily\n";
        String next = wrong;
        assertEquals(List.of(What.NO_FOLDER, What.NO_INTERVAL, What.UNKNOWN), DependabotCheck.of(wrong, Dependabot.of(wrong)).stream().map(Flaw::what)
                .toList());
        for (int turn = 0; turn < 5 && !DependabotCheck.of(next, Dependabot.of(next)).isEmpty(); turn++) {
            next = DependabotCheck.of(next, Dependabot.of(next)).get(0).cure().of(next);
        }
        assertEquals(List.of(), DependabotCheck.of(next, Dependabot.of(next)), next);
        assertEquals("daily", Dependabot.of(next).all().get(1).every());
    }

    @Test
    void whatIsInTheRepositoryIsRead() {
        RepoSeen seen = RepoSeen.parse("""
                true
                @@followed
                src/app.js
                "caf\\303\\251.txt"
                @@new
                notes.txt
                @@held
                node_modules/
                @@branches
                main
                origin
                origin/fix
                @@origin
                git@github.com:acme/shop.git
                """);
        assertTrue(seen.there());
        assertEquals(List.of("src/app.js", "café.txt", "notes.txt", "node_modules"), seen.files().stream().map(Item::path).toList());
        assertTrue(seen.files().get(3).folder());
        assertEquals(List.of("main", "fix"), seen.branches());
        assertEquals("https://github.com/acme/shop", seen.page());
        assertFalse(RepoSeen.parse("@@followed\n@@new\n").there());
        assertTrue(RepoSeen.forget("/srv/shop", List.of("a b.log", "-x")).contains("--cached --"), "a name is never read as an option");
    }

    @Test
    void theNextWorkflowHasANameOfItsOwn() {
        com.kubo.github.RepoFiles its = new com.kubo.github.RepoFiles(List.of(".gitignore", ".github/workflows/main.yaml"), true);
        assertEquals(".github/workflows/deploy.yml", its.next());
        assertEquals(List.of(".gitignore"), its.others());
        assertTrue(its.has(".gitignore"));
    }
}
