package com.kubo.ui.github.file;

import static com.kubo.i18n.Words.t;

import com.kubo.github.file.Flaw;
import com.kubo.github.file.GitKind;
import com.kubo.github.file.GitSettings;
import com.kubo.github.file.LineHints;
import com.kubo.github.file.Rules.Item;
import com.kubo.github.file.Rules.Rule;
import com.kubo.github.file.SettingsBook;
import java.util.List;

/** The lines of a file of git in the words of somebody who never wrote one. */
final class LineWords {

    private LineWords() {
    }

    /** Which files a pattern is about, empty when the pattern says it as well. */
    static String about(Rule rule) {
        String its = rule.pattern().replaceFirst("/$", "");
        boolean here = rule.here();
        String name = its.replaceFirst("^/", "").replaceFirst("^\\*\\*/", "");
        if (name.equals("*") || name.equals("**")) {
            return t("everything");
        }
        if (name.matches(".+/\\*{1,2}") && !name.substring(0, name.lastIndexOf('/')).contains("*")) {
            return t("all that is in {0}", name.substring(0, name.lastIndexOf('/')));
        }
        if (name.matches("\\*[^*?\\[]+")) {
            return t("names that end in {0}", name.substring(1));
        }
        if (name.matches("[^*?\\[]+\\*") && !name.contains("/")) {
            return t("names that begin with {0}", name.substring(0, name.length() - 1));
        }
        if (name.matches(".*[*?\\[].*")) {
            return "";
        }
        return rule.folder() ? here ? t("this folder only") : t("every folder of this name") : here ? t("this one only") : t("wherever it is");
    }

    static String many(List<Item> all) {
        long folders = all.stream().filter(Item::folder).count();
        long files = all.size() - folders;
        String some = files == 1 ? t("1 file") : t("{0} files", files);
        return folders == 0 ? some : (folders == 1 ? t("1 folder") : t("{0} folders", folders)) + (files == 0 ? "" : ", " + some);
    }

    static String kind(GitKind kind) {
        return switch (kind) {
            case IGNORE -> t("nothing is held back");
            case OWNERS -> t("nobody is asked");
            default -> t("nothing is said");
        };
    }

    static String ways(Rule rule) {
        List<String> all = rule.said().stream().filter(one -> !one.matches("(diff|merge)=lfs") && !(one.equals("-text")
                && rule.said().contains("filter=lfs")) && !(one.equals("text") && rule.said().stream().anyMatch(its -> its.startsWith("eol="))))
                .map(LineHints::way).toList();
        return String.join(", ", all);
    }

    // The settings of git

    static String pulls(GitSettings its) {
        String rebase = its.value("pull", "", "rebase");
        return rebase.matches("true|merges") ? t("yours after theirs") : its.value("pull", "", "ff").equals("only") ? t("refused when both moved")
                : rebase.equals("false") ? t("joined by a commit") : t("not said here");
    }

    static String keeps(String helper) {
        return helper.isEmpty() ? t("asked each time") : helper.startsWith("cache") ? t("in memory only") : helper.startsWith("store")
                ? t("in a file") : helper.contains("gh auth") ? t("by gh") : helper;
    }

    // What Dependabot looks after

    static String often(String every) {
        return switch (every) {
            case "daily" -> t("every working day");
            case "weekly" -> t("every week");
            case "monthly" -> t("every month");
            case "quarterly" -> t("every quarter");
            case "semiannually" -> t("twice a year");
            case "yearly" -> t("every year");
            case "" -> t("not said how often");
            default -> every;
        };
    }

    static String day(String day) {
        return switch (day) {
            case "monday" -> t("monday");
            case "tuesday" -> t("tuesday");
            case "wednesday" -> t("wednesday");
            case "thursday" -> t("thursday");
            case "friday" -> t("friday");
            case "saturday" -> t("saturday");
            case "sunday" -> t("sunday");
            default -> day;
        };
    }

    /** The kinds whose name says nothing to somebody who does not use them. */
    static String packages(String kind) {
        return switch (kind) {
            case "github-actions" -> t("the actions of the workflows");
            case "docker" -> t("the images of the Dockerfiles");
            case "docker-compose" -> t("the images of the compose files");
            case "gitsubmodule" -> t("the repositories inside");
            case "npm" -> "node";
            case "pip", "uv" -> "python";
            case "composer" -> "php";
            case "gradle", "maven" -> "java";
            case "gomod" -> "go";
            case "cargo" -> "rust";
            case "bundler" -> "ruby";
            case "nuget", "dotnet-sdk" -> ".net";
            default -> "";
        };
    }

    static String section(String section) {
        com.kubo.docker.Book.Term its = SettingsBook.book().under(List.of()).stream().filter(one -> one.key().equalsIgnoreCase(section)).findFirst()
                .orElse(null);
        return its == null ? "" : its.said();
    }

    static String said(Flaw flaw) {
        String key = flaw.key();
        String said = flaw.said();
        return switch (flaw.what()) {
            case BROKEN -> said.isEmpty() ? t("line {0} cannot be read", flaw.line()) : t("line {0}: {1}", flaw.line(), said);
            case UNKNOWN -> t("{0} is not known, {1} is", key, said);
            case NOT_HELD -> said.isEmpty() ? t("{0} goes to github with the next commit", key) : t("{0} is followed by git", key);
            case FOLLOWED -> said.matches("\\d+") ? t("{0} holds nothing back for {1} files: git follows them already", key, said)
                    : t("{0} does not hold {1} back: git follows it already", key, said);
            case TWICE -> t("{0} is there twice", key);
            case SPACE -> t("the words after {0} are read as part of the name", said);
            case UNDER_HELD -> t("{0} brings nothing back: git does not look in {1}", key, said);
            case NO_OWNER -> t("{0} asks nobody", key);
            case BAD_OWNER -> t("{0} is no account of github", key);
            case COVERED -> t("{0} comes after {1} others, they never count", key, said);
            case NOT_TAKEN -> t("github does not read {0} here", key);
            case NO_KIND -> t("it does not say what kind of packages");
            case NO_FOLDER -> t("{0} says no folder", key);
            case NO_INTERVAL -> t("{0} does not say how often", key);
            case TOKEN -> t("a password stands in the address of {0}", key);
            case PLAIN_HTTP -> t("{0} is reached without encryption", key);
            case KEPT_OPEN -> t("passwords are kept in a file without a lock");
            case ANY_FOLDER -> t("it trusts the repositories of anybody");
            case NO_CHECK -> t("it does not check whom it talks to");
            case NO_REMOTE -> t("{0} follows {1}, that is not there", key, said);
            default -> key;
        };
    }

    /** The word of what puts it right, null when somebody has to choose. */
    static String cure(Flaw flaw) {
        if (flaw.what() == Flaw.What.FOLLOWED) {
            return t("stop following");
        }
        if (flaw.cure() == null) {
            return null;
        }
        return switch (flaw.what()) {
            case UNKNOWN, BAD_OWNER -> flaw.said();
            case NOT_HELD -> t("hold it back");
            case TWICE, NOT_TAKEN -> t("take one out");
            case SPACE -> t("put them above");
            case UNDER_HELD -> t("look in it");
            case COVERED -> t("put it first");
            case NO_KIND, NO_FOLDER, NO_INTERVAL -> flaw.said();
            case TOKEN -> t("take it out");
            case PLAIN_HTTP -> "https";
            case KEPT_OPEN -> t("in memory only");
            case ANY_FOLDER -> t("take it out");
            case NO_CHECK -> com.kubo.i18n.Words.context("git", "check");
            default -> t("fix");
        };
    }
}
