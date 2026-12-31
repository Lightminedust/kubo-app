package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.users.Account;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.look.Worn;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Consumer;

/** A password for an account, typed twice. */
final class PasswordCard extends Sheet {

    private final Twice twice = new Twice(this::ready);

    /**
     * @param onLock keeps the one it has from working, or makes it work again; null when that may not be
     * @param onSet  given the password, which it wipes
     */
    PasswordCard(UsersReport report, Account account, Runnable onLock, Runnable onClose, Consumer<char[]> onSet) {
        super(t("a password for {0}", account.name()), onClose);
        RouteStrip route = new RouteStrip();
        route(route, Person.of(report, account));
        pin(route);
        section(t("password"), twice);
        if (onLock != null) {
            secondary(account.password() == Account.Password.LOCKED ? t("unlock the one it has") : t("lock the one it has"), onLock);
        }
        primary(t("set it"), () -> {
            char[] typed = twice.take();
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("setting the password of {0}", account.name()));
            onSet.accept(typed);
        });
        twice.onEnter(() -> {
            if (!primaryButton().isDisabled()) {
                primaryButton().fire();
            }
        });
        ready();
        twice.focus();
    }

    /** What it will open: the door, or only root where ssh takes no password. */
    private static void route(RouteStrip route, Person one) {
        UsersReport report = one.report();
        boolean refused = report.sshd().readable() && (!report.sshd().passwordsAccepted() || one.account().root() && !report.sshd()
                .rootPassword());
        RouteStrip.Stop typed = RouteStrip.password(t("password"));
        if (refused && one.account().sudo()) {
            route.show(List.of(Routes.who(one), typed, RouteStrip.root(t("with sudo"))));
            return;
        }
        List<RouteStrip.Stop> all = List.of(Routes.earth(report, one.name()), typed, refused ? RouteStrip.gate(FineSigns.FAULT, t(
                "ssh refuses it")) : Routes.gate(report), Routes.who(one), Routes.to(one));
        if (refused) {
            route.show(all, 2);
        } else {
            route.show(all);
        }
    }

    void failed(String trouble) {
        say(Tone.PROBLEM, trouble);
        ready();
    }

    private void ready() {
        if (primaryButton() != null) {
            primaryButton().setDisable(!twice.good());
        }
    }

    /** A password and the same one again, with how strong it is under them. */
    static final class Twice extends VBox {
        private final Field first = Field.password(null, t("password"));
        private final Field again = Field.password(null, Words.context("password", "the same again"));
        private final Region[] bars = new Region[4];

        Twice(Runnable onChange) {
            super(8);
            HBox fields = new HBox(24, first, again);
            HBox.setHgrow(first, Priority.ALWAYS);
            HBox.setHgrow(again, Priority.ALWAYS);
            HBox meter = new HBox(4);
            for (int i = 0; i < bars.length; i++) {
                bars[i] = new Region();
                bars[i].setMinHeight(3);
                bars[i].setMaxHeight(3);
                HBox.setHgrow(bars[i], Priority.ALWAYS);
                meter.getChildren().add(bars[i]);
            }
            getChildren().addAll(fields, meter);
            for (Field field : List.of(first, again)) {
                field.input().textProperty().addListener((observable, before, now) -> {
                    draw();
                    onChange.run();
                });
            }
            draw();
        }

        void onEnter(Runnable act) {
            for (Field field : List.of(first, again)) {
                field.input().setOnKeyPressed(event -> {
                    if (event.getCode() == KeyCode.ENTER) {
                        act.run();
                        event.consume();
                    }
                });
            }
        }

        void focus() {
            first.input().requestFocus();
        }

        boolean good() {
            return !first.text().isEmpty() && first.text().equals(again.text()) && !first.text().contains("\n");
        }

        /** The password, no longer in the fields. */
        char[] take() {
            char[] typed = first.text().toCharArray();
            first.input().clear();
            again.input().clear();
            return typed;
        }

        private void draw() {
            String password = first.text();
            again.say(!again.text().isEmpty() && !password.equals(again.text()) ? t("not the same") : "", false);
            int score = score(password);
            first.say(password.isEmpty() || score > 1 ? "" : t("easy to guess"), false);
            String colour = score <= 1 ? "#ff5a78" : score == 2 ? "#ffb347" : "#35e0a1";
            for (int i = 0; i < bars.length; i++) {
                Worn.style(bars[i], "-fx-background-color: " + (i < score && !password.isEmpty() ? colour : "#1a1a24") + ";");
            }
        }

        /** Long and varied is strong: from 0 to 4. */
        static int score(String password) {
            int kinds = (password.matches(".*[a-z].*") ? 1 : 0) + (password.matches(".*[A-Z].*") ? 1 : 0)
                    + (password.matches(".*[0-9].*") ? 1 : 0) + (password.matches(".*[^A-Za-z0-9].*") ? 1 : 0);
            return Math.max(1, (password.length() >= 8 ? 1 : 0) + (password.length() >= 14 ? 1 : 0) + (kinds >= 3 ? 1 : 0)
                    + (password.length() >= 20 || password.length() >= 12 && kinds == 4 ? 1 : 0));
        }
    }
}
