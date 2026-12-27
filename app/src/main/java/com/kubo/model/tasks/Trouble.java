package com.kubo.model.tasks;

/**
 * What is wrong with a task, the thing it is about, and what the cure needs to know.
 *
 * @param what  what it is about: a program, a file, a script, the names of scripts
 * @param where where it is instead, or the word for how it ended; empty when there is nothing to add
 * @param count how many, or an exit code, or a line counted from 1; -1 when it means nothing
 */
public record Trouble(Kind kind, String what, String where, int count) {

    /** The worst first: what never runs and says nothing of it comes before what ran and failed. */
    public enum Kind {
        /** Cron itself is not running: none of its lines is. */
        CRON_STOPPED(Weight.NEVER),
        /** Debian's cron leaves out a file of /etc/cron.d whose name has a dot, and does not say so. */
        FILE_NAME(Weight.NEVER),
        /** Others than root may write the file: cron does not trust it. */
        FILE_RIGHTS(Weight.NEVER),
        /** Its last line has no end: Debian's cron leaves out the whole file. */
        FILE_END(Weight.NEVER),
        /** Another line of the file is not one cron takes: Debian's cron leaves out the whole file. */
        FILE_LINE(Weight.NEVER),
        /** Its schedule is not one cron takes. */
        SCHEDULE(Weight.NEVER),
        /** The user it runs as does not exist. */
        NO_USER(Weight.NEVER),
        /** The service its timer starts does not exist. */
        NO_SERVICE(Weight.NEVER),
        /** Cron looks for programs in fewer folders than a terminal does. */
        NOT_FOUND(Weight.BROKEN),
        /** The script it runs is not there any more. */
        GONE(Weight.BROKEN),
        NOT_EXECUTABLE(Weight.BROKEN),
        /** Its script was written on Windows: the ends of its lines stop the shell. */
        WINDOWS(Weight.BROKEN),
        /** Its script calls, on this line, a program that is not where cron looks. */
        CALLS(Weight.BAD),
        FAILED(Weight.BAD),
        CUT(Weight.BAD),
        /** What it saved last has nothing in it. */
        EMPTY(Weight.BAD),
        /** Several of it at once: it takes longer than the time between two of them. */
        PILED(Weight.BAD),
        /** Scripts of the folder it runs are left out. */
        SCRIPTS(Weight.BAD),
        MISSED(Weight.LATE),
        ASLEEP(Weight.LATE),
        /** It runs now and will not after the server restarts. */
        NOT_AT_BOOT(Weight.LATE);

        private final Weight weight;

        Kind(Weight weight) {
            this.weight = weight;
        }
    }

    public enum Weight {
        /** Nothing starts it. */
        NEVER,
        /** It is started at its hour, and stops there: what it runs is missing, or cannot be run. */
        BROKEN,
        /** It ran, or will, and something of it does not go well. */
        BAD,
        /** It did not run when it should have, or may not one day. */
        LATE
    }

    public Trouble {
        what = what == null ? "" : what;
        where = where == null ? "" : where;
    }

    static Trouble of(Kind kind, String what) {
        return new Trouble(kind, what, "", -1);
    }

    public Weight weight() {
        return kind.weight;
    }
}
