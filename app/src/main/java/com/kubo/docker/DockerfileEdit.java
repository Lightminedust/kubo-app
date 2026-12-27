package com.kubo.docker;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.ComposeEdit.Why;
import com.kubo.docker.Dockerfile.Stage;
import com.kubo.docker.Dockerfile.Step;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Changes a Dockerfile as somebody would by hand: only the lines it is about, in the way they are written. The steps it is given are those
 * of the text as it stood before the change.
 */
public final class DockerfileEdit {

    /** What follows the steps that make something, in the order it is usually written in. */
    private static final List<String> TAIL = List.of("VOLUME", "EXPOSE", "USER", "HEALTHCHECK", "ENTRYPOINT", "CMD");
    private static final Pattern STAGE = Pattern.compile("[a-zA-Z][\\w.-]*");
    private static final String INDENT = "    ";
    /** What means nothing without a shell. */
    private static final Pattern SHELL = Pattern.compile("[$&|;<>*`]|^\\w+=");

    /** Each with the end it has, so that a text of both kinds stays as it is. */
    private final List<String> lines;
    private final boolean returns;

    public DockerfileEdit(String text) {
        this.lines = new ArrayList<>(Arrays.asList(text.split("\n", -1)));
        this.returns = text.contains("\r\n");
    }

    public String text() {
        return String.join("\n", lines);
    }

    private Dockerfile file() {
        return Dockerfile.of(text());
    }

    /** The lines of a step as they are written. */
    public String raw(Step step) {
        return lines.subList(step.line() - 1, step.end()).stream().map(one -> one.replace("\r", "")).collect(Collectors.joining("\n"));
    }

    private void put(int from, int to, String text) {
        List<String> its = lines.subList(from, to);
        its.clear();
        if (text != null) {
            boolean last = from >= lines.size();
            List<String> all = new ArrayList<>(Arrays.stream(text.split("\n", -1)).map(one -> returns ? one + "\r" : one).toList());
            if (last && returns) {
                all.set(all.size() - 1, all.get(all.size() - 1).replace("\r", ""));
            }
            lines.addAll(from, all);
        }
    }

    // One step

    /** @param text the whole of it, on as many lines as it needs; empty to take it out */
    public void write(Step step, String text) {
        if (text.isBlank()) {
            drop(step);
        } else {
            put(step.line() - 1, step.end(), text.stripTrailing());
        }
    }

    /** Its first line, or the first one of what is noted right over it. */
    private int over(Step step) {
        int at = step.line() - 1;
        while (at > 0 && lines.get(at - 1).stripLeading().startsWith("#") && !lines.get(at - 1).matches("(?i)#\\s*(syntax|escape|check)\\s*=.*")) {
            at--;
        }
        return at;
    }

    public void drop(Step step) {
        int from = over(step);
        put(from, step.end(), null);
        if (from > 0 && from < lines.size() && lines.get(from).isBlank() && lines.get(from - 1).isBlank()) {
            lines.remove(from);
        }
    }

    /** Whether it can go before or after its neighbour: never out of its stage. */
    public static boolean moves(Dockerfile file, Step step, int way) {
        int to = step.index() + way;
        return !step.is("FROM") && to >= 0 && to < file.steps().size() && file.steps().get(to).stage() == step.stage()
                && !file.steps().get(to).is("FROM");
    }

    public void move(Step step, int way) {
        Dockerfile file = file();
        if (!moves(file, step, way)) {
            return;
        }
        Step first = way < 0 ? file.steps().get(step.index() - 1) : step;
        Step second = way < 0 ? step : file.steps().get(step.index() + 1);
        List<String> one = List.copyOf(lines.subList(over(first), first.end()));
        List<String> between = List.copyOf(lines.subList(first.end(), over(second)));
        List<String> two = List.copyOf(lines.subList(over(second), second.end()));
        int from = over(first);
        lines.subList(from, second.end()).clear();
        List<String> all = new ArrayList<>(two);
        all.addAll(between);
        all.addAll(one);
        lines.addAll(from, all);
    }

    public void after(Step step, String text) {
        put(step.end(), step.end(), text);
    }

    public void before(Step step, String text) {
        int at = over(step);
        put(at, at, text);
    }

    /** One more that makes something: after the others of the kind, over what only says how the image runs. */
    public void add(Stage stage, String text) {
        after(tail(stage, 0), text);
    }

    /** The last step of a stage that stands before those of a rank. */
    private static Step tail(Stage stage, int rank) {
        List<Step> all = stage.steps();
        int at = all.size();
        while (at > 0 && TAIL.indexOf(all.get(at - 1).word()) >= rank) {
            at--;
        }
        return at == 0 ? stage.base() : all.get(at - 1);
    }

    // The image

    /** Another image to start from. When an argument says which one, that argument is what changes. */
    public void image(Stage stage, String image) throws Refused {
        String raw = raw(stage.base());
        Matcher its = Pattern.compile("(?i)^(\\s*FROM\\s+(?:--\\S+\\s+)*)(\\S+)").matcher(raw);
        if (!its.find()) {
            throw new Refused(Why.SHAPE, stage.image());
        }
        String now = its.group(2);
        if (!now.contains("$")) {
            write(stage.base(), its.group(1) + image + raw.substring(its.end()));
            return;
        }
        Matcher variable = Pattern.compile("^([^$]*)\\$(?:\\{(\\w+)(?::?-[^}]*)?\\}|(\\w+))([^$]*)$").matcher(now);
        String name = variable.matches() ? variable.group(2) != null ? variable.group(2) : variable.group(3) : now;
        Step argument = file().steps().stream().filter(one -> one.stage() < 0 && one.is("ARG") && one.pairs().containsKey(name)).findFirst()
                .orElse(null);
        if (!variable.matches() || argument == null || !image.startsWith(variable.group(1)) || !image.endsWith(variable.group(4))
                || image.length() < variable.group(1).length() + variable.group(4).length()) {
            throw new Refused(Why.VARIABLE, name);
        }
        variable(argument, name, name, image.substring(variable.group(1).length(), image.length() - variable.group(4).length()));
    }

    /** Another name for a stage, wherever it is called by the one it had. */
    public void name(Stage stage, String name) throws Refused {
        if (!STAGE.matcher(name).matches()) {
            throw new Refused(Why.SHAPE, name);
        }
        Dockerfile file = file();
        String was = stage.name();
        String raw = raw(stage.base());
        write(stage.base(), was.isEmpty() ? raw.stripTrailing() + " AS " + name
                : raw.replaceAll("(?i)(\\sAS\\s+)" + Pattern.quote(was) + "(?=\\s*$)", "$1" + name));
        for (Step step : file.steps()) {
            if (step.stage() <= stage.index()) {
                continue;
            }
            String from = step.flags().getOrDefault("from", "");
            if (!was.isEmpty() && from.equalsIgnoreCase(was) || was.isEmpty() && from.equals(String.valueOf(stage.index()))) {
                write(step, raw(step).replaceFirst("(?i)(--from=[\"']?)" + Pattern.quote(from), "$1" + name));
            } else if (step.is("FROM") && !was.isEmpty() && !step.words().isEmpty() && step.words().get(0).equalsIgnoreCase(was)) {
                write(step, raw(step).replaceFirst("(?i)(\\s)" + Pattern.quote(was) + "(?=\\s|$)", "$1" + name));
            }
        }
    }

    /**
     * What the image is told once: who runs it, what it starts, how one knows it is well.
     *
     * @param said what follows the word, null to take it out
     */
    public void fact(String word, String said) {
        Dockerfile file = file();
        Stage last = file.last();
        Step own = last == null ? null : last.steps().stream().filter(one -> one.is(word)).reduce((one, two) -> two).orElse(null);
        if (own != null && said == null) {
            drop(own);
        } else if (own != null) {
            write(own, word + " " + said);
        } else if (last != null && said != null) {
            after(tail(last, TAIL.indexOf(word) + 1), word + " " + said);
        }
    }

    /** @param before null for one more; @param after null to close it */
    public void port(String before, String after) {
        Dockerfile file = file();
        List<Step> all = file.facts("EXPOSE");
        if (before == null) {
            Step last = file.last().steps().stream().filter(one -> one.is("EXPOSE")).reduce((one, two) -> two).orElse(null);
            if (last != null) {
                write(last, raw(last).stripTrailing() + " " + after);
            } else {
                fact("EXPOSE", after);
            }
            return;
        }
        for (Step step : all) {
            if (step.words().contains(before)) {
                if (after == null && step.words().size() == 1) {
                    drop(step);
                } else {
                    write(step, raw(step).replaceFirst("(\\s)" + Pattern.quote(before) + "(?=\\s|$)",
                            after == null ? "" : "$1" + Matcher.quoteReplacement(after)));
                }
                return;
            }
        }
    }

    /**
     * A name and its value in a line of ENV, ARG or LABEL.
     *
     * @param name  null to take it out, the same one to keep it
     */
    public void variable(Step step, String was, String name, String value) {
        Map<String, String> all = new LinkedHashMap<>();
        step.pairs().forEach((key, its) -> {
            if (!key.equals(was)) {
                all.put(key, its);
            } else if (name != null) {
                all.put(name, value);
            }
        });
        if (all.isEmpty()) {
            drop(step);
            return;
        }
        String raw = raw(step);
        Matcher second = Pattern.compile("\\n([ \\t]*)\\S").matcher(raw);
        String between = second.find() ? " \\\n" + (second.group(1).isEmpty() ? INDENT : second.group(1)) : " ";
        write(step, step.word() + " " + all.entrySet().stream().map(one -> pair(step, one.getKey(), one.getValue()))
                .collect(Collectors.joining(between)));
    }

    private static String pair(Step step, String name, String value) {
        if (step.is("ARG") && value.isEmpty()) {
            return name;
        }
        return name + "=" + (value.matches("[^\\s\"'\\\\]*") ? value : "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"");
    }

    public void variable(String name, String value) {
        Stage last = file().last();
        Step own = last.steps().stream().filter(one -> one.is("ENV")).reduce((one, two) -> two).orElse(null);
        String text = "ENV " + pair(own == null ? last.base() : own, name, value);
        if (own != null) {
            after(own, text);
            return;
        }
        Step folder = last.steps().stream().filter(one -> one.is("WORKDIR")).findFirst().orElse(null);
        after(folder == null ? last.base() : folder, text);
    }

    // Packages

    public void put(Step step, String name) {
        String raw = raw(step);
        Installed its = Installed.of(step, raw);
        if (its != null) {
            write(step, Installed.with(raw, its, name));
        }
    }

    public void take(Step step, Installed.Package one) {
        write(step, Installed.without(raw(step), one));
    }

    // What puts it right

    /** An option behind the first call that has not got it. */
    void option(Step step, String call, String option) {
        write(step, raw(step).replaceFirst("(" + call + ")(?=\\s|$)", "$1 " + option));
    }

    /** One more command at the end of a line, on a line of its own when the others have theirs. */
    void then(Step step, String command) {
        String raw = raw(step).stripTrailing();
        Matcher left = Pattern.compile("\\n([ \\t]*)\\S[^\\n]*$").matcher(raw);
        write(step, raw + (left.find() ? " \\\n" + left.group(1) : " ") + "&& " + command);
    }

    /** What it starts as a list, so that no shell stands between. */
    void list(Step step) {
        write(step, step.word() + " " + list(step.words()));
    }

    private static String list(List<String> words) {
        try {
            List<String> all = new ArrayList<>();
            for (String word : words) {
                all.add(new ObjectMapper().writeValueAsString(word));
            }
            return "[" + String.join(", ", all) + "]";
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /**
     * The text of {@code .dockerignore} with a line more, or without it.
     *
     * @param line a name of the folder, or a pattern
     * @param out  whether it is left out from now on
     */
    public static String left(String text, String line, boolean out) {
        List<String> all = new ArrayList<>(text.lines().toList());
        String its = plain(line);
        all.removeIf(one -> one.strip().startsWith("!") == out && plain(one.strip().replaceFirst("^!", "")).equals(its));
        boolean name = !its.matches("!.*|.*[*?\\[].*");
        boolean gone = name ? DockerfileCheck.ignores(String.join("\n", all), its) : all.stream().anyMatch(one -> plain(one).equals(its));
        if (gone != out && (out || name)) {
            all.add(out ? line.strip() : "!" + its);
        }
        String end = text.contains("\r\n") ? "\r\n" : "\n";
        return all.isEmpty() ? "" : String.join(end, all) + end;
    }

    private static String plain(String line) {
        return line.strip().replaceFirst("^(\\./|/)", "").replaceFirst("/$", "");
    }

    /** What is typed as a command: the list of its words, unless only a shell can make something of it. */
    public static String command(String typed) {
        return typed.startsWith("[") || SHELL.matcher(typed).find() ? typed : list(Dockerfile.split(typed));
    }

    /**
     * What a program is made of goes in before its code, so that it is not fetched again at each change.
     *
     * @param code    the step that takes the whole folder in
     * @param install the one that fetches, further down
     * @param files   those that say what is fetched
     */
    void first(Step code, Step install, List<String> files) {
        List<String> commands = Dockerfile.commands(install);
        String copy = raw(code);
        String to = code.to().endsWith("/") ? code.to() : code.to() + "/";
        String own = code.flags().containsKey("chown") ? "--chown=" + code.flags().get("chown") + " " : "";
        // From below, so that the lines over them stay where they are.
        if (commands.size() > 1 && install.line() == install.end()) {
            write(install, "RUN " + commands.get(0) + "\n" + copy + "\nRUN " + String.join(" && ", commands.subList(1, commands.size())));
        } else {
            after(install, copy);
        }
        write(code, "COPY " + own + String.join(" ", files) + " " + to);
    }
}
