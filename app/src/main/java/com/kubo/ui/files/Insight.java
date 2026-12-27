package com.kubo.ui.files;

import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Said;
import java.util.List;
import java.util.Set;

/** What Kubo knows of the file that is being written: what fits where somebody is, and what is wrong in it. */
public interface Insight {

    /**
     * Something wrong.
     *
     * @param line  counted from 1, 0 when it is of no line
     * @param cure  the word of what puts it right, empty when somebody has to choose
     */
    record Fault(int line, boolean grave, String words, String cure, Runnable act) {
    }

    YamlLook look();

    /** @return null where nothing can be proposed */
    Ask ask(String text, int caret);

    /** What the line of the caret sets, null when it is nothing known. */
    Said said(String text, int caret);

    default List<Fault> faults() {
        return List.of();
    }

    /** The lines that are not those of the file on the server, counted from 1. */
    default Set<Integer> changed() {
        return Set.of();
    }

    /** The versions of an image are asked of its registry. @param told runs once they are there, or will not come */
    default void versions(String image, Runnable told) {
        told.run();
    }
}
