package com.kubo.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ServerConnection;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * GitHub itself: the account signed in with gh on this computer, a repository's pull requests, issues, workflow runs
 * and releases, and the deploy keys a server pulls with.
 *
 * <p>gh on this computer is asked first: that is where people are signed in, and Kubo never copies the login. gh on
 * the server answers the activity tabs when this computer has none. Methods block: call them off the UI thread.
 */
public final class GitHubService {

    public record Account(String login, String name) {
    }

    public record Repository(String name, String description, boolean privateRepository, boolean archived,
                             String branch, String language, Instant pushed) {
    }

    public record Page(Account account, List<Repository> repositories, int number, boolean hasNext) {
    }

    /**
     * One pull request, issue, workflow run or release.
     *
     * @param who the author, or the workflow for a run
     */
    public record Item(String number, String title, String state, String branch, String url, String who,
                       Instant updated) {
    }

    /** What a clone needs to know before it starts. */
    public record About(String name, boolean privateRepository, String branch, String description) {
    }

    /** Views or clones over two weeks: the total, the people, and the count of each day. */
    public record Traffic(int count, int uniques, List<Integer> days) {
    }

    /**
     * What GitHub counts about a repository.
     *
     * @param languages bytes of code per language, largest first
     * @param views     null when GitHub would not say: only those who may push see it
     */
    public record Stats(String name, int stars, int forks, int watchers, int openIssues, long sizeKb, String license,
                        List<String> topics, String visibility, Instant created, Instant pushed, String homepage,
                        String parent, boolean archived, java.util.LinkedHashMap<String, Long> languages,
                        int contributors, Traffic views, Traffic clones, Source source) {
    }

    /** Which gh answered, so the screen can say where the reading came from. */
    public enum Source { THIS_COMPUTER, SERVER }

    public record Listing(List<Item> items, Source source) {
    }

    private final BiFunction<List<String>, byte[], CommandEntry> local;
    private final Function<String, CommandEntry> server;
    private final CommandService commands;

    public GitHubService(ServerConnection connection, CommandService commands) {
        this(LocalGitHubCli::execute, connection == null ? null
                : command -> connection.exec(command, (byte[]) null, Duration.ofSeconds(30)), commands);
    }

    GitHubService(BiFunction<List<String>, byte[], CommandEntry> local, Function<String, CommandEntry> server,
                  CommandService commands) {
        this.local = local;
        this.server = server;
        this.commands = commands;
    }

    /** True when gh on this computer is installed and signed in to github.com. */
    public boolean signedIn() {
        CommandEntry entry = local(GitHubCommands.status(), null);
        return entry.success();
    }

    /** One page of the repositories this computer's login can reach, most recently pushed first. */
    public Page account(int page) {
        List<String> request = GitHubCommands.repositories(page);
        CommandEntry who = local(GitHubCommands.account(), null);
        if (!who.success() && server != null) {
            // Nobody on this computer: whoever the server is signed in as.
            CommandEntry there = remote(GitHubCommands.account());
            CommandEntry its = there.success() ? remote(request) : there;
            if (its.success()) {
                List<Repository> repositories = parseRepositories(its.output());
                return new Page(parseAccount(there.output()), repositories, page, repositories.size() == GitHubCommands.PAGE_SIZE);
            }
        }
        Account account = parseAccount(require(who));
        List<Repository> repositories = parseRepositories(require(local(request, null)));
        return new Page(account, repositories, page, repositories.size() == GitHubCommands.PAGE_SIZE);
    }

    /** Whether a repository is private, and its default branch. */
    public About about(String repository) {
        CommandEntry entry = local(GitHubCommands.about(repository), null);
        CommandEntry there = entry.success() || server == null ? entry : remote(GitHubCommands.about(repository));
        String json = require(there.success() ? there : entry);
        try {
            JsonNode node = new ObjectMapper().readTree(json);
            String name = node.path("full_name").asText("");
            if (!GitHubCommands.validRepository(name)) {
                throw new IOException("No repository name");
            }
            return new About(name, node.path("private").asBoolean(), node.path("default_branch").asText(""),
                    node.path("description").asText(""));
        } catch (IOException exception) {
            throw unreadable(exception);
        }
    }

    /** The activity of a repository, from this computer's gh or, when it has none, from the server's. */
    public Listing list(String repository, GitHubCommands.View view) {
        CommandEntry entry = local(GitHubCommands.listArguments(repository, view), null);
        if (!entry.ran() && server != null) {
            CommandEntry remote = server.apply(GitHubCommands.list(repository, view));
            commands.add(remote, CommandService.Origin.GITHUB);
            if (remote.success()) {
                return new Listing(parse(remote.output(), view, repository), Source.SERVER);
            }
            throw new IllegalStateException(remote.ran()
                    ? com.kubo.i18n.Words.t("gh not installed or not signed in")
                    : com.kubo.i18n.Words.t("the server did not answer"));
        }
        return new Listing(parse(require(entry), view, repository), Source.THIS_COMPUTER);
    }

    /**
     * A repository's numbers, from this computer's gh or, when it has none, from the server's. Languages,
     * contributors and traffic are asked after; any of them may be missing without the rest failing.
     */
    public Stats stats(String repository) {
        Source source = Source.THIS_COMPUTER;
        CommandEntry entry = local(GitHubCommands.stats(repository), null);
        if (!entry.ran() && server != null) {
            source = Source.SERVER;
            entry = remote(GitHubCommands.stats(repository));
            if (!entry.success()) {
                throw new IllegalStateException(entry.ran() ? com.kubo.i18n.Words.t("gh not installed or not signed in")
                        : com.kubo.i18n.Words.t("the server did not answer"));
            }
        }
        String json = require(entry);
        Source from = source;
        java.util.function.Function<List<String>, CommandEntry> ask = arguments -> from == Source.SERVER
                ? remote(arguments) : local(arguments, null);
        try {
            ObjectMapper mapper = new ObjectMapper();
            JsonNode node = mapper.readTree(json);
            java.util.LinkedHashMap<String, Long> languages = new java.util.LinkedHashMap<>();
            CommandEntry spoken = ask.apply(GitHubCommands.languages(repository));
            if (spoken.success()) {
                JsonNode all = mapper.readTree(spoken.output());
                List<Map.Entry<String, Long>> sorted = new ArrayList<>();
                all.properties().forEach(field -> sorted.add(Map.entry(field.getKey(), field.getValue().asLong())));
                sorted.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
                sorted.forEach(one -> languages.put(one.getKey(), one.getValue()));
            }
            int contributors = -1;
            CommandEntry people = ask.apply(GitHubCommands.contributors(repository));
            if (people.success()) {
                try {
                    contributors = Integer.parseInt(people.output().strip());
                } catch (NumberFormatException notCounted) {
                    contributors = -1;
                }
            }
            Traffic views = null;
            Traffic clones = null;
            if (node.path("push").asBoolean(false)) {
                views = traffic(ask.apply(GitHubCommands.traffic(repository, "views")), mapper);
                clones = traffic(ask.apply(GitHubCommands.traffic(repository, "clones")), mapper);
            }
            List<String> topics = new ArrayList<>();
            node.path("topics").forEach(topic -> topics.add(topic.asText()));
            return new Stats(repository, node.path("stars").asInt(), node.path("forks").asInt(),
                    node.path("watchers").asInt(), node.path("issues").asInt(), node.path("size").asLong(),
                    node.path("license").asText(""), List.copyOf(topics), node.path("visibility").asText(""),
                    instant(node.path("created").asText("")), instant(node.path("pushed").asText("")),
                    node.path("homepage").asText(""), node.path("parent").asText(""),
                    node.path("archived").asBoolean(), languages, contributors, views, clones, source);
        } catch (IOException exception) {
            throw unreadable(exception);
        }
    }

    private static Traffic traffic(CommandEntry entry, ObjectMapper mapper) throws IOException {
        if (!entry.success()) {
            return null;
        }
        JsonNode node = mapper.readTree(entry.output());
        List<Integer> days = new ArrayList<>();
        node.path("days").forEach(day -> days.add(day.asInt()));
        return new Traffic(node.path("count").asInt(), node.path("uniques").asInt(), List.copyOf(days));
    }

    private CommandEntry remote(List<String> arguments) {
        if (server == null) {
            return new CommandEntry(Instant.now(), "gh", false, -1, "", "no server", Duration.ZERO);
        }
        CommandEntry entry = server.apply(GitHubCommands.onServer(arguments));
        commands.add(entry, CommandService.Origin.GITHUB);
        return entry;
    }

    /**
     * Gives a repository a read-only deploy key.
     *
     * @param publicKey the public half, as ssh-keygen wrote it: never the private one
     */
    public void addDeployKey(String repository, String title, String publicKey) {
        if (publicKey == null || !publicKey.strip().matches("ssh-ed25519 [A-Za-z0-9+/=]{40,120}( [^\\n]{0,120})?")) {
            throw new IllegalArgumentException("That is not a public key Kubo made.");
        }
        CommandEntry entry = local(GitHubCommands.addDeployKey(repository, title),
                (publicKey.strip() + "\n").getBytes(StandardCharsets.UTF_8));
        if (!entry.success()) {
            String trouble = entry.error() + "\n" + entry.output();
            if (trouble.contains("key is already in use")) {
                return;
            }
            throw new IllegalStateException(!entry.ran() ? "gh not installed"
                    : trouble.isBlank() ? "github refused the key (exit " + entry.exitCode() + ")" : firstLine(trouble));
        }
    }

    private CommandEntry local(List<String> arguments, byte[] input) {
        if (Thread.currentThread().isInterrupted()) {
            throw new IllegalStateException("Reading cancelled.");
        }
        CommandEntry entry = local.apply(arguments, input);
        commands.add(entry, CommandService.Origin.GITHUB);
        return entry;
    }

    private static String require(CommandEntry entry) {
        if (!entry.success()) {
            if (!entry.ran()) {
                throw new IllegalStateException(entry.error().isBlank() ? com.kubo.i18n.Words.t("{0} did not answer", "gh")
                        : entry.error());
            }
            throw new IllegalStateException(com.kubo.i18n.Words.t("gh auth login needed (exit {0})", entry.exitCode()));
        }
        return entry.output();
    }

    static Account parseAccount(String json) {
        try {
            JsonNode node = new ObjectMapper().readTree(json);
            if (node == null || !node.isObject()
                    || !node.path("login").asText("").matches("[A-Za-z0-9][A-Za-z0-9-]*")) {
                throw new IOException("Missing account login");
            }
            return new Account(node.path("login").asText(), node.path("name").asText(""));
        } catch (IOException exception) {
            throw unreadable(exception);
        }
    }

    static List<Repository> parseRepositories(String json) {
        try {
            JsonNode root = new ObjectMapper().readTree(json);
            if (root == null || !root.isArray()) {
                throw new IOException("Expected repository list");
            }
            List<Repository> repositories = new ArrayList<>();
            for (JsonNode node : root) {
                String name = node.path("full_name").asText("");
                if (!GitHubCommands.validRepository(name)) {
                    throw new IOException("Invalid repository name");
                }
                repositories.add(new Repository(name, node.path("description").asText(""),
                        node.path("private").asBoolean(), node.path("archived").asBoolean(),
                        node.path("default_branch").asText(""), node.path("language").asText(""),
                        instant(node.path("pushed_at").asText(""))));
            }
            return List.copyOf(repositories);
        } catch (IOException exception) {
            throw unreadable(exception);
        }
    }

    static List<Item> parse(String json, GitHubCommands.View view, String repository) {
        try {
            JsonNode root = new ObjectMapper().readTree(json);
            if (root == null || !root.isArray()) {
                throw new IOException("Expected a list");
            }
            List<Item> items = new ArrayList<>();
            for (JsonNode node : root) {
                if (!node.isObject()) {
                    throw new IOException("Expected an item");
                }
                items.add(switch (view) {
                    case ACTIONS -> {
                        String state = node.path("conclusion").asText("");
                        yield new Item(node.path("databaseId").asText(""), node.path("displayTitle").asText(""),
                                state.isEmpty() ? node.path("status").asText("") : state,
                                node.path("headBranch").asText(""), node.path("url").asText(""),
                                node.path("workflowName").asText(""), instant(node.path("updatedAt").asText("")));
                    }
                    case RELEASES -> {
                        String tag = node.path("tagName").asText("");
                        String state = node.path("isDraft").asBoolean() ? "DRAFT"
                                : node.path("isPrerelease").asBoolean() ? "PRERELEASE"
                                : node.path("isLatest").asBoolean() ? "LATEST" : "RELEASE";
                        String title = node.path("name").asText("");
                        yield new Item(tag, title.isBlank() ? tag : title, state, "",
                                "https://github.com/" + repository + "/releases/tag/"
                                        + URLEncoder.encode(tag, StandardCharsets.UTF_8).replace("+", "%20"),
                                "", instant(node.path("publishedAt").asText("")));
                    }
                    default -> new Item(node.path("number").asText(""), node.path("title").asText(""),
                            node.path("isDraft").asBoolean() ? "DRAFT" : node.path("state").asText(""),
                            node.path("headRefName").asText(""), node.path("url").asText(""),
                            node.path("author").path("login").asText(""),
                            instant(node.path("updatedAt").asText("")));
                });
            }
            return List.copyOf(items);
        } catch (IOException exception) {
            throw new IllegalStateException(com.kubo.i18n.Words.t("unreadable answer from {0}", "gh"), exception);
        }
    }

    private static Instant instant(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException exception) {
            return null;
        }
    }

    private static String firstLine(String text) {
        String line = text.strip().split("\\R", 2)[0];
        return line.length() > 200 ? line.substring(0, 200) : line;
    }

    private static IllegalStateException unreadable(IOException exception) {
        return new IllegalStateException(com.kubo.i18n.Words.t("unreadable answer from {0}", "gh"), exception);
    }
}
