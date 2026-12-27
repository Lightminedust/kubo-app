package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.users.Account;
import com.kubo.model.users.Account.Password;
import com.kubo.model.users.Group;
import com.kubo.model.users.Lockout;
import com.kubo.model.users.Memberships;
import com.kubo.model.users.Power;
import com.kubo.model.users.Reach.Pass;
import com.kubo.model.users.Reach.Up;
import com.kubo.model.users.Reach.UpKind;
import com.kubo.model.users.Standing;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * All that an account is set to, in one window: its name, its password, what opens for it, until when it gets in, what it may do as
 * root, its groups, its folder. The name, the shell and the end are sent together; what is asked in a window of its own comes back
 * here.
 */
final class SettingsSheet extends Sheet {

    /**
     * What is sent together.
     *
     * @param shell    null for the one it has
     * @param ends     whether its end is another one
     * @param end      the first day it no longer gets in, null for never
     * @param name     null for the one it has
     * @param moveHome whether its folder takes the new name too
     */
    record Wanted(String shell, boolean ends, LocalDate end, String name, boolean moveHome) {
        boolean any() {
            return shell != null || ends || name != null;
        }
    }

    interface Save {
        /** @param done told null when all of it took, or what went wrong */
        void send(Account account, Wanted wanted, Consumer<String> done);
    }

    private final Function<Account, PersonHands> around;
    private final Save save;
    private final RouteStrip route = new RouteStrip();
    private final VBox password = new VBox();
    private final VBox opens = new VBox();
    private final VBox gets = new VBox();
    private final VBox power = new VBox();
    private final VBox groups = new VBox();
    private final VBox folder = new VBox();
    /** Null when it keeps the name it has. */
    private PersonSheets.Named name;
    private Segments<String> shells;
    /** The one it had when they were drawn. */
    private String shell;
    /** Null while nothing gets in as it, and for root. */
    private PersonSheets.Until until;
    private Standing.Expiry stands;
    private UsersReport report;
    private Account account;
    private PersonHands hands;
    private Person one;
    /** What came of the last thing done from here, that stays while the screen is read again. */
    private String told = "";
    private boolean went;
    private boolean sending;

    /** @param around what is done with an account as it was last read */
    SettingsSheet(UsersReport report, Account account, Function<Account, PersonHands> around, Save save, Runnable onClose) {
        super(t("settings of {0}", account.name()), onClose);
        this.account = account;
        this.around = around;
        this.save = save;
        setSubtitle("uid " + account.uid());
        pin(route);
        String keeps = Lockout.renaming(report, account);
        if (keeps == null) {
            name = new PersonSheets.Named(report, account, this::typed);
            name.field().input().setOnKeyPressed(event -> {
                if (event.getCode() == KeyCode.ENTER && !primaryButton().isDisabled()) {
                    primaryButton().fire();
                    event.consume();
                }
            });
        }
        section(t("name"), name == null ? line(name(account.name()), quiet(keeps)) : name);
        section(t("password"), password);
        section(Words.context("account", "opens"), opens);
        if (!account.root()) {
            section(Words.context("account", "gets in"), gets);
            section(t("as root"), power);
            section(t("groups"), groups);
        }
        section(t("folder"), folder);
        show(report);
    }

    String name() {
        return account.name();
    }

    /** After a reading: a line is drawn again when what it tells changed, and what was typed in the others stays. */
    void show(UsersReport read) {
        account = read.account(account.name());
        report = read;
        hands = around.apply(account);
        one = Person.of(read, account);
        Standing standing = read.standing(account.name());
        draw(password, Arrays.asList(account.password(), changed(), hands.read() == null), this::password);
        draw(opens, account.shell(), this::opens);
        if (!account.root()) {
            draw(gets, Arrays.asList(standing.expiry(), standing.expires()), this::gets);
            draw(power, one.reach().ups(), this::power);
            draw(groups, memberships(), this::groups);
        }
        draw(folder, account.home(), this::folder);
        if (stands != standing.expiry()) {
            stands = standing.expiry();
            actions();
        }
        check();
    }

    private static void draw(VBox row, Object now, Supplier<Node> made) {
        if (!now.equals(row.getUserData())) {
            row.setUserData(now);
            row.getChildren().setAll(made.get());
        }
    }

    // What is told while it is open

    void tell(boolean good, String words) {
        went = good;
        told = words;
        say();
    }

    private void say() {
        say(told.isEmpty() ? Tone.NOTE : went ? Tone.DONE : Tone.PROBLEM, told);
        check();
    }

    /** Why something is not done from here. */
    private void refuse(String reason) {
        say(Tone.NOTE, reason);
        check();
    }

    /** While the screen is read again nothing here is sure. */
    void reads(boolean now) {
        if (sending) {
            return;
        }
        body().setDisable(now);
        if (now) {
            say(Tone.WORKING, t("reading"));
            primaryButton().setDisable(true);
        } else {
            say();
        }
    }

    // Its lines

    /** The day its password was last changed, null when that is not known. */
    private LocalDate changed() {
        LocalDate day = report.comings().passwordDays().get(account.name());
        return day == null || day.toEpochDay() <= 0 ? null : day;
    }

    private Node password() {
        Password its = account.password();
        Label said = name(switch (its) {
            case SET -> changed() == null ? t("set") : t("changed on {0}", AccountWords.day(changed(), report));
            case EMPTY -> t("empty");
            case LOCKED -> t("none that works");
            case UNKNOWN -> t("to read as root");
        });
        if (its == Password.UNKNOWN) {
            return hands.read() == null ? line(said) : line(said, link(t("become root"), () -> hands.read().run()));
        }
        return line(tone(said, its == Password.EMPTY ? "bad" : ""), link(its == Password.SET ? t("change") : t("give one"), () -> hands.password()),
                its == Password.LOCKED ? link(t("unlock"), () -> hands.unlock()) : word(t("lock"), Lockout.locking(report, account), () -> hands
                        .lock()));
    }

    private Node opens() {
        shells = PersonSheets.shells(report, account, picked -> typed());
        shell = shells.chosen();
        return shells;
    }

    private Node gets() {
        until = null;
        return switch (report.standing(account.name()).expiry()) {
            case SUSPENDED -> line(tone(name(t("suspended")), "warn"), link(t("let in again"), () -> hands.resume()));
            case UNKNOWN -> line(name(t("to read as root")));
            default -> until = new PersonSheets.Until(report, account, this::typed);
        };
    }

    private Node power() {
        List<Up> ups = one.reach().ups();
        Pass sudo = ups.stream().filter(up -> up.kind() == UpKind.SUDO).map(Up::pass).findFirst().orElse(Pass.NONE);
        long commands = ups.stream().filter(up -> up.kind() == UpKind.COMMAND).count();
        Label said = switch (sudo) {
            case FREE -> tone(name(t("everything, without a password")), "bad");
            case PASSWORD -> name(t("everything, with its password"));
            case BLOCKED -> tone(name(t("sudo wants a password, it has none")), "warn");
            case UNKNOWN -> name(t("to read as root"));
            default -> name(commands == 0 ? t("nothing") : commands == 1 ? t("1 command") : t("{0} commands", commands));
        };
        return sudo == Pass.UNKNOWN ? line(said) : line(said, link(t("change"), () -> hands.sudo()));
    }

    /** The groups it is in, but its own one and the one that is told as what it may do as root. */
    private List<Memberships.Link> memberships() {
        return Memberships.of(report).of(account).stream().filter(link -> link.state() != Memberships.State.LINGERING && link.kind()
                != Group.Kind.PRIVATE && !link.group().name().equals(report.sudoGroup())).toList();
    }

    private Node groups() {
        FlowPane all = new FlowPane(8, 8);
        all.setRowValignment(VPos.CENTER);
        for (Memberships.Link link : memberships()) {
            Group group = link.group();
            boolean leaves = link.state() != Memberships.State.PRIMARY;
            Button token = new Button(leaves ? group.name() + "  ×" : group.name());
            token.getStyleClass().setAll("button", "sheet-token");
            if (group.asRoot()) {
                token.getStyleClass().add("sheet-token-strong");
            }
            token.setMnemonicParsing(false);
            token.setDisable(!leaves);
            token.setOnAction(event -> hands.leave(group));
            all.getChildren().add(token);
        }
        all.getChildren().add(link(t("add"), () -> hands.give()));
        return all;
    }

    private Node folder() {
        Runnable browse = hands.browse(account.home());
        Label home = name(account.home());
        return browse == null ? line(home) : line(home, link(t("browse"), browse));
    }

    /** What is done to the whole of it. */
    private void actions() {
        clearActions();
        if (stands != Standing.Expiry.SUSPENDED) {
            action(t("suspend"), Lockout.suspending(report, account), () -> hands.suspend());
        }
        action(t("delete"), Lockout.deleting(report, account), () -> hands.delete());
        primary(t("apply"), this::apply);
    }

    private void action(String words, String refused, Runnable act) {
        secondary(words, refused == null ? act : () -> refuse(refused)).getStyleClass().add(refused == null ? "page-link-danger"
                : "page-link-off");
    }

    /** A word that acts, or that tells why it does not. */
    private Button word(String words, String refused, Runnable act) {
        Button word = link(words, refused == null ? act : () -> refuse(refused));
        if (refused != null) {
            word.getStyleClass().add("page-link-off");
        }
        return word;
    }

    // What is sent together

    private Wanted wanted() {
        return new Wanted(shells.chosen().equals(shell) ? null : shells.chosen(), until != null && until.changed(), until == null ? null : until
                .day(), name != null && name.changed() ? name.name() : null, name != null && name.follows());
    }

    private void typed() {
        told = "";
        say();
    }

    private void check() {
        boolean good = (name == null || name.good()) && (until == null || until.good());
        primaryButton().setDisable(!good || !wanted().any());
        way();
    }

    /** Its way as it will be. */
    private void way() {
        boolean none = shells.chosen().equals(PersonSheets.nologin(report));
        boolean moved = name != null && name.changed() && one.power() == Power.OWN;
        boolean ended = stands == Standing.Expiry.SUSPENDED || until != null && until.ended();
        RouteStrip.Stop who = RouteStrip.face(name == null ? account.name() : name.name(), one.look());
        route.show(List.of(Routes.earth(report, account.name()), Routes.with(one), Routes.gate(report, until == null ? "" : until.words()), none
                ? who : who.over(PersonSheets.base(shells.chosen())), none ? RouteStrip.chip(t("a session"), MapSigns.GREEN, "") : moved ? RouteStrip
                        .folder(name.home(), MapSigns.GREEN) : Routes.to(one)), ended ? 3 : none ? 4 : Routes.cut(one));
    }

    private void apply() {
        sending = true;
        body().setDisable(true);
        primaryButton().setDisable(true);
        say(Tone.WORKING, t("sending"));
        save.send(account, wanted(), trouble -> {
            sending = false;
            body().setDisable(false);
            if (trouble != null) {
                tell(false, trouble);
            }
        });
    }
}
