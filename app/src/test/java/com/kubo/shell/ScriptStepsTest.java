package com.kubo.shell;

import com.kubo.shell.ScriptReading.Finding;
import com.kubo.shell.ScriptSteps.Shape;
import com.kubo.shell.ScriptSteps.Step;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The steps of a script, its secrets, a #! that is not on line 1, and what a deploy script starts from. */
class ScriptStepsTest {

    /** Made up, and put together here so no scanner takes the file itself for a leak. */
    private static final String TOKEN = "gh" + "p_" + "Fake0123456789abcdefFAKE0123456789ab";

    private static final String DEPLOY = String.join("\n",
            "",
            "#!/bin/bash",
            "REPO=\"https://github.com/example/shop.git\"",
            "APP=/var/www/shop",
            "",
            "# init",
            "mkdir -p \"$APP\"",
            "cd \"$APP\" || exit 1",
            "",
            "if [ -d .git ]; then",
            "  # update existing",
            "  git fetch origin",
            "  git reset --hard origin/main",
            "else",
            "  # fresh clone",
            "  git clone \"$REPO\" .",
            "fi",
            "",
            "deploy() {",
            "  echo \"deploying\"",
            "}",
            "case \"$1\" in",
            "  start) deploy ;;",
            "  stop)",
            "    echo stop",
            "    ;;",
            "esac",
            "");

    private static String outline(List<Step> steps) {
        return steps.stream().map(step -> "  ".repeat(step.depth()) + step.shape() + " " + step.from() + "-"
                + step.to() + " " + (step.variables().isEmpty() ? step.title() : "sets " + step.variables()))
                .collect(Collectors.joining("\n"));
    }

    @Test
    void aDeployScriptIsCutIntoTheStepsItsAuthorWrote() {
        ScriptReading reading = ScriptReading.read(DEPLOY, "dep.bash");
        List<Step> steps = ScriptSteps.of(DEPLOY, reading);
        assertEquals(String.join("\n",
                "PLAIN 3-4 sets [REPO, APP]",
                "PLAIN 7-8 init",
                "BLOCK 10-17 if [ -d .git ]",
                "  PLAIN 12-13 update existing",
                "BRANCH 14-16 else",
                "  PLAIN 16-16 fresh clone",
                "FUNCTION 19-21 function deploy",
                "  PLAIN 20-20 echo \"deploying\"",
                "BLOCK 22-27 case \"$1\" in",
                "BRANCH 23-23 start)",
                "  PLAIN 23-23 deploy",
                "BRANCH 24-26 stop)",
                "  PLAIN 25-25 echo stop"), outline(steps));
        assertEquals("", steps.get(1).detail());
        assertEquals("else", steps.get(4).title());
        assertEquals("fresh clone", steps.get(5).title());
        assertEquals("if [ -d .git ]", steps.get(2).title());
        assertTrue(steps.get(1).strongest() != null);
    }

    @Test
    void theStepARunIsInIsTheInnermostHoldingItsLine() {
        List<Step> steps = ScriptSteps.of(DEPLOY, ScriptReading.read(DEPLOY, "dep.bash"));
        assertEquals("update existing", steps.get(ScriptSteps.at(steps, 13)).title());
        assertEquals("fresh clone", steps.get(ScriptSteps.at(steps, 16)).title());
        assertEquals("else", steps.get(ScriptSteps.at(steps, 14)).title());
        assertEquals("if [ -d .git ]", steps.get(ScriptSteps.at(steps, 10)).title());
        assertEquals(-1, ScriptSteps.at(steps, 2));
        // The branch not taken does not hold the lines of the one taken.
        assertFalse(steps.get(4).holds(13));
    }

    @Test
    void loopsFunctionsAndOneLinersKeepTheirShape() {
        String text = String.join("\n",
                "#!/bin/bash",
                "function backup {",
                "  for f in /srv/*.db; do",
                "    cp \"$f\" /backups/",
                "  done",
                "}",
                "log() { echo \"$@\"; }",
                "if [ -n \"$1\" ]; then echo given; fi",
                "while read -r line",
                "do",
                "  echo \"$line\"",
                "done < list.txt",
                "cat <<EOF",
                "if this were code",
                "fi",
                "EOF",
                "echo end");
        List<Step> steps = ScriptSteps.of(text, ScriptReading.read(text, "x.sh"));
        assertEquals(String.join("\n",
                "FUNCTION 2-6 function backup",
                "  BLOCK 3-5 for f in /srv/*.db",
                "    PLAIN 4-4 cp \"$f\" /backups/",
                "FUNCTION 7-7 function log",
                "PLAIN 8-8 if [ -n \"$1\" ]; then echo given; fi",
                "BLOCK 9-12 while read -r line",
                "  PLAIN 11-11 echo \"$line\"",
                "PLAIN 13-17 cat <<EOF"), outline(steps));
    }

    @Test
    void stepsNeverShowASecret() {
        String text = "#!/bin/bash\n# clone with " + TOKEN + "\ngit clone https://" + TOKEN
                + "@github.com/example/shop.git\n";
        List<Step> steps = ScriptSteps.of(text, ScriptReading.read(text, "x.sh"));
        assertEquals(1, steps.size());
        assertFalse(steps.get(0).title().contains(TOKEN.substring(4)));
        assertFalse(steps.get(0).detail().contains(TOKEN.substring(4)));
    }

    @Test
    void whatALineSetsIsReadOnlyWhenSettingIsAllItDoes() {
        assertEquals(List.of("A", "B"), ScriptSteps.sets("A=1 B=\"two words\""));
        assertEquals(List.of("PATH"), ScriptSteps.sets("export PATH=\"$HOME/bin:$PATH\""));
        assertEquals(List.of("NOW"), ScriptSteps.sets("NOW=$(date +%F --utc)"));
        assertEquals(List.of("LIST"), ScriptSteps.sets("local -a LIST=(a b c)"));
        assertEquals(List.of("X"), ScriptSteps.sets("X=1 # one"));
        assertNull(ScriptSteps.sets("LANG=C sort file"));
        assertNull(ScriptSteps.sets("echo A=1"));
    }

    // Secrets

    @Test
    void tokensArePutOutOfSightAndTheirKindSaid() {
        String text = "#!/bin/bash\nTOKEN=" + TOKEN + "\ncurl -H \"Authorization: Bearer abcdefghijklmnop1234\" x\n"
                + "mysql --password=hunter2hunter2 db\nKEY=AKIA" + "ABCDEFGHIJKLMNOP\n";
        List<ShellSecrets.Secret> secrets = ShellSecrets.find(text);
        assertEquals(List.of("GitHub token", "bearer token", "password", "AWS key"),
                secrets.stream().map(ShellSecrets.Secret::kind).toList());
        assertEquals(2, secrets.get(0).line());
        String masked = ShellSecrets.mask(text);
        assertEquals(text.length(), masked.length());
        assertFalse(masked.contains(TOKEN.substring(4)));
        assertTrue(masked.contains("TOKEN=ghp_••••"));
        assertFalse(masked.contains("hunter2"));
        assertTrue(masked.contains("Bearer ••••"));
    }

    @Test
    void namesThatOnlySayWhereASecretIsAreNotSecrets() {
        assertTrue(ShellSecrets.find("TOKEN_FILE=/etc/app/token\nPASSWORD_LENGTH=12\n").isEmpty());
        assertTrue(ShellSecrets.find("PASSWORD=\"$1\"\nTOKEN=$(cat /run/secrets/t)\n").isEmpty());
        assertTrue(ShellSecrets.find("git clone https://github.com/example/shop.git\n").isEmpty());
        assertEquals("password in an address",
                ShellSecrets.find("pg_dump postgres://app:s3cretpass@db/shop\n").get(0).kind());
    }

    @Test
    void aSecretIsAFindingOfTheReading() {
        String text = "#!/bin/bash\ngit clone https://" + TOKEN + "@github.com/example/shop.git\n";
        ScriptReading reading = ScriptReading.read(text, "dep.bash");
        assertEquals(1, reading.secrets().size());
        assertTrue(reading.findings().stream().anyMatch(finding -> finding.kind() == Finding.Kind.SECRET
                && finding.line() == 2 && finding.subject().equals("GitHub token")));
    }

    // The #! line

    @Test
    void aShebangAfterABlankLineIsLateNotMissing() {
        ScriptReading reading = ScriptReading.read(DEPLOY, "dep.bash");
        assertTrue(reading.findings().stream().noneMatch(finding -> finding.kind() == Finding.Kind.NO_SHEBANG));
        assertTrue(reading.findings().stream().anyMatch(finding -> finding.kind() == Finding.Kind.SHEBANG_LATE
                && finding.line() == 2));
        assertEquals("bash", reading.interpreter());
        assertEquals("#!/bin/bash\nREPO=1\n", ShellFixes.shebangFirst("\n#!/bin/bash\nREPO=1\n"));
        assertEquals("echo\n#!/bin/bash\n", ShellFixes.shebangFirst("echo\n#!/bin/bash\n"));
        assertTrue(ScriptReading.read("echo hi\n", "x.sh").findings().stream()
                .anyMatch(finding -> finding.kind() == Finding.Kind.NO_SHEBANG));
        assertTrue(ScriptReading.read("#!/bin/sh\necho hi\n", "x.sh").findings().stream()
                .noneMatch(finding -> finding.kind() == Finding.Kind.NO_SHEBANG
                        || finding.kind() == Finding.Kind.SHEBANG_LATE));
    }

    // Where it starts

    @Test
    void pathsBeforeTheFirstCdAreTakenFromTheScriptsFolder() {
        String text = "#!/bin/bash\nmkdir -p logs\ncp app.conf ../shared/\ncd shop\ngit pull\ntouch built.txt\n";
        Map<String, String> paths = ScriptReading.read(text, "dep.bash").startPaths("/home/deploy");
        assertEquals("/home/deploy/app.conf", paths.get("app.conf"));
        assertEquals("/home/deploy/shop", paths.get("shop"));
        assertEquals("/home/shared", paths.get("../shared"), paths.toString());
        assertFalse(paths.containsKey("built.txt"));
        assertEquals("/home/shared", ScriptReading.normal("/home/deploy/../shared"));
        assertEquals("/a/b", ScriptReading.normal("/a/./b"));
        assertEquals("/", ScriptReading.normal("/a/../.."));
    }

    @Test
    void whetherEveryAccountCanWalkToTheFileIsRead() {
        for (String said : new String[]{"yes", "no", "?"}) {
            ScriptCheck.Result result = ScriptCheck.parse(String.join("\n", "@@syntax", "@@status 0", "@@have",
                    "@@paths", "@@mode", "755 deploy", "@@reach", said, "@@cron", "@@units", "@@lint", "@@absent",
                    "@@commands", "@@end"));
            assertEquals(said, result.reach());
        }
        ScriptCheck.Result old = ScriptCheck.parse(String.join("\n", "@@syntax", "@@status 0", "@@have", "@@paths",
                "@@mode", "755 deploy", "@@cron", "@@units", "@@lint", "@@absent", "@@commands", "@@end"));
        assertEquals("", old.reach());
    }
}
