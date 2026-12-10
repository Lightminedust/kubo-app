package com.kubo.github;

import com.kubo.files.ShellQuote;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Requests to GitHub through the gh command line, and reading a GitHub repository out of a git remote.
 *
 * <p>The repository is always written fully qualified, github.com/owner/name, so a GH_HOST set somewhere can never
 * send a request to another host. Every argument before it is a constant.
 */
public final class GitHubCommands {

    private GitHubCommands() {
    }

    /** What the activity tab can show of one repository. */
    public enum View { PULL_REQUESTS, ISSUES, ACTIONS, RELEASES }

    public static final int PAGE_SIZE = 50;

    /** Accept only github.com remotes; credentials never become part of a displayed link or command. */
    public static Optional<String> repository(String remote) {
        if (remote == null) {
            return Optional.empty();
        }
        String value = remote.strip();
        String name;
        if (value.startsWith("git@github.com:")) {
            name = value.substring("git@github.com:".length());
        } else {
            try {
                URI uri = URI.create(value);
                if (!("https".equals(uri.getScheme()) || "ssh".equals(uri.getScheme()))
                        || !"github.com".equalsIgnoreCase(uri.getHost())
                        || uri.getQuery() != null || uri.getFragment() != null
                        || uri.getPort() != -1) {
                    return Optional.empty();
                }
                name = uri.getPath().replaceFirst("^/", "");
            } catch (IllegalArgumentException exception) {
                return Optional.empty();
            }
        }
        name = name.replaceFirst("/$", "").replaceFirst("\\.git$", "");
        return validRepository(name) ? Optional.of(name) : Optional.empty();
    }

    /** owner/name, the way GitHub allows them. */
    public static boolean validRepository(String name) {
        return name != null && name.length() <= 140 && name.matches("[A-Za-z0-9][A-Za-z0-9-]*/[A-Za-z0-9_.-]+")
                && !name.endsWith("/.") && !name.endsWith("/..");
    }

    /**
     * Reads owner/name out of what somebody typed or pasted: owner/name itself, or a github.com link to it.
     */
    public static Optional<String> parseTyped(String typed) {
        if (typed == null) {
            return Optional.empty();
        }
        String value = typed.strip();
        if (validRepository(value.replaceFirst("\\.git$", ""))) {
            return Optional.of(value.replaceFirst("\\.git$", ""));
        }
        if (value.startsWith("github.com/")) {
            value = "https://" + value;
        }
        if (value.startsWith("https://github.com/")) {
            String[] parts = value.substring("https://github.com/".length()).split("[/?#]");
            if (parts.length >= 2) {
                String name = parts[0] + "/" + parts[1].replaceFirst("\\.git$", "");
                return validRepository(name) ? Optional.of(name) : Optional.empty();
            }
        }
        return repository(value);
    }

    static String requireRepository(String name) {
        if (!validRepository(name)) {
            throw new IllegalArgumentException("Not a GitHub repository: " + name);
        }
        return name;
    }

    /** The same request for gh on the server, through a shell: the repository is the only value and is quoted. */
    public static String list(String repository, View view) {
        List<String> args = listArguments(repository, view);
        return "GH_PROMPT_DISABLED=1 GH_PAGER=cat NO_COLOR=1 gh "
                + String.join(" ", args.subList(0, args.size() - 1)) + " " + ShellQuote.quote(args.getLast());
    }

    /** Arguments for a local process: no shell and no shell quoting. */
    public static List<String> listArguments(String repository, View view) {
        requireRepository(repository);
        List<String> command = switch (view) {
            case PULL_REQUESTS -> List.of("pr", "list", "--state", "open", "--json",
                    "number,title,state,isDraft,headRefName,url,author,updatedAt");
            case ISSUES -> List.of("issue", "list", "--state", "open", "--json",
                    "number,title,state,url,author,updatedAt");
            case ACTIONS -> List.of("run", "list", "--json",
                    "databaseId,displayTitle,status,conclusion,headBranch,url,workflowName,updatedAt");
            case RELEASES -> List.of("release", "list", "--json",
                    "tagName,name,isLatest,isDraft,isPrerelease,publishedAt");
        };
        List<String> args = new ArrayList<>(command);
        args.addAll(List.of("--limit", "30", "--repo", "github.com/" + repository));
        return List.copyOf(args);
    }

    public static List<String> account() {
        return List.of("api", "--hostname", "github.com", "--method", "GET", "user", "--jq", "{login,name}");
    }

    public static List<String> repositories(int page) {
        if (page < 1) {
            throw new IllegalArgumentException("Invalid repository page.");
        }
        return List.of("api", "--hostname", "github.com", "--method", "GET",
                "user/repos?affiliation=owner,collaborator,organization_member&sort=pushed&direction=desc&per_page="
                        + PAGE_SIZE + "&page=" + page, "--jq",
                "map({full_name,description,private,archived,default_branch,language,pushed_at})");
    }

    /** Whether a repository is private and its default branch, so a clone knows whether it needs a key. */
    public static List<String> about(String repository) {
        requireRepository(repository);
        return List.of("api", "--hostname", "github.com", "--method", "GET", "repos/" + repository, "--jq",
                "{full_name,private,default_branch,description}");
    }

    /**
     * Gives GitHub a deploy key for one repository, the public half read from standard input.
     *
     * @param title what GitHub lists it as, checked to plain words
     */
    public static List<String> addDeployKey(String repository, String title) {
        requireRepository(repository);
        if (title == null || !title.matches("[A-Za-z0-9 ._@:-]{1,80}")) {
            throw new IllegalArgumentException("Not a key title: " + title);
        }
        return List.of("repo", "deploy-key", "add", "-", "--title", title, "--repo", "github.com/" + repository);
    }

    /** A repository's numbers: stars, forks, watchers, issues, its licence, topics and dates. */
    public static List<String> stats(String repository) {
        requireRepository(repository);
        return List.of("api", "--hostname", "github.com", "--method", "GET", "repos/" + repository, "--jq",
                "{stars:.stargazers_count,forks:.forks_count,watchers:.subscribers_count,issues:.open_issues_count,"
                        + "size:.size,license:(.license.spdx_id // \"\"),topics:(.topics // []),"
                        + "visibility:(.visibility // \"\"),created:.created_at,pushed:.pushed_at,"
                        + "homepage:(.homepage // \"\"),parent:(.parent.full_name // \"\"),archived:.archived,"
                        + "push:(.permissions.push // false)}");
    }

    /** Bytes of code per language, as GitHub counts them. */
    public static List<String> languages(String repository) {
        requireRepository(repository);
        return List.of("api", "--hostname", "github.com", "--method", "GET", "repos/" + repository + "/languages");
    }

    /** How many people gave code to it. */
    public static List<String> contributors(String repository) {
        requireRepository(repository);
        return List.of("api", "--hostname", "github.com", "--method", "GET",
                "repos/" + repository + "/contributors?per_page=100", "--jq", "length");
    }

    /**
     * Views or clones over the last fourteen days. GitHub answers only to those who may push to the repository.
     *
     * @param what "views" or "clones"
     */
    public static List<String> traffic(String repository, String what) {
        requireRepository(repository);
        if (!what.equals("views") && !what.equals("clones")) {
            throw new IllegalArgumentException("Not a traffic kind: " + what);
        }
        return List.of("api", "--hostname", "github.com", "--method", "GET",
                "repos/" + repository + "/traffic/" + what, "--jq",
                "{count,uniques,days:[." + what + "[] | .count]}");
    }

    /** The same request for gh on the server, every argument quoted. */
    public static String onServer(List<String> arguments) {
        StringBuilder line = new StringBuilder("GH_PROMPT_DISABLED=1 GH_PAGER=cat NO_COLOR=1 gh");
        for (String argument : arguments) {
            line.append(' ').append(ShellQuote.quote(argument));
        }
        return line.toString();
    }

    /** Whether gh is installed and signed in, without reaching anything but GitHub. */
    public static List<String> status() {
        return List.of("auth", "status", "--hostname", "github.com");
    }
}
