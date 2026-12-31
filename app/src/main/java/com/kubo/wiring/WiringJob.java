package com.kubo.wiring;

/** What the server says while it does a {@link Plan}, one line at a time. */
public final class WiringJob {

    public enum Kind {
        /** The folder the job is followed in. */
        AT,
        /** A step begins, or is done. */
        STEP, OK,
        /** Everything is taken back, then each step is. */
        BACK, UNDO,
        /** What a program of the server answered. */
        SAID,
        /** What was made again did not hold; what it says itself follows. */
        WEAK,
        /** It waits to be told that one can still come in. */
        HOLD,
        /** A tie that was drawn was tried. */
        KNOCK,
        END
    }

    /** How it ended. */
    public enum End {
        /** Done. */
        OK,
        /** Everything is as it was: a step failed, or nobody could come in any more. */
        BACK,
        /** Something could not be taken back. */
        BROKEN
    }

    /**
     * @param number the step, or the tie that was tried, from 1; 0 when it is about none
     * @param words  what was said; for a tie, yes, no or untried
     */
    public record Told(Kind kind, int number, End end, String words) {
    }

    private WiringJob() {
    }

    /** @return null for a line that says nothing */
    public static Told told(String line) {
        if (!line.startsWith("@@")) {
            return line.isBlank() ? null : new Told(Kind.SAID, 0, null, line.strip());
        }
        String[] part = line.substring(2).strip().split(" ", 3);
        String second = part.length > 1 ? part[1] : "";
        String rest = part.length > 2 ? part[2].strip() : "";
        return switch (part[0]) {
            case "at" -> new Told(Kind.AT, 0, null, second);
            case "step" -> new Told(Kind.STEP, number(second), null, "");
            case "ok" -> new Told(Kind.OK, number(second), null, "");
            case "back" -> new Told(Kind.BACK, number(second), null, "");
            case "undo" -> new Told(Kind.UNDO, number(second), null, "");
            case "hold" -> new Told(Kind.HOLD, number(second), null, "");
            case "weak" -> new Told(Kind.WEAK, 0, null, "");
            case "said" -> new Told(Kind.SAID, 0, null, line.substring(Math.min(line.length(), 7)).strip());
            case "knock" -> new Told(Kind.KNOCK, number(second), null, rest);
            case "end" -> new Told(Kind.END, number(rest), switch (second) {
                case "ok" -> End.OK;
                case "back" -> End.BACK;
                default -> End.BROKEN;
            }, "");
            default -> null;
        };
    }

    private static int number(String text) {
        return text.matches("\\d{1,6}") ? Integer.parseInt(text) : 0;
    }
}
