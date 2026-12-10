package com.kubo.shell;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/**
 * Cuts a shell script into the pieces a reader tells apart: comments, keywords, the command each line runs, its
 * options, strings, variables, substitutions, redirections and the paths they lead to. Written for text being
 * typed: an open quote or a missing "fi" never fails, the rest of the text is simply read as what it then is.
 */
public final class ShellLexer {

    public enum Kind {
        SHEBANG, COMMENT, KEYWORD, COMMAND, OPTION, STRING, VARIABLE, SUBSTITUTION, OPERATOR, REDIRECT, NUMBER,
        ASSIGN, PATH, HEREDOC, WORD
    }

    /**
     * One piece.
     *
     * @param quoted for a variable, true when it sits inside double quotes
     */
    public record Token(int start, int end, Kind kind, boolean quoted) {

        public Token(int start, int end, Kind kind) {
            this(start, end, kind, false);
        }

        public String text(String source) {
            return source.substring(start, end);
        }
    }

    public static final Set<String> KEYWORDS = Set.of("if", "then", "else", "elif", "fi", "for", "while", "until",
            "do", "done", "case", "esac", "in", "function", "select", "time", "!", "{", "}", "[[", "]]", "coproc");
    /** Keywords after which the next word is a command again. */
    private static final Set<String> LEADING = Set.of("if", "then", "else", "elif", "while", "until", "do", "!",
            "{", "time", "coproc");
    /** Words that run the command after them, which is the one that says what the line does. */
    static final Set<String> PREFIXES = Set.of("sudo", "env", "nohup", "exec", "command", "builtin", "nice",
            "ionice", "stdbuf", "xargs", "timeout", "doas", "chronic", "unbuffer");

    private final String text;
    private final List<Token> tokens = new ArrayList<>();
    private final Deque<String> heredocs = new ArrayDeque<>();
    private final Deque<Boolean> heredocDash = new ArrayDeque<>();
    private int i;
    private boolean commandNext = true;
    private boolean redirectNext;
    private String lastKeyword = "";
    private int parens;
    /** How many "case" are open: after ";;" comes a pattern, not a command. */
    private int cases;
    /** True where a case pattern is expected: after "in" and after each ";;". */
    private boolean pattern;
    private final Deque<Integer> substitutions = new ArrayDeque<>();
    /** The prefix just read ("sudo", "nice"...): its own options come before the command it runs. */
    private String prefix;
    /** True when the word that comes is the value of the prefix's option: "sudo -u www-data". */
    private boolean prefixValue;

    private ShellLexer(String text) {
        this.text = text;
    }

    public static List<Token> lex(String text) {
        ShellLexer lexer = new ShellLexer(text == null ? "" : text);
        lexer.run();
        return lexer.tokens;
    }

    private void run() {
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (c == '\n') {
                i++;
                commandNext = true;
                redirectNext = false;
                prefix = null;
                readHeredocs();
                continue;
            }
            if (c == ' ' || c == '\t' || c == '\r') {
                i++;
                continue;
            }
            if (c == '\\' && i + 1 < n && text.charAt(i + 1) == '\n') {
                i += 2;
                continue;
            }
            if (c == '#') {
                int end = lineEnd(i);
                tokens.add(new Token(i, end, i == 0 && i + 1 < n && text.charAt(i + 1) == '!' ? Kind.SHEBANG
                        : Kind.COMMENT));
                i = end;
                continue;
            }
            if (operator()) {
                prefix = null;
                continue;
            }
            word();
        }
    }

    /** Operators and redirections; false when what is here is a word. */
    private boolean operator() {
        char c = text.charAt(i);
        int n = text.length();
        // Redirections, with the stream number written before them: 2>, 2>&1, &>, >>, <, <<, <<<.
        int start = i;
        int j = i;
        while (j < n && Character.isDigit(text.charAt(j))) {
            j++;
        }
        if (j < n && (text.charAt(j) == '>' || text.charAt(j) == '<') && (j == i || j - i <= 2)) {
            if (j < n && text.charAt(j) == '<' && j + 1 < n && text.charAt(j + 1) == '(') {
                // A process substitution: a command whose output is read as a file.
                tokens.add(new Token(start, j + 2, Kind.SUBSTITUTION));
                i = j + 2;
                substitutions.push(++parens);
                commandNext = true;
                return true;
            }
            boolean heredoc = text.startsWith("<<", j) && !text.startsWith("<<<", j);
            int end = j + 1;
            while (end < n && (text.charAt(end) == '>' || text.charAt(end) == '<' || text.charAt(end) == '&'
                    || text.charAt(end) == '|' || text.charAt(end) == '-' && heredoc)) {
                end++;
            }
            // 2>&1: the stream it goes to is part of the redirection.
            while (end < n && Character.isDigit(text.charAt(end)) && text.charAt(end - 1) == '&') {
                end++;
            }
            tokens.add(new Token(start, end, Kind.REDIRECT));
            i = end;
            if (heredoc) {
                delimiter(text.substring(j, end).contains("-"));
            } else {
                redirectNext = !text.substring(j, end).matches(".*&\\d*$") || text.substring(j, end).equals("&>");
            }
            return true;
        }
        if (c == '&' && i + 1 < n && text.charAt(i + 1) == '>') {
            tokens.add(new Token(i, i + (i + 2 < n && text.charAt(i + 2) == '>' ? 3 : 2), Kind.REDIRECT));
            i = tokens.get(tokens.size() - 1).end();
            redirectNext = true;
            return true;
        }
        String two = i + 1 < n ? text.substring(i, i + 2) : "";
        if (two.equals("&&") || two.equals("||") || two.equals(";;") || two.equals("|&") || two.equals(";&")) {
            int end = i + 2;
            if (two.equals(";;") && end < n && text.charAt(end) == '&') {
                end++;
            }
            tokens.add(new Token(i, end, Kind.OPERATOR));
            i = end;
            commandNext = true;
            pattern |= two.startsWith(";") && cases > 0;
            return true;
        }
        if (c == ';' || c == '|' || c == '&') {
            tokens.add(new Token(i, i + 1, Kind.OPERATOR));
            i++;
            commandNext = true;
            return true;
        }
        if (c == '(') {
            boolean function = i + 1 < n && text.charAt(i + 1) == ')';
            tokens.add(new Token(i, i + (function ? 2 : 1), Kind.OPERATOR));
            i += function ? 2 : 1;
            parens++;
            if (function) {
                parens--;
            }
            commandNext = true;
            return true;
        }
        if (c == ')') {
            boolean closes = !substitutions.isEmpty() && substitutions.peek() == parens;
            if (closes) {
                substitutions.pop();
            }
            tokens.add(new Token(i, i + 1, closes ? Kind.SUBSTITUTION : Kind.OPERATOR));
            parens = Math.max(0, parens - 1);
            i++;
            // After a case pattern, the command comes; after a substitution, more words of the command may follow.
            commandNext = pattern || !closes;
            pattern = false;
            return true;
        }
        if (c == '`') {
            tokens.add(new Token(i, i + 1, Kind.SUBSTITUTION));
            i++;
            commandNext = true;
            return true;
        }
        return false;
    }

    /** The word after {@code <<}: the line that ends the text that follows. */
    private void delimiter(boolean dash) {
        int n = text.length();
        while (i < n && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) {
            i++;
        }
        int start = i;
        StringBuilder word = new StringBuilder();
        while (i < n && " \t\n;|&<>()".indexOf(text.charAt(i)) < 0) {
            char c = text.charAt(i);
            if (c != '\'' && c != '"' && c != '\\') {
                word.append(c);
            }
            i++;
        }
        if (i > start) {
            tokens.add(new Token(start, i, Kind.STRING));
            heredocs.add(word.toString());
            heredocDash.add(dash);
        }
    }

    /** At the start of a line: the text of each here-document opened on the line before, up to its end line. */
    private void readHeredocs() {
        int n = text.length();
        while (!heredocs.isEmpty() && i < n) {
            String end = heredocs.poll();
            boolean dash = heredocDash.poll();
            int start = i;
            int at = i;
            boolean found = false;
            while (at < n) {
                int lineEnd = lineEnd(at);
                String line = text.substring(at, lineEnd);
                if (line.endsWith("\r")) {
                    line = line.substring(0, line.length() - 1);
                }
                if ((dash ? line.replaceFirst("^\t+", "") : line).equals(end)) {
                    tokens.add(new Token(start, lineEnd, Kind.HEREDOC));
                    i = Math.min(n, lineEnd + 1);
                    found = true;
                    break;
                }
                at = lineEnd + 1;
            }
            if (!found) {
                tokens.add(new Token(start, n, Kind.HEREDOC));
                i = n;
            }
        }
        heredocs.clear();
        heredocDash.clear();
    }

    /** One word, which may be made of several pieces: plain text, strings, variables. */
    private void word() {
        int n = text.length();
        int start = i;
        boolean atCommand = commandNext && !(pattern && !text.startsWith("esac", i));
        // After "sudo", "nice"...: their own options, and the value some take, come before the command.
        boolean prefixPart = false;
        if (atCommand && prefix != null) {
            char first = text.charAt(i);
            if (prefixValue || first == '-' || prefix.equals("timeout") && Character.isDigit(first)) {
                atCommand = false;
                prefixPart = true;
            }
        }
        boolean opened = false;
        boolean target = redirectNext;
        redirectNext = false;
        // The plain part of the word sets its kind; quotes and variables inside keep theirs.
        Kind plain = null;
        StringBuilder plainText = new StringBuilder();
        int plainStart = -1;
        boolean assignment = false;
        while (i < n) {
            char c = text.charAt(i);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == ';' || c == '|' || c == '&' || c == ')'
                    || c == '(' || c == '`' || c == '<' || c == '>') {
                break;
            }
            if (c == '\\' && i + 1 < n) {
                if (plainStart < 0) {
                    plainStart = i;
                }
                plainText.append(text, i, i + 2);
                i += 2;
                continue;
            }
            if (c == '\'' || c == '"' || c == '$' && i + 1 < n && "{(@#?$!*-_0123456789".indexOf(text.charAt(i + 1)) >= 0
                    || c == '$' && i + 1 < n && Character.isLetter(text.charAt(i + 1))) {
                if (plainStart >= 0) {
                    plain = flush(plainStart, plainText.toString(), atCommand && plain == null, target, plain);
                    assignment |= plain == Kind.ASSIGN;
                    plainStart = -1;
                    plainText.setLength(0);
                }
                if (c == '\'') {
                    single();
                } else if (c == '"') {
                    dbl();
                } else {
                    opened = variable(false);
                }
                if (plain == null) {
                    plain = Kind.WORD;
                }
                if (opened) {
                    // "$(": the command inside is read next, as a command.
                    break;
                }
                continue;
            }
            if (plainStart < 0) {
                plainStart = i;
            }
            plainText.append(c);
            i++;
            // NAME=value: the name and its "=" are the assignment, what follows is its value.
            if (c == '=' && atCommand && plain == null && plainText.toString().matches("[A-Za-z_][A-Za-z0-9_]*(\\[[^]]*])?\\+?=")) {
                tokens.add(new Token(plainStart, i, Kind.ASSIGN));
                plain = Kind.ASSIGN;
                assignment = true;
                plainStart = -1;
                plainText.setLength(0);
            }
        }
        if (plainStart >= 0) {
            plain = flush(plainStart, plainText.toString(), atCommand && plain == null, target, plain);
        }
        if (i == start) {
            // Nothing could be read here: a lone character, kept as it is.
            tokens.add(new Token(i, i + 1, Kind.WORD));
            i++;
            return;
        }
        String whole = text.substring(start, i);
        if (opened) {
            commandNext = true;
            return;
        }
        if (prefixPart) {
            prefixValue = !prefixValue && takesValue(prefix, whole);
            commandNext = true;
            return;
        }
        if (atCommand) {
            prefixValue = false;
            prefix = assignment ? prefix : PREFIXES.contains(whole) ? whole : null;
            if (assignment) {
                commandNext = true;
            } else if (KEYWORDS.contains(whole)) {
                commandNext = LEADING.contains(whole);
                if (whole.equals("case")) {
                    cases++;
                } else if (whole.equals("esac")) {
                    cases = Math.max(0, cases - 1);
                    pattern = false;
                }
                if (whole.equals("in") || whole.equals("case") || whole.equals("for") || whole.equals("select")
                        || whole.equals("function")) {
                    commandNext = whole.equals("in") && lastKeyword.equals("case");
                }
                lastKeyword = whole;
            } else {
                commandNext = PREFIXES.contains(whole) || whole.equals("then") || whole.equals("do");
                if (!PREFIXES.contains(whole)) {
                    lastKeyword = "";
                }
            }
        } else if (whole.equals("esac") && cases > 0) {
            retag(start, Kind.KEYWORD);
            cases--;
            lastKeyword = "";
        } else if (whole.equals("in") && (lastKeyword.equals("for") || lastKeyword.equals("case")
                || lastKeyword.equals("select"))) {
            // "for x in", "case $x in": the "in" is part of the statement.
            retag(start, Kind.KEYWORD);
            if (lastKeyword.equals("case")) {
                commandNext = false;
                pattern = true;
            }
            lastKeyword = "in";
        } else if ((lastKeyword.equals("for") || lastKeyword.equals("select")) && whole.matches("[A-Za-z_]\\w*")) {
            retag(start, Kind.VARIABLE);
        }
    }

    /** True for a prefix's option followed by its value: "sudo -u www-data", "nice -n 10". */
    static boolean takesValue(String prefix, String option) {
        return switch (prefix) {
            case "sudo", "doas" -> option.matches("-[ugCDhpRrTt]");
            case "nice" -> option.equals("-n");
            case "ionice" -> option.matches("-[cnp]");
            case "timeout" -> option.matches("-[sk]");
            case "xargs" -> option.matches("-[nIPdLsEa]");
            case "env" -> option.matches("-[uSC]");
            default -> false;
        };
    }

    /** The plain part of a word: its kind from where it stands and how it looks. */
    private Kind flush(int at, String piece, boolean command, boolean target, Kind before) {
        Kind kind;
        if (before != null && before != Kind.WORD && before != Kind.ASSIGN) {
            kind = before;
        } else if (command) {
            kind = KEYWORDS.contains(piece) && isWholeWord(at, piece) ? Kind.KEYWORD : Kind.COMMAND;
        } else if (before == Kind.ASSIGN) {
            kind = looksLikePath(piece) ? Kind.PATH : piece.matches("-?\\d+") ? Kind.NUMBER : Kind.WORD;
        } else if (target || looksLikePath(piece)) {
            kind = Kind.PATH;
        } else if (piece.startsWith("-") && piece.length() > 1 && at > 0 && isWordStart(at)) {
            kind = Kind.OPTION;
        } else if (piece.matches("\\d+") && isWordStart(at)) {
            kind = Kind.NUMBER;
        } else {
            kind = Kind.WORD;
        }
        tokens.add(new Token(at, at + piece.length(), kind));
        return kind == Kind.KEYWORD ? Kind.KEYWORD : kind;
    }

    private boolean isWholeWord(int at, String piece) {
        int end = at + piece.length();
        return end >= text.length() || " \t\n\r;|&)".indexOf(text.charAt(end)) >= 0;
    }

    private boolean isWordStart(int at) {
        return at == 0 || " \t\n\r;|&(".indexOf(text.charAt(at - 1)) >= 0 || text.charAt(at - 1) == '=';
    }

    static boolean looksLikePath(String piece) {
        return piece.startsWith("/") && piece.length() > 1 || piece.startsWith("~/") || piece.equals("~")
                || piece.startsWith("./") || piece.startsWith("../");
    }

    private void retag(int start, Kind kind) {
        for (int k = tokens.size() - 1; k >= 0; k--) {
            Token token = tokens.get(k);
            if (token.start() == start) {
                tokens.set(k, new Token(token.start(), token.end(), kind, token.quoted()));
                return;
            }
            if (token.start() < start) {
                return;
            }
        }
    }

    private void single() {
        int n = text.length();
        int start = i;
        i++;
        while (i < n && text.charAt(i) != '\'') {
            i++;
        }
        i = Math.min(n, i + 1);
        tokens.add(new Token(start, i, Kind.STRING));
    }

    /** A double-quoted string: its variables and substitutions stand out of it. */
    private void dbl() {
        int n = text.length();
        int start = i;
        i++;
        int piece = start;
        while (i < n && text.charAt(i) != '"') {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < n) {
                i += 2;
                continue;
            }
            if (c == '$' && i + 1 < n && (Character.isLetter(text.charAt(i + 1))
                    || "{(@#?$!*_0123456789".indexOf(text.charAt(i + 1)) >= 0) || c == '`') {
                if (i > piece) {
                    tokens.add(new Token(piece, i, Kind.STRING));
                }
                if (c == '`') {
                    int end = text.indexOf('`', i + 1);
                    end = end < 0 ? n : end + 1;
                    tokens.add(new Token(i, end, Kind.SUBSTITUTION, true));
                    i = end;
                } else {
                    variable(true);
                }
                piece = i;
                continue;
            }
            i++;
        }
        i = Math.min(n, i + 1);
        if (i > piece) {
            tokens.add(new Token(piece, i, Kind.STRING));
        }
    }

    /** $NAME, ${...}, $(...), $((...)), $1, $@ and the like; true when it opened "$(" whose command follows. */
    private boolean variable(boolean quoted) {
        int n = text.length();
        int start = i;
        char next = text.charAt(i + 1);
        if (next == '(') {
            int depth = 0;
            int j = i + 1;
            boolean arithmetic = j + 1 < n && text.charAt(j + 1) == '(';
            if (!quoted && !arithmetic) {
                tokens.add(new Token(start, start + 2, Kind.SUBSTITUTION));
                i = start + 2;
                substitutions.push(++parens);
                commandNext = true;
                return true;
            }
            while (j < n) {
                char c = text.charAt(j);
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth--;
                    if (depth == 0) {
                        j++;
                        break;
                    }
                } else if (c == '\n' && !quoted && !arithmetic) {
                    break;
                }
                j++;
            }
            tokens.add(new Token(start, j, arithmetic ? Kind.VARIABLE : Kind.SUBSTITUTION, quoted));
            i = j;
            return false;
        }
        if (next == '{') {
            int depth = 0;
            int j = i + 1;
            while (j < n) {
                char c = text.charAt(j);
                if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                    if (depth == 0) {
                        j++;
                        break;
                    }
                } else if (c == '\n') {
                    break;
                }
                j++;
            }
            tokens.add(new Token(start, j, Kind.VARIABLE, quoted));
            i = j;
            return false;
        }
        int j = i + 1;
        if (Character.isLetter(next) || next == '_') {
            while (j < n && (Character.isLetterOrDigit(text.charAt(j)) || text.charAt(j) == '_')) {
                j++;
            }
        } else {
            j++;
        }
        tokens.add(new Token(start, j, Kind.VARIABLE, quoted));
        i = j;
        return false;
    }

    private int lineEnd(int from) {
        int end = text.indexOf('\n', from);
        return end < 0 ? text.length() : end;
    }
}
