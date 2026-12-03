package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.model.users.Account;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The SSH door, drawn: every account that can sign in, with a line for its keys and a line for its password,
 * each going through sshd or stopped by it. Shown with the settings a change would leave, so turning passwords
 * off draws at once who is left outside, this session's own account among them.
 */
final class SshDoor extends Flow {

    private static final int MOST = 6;
    private static final double ROW = 30;
    private static final Color KEY = KuboCard.VIOLET;
    private static final Color PASSWORD = KuboCard.AMBER;

    private final UsersReport report;
    private boolean passwords;
    private String rootLogin;
    private boolean proposed;

    SshDoor(UsersReport report) {
        super(heightFor(report));
        this.report = report;
        this.passwords = report.sshd().passwordsAccepted();
        this.rootLogin = report.sshd().rootLogin();
    }

    private static double heightFor(UsersReport report) {
        long lanes = Math.min(MOST, report.accounts().stream().filter(Account::canSignIn).count());
        return Math.max(130, 34 + lanes * ROW);
    }

    /** The door as a change would leave it. */
    void show(boolean passwords, String rootLogin) {
        this.passwords = passwords;
        this.rootLogin = rootLogin == null ? "" : rootLogin.toLowerCase(Locale.ROOT);
        this.proposed = passwords != report.sshd().passwordsAccepted()
                || !this.rootLogin.equalsIgnoreCase(report.sshd().rootLogin());
        paint();
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        List<Account> accounts = new ArrayList<>(report.accounts().stream().filter(Account::canSignIn).toList());
        accounts.sort(Comparator.comparing((Account account) -> !account.root())
                .thenComparing(account -> !account.name().equals(report.login())));
        double wallX = w * 0.56;
        double boxX = w - 128;
        double top = 24;
        double rowsBottom = top + Math.min(MOST, accounts.size()) * ROW;
        double mid = (top + rowsBottom) / 2 - 4;

        int row = 0;
        for (Account account : accounts) {
            if (row >= MOST) {
                break;
            }
            double y = top + 10 + row * ROW;
            boolean you = account.name().equals(report.login());
            boolean root = account.root();
            String rule = rootLogin.toLowerCase(Locale.ROOT);
            boolean keyOpen = !root || !rule.equals("no");
            boolean passwordOpen = passwords && (!root || rule.equals("yes"));
            boolean hasKey = !account.keys().isEmpty();
            boolean keyUnknown = !account.keysReadable();
            boolean hasPassword = account.password() == Account.Password.SET
                    || account.password() == Account.Password.EMPTY;
            boolean passwordUnknown = account.password() == Account.Password.UNKNOWN;
            boolean getsIn = hasKey && keyOpen || hasPassword && passwordOpen;

            text(gc, fit(account.name(), 92, 6.4), 18, y, getsIn ? TEXT : KuboCard.RED);
            lane(gc, y - 5, wallX, boxX, mid, Glyph.Kind.KEY, KEY, hasKey, keyUnknown, keyOpen, t, row * 0.2);
            lane(gc, y + 6, wallX, boxX, mid, Glyph.Kind.LOCK, PASSWORD, hasPassword, passwordUnknown,
                    passwordOpen, t, row * 0.2 + 0.4);
            if (you) {
                double x = 18 + Math.min(account.name().length(), 14) * 6.4 + 8;
                gc.setFill(WELL);
                gc.fillRoundRect(x - 4, y - 9, 26 + (getsIn ? t("you") : t("you: cut")).length() * 6.4, 18, 9, 9);
                tag(gc, x, y, getsIn ? KuboCard.CYAN : KuboCard.RED, Glyph.Kind.LAPTOP, getsIn ? t("you") : t("you: cut"));
            }
            row++;
        }
        int hidden = accounts.size() - MOST;
        if (hidden > 0) {
            text(gc, t("+{0} accounts", hidden), 18, h - 10, QUIET);
        }

        Color wallColour = passwords ? PASSWORD : KuboCard.GREEN;
        wall(gc, wallX, top - 4, rowsBottom + 4, wallColour, Glyph.Kind.LOCK, proposed);
        text(gc, passwords ? t("keys and passwords") : t("keys only"), wallX + 14, top - 12, wallColour);
        String port = report.sshd().port().isEmpty() ? "22" : report.sshd().port();
        box(gc, boxX, mid - 22, 110, 44, KuboCard.CYAN, "ssh :" + port, t("this server"));
    }

    /**
     * One way in for one account: its sign at the start, the line to sshd, and through it or stopped.
     *
     * @param has     the account has this way in at all
     * @param unknown whether it has one could not be read
     */
    private static void lane(GraphicsContext gc, double y, double wallX, double boxX, double mid, Glyph.Kind sign,
                             Color colour, boolean has, boolean unknown, boolean open, double t, double offset) {
        double startX = 122;
        if (!has && !unknown) {
            return;
        }
        sign(gc, sign, startX - 14, y - 5, 10, unknown ? QUIET : colour);
        if (unknown) {
            proposed(gc, startX, y, wallX - 10, y, QUIET);
            text(gc, "?", wallX - 26, y - 1, QUIET);
            return;
        }
        path(gc, startX, y, wallX, y, colour, open, t, offset);
        if (open) {
            path(gc, wallX, y, boxX, mid, colour, true, t, offset + 0.5);
        } else {
            stop(gc, wallX - 12, y, KuboCard.RED);
        }
    }
}
