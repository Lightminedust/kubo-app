package com.kubo.github;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class GitHubTest {

    @Test
    void recognizesSshAndHttpsWithoutKeepingCredentials() {
        for (String remote : List.of("git@github.com:owner/repo.git", "https://github.com/owner/repo.git",
                "ssh://git@github.com/owner/repo.git", "https://user:secret@github.com/owner/repo/")) {
            assertEquals("owner/repo", GitHubCommands.repository(remote).orElseThrow());
        }
    }

    @Test
    void rejectsOtherHostsAndMalformedRemotes() {
        for (String remote : List.of("https://github.com.evil.org/a/b", "https://github.com@evil.org/a/b",
                "git@elsewhere:a/b", "https://github.com/a/b/extra", "file:///a/b", "https://github.com/a/..",
                "https://github.com/a/b?token=secret", "https://github.com:8443/a/b", "", "garbage")) {
            assertTrue(GitHubCommands.repository(remote).isEmpty(), remote);
        }
        assertTrue(GitHubCommands.repository(null).isEmpty());
    }

    @Test
    void readsWhatSomebodyTypesOrPastes() {
        for (String typed : List.of("acme/api", " acme/api.git ", "https://github.com/acme/api",
                "github.com/acme/api/tree/main", "https://github.com/acme/api.git", "git@github.com:acme/api.git")) {
            assertEquals("acme/api", GitHubCommands.parseTyped(typed).orElseThrow(), typed);
        }
        for (String typed : List.of("", "acme", "acme/api;rm -rf /", "https://gitlab.com/acme/api", "../x")) {
            assertTrue(GitHubCommands.parseTyped(typed).isEmpty(), typed);
        }
    }

    @Test
    void githubCommandsPinTheHostAndRejectArguments() {
        for (GitHubCommands.View view : GitHubCommands.View.values()) {
            String command = GitHubCommands.list("owner/repo", view);
            assertTrue(command.contains("--repo 'github.com/owner/repo'"));
            assertTrue(command.contains("--limit 30"));
            assertTrue(command.contains("GH_PROMPT_DISABLED=1"));
            assertThrows(IllegalArgumentException.class, () -> GitHubCommands.list("a/b;echo secret", view));
        }
    }

    @Test
    void deployKeyRequestReadsTheKeyFromInputAndChecksItsTitle() {
        List<String> args = GitHubCommands.addDeployKey("acme/api", "kubo production");
        assertEquals(List.of("repo", "deploy-key", "add", "-", "--title", "kubo production", "--repo",
                "github.com/acme/api"), args);
        assertThrows(IllegalArgumentException.class, () -> GitHubCommands.addDeployKey("acme/api", "a\nb"));
        assertThrows(IllegalArgumentException.class, () -> GitHubCommands.addDeployKey("acme/api;x", "kubo"));
    }

    @Test
    void parsesDraftsIssuesRunsAndReleases() {
        var pr = GitHubService.parse("""
                [{"number":12,"title":"Fix échec","state":"OPEN","isDraft":true,"headRefName":"fix",
                  "url":"https://github.com/a/b/pull/12","author":{"login":"Nadia"},"updatedAt":"2026-11-01T10:00:00Z"}]
                """, GitHubCommands.View.PULL_REQUESTS, "a/b").getFirst();
        assertEquals("DRAFT", pr.state());
        assertEquals("Fix échec", pr.title());
        assertEquals("fix", pr.branch());
        assertEquals("Nadia", pr.who());
        assertEquals(Instant.parse("2026-11-01T10:00:00Z"), pr.updated());
        var issue = GitHubService.parse("[{\"number\":2,\"title\":\"Bug\",\"state\":\"OPEN\"}]",
                GitHubCommands.View.ISSUES, "a/b").getFirst();
        assertEquals("2", issue.number());
        assertEquals("", issue.branch());
        assertNull(issue.updated());
        var runs = GitHubService.parse("""
                [{"databaseId":8000000000,"displayTitle":"build","conclusion":"","status":"in_progress",
                  "workflowName":"ci"},
                 {"databaseId":2,"displayTitle":"test","conclusion":"failure","status":"completed"}]
                """, GitHubCommands.View.ACTIONS, "a/b");
        assertEquals("8000000000", runs.getFirst().number());
        assertEquals("in_progress", runs.getFirst().state());
        assertEquals("ci", runs.getFirst().who());
        assertEquals("failure", runs.get(1).state());
        var release = GitHubService.parse("""
                [{"tagName":"v1.2 rc","name":"","isLatest":false,"isDraft":false,"isPrerelease":true,
                  "publishedAt":"2026-10-01T00:00:00Z"}]
                """, GitHubCommands.View.RELEASES, "a/b").getFirst();
        assertEquals("PRERELEASE", release.state());
        assertEquals("v1.2 rc", release.title());
        assertEquals("https://github.com/a/b/releases/tag/v1.2%20rc", release.url());
        assertTrue(GitHubService.parse("[]", GitHubCommands.View.ISSUES, "a/b").isEmpty());
    }

    @Test
    void invalidResponsesAreErrorsNotEmptyLists() {
        for (String json : List.of("not json", "{}", "null", "", "[false]")) {
            assertThrows(IllegalStateException.class,
                    () -> GitHubService.parse(json, GitHubCommands.View.ISSUES, "a/b"));
        }
    }

    @Test
    void accountReadsTheLoginThenOnePageOfRepositories() {
        List<List<String>> sent = new ArrayList<>();
        CommandService commands = new CommandService();
        GitHubService service = new GitHubService((args, input) -> {
            sent.add(args);
            return reply(0, args.contains("user") ? "{\"login\":\"octocat\",\"name\":\"Octo\"}" : """
                    [{"full_name":"team/api","description":null,"private":true,"archived":false,
                      "default_branch":"main","language":"Java","pushed_at":"2026-11-10T08:00:00Z"}]
                    """);
        }, null, commands);
        var page = service.account(2);
        assertEquals("octocat", page.account().login());
        assertFalse(page.hasNext());
        assertEquals("team/api", page.repositories().getFirst().name());
        assertTrue(page.repositories().getFirst().privateRepository());
        assertEquals("", page.repositories().getFirst().description());
        assertEquals(Instant.parse("2026-11-10T08:00:00Z"), page.repositories().getFirst().pushed());
        assertEquals(2, sent.size());
        assertEquals(2, commands.getHistory().size());
    }

    @Test
    void fullPageOffersTheNextOne() {
        String full = IntStream.range(0, 50).mapToObj(i -> "{\"full_name\":\"owner/repo" + i + "\"}")
                .collect(Collectors.joining(",", "[", "]"));
        GitHubService service = new GitHubService((args, input) -> reply(0, args.contains("user")
                ? "{\"login\":\"owner\",\"name\":null}" : args.stream().anyMatch(arg -> arg.contains("page=2"))
                ? "[]" : full), null, new CommandService());
        assertTrue(service.account(1).hasNext());
        assertFalse(service.account(2).hasNext());
    }

    @Test
    void activityAsksThisComputerFirstAndTheServerOnlyWithoutGh() {
        List<String> server = new ArrayList<>();
        GitHubService here = new GitHubService((args, input) -> reply(0, "[{\"number\":7,\"title\":\"Repair\"}]"),
                command -> {
                    server.add(command);
                    return reply(0, "[]");
                }, new CommandService());
        var listing = here.list("team/api", GitHubCommands.View.ISSUES);
        assertEquals(GitHubService.Source.THIS_COMPUTER, listing.source());
        assertEquals("Repair", listing.items().getFirst().title());
        assertTrue(server.isEmpty());

        GitHubService none = new GitHubService((args, input) -> reply(-1, ""), command -> {
            server.add(command);
            return reply(0, "[{\"number\":3,\"title\":\"From the server\"}]");
        }, new CommandService());
        var fallback = none.list("team/api", GitHubCommands.View.ISSUES);
        assertEquals(GitHubService.Source.SERVER, fallback.source());
        assertEquals(1, server.size());
        assertTrue(server.getFirst().contains("--repo 'github.com/team/api'"));
    }

    @Test
    void deployKeyGoesOnInputAndOnlyAPublicKeyIsAccepted() {
        List<byte[]> inputs = new ArrayList<>();
        GitHubService service = new GitHubService((args, input) -> {
            inputs.add(input);
            return reply(0, "");
        }, null, new CommandService());
        String key = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIHk3d9bQ2mF0Wq8rL1cZ7yVtP4sN6eXa2uJ0kR5oG3hD kubo a/b";
        service.addDeployKey("a/b", "kubo prod", key);
        assertEquals(key + "\n", new String(inputs.getFirst(), StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> service.addDeployKey("a/b", "kubo",
                "-----BEGIN OPENSSH PRIVATE KEY-----"));
        assertEquals(1, inputs.size());
        GitHubService taken = new GitHubService((args, input) -> new CommandEntry(Instant.now(), "gh", false, 1,
                "", "HTTP 422: key is already in use", Duration.ZERO), null, new CommandService());
        assertDoesNotThrow(() -> taken.addDeployKey("a/b", "kubo", key));
    }

    @Test
    void signInTroubleNamesThisComputer() {
        GitHubService service = new GitHubService((args, input) -> reply(4, ""), null, new CommandService());
        String message = assertThrows(IllegalStateException.class, () -> service.account(1)).getMessage();
        assertTrue(message.contains("this computer"));
        assertTrue(message.contains("gh auth login"));
        assertThrows(IllegalArgumentException.class, () -> service.account(0));
    }

    private static CommandEntry reply(int code, String json) {
        return new CommandEntry(Instant.now(), "[local] gh", false, code, json, "", Duration.ZERO);
    }
}
