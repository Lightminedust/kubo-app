package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.library.Book;
import com.kubo.platform.Host;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.gemmie.Gemmie;
import com.kubo.ui.gemmie.GemmieMark;
import com.kubo.ui.look.Brush;
import com.kubo.update.BuildInfo;
import com.kubo.update.PackageKind;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * What this program is: the version that runs on the line of all those there were, the one that can be had after it, and where Kubo and those
 * who make it are found. Every link is handed to this computer's browser; none of them is fetched by Kubo.
 */
final class AboutPane extends ClickMap {

    private static final double TALL = 96;
    private static final double EVERY = 36;

    private record Link(Glyph.Kind sign, String words, String to) {
    }

    private static final List<Link> LINKS = List.of(new Link(Glyph.Kind.GLOBE, "site", Gemmie.KUBO_SITE),
            new Link(Glyph.Kind.BRANCH, "github", Gemmie.SOURCE),
            new Link(Glyph.Kind.WRENCH, "bug", Gemmie.SOURCE + "/issues/new"), new Link(Glyph.Kind.MAIL, "mail", Gemmie.EMAIL));

    private final List<String> versions = new ArrayList<>();
    private final Consumer<String> onVersion;
    private final Runnable onStudio;
    private Runnable onUpdates;
    private String version = "";
    private String kind = "";
    private String found = "";
    /** What went on with a link, until the pointer leaves. */
    private String said = "";

    /** @param onVersion opens what a version brought; @param onStudio opens the studio's window */
    AboutPane(Consumer<String> onVersion, Runnable onStudio) {
        super(false);
        this.onVersion = onVersion;
        this.onStudio = onStudio;
        setMinHeight(TALL);
        setPrefHeight(TALL);
        Book.load("news", "en").chapters().forEach(one -> versions.add(0, one.id()));
        try {
            BuildInfo build = BuildInfo.current();
            version = build.version().toString();
            kind = build.kind() == PackageKind.UNKNOWN ? t("not packaged") : build.kind().id();
        } catch (RuntimeException unknown) {
            kind = t("development build");
        }
        if (!version.isEmpty() && !versions.contains(version)) {
            versions.add(version);
        }
    }

    void setOnCheckUpdates(Runnable check) {
        onUpdates = check;
        paint();
    }

    /** @param version one that can be had and does not run here yet, or null */
    void found(String version) {
        found = version == null ? "" : version;
        paint();
    }

    @Override
    protected double beyond() {
        return 6;
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        gc.save();
        gc.named();
        gc.setFill(MapSigns.ALERT);
        gc.fillRect(0, 4, 32, 24);
        write(gc, "K_", 16 - width("K_", FineSigns.HEAD) / 2, 16, WELL, FineSigns.HEAD);
        double x = 44 + write(gc, "kubo " + version, 44, 16, TEXT, FineSigns.WHO);
        String verb = found.isEmpty() ? t("updates") : t("update");
        double wide = width(verb, FineSigns.LINE);
        if (onUpdates != null) {
            boolean hot = hit(w - wide - 6, 5, wide + 12, 24, onUpdates);
            Color colour = found.isEmpty() ? hot ? Color.WHITE : MapSigns.DIM : hot ? Color.WHITE : MapSigns.AMBER;
            write(gc, verb, w - wide, 16, colour, FineSigns.LINE);
            line(gc, w - wide, 25, w, 25, found.isEmpty() ? hot ? MUTED : FineSigns.UNDER : MapSigns.AMBER);
        }
        String its = said.isEmpty() ? kind : said;
        if (x + 12 + width(its, FineSigns.SAID) < w - wide - 12) {
            write(gc, its, x + 12, 17, said.isEmpty() ? MUTED : MapSigns.GREEN, FineSigns.SAID);
        }
        rail(gc, w);
        links(gc, w);
        gc.restore();
    }

    /** Every version on one line, the last ones when there is no room for all. */
    private void rail(Brush gc, double w) {
        double y = 45;
        int all = Math.max(1, Math.min(versions.size() + (found.isEmpty() ? 0 : 1), (int) (w / EVERY)));
        int own = all - (found.isEmpty() ? 0 : 1);
        double step = Math.min(EVERY * 1.6, (w - 24) / Math.max(1, all - 1));
        double x = 12;
        line(gc, x, y, x + (own - 1) * step, y, FineSigns.WALL);
        for (int i = 0; i < own; i++) {
            String one = versions.get(versions.size() - own + i);
            double at = Math.round(x + i * step);
            boolean here = one.equals(version);
            boolean hot = hit(at - step / 2, y - 9, step, 30, () -> onVersion.accept(one));
            gc.setFill(WELL);
            gc.fillOval(at - 5, y - 5, 11, 11);
            if (here) {
                FineSigns.dot(gc, at + 0.5, y + 0.5, MapSigns.GREEN, 4.5);
            } else {
                gc.setStroke(hot ? Color.WHITE : FineSigns.WALL.brighter());
                gc.setLineWidth(1.3);
                gc.strokeOval(at - 3, y - 3, 7, 7);
            }
            label(gc, one, at, y + 15, here ? MapSigns.GREEN : hot ? Color.WHITE : MUTED);
        }
        if (!found.isEmpty()) {
            double at = Math.round(x + own * step);
            gc.setStroke(MapSigns.AMBER);
            gc.setLineWidth(1);
            gc.setLineDashes(3, 3);
            gc.strokeLine(at - step + 6, y + 0.5, at - 5, y + 0.5);
            gc.setLineDashes();
            FineSigns.ring(gc, at + 0.5, y + 0.5, 4.5, MapSigns.AMBER);
            hit(at - step / 2, y - 9, step, 30, onUpdates);
            label(gc, found, at, y + 15, MapSigns.AMBER);
        }
    }

    /** A version without the zero at its end, which says nothing. */
    private static void label(Brush gc, String version, double x, double y, Color colour) {
        String words = version.endsWith(".0") && version.indexOf('.') != version.lastIndexOf('.') ? version.substring(0, version.length() - 2)
                : version;
        write(gc, words, x - width(words, FineSigns.SMALLEST) / 2, y, colour, FineSigns.SMALLEST);
    }

    private void links(Brush gc, double w) {
        double y = 84;
        double x = 0;
        for (Link link : LINKS) {
            double wide = 21 + width(link.words(), FineSigns.LINE);
            boolean hot = hit(x - 5, y - 11, wide + 10, 22, () -> follow(link));
            Glyph.drawThin(gc, link.sign(), x, y - 7, 14, hot ? MapSigns.CYAN : MUTED);
            write(gc, link.words(), x + 21, y, hot ? Color.WHITE : MapSigns.DIM, FineSigns.LINE);
            x += wide + 18;
        }
        Font font = GemmieMark.font(12);
        double wide = width("GEMMIE/", font);
        boolean hot = hit(w - wide - 6, y - 11, wide + 10, 22, onStudio);
        double name = w - wide;
        name += write(gc, "GEMMIE", name, y, hot ? Color.WHITE : MapSigns.DIM, font);
        write(gc, "/", name, y, MapSigns.ALERT, font);
    }

    private void follow(Link link) {
        boolean mail = link.sign() == Glyph.Kind.MAIL;
        try {
            if (mail) {
                java.awt.Desktop.getDesktop().mail(java.net.URI.create("mailto:" + link.to()));
            } else {
                Host.openLink(link.to());
            }
            said = "";
        } catch (IOException | RuntimeException unavailable) {
            AccessPane.copy(link.to());
            said = mail ? t("address copied") : t("link copied");
        }
        paint();
    }
}
