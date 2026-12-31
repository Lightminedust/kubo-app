package com.kubo.ui.github;

import static com.kubo.i18n.Words.t;

import com.kubo.github.Git;
import com.kubo.github.ServerGitHub;
import com.kubo.i18n.Words;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Earth;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import javafx.scene.input.KeyCode;
import javafx.scene.paint.Color;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * GitHub and the repositories of the server in one drawing: the account that goes there, what waits on either side, and under the
 * wall every repository by what it needs, the commits that wait drawn on the line that joins it to GitHub.
 *
 * <p>With many of them, those that need nothing become small, then the others come closer.
 */
final class RepoMap extends ClickMap {

    interface Hands {
        /** Shows this one, or all of them again when it was the one. */
        void open(Git.Summary one);

        /** Does what it needs. */
        void act(Git.Summary one);

        /** Signs the server in, or shows who it is signed in as. */
        void account();
    }

    /** What a repository is there for on the map, the worst first. */
    enum Need {
        CONFLICT(FineSigns.FAULT), CHANGED(MapSigns.AMBER), BEHIND(MapSigns.CYAN), AHEAD(FineSigns.VIOLET), FINE(MapSigns.GREEN),
        ALONE(FineSigns.DEAD);

        private final Color colour;

        Need(Color colour) {
            this.colour = colour;
        }

        Color colour() {
            return colour;
        }

        boolean quiet() {
            return this == FINE || this == ALONE;
        }

        String title() {
            return switch (this) {
                case CONFLICT -> Words.context("repositories", "to sort out");
                case CHANGED -> Words.context("repositories", "changed here");
                case BEHIND -> Words.context("repositories", "to pull");
                case AHEAD -> Words.context("repositories", "to push");
                case FINE -> Words.context("repositories", "up to date");
                case ALONE -> Words.context("repositories", "linked to nothing");
            };
        }

        static Need of(Git.Summary one) {
            return one.conflicts() > 0 || one.ahead() > 0 && one.behind() > 0 ? CONFLICT : one.changes() > 0 ? CHANGED : one.behind() > 0 ? BEHIND
                    : one.ahead() > 0 ? AHEAD : one.upstream().isEmpty() ? ALONE : FINE;
        }
    }

    /** Some that need the same. */
    record Block(Need need, List<Git.Summary> its, double y, double pitch, int across) {
        /** The first one stands on the line its kind is told on, unless they are small. */
        double row(int i) {
            return y + (across > 1 ? 27 : 0) + i / across * pitch;
        }

        double end() {
            return row(its.size() - 1) + (across > 1 ? 48 : pitch + 9);
        }
    }

    record Plan(double w, double h, List<Block> blocks, double tall) {
    }

    static final double WALL = 112;
    private static final double EARTH = 37;
    private static final double TRUNK = 44;
    private static final double NODE = 74;
    private static final double FRAME = 95;
    private static final double FIRST = 153;
    private static final double ROW = 46;
    private static final double CLOSE = 36;
    private static final double CELL = 196;
    private static final double SMALL_ROW = 32;
    private static final double BOX = 34;
    private static final double DIM = 0.28;
    private static final int BEADS = 6;

    private List<Git.Summary> all = List.of();
    private List<Git.Summary> shown = List.of();
    private String chosen = "";
    private String me = "";
    private ServerGitHub.State account;
    private String version = "";
    private Hands hands;
    private Plan plan;

    RepoMap() {
        super(true);
        setFocusTraversable(true);
        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.UP) {
                step(event.getCode() == KeyCode.DOWN ? 1 : -1);
                event.consume();
            }
        });
    }

    void setHands(Hands hands) {
        this.hands = hands;
    }

    void show(List<Git.Summary> all, String wanted, String me, String version) {
        this.all = List.copyOf(all);
        this.me = me;
        this.version = version == null ? "" : version;
        String letters = wanted == null ? "" : wanted.strip().toLowerCase(Locale.ROOT);
        shown = all.stream().filter(one -> (one.path() + " " + one.branch() + " " + one.github()).toLowerCase(Locale.ROOT).contains(letters))
                .sorted(Comparator.comparing(Need::of).thenComparing(Git.Summary::name, String.CASE_INSENSITIVE_ORDER)).toList();
        plan = null;
        paint();
    }

    /** @param account null while that is not known */
    void account(ServerGitHub.State account) {
        this.account = account;
        paint();
    }

    /** Lights this one, or all of them again. */
    void choose(String path) {
        chosen = path == null ? "" : path;
        if (!chosen.isEmpty()) {
            follow();
        }
        paint();
    }

    private void step(int by) {
        int at = shown.stream().map(Git.Summary::path).toList().indexOf(chosen);
        int next = at < 0 ? by > 0 ? 0 : shown.size() - 1 : at + by;
        if (hands != null && next >= 0 && next < shown.size()) {
            hands.open(shown.get(next));
        }
    }

    // Where everything is

    @Override
    protected double beyond() {
        return 8;
    }

    @Override
    protected double content(double width) {
        return plan(width, getHeight()).tall();
    }

    @Override
    protected double[] picked() {
        for (Block block : plan(getWidth(), getHeight()).blocks()) {
            for (int i = 0; i < block.its().size(); i++) {
                if (block.its().get(i).path().equals(chosen)) {
                    return new double[]{i < block.across() ? block.y() - 26 : block.row(i) - 26, block.row(i) + 26};
                }
            }
        }
        return null;
    }

    /** Everything stands where the letters it was measured in left it room. */
    @Override
    protected void forget() {
        plan = null;
    }

    private Plan plan(double w, double h) {
        if (plan == null || plan.w() != w || plan.h() != h) {
            plan = plan(shown, w, h);
        }
        return plan;
    }

    /** The largest drawing that shows all of them at once, the closest one when none does. */
    static Plan plan(List<Git.Summary> its, double w, double h) {
        Plan made = null;
        for (int step = 0; step < 4; step++) {
            made = plan(its, w, h, step);
            if (made.tall() <= h) {
                break;
            }
        }
        return made;
    }

    private static Plan plan(List<Git.Summary> its, double w, double h, int step) {
        List<Block> blocks = new ArrayList<>();
        double y = FIRST;
        int across = Math.max(1, (int) Math.floor((w - FRAME) / CELL));
        for (Need need : Need.values()) {
            List<Git.Summary> some = its.stream().filter(one -> Need.of(one) == need).toList();
            if (some.isEmpty()) {
                continue;
            }
            // A few of them take less room at length than under a heading of their own.
            Block block = new Block(need, some, y, step >= 2 ? CLOSE : ROW, 1);
            Block small = new Block(need, some, y, SMALL_ROW, across);
            if (across > 1 && step >= (need.quiet() ? 1 : 3) && small.end() < block.end()) {
                block = small;
            }
            blocks.add(block);
            y = block.end();
        }
        return new Plan(w, h, blocks, blocks.isEmpty() ? y : y - 14);
    }

    /** Where the columns are at this width. */
    /** @param narrow the branch is told under the name, there is no room for a column of its own */
    record Columns(double box, double name, double branch, double files, double end, boolean narrow) {
        static Columns of(double w) {
            double box = FRAME + Math.round(Math.max(146, Math.min(190, w * 0.19)));
            double name = box + BOX + 12;
            double left = w - name;
            boolean narrow = left < 430;
            double files = name + Math.round(left * (narrow ? 0.38 : 0.56));
            return new Columns(box, name, narrow ? files : name + Math.round(left * 0.31), files, w, narrow);
        }
    }

    // Drawing

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        Plan its = plan(w, h);
        double up = -Math.round(offset());
        for (int i = its.blocks().size() - 1; i >= 0; i--) {
            Block block = its.blocks().get(i);
            FineSigns.hook(gc, TRUNK, up + WALL, up + block.y(), NODE - 6, block.need().colour(), 1.6);
        }
        github(gc, w, up, t);
        Columns columns = Columns.of(w);
        for (Block block : its.blocks()) {
            block(gc, block, columns, w, h, up);
        }
        if (shown.isEmpty() && !all.isEmpty()) {
            write(gc, t("nothing by this name"), FRAME, up + FIRST, QUIET, FineSigns.LINE);
        }
    }

    private void github(Brush gc, double w, double up, double t) {
        double y = up + 40;
        boolean in = account != null && account.in();
        gc.setStroke(MapSigns.faded(MapSigns.MAGENTA, 0.8));
        gc.setLineWidth(1.5);
        gc.strokeLine(TRUNK + 0.5, y + EARTH, TRUNK + 0.5, up + WALL - 6);
        Earth.draw(gc, TRUNK, y, EARTH, t, MapSigns.MAGENTA);
        write(gc, "github", 98, up + 22, MapSigns.MAGENTA, FineSigns.HEAD);
        if (account != null) {
            String said = in ? "@" + account.login() : account.expired() ? t("no longer let in") : t("no account here");
            write(gc, cut(said, FineSigns.SAID, 170), 98, up + 41, in ? MapSigns.DIM : account.expired() ? FineSigns.FAULT : MapSigns.AMBER,
                    FineSigns.SAID);
            if (hands != null) {
                word(gc, in ? t("account") : Words.context("github", "sign in"), 98, up + 61, in ? MUTED : MapSigns.CYAN, hands::account);
            }
        }
        // What waits on either side: one mark for each, up to what fits.
        double x = Math.max(270, Math.round(w * 0.35));
        waits(gc, t("to pull"), all.stream().mapToInt(Git.Summary::behind).sum(), MapSigns.CYAN, x, up + 18, w);
        waits(gc, t("to push"), all.stream().mapToInt(Git.Summary::ahead).sum(), FineSigns.VIOLET, x, up + 41, w);
        waits(gc, t("to commit"), all.stream().mapToInt(Git.Summary::changes).sum(), MapSigns.AMBER, x, up + 64, w);
        // The wall of the server.
        double wall = up + WALL;
        line(gc, 0, wall, TRUNK - 6, wall, FineSigns.WALL);
        FineSigns.dot(gc, TRUNK + 0.5, wall + 0.5, MapSigns.MAGENTA, 3.2);
        double at = TRUNK + 6;
        double said = 98 + write(gc, t("server"), 98, wall, MapSigns.CYAN, FineSigns.HEAD) + 10;
        said += write(gc, all.size() == 1 ? t("1 repository") : t("{0} repositories", all.size()), said, wall, MUTED, FineSigns.LINE);
        line(gc, at, wall, 90, wall, FineSigns.WALL);
        double git = version.isEmpty() ? 0 : writeTo(gc, "git " + version, w, wall, QUIET, FineSigns.SAID) + 10;
        line(gc, said + 10, wall, w - git, wall, FineSigns.WALL);
    }

    private void waits(Brush gc, String name, int many, Color colour, double x, double y, double w) {
        writeTo(gc, name, x + 66, y, QUIET, FineSigns.SAID);
        double from = x + 78;
        double to = w - 64;
        int marks = (int) Math.floor((to - from) / 6);
        for (int i = 0; i < marks; i++) {
            gc.setFill(i < many ? MapSigns.faded(colour, 0.9) : Color.web("#17171f"));
            gc.fillRect(from + i * 6, y - 5, 3.5, 10);
        }
        writeTo(gc, String.valueOf(many), w, y, many == 0 ? QUIET : Color.WHITE, many == 0 ? FineSigns.LINE : FineSigns.WHO);
    }

    private void block(Brush gc, Block block, Columns columns, double w, double h, double up) {
        double y = up + block.y();
        double last = up + block.row(block.its().size() - 1);
        if (last < -60 || y > h + 60) {
            return;
        }
        Color colour = block.need().colour();
        FineSigns.node(gc, NODE, y, colour, block.need() != Need.ALONE);
        double title = block.across() > 1 ? y : y - 13;
        double x = FRAME - 3 + write(gc, block.need().title(), FRAME - 3, title, colour, FineSigns.HEAD) + 9;
        write(gc, String.valueOf(block.its().size()), x, title, QUIET, FineSigns.LINE);
        for (int i = 0; i < block.its().size(); i++) {
            Git.Summary one = block.its().get(i);
            double row = up + block.row(i);
            gc.setGlobalAlpha(chosen.isEmpty() || one.path().equals(chosen) ? 1 : DIM);
            if (block.across() > 1) {
                double wide = (w - FRAME) / block.across();
                small(gc, one, block.need(), FRAME + i % block.across() * wide, row, wide);
            } else {
                row(gc, one, block.need(), columns, row, block.pitch(), i);
            }
            gc.setGlobalAlpha(1);
        }
    }

    private void small(Brush gc, Git.Summary one, Need need, double x, double y, double wide) {
        boolean hot = hands != null && hit(x, y - 15, wide - 8, 30, () -> hands.open(one));
        frame(gc, x, y, 24, 18, need, hot || one.path().equals(chosen));
        double room = wide - 44;
        write(gc, Flow.whole(one.name(), FineSigns.STRONG, room), x + 32, y - 6, hot ? Color.WHITE : TEXT, FineSigns.STRONG);
        write(gc, cut(need.quiet() ? branch(one) : said(one, need), FineSigns.SMALLEST, room), x + 32, y + 7,
                need.quiet() ? QUIET : need.colour(), FineSigns.SMALLEST);
    }

    private void row(Brush gc, Git.Summary one, Need need, Columns columns, double y, double pitch, int i) {
        boolean lit = one.path().equals(chosen);
        double tall = pitch - 4;
        boolean hot = hands != null && hit(FRAME - 6, y - tall / 2, columns.end() - FRAME + 6, tall, () -> hands.open(one));
        if (lit || hot) {
            gc.setFill(lit ? PICKED : HOVER);
            gc.fillRoundRect(FRAME - 6, y - tall / 2, columns.end() - FRAME + 6, tall, 6, 6);
        }
        if (i > 0) {
            line(gc, NODE, y - pitch + (i == 1 ? 6 : 0), NODE, y, faded(need.colour(), 0.45));
        }
        cable(gc, one, need, i == 0 ? NODE + 6 : NODE, columns.box(), y);
        frame(gc, columns.box(), y, BOX, 24, need, lit || hot);

        write(gc, cut(one.name(), FineSigns.WHO, columns.branch() - columns.name() - 14), columns.name(), y - 8, lit || hot ? Color.WHITE : TEXT,
                FineSigns.WHO);
        double under = columns.branch() - columns.name() - 14;
        String where = one.owner().isEmpty() || one.owner().equals(me) ? one.path() : one.path() + " · " + one.owner();
        if (Flow.width(where, FineSigns.SAID) > under) {
            where = one.path();
        }
        write(gc, cut(columns.narrow() ? branch(one) : where, FineSigns.SAID, under), columns.name(), y + 8, QUIET, FineSigns.SAID);

        if (!columns.narrow()) {
            double room = columns.files() - columns.branch() - 14;
            Glyph.drawThin(gc, Glyph.Kind.BRANCH, columns.branch() - 1, y - 14, 12, MUTED);
            write(gc, cut(branch(one), FineSigns.LINE, room - 16), columns.branch() + 16, y - 8, MapSigns.DIM, FineSigns.LINE);
            write(gc, Flow.whole(one.lastSubject(), FineSigns.SAID, room), columns.branch(), y + 8, QUIET, FineSigns.SAID);
        }

        String act = verb(one, need);
        double wide = act.isEmpty() ? 0 : Flow.width(act, FineSigns.SAID);
        if (!act.isEmpty() && hands != null) {
            word(gc, act, columns.end() - wide, y - 7, need == Need.CONFLICT ? FineSigns.FAULT : MapSigns.DIM, () -> hands.act(one));
        }
        String age = one.last() == null ? "" : Git.age(one.last(), Instant.now());
        writeTo(gc, age, columns.end(), y + 9, QUIET, FineSigns.SMALLEST);
        double from = columns.files();
        double most = columns.end() - Math.max(wide, Flow.width(age, FineSigns.SMALLEST)) - 12 - from;
        if (one.changes() > 0) {
            int marks = Math.min(one.changes(), Math.max(1, (int) Math.floor(most / 7)));
            for (int k = 0; k < marks; k++) {
                gc.setFill(k < one.conflicts() ? FineSigns.FAULT : MapSigns.AMBER);
                gc.fillRect(from + k * 7, y - 12, 5, 7);
            }
        }
        // Without room for all of it, the marks and the line to GitHub have already said it.
        String said = said(one, need);
        if (Flow.width(said, FineSigns.SAID) <= most) {
            write(gc, said, from, one.changes() > 0 ? y + 8 : y, need.quiet() ? QUIET : need.colour(), FineSigns.SAID);
        }
    }

    /** The line to GitHub: what has to come down is drawn on it, then what has to go up. */
    private void cable(Brush gc, Git.Summary one, Need need, double from, double box, double y) {
        Color colour = need.colour();
        if (one.origin().isEmpty() || one.upstream().isEmpty()) {
            FineSigns.dashed(gc, Strand.line(from, y, box - 4, y), faded(FineSigns.DEAD, 0.9), 1.2);
            return;
        }
        Strand strand = Strand.line(from, y, box - 5, y);
        FineSigns.cable(gc, strand, faded(colour, 0.6), 1.3);
        FineSigns.dot(gc, box - 3, y, colour, 2.4);
        int down = one.behind();
        int over = one.ahead();
        double x = FRAME + 5;
        double end = box - 14;
        if (down > 0) {
            x = beads(gc, x, y, down, MapSigns.CYAN, true, over > 0 ? (end - x) / 2 : end - x);
        }
        if (over > 0) {
            double wide = Math.min(over, BEADS) * 9 + 14 + (over > BEADS ? Flow.width(String.valueOf(over), FineSigns.SMALLEST) + 5 : 0);
            beads(gc, Math.max(x + 6, end - wide), y, over, FineSigns.VIOLET, false, end - x);
        }
    }

    /** One for each commit, an arrow the way they go, how many in figures when there are more. Gives back where they end. */
    static double beads(Brush gc, double x, double y, int many, Color colour, boolean down, double room) {
        int its = Math.max(1, Math.min(Math.min(many, BEADS), (int) ((room - 14) / 9)));
        double at = x;
        if (!down) {
            MapSigns.arrow(gc, at, y, -1, colour);
            at += 9;
        }
        for (int i = 0; i < its; i++, at += 9) {
            gc.setFill(WELL);
            gc.fillOval(at - 3.4, y - 3.4, 6.8, 6.8);
            gc.setStroke(colour);
            gc.setLineWidth(1.4);
            gc.strokeOval(at - 3.4, y - 3.4, 6.8, 6.8);
        }
        if (down) {
            MapSigns.arrow(gc, at + 2, y, 1, colour);
            at += 9;
        }
        if (many > its) {
            write(gc, String.valueOf(many), x - 3, y + 13, colour, FineSigns.SMALLEST);
        }
        return at;
    }

    static void frame(Brush gc, double x, double y, double wide, double tall, Need need, boolean lit) {
        double top = Math.round(y - tall / 2);
        FineSigns.box(gc, x, top, wide, tall, need.colour(), lit ? 0.34 : 0.12, faded(need.colour(), lit ? 1 : 0.8), 1.2);
        Glyph.drawThin(gc, Glyph.Kind.BRANCH, Math.round(x + (wide - 13) / 2), Math.round(y - 6.5), 13, lit ? Color.WHITE : need.colour());
    }

    /** A word that acts. */
    private void word(Brush gc, String words, double x, double y, Color colour, Runnable act) {
        double wide = Flow.width(words, FineSigns.SAID);
        boolean hot = hit(x - 4, y - 10, wide + 8, 20, act);
        write(gc, words, x, y, hot ? Color.WHITE : colour, FineSigns.SAID);
        line(gc, x, y + 8, x + wide, y + 8, hot ? MUTED : FineSigns.UNDER);
    }

    private static String branch(Git.Summary one) {
        return one.branch().isEmpty() ? t("no branch") : one.branch();
    }

    static String verb(Git.Summary one, Need need) {
        return switch (need) {
            case CONFLICT -> t("see");
            case CHANGED -> Words.context("git", "commit");
            case BEHIND -> t("pull");
            case AHEAD -> t("push");
            case FINE, ALONE -> "";
        };
    }

    static String said(Git.Summary one, Need need) {
        return switch (need) {
            case CONFLICT -> one.conflicts() > 0 ? one.conflicts() == 1 ? t("1 file in conflict") : t("{0} files in conflict", one.conflicts())
                    : t("{0} here, {1} on github", one.ahead(), one.behind());
            case CHANGED -> one.changes() == 1 ? t("1 file changed") : t("{0} files changed", one.changes());
            case BEHIND -> one.behind() == 1 ? t("1 to pull") : t("{0} to pull", one.behind());
            case AHEAD -> one.ahead() == 1 ? t("1 not pushed") : t("{0} not pushed", one.ahead());
            case FINE -> t("up to date");
            case ALONE -> one.origin().isEmpty() ? t("only here") : t("follows nothing");
        };
    }
}
