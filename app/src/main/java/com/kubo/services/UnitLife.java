package com.kubo.services;

import com.kubo.model.apps.AppLife;
import com.kubo.model.apps.AppLife.Kind;
import com.kubo.model.apps.AppLife.Moment;
import com.kubo.model.services.ServiceUnit;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * The life of a service, told from what systemd wrote of it in the journal. Each thing systemd does has a number of its
 * own there, the same whatever the version and the language, and comes with the start of the server it belongs to.
 */
final class UnitLife {

    /** What a line of the journal is about. */
    private enum What { STARTED, NOT_STARTED, STOPPING, STOPPED, RELOADED, PROCESS_ENDED, FAILED, RETURNS, ENDED, NO_MEMORY, OTHER }

    /**
     * @param after how long after the start of the server
     * @param boot  which start of the server
     */
    private record Event(LocalDateTime at, Duration after, What what, String boot, String code, String status, String result) {
    }

    /** Started this soon after the server, it started with it. */
    private static final Duration BOOTING = Duration.ofMinutes(10);
    /** Stopped for less than this, it was restarted. */
    private static final Duration AT_ONCE = Duration.ofSeconds(30);
    /** Falls this close to each other are one trouble. */
    private static final Duration AGAIN = Duration.ofMinutes(10);
    /** So many lines are asked for: with all of them, there is more before. */
    static final int MOST = 400;

    private final List<Moment> moments = new ArrayList<>();
    private final boolean once;
    /** Somebody asked it to stop, and it has not started since. */
    private LocalDateTime asked;
    /** systemd said it would start it again by itself. */
    private boolean returns;
    private boolean noMemory;
    private int code;
    private String signal = "";

    private UnitLife(boolean once) {
        this.once = once;
    }

    /** @param lines as {@code look.sh} gives them, the last thing that happened first */
    static AppLife of(List<String> lines, ZoneOffset zone, ServiceUnit unit) {
        List<Event> events = new ArrayList<>();
        for (String line : lines) {
            Event event = event(line, zone);
            if (event != null) {
                events.add(0, event);
            }
        }
        UnitLife life = new UnitLife(unit.oneShot());
        String boot = events.isEmpty() ? "" : events.get(0).boot();
        for (Event event : events) {
            life.take(event, !event.boot().equals(boot));
            boot = event.boot();
        }
        life.close(unit);
        return new AppLife(life.moments, lines.size() >= MOST);
    }

    private void take(Event event, boolean other) {
        if (other) {
            // The server stopped it on its way down, or went down with it.
            Moment last = last();
            if (asked != null && last != null && last.kind() == Kind.STOPPED && !last.last().isBefore(asked)) {
                moments.remove(last);
            }
            asked = null;
            returns = false;
        }
        switch (event.what()) {
            case STARTED -> started(event);
            case STOPPING -> asked = event.at();
            case STOPPED -> {
                if (asked != null && !once) {
                    add(Kind.STOPPED, event.at(), false);
                }
            }
            case RELOADED -> add(Kind.RELOADED, event.at(), true);
            case PROCESS_ENDED -> {
                boolean itself = event.code().equals("exited");
                code = itself ? number(event.status()) : 0;
                signal = itself ? "" : signal(event.status());
            }
            case NO_MEMORY -> noMemory = true;
            case FAILED -> failed(event.at(), event.result());
            // Told to start, and it did not because of something else; what failed by itself was told just before.
            case NOT_STARTED -> {
                Moment last = last();
                if (asked == null && (last == null || !last.kind().bad() || Duration.between(last.last(), event.at()).toSeconds() > 5)) {
                    code = 0;
                    signal = "dependency";
                    fell(Kind.FELL, event.at());
                }
            }
            case RETURNS -> returns = true;
            case ENDED -> {
                if (asked == null && !once) {
                    add(Kind.ENDED, event.at(), false);
                }
            }
            case OTHER -> {
            }
        }
    }

    private void started(Event event) {
        Moment last = last();
        if (once) {
            add(Kind.ENDED, event.at(), true);
        } else if (event.after().compareTo(BOOTING) < 0 && (last == null || Duration.between(last.last(), event.at())
                .compareTo(event.after()) > 0)) {
            add(Kind.REBOOTED, event.at(), true);
        } else if (returns && last != null && last.kind().bad()) {
            // It came back by itself: that is part of the fall.
            replace(last.kind(), last, true);
        } else if (asked != null && last != null && last.kind() == Kind.STOPPED
                && Duration.between(last.last(), event.at()).compareTo(AT_ONCE) <= 0) {
            moments.remove(last);
            add(Kind.RESTARTED, event.at(), true);
        } else {
            add(Kind.STARTED, event.at(), true);
        }
        asked = null;
        returns = false;
        noMemory = false;
        code = 0;
        signal = "";
    }

    private void failed(LocalDateTime at, String result) {
        if (asked != null) {
            // Told to stop, it did: how its program put it is no trouble.
            add(Kind.STOPPED, at, false);
            return;
        }
        // The signal systemd ends a slow or a silent one with says nothing of why.
        boolean late = result.equals("timeout") || result.equals("watchdog");
        if (late || signal.isEmpty() && code == 0 && !result.equals("exit-code") && !result.equals("oom-kill")) {
            signal = result;
            code = 0;
        }
        fell(noMemory || result.equals("oom-kill") ? Kind.TOO_BIG : Kind.FELL, at);
    }

    private void fell(Kind kind, LocalDateTime at) {
        Moment last = last();
        if (last != null && last.kind() == kind && Duration.between(last.last(), at).compareTo(AGAIN) <= 0) {
            moments.set(moments.size() - 1, new Moment(kind, last.first(), at, last.count() + 1, 1, code, signal, false));
        } else {
            moments.add(new Moment(kind, at, at, 1, 1, code, signal, false));
        }
        returns = false;
    }

    private void add(Kind kind, LocalDateTime at, boolean up) {
        Moment last = last();
        if (last != null && last.kind() == kind && last.last().equals(at)) {
            return;
        }
        moments.add(new Moment(kind, at, at, 1, 1, 0, "", up));
    }

    private void replace(Kind kind, Moment last, boolean up) {
        moments.set(moments.size() - 1, new Moment(kind, last.first(), last.last(), last.count(), last.processes(),
                last.code(), last.signal(), up));
    }

    /** systemd leaves down one it was to start again only when that failed too often. */
    private void close(ServiceUnit unit) {
        Moment last = last();
        if (unit.failed() && last != null && last.kind() == Kind.FELL && last.count() > 1) {
            replace(Kind.GIVEN_UP, last, false);
        }
    }

    private Moment last() {
        return moments.isEmpty() ? null : moments.get(moments.size() - 1);
    }

    // Reading

    private static Event event(String line, ZoneOffset zone) {
        String[] words = line.strip().split("\\s+");
        if (words.length < 8) {
            return null;
        }
        try {
            long at = Long.parseLong(words[0]);
            Duration after = words[1].equals("-") ? BOOTING : Duration.ofNanos(Long.parseLong(words[1]) * 1000);
            return new Event(LocalDateTime.ofInstant(Instant.ofEpochSecond(at / 1_000_000), zone), after, what(words[2]), words[3],
                    words[4], words[5], words[6].equals("-") ? "" : words[6]);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static What what(String id) {
        return switch (id) {
            case "39f53479d3a045ac8e11786248231fbf" -> What.STARTED;
            case "be02cf6855d2428ba40df7e9d022f03d" -> What.NOT_STARTED;
            case "de5b426a63be47a7b6ac3eaac82e2f6f" -> What.STOPPING;
            case "9d1aaa27d60140bd96365438aad20286" -> What.STOPPED;
            case "7b05ebc668384222baa8881179cfda54" -> What.RELOADED;
            case "98e322203f7a4ed290d09fe03c09fe15" -> What.PROCESS_ENDED;
            case "d9b373ed55a64feb8242e02dbe79a49c" -> What.FAILED;
            case "5eb03494b6584870a536b337290809b3" -> What.RETURNS;
            case "7ad2d189f7e94e70a38c781354912448" -> What.ENDED;
            case "fe6faa94e7774663a0da52717891d8ef" -> What.NO_MEMORY;
            default -> What.OTHER;
        };
    }

    private static int number(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The name of a signal: systemd writes "KILL", or its number in older versions. */
    static String signal(String status) {
        return switch (status) {
            case "", "-" -> "";
            case "1", "HUP" -> "SIGHUP";
            case "2", "INT" -> "SIGINT";
            case "3", "QUIT" -> "SIGQUIT";
            case "4", "ILL" -> "SIGILL";
            case "6", "ABRT" -> "SIGABRT";
            case "7", "BUS" -> "SIGBUS";
            case "8", "FPE" -> "SIGFPE";
            case "9", "KILL" -> "SIGKILL";
            case "11", "SEGV" -> "SIGSEGV";
            case "13", "PIPE" -> "SIGPIPE";
            case "15", "TERM" -> "SIGTERM";
            default -> status.matches("\\d+") ? status : "SIG" + status;
        };
    }
}
