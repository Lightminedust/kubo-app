package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.model.users.Account;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.Standing;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

import java.util.Locale;

/**
 * The key on its way, drawn the way the port card draws a port: this PC on the left, with where the private half
 * stays written over it; the key going out; the SSH door; and the account, with its keys before and after. When the
 * sign in it makes would not get through, the line stops on a cross and one word says why.
 */
final class KeyRoute extends Flow {

    private static final Color KEY = KuboCard.VIOLET;

    private final Account account;
    private final SshdSettings sshd;
    private final Standing standing;
    private boolean ready;
    private boolean held;
    private boolean kept;
    private String where = "";

    KeyRoute(Account account, SshdSettings sshd, Standing standing) {
        super(150);
        this.account = account;
        this.sshd = sshd == null ? SshdSettings.UNKNOWN : sshd;
        this.standing = standing == null ? Standing.UNKNOWN : standing;
    }

    /**
     * @param ready true when there is a key to send
     * @param held  true when the account has this very key already
     * @param kept  true when Kubo keeps the private half; false for a folder, or a key that exists
     * @param where the folder of the private half, empty when Kubo keeps it or it exists already
     */
    void show(boolean ready, boolean held, boolean kept, String where) {
        this.ready = ready;
        this.held = held;
        this.kept = kept;
        this.where = where == null ? "" : where;
        paint();
    }

    /** Why the sign in this key makes would be refused, in a word or two, or empty when it gets in. */
    String refusal() {
        String root = sshd.rootLogin().toLowerCase(Locale.ROOT);
        if (sshd.readable() && !sshd.keys()) {
            return t("ssh refuses keys");
        }
        if (account.root() && sshd.readable() && root.equals("no")) {
            return t("root kept out");
        }
        if (!account.canSignIn()) {
            return t("no shell");
        }
        if (standing.expiry() == Standing.Expiry.EXPIRED) {
            return t("expired");
        }
        return "";
    }

    /** True when the refusal is the door's, not the account's. */
    private boolean atTheDoor() {
        String root = sshd.rootLogin().toLowerCase(Locale.ROOT);
        return sshd.readable() && (!sshd.keys() || account.root() && root.equals("no"));
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        double wallX = w * 0.52;
        double boxX = w - 118;
        double mid = h / 2;
        String refusal = refusal();
        boolean getsIn = ready && !held && refusal.isEmpty();
        Color lane = !ready ? QUIET : held ? KuboCard.AMBER : refusal.isEmpty() ? KEY : KuboCard.RED;

        // This PC, and where the private half stays.
        source(gc, Glyph.Kind.LAPTOP, 18, mid, ready ? KuboCard.LIGHT : QUIET, t("this PC"));
        if (ready && (kept || !where.isEmpty())) {
            String said = kept ? "kubo" : shortPath(where);
            tag(gc, 22, mid - 32, kept ? KuboCard.GREEN : KuboCard.LIGHT, kept ? Glyph.Kind.LOCK : Glyph.Kind.FOLDER,
                    fit(said, wallX - 80, 6.4));
        }

        // The key going out, and through the door or stopped.
        path(gc, 140, mid, wallX, mid, lane, ready && !held && (refusal.isEmpty() || !atTheDoor()), t, 0);
        if (ready && !refusal.isEmpty() && atTheDoor()) {
            stop(gc, wallX - 12, mid, KuboCard.RED);
            words(gc, refusal, wallX - 22, mid + 18, KuboCard.RED, TextAlignment.RIGHT);
        } else if (ready && !refusal.isEmpty()) {
            path(gc, wallX, mid, boxX - 14, mid, lane, true, t, 0.5);
            stop(gc, boxX - 12, mid, KuboCard.RED);
        } else {
            path(gc, wallX, mid, boxX, mid, lane, getsIn, t, 0.5);
        }

        // The door.
        Color door = !sshd.readable() ? QUIET : !sshd.keys() ? KuboCard.RED : KuboCard.GREEN;
        wall(gc, wallX, 18, h - 18, door, Glyph.Kind.LOCK, !sshd.readable());
        String port = sshd.port().isEmpty() ? "22" : sshd.port();
        words(gc, "ssh :" + port, wallX + 12, h - 22, door, TextAlignment.LEFT);

        // The account and its keys.
        int now = account.keys().size();
        String keys = !account.keysReadable() ? t("keys closed")
                : ready && !held ? now + "  →  " + (now + 1 == 1 ? t("1 key") : t("{0} keys", now + 1))
                : now == 1 ? t("1 key") : t("{0} keys", now);
        Color boxColour = !ready ? QUIET : held ? KuboCard.AMBER : getsIn ? KuboCard.GREEN
                : refusal.isEmpty() ? QUIET : KuboCard.RED;
        box(gc, boxX, mid - 24, 100, 48, boxColour, account.name(), keys);
        if (held && ready) {
            tag(gc, boxX + 4, mid - 38, KuboCard.AMBER, Glyph.Kind.KEY, t("already there"));
        } else if (ready && !refusal.isEmpty() && !atTheDoor()) {
            tag(gc, boxX + 4, mid - 38, KuboCard.RED, Glyph.Kind.CROSS, refusal);
        }
    }

    /** A folder as the user reads it: their home folder as ~. */
    private static String shortPath(String path) {
        String home = System.getProperty("user.home");
        return path.toLowerCase(Locale.ROOT).startsWith(home.toLowerCase(Locale.ROOT))
                ? "~" + path.substring(home.length()) : path;
    }

    private static void words(GraphicsContext gc, String words, double x, double y, Color colour,
                              TextAlignment align) {
        gc.setFont(SMALL);
        gc.setFill(colour);
        gc.setTextAlign(align);
        gc.setTextBaseline(javafx.geometry.VPos.CENTER);
        gc.fillText(words, x, y);
        gc.setTextAlign(TextAlignment.LEFT);
    }
}
