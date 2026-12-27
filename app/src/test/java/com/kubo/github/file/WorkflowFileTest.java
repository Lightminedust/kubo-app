package com.kubo.github.file;

import static org.junit.jupiter.api.Assertions.*;

import com.kubo.docker.Hints;
import com.kubo.github.file.Flaw.What;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class WorkflowFileTest {

    private static final String DEPLOY = """
            name: deploy
            # when it runs
            on:
              push:
                branches: [main]
              pull_request:

            permissions:
              contents: read

            jobs:
              test:
                runs-on: ubuntu-latest
                strategy:
                  matrix:
                    node: [20, 22]
                    os: [a, b]
                steps:
                  - uses: actions/checkout@v7
                  # the tests
                  - name: tests
                    run: |
                      npm ci
                      npm test
              ship:
                needs: test
                runs-on: ubuntu-latest
                steps:
                  - run: ./ship.sh "${{ needs.test.outputs.version }}"
                    env:
                      KEY: ${{ secrets.SHIP_KEY }}
            """;

    private static List<What> flaws(String text) {
        return WorkflowCheck.of(text, Workflow.of(text)).stream().map(Flaw::what).toList();
    }

    private static Flaw flaw(String text, What what) {
        return WorkflowCheck.of(text, Workflow.of(text)).stream().filter(one -> one.what() == what).findFirst().orElseThrow();
    }

    @Test
    void aFileIsKnownByItsPlace() {
        assertEquals(GitKind.WORKFLOW, GitKind.of("/srv/shop/.github/workflows/ci.yaml"));
        assertEquals(GitKind.DEPENDABOT, GitKind.of("/srv/shop/.github/dependabot.yml"));
        assertEquals(GitKind.IGNORE, GitKind.of("/srv/shop/web/.gitignore"));
        assertEquals(GitKind.OWNERS, GitKind.of("/srv/shop/.github/CODEOWNERS"));
        assertEquals(GitKind.SETTINGS, GitKind.of("/srv/shop/.git/config"));
        assertEquals(GitKind.SETTINGS, GitKind.of("/root/.gitconfig"));
        assertEquals(GitKind.MODULES, GitKind.of("/srv/shop/.gitmodules"));
        assertNull(GitKind.of("/srv/shop/workflows/ci.yml"));
        assertNull(GitKind.of("/etc/ssh/config"));
        assertEquals("/srv/shop", GitKind.root("/srv/shop/.github/workflows/ci.yml"));
    }

    @Test
    void whatItDoesIsRead() {
        Workflow flow = Workflow.of(DEPLOY);
        assertEquals(List.of("push", "pull_request"), flow.starts().stream().map(Workflow.Start::event).toList());
        assertEquals(List.of("main"), flow.start("push").only("branches"));
        assertEquals(List.of("test", "ship"), flow.jobs().stream().map(Workflow.Job::key).toList());
        assertEquals(Set.of("SHIP_KEY"), flow.secrets());
        assertTrue(flow.waits("ship", "test"));
        assertFalse(flow.waits("test", "ship"));
        assertEquals(1, flow.turns().get("ship"));
        assertEquals("actions/checkout", flow.job("test").steps().get(0).action());
        assertEquals("v7", flow.job("test").steps().get(0).version());
        assertEquals(List.of(), flaws(DEPLOY));
        assertTrue(Workflow.of("a: [").broken() != null);
        assertEquals(List.of(What.BROKEN), flaws("a: ["));
        assertEquals(List.of(), flaws("# nothing yet\n"));
    }

    @Test
    void whatIsWrongIsFoundAndPutRight() throws Exception {
        String old = """
                on: [push]
                permissions: write-all
                jobs:
                  build:
                    runs-on: ubuntu-20.04
                    steps:
                      - uses: actions/checkout@v7
                      - uses: actions/upload-artifact@v3
                      - run: echo "${{ github.event.pull_request.title }}"
                      - run: echo "::set-output name=tag::v1"
                  send:
                    need: build
                    runs-on: ubuntu-latest
                    steps:
                      - run: ls
                """;
        List<What> all = flaws(old);
        assertTrue(all.containsAll(List.of(What.OLD_RUNNER, What.OLD_ACTION, What.TYPED, What.OLD_OUTPUT, What.UNKNOWN, What.ALL_RIGHTS)),
                all::toString);
        String next = old;
        for (int turn = 0; turn < 12; turn++) {
            Flaw one = WorkflowCheck.of(next, Workflow.of(next)).stream().filter(its -> its.cure() != null).findFirst().orElse(null);
            if (one == null) {
                break;
            }
            String before = next;
            next = one.cure().of(next);
            assertNotEquals(before, next, one.what()::name);
        }
        assertEquals(List.of(), flaws(next), next);
        assertTrue(next.contains("runs-on: ubuntu-latest\n"), next);
        assertTrue(next.contains("needs: build"), next);
        assertTrue(next.contains("tag=v1") && next.contains("GITHUB_OUTPUT"), next);
        assertTrue(next.contains("on: [push]") || next.startsWith("on:"), next);
    }

    @Test
    void aJobThatWaitsForNobodyOrForItselfIsTold() {
        String text = """
                on: push
                jobs:
                  a:
                    needs: b
                    runs-on: ubuntu-latest
                    steps: [{run: ls}]
                  b:
                    needs: a
                    runs-on: ubuntu-latest
                    steps: [{run: ls}]
                  c:
                    needs: d
                    runs-on: ubuntu-latest
                    steps: [{run: ls}]
                """;
        assertTrue(flaws(text).containsAll(List.of(What.NEEDS_ROUND, What.NEEDS_NOBODY)));
        assertTrue(flaws("on:\n  schedule:\n    - cron: '0 26 * * *'\njobs:\n  a:\n    runs-on: x\n    steps: [{run: ls}]\n")
                .contains(What.WRONG_TIME));
        assertEquals("d", flaw(text, What.NEEDS_NOBODY).key());
        assertEquals("", flaw(text, What.NEEDS_NOBODY).said(), "one letter is near any other");
    }

    @Test
    void theKeyOnIsNeverQuoted() throws Exception {
        String more = WorkflowEdit.start(DEPLOY, "workflow_dispatch", true);
        assertTrue(more.contains("\non:\n"), more);
        assertTrue(more.contains("# when it runs"), more);
        assertEquals(3, Workflow.of(more).starts().size());
        assertEquals(DEPLOY, WorkflowEdit.start(more, "workflow_dispatch", false));
        String spread = WorkflowEdit.start("on: [push, pull_request]\njobs: {}\n", "schedule", true);
        assertEquals(List.of("push", "pull_request", "schedule"), Workflow.of(spread).starts().stream().map(Workflow.Start::event).toList());
        assertEquals(List.of("v*"), Workflow.of(WorkflowEdit.only(DEPLOY, "push", "tags", List.of("v*"))).start("push").only("tags"));
    }

    @Test
    void jobsAndStepsAreMoved() throws Exception {
        String named = WorkflowEdit.renameJob(DEPLOY, "test", "check");
        assertEquals(List.of("check"), Workflow.of(named).job("ship").needs());
        assertTrue(named.contains("needs.check.outputs.version"), named);
        String gone = WorkflowEdit.dropJob(DEPLOY, "test");
        assertEquals(1, Workflow.of(gone).jobs().size());
        assertEquals(List.of(), Workflow.of(gone).job("ship").needs());
        String moved = WorkflowEdit.moveStep(DEPLOY, "test", 1, -1);
        assertEquals("tests", Workflow.of(moved).job("test").steps().get(0).name());
        assertTrue(moved.indexOf("# the tests") < moved.indexOf("name: tests"), moved);
        assertTrue(moved.indexOf("name: tests") < moved.indexOf("actions/checkout"), moved);
        assertEquals(DEPLOY, WorkflowEdit.moveStep(moved, "test", 0, 1));
        String more = WorkflowEdit.addStep(DEPLOY, "test", Map.of("uses", "actions/setup-node@v7"), 1);
        assertEquals("actions/setup-node", Workflow.of(more).job("test").steps().get(1).action());
        assertEquals("tests", Workflow.of(more).job("test").steps().get(2).name());
        assertEquals(DEPLOY, WorkflowEdit.dropStep(more, "test", 1));
        assertEquals(3, Workflow.of(WorkflowEdit.addJob(DEPLOY, "docs")).jobs().size());
    }

    @Test
    void severalCommandsStayABlock() throws Exception {
        String next = WorkflowEdit.set(DEPLOY, "npm ci\nnpm run lint\nnpm test\n", "jobs", "test", "steps", 1, "run");
        assertTrue(next.contains("run: |\n"), next);
        assertTrue(next.contains("          npm run lint\n"), next);
        assertEquals("npm ci\nnpm run lint\nnpm test\n", Workflow.of(next).job("test").steps().get(1).run());
    }

    @Test
    void figuresAreWrittenAsFigures() throws Exception {
        String next = WorkflowEdit.set(DEPLOY, "15", "jobs", "test", "timeout-minutes");
        assertTrue(next.contains("timeout-minutes: 15\n"), next);
        next = WorkflowEdit.set(next, "true", "jobs", "test", "steps", 1, "continue-on-error");
        assertTrue(next.contains("continue-on-error: true\n"), next);
        next = WorkflowEdit.set(next, List.of("20", "3.10"), "jobs", "test", "strategy", "matrix", "node");
        assertEquals(List.of("20", "3.10"), Workflow.of(next).job("test").matrix().get("node"));
        assertTrue(next.contains("\"3.10\"") || next.contains("'3.10'"), next);
        next = WorkflowEdit.set(next, "15", "jobs", "test", "name");
        assertTrue(next.contains("name: \"15\""), next);
    }

    @Test
    void theOnesMadeReadyHaveNothingWrong() {
        for (WorkflowMade one : WorkflowMade.all()) {
            assertEquals(List.of(), flaws(one.text()), one.name());
        }
    }

    @Test
    void whatCanBeWrittenIsProposed() {
        List<String> runners = labels("jobs:\n  a:\n    runs-on: ubu", any -> null);
        assertTrue(runners.contains("ubuntu-latest"), runners::toString);
        List<String> keys = labels("jobs:\n  a:\n    ti", any -> null);
        assertTrue(keys.contains("timeout-minutes"), keys::toString);
        List<String> events = labels("on:\n  pu", any -> null);
        assertTrue(events.containsAll(List.of("push", "pull_request")), events::toString);
        List<String> actions = labels("jobs:\n  a:\n    steps:\n      - uses: actions/ch", any -> null);
        assertTrue(actions.stream().anyMatch(one -> one.startsWith("actions/checkout")), actions::toString);
        List<String> secrets = labels(DEPLOY + "      - run: ${{ secrets.", any -> null);
        assertTrue(secrets.stream().anyMatch(one -> one.contains("SHIP_KEY")), secrets::toString);
    }

    private static List<String> labels(String text, java.util.function.Function<String, List<String>> tags) {
        Hints.Ask ask = ActionsHints.workflow(text, text.length(), Workflow.of(text), tags);
        return ask == null ? List.of() : ask.hints().stream().map(Hints.Hint::label).toList();
    }

    @Test
    void theVersionsPeopleFollowComeFirst() {
        String said = "0043abc refs/tags/v4.1.0\n003fabc refs/tags/v4\n003fabc refs/tags/v10\n003fabc refs/tags/v4.2.0^{}\n003fabc refs/tags/beta\n"
                + "003fabc refs/tags/v9\n003fabc refs/heads/v11\n";
        assertEquals(List.of("v10", "v9", "v4", "v4.2.0", "v4.1.0"), ActionTags.sorted(said));
        assertThrows(java.io.IOException.class, () -> ActionTags.of("./local"));
        assertThrows(java.io.IOException.class, () -> ActionTags.of("a/b?x=1"));
    }
}
