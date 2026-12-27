package com.kubo.github.file;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What GitHub does by itself, as one file tells it: when it starts, and the jobs it runs, each on a computer of its own.
 *
 * @param rights what the whole of it may do, null when the file does not say
 * @param group  the name under which only one runs at a time, empty for none
 * @param broken why it cannot be read, null when it can
 */
public record Workflow(String name, List<Start> starts, Rights rights, Map<String, String> env, String group, String cancels, List<Job> jobs,
                       Broken broken) {

    /** @param line counted from 1 */
    public record Broken(int line, String why) {
    }

    /**
     * One thing that starts it.
     *
     * @param only  what it is held to: branches, tags, paths, types
     * @param times when, for a schedule
     */
    public record Start(String event, int line, Map<String, List<String>> only, List<Time> times, List<Input> inputs) {
        public List<String> only(String key) {
            return only.getOrDefault(key, List.of());
        }
    }

    public record Time(String cron, String zone, int line) {
    }

    /** What is asked of whoever starts it by hand. */
    public record Input(String name, String said, String type, String usual, List<String> options, boolean needed) {
    }

    /** @param word read-all, write-all, or empty when each is told apart */
    public record Rights(String word, Map<String, String> each, int line) {
        public boolean all() {
            return word.equals("write-all");
        }

        /** Those it may change. */
        public List<String> writes() {
            return each.entrySet().stream().filter(one -> one.getValue().equals("write")).map(Map.Entry::getKey).toList();
        }
    }

    /**
     * One job.
     *
     * @param matrix the lists its copies are made of
     * @param copies how many run, 1 without a matrix, 0 when only GitHub can tell
     * @param uses   another workflow it runs, empty for one with steps
     * @param used   the names of the secrets it is given
     */
    public record Job(String key, int line, String name, List<String> runsOn, List<String> needs, String when, String minutes,
                      Map<String, List<String>> matrix, int copies, String environment, Map<String, String> env, Rights rights, List<Step> steps,
                      String uses, String container, List<String> services, Set<String> used) {
        public String title() {
            return name.isEmpty() || name.contains("${{") ? key : name;
        }

        public String runner() {
            return String.join(", ", runsOn);
        }
    }

    /** @param goesOn whether what follows is done even when this one fails */
    public record Step(int index, int line, String name, String id, String uses, String run, Map<String, String> with, Map<String, String> env,
                       String when, String shell, String folder, boolean goesOn, String minutes, Set<String> used) {

        /** The action without its version. */
        public String action() {
            return uses.contains("@") ? uses.substring(0, uses.lastIndexOf('@')) : uses;
        }

        public String version() {
            return uses.contains("@") ? uses.substring(uses.lastIndexOf('@') + 1) : "";
        }

        /** Kept in this repository, or a container: GitHub fetches no version of it. */
        public boolean own() {
            return uses.startsWith("./") || uses.startsWith("docker://");
        }
    }

    private static final Pattern SECRET = Pattern.compile("\\bsecrets\\.([A-Za-z_][A-Za-z0-9_]*)|\\bsecrets\\[['\"]([A-Za-z_]\\w*)['\"]]");
    /** GitHub gives it to every run: nobody has to keep it. */
    public static final String TOKEN = "GITHUB_TOKEN";

    public Workflow {
        starts = List.copyOf(starts);
        jobs = List.copyOf(jobs);
    }

    public static Workflow of(String text) {
        Yam top;
        try {
            top = Yam.of(text);
        } catch (Yam.Broken wrong) {
            return none(new Broken(wrong.line, wrong.getMessage()));
        }
        if (top.there() && !top.map() && !text.isBlank() && !top.empty()) {
            return none(new Broken(top.line(), ""));
        }
        Yam together = top.at("concurrency");
        List<Job> jobs = new ArrayList<>();
        top.at("jobs").under().forEach((key, its) -> jobs.add(job(key, its)));
        return new Workflow(top.at("name").word(), starts(top.at("on")), rights(top.at("permissions")), top.at("env").pairs(),
                together.map() ? together.at("group").word() : together.word(), together.at("cancel-in-progress").word(), jobs, null);
    }

    private static Workflow none(Broken broken) {
        return new Workflow("", List.of(), null, Map.of(), "", "", List.of(), broken);
    }

    private static List<Start> starts(Yam on) {
        List<Start> all = new ArrayList<>();
        if (!on.map()) {
            for (Yam one : on.list() ? on.each() : on.word().isBlank() ? List.<Yam>of() : List.of(on)) {
                all.add(new Start(one.word(), one.line(), Map.of(), List.of(), List.of()));
            }
            return all;
        }
        on.under().forEach((event, its) -> {
            Map<String, List<String>> only = new LinkedHashMap<>();
            List<Input> inputs = new ArrayList<>();
            its.under().forEach((key, value) -> {
                if (key.equals("inputs")) {
                    value.under().forEach((name, one) -> inputs.add(new Input(name, one.at("description").word(), one.at("type").word(),
                            one.at("default").word(), one.at("options").words(), one.at("required").word().equals("true"))));
                } else if (value.list() || !value.map()) {
                    only.put(key, value.words());
                }
            });
            List<Time> times = its.each().stream().map(one -> new Time(one.at("cron").word(), one.at("timezone").word(),
                    one.at("cron").there() ? one.at("cron").line() : one.line())).toList();
            all.add(new Start(event, its.line(), only, event.equals("schedule") ? times : List.of(), inputs));
        });
        return all;
    }

    private static Rights rights(Yam its) {
        return !its.there() ? null : its.map() ? new Rights("", its.pairs(), its.line()) : new Rights(its.word(), Map.of(), its.line());
    }

    private static Job job(String key, Yam its) {
        List<Step> steps = new ArrayList<>();
        for (Yam one : its.at("steps").each()) {
            steps.add(new Step(steps.size(), one.line(), one.at("name").word(), one.at("id").word(), one.at("uses").word(), one.at("run").word(),
                    one.at("with").pairs(), one.at("env").pairs(), one.at("if").word(), one.at("shell").word(), one.at("working-directory").word(),
                    one.at("continue-on-error").word().equals("true"), one.at("timeout-minutes").word(), used(one)));
        }
        Yam runs = its.at("runs-on");
        List<String> on = new ArrayList<>(runs.map() ? runs.at("labels").words() : runs.words());
        if (runs.at("group").there()) {
            on.add(0, runs.at("group").word());
        }
        Yam matrix = its.at("strategy").at("matrix");
        Map<String, List<String>> lists = new LinkedHashMap<>();
        matrix.under().forEach((name, value) -> {
            if (!name.equals("include") && !name.equals("exclude")) {
                lists.put(name, value.words());
            }
        });
        Yam place = its.at("environment");
        Yam box = its.at("container");
        return new Job(key, its.line(), its.at("name").word(), List.copyOf(on), its.at("needs").words(), its.at("if").word(),
                its.at("timeout-minutes").word(), lists, copies(matrix, lists), place.map() ? place.at("name").word() : place.word(),
                its.at("env").pairs(), rights(its.at("permissions")), List.copyOf(steps), its.at("uses").word(),
                box.map() ? box.at("image").word() : box.word(), List.copyOf(its.at("services").under().keySet()), used(its));
    }

    /** How many are made of the lists: one for each way to take a value of each, less those left out, and those that are added. */
    private static int copies(Yam matrix, Map<String, List<String>> lists) {
        if (!matrix.there()) {
            return 1;
        }
        if (!matrix.map() || matrix.under().values().stream().anyMatch(one -> !one.list())) {
            return 0;
        }
        List<Map<String, String>> all = new ArrayList<>();
        if (!lists.isEmpty()) {
            all.add(Map.of());
        }
        for (Map.Entry<String, List<String>> one : lists.entrySet()) {
            List<Map<String, String>> next = new ArrayList<>();
            for (Map<String, String> before : all) {
                for (String value : one.getValue()) {
                    Map<String, String> with = new HashMap<>(before);
                    with.put(one.getKey(), value);
                    next.add(with);
                }
            }
            all = next;
            if (all.size() > 4096) {
                return 0;
            }
        }
        for (Yam one : matrix.at("exclude").each()) {
            Map<String, String> out = one.pairs();
            all.removeIf(its -> out.entrySet().stream().allMatch(pair -> Objects.equals(its.get(pair.getKey()), pair.getValue())));
        }
        int more = 0;
        for (Yam one : matrix.at("include").each()) {
            Map<String, String> with = one.pairs();
            with.keySet().retainAll(lists.keySet());
            boolean there = all.stream().anyMatch(its -> with.entrySet().stream().allMatch(pair -> pair.getValue().equals(its.get(pair.getKey()))));
            more += there ? 0 : 1;
        }
        return all.size() + more;
    }

    private static Set<String> used(Yam its) {
        List<String> all = new ArrayList<>();
        its.every(all);
        return secrets(all);
    }

    /** The secrets some words are given, GitHub's own token left out. */
    static Set<String> secrets(Collection<String> words) {
        Set<String> all = new LinkedHashSet<>();
        for (String one : words) {
            Matcher found = SECRET.matcher(one);
            while (found.find()) {
                String name = found.group(1) != null ? found.group(1) : found.group(2);
                if (!name.equals(TOKEN)) {
                    all.add(name);
                }
            }
        }
        return all;
    }

    /** All it asks GitHub to keep for it, in the order it is used. */
    public Set<String> secrets() {
        Set<String> all = new LinkedHashSet<>(secrets(env.values()));
        jobs.forEach(one -> all.addAll(one.used()));
        return all;
    }

    public Job job(String key) {
        return jobs.stream().filter(one -> one.key().equals(key)).findFirst().orElse(null);
    }

    public Start start(String event) {
        return starts.stream().filter(one -> one.event().equals(event)).findFirst().orElse(null);
    }

    public boolean empty() {
        return broken == null && starts.isEmpty() && jobs.isEmpty();
    }

    /** The step whose lines a line is among, null when it is of none. */
    public Step step(Job job, int index) {
        return job == null || index < 0 || index >= job.steps().size() ? null : job.steps().get(index);
    }

    /** After how many others each job comes; one that waits for itself, by whatever way, comes first. */
    public Map<String, Integer> turns() {
        Map<String, Integer> all = new LinkedHashMap<>();
        jobs.forEach(one -> all.put(one.key(), turn(one, new ArrayList<>())));
        return all;
    }

    private int turn(Job job, List<String> over) {
        if (over.contains(job.key())) {
            return -1;
        }
        List<String> now = new ArrayList<>(over);
        now.add(job.key());
        int most = 0;
        for (String one : job.needs()) {
            Job its = job(one);
            most = its == null ? most : Math.max(most, turn(its, now) + 1);
        }
        return most;
    }

    /** Whether one job waits for another, by whatever way. */
    public boolean waits(String job, String other) {
        return waits(job, other, new LinkedHashSet<>());
    }

    private boolean waits(String job, String other, Set<String> seen) {
        Job its = job(job);
        if (its == null || !seen.add(job)) {
            return false;
        }
        return its.needs().contains(other) || its.needs().stream().anyMatch(one -> waits(one, other, seen));
    }
}
