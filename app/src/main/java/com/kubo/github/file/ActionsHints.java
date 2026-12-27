package com.kubo.github.file;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Book;
import com.kubo.docker.Book.Term;
import com.kubo.docker.Hints;
import com.kubo.github.file.Workflow.Job;
import com.kubo.github.file.Workflow.Step;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * What can be written where somebody is in a file GitHub reads: the keys that fit, the actions people use with what they can be given,
 * the jobs and the secrets the file names, and what GitHub tells about the run between two braces.
 */
public final class ActionsHints extends Hints {

    private static final String OPEN = "${{";

    private final Workflow flow;
    private final Collection<String> folders;
    private final Function<String, List<String>> tags;

    private ActionsHints(Book book, String text, int caret, Workflow flow, Collection<String> folders, Function<String, List<String>> tags) {
        super(book, false, text, caret, tags);
        this.flow = flow;
        this.folders = folders;
        this.tags = tags;
    }

    /**
     * What fits at the caret of a workflow.
     *
     * @param flow what the text said the last time it could be read
     * @param tags the versions of an action, null for one nobody asked for yet
     */
    public static Ask workflow(String text, int caret, Workflow flow, Function<String, List<String>> tags) {
        int start = text.lastIndexOf('\n', caret - 1) + 1;
        String before = text.substring(start, caret);
        ActionsHints its = new ActionsHints(ActionsBook.workflow(), text, caret, flow, List.of(), tags);
        int open = before.lastIndexOf(OPEN);
        return open >= 0 && before.indexOf("}}", open) < 0 ? its.told(before.substring(open + OPEN.length())) : its.ask();
    }

    /** @param folders those of the repository something could be looked after in */
    public static Ask dependabot(String text, int caret, Collection<String> folders) {
        return new ActionsHints(ActionsBook.dependabot(), text, caret, Workflow.of(""), folders, any -> List.of()).ask();
    }

    public static Said said(Book book, Workflow flow, String text, int caret) {
        Said its = Hints.said(book, text, caret);
        if (its == null) {
            return null;
        }
        if (its.key().equals("uses")) {
            int start = text.lastIndexOf('\n', caret - 1) + 1;
            int end = text.indexOf('\n', caret);
            String line = text.substring(start, end < 0 ? text.length() : end).replaceAll("^.*uses:\\s*[\"']?|[\"'\\s].*$", "").strip();
            KnownAction known = KnownAction.find(line.replaceAll("@.*", ""));
            return known == null ? its : new Said(known.name(), known.said());
        }
        return its;
    }

    /** What GitHub knows about the run, between {@code ${{} and its end. */
    private Ask told(String said) {
        int from = 0;
        for (int i = 0; i < said.length(); i++) {
            if (!Character.isLetterOrDigit(said.charAt(i)) && "._-".indexOf(said.charAt(i)) < 0) {
                from = i + 1;
            }
        }
        String typed = said.substring(from);
        char next = caret < text.length() ? text.charAt(caret) : '\n';
        if (Character.isLetterOrDigit(next)) {
            return null;
        }
        String line = text.substring(caret, text.indexOf('\n', caret) < 0 ? text.length() : text.indexOf('\n', caret));
        String end = line.contains("}}") ? "" : " }}";
        List<Hint> all = new ArrayList<>();
        Set<String> secrets = new LinkedHashSet<>(flow.secrets());
        secrets.add(Workflow.TOKEN);
        secrets.forEach(one -> told(all, "secrets." + one, one.equals(Workflow.TOKEN) ? t("the key github makes for this run") : "", typed, end));
        List<String> path = place.path();
        Job job = path.size() > 1 && path.get(0).equals("jobs") ? flow.job(path.get(1)) : null;
        if (job != null) {
            job.matrix().keySet().forEach(one -> told(all, "matrix." + one, "", typed, end));
            for (String one : job.needs()) {
                told(all, "needs." + one + ".result", t("how that job ended"), typed, end);
                told(all, "needs." + one + ".outputs.", t("what that job gives"), typed, "");
            }
            for (Step one : job.steps()) {
                if (!one.id().isEmpty()) {
                    told(all, "steps." + one.id() + ".outputs.", t("what that step gives"), typed, "");
                }
            }
        }
        flow.starts().stream().flatMap(one -> one.inputs().stream()).forEach(one -> told(all, "inputs." + one.name(), one.said(), typed, end));
        told(all, "github.ref_name", t("the branch or the tag"), typed, end);
        told(all, "github.sha", t("the commit"), typed, end);
        told(all, "github.repository", t("owner/name of the repository"), typed, end);
        told(all, "github.actor", t("who started it"), typed, end);
        told(all, "github.event_name", t("what started it"), typed, end);
        told(all, "github.ref", "refs/heads/main", typed, end);
        told(all, "github.run_number", t("1, 2, 3, one more each time"), typed, end);
        told(all, "github.workspace", t("the folder of the code"), typed, end);
        told(all, "github.head_ref", t("the branch of a pull request"), typed, end);
        told(all, "runner.os", "Linux, Windows, macOS", typed, end);
        told(all, "hashFiles('')", t("another one as soon as these files change"), typed, end);
        told(all, "vars.", t("a variable kept on github"), typed, "");
        told(all, "env.", t("a variable of this file"), typed, "");
        return new Ask(caret - typed.length(), typed, true, "", all);
    }

    private void told(List<Hint> all, String name, String said, String typed, String end) {
        if (starts(name, typed) || typed.length() > 1 && name.toLowerCase(java.util.Locale.ROOT)
                .contains("." + typed.toLowerCase(java.util.Locale.ROOT))) {
            String space = text.charAt(caret - 1) == '{' ? " " : "";
            String insert = name.endsWith("('')") ? name.substring(0, name.length() - 2) + CARET + "')" : name;
            all.add(new Hint(space + insert + end, name, said, Kind.NAME));
        }
    }

    // Names of the file, and what is usually written whole

    private Step step(List<String> path) {
        Job job = path.size() > 3 && path.get(0).equals("jobs") && path.get(2).equals("steps") ? flow.job(path.get(1)) : null;
        if (job == null) {
            return null;
        }
        int line = 1 + (int) text.substring(0, caret).chars().filter(c -> c == '\n').count();
        Step found = null;
        for (Step one : job.steps()) {
            found = one.line() <= line ? one : found;
        }
        return found;
    }

    /** The action of the step the caret is in, read from the text itself: it may be typed just now. */
    private KnownAction action(List<String> path) {
        int column = column();
        String[] lines = text.substring(0, caret).split("\n", -1);
        for (int i = lines.length - 2; i >= 0 && i > lines.length - 40; i--) {
            String bare = lines[i].stripLeading();
            int left = lines[i].length() - bare.length();
            if (bare.startsWith("- ") && left < column) {
                left = lines[i].length();
            }
            if (bare.replaceFirst("^- +", "").startsWith("uses:")) {
                return KnownAction.find(bare.replaceFirst("^- +", "").substring(5).strip().replaceAll("^[\"']|[@\"'\\s].*$", ""));
            }
            if (left == lines[i].length()) {
                break;
            }
        }
        Step its = step(path);
        return its == null ? null : KnownAction.find(its.action());
    }

    @Override
    protected void names(List<Hint> all, List<String> path, String typed) {
        int many = path.size();
        if (many == 5 && path.get(0).equals("jobs") && path.get(2).equals("steps") && path.get(4).equals("with")) {
            KnownAction known = action(path);
            if (known != null) {
                Step its = step(path);
                for (Term one : known.with()) {
                    if ((its == null || !its.with().containsKey(one.key())) && (typed.isEmpty() ? !one.said().isEmpty()
                            : one.key().contains(typed))) {
                        all.add(new Hint(one.key() + ": " + CARET, one.key(), one.said(), Kind.KEY));
                    }
                }
            }
            return;
        }
        if (many > 1 && path.get(many - 1).equals("[]") && path.get(many - 2).equals("needs")) {
            jobs(all, path, typed);
            return;
        }
        if (many == 1 && path.get(0).equals("on") || many == 2 && path.equals(List.of("on", "[]"))) {
            return;
        }
        super.names(all, path, typed);
    }

    private void jobs(List<Hint> all, List<String> path, String typed) {
        flow.jobs().stream().map(Job::key).filter(one -> path.size() < 2 || !one.equals(path.get(1))).forEach(one -> name(all, one, one, "", typed));
    }

    @Override
    protected String values(List<Hint> all, List<String> path, String typed) {
        String key = path.isEmpty() ? "" : path.get(path.size() - 1);
        if (key.equals("uses") && path.contains("steps")) {
            int at = typed.indexOf('@');
            if (at > 0) {
                String action = typed.substring(0, at);
                List<String> its = tags.apply(action);
                if (its == null) {
                    return action;
                }
                its.stream().filter(one -> one.startsWith(typed.substring(at + 1))).limit(40)
                        .forEach(one -> all.add(new Hint(action + "@" + one, one, "", Kind.VALUE)));
                return "";
            }
            for (KnownAction one : KnownAction.all()) {
                if (starts(one.name(), typed) || typed.length() > 1 && (one.name().contains(typed) || one.said().contains(typed))) {
                    all.add(new Hint(one.name() + "@" + one.version(), one.name() + "@" + one.version(), one.said(), Kind.VALUE));
                }
            }
            return "";
        }
        if (key.equals("needs")) {
            jobs(all, path, typed);
            return "";
        }
        if (path.size() == 6 && path.get(2).equals("steps") && path.get(4).equals("with")) {
            KnownAction known = action(path.subList(0, 5));
            Term term = known == null ? null : known.term(key);
            if (term != null) {
                for (String one : term.kind() == Book.Kind.TRUTH ? List.of("true", "false") : term.values()) {
                    if (starts(one, typed)) {
                        all.add(new Hint(one, one, "", Kind.VALUE));
                    }
                }
            }
            return "";
        }
        if (key.equals("directory")) {
            folders.stream().filter(one -> starts(one, typed)).forEach(one -> all.add(new Hint(one, one, "", Kind.VALUE)));
        }
        return super.values(all, path, typed);
    }

    @Override
    protected List<Hint> ready(List<String> path, String key, int column) {
        String one = "\n" + " ".repeat(column + 2);
        String two = one + "  ";
        if (path.isEmpty()) {
            return switch (key) {
                case "on" -> List.of(new Hint("on:" + one + "push:" + two + "branches: [main]", "on push main", t("at each push on main"),
                        Kind.READY),
                        new Hint("on:" + one + "schedule:" + two + "- cron: \"0 3 * * *\"", "on schedule", t("every night at 3, utc"), Kind.READY));
                case "permissions" -> List.of(new Hint("permissions:" + one + "contents: read", "permissions read", t("it only reads the code"),
                        Kind.READY));
                case "concurrency" -> List.of(new Hint("concurrency:" + one + "group: ${{ github.workflow }}-${{ github.ref }}" + one
                        + "cancel-in-progress: true", "concurrency newest", t("a new push stops the run before"), Kind.READY));
                default -> List.of();
            };
        }
        if (path.size() == 2 && path.get(0).equals("jobs")) {
            return switch (key) {
                case "strategy" -> List.of(new Hint("strategy:" + one + "matrix:" + two + "version: [" + CARET + "]", "strategy matrix",
                        t("once for each version"), Kind.READY));
                case "services" -> List.of(new Hint("services:" + one + "postgres:" + two + "image: postgres:17" + two + "env:" + two
                        + "  POSTGRES_PASSWORD: test" + two + "ports: [\"5432:5432\"]" + two
                        + "options: --health-cmd pg_isready --health-interval 10s --health-timeout 5s --health-retries 5", "services postgres",
                        t("a database for the tests"), Kind.READY));
                default -> List.of();
            };
        }
        return List.of();
    }
}
