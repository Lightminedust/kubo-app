package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.KeyLimits;
import com.kubo.model.users.KeyLimits.Opens;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Sheet;
import javafx.scene.layout.VBox;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** What a key is held to: what it opens, from where, until when. */
final class KeyLimitCard extends Sheet {

    private enum From { ANYWHERE, LAST, OTHER }

    private final UsersReport report;
    private final AuthorizedKey key;
    private final Person one;
    private final RouteStrip route = new RouteStrip();
    private final KeyLimits before;
    private final Segments<Opens> opens;
    private final Field command;
    private final Field target;
    private final Segments<From> from;
    private final Field address;
    private final Segments<Integer> until;
    private final String last;
    private final int times;

    /**
     * @param onRemove takes the key away instead, or null when that may not be
     * @param onWrite  given what the key is to be held to
     */
    KeyLimitCard(UsersReport report, Account account, AuthorizedKey key, Runnable onRemove, Runnable onClose, Consumer<KeyLimits> onWrite) {
        super(t("limit {0}", key.label()), onClose);
        this.report = report;
        this.key = key;
        one = Person.of(report, account);
        before = KeyLimits.of(key);
        times = Tally.key(report, account.name(), key.fingerprint()).sum();
        pin(route);

        opens = new Segments<>(List.of(new Cell<>(Opens.ALL, t("everything")), new Cell<>(Opens.FILES, t("files")), new Cell<>(Opens.COMMAND, t(
                "one command")), new Cell<>(Opens.PORT, t("one port"))), before.opens(), picked -> update());
        command = Field.text(null, "/opt/shop/deploy.sh", before.command());
        target = Field.text(null, "localhost:5432", before.target());
        section(Words.context("key", "opens"), new VBox(8, opens, command, target));

        last = report.logins().stream().filter(login -> login.ok() && login.user().equals(account.name()) && login.key().equals(key
                .fingerprint()) && !login.from().isEmpty()).map(com.kubo.model.users.Login::from).findFirst().orElse("");
        List<Cell<From>> places = new ArrayList<>(List.of(new Cell<>(From.ANYWHERE, t("anywhere"))));
        if (!last.isEmpty()) {
            places.add(new Cell<>(From.LAST, last));
        }
        places.add(new Cell<>(From.OTHER, last.isEmpty() ? t("an address") : t("another address")));
        from = new Segments<>(places, before.from().isEmpty() ? From.ANYWHERE : before.from().equals(last) ? From.LAST : From.OTHER, picked ->
                update());
        address = Field.text(null, "203.0.113.7", before.from().equals(last) ? "" : before.from());
        section(Words.context("place", "from"), new VBox(8, from, address));

        String old = report.comings().keysEnd() ? null : t("this server is too old for it");
        List<Cell<Integer>> ends = new ArrayList<>(List.of(new Cell<>(0, t("always"))));
        if (before.until() != null) {
            ends.add(new Cell<>(-1, t("as it is")));
        }
        ends.add(new Cell<>(1, t("1 day"), "", old));
        ends.add(new Cell<>(7, t("1 week"), "", old));
        ends.add(new Cell<>(30, t("1 month"), "", old));
        until = new Segments<>(ends, before.until() == null ? 0 : -1, picked -> update());
        section(Words.context("duration", "for"), until);

        for (Field field : List.of(command, target, address)) {
            field.input().textProperty().addListener((observable, was, now) -> update());
        }
        if (onRemove != null) {
            secondary(t("remove the key"), onRemove).getStyleClass().add("page-link-danger");
        }
        primary(t("apply"), () -> {
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("writing"));
            onWrite.accept(limits());
        });
        update();
    }

    private LocalDateTime end(int days) {
        return AccountWords.clock(report).plusDays(days).withSecond(0).withNano(0);
    }

    private KeyLimits limits() {
        LocalDateTime end = until.chosen() == 0 ? null : until.chosen() < 0 ? before.until() : end(until.chosen());
        String where = switch (from.chosen()) {
            case ANYWHERE -> "";
            case LAST -> last;
            case OTHER -> address.text().replaceAll("\\s+", "");
        };
        return new KeyLimits(opens.chosen(), opens.chosen() == Opens.COMMAND ? command.text().strip() : "", opens.chosen() == Opens.PORT
                ? target(target.text()) : "", where, end, before.others());
    }

    /** A number alone is a port of the server itself. */
    private static String target(String typed) {
        return String.join(",", java.util.Arrays.stream(typed.strip().split("[,\\s]+")).map(one -> one.matches("\\d+") ? "localhost:" + one
                : one).toList());
    }

    void failed(String trouble) {
        update();
        boolean off = primaryButton().isDisabled();
        say(Tone.PROBLEM, trouble);
        primaryButton().setDisable(off);
    }

    private void update() {
        if (until == null || primaryButton() == null) {
            return;
        }
        show(command, opens.chosen() == Opens.COMMAND);
        show(target, opens.chosen() == Opens.PORT);
        show(address, from.chosen() == From.OTHER);
        KeyLimits limits = limits();
        String problem = limits.problem();
        boolean named = opens.chosen() == Opens.COMMAND ? !command.text().isBlank() : opens.chosen() != Opens.PORT || !target.text().isBlank();
        boolean empty = !named || from.chosen() == From.OTHER && address.text().isBlank();
        say(Tone.PROBLEM, problem == null || empty ? "" : problem);
        primaryButton().setDisable(problem != null || empty || limits.equals(before));
        draw(limits, named);
    }

    /** The way of this key as it will be. */
    private void draw(KeyLimits limits, boolean named) {
        String where = limits.from().isEmpty() ? from.chosen() == From.OTHER ? "…" : t("anywhere") : limits.from();
        RouteStrip.Stop its = RouteStrip.key(key.label()).over(times == 0 ? "" : t("{0} in 14 days", PeopleMap.times(times)));
        String end = limits.until() == null ? "" : AccountWords.until(limits.until(), false, AccountWords.clock(report));
        RouteStrip.Stop to = limits.opens() == Opens.ALL ? Routes.to(one) : !named ? RouteStrip.chip("…", com.kubo.ui.MapSigns.CYAN, "")
                : RouteStrip.to(List.of(Target.of(limits, one.account().home())));
        route.show(List.of(RouteStrip.earth(where), its, Routes.gate(report, end), Routes.who(one), to));
    }
}
