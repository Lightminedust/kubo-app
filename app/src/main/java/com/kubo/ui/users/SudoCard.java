package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.users.Account;
import com.kubo.model.users.Lockout;
import com.kubo.model.users.Standing;
import com.kubo.model.users.SudoFile;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * What an account does as root: nothing, some commands, or everything. Everything is the sudo group, after the account's own
 * password. The commands are Kubo's own sudoers file for the account, one service or one program each, checked by visudo before
 * they are written. Rules written elsewhere are told with the file they come from: Kubo does not touch other files.
 */
final class SudoCard extends Sheet {

    /** What the window sends. */
    interface Hands {
        /**
         * @param everything true to be in the sudo group, false to leave it, null to leave it as it is
         * @param rule       Kubo's file as it should be, or null to leave it as it is
         * @param done       told null once it all took, or what went wrong
         */
        void write(Boolean everything, SudoFile rule, Consumer<String> done);
    }

    private enum What { NOTHING, SOME, ALL }

    private final UsersReport report;
    private final Account account;
    private final Standing standing;
    private final Hands hands;
    private final Person one;
    private final RouteStrip route = new RouteStrip();
    private final Segments<What> what;
    private final VBox commands;
    private final VBox some;
    /** With everything, some of it without a password: asked for apart. */
    private boolean exempt;
    private final VBox lines = new VBox();
    private final Field added = Field.text(null, t("a service, or the path of a program"), "");
    private final HBox verbs = new HBox(18);
    private final Check free;
    private SudoFile draft;

    SudoCard(UsersReport report, Account account, Runnable onClose, Hands hands) {
        super(t("{0} as root", account.name()), onClose);
        this.report = report;
        this.account = account;
        this.standing = report.standing(account.name());
        this.hands = hands;
        this.draft = standing.own();
        this.one = Person.of(report, account);
        pin(route);

        String keep = account.sudo() ? Lockout.removingSudo(report, account) : null;
        what = new Segments<>(List.of(new Cell<>(What.NOTHING, t("nothing"), "", keep), new Cell<>(What.SOME, t("some commands"), "", keep),
                new Cell<>(What.ALL, t("everything"), "", report.sudoGroup().isEmpty() ? t(
                        "no sudo group on this server") : null)), account.sudo() ? What.ALL : draft.any() ? What.SOME : What.NOTHING, picked ->
                update());
        section(Words.context("account", "may run"), what);
        free = new Check(t("no password asked for them"), "", !draft.any() || draft.noPassword(), on -> {
            draft = draft.asking(!on);
            update();
        });
        commands = section(t("commands"), new VBox(10, lines, new VBox(10, added, verbs), free));
        some = section("", link(t("some commands without a password"), () -> {
            exempt = true;
            update();
            added.input().requestFocus();
        }));
        elsewhere().forEach(one -> add(quiet(one)));
        added.input().textProperty().addListener((observable, before, now) -> verbs());
        added.input().setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER && !added.text().isBlank()) {
                if (program()) {
                    addProgram();
                } else {
                    addService(SudoFile.VERBS.get(0));
                }
                event.consume();
            }
        });
        primary(t("apply"), this::write);
        verbs();
        update();
    }

    /** What other files say of it, that Kubo leaves alone. */
    private List<String> elsewhere() {
        List<String> all = new ArrayList<>();
        List<String> files = standing.freeIn().stream().filter(name -> !name.equals(SudoFile.pathFor(account.name()))).toList();
        if (standing.sudo() == Standing.Sudo.FREE_ALL && !files.isEmpty()) {
            all.add(t("everything without a password, in {0}", String.join(", ", files)));
        }
        List<String> others = standing.freeCommands().stream().filter(line -> !line.equals("ALL") && !standing.own().commands().contains(line))
                .map(AccountWords::shortCommand).toList();
        if (!others.isEmpty()) {
            all.add(t("{0} too, in {1}", String.join(", ", others), files.isEmpty() ? "sudoers" : files.get(0)));
        }
        return all;
    }

    private boolean program() {
        return added.text().strip().startsWith("/");
    }

    /** What may be done with what is typed: a service is started or stopped, a program is run. */
    private void verbs() {
        added.say("", true);
        boolean typed = !added.text().isBlank();
        verbs.getChildren().clear();
        if (typed && program()) {
            verbs.getChildren().add(link(t("add"), this::addProgram));
        } else if (typed) {
            for (String verb : SudoFile.VERBS) {
                verbs.getChildren().add(link(t(verb), () -> addService(verb)));
            }
        }
        show(verbs, typed);
    }

    private void addService(String verb) {
        if (report.tools().systemctl().isEmpty()) {
            added.say(t("no systemctl on this server"), false);
            return;
        }
        String line = SudoFile.serviceCommand(report.tools().systemctl(), verb, added.text().strip());
        if (line == null) {
            added.say(t("a service's name"), false);
            return;
        }
        take(line);
    }

    private void addProgram() {
        String line = added.text().strip();
        String problem = SudoFile.problem(line);
        if (problem != null) {
            added.say(problem, false);
            return;
        }
        take(line);
        added.input().clear();
    }

    private void take(String line) {
        draft = draft.with(line).asking(!free.on());
        update();
    }

    private void write() {
        boolean everything = what.chosen() == What.ALL;
        SudoFile wanted = wanted();
        Boolean group = everything == account.sudo() ? null : everything;
        SudoFile rule = wanted.equals(standing.own()) ? null : wanted;
        say(Tone.WORKING, t("sending"));
        hands.write(group, rule, trouble -> {
            if (trouble != null) {
                update();
                say(Tone.PROBLEM, trouble);
                primaryButton().setDisable(false);
            }
        });
    }

    /** Kubo's file as the choice leaves it: with nothing, its commands go too. */
    private SudoFile wanted() {
        SudoFile all = draft;
        if (what.chosen() == What.NOTHING) {
            for (String line : draft.commands()) {
                all = all.without(line);
            }
        }
        return all;
    }

    private void update() {
        if (primaryButton() == null) {
            return;
        }
        List<HBox> rows = new ArrayList<>();
        for (String line : draft.commands()) {
            boolean shell = SudoFile.escapes(line);
            HBox row = line(name(AccountWords.shortCommand(line)));
            if (shell) {
                row.getChildren().add(tone(quiet(t("opens a root shell")), "warn"));
            }
            row.getChildren().add(link(t("remove"), () -> {
                draft = draft.without(line);
                update();
            }));
            rows.add(row);
        }
        lines.getChildren().setAll(lines(rows));
        show(lines, !rows.isEmpty());
        show(free, !rows.isEmpty());
        boolean told = !rows.isEmpty() || exempt;
        show(commands, what.chosen() == What.SOME || what.chosen() == What.ALL && told);
        show(some, what.chosen() == What.ALL && !told);
        say(Tone.NOTE, "");
        boolean same = (what.chosen() == What.ALL) == account.sudo() && wanted().equals(standing.own());
        primaryButton().setDisable(same || what.chosen() == What.SOME && rows.isEmpty());
        draw();
    }

    /** From it to root, with what sudo asks on the way, as it will be. */
    private void draw() {
        RouteStrip.Stop who = Routes.who(one);
        RouteStrip.Stop asked = RouteStrip.password(t("its password"));
        boolean given = account.password() != Account.Password.LOCKED;
        if (standing.sudo() == Standing.Sudo.FREE_ALL) {
            // Another file gives it everything, whatever is chosen here.
            route.show(List.of(who, RouteStrip.root(t("sudo, no password"))));
            return;
        }
        switch (what.chosen()) {
            case NOTHING -> route.show(List.of(who, RouteStrip.root("root")), 1);
            case ALL -> {
                List<RouteStrip.Stop> all = List.of(who, given ? asked : asked.under(t("it has none"), FineSigns.FAULT), RouteStrip.root(t(
                        "everything")));
                if (given) {
                    route.show(all);
                } else {
                    route.show(all, 2);
                }
            }
            case SOME -> {
                RouteStrip.Stop to = draft.any() ? RouteStrip.to(Target.commands(draft.commands())) : RouteStrip.chip("…", MapSigns.CYAN, "");
                List<RouteStrip.Stop> all = free.on() ? List.of(who, to) : List.of(who, asked, to);
                if (draft.any()) {
                    route.show(all);
                } else {
                    route.waits(all, all.size() - 1);
                }
            }
        }
    }

    /** Only for the previews. */
    void addForPreview(String line) {
        what.choose(What.SOME);
        draft = draft.with(line);
        update();
    }
}
