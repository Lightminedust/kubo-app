package com.kubo.github.file;

import java.util.regex.Pattern;

/** The files git and GitHub read in a repository, told by their name and where they are. */
public enum GitKind {

    /** What GitHub does by itself, one file for each. */
    WORKFLOW,
    /** What Dependabot keeps up to date. */
    DEPENDABOT,
    /** What git does not see. */
    IGNORE,
    /** How git treats some files. */
    ATTRIBUTES,
    /** Who is asked when some files change. */
    OWNERS,
    /** The settings of git, of one repository or of an account. */
    SETTINGS,
    /** The repositories inside this one. */
    MODULES;

    private static final Pattern FLOW = Pattern.compile("(?:.*/)?\\.(?:github|gitea|forgejo)/workflows/[^/]+\\.ya?ml");
    private static final Pattern BOT = Pattern.compile("(?:.*/)?\\.github/dependabot\\.ya?ml");
    private static final Pattern OWNED = Pattern.compile("(?:.*/)?(?:(?:\\.github|\\.gitea|\\.forgejo|docs)/)?CODEOWNERS");
    private static final Pattern SET = Pattern.compile("(?:.*/)?(?:\\.gitconfig(?:\\.local)?|\\.git/config|\\.git/config\\.worktree|git/config|gitconfig"
            + "|\\.git/modules/.+/config)");

    /** @return null for a file that is none of them */
    public static GitKind of(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (name.equals(".gitignore") || path.endsWith("/info/exclude")) {
            return IGNORE;
        }
        if (name.equals(".gitattributes") || path.endsWith("/info/attributes")) {
            return ATTRIBUTES;
        }
        if (name.equals(".gitmodules")) {
            return MODULES;
        }
        return FLOW.matcher(path).matches() ? WORKFLOW : BOT.matcher(path).matches() ? DEPENDABOT : OWNED.matcher(path).matches() ? OWNERS
                : SET.matcher(path).matches() || bare(path) ? SETTINGS : null;
    }

    /** The settings of a repository without files beside it, as a server keeps to be pushed to. */
    private static boolean bare(String path) {
        return path.matches(".+\\.git/config");
    }

    /** The folder what is in the file is about: that of the repository, or the one a .gitignore is in. */
    public static String root(String path) {
        String folder = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
        String its = folder.replaceFirst("/\\.git(/.*)?$", "").replaceFirst("/\\.(github|gitea|forgejo)(/workflows)?$", "");
        if (path.endsWith("/docs/CODEOWNERS")) {
            its = its.replaceFirst("/docs$", "");
        }
        return its.isEmpty() ? "/" : its;
    }

    /** Whether nothing written in it yet is a file somebody may begin. */
    public boolean begins() {
        return this == WORKFLOW || this == DEPENDABOT || this == IGNORE || this == ATTRIBUTES || this == OWNERS;
    }
}
