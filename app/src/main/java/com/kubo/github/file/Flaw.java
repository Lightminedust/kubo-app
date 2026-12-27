package com.kubo.github.file;

import com.kubo.docker.ComposeEdit.Refused;

/**
 * Something wrong in a file of git or GitHub.
 *
 * @param job  the job it is in, empty for none
 * @param step the step of that job, -1 for none
 * @param key  what it is about
 * @param said what is wrong of it, or what it should be
 * @param line counted from 1, 0 when it is of no line
 * @param cure what puts the text right, null when somebody has to choose
 */
public record Flaw(What what, boolean grave, String job, int step, String key, String said, int line, Cure cure) {

    /** What a cure makes of the text. */
    public interface Cure {
        String of(String text) throws Refused;
    }

    public enum What {
        BROKEN, UNKNOWN,
        // A workflow
        NO_START, NO_JOB, NO_EVENT, WRONG_TIME, NO_RUNNER, OLD_RUNNER, NO_STEPS, NEEDS_NOBODY, NEEDS_ROUND, NEEDS_UNSAID, BOTH, NEITHER, NO_VERSION,
        OLD_ACTION, STRANGER, TYPED, OLD_OUTPUT, MOVES, ALL_RIGHTS, NO_RIGHT, SECRET,
        // What Dependabot looks after
        NO_KIND, NO_FOLDER, NO_INTERVAL,
        // What git does not see
        FOLLOWED, NOT_HELD, TWICE, UNDER_HELD, SPACE,
        // Who is asked
        NO_OWNER, BAD_OWNER, COVERED, NOT_TAKEN,
        // Its settings
        TOKEN, PLAIN_HTTP, KEPT_OPEN, ANY_FOLDER, NO_CHECK, NO_REMOTE
    }

    Flaw(What what, boolean grave, String key, String said, int line, Cure cure) {
        this(what, grave, "", -1, key, said, line, cure);
    }
}
