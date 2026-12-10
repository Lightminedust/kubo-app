package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.model.users.Account;
import com.kubo.model.users.Login;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Who can sign in, drawn: on the left the ways in, a key, a password, and everybody who tried and failed; in the
 * middle the SSH door, with what it accepts; on the right every account that signs in. A way in reaches an account
 * through the door when the door accepts it and the account has one, and is stopped on a cross where either is
 * missing. The failed attempts of the last day hit the door and stop there.
 *
 * <p>A click on an account picks it, for its keys under the drawing.
 */
final class SignInMap extends Flow {

    private static final int MOST = 6;
    private static final double ROW = 30;
    private static final double TOP = 34;
    private static final Color KEY = KuboCard.VIOLET;
    private static final Color PASSWORD = KuboCard.AMBER;

    private record Hit(double y, String account) {
    }

    private UsersReport report = UsersReport.EMPTY;
    private String chosen;
    private Consumer<String> onPick = name -> { };
    private final List<Hit> hits = new ArrayList<>();
    private double pointerY = -1;

    SignInMap() {
        super(TOP + 3 * ROW + 10);
        setOnMouseMoved(event -> {
            pointerY = event.getY();
            setCursor(accountAt(pointerY) == null ? Cursor.DEFAULT : Cursor.HAND);
            paint();
        });
        setOnMouseExited(event -> {
            pointerY = -1;
            setCursor(Cursor.DEFAULT);
            paint();
        });
        setOnMouseClicked(event -> {
            String name = accountAt(event.getY());
            if (name != null) {
                onPick.accept(name);
            }
        });
    }

    void setOnPick(Consumer<String> onPick) {
        this.onPick = onPick == null ? name -> { } : onPick;
    }

    void show(UsersReport report, String chosen) {
        this.report = report == null ? UsersReport.EMPTY : report;
        this.chosen = chosen;
        double height = TOP + Math.max(3, Math.min(MOST, accounts().size()) + 0.0) * ROW + 10;
        if (getPrefHeight() != height) {
            setMinHeight(height);
            setPrefHeight(height);
            requestLayout();
        }
        paint();
    }

    private List<Account> accounts() {
        List<Account> accounts = new ArrayList<>(report.accounts().stream().filter(Account::canSignIn).toList());
        accounts.sort(Comparator.comparing((Account account) -> !account.name().equals(report.login()))
                .thenComparing(account -> !account.root()));
        return accounts.size() > MOST ? accounts.subList(0, MOST) : accounts;
    }

    private String accountAt(double y) {
        for (Hit hit : List.copyOf(hits)) {
            if (Math.abs(y - hit.y()) <= ROW / 2) {
                return hit.account();
            }
        }
        return null;
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        hits.clear();
        List<Account> accounts = accounts();
        if (accounts.isEmpty()) {
            return;
        }
        boolean known = report.sshd().readable();
        boolean passwords = report.sshd().passwordsAccepted();
        String rootRule = report.sshd().rootLogin().toLowerCase(Locale.ROOT);
        double doorX = Math.max(190, w * 0.36);
        double accountX = doorX + 56;
        int rows = Math.max(3, accounts.size());
        double firstY = TOP + ROW / 2;
        double sourceGap = (rows - 1) * ROW / 2;

        // The ways in, on the left: the failed attempts on top, then a key, then a password.
        double failY = firstY;
        double keyY = firstY + sourceGap;
        double passwordY = firstY + 2 * sourceGap;
        if (rows == 3) {
            keyY = firstY + ROW;
            passwordY = firstY + 2 * ROW;
        }

        // Account rows and the lanes into them.
        Map<String, Double> rowOf = new HashMap<>();
        for (int i = 0; i < accounts.size(); i++) {
            rowOf.put(accounts.get(i).name(), firstY + i * ROW);
        }
        int lane = 0;
        for (Account account : accounts) {
            double y = rowOf.get(account.name());
            boolean root = account.root();
            boolean keysAllowed = !root || !rootRule.equals("no");
            boolean passwordAllowed = passwords && (!root || rootRule.equals("yes"));
            boolean hasKey = !account.keys().isEmpty();
            boolean hasPassword = account.password() == Account.Password.SET
                    || account.password() == Account.Password.EMPTY;

            // The key's way to it.
            if (!known || !account.keysReadable()) {
                proposed(gc, 40 + 52, keyY, accountX - 10, y - 3, QUIET);
            } else if (!keysAllowed) {
                path(gc, 40 + 52, keyY, doorX - 10, y - 3, KEY.deriveColor(0, 1, 0.6, 1), false, t, 0);
                stop(gc, doorX - 10, y - 3, KuboCard.RED);
            } else if (!hasKey) {
                path(gc, 40 + 52, keyY, accountX - 14, y - 3, QUIET, false, t, 0);
                stop(gc, accountX - 14, y - 3, KuboCard.RED);
            } else {
                path(gc, 40 + 52, keyY, accountX - 8, y - 3, KEY, true, t, lane * 0.23);
            }
            // The password's.
            if (known && passwords && hasPassword) {
                if (passwordAllowed) {
                    path(gc, 40 + 92, passwordY, accountX - 8, y + 4, account.password() == Account.Password.EMPTY
                            ? KuboCard.RED : PASSWORD, true, t, lane * 0.23 + 0.5);
                } else {
                    path(gc, 40 + 92, passwordY, doorX - 10, y + 4, PASSWORD.deriveColor(0, 1, 0.6, 1), false, t, 0);
                    stop(gc, doorX - 10, y + 4, KuboCard.RED);
                }
            }
            lane++;
        }
        // Passwords refused at the door, once.
        if (known && !passwords) {
            path(gc, 40 + 92, passwordY, doorX - 10, passwordY, QUIET, false, t, 0);
            stop(gc, doorX - 10, passwordY, KuboCard.RED);
        }

        // Everybody who tried and failed in the last day, stopped at the door.
        long failed = report.failuresRead()
                ? report.failuresSince(report.now().minus(java.time.Duration.ofDays(1))) : -1;
        if (failed > 0) {
            int dots = (int) Math.min(5, 1 + Math.round(Math.log10(failed + 1)));
            for (int i = 0; i < dots; i++) {
                double k = ((t * 0.5 + i / (double) dots) % 1 + 1) % 1;
                double x = 24 + k * (doorX - 34);
                double y = failY + Math.sin((k + i) * 9) * 3;
                double back = Math.max(0, k - 0.06);
                gc.setGlobalAlpha(Math.min(1, (1 - k) * 4));
                spark(gc, 24 + back * (doorX - 34), failY + Math.sin((back + i) * 9) * 3, x, y, KuboCard.RED);
                gc.setGlobalAlpha(1);
            }
            gc.setStroke(KuboCard.RED.deriveColor(0, 1, 1, 0.2));
            gc.setLineWidth(1);
            gc.strokeLine(24, failY, doorX - 10, failY);
            stop(gc, doorX - 10, failY, KuboCard.RED);
        }
        // What the words say, over the lines.
        String failWords = failed < 0 ? t("failures need root") : t("{0} failed in 24 h", failed);
        label(gc, failWords, 14, failY - 9, failed > 0 ? KuboCard.RED : QUIET);
        String from = topSource();
        if (failed > 0 && !from.isEmpty()) {
            label(gc, from, 14, failY + 9, QUIET);
        }
        sign(gc, Glyph.Kind.KEY, 14, keyY - 7, 14, KEY);
        label(gc, t("key"), 34, keyY, MUTED);
        sign(gc, Glyph.Kind.LOCK, 14, passwordY - 7, 14, known && passwords ? PASSWORD : QUIET);
        label(gc, t("password"), 34, passwordY, known && passwords ? MUTED : QUIET);

        // The door.
        Color doorColour = !known ? QUIET : passwords ? PASSWORD : KuboCard.GREEN;
        double bottom = firstY + (rows - 1) * ROW + 12;
        wall(gc, doorX, TOP - 6, bottom, doorColour, Glyph.Kind.LOCK, !known);
        String port = report.sshd().port().isEmpty() ? "22" : report.sshd().port();
        String says = !known ? t("needs root") : passwords ? t("keys and passwords") : t("keys only");
        text(gc, "ssh :" + port, doorX + 14, TOP - 18, TEXT);
        text(gc, says, doorX + 14 + (6 + port.length()) * 6.4 + 8, TOP - 18, doorColour);

        // The accounts.
        for (Account account : accounts) {
            double y = rowOf.get(account.name());
            hits.add(new Hit(y, account.name()));
            boolean picked = account.name().equals(chosen);
            boolean pointed = pointerY >= 0 && Math.abs(pointerY - y) <= ROW / 2;
            if (picked || pointed) {
                gc.setFill(Color.web("#d8d8e2", picked ? 0.06 : 0.035));
                gc.fillRoundRect(accountX - 6, y - ROW / 2 + 2, w - accountX, ROW - 4, 8, 8);
            }
            if (picked) {
                gc.setFill(UsersBoard.colour(account));
                gc.fillRect(accountX - 6, y - ROW / 2 + 5, 2, ROW - 10);
            }
            Color colour = UsersBoard.colour(account);
            String initial = account.name().substring(0, 1).toUpperCase(Locale.ROOT);
            gc.setStroke(colour);
            gc.setLineWidth(1);
            gc.strokeRoundRect(accountX + 2.5, y - 8.5, 15, 17, 5, 5);
            label(gc, initial, accountX + 6.5, y, colour);
            double x = accountX + 26;
            String name = fit(account.name(), 120, 6.4);
            label(gc, name, x, y, picked ? TEXT : Color.web("#d8d8e2"));
            x += name.length() * 6.4 + 10;
            if (account.name().equals(report.login())) {
                tag(gc, x + 4, y, KuboCard.CYAN, Glyph.Kind.LAPTOP, t("you"));
                x += 22 + t("you").length() * 6.4 + 10;
            }
            // Its last sign in on the right first: what goes between stops short of it.
            Instant last = Account.lastOf(account.name(), report.logins());
            String when = last == null ? t("no sign in") : UsersBoard.ago(java.time.Duration.between(last,
                    report.now()));
            aligned(gc, when, w - 8, y, last == null ? QUIET : MUTED, TextAlignment.RIGHT);
            double room = w - 8 - width(when, SMALL) - 14;
            boolean free = report.standing(account.name()).sudo() == com.kubo.model.users.Standing.Sudo.FREE_ALL;
            String role = account.root() ? "root" : free ? t("sudo, no password") : account.sudo() ? "sudo" : "";
            if (!role.isEmpty() && x + width(role, SMALL) <= room) {
                label(gc, role, x, y, account.root() || free ? KuboCard.RED : KuboCard.AMBER);
                x += width(role, SMALL) + 10;
            }
            if (account.password() == Account.Password.EMPTY && x + width(t("no password"), SMALL) <= room) {
                label(gc, t("no password"), x, y, KuboCard.RED);
                x += width(t("no password"), SMALL) + 10;
            }
            // Its keys, as many signs as it has, up to three, where there is room for them.
            if (!account.keysReadable()) {
                if (x + width(t("keys closed"), SMALL) <= room) {
                    label(gc, t("keys closed"), x, y, QUIET);
                }
            } else if (account.keys().isEmpty()) {
                if (x + width(t("no key"), SMALL) <= room) {
                    label(gc, t("no key"), x, y, QUIET);
                }
            } else {
                int signs = Math.min(3, account.keys().size());
                if (x + signs * 13 + 20 <= room) {
                    for (int i = 0; i < signs; i++) {
                        sign(gc, Glyph.Kind.KEY, x + i * 13, y - 6, 12, KEY);
                    }
                    if (account.keys().size() > signs) {
                        label(gc, "+" + (account.keys().size() - signs), x + signs * 13 + 2, y, KEY);
                    }
                }
            }
        }
        int hidden = (int) report.accounts().stream().filter(Account::canSignIn).count() - accounts.size();
        if (hidden > 0) {
            label(gc, t("+{0}", hidden), accountX + 26, h - 6, QUIET);
        }
    }

    /** Where most of the failed attempts came from, and how many: the one to ban first. */
    private String topSource() {
        Map<String, Integer> counts = new HashMap<>();
        Instant since = report.now().minus(java.time.Duration.ofDays(1));
        for (Login login : report.failures()) {
            if (!login.from().isEmpty() && !login.at().isBefore(since)) {
                counts.merge(login.from(), 1, Integer::sum);
            }
        }
        return counts.entrySet().stream().max(Map.Entry.comparingByValue())
                .filter(entry -> entry.getValue() > 1)
                .map(entry -> fit(entry.getKey(), 120, 6.4) + "  ×" + entry.getValue()).orElse("");
    }

    private static void label(GraphicsContext gc, String words, double x, double y, Color colour) {
        text(gc, words, x, y, colour);
    }

    private static void aligned(GraphicsContext gc, String words, double x, double y, Color colour,
                                TextAlignment align) {
        gc.setFont(SMALL);
        gc.setFill(colour);
        gc.setTextAlign(align);
        gc.setTextBaseline(javafx.geometry.VPos.CENTER);
        gc.fillText(words, x, y);
        gc.setTextAlign(TextAlignment.LEFT);
    }

    /** Only for the previews. */
    void pointForPreview(double y) {
        pointerY = y;
        paint();
    }
}
