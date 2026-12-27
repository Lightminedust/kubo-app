package com.kubo.ui.github.file;

import com.kubo.github.file.Flaw;
import com.kubo.github.file.RepoSeen;
import com.kubo.github.file.Workflow;
import com.kubo.github.file.Workflow.Job;
import com.kubo.github.file.Workflow.Step;
import com.kubo.github.file.WorkflowMade;
import java.util.List;

/** What a click on the drawing of a workflow opens. */
interface FlowHands {

    /** The parts its settings are cut in: those of the whole of it, of one job, and of one step. */
    enum Part { FLAWS, STARTS, RIGHTS, SECRETS, VARIABLES, SAME, ADD, RUNNER, AFTER, WHEN, TIMES, MINUTES, PLACE, STEPS, KEY, DOES, WITH, NAME, MORE }

    /** @param seen what git tells of the repository, {@link RepoSeen#NONE} as long as it is not known */
    record View(Workflow flow, String name, List<Flaw> flaws, RepoSeen seen) {

        List<Flaw> of(Job job) {
            return flaws.stream().filter(one -> one.job().equals(job.key())).toList();
        }

        List<Flaw> of(Job job, Step step) {
            return flaws.stream().filter(one -> one.job().equals(job.key()) && one.step() == step.index()).toList();
        }
    }

    /** @param job null for the whole file; @param step null for the whole job; @param part the one that is opened, null for none in particular */
    void open(Job job, Step step, Part part);

    /** The file as it is written. */
    void text();

    void cure(Flaw flaw);

    /** An empty file becomes one of those. */
    void make(WorkflowMade made);
}
