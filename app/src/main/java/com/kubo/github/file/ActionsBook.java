package com.kubo.github.file;

import static com.kubo.docker.Book.one;
import static com.kubo.i18n.Words.t;

import com.kubo.docker.Book;
import com.kubo.docker.Book.Kind;
import com.kubo.docker.Book.Term;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What the files GitHub reads may say: those of its actions, and the one of Dependabot. */
public final class ActionsBook {

    /** The computers GitHub lends, the usual ones first. */
    public static final List<String> RUNNERS = List.of("ubuntu-latest", "ubuntu-24.04", "ubuntu-26.04", "ubuntu-22.04", "ubuntu-slim",
            "ubuntu-24.04-arm", "ubuntu-26.04-arm", "ubuntu-22.04-arm", "windows-latest", "windows-2025", "windows-2022", "windows-11-arm",
            "macos-latest", "macos-26", "macos-15", "macos-15-intel", "macos-26-intel", "self-hosted");
    /** Those it does not lend any more, with the one that took their place. */
    public static final Map<String, String> RETIRED = Map.ofEntries(Map.entry("ubuntu-16.04", "ubuntu-latest"),
            Map.entry("ubuntu-18.04", "ubuntu-latest"), Map.entry("ubuntu-20.04", "ubuntu-latest"), Map.entry("windows-2016", "windows-latest"),
            Map.entry("windows-2019", "windows-latest"), Map.entry("macos-10.15", "macos-latest"), Map.entry("macos-11", "macos-latest"),
            Map.entry("macos-12", "macos-latest"), Map.entry("macos-13", "macos-15-intel"), Map.entry("macos-14", "macos-latest"));
    /** What a file of GitHub may be allowed to change, those people meet first. */
    public static final List<String> SCOPES = List.of("contents", "packages", "pages", "id-token", "pull-requests", "issues", "actions", "checks",
            "deployments", "statuses", "discussions", "security-events", "attestations", "artifact-metadata", "code-quality", "copilot-requests",
            "vulnerability-alerts");
    private static final Set<String> KEPT = Set.of("background", "wait", "wait-all", "cancel", "parallel", "queue");

    private ActionsBook() {
    }

    /** What a scope lets it change, in a few words. */
    public static String may(String scope) {
        return switch (scope) {
            case "contents" -> t("the code and the releases");
            case "packages" -> t("the packages and images");
            case "pages" -> t("the site on github pages");
            case "id-token" -> t("signs in elsewhere without a password");
            case "pull-requests" -> t("the pull requests");
            case "issues" -> t("the issues");
            case "actions" -> t("the runs and what they keep");
            case "checks", "statuses" -> t("the marks beside a commit");
            case "deployments" -> t("the deployments");
            case "discussions" -> t("the discussions");
            case "security-events" -> t("the security alerts");
            case "attestations" -> t("the proofs of where a file comes from");
            default -> "";
        };
    }

    public static Book workflow() {
        Book book = new Book();
        book.place("",
                one("name", Kind.WORD, t("its name on github")),
                one("run-name", Kind.WORD, t("the name of each run"), "${{ github.actor }}"),
                one("on", Kind.PARTS, t("what starts it")),
                one("permissions", Kind.PARTS, t("what it may change on github"), "read-all", "{}"),
                one("env", Kind.PAIRS, t("variables every job gets")),
                one("defaults", Kind.PARTS, t("what every command is run with")),
                one("concurrency", Kind.PARTS, t("one run at a time")),
                one("jobs", Kind.NAMED, t("what it does, each job on a computer of its own")),
                one("cache-mode", Kind.WORD, ""));
        events(book);
        jobs(book);
        steps(book);
        return book;
    }

    private static void events(Book book) {
        Term branches = one("branches", Kind.LIST, t("only these branches"), "main");
        Term notBranches = one("branches-ignore", Kind.LIST, t("all branches but these"));
        Term paths = one("paths", Kind.LIST, t("only when these files change"), "src/**");
        Term notPaths = one("paths-ignore", Kind.LIST, t("not when only these files change"), "**.md");
        Term types = one("types", Kind.LIST, t("only when this happens to it"), "opened", "synchronize", "reopened", "closed", "labeled",
                "ready_for_review");
        book.place("on",
                one("push", Kind.PARTS, t("commits arrive on github")),
                one("pull_request", Kind.PARTS, t("somebody proposes a change")),
                one("workflow_dispatch", Kind.PARTS, t("somebody presses the button on github")),
                one("schedule", Kind.LIST, t("at the hours that are said")),
                one("release", Kind.PARTS, t("a release is made")),
                one("workflow_run", Kind.PARTS, t("another workflow ended")),
                one("workflow_call", Kind.PARTS, t("another workflow runs it")),
                one("pull_request_target", Kind.PARTS, t("a change is proposed, and it gets the secrets")),
                one("issues", Kind.PARTS, t("an issue is opened or changed")),
                one("issue_comment", Kind.PARTS, t("somebody comments")),
                one("create", Kind.WORD, t("a branch or a tag is made")), one("delete", Kind.WORD, t("a branch or a tag is taken away")),
                one("repository_dispatch", Kind.PARTS, t("another program asks for it")),
                one("merge_group", Kind.PARTS, t("the queue before a merge")),
                one("deployment", Kind.WORD, ""), one("deployment_status", Kind.WORD, ""), one("pull_request_review", Kind.PARTS, ""),
                one("pull_request_review_comment", Kind.PARTS, ""), one("branch_protection_rule", Kind.PARTS, ""), one("check_run", Kind.PARTS, ""),
                one("check_suite", Kind.PARTS, ""), one("discussion", Kind.PARTS, ""), one("discussion_comment", Kind.PARTS, ""),
                one("fork", Kind.WORD, ""), one("gollum", Kind.WORD, ""), one("image_version", Kind.PARTS, ""), one("label", Kind.PARTS, ""),
                one("milestone", Kind.PARTS, ""), one("page_build", Kind.WORD, ""), one("public", Kind.WORD, ""),
                one("registry_package", Kind.PARTS, ""), one("status", Kind.WORD, ""), one("watch", Kind.PARTS, ""));
        book.place("on.push", branches, one("tags", Kind.LIST, t("only these tags"), "v*"), paths, notBranches, notPaths,
                one("tags-ignore", Kind.LIST, ""));
        for (String one : List.of("on.pull_request", "on.pull_request_target")) {
            book.place(one, branches, paths, types, notBranches, notPaths);
        }
        book.place("on.release", one("types", Kind.LIST, t("only when this happens to it"), "published", "created", "released", "prereleased"));
        book.place("on.workflow_run", one("workflows", Kind.LIST, t("which ones, by their name")),
                one("types", Kind.LIST, t("only when this happens to it"), "completed", "requested"), branches, notBranches);
        book.place("on.schedule.[]", one("cron", Kind.WORD, t("minute, hour, day, month, day of the week"), "0 3 * * *", "0 3 * * 1", "0 * * * *"),
                one("timezone", Kind.WORD, t("whose hour it is, utc when not said"), "Europe/Paris"));
        book.place("on.workflow_dispatch", one("inputs", Kind.NAMED, t("what is asked of whoever starts it")));
        book.place("on.workflow_dispatch.inputs.*", one("description", Kind.WORD, t("the words of the question")),
                one("type", Kind.CHOICE, t("what kind of answer"), "string", "choice", "boolean", "number", "environment"),
                one("options", Kind.LIST, t("the answers there are")), one("default", Kind.WORD, t("the answer when none is given")),
                one("required", Kind.TRUTH, t("an answer has to be given")), one("deprecationMessage", Kind.WORD, ""));
        book.place("on.workflow_call", one("inputs", Kind.NAMED, t("what it is given")), one("secrets", Kind.NAMED, t("the secrets it is given")),
                one("outputs", Kind.NAMED, t("what it gives back")));
        for (String one : List.of("issues", "issue_comment")) {
            book.place("on." + one, one("types", Kind.LIST, t("only when this happens to it"), "opened", "created", "closed", "labeled", "edited"));
        }
        for (String one : List.of("permissions", "jobs.*.permissions")) {
            book.place(one, SCOPES.stream().map(scope -> one(scope, Kind.CHOICE, may(scope), "read", "write", "none")).toArray(Term[]::new));
        }
        for (String one : List.of("concurrency", "jobs.*.concurrency")) {
            book.place(one, one("group", Kind.WORD, t("those of the same name wait for each other"), "${{ github.workflow }}-${{ github.ref }}"),
                    one("cancel-in-progress", Kind.TRUTH, t("a new one stops the one that runs")), one("queue", Kind.WORD, ""));
        }
        for (String one : List.of("defaults", "jobs.*.defaults")) {
            book.place(one, one("run", Kind.PARTS, t("for the commands")));
            book.place(one + ".run", one("working-directory", Kind.WORD, t("the folder they are run in")),
                    one("shell", Kind.CHOICE, t("what runs them"), "bash", "sh", "pwsh", "python", "cmd", "powershell"));
        }
    }

    private static void jobs(Book book) {
        book.place("jobs.*",
                one("runs-on", Kind.WORD, t("the computer it runs on"), RUNNERS.toArray(String[]::new)),
                one("needs", Kind.LIST, t("the jobs it waits for")),
                one("steps", Kind.LIST, t("what it does, one thing after the other")),
                one("name", Kind.WORD, t("its name on github")),
                one("if", Kind.WORD, t("only then"), "github.ref == 'refs/heads/main'", "github.event_name == 'push'", "always()", "failure()"),
                one("strategy", Kind.PARTS, t("runs it several times, each its own way")),
                one("environment", Kind.WORD, t("where it is put, with its own secrets and who agrees"), "production", "staging"),
                one("timeout-minutes", Kind.FIGURE, t("stopped after so long, 360 minutes when not said"), "15", "30"),
                one("env", Kind.PAIRS, t("variables of this job")),
                one("permissions", Kind.PARTS, t("what this job may change on github"), "read-all", "{}"),
                one("outputs", Kind.PAIRS, t("what other jobs can read of it")),
                one("services", Kind.NAMED, t("containers beside it, a database for the tests")),
                one("container", Kind.PARTS, t("run inside an image")),
                one("concurrency", Kind.PARTS, t("one run at a time")),
                one("continue-on-error", Kind.TRUTH, t("the others go on when it fails")),
                one("uses", Kind.WORD, t("another workflow does the work")),
                one("with", Kind.PAIRS, t("what that workflow is given")),
                one("secrets", Kind.WORD, t("the secrets that workflow is given"), "inherit"),
                one("defaults", Kind.PARTS, t("what every command is run with")),
                one("snapshot", Kind.WORD, ""), one("cache-mode", Kind.WORD, ""));
        book.place("jobs.*.strategy", one("matrix", Kind.PAIRS, t("the lists the copies are made of")),
                one("fail-fast", Kind.TRUTH, t("one that fails stops the others")), one("max-parallel", Kind.FIGURE, t("how many at the same time")));
        book.place("jobs.*.environment", one("name", Kind.WORD, t("its name on github"), "production", "staging"),
                one("url", Kind.WORD, t("the address shown beside it")), one("deployment", Kind.TRUTH, ""));
        for (String one : List.of("jobs.*.container", "jobs.*.services.*")) {
            book.place(one, one("image", Kind.WORD, t("which image"), "postgres:17", "redis:8", "mysql:8"),
                    one("env", Kind.PAIRS, t("the variables it is given")),
                    one("ports", Kind.LIST, t("the ports the steps reach"), "5432:5432", "6379:6379"),
                    one("options", Kind.WORD, t("what docker create is told more"),
                            "--health-cmd pg_isready --health-interval 10s --health-timeout 5s --health-retries 5"),
                    one("volumes", Kind.LIST, t("the folders it is given")), one("credentials", Kind.PARTS, t("the account of its registry")),
                    one("command", Kind.WORD, ""), one("entrypoint", Kind.WORD, ""));
        }
    }

    private static void steps(Book book) {
        book.place("jobs.*.steps.[]",
                one("uses", Kind.WORD, t("an action somebody made")),
                one("run", Kind.WORD, t("commands of your own")),
                one("name", Kind.WORD, t("the words shown while it runs")),
                one("with", Kind.PAIRS, t("what the action is given")),
                one("env", Kind.PAIRS, t("variables of this step")),
                one("if", Kind.WORD, t("only then"), "failure()", "always()", "success()", "github.ref == 'refs/heads/main'",
                        "github.event_name == 'push'"),
                one("id", Kind.WORD, t("the name other steps read it by")),
                one("working-directory", Kind.WORD, t("the folder it is run in")),
                one("shell", Kind.CHOICE, t("what runs it"), "bash", "sh", "pwsh", "python", "cmd", "powershell"),
                one("continue-on-error", Kind.TRUTH, t("what follows is done even when it fails")),
                one("timeout-minutes", Kind.FIGURE, t("stopped after so long"), "10"));
        KEPT.forEach(key -> book.place("jobs.*.steps.[]", one(key, Kind.WORD, "")));
    }

    public static Book dependabot() {
        Book book = new Book();
        book.place("", one("version", Kind.FIGURE, t("always 2"), "2"), one("updates", Kind.LIST, t("what is kept up to date")),
                one("registries", Kind.NAMED, t("private registries it may ask")), one("enable-beta-ecosystems", Kind.TRUTH, ""),
                one("multi-ecosystem-groups", Kind.NAMED, ""));
        book.place("updates.[]", one("package-ecosystem", Kind.WORD, t("what kind of packages"), Dependabot.KINDS.toArray(String[]::new)),
                one("directory", Kind.WORD, t("the folder they are listed in"), "/"),
                one("directories", Kind.LIST, t("several folders")), one("schedule", Kind.PARTS, t("how often it looks")),
                one("open-pull-requests-limit", Kind.FIGURE, t("how many proposals wait at a time, 5 when not said"), "5", "10"),
                one("groups", Kind.NAMED, t("several updates in one proposal")), one("ignore", Kind.LIST, t("those it leaves alone")),
                one("allow", Kind.LIST, t("only those")), one("labels", Kind.LIST, t("the labels of its proposals")),
                one("assignees", Kind.LIST, t("who gets its proposals")), one("commit-message", Kind.PARTS, t("the words of its commits")),
                one("target-branch", Kind.WORD, t("the branch it proposes to")), one("cooldown", Kind.PARTS, t("how old a version has to be")),
                one("registries", Kind.LIST, ""), one("reviewers", Kind.LIST, ""), one("milestone", Kind.FIGURE, ""),
                one("rebase-strategy", Kind.CHOICE, "", "auto", "disabled"), one("versioning-strategy", Kind.CHOICE, "", "auto", "increase",
                        "increase-if-necessary", "lockfile-only", "widen"), one("vendor", Kind.TRUTH, ""),
                one("pull-request-branch-name", Kind.PARTS, ""), one("insecure-external-code-execution", Kind.WORD, ""),
                one("exclude-paths", Kind.LIST, ""), one("multi-ecosystem-group", Kind.WORD, ""), one("patterns", Kind.LIST, ""));
        book.place("updates.[].schedule", one("interval", Kind.CHOICE, t("how often it looks"), "daily", "weekly", "monthly", "quarterly",
                        "semiannually", "yearly", "cron"),
                one("day", Kind.CHOICE, t("on which day"), "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"),
                one("time", Kind.WORD, t("at what time"), "05:00"), one("timezone", Kind.WORD, t("whose hour it is, utc when not said"),
                "Europe/Paris"),
                one("cronjob", Kind.WORD, ""));
        return book;
    }
}
