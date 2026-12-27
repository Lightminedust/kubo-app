package com.kubo.github.file;

import com.kubo.docker.Book;
import com.kubo.docker.YamlPen;
import com.kubo.github.file.Flaw.What;
import com.kubo.github.file.Workflow.Job;
import com.kubo.github.file.Workflow.Start;
import com.kubo.github.file.Workflow.Step;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.shell.ShellSecrets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What is wrong in a workflow: what GitHub refuses, what no longer runs, and what lets a stranger in. */
public final class WorkflowCheck {

    private static final Pattern TOLD = Pattern.compile("\\$\\{\\{\\s*([^}]*?)\\s*}}");
    /** What anybody on GitHub can write: a title, a message, the name of a branch. */
    private static final Pattern ANYBODY = Pattern.compile("github\\.head_ref|github\\.event\\.(?:issue|pull_request|discussion)\\.(?:title|body)"
            + "|github\\.event\\.(?:comment|review|review_comment)\\.body|github\\.event\\.pull_request\\.head\\.(?:ref|label|repo\\.default_branch)"
            + "|github\\.event\\.head_commit\\.(?:message|author\\.(?:name|email))|github\\.event\\.pages\\[?.*page_name"
            + "|github\\.event\\.workflow_run\\.(?:head_branch|head_commit\\.message)");
    private static final Pattern NEEDS = Pattern.compile("\\bneeds\\.([A-Za-z_][\\w-]*)\\.");
    private static final Set<String> NOT_SHELL = Set.of("pwsh", "powershell", "cmd", "python");

    private final String text;
    private final Workflow flow;
    private final List<Flaw> all = new ArrayList<>();

    private WorkflowCheck(String text, Workflow flow) {
        this.text = text;
        this.flow = flow;
    }

    public static List<Flaw> of(String text, Workflow flow) {
        if (flow.broken() != null) {
            return List.of(new Flaw(What.BROKEN, true, "", flow.broken().why(), flow.broken().line(), null));
        }
        if (flow.empty() && text.lines().allMatch(one -> one.isBlank() || one.strip().startsWith("#"))) {
            return List.of();
        }
        WorkflowCheck its = new WorkflowCheck(text, flow);
        its.keys();
        its.starts();
        its.whole();
        flow.jobs().forEach(its::job);
        its.all.sort(Comparator.comparing((Flaw one) -> !one.grave()));
        return List.copyOf(its.all);
    }

    private void add(What what, boolean grave, String job, int step, String key, String said, int line, Flaw.Cure cure) {
        all.add(new Flaw(what, grave, job, step, key, said, line, cure));
    }

    // What is written

    /** A key nobody knows, when it looks like one that is known: what GitHub added since is left alone. */
    private void keys() {
        try {
            unknown(ActionsBook.workflow(), Yam.of(text), new ArrayList<>(), "", -1, all);
        } catch (Yam.Broken wrong) {
            throw new IllegalStateException(wrong);
        }
    }

    static void unknown(Book book, Yam its, List<String> path, String job, int step, List<Flaw> all) {
        its.under().forEach((key, value) -> {
            List<String> now = new ArrayList<>(path);
            now.add(key);
            if (book.wrong(now)) {
                String near = book.nearest(now);
                if (!near.isEmpty() && !its.under().containsKey(near)) {
                    int line = value.line();
                    all.add(new Flaw(What.UNKNOWN, true, job, step, key, near, line, text -> WorkflowEdit.rename(text, line, key, near)));
                }
                return;
            }
            unknown(book, value, now, path.size() == 1 && path.get(0).equals("jobs") ? key : job, step, all);
        });
        int at = 0;
        for (Yam one : its.each()) {
            List<String> now = new ArrayList<>(path);
            now.add("[]");
            unknown(book, one, now, job, path.size() == 3 && path.get(2).equals("steps") ? at : step, all);
            at++;
        }
    }

    // What starts it, and what it may do

    private void starts() {
        if (flow.starts().isEmpty()) {
            add(What.NO_START, true, "", -1, "on", "", 0, null);
        }
        for (Start one : flow.starts()) {
            for (Workflow.Time time : one.times()) {
                if (cron(time.cron()) == null) {
                    add(What.WRONG_TIME, true, "", -1, "schedule", time.cron(), time.line(), null);
                }
            }
        }
    }

    /** @return null for one GitHub does not take */
    public static CronSchedule cron(String text) {
        try {
            return text.isBlank() || text.strip().startsWith("@") ? null : CronSchedule.parse(text.strip());
        } catch (RuntimeException wrong) {
            return null;
        }
    }

    private void whole() {
        if (flow.jobs().isEmpty()) {
            add(What.NO_JOB, true, "", -1, "jobs", "", 0, null);
        }
        if (flow.rights() != null && flow.rights().all()) {
            add(What.ALL_RIGHTS, false, "", -1, "permissions", "", flow.rights().line(),
                    text -> WorkflowEdit.set(text, Map.of("contents", "read"), "permissions"));
        }
        for (ShellSecrets.Secret one : ShellSecrets.find(text)) {
            String said = text.substring(one.start(), one.end());
            // A short word is what a database of the tests is opened with.
            if (!said.contains("${{") && !(one.kind().startsWith("password") && said.length() < 12)) {
                add(What.SECRET, true, "", -1, "", "", one.line(), null);
            }
        }
    }

    // One job

    private void job(Job job) {
        String key = job.key();
        if (job.rights() != null && job.rights().all()) {
            add(What.ALL_RIGHTS, false, key, -1, "permissions", "", job.rights().line(),
                    text -> WorkflowEdit.set(text, Map.of("contents", "read"), "jobs", key, "permissions"));
        }
        for (String one : job.needs()) {
            if (flow.job(one) == null) {
                String near = flow.jobs().stream().map(Job::key).filter(its -> !its.equals(key) && one.length() > 2 && Book.near(its, one))
                        .findFirst().orElse("");
                List<String> next = job.needs().stream().map(its -> its.equals(one) ? near : its).filter(its -> !its.isEmpty()).distinct().toList();
                add(What.NEEDS_NOBODY, true, key, -1, one, near, job.line(), text -> WorkflowEdit.needs(text, key, next));
            }
        }
        if (flow.waits(key, key)) {
            add(What.NEEDS_ROUND, true, key, -1, "needs", "", job.line(), null);
        }
        unsaid(job);
        if (!job.uses().isEmpty()) {
            return;
        }
        if (job.runsOn().isEmpty()) {
            add(What.NO_RUNNER, true, key, -1, "runs-on", "", job.line(), text -> WorkflowEdit.set(text, "ubuntu-latest", "jobs", key, "runs-on"));
        }
        for (String one : job.runsOn()) {
            String now = ActionsBook.RETIRED.get(one);
            if (now != null) {
                add(What.OLD_RUNNER, true, key, -1, one, now, job.line(), text -> WorkflowEdit.swap(text, one, now, "jobs", key, "runs-on"));
            }
        }
        job.matrix().forEach((name, values) -> values.stream().filter(ActionsBook.RETIRED::containsKey).forEach(one -> {
            String now = ActionsBook.RETIRED.get(one);
            add(What.OLD_RUNNER, true, key, -1, one, now, job.line(), values.contains(now)
                    ? text -> WorkflowEdit.set(text, values.stream().filter(its -> !its.equals(one)).toList(), "jobs", key, "strategy",
                    "matrix", name)
                    : text -> WorkflowEdit.swap(text, one, now, "jobs", key, "strategy", "matrix", name));
        }));
        if (job.steps().isEmpty()) {
            add(What.NO_STEPS, true, key, -1, "steps", "", job.line(), null);
        }
        job.steps().forEach(one -> step(job, one));
        rights(job);
    }

    /** What a step asks of GitHub while the file does not let it: once it says what is allowed, all the rest is refused. */
    private void rights(Job job) {
        Workflow.Rights its = job.rights() != null ? job.rights() : flow.rights();
        if (its == null || !its.word().isEmpty()) {
            return;
        }
        boolean here = job.steps().stream().anyMatch(one -> one.action().equals("docker/login-action")
                && one.with().getOrDefault("registry", "").equals("ghcr.io") && one.with().getOrDefault("password", "").matches(
                ".*(GITHUB_TOKEN|github\\.token).*"));
        for (Step one : job.steps()) {
            switch (one.action()) {
                case "docker/build-push-action" -> {
                    if (here && one.with().getOrDefault("push", "").equals("true")) {
                        right(job, one, its, "packages");
                    }
                }
                case "actions/deploy-pages" -> {
                    right(job, one, its, "pages");
                    right(job, one, its, "id-token");
                }
                case "softprops/action-gh-release" -> right(job, one, its, "contents");
                case "github/codeql-action/analyze" -> right(job, one, its, "security-events");
                default -> {
                }
            }
        }
    }

    private void right(Job job, Step step, Workflow.Rights its, String scope) {
        if (its.each().getOrDefault(scope, "").equals("write")) {
            return;
        }
        Object[] path = job.rights() != null ? new Object[]{"jobs", job.key(), "permissions", scope} : new Object[]{"permissions", scope};
        add(What.NO_RIGHT, true, job.key(), step.index(), step.action(), scope, step.line(), text -> WorkflowEdit.set(text, "write", path));
    }

    /** What is read of a job this one does not wait for is empty. */
    private void unsaid(Job job) {
        Set<String> read = new LinkedHashSet<>();
        List<String> words = new ArrayList<>(List.of(job.when(), job.environment()));
        words.addAll(job.env().values());
        job.matrix().values().forEach(words::addAll);
        for (Step one : job.steps()) {
            words.addAll(List.of(one.run(), one.when(), one.name()));
            words.addAll(one.with().values());
            words.addAll(one.env().values());
        }
        for (String one : words) {
            Matcher needs = NEEDS.matcher(one);
            while (needs.find()) {
                read.add(needs.group(1));
            }
        }
        for (String one : read) {
            if (!job.needs().contains(one) && flow.job(one) != null && !one.equals(job.key())) {
                List<String> next = new ArrayList<>(job.needs());
                next.add(one);
                add(What.NEEDS_UNSAID, true, job.key(), -1, one, "", job.line(), flow.waits(one, job.key()) ? null
                        : text -> WorkflowEdit.needs(text, job.key(), next));
            }
        }
    }

    private void step(Job job, Step step) {
        String key = job.key();
        int at = step.index();
        if (!step.uses().isEmpty() && !step.run().isEmpty()) {
            add(What.BOTH, true, key, at, "uses", "", step.line(), null);
        }
        if (step.uses().isEmpty() && step.run().isEmpty()) {
            if (bare(job, at)) {
                add(What.NEITHER, true, key, at, "run", "", step.line(), null);
            }
            return;
        }
        if (!step.uses().isEmpty() && !step.own()) {
            action(key, step);
        }
        if (step.run().contains("::set-output ") || step.run().contains("::save-state ")) {
            boolean known = !WorkflowEdit.outputs(step.run()).matches("(?s).*::(set-output|save-state) .*");
            add(What.OLD_OUTPUT, true, key, at, "run", "", step.line(), known ? WorkflowEdit::outputs : null);
        }
        Set<String> typed = new LinkedHashSet<>();
        Matcher told = TOLD.matcher(step.run());
        while (told.find()) {
            if (ANYBODY.matcher(told.group(1)).find()) {
                typed.add(told.group(1));
            }
        }
        boolean shell = !NOT_SHELL.contains(step.shell()) && (!step.shell().isEmpty()
                || job.runsOn().stream().noneMatch(one -> one.startsWith("windows")
                || one.contains("${{")));
        for (String one : typed) {
            boolean plain = ANYBODY.matcher(one).matches();
            add(What.TYPED, true, key, at, one, "", step.line(), shell && plain ? text -> WorkflowEdit.apart(text, key, at, one) : null);
        }
    }

    /** Whether a step without a command or an action has none of the newer ways to do something either. */
    private boolean bare(Job job, int at) {
        try {
            return YamlPen.of(text).keys("jobs", job.key(), "steps", at).stream()
                    .noneMatch(one -> one.matches("wait|wait-all|cancel|parallel|background"));
        } catch (com.kubo.docker.ComposeEdit.Refused refused) {
            return false;
        }
    }

    private void action(String job, Step step) {
        int at = step.index();
        KnownAction known = KnownAction.find(step.action());
        if (step.version().isEmpty()) {
            add(What.NO_VERSION, true, job, at, step.uses(), known == null ? "" : known.version(), step.line(), known == null ? null
                    : text -> WorkflowEdit.set(text, step.uses() + "@" + known.version(), "jobs", job, "steps", at, "uses"));
            return;
        }
        if (known != null && known.gone(step.version())) {
            add(What.OLD_ACTION, true, job, at, step.uses(), known.version(), step.line(),
                    text -> WorkflowEdit.set(text, step.action() + "@" + known.version(), "jobs", job, "steps", at, "uses"));
        }
        if (step.version().matches("main|master|latest|develop|dev|HEAD") && !step.action().matches("(actions|github)/.*")) {
            boolean better = known != null && !known.version().equals(step.version());
            add(What.MOVES, false, job, at, step.uses(), better ? known.version() : "", step.line(), better
                    ? text -> WorkflowEdit.set(text, step.action() + "@" + known.version(), "jobs", job, "steps", at, "uses") : null);
        }
        if (known != null) {
            for (String one : step.with().keySet()) {
                if (known.term(one) != null) {
                    continue;
                }
                String near = known.with().stream().map(Book.Term::key).filter(its -> Book.near(its, one) && !step.with().containsKey(its))
                        .findFirst()
                        .orElse("");
                if (!near.isEmpty()) {
                    int line = line("jobs", job, "steps", at, "with", one);
                    add(What.UNKNOWN, true, job, at, one, near, line, text -> WorkflowEdit.rename(text, line, one, near));
                }
            }
        }
        // The code of somebody else, run with what only the owners of this one should hold.
        if (step.action().equals("actions/checkout") && flow.start("pull_request_target") != null
                && step.with().getOrDefault("ref", "").matches(".*(pull_request\\.head|head_ref|/merge).*")) {
            add(What.STRANGER, true, job, at, "pull_request_target", "", step.line(), null);
        }
    }

    private int line(Object... path) {
        try {
            return YamlPen.of(text).line(path);
        } catch (com.kubo.docker.ComposeEdit.Refused refused) {
            return 0;
        }
    }
}
