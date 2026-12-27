package com.kubo.logs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The commands a line of shell runs, one by one, each with its words as the shell would hand them to it: quotes gone, the
 * variables the line itself sets put in their place. Not a shell: what only running it would tell is left as {@link #UNKNOWN}.
 */
final class ShellSteps {

    /** Stands for what is not known without running the line, such as what another command printed. */
    static final String UNKNOWN = "\u0000";

    private static final Set<String> KEYWORDS = Set.of("if", "then", "else", "elif", "fi", "while", "until", "do", "done", "!", "{", "}",
            "time", "esac");
    private static final int DEEPEST = 6;

    /**
     * One command.
     *
     * @param words   its name and what follows, never empty unless it only writes a file
     * @param written the files its output goes to
     */
    record Step(List<String> words, List<String> written) {
    }

    private final String text;
    private final int depth;
    private final Map<String, String> known;
    private final Set<String> own;
    private final List<Step> steps;
    private int at;
    /** How many "case" are open. */
    private int cases;

    private ShellSteps(String text, int depth, Map<String, String> known, Set<String> own, List<Step> steps) {
        this.text = text;
        this.depth = depth;
        this.known = known;
        this.own = own;
        this.steps = steps;
    }

    /** The commands of a line, the ones inside others first. */
    static List<Step> of(String line) {
        List<Step> steps = new ArrayList<>();
        Set<String> own = new HashSet<>();
        Map<String, String> known = new HashMap<>();
        known.put("HOME", "~");
        new ShellSteps(line, 0, known, own, steps).read();
        // What the line defines itself is read where it is defined.
        steps.removeIf(step -> !step.words().isEmpty() && own.contains(step.words().getFirst()) && step.written().isEmpty());
        return steps;
    }

    private void read() {
        List<String> words = new ArrayList<>();
        List<String> written = new ArrayList<>();
        List<String> heredocs = new ArrayList<>();
        while (at < text.length()) {
            char c = text.charAt(at);
            if (c == ' ' || c == '\t' || c == '\r') {
                at++;
            } else if (c == '\\' && at + 1 < text.length() && text.charAt(at + 1) == '\n') {
                at += 2;
            } else if (c == '#') {
                while (at < text.length() && text.charAt(at) != '\n') {
                    at++;
                }
            } else if (c == '\n') {
                at++;
                end(words, written);
                heredocs.forEach(this::pass);
                heredocs.clear();
            } else if (c == ';' || c == '&' && !next('>') || c == '|') {
                boolean turn = c == ';' && next(';');
                at += turn ? 2 : 1;
                end(words, written);
                if (turn && cases > 0) {
                    patterns();
                }
            } else if (c == '(') {
                at++;
                if (next(0, ')') && words.size() == 1 && written.isEmpty()) {
                    // name() { ... }
                    at++;
                    own.add(words.getFirst());
                    words.clear();
                } else {
                    end(words, written);
                }
            } else if (c == ')') {
                at++;
                end(words, written);
            } else if (c == '>' || c == '<' || Character.isDigit(c) && redirects() || c == '&') {
                redirect(written, heredocs);
            } else {
                word(words);
            }
        }
        end(words, written);
    }

    private boolean next(char wanted) {
        return next(1, wanted);
    }

    private boolean next(int far, char wanted) {
        return at + far < text.length() && text.charAt(at + far) == wanted;
    }

    /** True for "2>", not for a word that starts with a figure. */
    private boolean redirects() {
        int to = at;
        while (to < text.length() && Character.isDigit(text.charAt(to))) {
            to++;
        }
        return to < text.length() && (text.charAt(to) == '>' || text.charAt(to) == '<') && (at == 0 || " \t;|&(".indexOf(text.charAt(at - 1)) >= 0);
    }

    /** Goes past "start | stop)" in a case: it is what is compared, not a command. */
    private void patterns() {
        while (at < text.length() && " \t\r\n;".indexOf(text.charAt(at)) >= 0) {
            at++;
        }
        if (text.startsWith("esac", at)) {
            return;
        }
        if (next(0, '(')) {
            at++;
        }
        while (at < text.length() && text.charAt(at) != ')') {
            int from = at;
            part();
            at = Math.max(at, from + (at == from ? 1 : 0));
        }
        at++;
    }

    private void redirect(List<String> written, List<String> heredocs) {
        while (at < text.length() && Character.isDigit(text.charAt(at)) || next(0, '&') && next('>')) {
            at++;
        }
        boolean out = next(0, '>');
        int from = at;
        while (at < text.length() && "<>|".indexOf(text.charAt(at)) >= 0) {
            at++;
        }
        int arrows = at - from;
        boolean here = !out && arrows == 2;
        if (here && next(0, '-')) {
            at++;
        }
        if (next(0, '&')) {
            // 2>&1: no file.
            at++;
            while (at < text.length() && (Character.isDigit(text.charAt(at)) || text.charAt(at) == '-')) {
                at++;
            }
            return;
        }
        while (at < text.length() && (text.charAt(at) == ' ' || text.charAt(at) == '\t')) {
            at++;
        }
        if (at < text.length() && text.charAt(at) == '(') {
            return;
        }
        String target = at < text.length() ? part() : "";
        if (here) {
            heredocs.add(target);
        } else if (out && !target.isEmpty()) {
            written.add(target);
        }
    }

    /** Goes past the text of a here-document, which is no command. */
    private void pass(String mark) {
        while (at < text.length()) {
            int end = text.indexOf('\n', at);
            String line = text.substring(at, end < 0 ? text.length() : end);
            at = end < 0 ? text.length() : end + 1;
            if (line.strip().equals(mark)) {
                return;
            }
        }
    }

    private void word(List<String> words) {
        int from = at;
        String word = part();
        if (at == from) {
            at++;
            return;
        }
        boolean bare = text.startsWith(word, from) && from + word.length() == at;
        if (words.isEmpty()) {
            if (bare && KEYWORDS.contains(word)) {
                cases -= word.equals("esac") && cases > 0 ? 1 : 0;
                return;
            }
            int equals = word.indexOf('=');
            if (equals > 0 && word.substring(0, equals).matches("[A-Za-z_][A-Za-z0-9_]*\\+?")) {
                known.put(word.substring(0, equals), word.substring(equals + 1));
                return;
            }
        }
        words.add(word);
        if (bare && word.equals("in") && words.size() == 3 && words.getFirst().equals("case")) {
            cases++;
            words.clear();
            patterns();
        }
    }

    private void end(List<String> words, List<String> written) {
        if (!words.isEmpty() || !written.isEmpty()) {
            String first = words.isEmpty() ? "" : words.getFirst();
            if (first.equals("for") || first.equals("case") || first.equals("select") || first.equals("function")) {
                // "for x in a b": what x is depends on the turn.
                if (words.size() > 1) {
                    known.put(words.get(1), words.size() == 4 ? words.get(3) : UNKNOWN);
                }
            } else {
                steps.add(new Step(List.copyOf(words), List.copyOf(written)));
            }
            words.clear();
            written.clear();
        }
    }

    /** One word, its quotes taken away and what it is made of put in it. */
    private String part() {
        StringBuilder word = new StringBuilder();
        while (at < text.length()) {
            char c = text.charAt(at);
            if (c == '\'') {
                int end = text.indexOf('\'', at + 1);
                word.append(text, at + 1, end < 0 ? text.length() : end);
                at = end < 0 ? text.length() : end + 1;
            } else if (c == '"') {
                at++;
                while (at < text.length() && text.charAt(at) != '"') {
                    piece(word, true);
                }
                at++;
            } else if (" \t\r\n;|&<>()".indexOf(c) >= 0) {
                break;
            } else {
                piece(word, false);
            }
        }
        return word.toString();
    }

    private void piece(StringBuilder word, boolean quoted) {
        char c = text.charAt(at);
        if (c == '\\' && at + 1 < text.length()) {
            char escaped = text.charAt(at + 1);
            if (quoted && "$`\"\\\n".indexOf(escaped) < 0) {
                word.append(c);
            }
            if (escaped != '\n') {
                word.append(escaped);
            }
            at += 2;
        } else if (c == '`') {
            int end = text.indexOf('`', at + 1);
            inside(text.substring(at + 1, end < 0 ? text.length() : end));
            word.append(UNKNOWN);
            at = end < 0 ? text.length() : end + 1;
        } else if (c == '$' && at + 1 < text.length()) {
            dollar(word);
        } else {
            word.append(c);
            at++;
        }
    }

    private void dollar(StringBuilder word) {
        char after = text.charAt(at + 1);
        if (after == '(') {
            boolean sum = next(2, '(');
            int end = closing(at + 1);
            if (!sum) {
                inside(text.substring(at + 2, Math.max(at + 2, end)));
            }
            word.append(UNKNOWN);
            at = Math.min(text.length(), end + 1);
        } else if (after == '{') {
            int end = text.indexOf('}', at);
            end = end < 0 ? text.length() : end;
            word.append(known.getOrDefault(text.substring(at + 2, end), UNKNOWN));
            at = Math.min(text.length(), end + 1);
        } else if (Character.isLetter(after) || after == '_') {
            int end = at + 1;
            while (end < text.length() && (Character.isLetterOrDigit(text.charAt(end)) || text.charAt(end) == '_')) {
                end++;
            }
            word.append(known.getOrDefault(text.substring(at + 1, end), UNKNOWN));
            at = end;
        } else if (after == '\'') {
            at++;
        } else if (Character.isDigit(after) || "@*#?$!-".indexOf(after) >= 0) {
            word.append(UNKNOWN);
            at += 2;
        } else {
            word.append('$');
            at++;
        }
    }

    /** Where the bracket opened here is closed, quotes counted. */
    private int closing(int open) {
        int deep = 0;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == '\'') {
                int end = text.indexOf('\'', i + 1);
                i = end < 0 ? text.length() : end;
            } else if (c == '(') {
                deep++;
            } else if (c == ')' && --deep == 0) {
                return i;
            }
        }
        return text.length();
    }

    private void inside(String line) {
        if (depth < DEEPEST) {
            new ShellSteps(line, depth + 1, known, own, steps).read();
        }
    }
}
