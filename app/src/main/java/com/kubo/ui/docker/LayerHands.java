package com.kubo.ui.docker;

import com.kubo.docker.Dockerfile;
import com.kubo.docker.Dockerfile.Step;
import com.kubo.docker.DockerfileCheck.Flaw;
import com.kubo.docker.DockerfileMade;
import java.util.Collection;
import java.util.List;

/** What a click on the drawing of a Dockerfile opens. */
interface LayerHands {

    /** The parts its settings are cut in: those of the whole of it, then those of one of its lines. */
    enum Part { FLAWS, STARTS, USER, PORTS, VARIABLES, HEALTH, LEFT, IMAGES, ADD, IMAGE, PACKAGES, COPIED, NAMES, LINE }

    /**
     * What is drawn.
     *
     * @param there  the names in its folder, none when they are not known
     * @param ignore the text of {@code .dockerignore}, empty when there is none
     */
    record View(Dockerfile file, String name, Collection<String> there, String ignore, List<Flaw> flaws, List<Dockerfile.Again> again) {

        List<Flaw> of(Step step) {
            return flaws.stream().filter(one -> one.step().index() == step.index()).toList();
        }

        /** What the image does not take of the folder, in the order it is written. */
        List<String> left() {
            return ignore.lines().map(String::strip).filter(one -> !one.isEmpty() && !one.startsWith("#")).toList();
        }
    }

    /** @param step null for the whole file; @param part the one of its settings that is opened, null for none in particular */
    void open(Step step, Part part);

    /** The file as it is written. */
    void text();

    void cure(Flaw flaw);

    /** An empty file becomes one of those. */
    void make(DockerfileMade made);
}
