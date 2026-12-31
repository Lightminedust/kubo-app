package com.kubo.command;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;

/** What a program says as it ends, where the number alone means something. Windows gives numbers of its own. */
public final class ExitCodes {

    private ExitCodes() {
    }

    /** In a few words, or null when it is only a number. */
    public static String known(int code) {
        return switch (code) {
            case 126, 0x80070005 -> t("no right to run it");
            case 127, 0x80070002, 0x80070003 -> t("command not found");
            case 137 -> Words.context("task", "killed");
            case 139, 0xC0000005, 0xC0000409 -> t("native crash");
            // Closed with its window or by hand, and stopped by the Task Scheduler.
            case 0xC000013A, 0x40010004, 0x41306 -> Words.context("task", "stopped");
            default -> null;
        };
    }

    /** The number as its system writes it: those of Windows are read and looked up in sixteens. */
    public static String written(int code) {
        return code < 0 || code > 0xffff ? String.format("0x%08X", code) : Integer.toString(code);
    }
}
