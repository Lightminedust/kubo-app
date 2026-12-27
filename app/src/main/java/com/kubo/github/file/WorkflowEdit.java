package com.kubo.github.file;

import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.ComposeEdit.Why;
import com.kubo.docker.YamlPen;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Changes one thing in a workflow and leaves the rest as it was written. Each change is given the text, and gives it back. */
public final class WorkflowEdit {

    private static final List<String> ORDER = List.of("name", "run-name", "on", "permissions", "env", "defaults", "concurrency", "jobs",
            "push", "pull_request", "schedule", "workflow_dispatch", "branches", "tags", "paths",
            "id", "needs", "if", "runs-on", "environment", "timeout-minutes", "strategy", "matrix", "container", "services", "uses",
            "working-directory",
            "shell", "with", "run", "outputs", "steps");
    private static final Pattern QUOTED = Pattern.compile("(?m)^\"on\":");

    private WorkflowEdit() {
    }

    private static YamlPen pen(String text) throws Refused {
        return YamlPen.of(text).order(ORDER);
    }

    private static final java.util.Set<String> TYPED = java.util.Set.of("timeout-minutes", "max-parallel", "fail-fast", "continue-on-error",
            "cancel-in-progress", "required");

    private static String done(YamlPen pen) {
        return QUOTED.matcher(pen.text()).replaceFirst("on:");
    }

    /** @param value null or empty to take it out; words, a list, or names with their values */
    public static String set(String text, Object value, Object... path) throws Refused {
        YamlPen pen = pen(text);
        if (value == null || value.equals("") || value instanceof Collection<?> list && list.isEmpty()) {
            if (pen.has(path)) {
                pen.drop(kept(path), path);
            }
            return done(pen);
        }
        write(pen, plain(value, path), path);
        return done(pen);
    }

    /** What GitHub only takes as a figure or as yes or no is not written as words; the values that are given may be either. */
    private static Object plain(Object value, Object... path) {
        if (value instanceof List<?> list) {
            return list.stream().map(one -> plain(one, path)).toList();
        }
        boolean typed = TYPED.contains(String.valueOf(path[path.length - 1])) || List.of(path).contains("matrix")
                || path.length > 1 && path[path.length - 2].equals("with");
        if (!typed || !(value instanceof String its)) {
            return value;
        }
        return its.matches("true|false") ? (Object) Boolean.valueOf(its) : its.matches("0|[1-9]\\d{0,8}") ? (Object) Integer.valueOf(its) : its;
    }

    /** How much of a place stays there once nothing is left in it. */
    private static int kept(Object... path) {
        return path[0].equals("jobs") ? path.length > 4 && path[2].equals("steps") ? 4 : 2 : path[0].equals("on") ? 1 : 0;
    }

    /** What is made of variables is written too: they are GitHub's, and stand where somebody chose to put them. */
    private static void write(YamlPen pen, Object value, Object... path) throws Refused {
        try {
            pen.set(value, path);
        } catch (Refused refused) {
            if (refused.why() != Why.VARIABLE) {
                throw refused;
            }
            pen.put(value, path);
        }
    }

    // What starts it

    /** What starts it as names with what is under them, however it was written. */
    private static void spread(YamlPen pen) throws Refused {
        if (!pen.has("on") || pen.map("on")) {
            return;
        }
        List<String> events = new ArrayList<>();
        if (pen.list("on")) {
            for (int i = 0; i < pen.size("on"); i++) {
                events.add(pen.value("on", i));
            }
        } else if (pen.value("on") != null && !pen.value("on").isBlank()) {
            events.add(pen.value("on"));
        }
        if (events.isEmpty()) {
            return;
        }
        Map<String, Object> all = new LinkedHashMap<>();
        events.forEach(one -> all.put(one, null));
        pen.put(all, "on");
    }

    /** @param on whether it starts by this from now on */
    public static String start(String text, String event, boolean on) throws Refused {
        YamlPen pen = pen(text);
        spread(pen);
        if (!on) {
            pen.drop(1, "on", event);
        } else if (event.equals("schedule")) {
            pen.put(List.of(Map.of("cron", "0 3 * * *")), "on", event);
        } else if (event.equals("push")) {
            pen.put(Map.of("branches", List.of("main")), "on", event);
        } else {
            pen.put(null, "on", event);
        }
        return done(pen);
    }

    /** What one of them is held to. @param list none for no limit */
    public static String only(String text, String event, String key, List<String> list) throws Refused {
        YamlPen pen = pen(text);
        spread(pen);
        if (list.isEmpty()) {
            if (pen.has("on", event, key)) {
                if (pen.size("on", event) == 1) {
                    pen.put(null, "on", event);
                } else {
                    pen.drop(2, "on", event, key);
                }
            }
        } else {
            pen.put(list, "on", event, key);
        }
        return done(pen);
    }

    public static String time(String text, int index, String key, String value) throws Refused {
        return value.isEmpty() ? set(text, null, "on", "schedule", index, key) : done(pen(text).set(value, "on", "schedule", index, key));
    }

    public static String moreTime(String text, String cron) throws Refused {
        return done(pen(text).add(Map.of("cron", cron), "on", "schedule"));
    }

    // Its jobs

    public static String addJob(String text, String key) throws Refused {
        Map<String, Object> job = new LinkedHashMap<>();
        job.put("runs-on", "ubuntu-latest");
        job.put("steps", List.of(Map.of("uses", "actions/checkout@" + KnownAction.find("actions/checkout").version())));
        return done(pen(text).put(job, "jobs", key));
    }

    /** A job is taken out, and nobody waits for it any more. */
    public static String dropJob(String text, String key) throws Refused {
        String next = text;
        for (Workflow.Job one : Workflow.of(text).jobs()) {
            if (one.needs().contains(key)) {
                next = needs(next, one.key(), one.needs().stream().filter(its -> !its.equals(key)).toList());
            }
        }
        return done(pen(next).drop(1, "jobs", key));
    }

    /** Another key for a job: those that wait for it and read it know it by the new one. */
    public static String renameJob(String text, String key, String name) throws Refused {
        String next = text;
        for (Workflow.Job one : Workflow.of(text).jobs()) {
            if (one.needs().contains(key)) {
                next = needs(next, one.key(), one.needs().stream().map(its -> its.equals(key) ? name : its).toList());
            }
        }
        YamlPen pen = pen(next);
        next = done(pen.rename(pen.line("jobs", key), key, name));
        return next.replaceAll("\\bneeds\\." + Pattern.quote(key) + "\\.", Matcher.quoteReplacement("needs." + name + "."));
    }

    public static String needs(String text, String job, List<String> needs) throws Refused {
        YamlPen pen = pen(text);
        if (needs.isEmpty()) {
            return pen.has("jobs", job, "needs") ? done(pen.drop(3, "jobs", job, "needs")) : text;
        }
        return done(pen.put(needs.size() == 1 ? needs.get(0) : needs, "jobs", job, "needs"));
    }

    // Its steps

    /** @param at the place it takes, or -1 for the end */
    public static String addStep(String text, String job, Map<String, ?> step, int at) throws Refused {
        YamlPen pen = pen(text);
        int many = pen.size("jobs", job, "steps");
        pen.add(step, "jobs", job, "steps");
        for (int i = many - 1; at >= 0 && i >= at; i--) {
            pen.swap(i, "jobs", job, "steps");
        }
        return done(pen);
    }

    /** @param way -1 for up, 1 for down */
    public static String moveStep(String text, String job, int index, int way) throws Refused {
        return done(pen(text).swap(way < 0 ? index - 1 : index, "jobs", job, "steps"));
    }

    public static String dropStep(String text, String job, int index) throws Refused {
        return done(pen(text).drop(2, "jobs", job, "steps", index));
    }

    // What puts something right

    /** What anybody can write no longer stands in the command: it is given as a variable, which no shell reads as an order. */
    public static String apart(String text, String job, int step, String told) throws Refused {
        Workflow.Step its = Workflow.of(text).job(job).steps().get(step);
        String name = told.replaceAll("[\"'\\]]", "").replaceAll(".*[.\\[]", "").replaceAll("[^A-Za-z0-9]+", "_").toUpperCase(java.util.Locale.ROOT);
        name = name.isEmpty() || Character.isDigit(name.charAt(0)) ? "TOLD" : name;
        name = its.env().containsKey(name) || name.equals("REF") ? "TOLD_" + name : name;
        String run = Pattern.compile("\\$\\{\\{\\s*" + Pattern.quote(told) + "\\s*}}").matcher(its.run())
                .replaceAll(Matcher.quoteReplacement("${" + name + "}"));
        YamlPen pen = pen(text);
        write(pen, run, "jobs", job, "steps", step, "run");
        write(pen, "${{ " + told + " }}", "jobs", job, "steps", step, "env", name);
        return done(pen);
    }

    /** The old way a step gave a value to the others, written as it is now. */
    public static String outputs(String text) {
        String next = text.replaceAll("(echo\\s+)\"::set-output name=([\\w-]+)::(.*?)\"", "$1\"$2=$3\" >> \"\\$GITHUB_OUTPUT\"")
                .replaceAll("(echo\\s+)'::set-output name=([\\w-]+)::(.*?)'", "$1'$2=$3' >> \"\\$GITHUB_OUTPUT\"")
                .replaceAll("(echo\\s+)::set-output name=([\\w-]+)::(\\S+)", "$1\"$2=$3\" >> \"\\$GITHUB_OUTPUT\"");
        return next.replaceAll("(echo\\s+)\"::save-state name=([\\w-]+)::(.*?)\"", "$1\"$2=$3\" >> \"\\$GITHUB_STATE\"");
    }

    /** One of the values of a list is another one from now on. */
    static String swap(String text, String before, String after, Object... path) throws Refused {
        YamlPen pen = pen(text);
        if (pen.list(path)) {
            for (int i = 0; i < pen.size(path); i++) {
                if (before.equals(pen.value(with(path, i)))) {
                    pen.set(after, with(path, i));
                }
            }
        } else {
            write(pen, after, path);
        }
        return done(pen);
    }

    static Object[] with(Object[] path, Object... more) {
        Object[] all = java.util.Arrays.copyOf(path, path.length + more.length);
        System.arraycopy(more, 0, all, path.length, more.length);
        return all;
    }

    /** A key that was not written right. */
    static String rename(String text, int line, String key, String name) throws Refused {
        return done(pen(text).rename(line, key, name));
    }
}
