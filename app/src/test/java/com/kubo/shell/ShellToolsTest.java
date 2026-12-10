package com.kubo.shell;

import com.kubo.shell.ShellCompletion.Ask;
import com.kubo.shell.ShellCompletion.Context;
import com.kubo.shell.ShellCompletion.Item;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShellToolsTest {

    // Recipes

    @Test
    void aRecipeQuotesWhatIsTyped() {
        ShellRecipes.Recipe older = ShellRecipes.find("older", "bash", "clean.sh");
        String text = older.text(Map.of("folder", "/srv/my logs", "pattern", "*.log", "days", "30"));
        assertEquals("find \"/srv/my logs\" -type f -name '*.log' -mtime +30 -delete\n", text);
        // A number that is not one falls back to the default.
        assertTrue(older.text(Map.of("days", "1; rm -rf /")).contains("-mtime +14 "));
    }

    @Test
    void aHomePathAndAVariableStayReadableByTheShell() {
        ShellRecipes.Recipe each = ShellRecipes.find("each", "bash", "x.sh");
        assertEquals("for f in \"$HOME/logs\"/*.log; do\n  [ -e \"$f\" ] || continue\n  echo \"$f\"\ndone\n",
                each.text(Map.of("folder", "~/logs", "pattern", "*.log")));
        assertTrue(ShellRecipes.find("lock", "bash", "x.sh").text(Map.of("lock", "$TMPDIR/x.lock"))
                .startsWith("exec 9>\"$TMPDIR/x.lock\""));
        assertEquals("\"a\\\"b \\$5\"", ShellRecipes.dq("a\"b $5"));
        assertEquals("\"$HOME/x\"", ShellRecipes.dq("$HOME/x"));
    }

    @Test
    void strictModeFollowsTheShell() {
        assertEquals("set -euo pipefail\n", ShellRecipes.find("strict", "bash", "x.sh").text());
        assertEquals("set -eu\n", ShellRecipes.find("strict", "sh", "x.sh").text());
    }

    @Test
    void topBlocksGoUnderTheFirstLineAndTheSettings() {
        String text = "#!/bin/bash\n# Nightly backup\nset -eu\n\ntar -czf /x.tgz /srv\n";
        ShellRecipes.Recipe lock = ShellRecipes.find("lock", "bash", "backup.sh");
        int at = ShellRecipes.placeOf(lock, text, text.length());
        assertEquals(text.indexOf("\ntar") , at);
        String done = ShellRecipes.insert(text, at, lock.text());
        assertTrue(done.startsWith("#!/bin/bash\n# Nightly backup\nset -eu\nexec 9>\"/tmp/backup.lock\"\n"), done);
        assertTrue(done.endsWith("\ntar -czf /x.tgz /srv\n"));
    }

    @Test
    void workBlocksGoUnderTheCaretLineIndentedLikeIt() {
        String text = "if true; then\n  echo a\nfi\n";
        ShellRecipes.Recipe logger = ShellRecipes.find("logger", "bash", "job.sh");
        int caret = text.indexOf("echo a") + 3;
        int at = ShellRecipes.placeOf(logger, text, caret);
        String done = ShellRecipes.insert(text, at, logger.text());
        assertEquals("if true; then\n  echo a\nlogger -t \"job\" \"done\"\nfi\n", done);
        String empty = "if true; then\n  \nfi\n";
        int blank = ShellRecipes.placeOf(logger, empty, empty.indexOf("  \n") + 2);
        assertEquals("if true; then\n  logger -t \"job\" \"done\"\n  \nfi\n", ShellRecipes.insert(empty, blank,
                logger.text()));
    }

    @Test
    void everyRecipeBuildsWithItsDefaults() {
        for (ShellRecipes.Recipe recipe : ShellRecipes.all("bash", "nightly.sh")) {
            String text = recipe.text();
            assertFalse(text.isBlank(), recipe.id());
            assertTrue(text.endsWith("\n"), recipe.id());
            assertTrue(ScriptReading.read("#!/bin/bash\n" + text, "x.sh").findings().stream()
                    .noneMatch(finding -> finding.kind() == ScriptReading.Finding.Kind.RM_UNQUOTED
                            || finding.kind() == ScriptReading.Finding.Kind.RM_EMPTY), recipe.id());
        }
    }

    // Fixes

    @Test
    void fixesChangeOnlyWhatIsWrong() {
        assertEquals("a\nb\n", ShellFixes.toLf("a\r\nb\r\n"));
        assertEquals("#!/usr/bin/env bash\necho hi\n", ShellFixes.withShebang("echo hi\n", "bash"));
        assertEquals("#!/bin/sh\nset -eu\necho hi\n", ShellFixes.withStrictMode("#!/bin/sh\necho hi\n", "sh"));
        assertEquals("#!/bin/sh\nset -e\n", ShellFixes.withStrictMode("#!/bin/sh\nset -e\n", "sh"));
        assertEquals("rm -rf \"$BUILD\"/ \"$OUT\"", ShellFixes.quoted("rm -rf $BUILD/ \"$OUT\"", "$BUILD").orElseThrow());
        assertEquals("rm -f \"$DEST\"/old/*", ShellFixes.quoted("rm -f $DEST/old/*", "$DEST").orElseThrow(),
                "the glob stays outside the quotes, or rm would look for a file named *");
        assertEquals("rm -rf ~/\"${TMP}\"/{a,b} \"$TMPDIR\"", ShellFixes.quoted("rm -rf ~/${TMP}/{a,b} \"$TMPDIR\"",
                "$TMP").orElseThrow());
        assertEquals("rm -f \"${DEST:-/srv}\"/x \\$DEST", ShellFixes.quoted("rm -f ${DEST:-/srv}/x \\$DEST", "$DEST")
                .orElseThrow());
        assertTrue(ScriptReading.read("#!/bin/bash\nDEST=/srv/b\nrm -f \"$DEST\"/old/*\n", "x.sh").findings()
                .stream().noneMatch(finding -> finding.line() == 3), "once quoted, the finding is gone");
        assertTrue(ShellFixes.quoted("rm -rf \"$BUILD\"", "$BUILD").isEmpty());
        assertEquals("rm -rf \"${OUT:?}/cache\"", ShellFixes.guarded("rm -rf \"$OUT/cache\"", "$OUT").orElseThrow());
        assertEquals("rm -rf \"${OUT:?}\"", ShellFixes.guarded("rm -rf \"${OUT}\"", "$OUT").orElseThrow());
        assertEquals("  cd /srv/app || exit 1  # the app", ShellFixes.cdChecked("  cd /srv/app # the app").orElseThrow());
        assertTrue(ShellFixes.cdChecked("cd /x && make").isEmpty());
        assertEquals("a\nB\r\nc", ShellFixes.withLine("a\nb\r\nc", 2, "B"));
        assertEquals("b", ShellFixes.line("a\nb\r\nc", 2));
    }

    // Check

    @Test
    void theCheckCommandQuotesEverythingItSends() {
        String command = ScriptCheck.command("/srv/it's.sh", "bash", List.of("tar", "rm;x", "jq"),
                List.of("/srv/a b", "/etc/x"));
        assertTrue(command.contains(" 'tar' 'jq';"), command);
        assertFalse(command.contains("rm;x"));
        assertTrue(command.contains("'/srv/a b' '/etc/x'"));
        assertTrue(command.contains("'/srv/it'\\''s.sh'"));
        assertFalse(command.contains("PIPESTATUS"));
    }

    @Test
    void theCheckAnswerIsRead() {
        String output = String.join("\n",
                "@@syntax",
                "@@status 2",
                "/tmp/tmp.Ab12: line 7: syntax error near unexpected token `fi'",
                "@@have", "tar", "rsync",
                "@@paths", "d /srv/backups", "- /srv/nothing", "f /etc/app.conf", "? /root/secret",
                "@@mode", "755 alex",
                "@@cron", "crontab: 0 3 * * * /home/alex/backup.sh >> /var/log/backup.log 2>&1",
                "@@units",
                "@@lint",
                "/tmp/tmp.Ab12:4:9: warning: Double quote to prevent globbing and word splitting. [SC2086]",
                "@@commands", "tar", "rsync", "zstd",
                "@@end");
        ScriptCheck.Result result = ScriptCheck.parse(output);
        assertTrue(result.syntaxRead());
        assertEquals(1, result.syntax().size());
        assertEquals(7, result.syntax().get(0).line());
        assertEquals("syntax error near unexpected token `fi'", result.syntax().get(0).message());
        assertEquals(Set.of("tar", "rsync"), result.have());
        assertEquals("-", result.paths().get("/srv/nothing"));
        assertEquals("?", result.paths().get("/root/secret"));
        assertTrue(result.executable());
        assertEquals(1, result.cron().size());
        assertTrue(result.shellcheck());
        assertEquals("SC2086", result.lint().get(0).code());
        assertEquals(4, result.lint().get(0).line());
        assertTrue(result.commands().contains("zstd"));
    }

    @Test
    void dashSyntaxErrorsAndAMissingShellcheckAreRead() {
        ScriptCheck.Result result = ScriptCheck.parse(String.join("\n", "@@syntax", "@@status 2",
                "/tmp/tmp.x: 5: Syntax error: \"fi\" unexpected", "@@have", "@@paths", "@@mode", "644 root",
                "@@cron", "@@units", "@@lint", "@@absent", "@@commands", "@@end"));
        assertEquals(5, result.syntax().get(0).line());
        assertFalse(result.shellcheck());
        assertFalse(result.executable());
    }

    // Completion

    private static List<String> labels(List<Item> items) {
        return items.stream().map(Item::label).toList();
    }

    @Test
    void theStartOfACommandProposesCommands() {
        String text = "#!/bin/bash\nbackup() { :; }\nsys";
        Ask ask = ShellCompletion.at(text, text.length());
        assertEquals(Context.COMMAND, ask.context());
        assertEquals("sys", ask.prefix());
        assertTrue(labels(ShellCompletion.items(ask, null, List.of("systemd-run"))).containsAll(
                List.of("systemctl", "systemd-run")));
        String calls = "#!/bin/bash\nbackup() { :; }\nba";
        ScriptReading reading = ScriptReading.read(calls, "x.sh");
        List<Item> items = ShellCompletion.items(ShellCompletion.at(calls, calls.length()), reading, List.of());
        assertEquals("backup", items.get(0).label());
        assertEquals(ShellCompletion.ItemKind.FUNCTION, items.get(0).type());
    }

    @Test
    void aCommandsOptionsAndVerbsComeAfterIt() {
        String text = "sudo rm -";
        Ask ask = ShellCompletion.at(text, text.length());
        assertEquals(Context.OPTION, ask.context());
        assertEquals("rm", ask.command());
        assertTrue(labels(ShellCompletion.items(ask, null, List.of())).contains("-r"));
        String verbs = "systemctl re";
        Ask verb = ShellCompletion.at(verbs, verbs.length());
        assertEquals(Context.WORD, verb.context());
        assertEquals(List.of("restart", "reload"), labels(ShellCompletion.items(verb, null, List.of())));
        String after = "ls | gr";
        assertEquals(Context.COMMAND, ShellCompletion.at(after, after.length()).context());
        String inside = "N=$(da";
        assertEquals(Context.COMMAND, ShellCompletion.at(inside, inside.length()).context());
    }

    @Test
    void variablesComeFromTheScript() {
        String text = "#!/bin/bash\nDEST=/srv/backups\necho \"$DE";
        ScriptReading reading = ScriptReading.read(text, "x.sh");
        Ask ask = ShellCompletion.at(text, text.length());
        assertEquals(Context.VARIABLE, ask.context());
        List<Item> items = ShellCompletion.items(ask, reading, List.of());
        assertEquals("$DEST", items.get(0).insert());
        assertEquals("/srv/backups", items.get(0).hint());
        String braced = "echo ${HO";
        assertEquals("${HOME}", ShellCompletion.items(ShellCompletion.at(braced, braced.length()), null, List.of())
                .get(0).insert());
    }

    @Test
    void pathsAreListedFromTheirFolder() {
        String text = "tar -czf /srv/back";
        Ask ask = ShellCompletion.at(text, text.length());
        assertEquals(Context.PATH, ask.context());
        assertEquals("/srv/", ask.folder());
        assertEquals("back", ask.prefix());
        assertEquals(text.length() - 4, ask.from());
        List<Item> items = ShellCompletion.paths(ask, List.of("backups", "www"), List.of("backup.sh", ".hidden"));
        assertEquals(List.of("backups/", "backup.sh"), labels(items));
        ScriptReading reading = ScriptReading.read("DEST=/srv/backups\n", "x.sh");
        assertEquals("/srv/backups/daily/", ShellCompletion.folderToList("$DEST/daily/", "/home/alex", "/srv",
                reading));
        assertEquals("/home/alex/logs/", ShellCompletion.folderToList("~/logs/", "/home/alex", "/srv", null));
        assertEquals("/srv/./", ShellCompletion.folderToList("./", "/home/alex", "/srv", null));
        assertEquals(Context.NONE, ShellCompletion.at("echo hi # a com", 15).context());
    }

    @Test
    void everyHintIsAWordToTranslate() {
        for (String hint : ShellCompletion.hints()) {
            assertFalse(hint.isBlank());
        }
    }
}
