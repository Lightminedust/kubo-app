package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Group;
import com.kubo.model.users.Reach;
import com.kubo.model.users.Standing;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One account drawn as the walk an intruder would take, in the port card's language. On the left every way in, a
 * key a line, the password last, each going through the SSH door or stopped on a cross. In the middle the account.
 * On the right every way on: to root through the sudo wall, asked for a password (a lock on the wall), let through
 * freely (red), or stopped; around the wall through docker, the way Docker goes around the firewall; and to the
 * parts of the system its groups open. Dots travel where a way goes through, from outside to wherever it ends.
 *
 * <p>Every line is two lines of words, like a lane of the apps board: what it is, and its state under it. Under the
 * pointer the second line says what a click does, and the click does it.
 */
final class AccountReach extends Flow {

    /** What a click asks for. */
    interface Hands {
        void removeKey(AuthorizedKey key);

        void lock(boolean lock);

        void addKey();

        void readAsRoot();

        void settings();

        void sudo();

        void leave(Group group);

        void endAll();
    }

    /**
     * What may be done here, decided by the screen.
     *
     * @param keys       keys may be added and removed
     * @param password   the password may be locked or unlocked
     * @param root       sudo, the groups and the settings may be changed
     * @param readAsRoot reading again as root would tell what is unknown
     */
    record Allowed(boolean keys, boolean password, boolean root, boolean readAsRoot) {
        static final Allowed NOTHING = new Allowed(false, false, false, false);
    }

    private static final double ROW = 34;
    private static final double TOP = 40;
    private static final double BOTTOM = 34;
    private static final int MOST_UP = 6;
    private static final double TEXT_LEFT = 26;
    private static final double TEXT_ROOM = 104;
    private static final Color KEY = KuboCard.VIOLET;
    private static final Color SESSION = KuboCard.CYAN;
    private static final Color PASSWORD = KuboCard.AMBER;
    private static final Color HOVER = Color.web("#d8d8e2", 0.045);

    /** A way in, as drawn: its sign, its name, its state under it, and where it stops. */
    private record Left(Glyph.Kind sign, Color signColour, String label, Color labelColour, String note,
                        Color noteColour, Reach.Stop stop, Color lane, boolean proposed, String verb,
                        Color verbColour, Runnable act) {
    }

    /** How a way on meets the sudo wall. */
    private enum Wall { THROUGH, OVER, STOPPED, NONE }

    /** A way on, as drawn: what it reaches, how, and how it meets the sudo wall. */
    private record Right(String first, Color firstColour, String second, Color secondColour, Color lane, Wall wall,
                         Color crossColour, Glyph.Kind onWall, boolean dashed, String verb, Color verbColour,
                         Runnable act) {
    }

    /** A line a click does something on; its verb is written over its second line. */
    private record Hit(double x0, double x1, double y, String verb, Color colour, double verbX, Runnable act) {
    }

    private UsersReport report = UsersReport.EMPTY;
    private Account account;
    private Reach reach;
    private Allowed allowed = Allowed.NOTHING;
    private Hands hands;
    private final List<Hit> hits = new ArrayList<>();
    private double pointerX = -1;
    private double pointerY = -1;

    AccountReach() {
        super(120);
        getStyleClass().remove("kdiagram");
        setOnMouseMoved(event -> {
            pointerX = event.getX();
            pointerY = event.getY();
            setCursor(hitAt(pointerX, pointerY) == null ? Cursor.DEFAULT : Cursor.HAND);
            paint();
        });
        setOnMouseExited(event -> {
            pointerY = -1;
            setCursor(Cursor.DEFAULT);
            paint();
        });
        setOnMouseClicked(event -> {
            Hit hit = hitAt(event.getX(), event.getY());
            if (hit != null && hit.act() != null) {
                hit.act().run();
            }
        });
    }

    /** Draws an account of a reading. */
    void show(UsersReport report, Account account, Allowed allowed, Hands hands) {
        show(report, account, account == null ? null : Reach.of(report, account), allowed, hands);
    }

    /** Draws an account as a change would leave it, nothing clickable: the picture of a confirmation. */
    void preview(UsersReport report, Account account, Standing standing) {
        show(report, account, Reach.of(report, account, standing), Allowed.NOTHING, null);
    }

    private void show(UsersReport report, Account account, Reach reach, Allowed allowed, Hands hands) {
        this.report = report;
        this.account = account;
        this.reach = reach;
        this.allowed = allowed == null ? Allowed.NOTHING : allowed;
        this.hands = hands;
        double height = account == null ? 40 : Math.ceil(TOP + rows() * ROW + BOTTOM);
        if (getPrefHeight() != height) {
            setMinHeight(height);
            setPrefHeight(height);
            requestLayout();
        }
        paint();
    }

    Reach reach() {
        return reach;
    }

    private int rows() {
        return Math.max(2, Math.max(lefts().size(), rights().size()));
    }

    private Hit hitAt(double x, double y) {
        for (Hit hit : List.copyOf(hits)) {
            if (x >= hit.x0() && x <= hit.x1() && Math.abs(y - hit.y()) <= ROW / 2) {
                return hit;
            }
        }
        return null;
    }

    /** The verdict's colour: red when one thing is enough for root, amber when a password stands in the way. */
    static Color colourOf(Reach.Verdict verdict) {
        return switch (verdict.level()) {
            case DANGER -> KuboCard.RED;
            case CAUTION -> KuboCard.AMBER;
            case FINE -> KuboCard.GREEN;
            case CLOSED, UNKNOWN -> KuboCard.GREY;
        };
    }

    /** The verdict in a few words: the shortest walk from outside to root. */
    static String words(Reach reach) {
        return switch (reach.verdict()) {
            case ROOT_BY_PASSWORD -> t("root by password");
            case ROOT_BY_KEY -> t("root by key");
            case PASSWORD_IS_ROOT -> t("a password is enough for root");
            case KEY_IS_ROOT -> t("a key is enough for root");
            case ROOT_WITH_PASSWORD -> t("root with its password");
            case SOME_COMMANDS -> {
                long count = reach.ups().stream().filter(up -> up.kind() == Reach.UpKind.COMMAND).count();
                yield count == 1 ? t("1 command as root") : t("{0} commands as root", count);
            }
            case NO_ROOT -> t("no root");
            case TUNNELS_ONLY -> t("tunnels only");
            case NO_ENTRY -> t("nothing gets in");
            case SUDO_UNREAD -> t("sudo: needs root");
            case UNKNOWN -> t("needs root");
        };
    }

    /** A command the way a person reads it: the program's name, not its folder, and what it is asked. */
    static String shortCommand(String command) {
        if (command == null) {
            return "";
        }
        String text = command.strip();
        int space = text.indexOf(' ');
        String program = space < 0 ? text : text.substring(0, space);
        return program.substring(program.lastIndexOf('/') + 1) + (space < 0 ? "" : text.substring(space));
    }

    // What is drawn

    private boolean act() {
        return hands != null;
    }

    private List<Left> lefts() {
        List<Left> rows = new ArrayList<>();
        if (account == null || reach == null) {
            return rows;
        }
        for (Reach.Way way : reach.ways()) {
            if (way.kind() == Reach.WayKind.KEY && way.key() == null) {
                boolean read = act() && allowed.readAsRoot();
                rows.add(new Left(Glyph.Kind.KEY, QUIET, com.kubo.i18n.Words.context("ssh", "keys"), MUTED, t("needs root"), QUIET, Reach.Stop.UNKNOWN,
                        QUIET, false, read ? t("read as root") : null, KuboCard.AMBER,
                        read ? () -> hands.readAsRoot() : null));
                continue;
            }
            if (way.kind() == Reach.WayKind.PASSWORD) {
                continue;
            }
            AuthorizedKey key = way.key();
            Color colour = way.session() ? SESSION : key.options().isEmpty() ? KEY : KuboCard.AMBER;
            String note;
            Color noteColour;
            if (way.session()) {
                note = t("in use");
                noteColour = SESSION;
            } else if (way.stale()) {
                note = com.kubo.i18n.Words.context("key", "unused");
                noteColour = KuboCard.AMBER;
            } else if (way.lastUse() != null) {
                note = UsersBoard.ago(Duration.between(way.lastUse(), report.now()));
                noteColour = MUTED;
            } else {
                String type = key.type().startsWith("ssh-") ? key.type().substring(4) : key.type();
                note = type;
                noteColour = QUIET;
            }
            boolean removable = act() && allowed.keys() && !way.session();
            rows.add(new Left(Glyph.Kind.KEY, colour, key.label(), TEXT, note, noteColour, way.stop(), colour, false,
                    removable ? t("remove") : null, KuboCard.RED, removable ? () -> hands.removeKey(key) : null));
        }
        if (account.keysReadable() && account.keys().isEmpty()) {
            rows.add(new Left(Glyph.Kind.KEY, QUIET, t("no key"), MUTED, "", QUIET, Reach.Stop.SOURCE, QUIET, false,
                    null, null, null));
        }
        if (act() && allowed.keys() && (reach.gate() == Reach.Gate.OPEN || reach.gate() == Reach.Gate.TUNNELS)) {
            rows.add(new Left(Glyph.Kind.PLUS, KuboCard.CYAN, t("add a key"), KuboCard.CYAN, "", QUIET,
                    Reach.Stop.NONE, KuboCard.CYAN, true, t("make or paste"), KuboCard.CYAN, () -> hands.addKey()));
        }
        // The password, last.
        Reach.Way password = reach.ways().get(reach.ways().size() - 1);
        boolean own = account.name().equals(report.login());
        String note;
        Color noteColour;
        Color colour = PASSWORD;
        String verb = null;
        Color verbColour = KuboCard.RED;
        Runnable click = null;
        switch (account.password()) {
            case SET -> {
                boolean refused = password.stop() == Reach.Stop.DOOR;
                note = password.session() ? t("in use") : refused ? t("set, ssh refuses it") : t("set");
                noteColour = password.session() ? SESSION : refused ? QUIET : PASSWORD;
                if (act() && allowed.password() && !own) {
                    verb = t("lock");
                    click = () -> hands.lock(true);
                }
            }
            case EMPTY -> {
                note = password.stop() == Reach.Stop.DOOR ? t("empty, ssh refuses it") : t("empty");
                noteColour = KuboCard.RED;
                colour = KuboCard.RED;
                if (act() && allowed.password() && !own) {
                    verb = t("lock");
                    click = () -> hands.lock(true);
                }
            }
            case LOCKED -> {
                note = com.kubo.i18n.Words.context("password", "locked");
                noteColour = QUIET;
                colour = QUIET;
                if (act() && allowed.password()) {
                    verb = t("unlock");
                    verbColour = KuboCard.AMBER;
                    click = () -> hands.lock(false);
                }
            }
            default -> {
                note = t("needs root");
                noteColour = QUIET;
                colour = QUIET;
                if (act() && allowed.readAsRoot()) {
                    verb = t("read as root");
                    verbColour = KuboCard.AMBER;
                    click = () -> hands.readAsRoot();
                }
            }
        }
        rows.add(new Left(Glyph.Kind.LOCK, colour, t("password"),
                account.password() == Account.Password.LOCKED ? MUTED : TEXT, note, noteColour, password.stop(),
                colour, false, verb, verbColour, click));
        return rows;
    }

    private List<Right> rights() {
        List<Right> rows = new ArrayList<>();
        if (account == null || reach == null || account.root()) {
            return rows;
        }
        boolean root = act() && allowed.root();
        Runnable sudo = root ? () -> hands.sudo() : null;
        for (Reach.Up up : reach.ups()) {
            switch (up.kind()) {
                case SUDO -> {
                    switch (up.pass()) {
                        case FREE -> rows.add(new Right("root", KuboCard.RED, t("without a password"), KuboCard.RED,
                                KuboCard.RED, Wall.THROUGH, null, null, false, root ? t("change sudo") : null,
                                KuboCard.AMBER, sudo));
                        case PASSWORD -> rows.add(new Right("root", KuboCard.AMBER, t("after its password"), MUTED,
                                KuboCard.AMBER, Wall.THROUGH, null, Glyph.Kind.LOCK, false,
                                root ? t("change sudo") : null, KuboCard.AMBER, sudo));
                        case BLOCKED -> rows.add(new Right("root", MUTED, t("its password is locked"), QUIET, QUIET,
                                Wall.STOPPED, KuboCard.AMBER, null, false, root ? t("change sudo") : null,
                                KuboCard.AMBER, sudo));
                        case NONE -> rows.add(new Right("root", MUTED, t("no sudo"), QUIET, QUIET, Wall.STOPPED,
                                KuboCard.GREEN, null, false, root ? t("give sudo") : null, KuboCard.AMBER, sudo));
                        default -> {
                            boolean read = act() && allowed.readAsRoot();
                            rows.add(new Right("root", MUTED, account.sudo() ? t("sudo group, needs root")
                                    : t("needs root"), QUIET, QUIET, Wall.STOPPED, null, null, true,
                                    read ? t("read as root") : null, KuboCard.AMBER,
                                    read ? () -> hands.readAsRoot() : null));
                        }
                    }
                }
                case COMMAND -> rows.add(new Right(shortCommand(up.command()), up.shell() ? KuboCard.RED : TEXT,
                        up.shell() ? t("a root shell, without a password") : t("as root, without a password"),
                        up.shell() ? KuboCard.RED : MUTED, up.shell() ? KuboCard.RED : KuboCard.AMBER, Wall.THROUGH,
                        null, null, false, root ? t("change sudo") : null, KuboCard.AMBER, sudo));
                case ROOT_GROUP -> {
                    Group group = up.group();
                    String second = up.lingering() ? t("left, still in its session") : up.waits()
                            ? t("at its next sign in") : "";
                    String verb = up.lingering() ? (root ? t("end what it runs") : null)
                            : root ? t("take out of {0}", group.name()) : null;
                    Runnable click = up.lingering() ? () -> hands.endAll() : () -> hands.leave(group);
                    rows.add(new Right(t("root through {0}", group.name()), KuboCard.RED, second.isEmpty()
                            ? t("without going through sudo") : second, second.isEmpty() ? MUTED : KuboCard.AMBER,
                            KuboCard.RED, Wall.OVER, null, null, up.waits() || up.lingering(), verb,
                            KuboCard.RED, verb == null ? null : click));
                }
                case GROUP -> {
                    Group group = up.group();
                    Group.Kind kind = report.kindOf(group);
                    String first = group.opens().isEmpty() ? group.name() : t(group.opens());
                    String second = up.lingering() ? t("left, still in its session")
                            : up.waits() ? t("at its next sign in")
                            : group.opens().isEmpty() ? t("group") : group.name();
                    Color colour = kind == Group.Kind.PROJECT ? KuboCard.GREEN : KuboCard.CYAN;
                    String verb = up.lingering() ? (root ? t("end what it runs") : null)
                            : root && !report.primary(account, group) ? t("take out of {0}", group.name()) : null;
                    Runnable click = up.lingering() ? () -> hands.endAll() : () -> hands.leave(group);
                    rows.add(new Right(first, TEXT, second, up.lingering() || up.waits() ? KuboCard.AMBER : MUTED,
                            colour, Wall.NONE, null, null, up.waits() || up.lingering(), verb, KuboCard.RED,
                            verb == null ? null : click));
                }
            }
        }
        rows.sort(java.util.Comparator.comparingInt(row -> switch (row.wall()) {
            case THROUGH, STOPPED -> 0;
            case OVER -> 1;
            case NONE -> 2;
        }));
        if (rows.size() > MOST_UP) {
            int hidden = rows.size() - (MOST_UP - 1);
            List<Right> kept = new ArrayList<>(rows.subList(0, MOST_UP - 1));
            kept.add(new Right(hidden == 1 ? t("1 more group") : t("{0} more groups", hidden), MUTED, "", QUIET,
                    QUIET, Wall.NONE, null, null, true, root ? t("settings") : null, KuboCard.CYAN,
                    root ? () -> hands.settings() : null));
            return kept;
        }
        return rows;
    }

    // Drawing

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        hits.clear();
        if (account == null || reach == null) {
            return;
        }
        List<Left> lefts = lefts();
        List<Right> rights = rights();
        int rows = rows();

        // Where things stand: roomy on a wide panel, tighter on a narrow one, the words never cut first.
        boolean narrow = w < 520;
        double textRoom = Math.max(84, Math.min(TEXT_ROOM, w * 0.2));
        double textRight = TEXT_LEFT + textRoom;
        double laneStart = textRight + 8;
        double doorX = textRight + (narrow ? 36 : 50);
        double boxX = doorX + (narrow ? 24 : 30);
        double boxW = Math.max(78, Math.min(112, w * 0.18));
        double boxRight = boxX + boxW;
        double middle = TOP + rows * ROW / 2.0;
        double boxH = 46;
        double boxTop = middle - boxH / 2;
        double wallX = boxRight + (narrow ? 34 : 44);
        double labelX = wallX + (narrow ? 18 : 22);
        boolean enters = !reach.entering().isEmpty() && reach.gate() == Reach.Gate.OPEN;

        // The ways in.
        double leftTop = TOP + ROW / 2.0 + (rows - lefts.size()) * ROW / 2.0;
        double doorTop = leftTop - ROW / 2 + 2;
        double doorBottom = leftTop + (lefts.size() - 1) * ROW + ROW / 2 - 2;
        boolean doorKnown = report.sshd().readable();
        for (int i = 0; i < lefts.size(); i++) {
            Left row = lefts.get(i);
            double y = leftTop + i * ROW;
            double offset = i * 0.17;
            if (row.proposed()) {
                proposed(gc, laneStart, y, doorX, y, row.lane());
                proposed(gc, doorX, y, boxX - 2, middle, row.lane());
            } else {
                switch (row.stop()) {
                    case NONE -> {
                        if (!doorKnown) {
                            gc.setLineDashes(3, 4);
                        }
                        path(gc, laneStart, y, doorX, y, row.lane(), doorKnown, t, offset);
                        path(gc, doorX, y, boxX - 2, middle, row.lane(), doorKnown, t, offset + 0.5);
                        gc.setLineDashes();
                    }
                    case DOOR -> {
                        path(gc, laneStart, y, doorX - 12, y, QUIET, false, t, 0);
                        stop(gc, doorX - 12, y, KuboCard.GREEN);
                    }
                    case ACCOUNT -> {
                        path(gc, laneStart, y, doorX, y, QUIET, false, t, 0);
                        path(gc, doorX, y, boxX - 14, middle, QUIET, false, t, 0);
                        stop(gc, boxX - 12, middle, KuboCard.RED);
                    }
                    case SOURCE -> {
                        if (row.sign() == Glyph.Kind.LOCK) {
                            path(gc, laneStart, y, laneStart + 10, y, QUIET, false, t, 0);
                            stop(gc, laneStart + 15, y, QUIET);
                        }
                    }
                    case UNKNOWN -> {
                        gc.setLineDashes(3, 4);
                        path(gc, laneStart, y, doorX - 6, y, QUIET, false, t, 0);
                        gc.setLineDashes();
                    }
                }
            }
            sign(gc, row.sign(), 8, y - 6, 12, row.signColour());
            twoLines(gc, row.label(), row.labelColour(), row.note(), row.noteColour(), TEXT_LEFT, y, textRoom);
            if (row.act() != null) {
                hits.add(new Hit(2, textRight + 4, y, row.verb(), row.verbColour(), TEXT_LEFT, row.act()));
            }
        }

        // The SSH door, and the lanes that go through it drawn through it.
        Color doorColour = !doorKnown ? QUIET : report.sshd().passwordsAccepted() ? PASSWORD : KuboCard.GREEN;
        wall(gc, doorX, doorTop, doorBottom, doorColour, Glyph.Kind.LOCK, !doorKnown);
        String port = report.sshd().port().isEmpty() ? "ssh" : "ssh :" + report.sshd().port();
        aligned(gc, port, doorX, doorBottom + 12, doorKnown ? MUTED : QUIET, TextAlignment.CENTER);
        for (int i = 0; i < lefts.size(); i++) {
            Left row = lefts.get(i);
            if (row.stop() == Reach.Stop.NONE && !row.proposed() && doorKnown) {
                double y = leftTop + i * ROW;
                gc.setFill(WELL);
                gc.fillRect(doorX - 2, y - 2, 4, 4);
                gc.setStroke(row.lane().deriveColor(0, 1, 1, 0.6));
                gc.setLineWidth(1);
                gc.strokeLine(doorX - 3, y, doorX + 3, y);
            }
        }

        // The ways on, and the sudo wall they meet.
        double rightTop = TOP + ROW / 2.0 + (rows - rights.size()) * ROW / 2.0;
        int firstWall = -1;
        int lastWall = -1;
        for (int i = 0; i < rights.size(); i++) {
            // Only what sudo decides meets its wall: a root group never asks sudo anything.
            if (rights.get(i).wall() == Wall.THROUGH || rights.get(i).wall() == Wall.STOPPED) {
                firstWall = firstWall < 0 ? i : firstWall;
                lastWall = i;
            }
        }
        Color wallColour = KuboCard.GREEN;
        for (Right row : rights) {
            if (row.wall() == Wall.THROUGH && row.lane() == KuboCard.RED) {
                wallColour = KuboCard.RED;
            } else if (row.wall() == Wall.THROUGH && wallColour != KuboCard.RED) {
                wallColour = KuboCard.AMBER;
            }
        }
        boolean wallUnknown = rights.stream().anyMatch(row -> row.wall() == Wall.STOPPED && row.dashed());
        for (int i = 0; i < rights.size(); i++) {
            Right row = rights.get(i);
            double y = rightTop + i * ROW;
            double offset = i * 0.19 + 0.3;
            boolean live = enters && !row.dashed();
            if (row.dashed()) {
                gc.setLineDashes(3, 4);
            }
            switch (row.wall()) {
                case THROUGH -> {
                    path(gc, boxRight + 2, middle, wallX - 16, y, row.lane(), live, t, offset);
                    path(gc, wallX - 16, y, labelX - 8, y, row.lane(), live, t, offset + 0.4);
                }
                case OVER -> {
                    // Past the end of the sudo wall, where nothing stands.
                    path(gc, boxRight + 2, middle, wallX - 16, y, row.lane(), live, t, offset);
                    path(gc, wallX - 16, y, labelX - 8, y, row.lane(), live, t, offset + 0.4);
                }
                case STOPPED -> {
                    path(gc, boxRight + 2, middle, wallX - 12, y, row.lane(), false, t, 0);
                    gc.setLineDashes();
                    if (row.crossColour() != null) {
                        stop(gc, wallX - 12, y, row.crossColour());
                    }
                }
                case NONE -> {
                    if (row.lane() != QUIET) {
                        path(gc, boxRight + 2, middle, wallX - 16, y, row.lane(), live, t, offset);
                        path(gc, wallX - 16, y, labelX - 8, y, row.lane(), live, t, offset + 0.4);
                    }
                }
            }
            gc.setLineDashes();
        }
        if (firstWall >= 0) {
            double top = rightTop + firstWall * ROW - ROW / 2 + 2;
            double bottom = rightTop + lastWall * ROW + ROW / 2 - 2;
            Color shown = wallUnknown ? QUIET : wallColour;
            wall(gc, wallX, top, bottom, shown, Glyph.Kind.SHIELD, wallUnknown);
            text(gc, "sudo", wallX + 12, top - 10, wallUnknown ? QUIET : MUTED);
            for (int i = 0; i < rights.size(); i++) {
                Right row = rights.get(i);
                double y = rightTop + i * ROW;
                if (row.wall() == Wall.THROUGH) {
                    gc.setFill(WELL);
                    gc.fillRect(wallX - 2, y - 2, 4, 4);
                    gc.setStroke(row.lane().deriveColor(0, 1, 1, 0.6));
                    gc.setLineWidth(1);
                    gc.strokeLine(wallX - 3, y, wallX + 3, y);
                }
                if (row.onWall() != null) {
                    gc.setFill(WELL);
                    gc.fillRect(wallX - 7, y - 8, 14, 16);
                    sign(gc, row.onWall(), wallX - 6, y - 6, 12, row.lane());
                }
            }
        }
        double rightRoom = w - 8 - labelX;
        for (int i = 0; i < rights.size(); i++) {
            Right row = rights.get(i);
            double y = rightTop + i * ROW;
            twoLines(gc, row.first(), row.firstColour(), row.second(), row.secondColour(), labelX, y, rightRoom);
            if (row.act() != null) {
                hits.add(new Hit(wallX + 6, w - 2, y, row.verb(), row.verbColour(), labelX, row.act()));
            }
        }

        // The account, what its gate does, and its home.
        box(gc, boxX, boxTop, boxW, boxH, UsersBoard.colour(account), account.name(), shellName(account));
        if (act() && allowed.root()) {
            hits.add(new Hit(boxX, boxRight, middle, null, null, boxX, () -> hands.settings()));
        }
        gate(gc, boxX, boxTop);
        sign(gc, Glyph.Kind.FOLDER, boxX, boxTop + boxH + 8, 11, QUIET);
        text(gc, clip(account.home(), (rights.isEmpty() ? w - 8 : wallX - 8) - boxX - 16), boxX + 16,
                boxTop + boxH + 13, QUIET);

        // The line under the pointer: lit, and its second line saying what a click does.
        Hit pointed = pointerY < 0 ? null : hitAt(pointerX, pointerY);
        if (pointed != null) {
            gc.setFill(HOVER);
            gc.fillRect(pointed.x0(), pointed.y() - ROW / 2 + 2, pointed.x1() - pointed.x0(), ROW - 4);
            if (pointed.verb() != null) {
                double verbWidth = width(pointed.verb(), SMALL) + 8;
                gc.setFill(WELL);
                gc.fillRect(pointed.verbX() - 2, pointed.y() + 1, Math.max(verbWidth,
                        pointed.x1() - pointed.verbX() - 4), 13);
                text(gc, pointed.verb(), pointed.verbX(), pointed.y() + 7, pointed.colour());
            }
        }
    }

    /** What it is on the first line, its state under it, each cut to the room there is. */
    private static void twoLines(GraphicsContext gc, String first, Color firstColour, String second,
                                 Color secondColour, double x, double y, double room) {
        boolean two = second != null && !second.isEmpty();
        text(gc, clip(first, room), x, two ? y - 6 : y, firstColour);
        if (two) {
            text(gc, clip(second, room), x, y + 7, secondColour);
        }
    }

    /** Over the account, what its gate does when it is not a plain open door. */
    private void gate(GraphicsContext gc, double boxX, double boxTop) {
        Standing standing = report.standing(account.name());
        double y = boxTop - 12;
        switch (reach.gate()) {
            case SUSPENDED -> tag(gc, boxX + 4, y, KuboCard.RED, Glyph.Kind.CROSS, t("suspended"));
            case EXPIRED -> tag(gc, boxX + 4, y, KuboCard.RED, Glyph.Kind.CLOCK, t("expired"));
            case NO_SHELL -> tag(gc, boxX + 4, y, QUIET, Glyph.Kind.CROSS, t("no shell"));
            case TUNNELS -> tag(gc, boxX + 4, y, KuboCard.AMBER, Glyph.Kind.LINK, t("tunnels only"));
            case OPEN -> {
                if (standing.expiry() == Standing.Expiry.ON && standing.expires() != null) {
                    // The day alone beside the clock: it stays over the box.
                    tag(gc, boxX + 4, y, KuboCard.AMBER, Glyph.Kind.CLOCK,
                            AccountCard.SettingsDay.of(standing.expires()));
                }
            }
        }
    }

    /** The shell under the account's name: its program alone. */
    private static String shellName(Account account) {
        String shell = account.shellShown();
        return shell.substring(shell.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
    }

    private static String clip(String words, double room) {
        if (words == null || room <= 8) {
            return "";
        }
        if (width(words, SMALL) <= room) {
            return words;
        }
        String cut = words;
        while (cut.length() > 1 && width(cut + "…", SMALL) > room) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }

    private static void aligned(GraphicsContext gc, String words, double x, double y, Color colour,
                                TextAlignment align) {
        gc.setFont(SMALL);
        gc.setFill(colour);
        gc.setTextAlign(align);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(words, x, y);
        gc.setTextAlign(TextAlignment.LEFT);
    }
}
