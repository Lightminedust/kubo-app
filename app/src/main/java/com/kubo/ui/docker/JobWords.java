package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Jobs;
import com.kubo.model.docker.Box;
import com.kubo.ui.Parts;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What a job is at, and how it ended, in words. */
public final class JobWords {

    private static final Pattern NO_TAG = Pattern.compile("manifest for (\\S+) not found|(\\S+): not found$");
    private static final Pattern NO_IMAGE = Pattern.compile("pull access denied for ([^\\s,]+)");

    private JobWords() {
    }

    /** What it does now, or null when that line says nothing of it. */
    public static String doing(Jobs.Told told, String stack) {
        if (told.step() == null) {
            return null;
        }
        String about = told.about();
        return switch (told.step()) {
            case FETCH -> t("downloading {0}", Box.program(about) + (Box.tag(about).isEmpty() ? "" : " " + Box.tag(about)));
            case CHECK -> t("checking the file");
            case BUILD -> t("building {0}", about);
            case STOP -> t("stopping");
            case COPY -> t("copying {0}", shown(about, stack));
            case FILL -> t("filling {0}", shown(about, stack));
            case PACK -> t("packing {0}", shown(about, stack));
            case MAKE -> t("making it again");
            case START -> t("starting");
            case WAIT -> t("waiting until it holds");
            case BACK -> t("going back");
        };
    }

    private static String shown(String volume, String stack) {
        return !stack.isEmpty() && volume.startsWith(stack + "_") ? volume.substring(stack.length() + 1) : volume;
    }

    /** What Docker says of an image there is not, or that is not for everybody; null for anything else. */
    static String missing(String said) {
        Matcher none = NO_TAG.matcher(said);
        if (none.find()) {
            String image = none.group(1) == null ? none.group(2) : none.group(1);
            return t("there is no {0}", (Box.program(image) + " " + Box.tag(image)).strip());
        }
        Matcher shut = NO_IMAGE.matcher(said);
        return shut.find() ? t("{0} does not exist, or asks to sign in", shut.group(1)) : null;
    }

    /** What went wrong. */
    private static String why(YardJobs.Outcome outcome) {
        String said = Parts.lower(outcome.words());
        String[] reason = outcome.reason().split(" ", 2);
        String what = switch (reason[0]) {
            case "fetch" -> missing(said) == null ? t("the image could not be downloaded") : missing(said);
            case "file" -> t("the file could not be written");
            case "build" -> t("its image could not be built");
            case "space" -> t("not enough room on the disk for the copy");
            case "tool" -> t("copying needs root here");
            case "check" -> t("compose refuses the new file");
            case "stop" -> t("it could not be stopped");
            case "copy" -> t("the copy failed");
            case "there" -> t("something of that name is there already");
            case "make" -> t("docker refused to make it");
            case "hold" -> reason.length > 1 ? t("{0} did not hold", reason[1].strip()) : t("it did not hold");
            case "data" -> t("its data could not be put back");
            default -> "";
        };
        if (reason[0].equals("fetch") && missing(said) != null) {
            return what;
        }
        return what.isEmpty() ? said.isEmpty() ? t("it failed without saying why") : said : said.isEmpty() ? what : what + ": " + said;
    }

    /**
     * How it ended when it did not go well.
     *
     * @param before what is back, such as a version, or empty
     */
    static String ended(YardJobs.Outcome outcome, String before) {
        if (outcome.end() == null) {
            return t("the line was cut, how it ended is not known");
        }
        return switch (outcome.end()) {
            case OK -> t("done");
            case FAILED -> t("{0}, nothing changed", why(outcome));
            case BACK -> before.isEmpty() ? t("{0}, the one before is back", why(outcome)) : t("{0}, {1} is back", why(outcome), before);
            case LEFT -> why(outcome);
            case BROKEN -> t("{0}, and the one before did not come back", why(outcome));
        };
    }

    /** The same of a whole stack. */
    public static String over(YardJobs.Outcome outcome) {
        if (outcome.end() == null) {
            return t("the line was cut, how it ended is not known");
        }
        return switch (outcome.end()) {
            case OK, FAILED, LEFT -> ended(outcome, "");
            case BACK -> t("{0}, everything is back as it was", why(outcome));
            case BROKEN -> t("{0}, and what was there did not come back", why(outcome));
        };
    }

    /** "4 s", or nothing when it was not away. */
    static String cut(int away) {
        return away < 0 ? "" : away < 60 ? t("cut {0} s", away) : t("cut {0} min", Math.round(away / 60.0));
    }
}
