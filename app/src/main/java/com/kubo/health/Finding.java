package com.kubo.health;

import java.util.Objects;

/**
 * One thing the health screen says about the server: what is wrong or worth a look, or what was checked and is
 * fine, with the screen it belongs to.
 *
 * @param area   the screen it comes from and opens: disk, services, apps, network, packages, tasks, users
 * @param focus  what to pick in that screen when it opens: a unit, an app, a task key, an account, or empty
 * @param fix    a repair simple and safe enough to do from this line, or {@link Fix#NONE}
 */
public record Finding(Severity severity, String area, String title, String detail, String focus, Fix fix) {

    /** How much it matters, the worst first. */
    public enum Severity {
        /** Broken, or open where it must not be: to repair. */
        FIX,
        /** Not broken, and still worth a look before it is. */
        LOOK,
        /** Could not be read as this account: only root can tell. Neither a problem nor fine. */
        UNSEEN,
        /** Checked, and as it should be. */
        FINE
    }

    /** What a line can repair by itself. */
    public enum Fix {
        NONE,
        /** pm2 save: the apps running now are the ones that come back after a reboot. */
        PM2_SAVE
    }

    public Finding {
        Objects.requireNonNull(severity, "severity");
        area = area == null ? "" : area;
        title = title == null ? "" : title;
        detail = detail == null ? "" : detail;
        focus = focus == null ? "" : focus;
        fix = fix == null ? Fix.NONE : fix;
    }

    static Finding fix(String area, String title, String detail, String focus) {
        return new Finding(Severity.FIX, area, title, detail, focus, Fix.NONE);
    }

    static Finding look(String area, String title, String detail, String focus) {
        return new Finding(Severity.LOOK, area, title, detail, focus, Fix.NONE);
    }

    static Finding unseen(String area, String title, String detail, String focus) {
        return new Finding(Severity.UNSEEN, area, title, detail, focus, Fix.NONE);
    }

    static Finding fine(String area, String title, String detail) {
        return new Finding(Severity.FINE, area, title, detail, "", Fix.NONE);
    }
}
