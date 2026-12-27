package com.kubo.docker;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a Dockerfile makes: one stage or several, each of them a pile of steps over an image or over another stage. The last one is the
 * image, the others are only there to make it.
 *
 * @param steps  all of them in the order they are written, those that start a stage included
 * @param broken why nothing can be built from it, null when something can
 */
public record Dockerfile(List<Step> steps, List<Stage> stages, Why broken) {

    public enum Why { EMPTY, NO_BASE }

    /** What makes a step run again: nothing of the folder, files that seldom change, or the code itself. */
    public enum Again { NEVER, FILES, CODE }

    /** The words Docker knows. */
    public static final List<String> WORDS = List.of("FROM", "RUN", "COPY", "ADD", "WORKDIR", "ENV", "ARG", "EXPOSE", "USER", "CMD", "ENTRYPOINT",
            "HEALTHCHECK",
            "VOLUME", "LABEL", "STOPSIGNAL", "SHELL", "ONBUILD", "MAINTAINER");

    private static final Pattern ORDER = Pattern.compile("^\\s*(\\S+)\\s*(.*)$", Pattern.DOTALL);
    private static final Pattern FLAG = Pattern.compile("^--([a-z-]+)(?:=(\"[^\"]*\"|\\S*))?\\s*");
    private static final Pattern HERE = Pattern.compile("<<(-?)\\s*([\"']?)(\\w+)\\2");
    private static final Pattern VARIABLE = Pattern.compile("\\$\\{(\\w+)(?::?-([^}]*))?\\}|\\$(\\w+)");
    private static final Pattern PAIR = Pattern.compile("([\\w.-]+)=((?:\"(?:\\\\.|[^\"])*\"|'[^']*'|\\\\.|[^\\s\"'])*)");
    /** The files that say what a program is made of and how it is set, rather than what it does. */
    private static final Pattern SELDOM = Pattern.compile("(?i)(.*/)?(package[^/]*\\.json|npm-shrinkwrap\\.json|[^/]*lock[^/]*|\\.npmrc|\\.yarnrc[^/]*|\\.yarn/?"
            + "|requirements[^/]*|setup\\.(py|cfg)|pipfile[^/]*|go\\.(mod|sum|work|\\*)|gemfile[^/]*|composer\\.[^/]*|pom\\.xml|mvnw[^/]*|\\.mvn/?|[^/]*\\.gradle(\\.kts)?"
            + "|gradlew?[^/]*/?|[^/]*\\.(csproj|fsproj|sln|props|conf|cnf|ini|sh|crt|pem|toml|ya?ml|properties))");

    /**
     * One of them.
     *
     * @param word  in capitals, such as {@code RUN}
     * @param flags what stands behind two dashes, by its name
     * @param said  what follows, on one line
     * @param words the same word by word
     * @param list  whether it is written between brackets, and so not read by a shell
     * @param body  the lines it holds down to its own end mark, empty for most
     * @param line  its first line, counted from 1, and {@code end} its last one
     * @param stage which one it is in, -1 before the first
     */
    public record Step(int index, String word, Map<String, String> flags, String said, List<String> words, boolean list, String body, int line,
            int end, int stage) {

        public boolean is(String... all) {
            return Arrays.asList(all).contains(word);
        }

        /** What it takes from the folder it is built in; nothing when it takes it from another stage. */
        public List<String> sources() {
            return !is("COPY", "ADD") || flags.containsKey("from") || words.size() < 2 ? List.of()
                    : words.subList(0, words.size() - 1).stream().filter(one -> !one.startsWith("<<") && !one.matches("(https?|git)(://|@).*"))
                    .toList();
        }

        /** Where it puts what it copies. */
        public String to() {
            return is("COPY", "ADD") && words.size() > 1 ? words.get(words.size() - 1) : "";
        }

        /** The names it gives a value, in the order they are written. */
        public Map<String, String> pairs() {
            Map<String, String> all = new LinkedHashMap<>();
            if (is("ARG")) {
                for (String one : words) {
                    int at = one.indexOf('=');
                    all.put(at < 0 ? one : one.substring(0, at), at < 0 ? "" : one.substring(at + 1));
                }
                return all;
            }
            if (!is("ENV", "LABEL")) {
                return all;
            }
            Matcher pair = PAIR.matcher(said);
            if (words.isEmpty() || !words.get(0).contains("=")) {
                // The way it was written once: a name, and all that follows.
                int at = said.indexOf(' ');
                all.put(at < 0 ? said : said.substring(0, at), at < 0 ? "" : said.substring(at + 1).strip());
                return all;
            }
            while (pair.find()) {
                all.put(pair.group(1), bare(pair.group(2)));
            }
            return all;
        }
    }

    /**
     * One of them.
     *
     * @param name  empty when it has none
     * @param image what it starts from, its arguments filled in
     * @param from  the stage it starts from, -1 for an image
     * @param base  the line that says so
     * @param steps those after that line
     */
    public record Stage(int index, String name, String image, int from, Step base, List<Step> steps) {
    }

    // Reading

    public static Dockerfile of(String text) {
        List<String> lines = text.lines().toList();
        char join = join(lines);
        List<Step> steps = new ArrayList<>();
        int stage = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (skipped(lines.get(i))) {
                continue;
            }
            int first = i;
            StringBuilder all = new StringBuilder();
            while (true) {
                String line = lines.get(i).stripTrailing();
                boolean goes = line.endsWith(String.valueOf(join));
                all.append(goes ? line.substring(0, line.length() - 1) : line);
                while (goes && i + 1 < lines.size() && skipped(lines.get(i + 1))) {
                    i++;
                }
                if (!goes || i + 1 >= lines.size()) {
                    break;
                }
                all.append(' ');
                i++;
            }
            Matcher order = ORDER.matcher(all);
            if (!order.matches()) {
                continue;
            }
            String word = order.group(1).toUpperCase(java.util.Locale.ROOT);
            String said = order.group(2).replaceAll("\\s+", " ").strip();
            StringBuilder body = new StringBuilder();
            if (List.of("RUN", "COPY", "ADD").contains(word)) {
                Matcher here = HERE.matcher(said);
                while (here.find()) {
                    boolean tabs = !here.group(1).isEmpty();
                    while (++i < lines.size() && !(tabs ? lines.get(i).stripLeading() : lines.get(i)).equals(here.group(3))) {
                        body.append(lines.get(i)).append('\n');
                    }
                }
                i = Math.min(i, lines.size() - 1);
            }
            stage += word.equals("FROM") ? 1 : 0;
            steps.add(step(steps.size(), word, said, body.toString(), first + 1, i + 1, stage));
        }
        return new Dockerfile(List.copyOf(steps), stages(steps), steps.isEmpty() ? Why.EMPTY
                : steps.stream().filter(one -> !one.is("ARG")).findFirst().map(one -> one.is("FROM") && !one.words().isEmpty()).orElse(false) ? null
                : Why.NO_BASE);
    }

    private static boolean skipped(String line) {
        return line.isBlank() || line.stripLeading().startsWith("#");
    }

    /** What makes a line go on, which the first lines may say is another sign. */
    private static char join(List<String> lines) {
        for (String line : lines) {
            Matcher told = Pattern.compile("(?i)^#\\s*(\\w+)\\s*=\\s*(\\S+)\\s*$").matcher(line);
            if (!told.matches()) {
                return '\\';
            }
            if (told.group(1).equalsIgnoreCase("escape")) {
                return told.group(2).charAt(0);
            }
        }
        return '\\';
    }

    private static Step step(int index, String word, String said, String body, int line, int end, int stage) {
        Map<String, String> flags = new LinkedHashMap<>();
        String rest = said;
        Matcher flag = FLAG.matcher(rest);
        while (List.of("FROM", "RUN", "COPY", "ADD", "HEALTHCHECK").contains(word) && flag.find()) {
            flags.putIfAbsent(flag.group(1), flag.group(2) == null ? "" : bare(flag.group(2)));
            rest = rest.substring(flag.end());
            flag = FLAG.matcher(rest);
        }
        if (rest.startsWith("[")) {
            try {
                return new Step(index, word, flags, rest, List.of(new ObjectMapper().readValue(rest, String[].class)), true, body, line, end, stage);
            } catch (JsonProcessingException notOne) {
                // Docker reads it as a command then, and so do we.
            }
        }
        return new Step(index, word, flags, rest, split(rest), false, body, line, end, stage);
    }

    private static List<Stage> stages(List<Step> steps) {
        Map<String, String> arguments = new LinkedHashMap<>();
        List<Stage> all = new ArrayList<>();
        for (Step step : steps) {
            if (step.stage() < 0 && step.is("ARG")) {
                step.pairs().forEach((name, value) -> arguments.put(name, fill(value, arguments)));
            }
            if (!step.is("FROM") || step.words().isEmpty()) {
                continue;
            }
            String image = fill(step.words().get(0), arguments);
            String name = step.words().size() > 2 && step.words().get(1).equalsIgnoreCase("AS") ? step.words().get(2) : "";
            int from = all.stream().filter(one -> !one.name().isEmpty() && one.name().equalsIgnoreCase(image)).mapToInt(Stage::index).findFirst()
                    .orElse(-1);
            all.add(new Stage(all.size(), name, image, from, step, steps.stream().filter(one -> one.stage() == step.stage() && one != step)
                    .toList()));
        }
        return List.copyOf(all);
    }

    /** What the arguments of a text stand for; the ones nobody gave a value stay as they are written. */
    static String fill(String text, Map<String, String> arguments) {
        return VARIABLE.matcher(text).replaceAll(found -> {
            String name = found.group(1) != null ? found.group(1) : found.group(3);
            String value = arguments.getOrDefault(name, "");
            return Matcher.quoteReplacement(!value.isEmpty() ? value : found.group(2) != null ? found.group(2) : found.group());
        });
    }

    /** Word by word, as a shell does. */
    static List<String> split(String text) {
        List<String> all = new ArrayList<>();
        Matcher word = Pattern.compile("(?:\"(?:\\\\.|[^\"])*\"|'[^']*'|\\\\.|[^\\s\"'])+").matcher(text);
        while (word.find()) {
            all.add(bare(word.group()));
        }
        return all;
    }

    /** Without its quotes. */
    static String bare(String word) {
        if (word.indexOf('"') < 0 && word.indexOf('\'') < 0) {
            return word;
        }
        StringBuilder all = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c == '\\' && quote != '\'' && i + 1 < word.length() && "\"\\$".indexOf(word.charAt(i + 1)) >= 0) {
                all.append(word.charAt(++i));
            } else if (quote == 0 && (c == '"' || c == '\'')) {
                quote = c;
            } else if (c == quote) {
                quote = 0;
            } else {
                all.append(c);
            }
        }
        return all.toString();
    }

    /** The commands of a line, one after the other. */
    public static List<String> commands(Step step) {
        String text = step.said().startsWith("<<") ? step.body().replace('\n', ';') : step.said();
        List<String> all = new ArrayList<>();
        char quote = 0;
        int from = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                quote = c == quote ? 0 : quote;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == ';' || i + 1 < text.length() && (text.startsWith("&&", i) || text.startsWith("||", i))) {
                all.add(text.substring(from, i).strip());
                i += c == ';' ? 0 : 1;
                from = i + 1;
            }
        }
        all.add(text.substring(from).strip());
        all.removeIf(String::isEmpty);
        return all;
    }

    // What it makes

    /** The one that is the image, null when there is none. */
    public Stage last() {
        return stages.isEmpty() ? null : stages.get(stages.size() - 1);
    }

    /** By its name, or by the number it has. @return null when there is no such one before */
    public Stage stage(String name) {
        return stages.stream().filter(one -> one.name().equalsIgnoreCase(name) || String.valueOf(one.index()).equals(name)).findFirst().orElse(null);
    }

    /** Whether something of a stage is in the image: it is the last one, or the last one is made over it. */
    public boolean kept(int stage) {
        for (int at = stages.size() - 1; at >= 0; at = stages.get(at).from()) {
            if (at == stage) {
                return true;
            }
        }
        return false;
    }

    /** What holds in the image: all of one word, in its stage and in those it is made over, the first of them first. */
    public List<Step> facts(String word) {
        return steps.stream().filter(one -> one.is(word) && one.stage() >= 0 && kept(one.stage())).toList();
    }

    /** The last one of them, which is the one that counts, or null. */
    public Step fact(String word) {
        List<Step> all = facts(word);
        return all.isEmpty() ? null : all.get(all.size() - 1);
    }

    /** What the image is made over in the end. */
    public String image() {
        Stage stage = last();
        while (stage != null && stage.from() >= 0) {
            stage = stages.get(stage.from());
        }
        return stage == null ? "" : stage.image();
    }

    /** Whether each step runs again when the folder changes: from the first one that takes the code in, all those after it do. */
    public List<Again> again() {
        List<Again> all = new ArrayList<>();
        Map<Integer, Again> ends = new LinkedHashMap<>();
        Again now = Again.NEVER;
        for (Step step : steps) {
            if (step.is("FROM")) {
                Stage stage = stages.stream().filter(one -> one.base() == step).findFirst().orElse(null);
                now = stage == null || stage.from() < 0 ? Again.NEVER : ends.getOrDefault(stage.from(), Again.NEVER);
            }
            Stage from = step.flags().containsKey("from") ? stage(step.flags().get("from")) : null;
            if (from != null && from.index() < step.stage()) {
                now = more(now, ends.getOrDefault(from.index(), Again.NEVER));
            }
            for (String source : step.sources()) {
                now = more(now, SELDOM.matcher(source).matches() ? Again.FILES : Again.CODE);
            }
            all.add(now);
            ends.put(step.stage(), now);
        }
        return all;
    }

    private static Again more(Again one, Again other) {
        return one.compareTo(other) > 0 ? one : other;
    }

    /** The files a step waits for before it runs again, the code left out. */
    public static boolean seldom(String source) {
        return SELDOM.matcher(source).matches();
    }
}
