package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.links.Links;
import com.kubo.session.Server;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import javafx.scene.paint.Color;

import java.util.function.Consumer;

/** What else can be made from the open server than a session beside it: a link, a bridge, or a look at all its servers. */
final class SessionPane extends ClickMap {

    private static final double TALL = 92;
    private static final double EACH = 31;

    private final Server server;
    private final Beside beside;
    private final Consumer<String> open;

    /** @param open one of the screens of the server, by its name */
    SessionPane(Server server, Beside beside, Consumer<String> open) {
        super(false);
        this.server = server;
        this.beside = beside;
        this.open = open;
        setMinHeight(TALL);
        setPrefHeight(TALL);
    }

    @Override
    protected double beyond() {
        return 6;
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        Links links = server.links();
        int out = links == null ? -1 : links.out().size();
        row(gc, 0, w, Glyph.Kind.LINK, MapSigns.GREEN, t("link a server"), out < 0 ? "" : out == 0 ? t("no link yet") : out == 1 ? t("1 link")
                : t("{0} links", out), "link");
        int bridges = beside.bridges(server);
        row(gc, 1, w, Glyph.Kind.ARROWS, MapSigns.SAPPHIRE, t("new bridge"), bridges > 1 ? t("{0} bridges", bridges) : bridges == 1 ? t("1 bridge")
                : bridges < 0 && !Beside.rooted(server) ? t("needs root") : "", "bridge");
        row(gc, 2, w, Glyph.Kind.SERVER, MapSigns.CYAN, t("servers"), "", "servers");
    }

    private void row(Brush gc, int at, double w, Glyph.Kind sign, Color ink, String words, String known, String screen) {
        double y = 15 + at * EACH;
        boolean hot = hit(-4, y - 14, w + 8, 28, () -> open.accept(screen));
        FineSigns.sign(gc, 0, y, 28, 24, sign, ink, hot);
        write(gc, words, 40, y, hot ? Color.WHITE : TEXT, FineSigns.LINE);
        writeTo(gc, known, w, y, MUTED, FineSigns.SAID);
    }
}
