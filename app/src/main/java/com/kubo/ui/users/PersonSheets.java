package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.users.Account;
import com.kubo.model.users.AccountChange;
import com.kubo.model.users.Group;
import com.kubo.model.users.Lockout;
import com.kubo.model.users.Standing;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Face;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.Sheet.Cell;
import com.kubo.ui.Sheet.Check;
import com.kubo.ui.Sheet.Segments;
import com.kubo.users.KnownAccounts;
import javafx.application.Platform;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;

/** The small windows about a person: its name, its shell, its end, deleting it, what else it may be given, what is new. */
final class PersonSheets {

    /** What becomes of the home folder of an account deleted. */
    enum Home { ARCHIVE, REMOVE, KEEP }

    /** What useradd takes for a name. */
    static final Pattern NAME = Pattern.compile("^[a-z_][a-z0-9_-]{0,31}$");

    /** Where it is on a server that does not say. */
    private static final String NOLOGIN = "/usr/sbin/nologin";

    private PersonSheets() {
    }

    /** What a sheet is told once it is over: nothing when it took, or what went wrong. */
    private static Consumer<String> answer(Sheet sheet) {
        return trouble -> {
            if (trouble != null) {
                sheet.say(Sheet.Tone.PROBLEM, trouble);
                sheet.primaryButton().setDisable(false);
            }
        };
    }

    private static void sending(Sheet sheet, String words) {
        sheet.say(Sheet.Tone.WORKING, words);
        sheet.primaryButton().setDisable(true);
    }

    private static void onEnter(Sheet sheet, Sheet.Field field) {
        field.input().setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER && !sheet.primaryButton().isDisabled()) {
                sheet.primaryButton().fire();
                event.consume();
            }
        });
        Platform.runLater(() -> field.input().requestFocus());
    }

    // Its name

    interface Rename {
        void to(String name, boolean moveHome, Consumer<String> done);
    }

    /** Its name, and whether its folder follows: that is asked once the name is another one. */
    static final class Named extends VBox {
        private final UsersReport report;
        private final Account account;
        private final Sheet.Field field;
        private final Check follows;
        /** Its folder has its name. */
        private final boolean own;

        Named(UsersReport report, Account account, Runnable onChange) {
            super(8);
            this.report = report;
            this.account = account;
            own = account.home().equals("/home/" + account.name());
            field = Sheet.Field.text(null, "", account.name());
            follows = new Check(t("its folder follows"), "", own, on -> onChange.run());
            getChildren().addAll(field, follows);
            field.input().textProperty().addListener((observable, before, now) -> {
                tell();
                onChange.run();
            });
            tell();
        }

        private void tell() {
            field.say(trouble(), false);
            Sheet.show(follows, own && changed());
        }

        private String trouble() {
            return !changed() ? "" : !NAME.matcher(name()).matches() ? t("a-z, 0-9, - and _, a letter first") : report.account(name()) != null
                    || report.group(name()) != null ? t("{0} is taken", name()) : "";
        }

        Sheet.Field field() {
            return field;
        }

        /** What is typed, or the name it has while nothing is. */
        String name() {
            String typed = field.text().strip();
            return typed.isEmpty() ? account.name() : typed;
        }

        boolean changed() {
            return !name().equals(account.name());
        }

        /** Whether it may be called so. */
        boolean good() {
            return !field.text().isBlank() && trouble().isEmpty();
        }

        boolean follows() {
            return own && follows.on();
        }

        /** Where it is at home then. */
        String home() {
            return changed() && follows() ? "/home/" + name() : account.home();
        }
    }

    static Sheet rename(UsersReport report, Account account, Rename rename, Runnable close) {
        Sheet sheet = new Sheet(t("rename {0}", account.name()), close);
        Person one = Person.of(report, account);
        RouteStrip route = new RouteStrip();
        sheet.pin(route);
        Named[] all = new Named[1];
        Runnable draw = () -> {
            Named name = all[0];
            route.waits(List.of(RouteStrip.face(account.name(), Face.Look.OFF), RouteStrip.face(name.name(), one.look()), RouteStrip.folder(name
                    .home(), MapSigns.GREEN)), name.changed() ? -1 : 1);
            sheet.primaryButton().setDisable(!name.changed() || !name.good());
        };
        Named name = new Named(report, account, draw);
        all[0] = name;
        sheet.section(t("name"), name);
        sheet.primary(t("rename"), () -> {
            sending(sheet, t("renaming {0}", account.name()));
            rename.to(name.name(), name.follows(), answer(sheet));
        });
        draw.run();
        onEnter(sheet, name.field());
        return sheet;
    }

    // What it opens with

    /** What gives no session here. */
    static String nologin(UsersReport report) {
        String its = report.tools().nologin();
        return its.isEmpty() ? NOLOGIN : its;
    }

    /**
     * The shells there are here, and no session at all.
     *
     * @param refused why one of them may not be given, or null
     */
    static List<Cell<String>> shells(UsersReport report, Function<String, String> refused) {
        List<Cell<String>> cells = new ArrayList<>();
        for (String shell : report.shells()) {
            String base = base(shell);
            // Multiplexers are listed in /etc/shells on some systems; nobody means them as a login shell.
            if (!base.equals("tmux") && !base.equals("screen")) {
                cells.add(new Cell<>(shell, base, base.equals("rbash") ? t("restricted") : "", refused.apply(shell)));
            }
        }
        cells.add(new Cell<>(nologin(report), t("no session"), "", refused.apply(nologin(report))));
        return cells;
    }

    /** Those it may open with, the one it has chosen: one of the same name when the server lists that one elsewhere. */
    static Segments<String> shells(UsersReport report, Account account, Consumer<String> onPick) {
        List<Cell<String>> cells = new ArrayList<>(shells(report, shell -> Lockout.shell(report, account, shell)));
        String its = account.canSignIn() ? account.shellShown() : nologin(report);
        String chosen = cells.stream().map(Cell::value).filter(its::equals).findFirst().orElseGet(() -> cells.stream().map(Cell::value).filter(
                shell -> base(shell).equals(base(its))).findFirst().orElse(its));
        if (cells.stream().noneMatch(cell -> cell.value().equals(chosen))) {
            cells.add(0, new Cell<>(chosen, base(chosen)));
        }
        return new Segments<>(cells, chosen, onPick);
    }

    static Sheet shell(UsersReport report, Account account, BiConsumer<String, Consumer<String>> change, Runnable close) {
        Sheet sheet = new Sheet(t("{0} opens with", account.name()), close);
        RouteStrip route = new RouteStrip();
        sheet.pin(route);
        Person one = Person.of(report, account);
        Consumer<String> draw = picked -> {
            boolean none = picked.equals(nologin(report));
            List<RouteStrip.Stop> all = List.of(Routes.earth(report, account.name()), Routes.with(one), Routes.gate(report), Routes.who(one),
                    RouteStrip.chip(none ? t("a session") : base(picked), MapSigns.GREEN, none ? "" : picked));
            route.show(all, none ? 4 : Routes.cut(one));
        };
        String[] before = new String[1];
        Segments<String> shells = shells(report, account, picked -> {
            sheet.primaryButton().setDisable(picked.equals(before[0]));
            draw.accept(picked);
        });
        before[0] = shells.chosen();
        draw.accept(before[0]);
        sheet.section(Words.context("account", "opens"), shells);
        sheet.primary(t("apply"), () -> {
            sending(sheet, t("giving {0} {1}", account.name(), base(shells.chosen())));
            change.accept(shells.chosen(), answer(sheet));
        }).setDisable(true);
        return sheet;
    }

    static String base(String shell) {
        return shell.substring(shell.lastIndexOf('/') + 1);
    }

    // Until when

    /** For good, for a while, or until a day that is typed. */
    static final class Until extends VBox {

        private enum For { EVER, MONTH, QUARTER, DAY }

        private final UsersReport report;
        private final Account account;
        private final Standing standing;
        private final Segments<For> choice;
        private final Sheet.Field typed;
        private LocalDate day;
        private String trouble = "";

        Until(UsersReport report, Account account, Runnable onChange) {
            super(8);
            this.report = report;
            this.account = account;
            standing = report.standing(account.name());
            typed = Sheet.Field.text(null, "2027-01-31", standing.expires() == null ? "" : standing.expires().toString());
            choice = new Segments<>(List.of(new Cell<>(For.EVER, t("always")), new Cell<>(For.MONTH, t("1 month"), "", Lockout.expiring(report,
                    account, in(30))), new Cell<>(For.QUARTER, t("3 months"), "", Lockout.expiring(report, account, in(90))), new Cell<>(For.DAY, t(
                    "a day"))), ends() ? For.DAY : For.EVER, picked -> {
                        look();
                        onChange.run();
                    });
            typed.input().textProperty().addListener((observable, before, now) -> {
                look();
                onChange.run();
            });
            getChildren().addAll(choice, typed);
            look();
        }

        private LocalDate in(int days) {
            return report.expiryDay().plusDays(days);
        }

        private boolean ends() {
            return standing.expiry() != Standing.Expiry.NEVER;
        }

        private void look() {
            For which = choice.chosen();
            Sheet.show(typed, which == For.DAY);
            trouble = "";
            day = which == For.MONTH ? in(30) : which == For.QUARTER ? in(90) : null;
            if (which == For.DAY) {
                try {
                    day = LocalDate.parse(typed.text().strip());
                    String refusal = Lockout.expiring(report, account, day);
                    trouble = refusal == null ? "" : refusal;
                } catch (DateTimeParseException notADay) {
                    trouble = typed.text().isBlank() ? "" : t("a day: 2027-01-31");
                }
                typed.say(trouble, false);
            }
        }

        /** The first day it no longer gets in, null for never or while no day is typed. */
        LocalDate day() {
            return day;
        }

        boolean changed() {
            return choice.chosen() == For.EVER ? ends() : day != null && !day.equals(standing.expires());
        }

        /** Whether it is an end that may be. */
        boolean good() {
            return trouble.isEmpty() && (choice.chosen() != For.DAY || day != null);
        }

        /** Whether that day has come. */
        boolean ended() {
            return day != null && !day.isAfter(report.expiryDay());
        }

        /** What it is told as at the door, empty without an end. */
        String words() {
            return day == null ? "" : ended() ? t("ended on {0}", AccountWords.day(day, report)) : t("stops on {0}", AccountWords.day(day, report));
        }
    }

    static Sheet end(UsersReport report, Account account, BiConsumer<LocalDate, Consumer<String>> change, Runnable close) {
        Sheet sheet = new Sheet(t("until when does {0} get in?", account.name()), close);
        RouteStrip route = new RouteStrip();
        sheet.pin(route);
        Person one = Person.of(report, account, report.standing(account.name()).withExpiry(Standing.Expiry.NEVER, null));
        Until[] all = new Until[1];
        Runnable draw = () -> {
            route.show(Routes.whole(one, all[0].words()), all[0].ended() ? 3 : Routes.cut(one));
            sheet.primaryButton().setDisable(!all[0].changed() || !all[0].good());
        };
        Until until = new Until(report, account, draw);
        all[0] = until;
        sheet.section(Words.context("account", "gets in"), until);
        sheet.primary(t("apply"), () -> {
            LocalDate its = until.day();
            sending(sheet, its == null ? t("taking the end away") : t("ending {0} on {1}", account.name(), day(its)));
            change.accept(its, answer(sheet));
        });
        draw.run();
        return sheet;
    }

    /** 31 jan 2027. */
    static String day(LocalDate day) {
        Locale locale = Words.french() ? Locale.FRENCH : Locale.ENGLISH;
        return day.format(DateTimeFormatter.ofPattern("d MMM yyyy", locale)).toLowerCase(locale).replace(".", "");
    }

    // Deleting it

    static Sheet delete(UsersReport report, Account account, BiConsumer<Home, Consumer<String>> delete, Runnable close) {
        Person one = Person.of(report, account);
        RouteStrip route = new RouteStrip();
        Consumer<Home> draw = its -> route.show(List.of(Routes.earth(report, account.name()), Routes.with(one), Routes.gate(report), RouteStrip
                .face(account.name(), Face.Look.OFF), switch (its) {
                    case ARCHIVE -> RouteStrip.folder("/var/backups/kubo", MapSigns.GREEN).over(t("its folder, archived"));
                    case REMOVE -> RouteStrip.folder(account.home(), FineSigns.FAULT).over(t("deleted"));
                    case KEEP -> RouteStrip.folder(account.home(), MapSigns.GREEN).over(t("kept"));
                }), 3);
        Segments<Home> home = new Segments<>(List.of(new Cell<>(Home.ARCHIVE, t("archived")), new Cell<>(Home.REMOVE, t("deleted")), new Cell<>(
                Home.KEEP, t("kept"))), Home.ARCHIVE, draw);
        draw.accept(Home.ARCHIVE);
        Ask ask = new Ask(t("delete {0}?", account.name()), t("delete"), true, done -> delete.accept(home.chosen(), done), close);
        ask.pin(route);
        int programs = report.activityKnown(account) ? report.activity(account.name()).processes() : 0;
        ask.tell(programs == 0 ? "" : programs == 1 ? t("1 program ends with it") : t("{0} programs end with it", programs));
        ask.section(t("its folder"), home);
        return ask.typed(account.name());
    }

    // What else it may be given

    interface Gifts {
        void sudo();

        void join(Group group);

        void groups();
    }

    static Sheet give(UsersReport report, Account account, Gifts gifts, Runnable close) {
        Sheet sheet = new Sheet(t("give {0} more", account.name()), close);
        RouteStrip route = new RouteStrip();
        Person one = Person.of(report, account);
        route.waits(List.of(Routes.who(one), Routes.to(one), RouteStrip.chip("+", FineSigns.DEAD, "")), 2);
        sheet.pin(route);
        List<HBox> lines = new ArrayList<>();
        if (!account.root()) {
            lines.add(Sheet.pick(Sheet.line(Sheet.name("root"), Sheet.quiet(t("everything, or some commands"))), gifts::sudo));
        }
        report.groups().stream().filter(group -> group.offered() && !group.sudoGroup() && !group.members().contains(account.name()) && !report
                .primary(account, group) && report.kindOf(group) != Group.Kind.PRIVATE).forEach(group -> lines.add(Sheet.pick(Sheet.line(Sheet
                .name(group.name()), Sheet.quiet(group.opens().isEmpty() ? group.asRoot() ? t("as strong as root") : "" : t(group.opens()))),
                () -> gifts.join(group))));
        sheet.add(Sheet.lines(lines));
        sheet.secondary(t("all the groups"), gifts::groups);
        return sheet;
    }

    // What changed since the last visit

    /** @param pick opens the page of an account that is still there */
    static Sheet news(UsersReport report, KnownAccounts.News news, Consumer<Account> pick, Runnable accept, Runnable close) {
        Sheet sheet = new Sheet(AccountWords.newSince(news.since(), report), close);
        List<HBox> lines = new ArrayList<>();
        for (AccountChange change : news.changes()) {
            Account account = report.account(change.account());
            HBox who = new HBox(14, Face.still(change.account(), 24, account == null ? Face.Look.OFF : Person.of(report, account).look()), Sheet
                    .name(change.account()));
            who.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            HBox line = Sheet.line(who, Sheet.tone(Sheet.quiet(AccountWords.said(change, report)), change.grave() ? "warn" : ""));
            lines.add(account == null ? line : Sheet.pick(line, () -> pick.accept(account)));
        }
        sheet.add(Sheet.lines(lines));
        sheet.primary(t("all is well"), accept);
        return sheet;
    }

    /** Typed in a sheet, for the tests and the previews. */
    static TextField input(Sheet.Field field) {
        return (TextField) field.input();
    }
}
