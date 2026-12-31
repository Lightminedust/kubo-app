package com.kubo.ui;

import com.kubo.model.network.Naming;
import com.kubo.model.network.Program;
import com.kubo.model.services.ServiceKind;
import com.kubo.ui.look.Brush;
import javafx.scene.paint.Color;

import java.util.Locale;
import java.util.Set;

/**
 * The small sign before the name of a program: the web, a database, the mail. What it is for is seen before the name
 * is read, and it is the same on every picture.
 */
public final class ProgramSign {

    public static final double SIZE = 12;
    /** How much of a line it takes, with the air between it and the name. */
    public static final double WIDE = 16;

    /** What is met on the computer of somebody, and hardly on a server: its browser, and what Windows and macOS are made of. */
    private static final Set<String> BROWSERS = Set.of("chrome", "chromium", "msedge", "firefox", "brave", "opera", "vivaldi", "safari");
    private static final Set<String> OF_ITS_OWN = Set.of("system", "svchost", "lsass", "wininit", "services", "spoolsv", "msdtc", "dashost", "vmms",
            "vmcompute", "wslservice", "wslrelay", "launchd", "mdnsresponder", "rapportd", "controlcenter", "sharingd", "identityservicesd", "configd");

    private ProgramSign() {
    }

    /** Null when nobody could say which program it is. */
    public static Glyph.Kind of(Program program, Naming naming) {
        return program == null ? null : switch (program.kind()) {
            case UNKNOWN -> null;
            case PM2 -> Glyph.Kind.WINDOW;
            case DOCKER -> of(naming.use(program.name()), Glyph.Kind.BOX);
            case SYSTEM -> of(program.name());
        };
    }

    /** What the machine runs by itself says it by its name. */
    public static Glyph.Kind of(String program) {
        String name = program.toLowerCase(Locale.ROOT);
        return BROWSERS.contains(name) ? Glyph.Kind.GLOBE : OF_ITS_OWN.contains(name) ? Glyph.Kind.WRENCH
                : of(name.startsWith("com.docker.") ? ServiceKind.CONTAINERS : ServiceKind.of(program), Glyph.Kind.TERMINAL);
    }

    /** @param other the sign of what is known by its name only */
    public static Glyph.Kind of(ServiceKind use, Glyph.Kind other) {
        return switch (use) {
            case WEB -> Glyph.Kind.GLOBE;
            case DATA -> Glyph.Kind.DATABASE;
            case CONTAINERS -> Glyph.Kind.BOX;
            case MAIL -> Glyph.Kind.MAIL;
            case FILES -> Glyph.Kind.FOLDER;
            case NETWORK, WAY_IN -> Glyph.Kind.KEY;
            case WATCH, GAUGE -> Glyph.Kind.EYE;
            case GUARD -> Glyph.Kind.SHIELD;
            case SYSTEM -> Glyph.Kind.WRENCH;
            case APP, OTHER -> other;
        };
    }

    /** From this left edge, on the line this middle is of. */
    public static void draw(Brush gc, Glyph.Kind sign, double x, double y, Color colour) {
        Glyph.drawThin(gc, sign, x, Math.round(y - SIZE / 2), SIZE, colour);
    }
}
