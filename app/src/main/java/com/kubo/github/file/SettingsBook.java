package com.kubo.github.file;

import static com.kubo.docker.Book.one;
import static com.kubo.i18n.Words.t;

import com.kubo.docker.Book;
import com.kubo.docker.Book.Kind;

/** What the settings of git may say: the sections people meet, and what each word of them does. */
public final class SettingsBook {

    private SettingsBook() {
    }

    public static Book book() {
        Book book = new Book();
        book.place("", one("user", Kind.PARTS, t("who signs the commits")), one("remote", Kind.NAMED, t("where it is kept elsewhere")),
                one("branch", Kind.NAMED, t("what a branch is kept level with")), one("pull", Kind.PARTS, t("how two sides are joined")),
                one("push", Kind.PARTS, t("what is sent")), one("fetch", Kind.PARTS, t("what is asked for")),
                one("core", Kind.PARTS, t("how git works here")), one("init", Kind.PARTS, t("new repositories")),
                one("credential", Kind.PARTS, t("how passwords are kept")), one("safe", Kind.PARTS, t("the folders of others it trusts")),
                one("alias", Kind.PAIRS, t("short names for commands")), one("url", Kind.NAMED, t("another address in place of one")),
                one("http", Kind.PARTS, t("how it goes over the web")), one("commit", Kind.PARTS, t("how commits are made")),
                one("gc", Kind.PARTS, t("what is thrown away")), one("submodule", Kind.NAMED, t("a repository inside this one")),
                one("merge", Kind.PARTS, t("how two sides are joined")), one("rebase", Kind.PARTS, ""), one("diff", Kind.PARTS, ""),
                one("color", Kind.PARTS, ""), one("include", Kind.PARTS, t("another file of settings")), one("includeIf", Kind.NAMED, ""),
                one("gpg", Kind.PARTS, ""), one("tag", Kind.PARTS, ""), one("filter", Kind.NAMED, ""), one("lfs", Kind.PARTS, ""),
                one("receive", Kind.PARTS, t("what is refused from those who send")), one("rerere", Kind.PARTS, ""), one("log", Kind.PARTS, ""));
        book.place("user", one("name", Kind.WORD, t("the name on the commits")), one("email", Kind.WORD, t("the address on the commits")),
                one("signingKey", Kind.WORD, t("the key they are signed with")), one("useConfigOnly", Kind.TRUTH, ""));
        book.place("remote", one("url", Kind.WORD, t("its address")), one("fetch", Kind.WORD, t("which branches are asked for")),
                one("pushurl", Kind.WORD, t("another address to send to")), one("prune", Kind.TRUTH, t("forgets the branches that are gone there")),
                one("mirror", Kind.TRUTH, ""), one("tagOpt", Kind.WORD, ""), one("push", Kind.WORD, ""), one("proxy", Kind.WORD, ""),
                one("gh-resolved", Kind.WORD, ""), one("promisor", Kind.TRUTH, ""), one("partialclonefilter", Kind.WORD, ""),
                one("skipFetchAll", Kind.TRUTH, ""));
        book.place("branch", one("remote", Kind.WORD, t("where it is kept level with"), "origin"),
                one("merge", Kind.WORD, t("the branch over there"), "refs/heads/main"),
                one("rebase", Kind.TRUTH, t("your commits go after theirs")), one("description", Kind.WORD, ""), one("pushRemote", Kind.WORD, ""),
                one("autoSetupMerge", Kind.WORD, ""), one("autoSetupRebase", Kind.WORD, ""), one("sort", Kind.WORD, ""),
                one("gh-merge-base", Kind.WORD, ""), one("vscode-merge-base", Kind.WORD, ""));
        book.place("pull", one("rebase", Kind.CHOICE, t("your commits go after theirs"), "true", "false", "merges"),
                one("ff", Kind.CHOICE, t("only: refuses when both sides moved"), "only", "true", "false"), one("octopus", Kind.WORD, ""),
                one("twohead", Kind.WORD, ""));
        book.place("push", one("default", Kind.CHOICE, t("which branches are sent"), "simple", "current", "upstream", "nothing"),
                one("autoSetupRemote", Kind.TRUTH, t("a new branch is made there too")),
                one("followTags", Kind.TRUTH, t("tags go with their commits")),
                one("gpgSign", Kind.WORD, ""), one("recurseSubmodules", Kind.WORD, ""));
        book.place("fetch", one("prune", Kind.TRUTH, t("forgets the branches that are gone there")), one("pruneTags", Kind.TRUTH, ""),
                one("all", Kind.TRUTH, ""), one("parallel", Kind.FIGURE, ""), one("writeCommitGraph", Kind.TRUTH, ""),
                one("recurseSubmodules", Kind.WORD, ""));
        book.place("core", one("editor", Kind.WORD, t("what opens to write a message"), "nano", "vim"),
                one("autocrlf", Kind.CHOICE, t("line ends of windows"), "input", "true", "false"),
                one("fileMode", Kind.TRUTH, t("whether rights are part of a change")), one("sshCommand", Kind.WORD, t("the key it signs in with")),
                one("excludesFile", Kind.WORD, t("what is never seen, in any repository")), one("hooksPath", Kind.WORD, t("where its scripts are")),
                one("bare", Kind.TRUTH, t("without files beside it")), one("eol", Kind.CHOICE, t("line ends"), "lf", "crlf", "native"),
                one("pager", Kind.WORD, ""), one("sharedRepository", Kind.WORD, t("whether a group can write in it"), "group"),
                one("repositoryFormatVersion", Kind.FIGURE, ""), one("logAllRefUpdates", Kind.TRUTH, ""), one("ignoreCase", Kind.TRUTH, ""),
                one("precomposeUnicode", Kind.TRUTH, ""), one("symlinks", Kind.TRUTH, ""), one("worktree", Kind.WORD, ""),
                one("quotePath", Kind.TRUTH, ""), one("safecrlf", Kind.WORD, ""), one("compression", Kind.FIGURE, ""),
                one("attributesFile", Kind.WORD, ""), one("whitespace", Kind.WORD, ""), one("fsmonitor", Kind.WORD, ""),
                one("untrackedCache", Kind.WORD, ""), one("longpaths", Kind.TRUTH, ""), one("sparseCheckout", Kind.TRUTH, ""),
                one("hideDotFiles", Kind.WORD, ""), one("abbrev", Kind.WORD, ""), one("commentChar", Kind.WORD, ""), one("askPass", Kind.WORD, ""));
        book.place("init", one("defaultBranch", Kind.WORD, t("the name of the first branch"), "main"), one("templateDir", Kind.WORD, ""),
                one("defaultObjectFormat", Kind.WORD, ""), one("defaultRefFormat", Kind.WORD, ""));
        book.place("credential", one("helper", Kind.WORD, t("cache: in memory only. store: in a file anybody who gets in can read"),
                        "cache --timeout=3600", "store"), one("username", Kind.WORD, t("the account")), one("useHttpPath", Kind.TRUTH, ""));
        book.place("safe", one("directory", Kind.WORD, t("a folder of somebody else it works in")), one("bareRepository", Kind.WORD, ""));
        book.place("url", one("insteadOf", Kind.WORD, t("addresses that begin so go there"), "https://github.com/"),
                one("pushInsteadOf", Kind.WORD, ""));
        book.place("commit", one("gpgSign", Kind.TRUTH, t("every commit is signed")), one("template", Kind.WORD, t("what a message begins with")),
                one("verbose", Kind.WORD, ""), one("cleanup", Kind.WORD, ""), one("status", Kind.TRUTH, ""));
        book.place("submodule", one("path", Kind.WORD, t("the folder it is in")), one("url", Kind.WORD, t("its address")),
                one("branch", Kind.WORD, t("the branch it takes")), one("shallow", Kind.TRUTH, t("without its history")),
                one("update", Kind.WORD, ""), one("ignore", Kind.WORD, ""), one("active", Kind.TRUTH, ""), one("recurse", Kind.TRUTH, ""),
                one("fetchRecurseSubmodules", Kind.WORD, ""), one("fetchJobs", Kind.FIGURE, ""));
        book.place("receive", one("denyCurrentBranch", Kind.CHOICE, t("whether the branch that is out can be sent to"), "refuse", "updateInstead"),
                one("denyNonFastForwards", Kind.TRUTH, t("nobody can rewrite what is there")), one("denyDeletes", Kind.TRUTH, ""),
                one("fsckObjects", Kind.TRUTH, ""));
        return book;
    }
}
