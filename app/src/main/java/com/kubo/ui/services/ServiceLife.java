package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.services.BootState;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.Standing;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * One service as a heart: what starts it (the boot, a socket or a timer) and what puts it back when it dies on the
 * left; its process, the memory it holds and the program it runs on the right.
 */
final class ServiceLife extends Heart {

    /** What a click asks for; null for a drawing nobody can act on. */
    interface Hands {
        void boot(boolean on);

        void restartPolicy();

        void limits();

        /** @param at where on the screen the menu goes */
        void signal(double[] at);

        /** The scene of turning the boot on or off, played while the pointer rests on its verb. */
        ActionPreview.Scene bootScene(boolean on);
    }

    private ServiceUnit unit;
    private Map<String, String> detail = Map.of();
    private boolean canStopAtBoot = true;
    private Hands hands;

    /**
     * @param detail        what systemd says of it, empty while it is being read
     * @param canStopAtBoot false when not starting at boot would cut the way in
     * @param hands         null when nothing may be changed
     */
    void show(ServiceUnit unit, Map<String, String> detail, boolean canStopAtBoot, Hands hands) {
        this.unit = unit;
        this.detail = detail == null ? Map.of() : detail;
        this.canStopAtBoot = canStopAtBoot;
        this.hands = hands;
        if (unit == null) {
            clear();
            return;
        }
        show(ServicesBoard.sign(unit), unit.failed() ? Beat.FAILED : unit.running() ? Beat.RUNS : Beat.STOPPED, lefts(),
                rights());
    }

    private List<Moon> lefts() {
        List<Moon> moons = new ArrayList<>();
        BootState boot = unit.boot();
        boolean lost = unit.standing() == Standing.WILL_NOT_RETURN;
        Hold hold = switch (boot) {
            case ENABLED -> Hold.HOLDS;
            case STATIC, GENERATED, INDIRECT, TRANSIENT, UNKNOWN -> Hold.QUIET;
            case DISABLED, MASKED -> Hold.BROKEN;
        };
        String state = switch (boot) {
            case ENABLED -> Words.context("boot", "on");
            case DISABLED -> lost ? Words.context("boot", "lost") : Words.context("boot", "off");
            case STATIC, INDIRECT -> t("by another service");
            case GENERATED -> t("made by systemd");
            case MASKED -> Words.context("service", "masked");
            case TRANSIENT -> t("until it stops");
            case UNKNOWN -> t("unknown");
        };
        Color colour = boot == BootState.ENABLED ? ROSE : lost ? KuboCard.AMBER
                : boot == BootState.MASKED ? KuboCard.RED : MUTED;
        Moon atBoot = Moon.of(Glyph.Kind.POWER, colour, t("at boot"), state, hold)
                .inked(TEXT, colour == ROSE ? MUTED : colour);
        if (hands != null && boot == BootState.ENABLED && canStopAtBoot) {
            atBoot = atBoot.does(t("turn off"), KuboCard.AMBER, () -> hands.boot(false))
                    .previewed(() -> hands.bootScene(false));
        } else if (hands != null && boot == BootState.DISABLED) {
            atBoot = atBoot.does(t("turn on"), KuboCard.GREEN, () -> hands.boot(true))
                    .previewed(() -> hands.bootScene(true));
        }
        moons.add(atBoot);
        int shown = 0;
        for (String name : detail.getOrDefault("TriggeredBy", "").trim().split("\\s+")) {
            if (name.isEmpty() || shown == 2) {
                continue;
            }
            shown++;
            String how = name.endsWith(".timer") ? t("on its schedule") : name.endsWith(".socket")
                    ? t("at the first call") : t("when a file changes");
            moons.add(Moon.of(name.endsWith(".timer") ? Glyph.Kind.CLOCK : Glyph.Kind.PORT, ROSE, name, how,
                    Hold.HOLDS));
        }
        if (!unit.oneShot() && !detail.getOrDefault("Type", "").equals("oneshot")) {
            moons.add(restarts());
        }
        return moons;
    }

    /** What happens when it dies, and how often it happened. */
    private Moon restarts() {
        String policy = detail.getOrDefault("Restart", "");
        String count = detail.getOrDefault("NRestarts", "0");
        boolean back = !policy.isEmpty() && !policy.equals("no");
        boolean often = !count.equals("0") && !count.isBlank();
        String words = policy.isEmpty() ? "…" : often ? count.equals("1") ? t("brought back once")
                : t("brought back {0} times", count) : switch (policy) {
                    case "no" -> t("stays down");
                    case "always" -> t("always back");
                    case "on-failure" -> t("back after an error");
                    default -> policy;
                };
        Moon moon = Moon.of(Glyph.Kind.RESTART, back ? often ? KuboCard.AMBER : LILAC : MUTED, t("if it dies"), words,
                policy.isEmpty() ? Hold.QUIET : back && !unit.failed() ? Hold.HOLDS : Hold.BROKEN)
                .inked(TEXT, often ? KuboCard.AMBER : MUTED);
        return hands == null || policy.isEmpty() ? moon
                : moon.does(t("change"), KuboCard.CYAN, () -> hands.restartPolicy());
    }

    private List<Moon> rights() {
        List<Moon> moons = new ArrayList<>();
        String pid = ServicesScope.pretty("MainPID", detail.get("MainPID"));
        String tasks = ServicesScope.pretty("TasksCurrent", detail.get("TasksCurrent"));
        if (unit.failed()) {
            String status = detail.getOrDefault("ExecMainStatus", "");
            moons.add(Moon.of(Glyph.Kind.CROSS, KuboCard.RED, status.isBlank() || status.equals("0") ? t("stopped")
                    : t("stopped on code {0}", status), resultWords(detail.getOrDefault("Result", "")), Hold.BROKEN)
                    .inked(KuboCard.RED, KuboCard.RED));
        } else if (pid != null) {
            Moon process = Moon.of(Glyph.Kind.PULSE, BLUE, t("pid {0}", pid), tasks == null ? ""
                    : tasks.equals("1") ? t("1 task") : t("{0} tasks", tasks), Hold.HOLDS);
            moons.add(hands != null && unit.active() && !unit.oneShot()
                    ? process.does(t("signal"), KuboCard.AMBER, at -> hands.signal(at)) : process);
        } else if (!detail.isEmpty()) {
            moons.add(Moon.of(Glyph.Kind.PULSE, QUIET, t("no process"), "", Hold.QUIET).inked(MUTED, MUTED));
        }
        String memory = ServicesScope.pretty("MemoryCurrent", detail.get("MemoryCurrent"));
        String memoryLimit = ServicesScope.pretty("MemoryMax", detail.get("MemoryMax"));
        String cpuLimit = ServicesScope.pretty("CPUQuotaPerSecUSec", detail.get("CPUQuotaPerSecUSec"));
        boolean limited = memoryLimit != null && !memoryLimit.equals(ServicesScope.NO_LIMIT);
        Hold hold = unit.running() ? Hold.HOLDS : Hold.QUIET;
        if (memory != null || limited) {
            Moon held = Moon.of(Glyph.Kind.SERVER, ICE, memory == null ? t("memory") : memory,
                    limited ? t("at most {0}", memoryLimit) : t("no limit"), hold)
                    .inked(TEXT, limited ? KuboCard.AMBER : MUTED)
                    .filled(limited ? share(detail.get("MemoryCurrent"), detail.get("MemoryMax")) : -1);
            moons.add(hands == null || cpuLimit != null ? held
                    : held.does(t("limit"), KuboCard.AMBER, () -> hands.limits()));
        }
        if (cpuLimit != null) {
            Moon cpu = Moon.of(Glyph.Kind.WRENCH, ICE, t("processor"), t("at most {0}", cpuLimit), hold)
                    .inked(TEXT, KuboCard.AMBER).filled(0);
            moons.add(hands == null ? cpu : cpu.does(t("limit"), KuboCard.AMBER, () -> hands.limits()));
        }
        String runs = ServicesScope.pretty("ExecStart", detail.get("ExecStart"));
        if (runs != null) {
            String program = runs.strip().split("\\s+")[0];
            int slash = program.lastIndexOf('/');
            moons.add(Moon.of(Glyph.Kind.FILE, MUTED, program.substring(slash + 1),
                    slash > 0 ? program.substring(0, slash) : "", Hold.QUIET).inked(TEXT, QUIET));
        }
        return moons;
    }

    /** How much of a limit is used; 0 when either is not a number. */
    private static double share(String used, String limit) {
        try {
            return Math.max(0, Math.min(1, Double.parseDouble(used.trim()) / Double.parseDouble(limit.trim())));
        } catch (NumberFormatException | NullPointerException e) {
            return 0;
        }
    }

    /** systemd's word for how it ended. */
    private static String resultWords(String result) {
        return switch (result) {
            case "", "success" -> "";
            case "exit-code" -> t("it ended by itself");
            case "signal" -> t("killed by a signal");
            case "core-dump" -> t("it crashed");
            case "oom-kill" -> t("out of memory");
            case "timeout" -> t("too long to answer");
            case "start-limit-hit" -> t("given up after too many starts");
            default -> result;
        };
    }
}
