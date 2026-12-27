package com.kubo.health;

import java.util.List;
import java.util.Objects;

/**
 * One thing the health screen says about the server: what is wrong or worth a look, or what was checked and is
 * fine, with the screen it belongs to.
 *
 * @param area   the screen it comes from and opens: disk, services, apps, network, packages, tasks, users, docker
 * @param focus  what to pick in that screen when it opens: a unit, an app, a task key, an account, or empty
 * @param fix    a repair simple and safe enough to do from this line, or {@link Fix#NONE}
 * @param items  each thing it is about, when they are several or when more is known of them
 */
public record Finding(Severity severity, String area, String title, String detail, String focus, Fix fix, List<Item> items) {

    /**
     * One of the things a finding is about.
     *
     * @param why   what is known of it, empty for nothing
     * @param focus what to pick in the screen of the finding, empty when it has nothing of its own there
     */
    public record Item(String name, String why, String focus) {
    }

    /** How much it matters, the worst first. */
    public enum Severity {
        /** Broken, or open where it must not be: to repair. */
        FIX,
        /** Not broken, and still worth a look before it is. */
        LOOK,
        /** Asked, and no answer came: the server was too busy, or the line was cut. Neither a problem nor fine. */
        SILENT,
        /** Could not be read as this account: only root can tell. Neither a problem nor fine. */
        UNSEEN,
        /** Checked, and as it should be. */
        FINE
    }

    /** What a line can repair by itself. */
    public enum Fix {
        NONE,
        /** pm2 save: the apps running now are the ones that come back after a reboot. */
        PM2_SAVE,
        /** pm2 startup: PM2 starts with the server, and its saved apps with it. */
        PM2_AT_BOOT,
        /** systemctl enable: they start with the server. */
        SERVICES_AT_BOOT,
        /** docker update: the containers start with Docker. */
        CONTAINERS_AT_BOOT,
        /** timedatectl: the time servers set the clock. */
        CLOCK;

        /** Whether what it repairs would not be there after a restart of the server. */
        public boolean lostAtRestart() {
            return this == PM2_SAVE || this == PM2_AT_BOOT || this == SERVICES_AT_BOOT || this == CONTAINERS_AT_BOOT;
        }
    }

    public Finding(Severity severity, String area, String title, String detail, String focus, Fix fix) {
        this(severity, area, title, detail, focus, fix, List.of());
    }

    public Finding {
        Objects.requireNonNull(severity, "severity");
        area = area == null ? "" : area;
        title = title == null ? "" : title;
        detail = detail == null ? "" : detail;
        focus = focus == null ? "" : focus;
        fix = fix == null ? Fix.NONE : fix;
        items = items == null ? List.of() : List.copyOf(items);
    }

    /** The same, with each thing it is about and what repairs it. */
    Finding with(List<Item> items, Fix fix) {
        return new Finding(severity, area, title, detail, focus, fix, items);
    }

    /** The same one, read at another time: what it is about may be more or fewer things since. */
    public boolean same(Finding other) {
        return other != null && area.equals(other.area) && severity == other.severity && fix == other.fix
                && (focus.equals(other.focus) || title.equals(other.title));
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

    static Finding silent(String area, String title, String detail) {
        return new Finding(Severity.SILENT, area, title, detail, "", Fix.NONE);
    }

    static Finding fine(String area, String title, String detail) {
        return new Finding(Severity.FINE, area, title, detail, "", Fix.NONE);
    }
}
