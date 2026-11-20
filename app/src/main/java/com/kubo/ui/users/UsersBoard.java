package com.kubo.ui.users;

import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Login;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.LiveTimer;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Who can sign in to the server, drawn.
 *
 * <p>On top the door itself: what the SSH server accepts, each setting a switch that can be clicked, and how
 * many strangers knocked in the last day, hour by hour. Under it one lane per account: who it is, what it can
 * do, the keys that open it, and the last two weeks of its sign ins.
 */
final class UsersBoard extends Pane {

    static final Color GREEN = Color.web("#35e0a1");
    static final Color AMBER = Color.web("#ffb347");
    static final Color RED = Color.web("#ff2d55");
    static final Color CYAN = Color.web("#35e8ff");
    static final Color VIOLET = Color.web("#b58cff");
    static final Color GREY = Color.web("#6b6b80");
    private static final Color TEXT = Color.web("#eaeaf2");
    private static final Color DIM = Color.web("#a9a9bb");
    private static final Color MUTED = Color.web("#6b6b80");
    private static final Color FAINT = Color.web("#24242f");
    private static final Color WELL = Color.web("#0b0b12");
    private static final Color KEY = Color.web("#ff2d55");
    private static final Color LANE_HOVER = Color.rgb(255, 255, 255, 0.022);
    private static final Color LANE_CHOSEN = Color.rgb(255, 255, 255, 0.045);

    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 13);
    private static final Font BIG = Font.font("Consolas", FontWeight.BOLD, 19);
    private static final Font INITIAL = Font.font("Consolas", FontWeight.BOLD, 14);
    private static final Font TEXT_FONT = Font.font("Consolas", 12);
    private static final Font SMALL = Font.font("Consolas", 10.5);
    private static final Font KEY_FONT = Font.font("Consolas", 11.5);

    private static final double LEFT = 22;
    private static final double TOP_BLOCK = 122;
    private static final double GROUP = 30;
    private static final double LANE = 54;
    private static final int DAYS = 14;

    /** What a click on the top block asks for. */
    enum Switch { PASSWORDS, ROOT, READ_AS_ROOT }

    private final Canvas canvas = new Canvas();
    private final LiveTimer timer;
    private UsersReport report = UsersReport.EMPTY;
    private final List<Slot> slots = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private String chosen;
    private String hovered;
    private Switch hoveredSwitch;
    private String emptyTitle = "reading";
    private double shownAt = -1;
    private double frozen = -1;
    /** True while a reading is on its way: the read-as-root chips say so instead of asking again. */
    private boolean reading;

    private Consumer<Account> onSelect = account -> { };
    private BiConsumer<Account, double[]> onMenu = (account, at) -> { };
    private Consumer<Switch> onSwitch = which -> { };

    private record Slot(Account account, String group, double top, boolean heads) {
    }

    private record Hit(Switch which, double x, double y, double width, double height) {
        boolean holds(double px, double py) {
            return px >= x && px <= x + width && py >= y && py <= y + height;
        }
    }

    UsersBoard() {
        canvas.setManaged(false);
        getChildren().add(canvas);
        setMinWidth(0);
        timer = new LiveTimer(this, LiveTimer.AMBIENT, seconds -> paint());
        setOnMouseMoved(this::moved);
        setOnMouseExited(event -> {
            hovered = null;
            hoveredSwitch = null;
            setCursor(Cursor.DEFAULT);
        });
        setOnMouseClicked(this::clicked);
        timer.start();
    }

    void setOnSelect(Consumer<Account> onSelect) {
        this.onSelect = onSelect;
    }

    void setOnMenu(BiConsumer<Account, double[]> onMenu) {
        this.onMenu = onMenu;
    }

    void setOnSwitch(Consumer<Switch> onSwitch) {
        this.onSwitch = onSwitch;
    }

    void show(UsersReport read) {
        boolean first = report.accounts().isEmpty() && !read.accounts().isEmpty();
        report = read;
        if (first || shownAt < 0) {
            shownAt = clock();
        }
        if (chosen() == null && !read.accounts().isEmpty()) {
            Account own = read.account(read.login());
            chosen = own != null ? own.name() : read.accounts().get(0).name();
        }
        requestLayout();
        paint();
    }

    void setReading(boolean value) {
        reading = value;
        paint();
    }

    void setEmpty(String title) {
        emptyTitle = title == null ? "" : title;
        paint();
    }

    void choose(String name) {
        chosen = name;
        paint();
    }

    Account chosen() {
        return chosen == null ? null : report.account(chosen);
    }

    void stop() {
        timer.stop();
    }

    void freezeForPreview(double seconds) {
        shownAt = 0;
        frozen = seconds;
        paint();
    }

    @Override
    protected void layoutChildren() {
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        paint();
    }

    @Override
    protected double computePrefHeight(double width) {
        return heightNeeded();
    }

    @Override
    protected double computeMinHeight(double width) {
        return heightNeeded();
    }

    private double heightNeeded() {
        double y = TOP_BLOCK;
        String last = null;
        for (Account account : ordered()) {
            String group = group(account);
            if (!group.equals(last)) {
                y += GROUP;
                last = group;
            }
            y += LANE;
        }
        return Math.max(TOP_BLOCK + 200, y + 20);
    }

    /** People who can sign in first, root at their head; the accounts that cannot, after. */
    private List<Account> ordered() {
        List<Account> list = new ArrayList<>(report.accounts());
        list.sort((a, b) -> {
            if (a.canSignIn() != b.canSignIn()) {
                return a.canSignIn() ? -1 : 1;
            }
            return Integer.compare(a.uid(), b.uid());
        });
        return list;
    }

    private static String group(Account account) {
        return account.canSignIn() ? "can sign in" : "cannot sign in";
    }

    // The pointer

    private Slot slotAt(double y) {
        for (Slot slot : slots) {
            if (y >= slot.top && y < slot.top + LANE) {
                return slot;
            }
        }
        return null;
    }

    private Hit hitAt(double x, double y) {
        for (Hit hit : hits) {
            if (hit.holds(x, y)) {
                return hit;
            }
        }
        return null;
    }

    private void moved(MouseEvent event) {
        Hit hit = hitAt(event.getX(), event.getY());
        hoveredSwitch = hit == null ? null : hit.which;
        Slot slot = slotAt(event.getY());
        hovered = slot == null ? null : slot.account.name();
        setCursor(hit != null || slot != null ? Cursor.HAND : Cursor.DEFAULT);
    }

    private void clicked(MouseEvent event) {
        Hit hit = hitAt(event.getX(), event.getY());
        if (hit != null && event.getButton() == MouseButton.PRIMARY) {
            onSwitch.accept(hit.which);
            return;
        }
        Slot slot = slotAt(event.getY());
        if (slot == null) {
            return;
        }
        chosen = slot.account.name();
        onSelect.accept(slot.account);
        if (event.getButton() == MouseButton.SECONDARY) {
            onMenu.accept(slot.account, new double[]{event.getScreenX(), event.getScreenY()});
        }
        paint();
    }

    // Drawing

    private double clock() {
        return frozen >= 0 ? frozen : System.nanoTime() / 1e9;
    }

    private void paint() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setGlobalAlpha(1);
        gc.clearRect(0, 0, w, h);
        hits.clear();
        if (w < 420 || h < 100) {
            return;
        }
        double t = clock();
        gc.setTextBaseline(VPos.CENTER);
        gc.setLineCap(StrokeLineCap.ROUND);
        place();
        if (report.accounts().isEmpty()) {
            gc.setTextAlign(TextAlignment.CENTER);
            gc.setFont(TEXT_FONT);
            gc.setFill(DIM);
            gc.fillText(emptyTitle, w / 2, h / 2);
            return;
        }
        drawDoor(gc, w);
        drawKnocks(gc, w);
        gc.setGlobalAlpha(1);
        gc.setStroke(FAINT);
        gc.setLineWidth(1);
        gc.strokeLine(LEFT, TOP_BLOCK - 0.5, w - LEFT, TOP_BLOCK - 0.5);
        double since = t - shownAt;
        for (int i = 0; i < slots.size(); i++) {
            Slot slot = slots.get(i);
            double in = ease((since - Math.min(i, 12) * 0.05) / 0.35);
            if (in <= 0) {
                continue;
            }
            if (slot.heads) {
                drawGroup(gc, slot, w, in);
            }
            drawLane(gc, slot, w, in);
        }
    }

    private void place() {
        slots.clear();
        double y = TOP_BLOCK;
        String last = null;
        for (Account account : ordered()) {
            String group = group(account);
            boolean heads = !group.equals(last);
            if (heads) {
                y += GROUP;
                last = group;
            }
            slots.add(new Slot(account, group, y, heads));
            y += LANE;
        }
    }

    private double columnsLeft() {
        return LEFT + 84;
    }

    /** What the SSH server lets in, each setting a switch. */
    private void drawDoor(GraphicsContext gc, double w) {
        double mid = 32;
        key(gc, "ssh", mid);
        SshdSettings sshd = report.sshd();
        double x = columnsLeft();
        if (!sshd.readable()) {
            gc.setFont(TEXT_FONT);
            gc.setFill(MUTED);
            gc.fillText("its settings need root to be read", x, mid);
            switchChip(gc, reading ? "reading…" : "read as root", x + width("its settings need root to be read",
                    TEXT_FONT) + 16, mid, reading ? GREY : AMBER, reading ? null : Switch.READ_AS_ROOT);
            return;
        }
        gc.setFont(BIG);
        gc.setFill(TEXT);
        gc.fillText(":" + sshd.port(), x, mid - 5);
        gc.setFont(SMALL);
        gc.setFill(MUTED);
        gc.fillText("port", x, mid + 13);
        x += Math.max(width(":" + sshd.port(), BIG), width("port", SMALL)) + 26;
        boolean passwords = sshd.passwordsAccepted();
        x = switchChip(gc, passwords ? "passwords accepted" : "keys only", x, mid,
                passwords ? AMBER : GREEN, Switch.PASSWORDS) + 10;
        // "yes" lets root use a password only where passwords are accepted at all.
        boolean rootPassword = sshd.rootLogin().equalsIgnoreCase("yes") && passwords;
        String root = switch (sshd.rootLogin().toLowerCase(Locale.ROOT)) {
            case "yes" -> passwords ? "root with a password" : "root with a key";
            case "no" -> "root cannot sign in";
            case "prohibit-password", "without-password" -> "root with a key only";
            default -> "root: " + sshd.rootLogin();
        };
        switchChip(gc, root, x, mid, rootPassword ? AMBER : GREEN, Switch.ROOT);
    }

    /** A setting that changes when clicked: a chip, lit under the pointer. Returns where it ends. */
    private double switchChip(GraphicsContext gc, String word, double x, double y, Color colour, Switch which) {
        double width = width(word, TEXT_FONT) + 18;
        boolean pointed = hoveredSwitch == which;
        gc.setGlobalAlpha(pointed ? 0.2 : 0.1);
        gc.setFill(colour);
        gc.fillRoundRect(x, y - 11, width, 22, 4, 4);
        gc.setGlobalAlpha(pointed ? 1 : 0.75);
        gc.setStroke(colour);
        gc.setLineWidth(1);
        gc.strokeRoundRect(x + 0.5, y - 10.5, width - 1, 21, 4, 4);
        gc.setGlobalAlpha(1);
        gc.setFill(colour);
        gc.setFont(TEXT_FONT);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.fillText(word, x + 9, y);
        if (which != null) {
            hits.add(new Hit(which, x, y - 11, width, 22));
        }
        return x + width;
    }

    /** How many tried to get in during the last day, hour by hour, and from where the most. */
    private void drawKnocks(GraphicsContext gc, double w) {
        double mid = 88;
        key(gc, "tried", mid);
        double x = columnsLeft();
        gc.setTextAlign(TextAlignment.LEFT);
        if (!report.failuresRead()) {
            gc.setFont(TEXT_FONT);
            gc.setFill(MUTED);
            if (report.asRoot()) {
                gc.fillText("this server keeps no record of failed sign ins", x, mid);
                return;
            }
            String said = "failed sign ins need root to be read";
            gc.fillText(said, x, mid);
            switchChip(gc, reading ? "reading…" : "read as root", x + width(said, TEXT_FONT) + 16, mid,
                    reading ? GREY : AMBER, reading ? null : Switch.READ_AS_ROOT);
            return;
        }
        Instant now = report.now();
        long day = report.failuresSince(now.minus(Duration.ofDays(1)));
        String count = String.valueOf(day);
        gc.setFont(BIG);
        gc.setFill(day > 0 ? AMBER : TEXT);
        gc.fillText(count, x, mid - 5);
        gc.setFont(SMALL);
        gc.setFill(MUTED);
        gc.fillText("failed in 24 h", x, mid + 13);
        double bars = x + Math.max(width(count, BIG), width("failed in 24 h", SMALL)) + 26;
        int[] perHour = new int[24];
        int most = 1;
        for (Login login : report.failures()) {
            long hours = Duration.between(login.at(), now).toHours();
            if (hours >= 0 && hours < 24) {
                int index = 23 - (int) hours;
                perHour[index]++;
                most = Math.max(most, perHour[index]);
            }
        }
        double barWidth = 7;
        for (int i = 0; i < 24; i++) {
            double height = perHour[i] == 0 ? 1 : Math.max(2, 26.0 * perHour[i] / most);
            gc.setGlobalAlpha(perHour[i] == 0 ? 0.5 : 0.85);
            gc.setFill(perHour[i] == 0 ? FAINT : AMBER);
            gc.fillRect(bars + i * (barWidth + 2), mid + 12 - height, barWidth, height);
        }
        gc.setGlobalAlpha(1);
        double after = bars + 24 * (barWidth + 2) + 18;
        Map<String, Integer> sources = new HashMap<>();
        for (Login login : report.failures()) {
            if (!login.from().isEmpty() && Duration.between(login.at(), now).toDays() < 7) {
                sources.merge(login.from(), 1, Integer::sum);
            }
        }
        String top = sources.entrySet().stream().max(Map.Entry.comparingByValue())
                .map(entry -> "most from " + entry.getKey() + " (" + entry.getValue() + " this week)").orElse("");
        gc.setFont(SMALL);
        gc.setFill(MUTED);
        gc.fillText(clip(top, SMALL, w - LEFT - after), after, mid);
    }

    private void key(GraphicsContext gc, String word, double y) {
        gc.setGlobalAlpha(1);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setFont(KEY_FONT);
        gc.setFill(KEY);
        gc.fillText(word, LEFT, y);
    }

    private void drawGroup(GraphicsContext gc, Slot slot, double w, double in) {
        double y = slot.top - GROUP / 2 + 3;
        long count = report.accounts().stream().filter(account -> group(account).equals(slot.group)).count();
        gc.setGlobalAlpha(in);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setFont(KEY_FONT);
        gc.setFill(KEY);
        gc.fillText(slot.group, LEFT, y);
        double x = LEFT + width(slot.group, KEY_FONT) + 8;
        gc.setFont(SMALL);
        gc.setFill(MUTED);
        String tally = String.valueOf(count);
        gc.fillText(tally, x, y + 0.5);
        x += width(tally, SMALL) + 12;
        gc.setStroke(FAINT);
        gc.setLineWidth(1);
        for (double hx = x; hx < Math.min(x + 60, w - LEFT); hx += 5) {
            gc.strokeLine(hx, y + 3, hx + 3, y - 3);
        }
        gc.strokeLine(Math.min(x + 66, w - LEFT), y + 0.5, w - LEFT, y + 0.5);
    }

    /** The account's colour: red for root, amber for those who may become it, cyan for the rest. */
    static Color colour(Account account) {
        if (!account.canSignIn()) {
            return GREY;
        }
        return account.root() ? RED : account.sudo() ? AMBER : CYAN;
    }

    private void drawLane(GraphicsContext gc, Slot slot, double w, double in) {
        Account account = slot.account;
        double top = slot.top;
        double mid = top + LANE / 2;
        boolean picked = account.name().equals(chosen);
        boolean pointed = account.name().equals(hovered);
        Color colour = colour(account);
        boolean dim = !account.canSignIn();
        double slide = (1 - in) * 10;
        if (picked || pointed) {
            gc.setGlobalAlpha(in);
            gc.setFill(picked ? LANE_CHOSEN : LANE_HOVER);
            gc.fillRect(LEFT - 10, top + 2, w - LEFT * 2 + 20, LANE - 4);
            if (picked) {
                gc.setFill(colour);
                gc.fillRect(LEFT - 10, top + 2, 2, LANE - 4);
            }
        }
        gc.setGlobalAlpha(in);
        gc.setStroke(FAINT);
        gc.setLineWidth(1);
        gc.strokeLine(LEFT, top + LANE - 0.5, w - LEFT, top + LANE - 0.5);

        // Who: a square with the first letter, the name, and what it is.
        double x = LEFT + 4 + slide;
        gc.setGlobalAlpha(in * (dim ? 0.5 : 1));
        gc.setFill(colour.deriveColor(0, 1, 0.25, 1));
        gc.fillRoundRect(x, mid - 14, 28, 28, 6, 6);
        gc.setStroke(colour);
        gc.strokeRoundRect(x + 0.5, mid - 13.5, 27, 27, 6, 6);
        gc.setFill(colour);
        gc.setFont(INITIAL);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.fillText(account.name().substring(0, 1).toUpperCase(Locale.ROOT), x + 14, mid);
        double nameX = x + 40;
        double nameRoom = Math.max(140, Math.min(260, w * 0.24));
        gc.setGlobalAlpha(in);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setFont(NAME);
        gc.setFill(picked ? Color.WHITE : dim ? MUTED : TEXT);
        String name = account.name() + (account.name().equals(report.login()) ? "  (you)" : "");
        gc.fillText(clip(name, NAME, nameRoom - 10), nameX, mid - 8);
        List<String[]> marks = new ArrayList<>();
        if (account.root()) {
            marks.add(new String[]{"root", "red"});
        } else if (account.sudo()) {
            marks.add(new String[]{"sudo", "amber"});
        }
        if (account.docker()) {
            marks.add(new String[]{"docker", "cyan"});
        }
        switch (account.password()) {
            case EMPTY -> marks.add(new String[]{"no password", "red"});
            case LOCKED -> marks.add(new String[]{"password locked", "grey"});
            case SET -> marks.add(new String[]{"password", "grey"});
            default -> { }
        }
        if (dim) {
            marks.add(new String[]{"no shell", "grey"});
        }
        double mx = nameX;
        gc.setFont(SMALL);
        for (String[] mark : marks) {
            if (mx + width(mark[0], SMALL) > nameX + nameRoom - 10) {
                break;
            }
            gc.setFill(switch (mark[1]) {
                case "red" -> RED;
                case "amber" -> AMBER;
                case "cyan" -> CYAN;
                default -> MUTED;
            });
            gc.fillText(mark[0], mx, mid + 10);
            mx += width(mark[0], SMALL) + 10;
        }

        // The keys that open it.
        double keysX = nameX + nameRoom;
        double daysWidth = DAYS * 11;
        double daysX = w - LEFT - 96 - daysWidth;
        double keysRoom = daysX - keysX - 20;
        drawKeys(gc, account, keysX, mid, keysRoom, in);

        // Two weeks of sign ins, a cell a day: full when it signed in, a red mark when someone failed as it.
        LocalDate today = LocalDate.ofInstant(report.now(), report.offset());
        int[] ok = new int[DAYS];
        int[] failed = new int[DAYS];
        for (Login login : report.logins()) {
            dayCount(login, account, today, ok);
        }
        for (Login login : report.failures()) {
            dayCount(login, account, today, failed);
        }
        for (int i = 0; i < DAYS; i++) {
            double cx = daysX + i * 11;
            gc.setGlobalAlpha(in);
            gc.setFill(WELL);
            gc.fillRoundRect(cx, mid - 8, 9, 16, 2, 2);
            if (ok[i] > 0) {
                gc.setGlobalAlpha(in * Math.min(1, 0.45 + ok[i] * 0.18));
                gc.setFill(GREEN);
                gc.fillRoundRect(cx, mid - 8, 9, 16, 2, 2);
            }
            if (failed[i] > 0) {
                gc.setGlobalAlpha(in);
                gc.setFill(RED);
                gc.fillRect(cx, mid - 11, 9, 2);
            }
        }
        gc.setGlobalAlpha(in);
        gc.setTextAlign(TextAlignment.RIGHT);
        gc.setFont(TEXT_FONT);
        Instant last = Account.lastOf(account.name(), report.logins());
        gc.setFill(last == null ? MUTED : DIM);
        gc.fillText(last == null ? "no sign in" : ago(Duration.between(last, report.now())), w - LEFT, mid);
    }

    private void dayCount(Login login, Account account, LocalDate today, int[] cells) {
        if (!login.user().equals(account.name())) {
            return;
        }
        LocalDate day = LocalDate.ofInstant(login.at(), report.offset());
        long back = java.time.temporal.ChronoUnit.DAYS.between(day, today);
        if (back >= 0 && back < DAYS) {
            cells[DAYS - 1 - (int) back]++;
        }
    }

    private void drawKeys(GraphicsContext gc, Account account, double x, double mid, double room, double in) {
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setFont(SMALL);
        if (!account.keysReadable()) {
            gc.setGlobalAlpha(in);
            gc.setFill(MUTED);
            gc.fillText(clip("root reads its keys", SMALL, room), x, mid);
            return;
        }
        if (account.keys().isEmpty()) {
            gc.setGlobalAlpha(in);
            boolean onlyPassword = account.canSignIn() && report.sshd().passwordsAccepted();
            gc.setFill(onlyPassword ? AMBER : MUTED);
            String said = onlyPassword && room >= width("no key: a password only", SMALL) ? "no key: a password only"
                    : "no key";
            gc.fillText(account.canSignIn() ? clip(said, SMALL, room) : "", x, mid);
            return;
        }
        double cx = x;
        List<AuthorizedKey> keys = account.keys();
        double first = width(clip(keys.get(0).label(), SMALL, 120), SMALL) + 26;
        if (first + (keys.size() > 1 ? width("+" + keys.size(), SMALL) + 8 : 0) > room) {
            // Too narrow for a chip: how many keys, with a key drawn before.
            boolean session = account.name().equals(report.login()) && account.holds(report.sessionKey());
            Color tint = session ? CYAN : VIOLET;
            gc.setGlobalAlpha(in * 0.8);
            gc.setStroke(tint);
            gc.setLineWidth(1);
            gc.strokeOval(x, mid - 3, 6, 6);
            gc.strokeLine(x + 6, mid, x + 11, mid);
            gc.strokeLine(x + 9, mid, x + 9, mid + 2.5);
            gc.setGlobalAlpha(in);
            gc.setFill(TEXT);
            gc.fillText(clip(keys.size() + (keys.size() == 1 ? " key" : " keys"), SMALL, room - 16), x + 16, mid);
            return;
        }
        for (int i = 0; i < keys.size(); i++) {
            AuthorizedKey key = keys.get(i);
            boolean session = account.name().equals(report.login()) && key.fingerprint().equals(report.sessionKey());
            String label = clip(key.label(), SMALL, 120);
            double width = width(label, SMALL) + 26 + (session ? width("you", SMALL) + 8 : 0);
            String more = "+" + (keys.size() - i);
            if (cx + width > x + room - (i < keys.size() - 1 ? width(more, SMALL) + 8 : 0)) {
                gc.setGlobalAlpha(in);
                gc.setFill(MUTED);
                gc.fillText(more, cx, mid);
                break;
            }
            Color tint = session ? CYAN : key.options().isEmpty() ? VIOLET : AMBER;
            gc.setGlobalAlpha(in * 0.12);
            gc.setFill(tint);
            gc.fillRoundRect(cx, mid - 9, width, 18, 4, 4);
            gc.setGlobalAlpha(in * 0.8);
            gc.setStroke(tint);
            gc.setLineWidth(1);
            gc.strokeRoundRect(cx + 0.5, mid - 8.5, width - 1, 17, 4, 4);
            // A small key: its bow and its blade.
            gc.strokeOval(cx + 6, mid - 3, 6, 6);
            gc.strokeLine(cx + 12, mid, cx + 17, mid);
            gc.strokeLine(cx + 15, mid, cx + 15, mid + 2.5);
            gc.setGlobalAlpha(in);
            gc.setFill(TEXT);
            gc.fillText(label, cx + 21, mid);
            if (session) {
                gc.setFill(CYAN);
                gc.fillText("you", cx + 21 + width(label, SMALL) + 8, mid);
            }
            cx += width + 6;
        }
    }

    /** How long ago, the way a person says it. */
    static String ago(Duration duration) {
        long minutes = Math.max(0, duration.toMinutes());
        if (minutes < 60) {
            return minutes + "m ago";
        }
        long hours = minutes / 60;
        if (hours < 48) {
            return hours + "h ago";
        }
        return hours / 24 + "d ago";
    }

    private static double ease(double value) {
        double v = Math.max(0, Math.min(1, value));
        return 1 - Math.pow(1 - v, 3);
    }

    private static double width(String text, Font font) {
        Text measure = new Text(text);
        measure.setFont(font);
        return measure.getLayoutBounds().getWidth();
    }

    private static String clip(String text, Font font, double room) {
        if (room <= 0) {
            return "";
        }
        if (width(text, font) <= room) {
            return text;
        }
        String cut = text;
        while (cut.length() > 1 && width(cut + "…", font) > room) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }
}
