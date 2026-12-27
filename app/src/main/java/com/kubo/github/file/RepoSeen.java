package com.kubo.github.file;

import com.kubo.files.ShellQuote;
import com.kubo.github.Git;
import com.kubo.github.file.Rules.Item;
import com.kubo.github.file.Rules.State;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What git sees of a folder now.
 *
 * @param there    whether it is in a repository at all; without it nothing is known of the files
 * @param more     whether there were too many to tell them all
 * @param branches those it knows, here and there
 * @param origin   the address of where it comes from, empty when there is none
 */
public record RepoSeen(boolean there, List<Item> files, boolean more, List<String> branches, String origin) {

    public static final RepoSeen NONE = new RepoSeen(false, List.of(), false, List.of(), "");
    private static final int MOST = 6000;

    public RepoSeen {
        files = List.copyOf(files);
        branches = List.copyOf(branches);
    }

    private static String git(String folder) {
        return "git --no-pager -c safe.directory='*' -c core.fsmonitor=false -c core.quotePath=false -C " + ShellQuote.quote(folder) + " ";
    }

    /** Only reads. */
    public static String look(String folder) {
        String git = "LC_ALL=C GIT_OPTIONAL_LOCKS=0 " + git(folder);
        String cut = " 2>/dev/null | head -n " + (MOST + 1);
        return git + "rev-parse --is-inside-work-tree 2>/dev/null; echo '@@followed'; " + git + "ls-files" + cut
                + "; echo '@@new'; " + git + "ls-files -o --exclude-standard" + cut
                + "; echo '@@held'; " + git + "ls-files -o -i --exclude-standard --directory" + cut
                + "; echo '@@branches'; " + git + "for-each-ref --format='%(refname:short)' refs/heads refs/remotes 2>/dev/null | head -n 300"
                + "; echo '@@origin'; " + git + "config --get remote.origin.url 2>/dev/null; true";
    }

    public static RepoSeen parse(String said) {
        List<Item> files = new ArrayList<>();
        Set<String> branches = new LinkedHashSet<>();
        String origin = "";
        String part = "";
        boolean there = false;
        int many = 0;
        boolean more = false;
        for (String line : said.split("\n")) {
            String its = line.replaceFirst("\r$", "");
            if (its.startsWith("@@")) {
                part = its.substring(2);
                many = 0;
                continue;
            }
            if (its.isEmpty()) {
                continue;
            }
            switch (part) {
                case "" -> there |= its.equals("true");
                case "followed", "new", "held" -> {
                    if (++many > MOST) {
                        more = true;
                        continue;
                    }
                    String path = its.startsWith("\"") ? Git.unquote(its) : its;
                    boolean folder = path.endsWith("/");
                    State state = part.equals("followed") ? State.FOLLOWED : part.equals("new") ? State.NEW : State.HELD;
                    files.add(new Item(folder ? path.substring(0, path.length() - 1) : path, folder, state));
                }
                case "branches" -> {
                    String name = its.replaceFirst("^origin/", "");
                    if (!name.equals("HEAD") && !name.equals("origin")) {
                        branches.add(name);
                    }
                }
                case "origin" -> origin = its;
                default -> {
                }
            }
        }
        return new RepoSeen(there, files, more, List.copyOf(branches), origin);
    }

    /** The names right in the folder, as far as git tells them. */
    public Set<String> names() {
        Set<String> all = new LinkedHashSet<>();
        files.stream().filter(one -> one.state() != State.HELD).forEach(one -> all.add(one.path().contains("/")
                ? one.path().substring(0, one.path().indexOf('/')) : one.path()));
        return all;
    }

    /** The page of the repository on GitHub, empty when it comes from somewhere else. */
    public String page() {
        GitSettings.Remote its = new GitSettings.Remote("origin", origin, 0);
        return its.host().equals("github.com") ? "https://github.com/" + its.path() : "";
    }

    /** Git goes on without some files, that stay where they are: the next commit takes them out of the repository. */
    public static String forget(String folder, List<String> files) {
        StringBuilder names = new StringBuilder();
        files.forEach(one -> names.append(' ').append(ShellQuote.quote(one)));
        String act = "rm -r -q --cached --" + names;
        String its = ShellQuote.quote(folder);
        return "d=\"$(" + git(folder) + "rev-parse --absolute-git-dir 2>/dev/null)\"; o=\"$(stat -c %U \"$d\" 2>/dev/null)\"; "
                + "if [ \"$(id -u)\" = 0 ] && [ -n \"$o\" ] && [ \"$o\" != root ] && command -v runuser >/dev/null; then "
                + "runuser -u \"$o\" -- git -C " + its + " " + act + "; else " + git(folder) + act + "; fi";
    }
}
