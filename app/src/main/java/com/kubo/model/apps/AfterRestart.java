package com.kubo.model.apps;

/**
 * What becomes of an application when the server restarts.
 *
 * @param processes how many of its processes come back, -1 when that is not known
 * @param cure      what would bring it back as it is now
 */
public record AfterRestart(Fate fate, int processes, Cure cure) {

    public enum Fate {
        /** Started with the server. */
        RUNS,
        /** Listed by its manager, and not started. */
        STOPPED,
        /** Its manager does not start with the server, or does not know it any more. */
        GONE,
        /** Could not be read. */
        UNKNOWN
    }

    public enum Cure {
        NONE,
        /** Writing PM2's list down. */
        SAVE,
        /** Starting PM2 with the server, which writes its list down too. */
        BOOT
    }

    public static AfterRestart of(App app, AppsReport report, Lives lives) {
        return app.manager() == Manager.SUPERVISOR ? supervisor(app, lives) : pm2(app, report);
    }

    private static AfterRestart pm2(App app, AppsReport report) {
        if (report.stopsAtBoot()) {
            return new AfterRestart(Fate.GONE, 0, app.state() == App.State.STOPPED ? Cure.NONE : Cure.BOOT);
        }
        if (!app.saved()) {
            return new AfterRestart(Fate.GONE, 0, Cure.SAVE);
        }
        if (!report.startsAtBoot()) {
            return new AfterRestart(Fate.UNKNOWN, -1, Cure.NONE);
        }
        int back = app.back();
        int now = app.state() == App.State.STOPPED ? 0 : app.processes().size();
        return new AfterRestart(back == 0 ? Fate.STOPPED : Fate.RUNS, back, back < 0 || back == now ? Cure.NONE : Cure.SAVE);
    }

    private static AfterRestart supervisor(App app, Lives lives) {
        Boolean auto = app.processes().stream().map(one -> lives.auto().get(one.app())).filter(java.util.Objects::nonNull)
                .findFirst().orElse(null);
        if (auto != null && !auto) {
            return new AfterRestart(Fate.STOPPED, 0, Cure.NONE);
        }
        return switch (lives.supervisor()) {
            case "enabled" -> auto == null ? new AfterRestart(Fate.UNKNOWN, -1, Cure.NONE)
                    : new AfterRestart(Fate.RUNS, app.processes().size(), Cure.NONE);
            case "disabled" -> new AfterRestart(Fate.GONE, 0, Cure.NONE);
            default -> new AfterRestart(Fate.UNKNOWN, -1, Cure.NONE);
        };
    }
}
