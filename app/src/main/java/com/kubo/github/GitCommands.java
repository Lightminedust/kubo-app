package com.kubo.github;

import com.kubo.files.ShellQuote;

import java.util.regex.Pattern;

/**
 * The git commands Kubo sends to the server: finding repositories, reading one, and the few things it does to one.
 *
 * <p>Every command is a fixed template. What comes from the operator (a path, a branch, a repository name, an
 * account) is checked against a strict pattern first and then quoted, so the worst a bad value can do is be refused.
 * Nothing here merges, rewrites history or throws work away: a pull only fast-forwards, and changes are put aside
 * in a stash, never discarded.
 */
public final class GitCommands {

    /** The folders Kubo looks in for repositories, deep enough for /home/someone/projects/app. */
    static final String SEARCHED = "/srv /var/www /opt /home /root /usr/local/src";

    /** How many repositories one search reports, so a server full of checkouts still answers quickly. */
    public static final int MOST_FOUND = 80;

    private static final Pattern ACCOUNT = Pattern.compile("[a-z_][a-z0-9_.-]{0,31}\\$?");
    private static final Pattern BRANCH = Pattern.compile("[A-Za-z0-9._/-]{1,200}");

    /** GitHub's published ed25519 host key, so the server checks who it is talking to on its first clone. */
    static final String GITHUB_HOST_KEY =
            "github.com ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl";

    private GitCommands() {
    }

    /**
     * @throws IllegalArgumentException unless the path is absolute and has no control characters
     */
    public static String path(String path) {
        if (path == null || !path.startsWith("/") || path.length() > 4096
                || path.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("An absolute path on the server, such as /srv/app.");
        }
        return path;
    }

    /**
     * @throws IllegalArgumentException unless it is a plain account name
     */
    public static String account(String name) {
        if (name == null || !ACCOUNT.matcher(name).matches()) {
            throw new IllegalArgumentException("Not an account name: " + name);
        }
        return name;
    }

    /** True for a branch name git would accept and that cannot be read as an option or a range. */
    public static boolean validBranch(String name) {
        return name != null && BRANCH.matcher(name).matches() && !name.startsWith("-") && !name.startsWith("/")
                && !name.endsWith("/") && !name.endsWith(".") && !name.endsWith(".lock") && !name.contains("..")
                && !name.contains("//") && !name.contains("/.");
    }

    /**
     * @throws IllegalArgumentException unless {@link #validBranch(String)}
     */
    public static String branch(String name) {
        if (!validBranch(name)) {
            throw new IllegalArgumentException("Not a branch name git accepts: " + name);
        }
        return name;
    }

    /**
     * The start of every git command on one repository: plain English, no pager, no prompt for a password nobody
     * can type, and the repository marked safe so an account other than its owner can still read it.
     */
    static String git(String path) {
        String quoted = ShellQuote.quote(path(path));
        return "LC_ALL=C GIT_OPTIONAL_LOCKS=0 GIT_TERMINAL_PROMPT=0 git --no-pager -c safe.directory=" + quoted
                + " -C " + quoted + " ";
    }

    /** Whether git is on the server at all, and which version. */
    public static final String VERSION = "git --version 2>/dev/null || true";

    /**
     * Every repository under the usual folders, each with what the list needs in one line: its owner, branch,
     * how far it is from its upstream, how many files changed, its GitHub origin and its last commit.
     *
     * <p>The paths come from find on the server and are only ever used inside the loop as a quoted variable: no
     * path the server prints is ever put back into a command by Kubo.
     */
    public static String find() {
        return "find " + SEARCHED + " -maxdepth 4 -type d -name .git -prune -print 2>/dev/null | head -n "
                + MOST_FOUND + " | while IFS= read -r g; do r=\"${g%/.git}\"; "
                + "printf '@@repo\\t%s\\n' \"$r\"; "
                + "printf 'owner\\t%s\\n' \"$(stat -c %U \"$r\" 2>/dev/null)\"; "
                + "s=\"$(LC_ALL=C GIT_OPTIONAL_LOCKS=0 git --no-pager -c safe.directory=\"$r\" -C \"$r\" "
                + "status --porcelain=v2 --branch 2>/dev/null)\"; "
                + "printf '%s\\n' \"$s\" | grep '^# '; "
                + "printf 'changes\\t%s\\n' \"$(printf '%s\\n' \"$s\" | grep -c '^[12u?] ')\"; "
                + "printf 'conflicts\\t%s\\n' \"$(printf '%s\\n' \"$s\" | grep -c '^u ')\"; "
                + "printf 'origin\\t%s\\n' \"$(git -c safe.directory=\"$r\" -C \"$r\" config --get remote.origin.url "
                + "2>/dev/null)\"; "
                + "printf 'last\\t%s\\n' \"$(git --no-pager -c safe.directory=\"$r\" -C \"$r\" log -1 "
                + "--format='%ct%x1f%s' 2>/dev/null)\"; "
                + "printf 'fetched\\t%s\\n' \"$(stat -c %Y \"$r/.git/FETCH_HEAD\" 2>/dev/null)\"; "
                + "done; true";
    }

    /** Everything the repository screen shows about one repository, in one round trip. */
    public static String read(String path) {
        String git = git(path);
        String quoted = ShellQuote.quote(path);
        String commit = "--format='%h%x1f%an%x1f%ct%x1f%s'";
        return "echo '@@status'; " + git + "status --porcelain=v2 --branch 2>&1 | head -n 2000; "
                + "echo '@@log'; " + git + "log -40 " + commit + " 2>/dev/null; "
                + "echo '@@incoming'; " + git + "log -40 " + commit + " HEAD..'@{upstream}' 2>/dev/null; "
                + "echo '@@outgoing'; " + git + "log -40 " + commit + " '@{upstream}'..HEAD 2>/dev/null; "
                + "echo '@@branches'; " + git + "for-each-ref "
                + "--format='%(refname)%1f%(upstream:short)%1f%(committerdate:unix)%1f%(subject)' "
                + "refs/heads refs/remotes 2>/dev/null | head -n 200; "
                + "echo '@@origin'; " + git + "config --get remote.origin.url 2>/dev/null; "
                + "echo '@@stash'; " + git + "stash list 2>/dev/null | wc -l; "
                + "echo '@@owner'; stat -c %U " + quoted + " 2>/dev/null; "
                + "echo '@@fetched'; stat -c %Y " + quoted + "/.git/FETCH_HEAD 2>/dev/null; "
                + "echo '@@key'; " + git + "config --get core.sshCommand 2>/dev/null; "
                + "echo '@@end'; true";
    }

    /**
     * What changed in one file since the last commit, cut short for a file rewritten from top to bottom.
     *
     * @param file as git status printed it, relative to the repository
     */
    public static String diff(String path, String file) {
        return git(path) + "diff HEAD --no-color --no-ext-diff -- " + ShellQuote.quote(relative(file))
                + " 2>&1 | head -c 200000";
    }

    /** How many commits the graph reads at once: a long history still answers in a moment. */
    public static final int GRAPH_COMMITS = 400;

    /**
     * The history as a graph: every commit with its parents, its author, its date and the names on it, newest
     * first and every child before its parents.
     *
     * @param all every branch, remote and tag; false for the history of the branch checked out only
     */
    public static String graph(String path, boolean all) {
        return git(path) + "log --topo-order --decorate=full -n " + GRAPH_COMMITS
                + " --format='%H%x1f%P%x1f%an%x1f%ct%x1f%D%x1f%s' "
                + (all ? "--branches --remotes --tags HEAD" : "HEAD") + " 2>/dev/null";
    }

    /**
     * One commit in full: its message, then the lines each file gained and lost. A merge is compared with its first
     * parent, which is what it brought into the branch.
     */
    public static String commit(String path, String hash) {
        return git(path) + "show -m --first-parent --no-color --numstat "
                + "--format='%H%x1f%P%x1f%an%x1f%ae%x1f%ct%x1f%B%x1e' " + hash(hash) + " 2>/dev/null";
    }

    /** What one commit changed in one file. */
    public static String commitDiff(String path, String hash, String file) {
        return git(path) + "show -m --first-parent --no-color --no-ext-diff --format= " + hash(hash) + " -- "
                + ShellQuote.quote(relative(file)) + " 2>&1 | head -c 200000";
    }

    /**
     * @throws IllegalArgumentException unless it is a commit hash, which is all a commit is ever named by here
     */
    public static String hash(String hash) {
        if (hash == null || !hash.matches("[0-9a-f]{7,64}")) {
            throw new IllegalArgumentException("Not a commit hash: " + hash);
        }
        return hash;
    }

    /** The new commits from every remote, and the branches gone from them forgotten. */
    public static String fetch(String path) {
        return git(path) + "fetch --all --prune 2>&1";
    }

    /** Brings in the upstream's commits, only when that needs no merge: a pull never rewrites the server's work. */
    public static String pull(String path) {
        return git(path) + "pull --ff-only 2>&1";
    }

    /** Moves the working copy to another branch; git itself refuses when that would lose a change. */
    public static String switchTo(String path, String branch) {
        return git(path) + "switch " + ShellQuote.quote(branch(branch)) + " 2>&1";
    }

    /** Puts every change aside, new files included, so a pull can go ahead. They can be brought back. */
    public static String stash(String path) {
        return git(path) + "stash push --include-untracked -m 'put aside by kubo' 2>&1";
    }

    /** Brings back the last changes put aside. */
    public static String unstash(String path) {
        return git(path) + "stash pop 2>&1";
    }

    /**
     * Copies a GitHub repository onto the server.
     *
     * @param repository owner/name, checked
     * @param branch     the branch to check out, or empty for the default one
     * @param key        the private key file to use, or empty to clone over https (a public repository)
     */
    public static String cloneInto(String repository, String folder, String branch, boolean key) {
        GitHubCommands.requireRepository(repository);
        StringBuilder command = new StringBuilder();
        if (key) {
            command.append(knownGitHub()).append(" && GIT_SSH_COMMAND=")
                    .append(ShellQuote.quote(sshCommand("$HOME/.ssh/" + keyName(repository)))).append(' ');
        }
        command.append("LC_ALL=C GIT_TERMINAL_PROMPT=0 git clone --progress ");
        if (branch != null && !branch.isBlank()) {
            command.append("--branch ").append(ShellQuote.quote(branch(branch))).append(' ');
        }
        command.append("-- ").append(ShellQuote.quote(key ? "git@github.com:" + repository + ".git"
                : "https://github.com/" + repository + ".git")).append(' ').append(ShellQuote.quote(path(folder)))
                .append(" 2>&1");
        if (key) {
            // The repository remembers which key it pulls with, so the next pull needs nothing from anyone.
            command.append(" && ").append(git(folder)).append("config core.sshCommand \"")
                    .append(sshCommand("$HOME/.ssh/" + keyName(repository))).append('"');
        }
        return command.toString();
    }

    /**
     * Makes a key for one repository in the account's ~/.ssh, unless it is already there, and prints its public
     * half: that is the line GitHub is given as a deploy key.
     */
    public static String deployKey(String repository) {
        GitHubCommands.requireRepository(repository);
        String file = "\"$HOME/.ssh/" + keyName(repository) + "\"";
        return "umask 077; mkdir -p \"$HOME/.ssh\" && chmod 700 \"$HOME/.ssh\" && "
                + "{ test -f " + file + " || ssh-keygen -q -t ed25519 -N '' -C " + ShellQuote.quote("kubo " + repository)
                + " -f " + file + "; } && " + knownGitHub() + " && cat " + file + ".pub";
    }

    /**
     * Points an existing repository at GitHub over SSH with its deploy key, for one cloned over https that now
     * needs a key to pull.
     */
    public static String useKey(String path, String repository) {
        GitHubCommands.requireRepository(repository);
        return git(path) + "remote set-url origin " + ShellQuote.quote("git@github.com:" + repository + ".git")
                + " && " + git(path) + "config core.sshCommand \"" + sshCommand("$HOME/.ssh/" + keyName(repository))
                + "\"";
    }

    /** Who owns a folder, or the nearest one above it that exists: the account a clone into it runs as. */
    public static String ownerOf(String folder) {
        return "p=" + ShellQuote.quote(path(folder)) + "; while [ ! -e \"$p\" ] && [ \"$p\" != / ]; do "
                + "p=\"$(dirname \"$p\")\"; done; stat -c '%U' \"$p\"; "
                + "if [ -e " + ShellQuote.quote(folder) + " ] && [ -n \"$(ls -A " + ShellQuote.quote(folder)
                + " 2>/dev/null)\" ]; then echo full; else echo free; fi";
    }

    /**
     * Runs a command as another account, from root: with its own home, so git reads that account's settings and
     * keys and the files it writes belong to it.
     */
    public static String asOwner(String owner, String command) {
        account(owner);
        if ("root".equals(owner)) {
            return command;
        }
        String quoted = ShellQuote.quote(owner);
        return "h=\"$(getent passwd " + quoted + " | cut -d: -f6)\"; runuser -u " + quoted
                + " -- env HOME=\"$h\" sh -c " + ShellQuote.quote(command);
    }

    /** The file a repository's deploy key lives in, inside ~/.ssh. */
    static String keyName(String repository) {
        return "kubo_" + repository.replace('/', '_');
    }

    private static String sshCommand(String keyFile) {
        return "ssh -i " + keyFile + " -o IdentitiesOnly=yes -o StrictHostKeyChecking=yes";
    }

    /** Adds GitHub's host key to known_hosts unless the account already knows GitHub. */
    private static String knownGitHub() {
        return "{ mkdir -p \"$HOME/.ssh\" && chmod 700 \"$HOME/.ssh\"; ssh-keygen -F github.com >/dev/null 2>&1 || "
                + "printf '%s\\n' " + ShellQuote.quote(GITHUB_HOST_KEY) + " >> \"$HOME/.ssh/known_hosts\"; }";
    }

    /** A path inside the repository, as status printed it: never absolute, never climbing out. */
    static String relative(String file) {
        if (file == null || file.isEmpty() || file.startsWith("/") || file.startsWith("-")
                || file.chars().anyMatch(Character::isISOControl)
                || ("/" + file + "/").contains("/../")) {
            throw new IllegalArgumentException("Not a path inside the repository: " + file);
        }
        return file;
    }
}
