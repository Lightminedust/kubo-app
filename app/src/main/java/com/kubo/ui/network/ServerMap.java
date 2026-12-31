package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.Naming;
import com.kubo.model.network.PortNames;
import com.kubo.model.network.Program;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.services.ServiceKind;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.ProgramSign;
import com.kubo.ui.look.Brush;
import com.kubo.ui.network.ServerLines.Line;
import com.kubo.ui.network.ServerLines.Out;
import javafx.scene.paint.Color;

import java.util.Locale;

/** A picture of a server with who calls whom: what these have in common. */
abstract class ServerMap extends ClickMap {

    /** How a call is shown: like the others, lit because it is looked at, or behind what is. */
    enum Shown { PLAIN, LIT, FAR }

    /** What a firewall lets in for a few only goes through a ring. */
    protected static void forSome(Brush gc, double x, double y, Color colour) {
        gc.setFill(WELL);
        gc.fillOval(x - 4, y - 4, 8, 8);
        gc.setStroke(colour);
        gc.setLineWidth(1.2);
        gc.strokeOval(x - 4, y - 4, 8, 8);
    }

    /** What answers there: what the port usually is, or the address when it is the only one. */
    static String calledAs(Out out) {
        if (out.port() == 0) {
            return t("{0} other ports", out.ports());
        }
        String usual = PortNames.of(out.port()).toLowerCase(Locale.ROOT);
        boolean single = out.spots().size() == 1;
        return single && (usual.isEmpty() || out.where() != Naming.Place.INTERNET) ? out.spots().get(0).address()
                : usual.isEmpty() ? t("{0} addresses", out.spots().size()) : usual;
    }

    static String calledAs(Firewall firewall) {
        return firewall.kind() == Firewall.Kind.NONE ? t("firewall") : firewall.title().toLowerCase(Locale.ROOT);
    }

    static String many(Out out) {
        return out.spots().size() < 2 || calledAs(out).equals(t("{0} addresses", out.spots().size())) ? ""
                : t("{0} addresses", out.spots().size());
    }

    /** What stands before the name of a line: what its program is for, null when it is not one or nobody knows it. */
    static Glyph.Kind signOf(Object what, Program program, Naming naming) {
        return what instanceof Endpoint || what instanceof Program || what instanceof ServerLines.Within
                ? ProgramSign.of(program, naming) : null;
    }

    /** What stands before what is called outside: what the port is for, or how far it is. */
    static Glyph.Kind signOf(Out out) {
        String usual = PortNames.of(out.port());
        return out.port() == 0 ? null : usual.matches("SMTP|IMAP|POP3") ? Glyph.Kind.MAIL : ProgramSign.of(ServiceKind.of(
                usual), out.where() == Naming.Place.INTERNET ? Glyph.Kind.GLOBE : Glyph.Kind.SERVER);
    }

    /** How much of a line a sign takes. */
    static double wide(Glyph.Kind sign) {
        return sign == null ? 0 : ProgramSign.WIDE;
    }

    static boolean same(Out out, Object chosen) {
        return chosen instanceof Out one && one.where() == out.where() && one.port() == out.port();
    }

    /** What a port of the server is drawn in: how far it reaches, wherever it stands. */
    static Color colourOf(Line line) {
        return line.endpoint() != null ? NetworkTree.colourOf(line.endpoint())
                : line.program() != null && line.program().kind() == ServiceOwner.Kind.DOCKER ? MapSigns.VIOLET : MUTED;
    }

    protected ServerMap() {
        super(true);
    }
}
