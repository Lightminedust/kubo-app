package com.kubo.ui.tools;

import com.kubo.model.packages.Forecast;
import com.kubo.model.tools.Helper;
import com.kubo.model.tools.HelpersReport;
import com.kubo.model.tools.HelpersReport.Found;
import com.kubo.model.tools.HelpersReport.Reason;
import com.kubo.model.tools.PackageManager;
import com.kubo.tools.HelperService;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Parts;
import com.kubo.ui.ScreenSigns;
import com.kubo.ui.drawn.SidePane;
import com.kubo.ui.scope.Format;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.time.Instant;
import java.util.List;

import static com.kubo.i18n.Words.t;

/**
 * Beside the map: what would be of use on this server and why, or everything about the one that is picked, or those that are ticked and
 * what they bring together.
 */
final class ToolSide extends SidePane {

    interface Hands {
        void pick(Helper helper);

        void tick(Helper helper);

        /** Every one that would be of use here. */
        void tickAll();

        void open(String screen);

        /** Shows a file found on the server where it is. */
        void reveal(String path);

        void copy(String command);

        void again();
    }

    private static final double ROW = 21;
    private static final double NAMES = 96;

    private final Hands hands;
    private BoardState state;
    private String unread = "";
    private double tall;

    ToolSide(Hands hands) {
        this.hands = hands;
    }

    void show(BoardState state) {
        if (this.state == null || this.state.picked() != state.picked() || this.state.ticked().isEmpty() != state.ticked().isEmpty()) {
            scrollTo(0);
        }
        this.state = state;
        unread = "";
        paint();
    }

    /** It could not be read. */
    void trouble(String why) {
        unread = why;
        paint();
    }

    @Override
    protected double content(double width) {
        return tall;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        double top = 14 - offset();
        double y = top;
        if (!unread.isEmpty()) {
            head(gc, t("not read"), FineSigns.FAULT, "", w, y);
            wordTo(gc, t("try again"), w, y, TEXT, hands::again);
            y = lines(gc, unread, 0, y + TITLE, w, MUTED);
        } else if (state != null) {
            if (state.picked() != null) {
                y = one(gc, state.picked(), w, y);
            } else if (!state.ticked().isEmpty()) {
                y = several(gc, w, y);
            } else {
                y = added(gc, w, y);
                y = useful(gc, w, y);
                y = server(gc, w, y);
            }
        }
        tall = y - top + 14;
    }

    // Nothing is picked

    /** Those that came since it is open, and what they opened. */
    private double added(GraphicsContext gc, double w, double y) {
        if (state.added().isEmpty()) {
            return y;
        }
        head(gc, t("just installed"), MapSigns.GREEN, String.valueOf(state.added().size()), w, y);
        y += TITLE;
        for (Helper helper : state.added()) {
            y = plugged(gc, helper, w, y);
        }
        return y + 14;
    }

    private double plugged(GraphicsContext gc, Helper helper, double w, double y) {
        ScreenSigns.Sign sign = ScreenSigns.of(helper.screen());
        String open = t("open {0}", sign.words());
        name(gc, helper, 0, y, w - width(open, FineSigns.SAID) - 14, MapSigns.GREEN, true);
        wordTo(gc, open, w, y, MUTED, () -> hands.open(helper.screen()));
        return y + ROW + 3;
    }

    private void name(GraphicsContext gc, Helper helper, double x, double y, double wide, Color ink, boolean in) {
        boolean hot = hit(x - 5, y - 11, wide, 22, () -> hands.pick(helper));
        ToolMap.plug(gc, x + 2, y, ink, in);
        write(gc, helper.title(), x + 25, y, hot ? Color.WHITE : TEXT, FineSigns.STRONG);
    }

    private double useful(GraphicsContext gc, double w, double y) {
        List<Reason> reasons = state.report().reasons().stream().filter(reason -> state.report().offered(reason.helper())).toList();
        head(gc, t("useful here"), reasons.isEmpty() ? MapSigns.GREEN : MapSigns.AMBER, reasons.isEmpty() ? "" : String.valueOf(reasons.size()),
                w, y);
        if (reasons.size() > 1) {
            wordTo(gc, t("tick them all"), w, y, MUTED, hands::tickAll);
        }
        y += TITLE;
        if (reasons.isEmpty()) {
            write(gc, t("nothing found that needs one more"), 0, y, QUIET, FineSigns.LINE);
            return y + ROW + 16;
        }
        for (Reason reason : reasons) {
            Helper helper = reason.helper();
            boolean hot = hit(-6, y - 12, w - 20, 40, () -> hands.pick(helper));
            if (hot) {
                gc.setFill(PICKED);
                gc.fillRoundRect(-6, y - 12, w + 12, 40, 6, 6);
            }
            ToolMap.plug(gc, 2, y + 8, MapSigns.AMBER, false);
            write(gc, helper.title(), 27, y, TEXT, FineSigns.STRONG);
            write(gc, ToolWords.reason(reason), 27, y + 16, MapSigns.AMBER, FineSigns.SAID);
            ToolMap.box(gc, w - 12, y + 2, state.ticked().contains(helper), hit(w - 26, y - 12, 32, 40, () -> hands.tick(helper)));
            y += 43;
        }
        return y + 10;
    }

    private double server(GraphicsContext gc, double w, double y) {
        HelpersReport report = state.report();
        head(gc, t("this server"), MapSigns.CYAN, "", w, y);
        wordTo(gc, ScreenSigns.of("packages").words(), w, y, MUTED, () -> hands.open("packages"));
        y += TITLE;
        y = fact(gc, t("system"), report.system(), TEXT, w, y);
        y = report.manager() == PackageManager.NONE ? fact(gc, t("installs with"), t("nothing kubo knows"), MapSigns.AMBER, w, y)
                : fact(gc, t("installs with"), report.manager().binary(), TEXT, w, y);
        if (report.manager() == PackageManager.APT) {
            y = report.lists() == 0 ? fact(gc, t("its lists"), t("never asked for"), MapSigns.AMBER, w, y)
                    : fact(gc, t("its lists"), t("as of {0}", Parts.ago(Instant.ofEpochSecond(report.lists()))), TEXT, w, y);
        }
        return report.free() < 0 ? y : fact(gc, t("space left"), Format.bytes(report.free()), TEXT, w, y);
    }

    private double fact(GraphicsContext gc, String name, String said, Color ink, double w, double y) {
        write(gc, name, 0, y, QUIET, FineSigns.LINE);
        return lines(gc, said, NAMES, y, w, ink);
    }

    /** Whole, on as many lines as it takes. */
    private static double lines(GraphicsContext gc, String words, double x, double y, double w, Color ink) {
        for (String line : wrapped(words, FineSigns.LINE, w - x, 12)) {
            write(gc, line, x, y, ink, FineSigns.LINE);
            y += 17;
        }
        return y + ROW - 17;
    }

    // One of them

    private double one(GraphicsContext gc, Helper helper, double w, double y) {
        HelpersReport report = state.report();
        HelpersReport.Here here = report.here().get(helper);
        boolean busy = state.busy().contains(helper);
        Color ink = here != null ? MapSigns.GREEN : busy ? MapSigns.CYAN : state.suggested(helper) ? MapSigns.AMBER : MUTED;
        y += 4;
        ToolMap.plug(gc, 2, y, ink, here != null);
        write(gc, helper.title(), 28, y, TEXT, FineSigns.TITLE);
        writeTo(gc, here != null ? t("here") : busy ? t("on its way") : t("missing"), w, y, ink, FineSigns.LINE);
        y += 30;
        Reason reason = state.suggested(helper) ? report.reason(helper).orElse(null) : null;
        if (reason != null) {
            y = found(gc, reason, w, y);
        }
        head(gc, t("what for"), MapSigns.CYAN, "", w, y);
        y += TITLE;
        for (Helper.Use use : helper.uses()) {
            ScreenSigns.Sign sign = ScreenSigns.of(use.screen());
            boolean hot = hit(-6, y - 11, w + 12, 22, () -> hands.open(use.screen()));
            Glyph.drawThin(gc, sign.kind(), 1, y - 7, 13, sign.ink());
            double end = 24 + write(gc, sign.words(), 24, y, hot ? Color.WHITE : TEXT, FineSigns.STRONG);
            line(gc, 24, y + 9, end, y + 9, hot ? MUTED : FineSigns.UNDER);
            y = lines(gc, t(use.words()), Math.max(NAMES, end + 14), y, w, MUTED);
        }
        y += 12;
        return here != null ? itself(gc, here, w, y) : busy ? y : coming(gc, helper, w, y);
    }

    /** What it would open here: where the first of them is, a step away from it. */
    private double found(GraphicsContext gc, Reason reason, double w, double y) {
        head(gc, t("found here"), MapSigns.AMBER, "", w, y);
        y = lines(gc, ToolWords.reason(reason), 0, y + TITLE, w, MapSigns.AMBER);
        if (reason.found() == Found.OPEN || reason.found() == Found.DISKS) {
            y = lines(gc, reason.where(), 0, y - 3, w, MUTED);
        } else if (reason.where().startsWith("/")) {
            for (String line : wrapped(reason.where(), FineSigns.SAID, w, 4)) {
                word(gc, line, 0, y - 3, MUTED, FineSigns.SAID, () -> hands.reveal(reason.where()));
                y += 18;
            }
        }
        return y + 14;
    }

    private double itself(GraphicsContext gc, HelpersReport.Here here, double w, double y) {
        head(gc, t("this one"), MapSigns.CYAN, "", w, y);
        y += TITLE;
        if (!here.version().isEmpty()) {
            y = fact(gc, t("version"), here.version(), TEXT, w, y);
        }
        if (!here.path().isEmpty()) {
            y = fact(gc, t("where"), here.path(), TEXT, w, y);
        }
        if (here.from().isEmpty()) {
            return y;
        }
        write(gc, t("package"), 0, y, QUIET, FineSigns.LINE);
        word(gc, here.from(), NAMES, y, TEXT, FineSigns.LINE, () -> hands.open("packages:" + here.from()));
        return y + ROW;
    }

    private double coming(GraphicsContext gc, Helper helper, double w, double y) {
        if (!state.report().offered(helper)) {
            head(gc, t("to install it"), MapSigns.CYAN, "", w, y);
            return lines(gc, t("no package is known for it here"), 0, y + TITLE, w, MapSigns.AMBER);
        }
        y = brings(gc, List.of(helper), w, y);
        return command(gc, List.of(helper), w, y);
    }

    // What is installed

    /** Every one that is ticked, what they start, and what comes with them. */
    private double several(GraphicsContext gc, double w, double y) {
        head(gc, t("to install"), MapSigns.CYAN, String.valueOf(state.ticked().size()), w, y);
        y += TITLE;
        for (Helper helper : state.ticked()) {
            name(gc, helper, 0, y, w - 40, state.suggested(helper) ? MapSigns.AMBER : MUTED, false);
            if (state.busy().isEmpty()) {
                boolean hot = hit(w - 20, y - 11, 26, 22, () -> hands.tick(helper));
                gc.setStroke(hot ? Color.WHITE : MUTED);
                gc.setLineWidth(1.2);
                gc.strokeLine(w - 11, y - 3.5, w - 4, y + 3.5);
                gc.strokeLine(w - 11, y + 3.5, w - 4, y - 3.5);
            }
            y += ROW + 3;
        }
        y = brings(gc, state.ticked(), w, y + 12);
        return command(gc, state.ticked(), w, y);
    }

    /** What starts by itself, and what comes along. */
    private double brings(GraphicsContext gc, List<Helper> helpers, double w, double y) {
        List<Helper> starting = helpers.stream().filter(Helper::starts).toList();
        Forecast forecast = state.forecast(helpers);
        List<String> along = forecast == null ? List.of() : forecast.coming().stream()
                .filter(name -> !HelperService.names(helpers, state.report()).contains(name)).toList();
        boolean quiet = helpers.contains(Helper.UFW);
        if (starting.isEmpty() && along.isEmpty() && !quiet && (forecast == null || forecast.leaving().isEmpty())) {
            return y;
        }
        head(gc, t("what changes"), MapSigns.CYAN, "", w, y);
        y += TITLE;
        for (Helper helper : starting) {
            y = fact(gc, helper.title(), helper.port().isEmpty() ? t("starts now and with the server")
                    : t("starts now and with the server, port {0}", helper.port()), MapSigns.AMBER, w, y);
        }
        if (quiet) {
            y = fact(gc, Helper.UFW.title(), t("stays off until it is turned on"), TEXT, w, y);
        }
        if (forecast != null && !forecast.leaving().isEmpty()) {
            y = fact(gc, t("removed"), String.join(", ", forecast.leaving()), FineSigns.FAULT, w, y);
        }
        if (!along.isEmpty()) {
            y = fact(gc, t("comes along"), String.join(", ", along), MUTED, w, y);
        }
        return y + 12;
    }

    private double command(GraphicsContext gc, List<Helper> helpers, double w, double y) {
        String said = HelperService.said(helpers, state.report());
        head(gc, t("command"), MapSigns.CYAN, "", w, y);
        wordTo(gc, t("copy"), w, y, MUTED, () -> hands.copy(said));
        return lines(gc, said, 0, y + TITLE, w, MapSigns.GREEN);
    }
}
