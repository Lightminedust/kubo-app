package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.model.users.Account;
import com.kubo.model.users.Group;
import com.kubo.model.users.Lockout;
import com.kubo.model.users.Memberships;
import com.kubo.model.users.Memberships.Link;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.BranchCamera;
import com.kubo.ui.Fibers;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseButton;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Who is in which group, as a map to move around: each account with its groups, or each group with its accounts. A
 * line says what the group gives, and what can be done is written at its end; the way to add one more hangs under
 * each. What is seldom wanted (empty groups, the system's own, services without a group) is behind one line.
 *
 * <p>The words keep a size that reads: a map longer than its frame starts at its top and the wheel goes down it. Drag
 * to move, the wheel with Ctrl zooms, a double click puts the map back.
 */
final class GroupsNet extends Flow {

    /** Which way the links are read. */
    enum View { ACCOUNTS, GROUPS }

    /** What a click asks for. */
    interface Hands {
        void pick(Account account);

        void pick(Group group);

        void remove(Link link);

        void restrict(Account account);

        void folder(Group group);

        void addTo(Account account);

        void addTo(Group group);
    }

    private static final double HEAD_W = 164;
    private static final double HEAD_H = 44;
    private static final double LEAF_X = 282;
    private static final double ROW = 36;
    private static final double GAP = 20;
    private static final double TITLE = 34;
    private static final Color LINE = Color.web("#262633");

    /** An account or a group on the left, with what hangs from it. */
    private record Head(Account account, Group group, double y, List<Leaf> leaves, String empty) {
    }

    /** A line on the right: a link, or the way to add one. */
    private record Leaf(Link link, double y) {
    }

    /** A word over a run of heads, and a line that hides or shows what is seldom wanted. */
    private record Title(String words, Color colour, double y) {
    }

    private record Fold(String key, String words, double y) {
    }

    /** Where a click does something, in screen pixels. */
    private record Hit(String key, double x0, double y0, double x1, double y1, Runnable act) {
        boolean holds(double x, double y) {
            return x >= x0 && x <= x1 && y >= y0 && y <= y1;
        }
    }

    private final BranchCamera camera = new BranchCamera();
    private final List<Head> heads = new ArrayList<>();
    private final List<Title> titles = new ArrayList<>();
    private final List<Fold> folds = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private final Set<String> open = new HashSet<>();

    private Memberships all = Memberships.of(UsersReport.EMPTY);
    private View view = View.ACCOUNTS;
    private String picked = "";
    private boolean change;
    private boolean busy;
    private Hands hands;
    private double bottom = 100;
    /** True once a hand moved or zoomed the map: it stays where it was put. The wheel only goes down it. */
    private boolean moved;
    private boolean scrolled;
    private boolean settled;
    private double lastTime = -1;
    private double pressX;
    private double pressY;
    private double pointerX = -1;
    private double pointerY = -1;
    private double scale = 1;
    private Font nameFont = Font.font("Consolas", 12.5);
    private Font smallFont = Font.font("Consolas", 11);

    GroupsNet() {
        super(160);
        getStyleClass().remove("kdiagram");
        setMinSize(0, 160);
        setOnMouseMoved(event -> {
            pointerX = event.getX();
            pointerY = event.getY();
            setCursor(hitAt(pointerX, pointerY) == null ? Cursor.DEFAULT : Cursor.HAND);
            paint();
        });
        setOnMouseExited(event -> {
            pointerX = -1;
            pointerY = -1;
            paint();
        });
        setOnMousePressed(event -> {
            pressX = event.getX();
            pressY = event.getY();
            camera.press(event.getX(), event.getY(), System.nanoTime());
        });
        setOnMouseDragged(event -> {
            if (event.getButton() != MouseButton.PRIMARY
                    || Math.hypot(event.getX() - pressX, event.getY() - pressY) < 4) {
                return;
            }
            moved = true;
            camera.drag(event.getX(), event.getY(), System.nanoTime());
            setCursor(Cursor.CLOSED_HAND);
            paint();
        });
        setOnMouseReleased(event -> {
            camera.release(System.nanoTime());
            setCursor(Cursor.DEFAULT);
        });
        setOnScroll(event -> {
            if (event.isControlDown()) {
                moved = true;
                zoom(Math.exp(event.getDeltaY() * 0.0016), event.getX(), event.getY());
            } else if (event.getDeltaY() != 0 && bottom * camera.zoom > getHeight()) {
                scrolled = true;
                camera.stopInertia();
                goTo(camera.targetCamY - event.getDeltaY() / camera.zoom);
            }
            event.consume();
        });
        setOnMouseClicked(event -> {
            if (Math.hypot(event.getX() - pressX, event.getY() - pressY) > 4) {
                return;
            }
            Hit hit = hitAt(event.getX(), event.getY());
            if (hit != null) {
                hit.act().run();
            } else if (event.getClickCount() == 2) {
                fit();
            }
        });
        widthProperty().addListener(observable -> refit());
        heightProperty().addListener(observable -> refit());
    }

    // What it shows

    /**
     * @param change true when root may change memberships from here
     * @param picked the account or group that is open beside the map: "account:name", "group:name", or empty
     */
    void show(UsersReport report, View view, String picked, boolean change, Hands hands) {
        boolean turned = this.view != view;
        boolean another = !this.picked.equals(picked == null ? "" : picked);
        this.all = Memberships.of(report);
        this.view = view;
        this.picked = picked == null ? "" : picked;
        this.change = change;
        this.hands = hands;
        place();
        if (turned) {
            moved = false;
            scrolled = false;
        }
        refit();
        if (another) {
            reveal();
        }
        paint();
    }

    /** Brings what is open beside the map into the frame, when it is not in it. */
    private void reveal() {
        for (Head head : heads) {
            String key = head.account() != null ? "account:" + head.account().name()
                    : "group:" + head.group().name();
            double half = Math.max(HEAD_H, head.leaves().size() * ROW) / 2 + 10;
            double frame = getHeight() / camera.targetZoom;
            if (key.equals(picked) && frame > 1 && (head.y() - half < camera.targetCamY
                    || head.y() + half > camera.targetCamY + frame)) {
                scrolled = true;
                goTo(head.y() - frame / 2);
            }
        }
    }

    /** Down the map and no further than its end. */
    private void goTo(double top) {
        double last = Math.max(-6, bottom + 12 - getHeight() / camera.targetZoom);
        camera.targetCamY = Fibers.clamp(top, -6, last);
    }

    /** While a change is on its way nothing can be asked for a second time. */
    void setBusy(boolean busy) {
        this.busy = busy;
        paint();
    }

    /** Opens or closes one of the lines that hide what is seldom wanted. */
    void unfold(String key) {
        if (!open.remove(key)) {
            open.add(key);
        }
        place();
        refit();
        paint();
    }

    void zoomIn() {
        moved = true;
        zoom(1.25, getWidth() / 2, getHeight() / 2);
    }

    void zoomOut() {
        moved = true;
        zoom(0.8, getWidth() / 2, getHeight() / 2);
    }

    private void zoom(double factor, double x, double y) {
        double wanted = Fibers.clamp(camera.targetZoom * factor, 0.5, 1.6);
        camera.zoomAround(wanted / camera.targetZoom, x, y, false);
        paint();
    }

    private void refit() {
        if (!moved) {
            frame();
        }
    }

    /** The whole map in the frame; when it is too long to be read whole, its top, or where the wheel went. */
    void fit() {
        moved = false;
        scrolled = false;
        refit();
    }

    private void frame() {
        double w = getWidth();
        double h = getHeight();
        if (w < 120 || h < 20) {
            return;
        }
        double left = -16;
        double wide = LEAF_X + 570 - left;
        double tall = bottom + 12;
        double zoom = Fibers.clamp(Math.min(w / wide, h / tall), 0.95, 1.15);
        camera.targetZoom = zoom;
        camera.targetCamX = left - Math.max(0, w / zoom - wide) / 2;
        if (scrolled && tall * zoom > h) {
            goTo(camera.targetCamY);
        } else {
            camera.targetCamY = tall * zoom > h ? -6 / zoom : -(h / zoom - tall) / 2;
        }
        // The first frame is where it belongs; a later change glides there.
        if (!settled) {
            snap();
            settled = true;
        }
    }

    private void snap() {
        camera.camX = camera.targetCamX;
        camera.camY = camera.targetCamY;
        camera.zoom = camera.targetZoom;
    }

    @Override
    public void freeze(double seconds) {
        refit();
        reveal();
        snap();
        super.freeze(seconds);
    }

    /** Only for the previews: a real press and click where this is drawn. */
    void clickForPreview(String key) {
        refit();
        snap();
        paint();
        Hit hit = hits.stream().filter(one -> one.key().equals(key)).findFirst().orElseThrow(
                () -> new IllegalStateException("not drawn: " + key));
        javafx.geometry.Point2D at = localToScene((hit.x0() + hit.x1()) / 2, (hit.y0() + hit.y1()) / 2);
        double x = at.getX();
        double y = at.getY();
        for (var type : List.of(javafx.scene.input.MouseEvent.MOUSE_PRESSED,
                javafx.scene.input.MouseEvent.MOUSE_RELEASED, javafx.scene.input.MouseEvent.MOUSE_CLICKED)) {
            fireEvent(new javafx.scene.input.MouseEvent(type, x, y, x, y, MouseButton.PRIMARY, 1, false, false, false,
                    false, true, false, false, true, false, true, null));
        }
    }

    // Placing

    private void place() {
        heads.clear();
        titles.clear();
        folds.clear();
        double y = 0;
        if (view == View.ACCOUNTS) {
            y = title(y, t("people"), KuboCard.LIGHT);
            List<Account> people = new ArrayList<>(all.report().accounts());
            people.sort(java.util.Comparator.comparingInt(Account::uid));
            // The account in use first: it is the one a person looks for.
            people.sort(java.util.Comparator.comparing(account -> !account.name().equals(all.report().login())));
            for (Account account : people) {
                y = account(y, account);
            }
            List<Account> services = new ArrayList<>(all.telling());
            List<Account> silent = all.silent();
            if (open.contains("services")) {
                services.addAll(silent);
            }
            if (!services.isEmpty()) {
                y = title(y + 6, t("services"), KuboCard.LIGHT);
                for (Account account : services) {
                    y = account(y, account);
                }
            }
            if (!silent.isEmpty()) {
                y = fold(y, "services", silent.size() == 1 ? t("1 service without a group")
                        : t("{0} services without a group", silent.size()));
            }
            long system = people.stream().mapToLong(this::systemGroups).sum()
                    + services.stream().mapToLong(this::systemGroups).sum();
            if (system > 0) {
                y = fold(y, "system", system == 1 ? t("1 system group") : t("{0} system groups", system));
            }
        } else {
            for (Group.Kind kind : Memberships.KINDS) {
                boolean system = kind == Group.Kind.SYSTEM;
                List<Group> groups = new ArrayList<>(all.occupied(kind));
                List<Group> empty = all.empty(kind);
                if (system && !open.contains("system")) {
                    int count = groups.size() + empty.size();
                    if (count > 0) {
                        y = fold(y, "system", count == 1 ? t("1 system group") : t("{0} system groups", count));
                    }
                    continue;
                }
                boolean all = open.contains(kind.name());
                for (Group group : empty) {
                    if (all || picked.equals("group:" + group.name())) {
                        groups.add(group);
                    }
                }
                groups.sort(java.util.Comparator.comparing(Group::name));
                if (groups.isEmpty() && empty.isEmpty()) {
                    continue;
                }
                y = title(y + (y == 0 ? 0 : 6), kindWords(kind), colourOf(kind));
                for (Group group : groups) {
                    y = group(y, group);
                }
                if (!empty.isEmpty()) {
                    y = fold(y, kind.name(), empty.size() == 1 ? t("1 empty group")
                            : t("{0} empty groups", empty.size()));
                }
                if (system) {
                    y = fold(y, "system", t("hide the system groups"));
                }
            }
        }
        bottom = y;
    }

    private double title(double y, String words, Color colour) {
        titles.add(new Title(words, colour, y + TITLE / 2));
        return y + TITLE;
    }

    private double fold(double y, String key, String words) {
        folds.add(new Fold(key, words, y + 16));
        return y + 36;
    }

    private double account(double y, Account account) {
        List<Link> links = new ArrayList<>(all.of(account));
        // The system's own groups of an account wait behind a line, like everywhere else.
        links.removeIf(link -> link.kind() == Group.Kind.SYSTEM && !open.contains("system"));
        boolean addable = change && !account.root() && !all.openTo(account).isEmpty();
        return head(y, account, null, links, addable, account.root() ? t("every right")
                : systemGroups(account) > 0 ? t("system groups only") : t("no group"));
    }

    private long systemGroups(Account account) {
        return all.of(account).stream().filter(link -> link.kind() == Group.Kind.SYSTEM).count();
    }

    private double group(double y, Group group) {
        List<Link> links = all.of(group);
        boolean addable = change && group.gid() != 0 && !all.openTo(group).isEmpty()
                && all.report().kindOf(group) != Group.Kind.SYSTEM;
        return head(y, null, group, links, addable, t("nobody"));
    }

    private double head(double y, Account account, Group group, List<Link> links, boolean addable, String empty) {
        int lines = Math.max(1, links.size() + (addable ? 1 : 0));
        double tall = Math.max(HEAD_H, lines * ROW);
        List<Leaf> leaves = new ArrayList<>();
        double first = y + (tall - lines * ROW) / 2 + ROW / 2;
        for (int i = 0; i < links.size(); i++) {
            leaves.add(new Leaf(links.get(i), first + i * ROW));
        }
        if (addable) {
            leaves.add(new Leaf(null, first + links.size() * ROW));
        }
        heads.add(new Head(account, group, y + tall / 2, leaves, empty));
        return y + tall + GAP;
    }

    // Drawing

    static Color colourOf(Group.Kind kind) {
        return switch (kind) {
            case ROOT -> KuboCard.RED;
            case ACCESS -> KuboCard.CYAN;
            case PROJECT, PRIVATE -> KuboCard.GREEN;
            case SYSTEM -> KuboCard.GREY;
        };
    }

    static String kindWords(Group.Kind kind) {
        return switch (kind) {
            case ROOT -> t("as much as root");
            case ACCESS -> t("system access");
            case PROJECT -> t("projects");
            case PRIVATE -> t("accounts' own groups");
            case SYSTEM -> t("the system's own");
        };
    }

    static Glyph.Kind signOf(Group group) {
        return switch (group.name()) {
            case "docker", "lxd" -> Glyph.Kind.BOX;
            case "sudo", "wheel", "admin" -> Glyph.Kind.SHIELD;
            case "adm", "systemd-journal" -> Glyph.Kind.LOG;
            case "www-data" -> Glyph.Kind.GLOBE;
            case "ssl-cert", "shadow" -> Glyph.Kind.KEY;
            case "disk", "kvm", "libvirt" -> Glyph.Kind.SERVER;
            case "staff" -> Glyph.Kind.FOLDER;
            default -> Glyph.Kind.PEOPLE;
        };
    }

    /** What being in a group gives, as one line: the words it has, or what kind of group it is. */
    static String gives(Group group, Group.Kind kind) {
        if (!group.meaning().isEmpty()) {
            return kind == Group.Kind.ROOT && !group.sudoGroup() ? t("{0}, as much as root", t(group.meaning()))
                    : t(group.meaning());
        }
        return kind == Group.Kind.PRIVATE ? t("the group of {0}", group.name())
                : kind == Group.Kind.PROJECT ? t("shares its folders") : "gid " + group.gid();
    }

    private Hit hitAt(double x, double y) {
        // The last drawn lies on top: a verb over its line.
        for (int i = hits.size() - 1; i >= 0; i--) {
            if (hits.get(i).holds(x, y)) {
                return hits.get(i);
            }
        }
        return null;
    }

    private boolean pointed(String key) {
        Hit hit = pointerX < 0 ? null : hitAt(pointerX, pointerY);
        return hit != null && hit.key().equals(key);
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        double dt = lastTime < 0 ? 0.03 : Math.max(0, Math.min(0.1, t - lastTime));
        lastTime = t;
        camera.step(dt);
        double k = Fibers.clamp(camera.zoom, 0.78, 1.15);
        if (Math.abs(k - scale) > 0.01 || nameFont == null) {
            scale = k;
            nameFont = Font.font("Consolas", 12.5 * k);
            smallFont = Font.font("Consolas", 11 * k);
        }
        // Where the pointer is on what was drawn last, before what was drawn is forgotten.
        List<Hit> before = List.copyOf(hits);
        Hit lit = null;
        for (int i = before.size() - 1; i >= 0 && lit == null && pointerX >= 0; i--) {
            if (before.get(i).holds(pointerX, pointerY)) {
                lit = before.get(i);
            }
        }
        String litKey = lit == null ? "" : lit.key();
        hits.clear();

        for (Title title : titles) {
            double y = camera.sy(title.y());
            double x = camera.sx(0);
            write(gc, title.words(), x, y, title.colour(), smallFont, TextAlignment.LEFT);
            double from = x + width(title.words(), smallFont) + 12;
            gc.setStroke(LINE);
            gc.setLineWidth(1);
            gc.strokeLine(from, y, Math.max(from, camera.sx(LEAF_X + 540)), y);
        }
        for (int i = 0; i < heads.size(); i++) {
            drawHead(gc, heads.get(i), t, i * 0.17, litKey);
        }
        for (Fold fold : folds) {
            double x = camera.sx(0);
            double y = camera.sy(fold.y());
            boolean shown = open.contains(fold.key());
            String words = (shown ? "−  " : "+  ") + fold.words();
            boolean hot = litKey.equals("fold:" + fold.key());
            write(gc, words, x, y, hot ? TEXT : MUTED, smallFont, TextAlignment.LEFT);
            hit("fold:" + fold.key(), x - 4, y - 14 * scale, x + width(words, smallFont) + 8, y + 14 * scale,
                    () -> unfold(fold.key()));
        }
        // Where the frame is along a map longer than it.
        double tall = (bottom + 12) * camera.zoom;
        if (tall > h + 4) {
            double size = Math.max(24, h * h / tall);
            double share = Fibers.clamp((camera.camY + 6) * camera.zoom / (tall - h), 0, 1);
            gc.setFill(LINE);
            gc.fillRect(w - 5, share * (h - size), 4, size);
        }
    }

    private void drawHead(GraphicsContext gc, Head head, double t, double offset, String litKey) {
        double z = camera.zoom;
        double x = camera.sx(0);
        double y = camera.sy(head.y());
        double wide = HEAD_W * z;
        double tall = HEAD_H * z;
        String key = head.account() != null ? "account:" + head.account().name() : "group:" + head.group().name();
        Color colour = head.account() != null ? UsersBoard.colour(head.account())
                : colourOf(all.report().kindOf(head.group()));
        boolean on = picked.equals(key);
        boolean hot = litKey.equals(key);

        // Its lines first, under everything.
        double from = x + wide;
        double to = camera.sx(LEAF_X);
        for (Leaf leaf : head.leaves()) {
            double ly = camera.sy(leaf.y());
            if (leaf.link() == null) {
                proposed(gc, from, y, to - 4, ly, KuboCard.CYAN);
                continue;
            }
            Link link = leaf.link();
            Color lane = colourOf(link.kind());
            if (link.state() == Memberships.State.WAITS) {
                proposed(gc, from, y, to - 4, ly, KuboCard.AMBER);
            } else {
                path(gc, from, y, to - 4, ly, lane, link.kind() != Group.Kind.SYSTEM, t, offset);
            }
        }
        if (head.leaves().stream().noneMatch(leaf -> leaf.link() != null)) {
            write(gc, head.empty(), from + 14 * z, y - (head.leaves().isEmpty() ? 0 : 13 * z),
                    head.account() != null && head.account().root() ? KuboCard.RED : QUIET, smallFont,
                    TextAlignment.LEFT);
        }

        // The account or the group.
        gc.setFill(on ? Color.web("#14141d") : WELL);
        gc.fillRoundRect(x, y - tall / 2, wide, tall, 8, 8);
        gc.setStroke(on || hot ? colour : colour.deriveColor(0, 1, 1, 0.55));
        gc.setLineWidth(1);
        gc.strokeRoundRect(x + 0.5, y - tall / 2 + 0.5, wide - 1, tall - 1, 8, 8);
        double mark = 22 * z;
        double textX = x + mark + 20 * z;
        String name;
        String under;
        if (head.account() != null) {
            Account account = head.account();
            gc.setFill(colour.deriveColor(0, 1, 0.25, 1));
            gc.fillRect(x + 10 * z, y - mark / 2, mark, mark);
            gc.setStroke(colour);
            gc.strokeRect(x + 10 * z + 0.5, y - mark / 2 + 0.5, mark - 1, mark - 1);
            write(gc, account.name().substring(0, 1).toUpperCase(Locale.ROOT), x + 10 * z + mark / 2, y, colour,
                    nameFont, TextAlignment.CENTER);
            name = account.name();
            under = account.name().equals(all.report().login()) ? t("you")
                    : all.report().service(account) ? t("service") : "uid " + account.uid();
        } else {
            sign(gc, signOf(head.group()), x + 12 * z, y - 8 * z, 16 * z, colour);
            name = head.group().name();
            int count = all.of(head.group()).size();
            under = count == 0 ? t("nobody") : count == 1 ? t("1 account") : t("{0} accounts", count);
        }
        double room = wide - (textX - x) - 8 * z;
        write(gc, cut(name, nameFont, room), textX, y - 7 * z, TEXT, nameFont, TextAlignment.LEFT);
        write(gc, cut(under, smallFont, room), textX, y + 9 * z, under.equals(t("you")) ? KuboCard.CYAN : MUTED,
                smallFont, TextAlignment.LEFT);
        hit(key, x, y - tall / 2, x + wide, y + tall / 2, () -> {
            if (head.account() != null) {
                hands.pick(head.account());
            } else {
                hands.pick(head.group());
            }
        });

        for (Leaf leaf : head.leaves()) {
            if (leaf.link() == null) {
                drawAdd(gc, head, leaf, litKey);
            } else {
                drawLink(gc, leaf, litKey);
            }
        }
    }

    /** The way to add one more: a button, always there. */
    private void drawAdd(GraphicsContext gc, Head head, Leaf leaf, String litKey) {
        double x = camera.sx(LEAF_X);
        double y = camera.sy(leaf.y());
        String key = "add:" + (head.account() != null ? head.account().name() : head.group().name());
        String words = head.account() != null ? t("+ add to a group") : t("+ add an account");
        double wide = width(words, smallFont) + 22;
        double tall = 26 * scale;
        boolean hot = litKey.equals(key);
        gc.setGlobalAlpha(busy ? 0.4 : 1);
        gc.setFill(hot ? KuboCard.CYAN.deriveColor(0, 1, 1, 0.16) : WELL);
        gc.fillRoundRect(x, y - tall / 2, wide, tall, 6, 6);
        gc.setStroke(KuboCard.CYAN.deriveColor(0, 1, 1, hot ? 1 : 0.7));
        gc.setLineDashes(3, 3);
        gc.setLineWidth(1);
        gc.strokeRoundRect(x + 0.5, y - tall / 2 + 0.5, wide - 1, tall - 1, 6, 6);
        gc.setLineDashes();
        write(gc, words, x + 11, y, KuboCard.CYAN, smallFont, TextAlignment.LEFT);
        gc.setGlobalAlpha(1);
        if (!busy) {
            hit(key, x, y - tall / 2, x + wide, y + tall / 2, () -> {
                if (head.account() != null) {
                    hands.addTo(head.account());
                } else {
                    hands.addTo(head.group());
                }
            });
        }
    }

    /** One link: the other end, what it gives or the state it is in, and what can be done, written. */
    private void drawLink(GraphicsContext gc, Leaf leaf, String litKey) {
        Link link = leaf.link();
        double z = camera.zoom;
        double x = camera.sx(LEAF_X);
        double y = camera.sy(leaf.y());
        boolean toGroup = view == View.ACCOUNTS;
        Color colour = toGroup ? colourOf(link.kind()) : UsersBoard.colour(link.account());
        String name = toGroup ? link.group().name() : link.account().name();
        String lineKey = "link:" + link.account().name() + "/" + link.group().name();
        boolean dashed = link.state() == Memberships.State.WAITS || link.state() == Memberships.State.LINGERING;

        double tall = 26 * scale;
        double wide = Math.min(170 * Math.max(1, z), width(name, nameFont) + 38 * scale);
        boolean hot = litKey.equals(lineKey);
        gc.setFill(WELL);
        gc.fillRoundRect(x, y - tall / 2, wide, tall, 6, 6);
        gc.setStroke(colour.deriveColor(0, 1, 1, hot ? 1 : 0.7));
        gc.setLineWidth(1);
        if (dashed) {
            gc.setLineDashes(3, 3);
        }
        gc.strokeRoundRect(x + 0.5, y - tall / 2 + 0.5, wide - 1, tall - 1, 6, 6);
        gc.setLineDashes();
        sign(gc, toGroup ? signOf(link.group()) : Glyph.Kind.USER, x + 8 * scale, y - 6 * scale, 12 * scale, colour);
        write(gc, cut(name, nameFont, wide - 34 * scale), x + 26 * scale, y, TEXT, nameFont, TextAlignment.LEFT);
        hit(lineKey, x, y - tall / 2, x + wide, y + tall / 2, () -> {
            if (toGroup) {
                hands.pick(link.group());
            } else {
                hands.pick(link.account());
            }
        });

        // What it gives, or the one thing to know about this link.
        String words = switch (link.state()) {
            case WAITS -> t("at its next sign in");
            case LINGERING -> t("left, still in its session");
            case PRIMARY -> toGroup ? gives(link.group(), link.kind()) : "";
            case MEMBER -> toGroup ? gives(link.group(), link.kind()) : "";
        };
        Color wordsColour = link.state() == Memberships.State.WAITS || link.state() == Memberships.State.LINGERING
                ? KuboCard.AMBER : link.kind() == Group.Kind.ROOT && toGroup ? KuboCard.RED : MUTED;
        double end = x + wide + 12 * scale;
        String locked = locked(link);
        double needed = !change ? 0 : locked != null ? width(locked, smallFont) + 17 * scale : verbsWidth(link, toGroup);
        String shown = cut(words, smallFont, Math.max(0, getWidth() - 12 - end - needed - 22 * scale));
        write(gc, shown, end, y, wordsColour, smallFont, TextAlignment.LEFT);
        end += shown.isEmpty() ? 0 : width(shown, smallFont) + 22 * scale;

        // What can be done about it, in words.
        if (!change) {
            return;
        }
        if (locked != null) {
            sign(gc, Glyph.Kind.LOCK, end, y - 6 * scale, 12 * scale, QUIET);
            write(gc, locked, end + 17 * scale, y, QUIET, smallFont, TextAlignment.LEFT);
            return;
        }
        if (restrictable(link)) {
            end = verb(gc, lineKey + "/restrict", t("restrict"), KuboCard.AMBER, end, y, litKey,
                    () -> hands.restrict(link.account()));
        }
        if (shares(link, toGroup)) {
            end = verb(gc, lineKey + "/folder", t("folder"), KuboCard.CYAN, end, y, litKey,
                    () -> hands.folder(link.group()));
        }
        verb(gc, lineKey + "/remove", removeWords(link), KuboCard.RED, end, y, litKey, () -> hands.remove(link));
    }

    private static boolean restrictable(Link link) {
        return link.group().sudoGroup() && link.state() != Memberships.State.LINGERING;
    }

    private static boolean shares(Link link, boolean toGroup) {
        return link.kind() == Group.Kind.PROJECT && toGroup && link.state() != Memberships.State.LINGERING;
    }

    private static String removeWords(Link link) {
        return link.state() == Memberships.State.LINGERING ? t("end its sessions") : t("remove");
    }

    private double verbsWidth(Link link, boolean toGroup) {
        return width(removeWords(link), smallFont)
                + (restrictable(link) ? width(t("restrict"), smallFont) + 18 * scale : 0)
                + (shares(link, toGroup) ? width(t("folder"), smallFont) + 18 * scale : 0);
    }

    /** Why a link stays, in two words, or null when it can be taken away. */
    private String locked(Link link) {
        if (link.state() == Memberships.State.PRIMARY) {
            return t("its primary group");
        }
        if (link.state() == Memberships.State.LINGERING) {
            return Lockout.endingAll(all.report(), link.account()) == null ? null : t("until you sign in again");
        }
        return Lockout.leaving(all.report(), link.account(), link.group().name()) == null ? null : t("your own sudo");
    }

    /** A word that does something, underlined like every button of the app; returns where the next one starts. */
    private double verb(GraphicsContext gc, String key, String words, Color colour, double x, double y, String litKey,
                        Runnable act) {
        boolean hot = litKey.equals(key) && !busy;
        double wide = width(words, smallFont);
        gc.setGlobalAlpha(busy ? 0.35 : 1);
        write(gc, words, x, y, hot ? colour : MUTED, smallFont, TextAlignment.LEFT);
        gc.setStroke(hot ? colour : LINE);
        gc.setLineWidth(1);
        gc.strokeLine(x, y + 10 * scale, x + wide, y + 10 * scale);
        gc.setGlobalAlpha(1);
        if (!busy) {
            hit(key, x - 4, y - 13 * scale, x + wide + 4, y + 13 * scale, act);
        }
        return x + wide + 18 * scale;
    }

    private void hit(String key, double x0, double y0, double x1, double y1, Runnable act) {
        if (hands != null) {
            hits.add(new Hit(key, x0, y0, x1, y1, act));
        }
    }

    private static void write(GraphicsContext gc, String words, double x, double y, Color colour, Font font,
                              TextAlignment align) {
        gc.setFont(font);
        gc.setFill(colour);
        gc.setTextAlign(align);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(words, x, y);
        gc.setTextAlign(TextAlignment.LEFT);
    }

    private static String cut(String words, Font font, double room) {
        if (width(words, font) <= room) {
            return words;
        }
        if (room < 24) {
            return "";
        }
        String cut = words;
        while (cut.length() > 1 && width(cut + "…", font) > room) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }
}
