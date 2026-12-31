package com.kubo.here.sh;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** {@code kill}: ends a program, or looks whether it is there. */
final class Kill {

    private static final List<String> SIGNALS = List.of("0", "HUP", "INT", "QUIT", "ILL", "TRAP", "ABRT", "BUS", "FPE", "KILL", "USR1", "SEGV",
            "USR2", "PIPE", "ALRM", "TERM", "STKFLT", "CHLD", "CONT", "STOP", "TSTP");

    private Kill() {
    }

    static int run(Shell shell, List<String> given) {
        List<String> args = new ArrayList<>(given);
        String signal = "TERM";
        if (!args.isEmpty() && args.get(0).equals("-s") && args.size() > 1) {
            signal = args.get(1);
            args.subList(0, 2).clear();
        } else if (!args.isEmpty() && args.get(0).startsWith("-") && args.get(0).length() > 1 && !args.get(0).equals("--")) {
            signal = args.remove(0).substring(1);
        }
        if (!args.isEmpty() && args.get(0).equals("--")) {
            args.remove(0);
        }
        signal = signal.startsWith("SIG") ? signal.substring(3) : signal;
        if (signal.matches("[0-9]+") && Integer.parseInt(signal) < SIGNALS.size()) {
            signal = SIGNALS.get(Integer.parseInt(signal));
        }
        int status = 0;
        for (String one : args) {
            String why;
            try {
                why = send(signal, Long.parseLong(one));
            } catch (NumberFormatException e) {
                shell.complain("1: Illegal number: " + one);
                return 2;
            }
            if (why != null) {
                shell.complain("1: kill: " + why);
                status = 1;
            }
        }
        return status;
    }

    /** @return why it could not be, or null */
    private static String send(String signal, long number) {
        boolean asks = signal.equals("0");
        Shell.Job job = Shell.job(Math.abs(number));
        if (job != null) {
            if (!asks && !signal.equals("HUP")) {
                job.run().stop();
            }
            return null;
        }
        Optional<ProcessHandle> found = ProcessHandle.of(Math.abs(number));
        if (found.isEmpty() || !found.get().isAlive()) {
            return "No such process";
        }
        if (asks) {
            return null;
        }
        ProcessHandle one = found.get();
        if (!List.of("TERM", "KILL", "INT", "QUIT", "HUP").contains(signal) || signal.equals("HUP") && com.kubo.platform.Host.isWindows()) {
            return "Operation not supported";
        }
        try {
            if (number < 0) {
                one.descendants().forEach(ProcessHandle::destroyForcibly);
            }
            boolean done = signal.equals("KILL") ? one.destroyForcibly() : one.destroy();
            return done || !one.isAlive() ? null : "Operation not permitted";
        } catch (IllegalStateException itself) {
            return "Operation not permitted";
        }
    }
}
