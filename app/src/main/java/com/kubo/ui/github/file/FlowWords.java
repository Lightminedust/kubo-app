package com.kubo.ui.github.file;

import static com.kubo.i18n.Words.t;

import com.kubo.github.file.ActionsBook;
import com.kubo.github.file.Flaw;
import com.kubo.github.file.KnownAction;
import com.kubo.github.file.Workflow;
import com.kubo.github.file.Workflow.Job;
import com.kubo.github.file.Workflow.Rights;
import com.kubo.github.file.Workflow.Start;
import com.kubo.github.file.Workflow.Step;
import com.kubo.github.file.WorkflowCheck;
import com.kubo.i18n.Words;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.tasks.TaskWords;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A workflow in the words of somebody who never wrote one. */
final class FlowWords {

    private static final Pattern REF = Pattern.compile("(?:\\$\\{\\{\\s*)?github\\.ref(?:_name)?\\s*==\\s*'(?:refs/heads/)?([^']+)'(?:\\s*}})?");

    private FlowWords() {
    }

    // What starts it

    static String start(String event) {
        return switch (event) {
            case "push" -> Words.context("git", "a push");
            case "pull_request", "pull_request_target" -> t("a pull request");
            case "workflow_dispatch" -> t("by hand");
            case "schedule" -> t("at set hours");
            case "release" -> t("a release");
            case "workflow_run" -> t("after another workflow");
            case "workflow_call" -> t("called by another");
            case "issues" -> t("an issue");
            case "issue_comment" -> t("a comment");
            case "repository_dispatch" -> t("another program");
            case "create" -> t("a new branch or tag");
            case "delete" -> t("a branch or tag taken away");
            default -> event;
        };
    }

    /** What it is held to, one line for each thing. */
    static List<String> held(Start start) {
        List<String> all = new ArrayList<>();
        for (Workflow.Time one : start.times()) {
            CronSchedule cron = WorkflowCheck.cron(one.cron());
            all.add((cron == null ? one.cron() : TaskWords.when(cron)) + " " + (one.zone().isEmpty() ? "utc" : town(one.zone())));
        }
        if (start.event().equals("pull_request_target")) {
            all.add(t("with the secrets"));
        }
        start.only().forEach((key, list) -> {
            String its = String.join(", ", list);
            if (!list.isEmpty()) {
                all.add(switch (key) {
                    case "branches" -> t("on {0}", its);
                    case "branches-ignore" -> t("not on {0}", its);
                    case "tags" -> t("tag {0}", its);
                    case "paths" -> t("when {0} changes", its);
                    case "paths-ignore" -> t("not for {0}", its);
                    case "workflows" -> its;
                    case "types" -> String.join(", ", list.stream().map(FlowWords::type).toList());
                    default -> key + " " + its;
                });
            }
        });
        if (!start.inputs().isEmpty()) {
            all.add(t("asks for {0}", String.join(", ", start.inputs().stream().map(Workflow.Input::name).toList())));
        }
        return all;
    }

    static String town(String zone) {
        return zone.substring(zone.lastIndexOf('/') + 1).replace('_', ' ');
    }

    private static String type(String type) {
        return switch (type) {
            case "opened" -> t("opened");
            case "synchronize" -> t("changed since");
            case "reopened" -> t("opened again");
            case "closed" -> t("closed");
            case "published" -> t("published");
            case "completed" -> t("ended");
            default -> type.replace('_', ' ');
        };
    }

    static String starts(Workflow flow) {
        return flow.starts().isEmpty() ? t("nothing") : String.join(", ", flow.starts().stream().map(one -> start(one.event())).toList());
    }

    // What it may do

    static String rights(Rights rights) {
        if (rights == null) {
            return t("what the repository lets it");
        }
        if (rights.all()) {
            return t("everything");
        }
        if (rights.word().equals("read-all")) {
            return t("reads everything, changes nothing");
        }
        List<String> writes = rights.writes().stream().map(FlowWords::scope).toList();
        return writes.isEmpty() ? rights.each().values().stream().anyMatch(one -> one.equals("read")) ? t("only reads") : t("nothing")
                : t("changes {0}", String.join(", ", writes));
    }

    static String scope(String scope) {
        String its = ActionsBook.may(scope);
        return its.isEmpty() ? scope : its;
    }

    // Its jobs

    static String runner(Job job) {
        if (!job.uses().isEmpty()) {
            return job.uses().replaceFirst("^\\./\\.github/workflows/", "");
        }
        String its = job.runner();
        Matcher matrix = Pattern.compile("\\$\\{\\{\\s*matrix\\.([\\w-]+)\\s*}}").matcher(its);
        if (matrix.matches() && job.matrix().containsKey(matrix.group(1))) {
            return String.join(", ", job.matrix().get(matrix.group(1)));
        }
        return its.isEmpty() ? t("no computer") : its;
    }

    /** @return empty when it is always done */
    static String when(String said) {
        if (said.isBlank()) {
            return "";
        }
        String its = said.strip().replaceFirst("^\\$\\{\\{\\s*(.*?)\\s*}}$", "$1");
        Matcher ref = REF.matcher(its);
        if (ref.matches()) {
            return t("only on {0}", ref.group(1));
        }
        return switch (its.replace(" ", "")) {
            case "always()" -> t("whatever happened");
            case "failure()" -> t("only after a failure");
            case "success()" -> "";
            case "cancelled()" -> t("only when it was stopped");
            case "!cancelled()" -> t("unless it was stopped");
            case "github.event_name=='push'" -> t("only for a push");
            case "github.event_name=='pull_request'" -> t("only for a pull request");
            case "startsWith(github.ref,'refs/tags/')", "github.ref_type=='tag'" -> t("only for a tag");
            default -> t("only if {0}", its);
        };
    }

    static String times(Job job) {
        return job.copies() == 0 ? "× ?" : "× " + job.copies();
    }

    // Its steps

    static String step(Step step) {
        if (!step.name().isEmpty()) {
            return step.name();
        }
        if (!step.uses().isEmpty()) {
            return action(step);
        }
        return command(step.run());
    }

    static String command(String run) {
        List<String> lines = run.lines().map(String::strip).filter(one -> !one.isEmpty() && !one.startsWith("#") && !one.matches("set -\\w+"))
                .toList();
        return lines.isEmpty() ? "" : lines.get(0) + (lines.size() > 1 ? "  +" + (lines.size() - 1) : "");
    }

    private static String action(Step step) {
        String its = step.action().replaceFirst("^docker://", "");
        return its.startsWith("docker/") ? "docker " + its.substring(7).replaceFirst("-action$", "")
                : its.replaceFirst("^(actions|github)/", "").replaceFirst("^[\\w-]+/(?=[\\w-]+-action$)", "");
    }

    /** What stands after what a step is called: the version of an action, or what a named one really does. */
    static String beside(Step step) {
        if (step.name().isEmpty()) {
            return step.version().length() > 12 ? step.version().substring(0, 7) : step.version();
        }
        return step.uses().isEmpty() ? command(step.run()) : action(step) + (step.version().isEmpty() ? "" : " "
                + (step.version().length() > 12 ? step.version().substring(0, 7) : step.version()));
    }

    static String does(Step step) {
        if (step.uses().isEmpty()) {
            return command(step.run());
        }
        KnownAction known = KnownAction.find(step.action());
        return known == null ? step.uses() : known.said();
    }

    static String pairs(Map<String, String> all) {
        return all.isEmpty() ? t("nothing") : String.join(", ", all.keySet());
    }

    // What is wrong

    static String said(Flaw flaw) {
        String key = flaw.key();
        String said = flaw.said();
        return switch (flaw.what()) {
            case BROKEN -> said.isEmpty() ? t("line {0} cannot be read", flaw.line()) : t("line {0}: {1}", flaw.line(), said);
            case UNKNOWN -> t("{0} is not known, {1} is", key, said);
            case NO_START -> t("nothing starts it");
            case NO_JOB -> t("it has no job");
            case WRONG_TIME -> t("{0} is no hour github takes", said);
            case NO_RUNNER -> t("{0} says no computer to run on", flaw.job());
            case OLD_RUNNER -> t("{0} is not lent any more", key);
            case NO_STEPS -> t("{0} does nothing", flaw.job());
            case NEEDS_NOBODY -> t("{0} waits for {1}, that is not there", flaw.job(), key);
            case NEEDS_ROUND -> t("{0} waits for itself", flaw.job());
            case NEEDS_UNSAID -> t("{0} reads {1} without waiting for it", flaw.job(), key);
            case BOTH -> t("a step is an action or a command, not both");
            case NEITHER -> t("this step does nothing");
            case NO_VERSION -> t("{0} says no version", key);
            case OLD_ACTION -> t("github does not run {0} any more", key);
            case STRANGER -> t("the code of anybody is run with the secrets");
            case TYPED -> t("anybody can write {0}, and it is run as a command", key);
            case OLD_OUTPUT -> t("::set-output is the old way, github is taking it away");
            case MOVES -> t("{0} can change from one day to the next", key);
            case ALL_RIGHTS -> t("it may change everything");
            case NO_RIGHT -> t("{0} is not let change {1}", key, scope(said));
            case SECRET -> t("a password or a key is written in line {0}", flaw.line());
            default -> key;
        };
    }

    /** The word of what puts it right, null when somebody has to choose. */
    static String cure(Flaw flaw) {
        if (flaw.cure() == null) {
            return null;
        }
        return switch (flaw.what()) {
            case UNKNOWN, OLD_RUNNER, NEEDS_NOBODY -> flaw.said().isEmpty() ? t("take it out") : flaw.said();
            case NO_RUNNER -> "ubuntu-latest";
            case NO_VERSION, OLD_ACTION, MOVES -> flaw.said();
            case NEEDS_UNSAID -> t("wait for it");
            case TYPED -> t("pass it apart");
            case OLD_OUTPUT -> t("write it the new way");
            case ALL_RIGHTS -> t("only read");
            case NO_RIGHT -> t("let it");
            default -> t("fix");
        };
    }
}
