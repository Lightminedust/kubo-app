package com.kubo.shell;

import com.kubo.shell.ShellLexer.Token;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The steps of a script, the way its author laid them out: a comment names the lines under it, a blank line ends a
 * step, an {@code if} splits into its branches, a loop and a function hold their own steps. Each step knows its
 * lines, so a run can say which one it has reached and which branch it took.
 */
public final class ScriptSteps {

    public enum Shape { PLAIN, BLOCK, BRANCH, FUNCTION }

    /**
     * One step.
     *
     * @param from      its first line, counted from 1
     * @param to        its last line
     * @param depth     how deep inside blocks it sits
     * @param title     its comment, or the code that opens it; empty for a step that only sets variables
     * @param detail    the code that opens it, when the title is a comment; empty otherwise
     * @param strongest the strongest action of its own lines, or null
     * @param variables for a step that only sets variables, their names; empty otherwise
     */
    public record Step(int from, int to, int depth, Shape shape, String title, String detail,
                       ScriptReading.Act.Kind strongest, List<String> variables) {

        public boolean holds(int line) {
            return line >= from && line <= to;
        }
    }

    private static final int MOST = 120;
    private static final Set<String> OPENS = Set.of("if", "for", "while", "until", "case", "select", "{");
    private static final Set<String> CLOSES = Set.of("fi", "done", "esac", "}");
    private static final Pattern DECLARES =
            Pattern.compile("^(export|readonly|local|declare|typeset)((\\s+-[A-Za-z]+)*)\\s+");
    private static final Pattern SETS = Pattern.compile("^([A-Za-z_][A-Za-z0-9_]*)(\\[[^]]*])?(\\+?=)?");
    private static final Pattern FUNCTION = Pattern.compile("^([A-Za-z_][A-Za-z0-9_:.-]*)\\s*\\(\\s*\\)");

    private ScriptSteps() {
    }

    public static List<Step> of(String text, ScriptReading reading) {
        return new Builder(text == null ? "" : text, reading).build();
    }

    /** The innermost step holding a line, or -1. */
    public static int at(List<Step> steps, int line) {
        int found = -1;
        for (int k = 0; k < steps.size(); k++) {
            Step step = steps.get(k);
            if (step.holds(line) && (found < 0 || step.depth() >= steps.get(found).depth())) {
                found = k;
            }
        }
        return found;
    }

    /** The names a line sets, when setting them is all it does; null otherwise. */
    static List<String> sets(String line) {
        String rest = line.strip();
        boolean declared = false;
        Matcher declares = DECLARES.matcher(rest);
        if (declares.find()) {
            rest = rest.substring(declares.end());
            declared = true;
        }
        List<String> names = new ArrayList<>();
        while (!rest.isEmpty() && !rest.startsWith("#")) {
            Matcher name = SETS.matcher(rest);
            if (!name.find()) {
                return null;
            }
            if (name.group(3) == null) {
                if (!declared) {
                    return null;
                }
                rest = rest.substring(name.end());
            } else {
                rest = rest.substring(valueEnd(rest, name.end()));
            }
            names.add(name.group(1));
            if (!rest.isEmpty() && !Character.isWhitespace(rest.charAt(0)) && rest.charAt(0) != ';') {
                return null;
            }
            rest = rest.replaceFirst("^[\\s;]+", "");
        }
        return names.isEmpty() ? null : names;
    }

    /** Where a value ends: at the first space or ";" outside quotes, brackets and back quotes. */
    private static int valueEnd(String line, int from) {
        int depth = 0;
        char quote = 0;
        boolean tick = false;
        for (int i = from; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote == '\'') {
                if (c == '\'') {
                    quote = 0;
                }
                continue;
            }
            if (c == '\\') {
                i++;
            } else if (c == '"') {
                quote = quote == '"' ? 0 : '"';
            } else if (c == '\'' && quote == 0) {
                quote = '\'';
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth = Math.max(0, depth - 1);
            } else if (c == '`') {
                tick = !tick;
            } else if (quote == 0 && depth == 0 && !tick && (Character.isWhitespace(c) || c == ';')) {
                return i;
            }
        }
        return line.length();
    }

    private static final class Draft {
        int from;
        int to;
        final int depth;
        final Shape shape;
        final String title;
        final String detail;

        Draft(int from, int depth, Shape shape, String title, String detail) {
            this.from = from;
            this.to = from;
            this.depth = depth;
            this.shape = shape;
            this.title = title;
            this.detail = detail;
        }
    }

    private record Frame(String opener, Draft block) {
    }

    private static final class Builder {
        private final String text;
        private final ScriptReading reading;
        private final int[] starts;
        private final List<List<Token>> byLine = new ArrayList<>();
        private final boolean[] covered;
        private final List<Draft> drafts = new ArrayList<>();
        private final Deque<Frame> frames = new ArrayDeque<>();
        private Draft current;
        private String comment;
        private boolean commentOpen;
        private String waitingFunction;
        private int waitingLine;

        Builder(String text, ScriptReading reading) {
            this.text = text;
            this.reading = reading;
            List<Integer> found = new ArrayList<>();
            found.add(0);
            for (int k = 0; k < text.length(); k++) {
                if (text.charAt(k) == '\n') {
                    found.add(k + 1);
                }
            }
            starts = found.stream().mapToInt(Integer::intValue).toArray();
            covered = new boolean[starts.length];
            for (int k = 0; k < starts.length; k++) {
                byLine.add(new ArrayList<>());
            }
            for (Token token : ShellLexer.lex(text)) {
                int first = lineOf(token.start());
                byLine.get(first).add(token);
                int last = lineOf(Math.max(token.start(), token.end() - 1));
                for (int line = first + 1; line <= last && line < covered.length; line++) {
                    covered[line] = true;
                }
            }
        }

        List<Step> build() {
            for (int index = 0; index < starts.length && drafts.size() < MOST; index++) {
                line(index);
            }
            List<Step> steps = new ArrayList<>();
            for (Draft draft : drafts) {
                steps.add(finish(draft));
            }
            return List.copyOf(steps);
        }

        private void line(int index) {
            int line = index + 1;
            List<Token> tokens = byLine.get(index).stream()
                    .filter(token -> token.kind() != ShellLexer.Kind.SHEBANG).toList();
            if (tokens.isEmpty()) {
                if (covered[index]) {
                    if (current != null) {
                        current.to = line;
                    }
                } else {
                    current = null;
                    comment = null;
                    commentOpen = false;
                }
                return;
            }
            List<Token> code = tokens.stream().filter(token -> token.kind() != ShellLexer.Kind.COMMENT).toList();
            if (code.isEmpty() && tokens.get(0).text(text).startsWith("#!")) {
                // A #! line that is not on line 1 names nothing.
                return;
            }
            if (code.isEmpty()) {
                // A comment names what comes under it; of several lines of comment, the first says it.
                if (!commentOpen) {
                    comment = commentWords(tokens.get(0).text(text));
                }
                commentOpen = true;
                current = null;
                return;
            }
            commentOpen = false;
            String first = code.get(0).text(text);
            boolean keyword = code.get(0).kind() == ShellLexer.Kind.KEYWORD;
            int opens = 0;
            int closes = 0;
            String opener = null;
            for (Token token : code) {
                if (token.kind() != ShellLexer.Kind.KEYWORD) {
                    continue;
                }
                String word = token.text(text);
                if (OPENS.contains(word)) {
                    opens++;
                    if (opener == null) {
                        opener = word;
                    }
                } else if (CLOSES.contains(word)) {
                    closes++;
                }
            }
            String written = lineText(index).strip();

            if (keyword && (first.equals("then") || first.equals("do")) && code.size() == 1) {
                return;
            }
            if (written.matches(";;&?|;&")) {
                current = null;
                return;
            }
            if (closes > opens) {
                current = null;
                comment = null;
                for (int k = opens; k < closes; k++) {
                    Frame frame = frames.poll();
                    if (frame == null) {
                        break;
                    }
                    closeBranches(frame.block(), line);
                }
                return;
            }
            Frame top = frames.peek();
            if (keyword && (first.equals("else") || first.equals("elif")) && top != null
                    && top.opener().equals("if")) {
                current = null;
                add(line, frames.size() - 1, Shape.BRANCH, first.equals("else") ? "else" : header(written));
                return;
            }
            String function = functionName(code, written);
            if (function != null) {
                current = null;
                if (written.matches(".*\\{.*}\\s*;?\\s*(#.*)?")) {
                    // All on one line.
                    add(line, frames.size(), Shape.FUNCTION, "function " + function);
                    waitingFunction = null;
                } else if (opens > closes || written.matches(".*\\{\\s*(#.*)?")) {
                    frames.push(new Frame("function", add(line, frames.size(), Shape.FUNCTION,
                            "function " + function)));
                    waitingFunction = null;
                } else {
                    // "name()" alone: its body opens on the next line.
                    waitingFunction = function;
                    waitingLine = line;
                }
                return;
            }
            if (opens > closes) {
                current = null;
                Draft block;
                if (waitingFunction != null && first.equals("{")) {
                    block = add(line, frames.size(), Shape.FUNCTION, "function " + waitingFunction);
                    block.from = waitingLine;
                } else {
                    block = add(line, frames.size(), Shape.BLOCK, header(written));
                }
                waitingFunction = null;
                for (int k = closes; k < opens; k++) {
                    frames.push(new Frame(k == closes ? opener : "", block));
                }
                return;
            }
            waitingFunction = null;
            if (top != null && top.opener().equals("case") && !keyword
                    && written.matches("[^()\\s#][^()]*\\)(\\s.*)?")) {
                current = null;
                int close = written.indexOf(')');
                add(line, frames.size() - 1, Shape.BRANCH, written.substring(0, close + 1));
                String rest = written.substring(close + 1).strip();
                if (!rest.isEmpty() && !rest.matches(";;&?|;&")) {
                    current = add(line, frames.size(), Shape.PLAIN, rest.replaceAll("\\s*;;&?$", ""));
                    if (rest.endsWith(";;")) {
                        current = null;
                    }
                }
                return;
            }
            if (current == null) {
                current = add(line, frames.size(), Shape.PLAIN, null);
            }
            current.to = line;
            if (written.endsWith(";;")) {
                current = null;
            }
        }

        /** A new step; the comment above it, if any, names it, and what opens it becomes its detail. */
        private Draft add(int line, int depth, Shape shape, String opening) {
            Draft draft = comment == null
                    ? new Draft(line, depth, shape, opening, "")
                    : new Draft(line, depth, shape, comment, opening == null ? "" : opening);
            comment = null;
            drafts.add(draft);
            return draft;
        }

        /** A block ends on its closing line; its branches end where the next begins, the last where it ends. */
        private void closeBranches(Draft block, int end) {
            block.to = end;
            Draft branch = null;
            for (int k = drafts.indexOf(block) + 1; k < drafts.size(); k++) {
                Draft one = drafts.get(k);
                if (one.depth < block.depth) {
                    break;
                }
                if (one.depth == block.depth && one.shape == Shape.BRANCH) {
                    if (branch != null) {
                        branch.to = one.from - 1;
                    }
                    branch = one;
                }
            }
            if (branch != null) {
                branch.to = end - 1;
            }
        }

        private Step finish(Draft draft) {
            ScriptReading.Act.Kind strongest = null;
            int last = draft.shape == Shape.PLAIN ? draft.to : draft.from;
            for (int line = draft.from; line <= last; line++) {
                ScriptReading.Act.Kind kind = reading == null ? null : reading.lines().get(line);
                if (kind != null && (strongest == null || kind.ordinal() < strongest.ordinal())) {
                    strongest = kind;
                }
            }
            List<String> variables = draft.shape == Shape.PLAIN ? assigned(draft) : List.of();
            String title = draft.title;
            if (title == null) {
                title = variables.isEmpty() ? lineText(draft.from - 1).strip() : "";
            }
            return new Step(draft.from, Math.max(draft.from, draft.to), draft.depth, draft.shape,
                    shorten(ShellSecrets.mask(title)), shorten(ShellSecrets.mask(draft.detail)), strongest,
                    variables);
        }

        /** The variables a step sets, when setting them is all it does. */
        private List<String> assigned(Draft draft) {
            Set<String> names = new LinkedHashSet<>();
            for (int line = draft.from; line <= draft.to; line++) {
                if (byLine.get(line - 1).stream().allMatch(token -> token.kind() == ShellLexer.Kind.COMMENT)) {
                    continue;
                }
                List<String> set = sets(lineText(line - 1));
                if (set == null) {
                    return List.of();
                }
                names.addAll(set);
            }
            return List.copyOf(names);
        }

        private static String header(String written) {
            return written.replaceAll("\\s*;?\\s*(then|do)\\s*$", "").strip();
        }

        private String functionName(List<Token> code, String written) {
            String first = code.get(0).text(text);
            if (code.get(0).kind() == ShellLexer.Kind.KEYWORD && first.equals("function") && code.size() > 1) {
                return code.get(1).text(text).replaceAll("\\(.*", "");
            }
            Matcher named = FUNCTION.matcher(written);
            return named.find() ? named.group(1) : null;
        }

        private static String commentWords(String comment) {
            String words = comment.replaceFirst("^#+", "").strip();
            words = words.replaceAll("^[-=*#~_\\s]+", "").replaceAll("[-=*#~_\\s]+$", "").strip();
            return words.isEmpty() ? null : words;
        }

        private static String shorten(String words) {
            return words.length() <= 60 ? words : words.substring(0, 59) + "…";
        }

        private String lineText(int index) {
            if (index < 0 || index >= starts.length) {
                return "";
            }
            int end = index + 1 < starts.length ? starts[index + 1] - 1 : text.length();
            return text.substring(starts[index], Math.max(starts[index], end)).replace("\r", "");
        }

        private int lineOf(int offset) {
            int low = 0;
            int high = starts.length - 1;
            while (low < high) {
                int middle = (low + high + 1) >>> 1;
                if (starts[middle] <= offset) {
                    low = middle;
                } else {
                    high = middle - 1;
                }
            }
            return low;
        }
    }
}
