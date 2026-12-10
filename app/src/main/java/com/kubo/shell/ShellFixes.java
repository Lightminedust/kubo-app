package com.kubo.shell;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The changes that answer what {@link ScriptReading} finds: each one small, on the lines concerned only, so it
 * can be undone like any typing.
 */
public final class ShellFixes {

    private ShellFixes() {
    }

    /** Windows line endings gone: bash reads the "\r" as part of every last word. */
    public static String toLf(String text) {
        return text.replace("\r\n", "\n").replace("\r", "\n");
    }

    /** A first line saying which shell reads it. */
    public static String withShebang(String text, String interpreter) {
        if (text.startsWith("#!")) {
            return text;
        }
        return shebang(interpreter) + "\n" + text;
    }

    public static String shebang(String interpreter) {
        return switch (interpreter == null ? "" : interpreter) {
            case "sh", "dash" -> "#!/bin/sh";
            case "zsh", "ksh", "python3", "python", "perl", "node", "php", "ruby" -> "#!/usr/bin/env " + interpreter;
            default -> "#!/usr/bin/env bash";
        };
    }

    /** "set -euo pipefail" (bash) or "set -eu" (sh) under the first line, unless already there. */
    public static String withStrictMode(String text, String interpreter) {
        if (text.lines().anyMatch(line -> line.strip().matches("set\\s+-[a-z]*e[a-z]*.*|set\\s+-o\\s+errexit.*"))) {
            return text;
        }
        ShellRecipes.Recipe strict = ShellRecipes.find("strict", interpreter, "");
        return ShellRecipes.insert(text, ShellRecipes.placeOf(strict, text, 0), strict.text());
    }

    /** The text with what comes before its #! line taken away, blank lines or an invisible mark: #! is line 1. */
    public static String shebangFirst(String text) {
        int at = text.indexOf("#!");
        if (at <= 0 || !text.substring(0, at).replace("\uFEFF", "").isBlank()) {
            return text;
        }
        return text.substring(at);
    }

    /**
     * The line with each bare use of this variable put in double quotes, the use alone: a glob, a ~ or a brace
     * around it stays outside and keeps working, so {@code rm -f $DIR/old/*} becomes {@code rm -f "$DIR"/old/*}.
     * Empty when there is nothing to change.
     *
     * @param variable as found: "$NAME"
     */
    public static Optional<String> quoted(String line, String variable) {
        String name = variable.startsWith("$") ? variable.substring(1) : variable;
        String quotedName = Pattern.quote(name);
        Pattern use = Pattern.compile("\\$\\{" + quotedName + "(?:[:#%/^,@][^}]*)?}|\\$" + quotedName
                + "(?![A-Za-z0-9_])");
        Matcher matcher = use.matcher(line);
        StringBuilder out = new StringBuilder();
        boolean changed = false;
        while (matcher.find()) {
            if (inQuotes(line, matcher.start()) || escaped(line, matcher.start())) {
                continue;
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement("\"" + matcher.group() + "\""));
            changed = true;
        }
        matcher.appendTail(out);
        return changed ? Optional.of(out.toString()) : Optional.empty();
    }

    private static boolean escaped(String line, int at) {
        int slashes = 0;
        for (int k = at - 1; k >= 0 && line.charAt(k) == '\\'; k--) {
            slashes++;
        }
        return slashes % 2 == 1;
    }

    /**
     * The line with "$NAME" written "${NAME:?}": empty or unset, the shell stops there instead of running the
     * command on what is left of the path.
     */
    public static Optional<String> guarded(String line, String variable) {
        String name = variable.startsWith("$") ? variable.substring(1) : variable;
        String quoted = Pattern.quote(name);
        String changed = line.replaceAll("\\$\\{" + quoted + "}", Matcher.quoteReplacement("${" + name + ":?}"))
                .replaceAll("\\$" + quoted + "(?![A-Za-z0-9_])", Matcher.quoteReplacement("${" + name + ":?}"));
        return changed.equals(line) ? Optional.empty() : Optional.of(changed);
    }

    /** "cd x" made "cd x || exit 1", before any comment on the line. Empty when the line is not a plain cd. */
    public static Optional<String> cdChecked(String line) {
        String code = line;
        String comment = "";
        int hash = commentAt(line);
        if (hash >= 0) {
            code = line.substring(0, hash);
            comment = line.substring(hash);
        }
        String stripped = code.strip();
        if (!stripped.matches("(cd|pushd)(\\s.*)?") || stripped.matches(".*(;|&&|\\|\\||\\|).*")) {
            return Optional.empty();
        }
        return Optional.of(code.stripTrailing() + " || exit 1" + (comment.isEmpty() ? "" : "  " + comment));
    }

    /** Where a comment starts on a line, outside quotes; -1 for none. */
    static int commentAt(String line) {
        boolean single = false;
        boolean dbl = false;
        for (int k = 0; k < line.length(); k++) {
            char c = line.charAt(k);
            if (c == '\\' && !single) {
                k++;
            } else if (c == '\'' && !dbl) {
                single = !single;
            } else if (c == '"' && !single) {
                dbl = !dbl;
            } else if (c == '#' && !single && !dbl && (k == 0 || Character.isWhitespace(line.charAt(k - 1)))) {
                return k;
            }
        }
        return -1;
    }

    private static boolean inQuotes(String line, int at) {
        boolean single = false;
        boolean dbl = false;
        for (int k = 0; k < at && k < line.length(); k++) {
            char c = line.charAt(k);
            if (c == '\\' && !single) {
                k++;
            } else if (c == '\'' && !dbl) {
                single = !single;
            } else if (c == '"' && !single) {
                dbl = !dbl;
            }
        }
        return single || dbl;
    }

    /** The text with one line (counted from 1) put in place of what it was. */
    public static String withLine(String text, int line, String replacement) {
        int start = 0;
        for (int k = 1; k < line; k++) {
            int next = text.indexOf('\n', start);
            if (next < 0) {
                return text;
            }
            start = next + 1;
        }
        int end = text.indexOf('\n', start);
        end = end < 0 ? text.length() : end;
        boolean cr = end > start && text.charAt(end - 1) == '\r';
        return text.substring(0, start) + replacement + (cr ? "\r" : "") + text.substring(end);
    }

    /** One line of the text, counted from 1, without its "\r". */
    public static String line(String text, int line) {
        int start = 0;
        for (int k = 1; k < line; k++) {
            int next = text.indexOf('\n', start);
            if (next < 0) {
                return "";
            }
            start = next + 1;
        }
        int end = text.indexOf('\n', start);
        String found = text.substring(start, end < 0 ? text.length() : end);
        return found.endsWith("\r") ? found.substring(0, found.length() - 1) : found;
    }
}
