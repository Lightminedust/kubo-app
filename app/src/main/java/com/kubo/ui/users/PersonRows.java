package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Group;
import com.kubo.model.users.KeyLimits;
import com.kubo.model.users.KeyLimits.Opens;
import com.kubo.model.users.Lockout;
import com.kubo.model.users.Reach;
import com.kubo.model.users.Reach.Gate;
import com.kubo.model.users.Reach.Stop;
import com.kubo.model.users.Reach.Up;
import com.kubo.model.users.Reach.UpKind;
import com.kubo.model.users.Reach.Way;
import com.kubo.model.users.Reach.WayKind;
import com.kubo.model.users.Standing;
import com.kubo.model.users.Trouble;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import javafx.scene.paint.Color;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** The lines of a person's way: what it comes in with, how it is set, what it gets to, what is wrong with it. */
final class PersonRows {

    /**
     * A word at the end of a line, and what it does.
     *
     * @param stays whether it shows without the pointer on its line: what is not read has nothing else to tell
     */
    record Verb(String words, Color ink, boolean stays, Runnable act) {
        Verb(String words, Color ink, Runnable act) {
            this(words, ink, false, act);
        }

        Verb(String words, Runnable act) {
            this(words, Flow.MUTED, act);
        }
    }

    /**
     * What it comes in with.
     *
     * @param live   whether that opens the door
     * @param said   what it is held to, or empty
     * @param key    the fingerprint of a key, or empty
     * @param beside when it was last used, or why it opens nothing
     * @param act    what its name does, or null
     */
    record In(Glyph.Kind sign, Color ink, boolean live, String name, String said, Color saidInk, String key, String beside, Color besideInk,
              Runnable act, List<Verb> verbs) {
    }

    /**
     * What it gets to.
     *
     * @param live whether it gets there today
     * @param acts true for root, that what was asked of it is told of
     */
    record Out(String name, Glyph.Kind sign, Color ink, boolean live, String said, Color saidInk, boolean acts, List<Verb> verbs) {
    }

    /** One thing it is set to, that is changed by clicking on it when that may be. */
    record Fact(String words, Runnable act) {
    }

    /** @param told whether another line says it already */
    record Wrong(String words, Color ink, boolean told, List<Verb> cures) {
    }

    private final UsersReport report;
    private final Account account;
    private final Person one;
    private final Reach reach;
    private final PersonHands hands;

    /** @param hands what the words do, null to only look */
    PersonRows(Person one, PersonHands hands) {
        this.one = one;
        this.hands = hands;
        report = one.report();
        account = one.account();
        reach = one.reach();
    }

    private boolean may() {
        return hands != null && hands.root();
    }

    private List<Verb> ask() {
        Runnable read = hands == null ? null : hands.read();
        return read == null ? List.of() : List.of(new Verb(t("become root"), Flow.MUTED, true, read));
    }

    // What it comes in with

    List<In> ins() {
        return reach.ways().stream().map(way -> way.kind() == WayKind.PASSWORD ? password(way) : key(way)).toList();
    }

    private In key(Way way) {
        if (way.key() == null) {
            return new In(Glyph.Kind.KEY, FineSigns.VIOLET, false, t("its keys"), "", Flow.QUIET, "", t("needs root"), Flow.MUTED, null,
                    ask());
        }
        AuthorizedKey key = way.key();
        boolean here = report.comings().of(account).stream().anyMatch(one -> !one.kubo() && one.key().equals(key.fingerprint()));
        boolean in = way.stop() == Stop.NONE;
        List<Verb> verbs = new ArrayList<>();
        if (hands != null && hands.keys() && Lockout.removingKey(report, account, key) == null) {
            verbs.add(new Verb(t("limit"), () -> hands.limit(key)));
            verbs.add(new Verb(t("remove"), () -> hands.remove(key)));
        }
        String beside = here ? Words.context("person", "there") : way.session() ? t("you") : switch (way.stop()) {
            case DOOR -> key.sentTo().isEmpty() ? t("ssh refuses it") : t("told to use {0}", key.sentTo());
            case UNKNOWN -> t("to read as root");
            default -> way.lastUse() != null ? AccountWords.lasted(way.lastUse(), report) : in && report.signInsFrom().equals("sshd's log")
                    ? Words.context("key", "not used") : "";
        };
        return new In(Glyph.Kind.KEY, FineSigns.VIOLET, in || way.stop() == Stop.UNKNOWN, key.label(), String.join(", ", AccountWords.limits(
                KeyLimits.of(key), report)), way.stop() == Stop.OVER ? MapSigns.AMBER : Flow.QUIET, key.fingerprint(), beside, here || way
                .session() ? MapSigns.GREEN : way.lastUse() != null ? Flow.MUTED : Flow.QUIET, hands != null && hands.keys() ? () -> hands.limit(key)
                : null, verbs);
    }

    private In password(Way way) {
        List<Verb> verbs = new ArrayList<>();
        LocalDate day = report.comings().passwordDays().get(account.name());
        boolean in = way.stop() == Stop.NONE;
        boolean root = in && (one.troubles().contains(Trouble.PASSWORD_IS_ROOT) || one.troubles().contains(Trouble.ROOT_BY_PASSWORD));
        boolean here = report.comings().of(account).stream().anyMatch(one -> !one.kubo() && one.method().startsWith("password"));
        String said;
        Color ink = Flow.QUIET;
        switch (account.password()) {
            case SET -> {
                if (may()) {
                    verbs.add(new Verb(t("change"), hands::password));
                    if (Lockout.locking(report, account) == null) {
                        verbs.add(new Verb(t("lock"), hands::lock));
                    }
                }
                said = root ? t("enough for root") : way.stop() == Stop.DOOR ? t("ssh refuses it") : here ? Words.context("person", "there")
                        : way.session() ? t("you") : way.lastUse() != null ? AccountWords.lasted(way.lastUse(), report) : day == null || day
                        .toEpochDay() <= 0 ? t("set") : t("changed on {0}", AccountWords.day(day, report));
                ink = root ? FineSigns.FAULT : !in ? Flow.QUIET : here || way.session() ? MapSigns.GREEN : Flow.MUTED;
            }
            case EMPTY -> {
                said = t("empty");
                ink = FineSigns.FAULT;
                if (may()) {
                    verbs.add(new Verb(t("give one"), hands::password));
                }
            }
            case LOCKED -> {
                said = t("none that works");
                if (may()) {
                    verbs.add(new Verb(t("give one"), hands::password));
                }
            }
            default -> {
                said = t("needs root");
                verbs.addAll(reach.ways().stream().anyMatch(one -> one.kind() == WayKind.KEY && one.key() == null) ? List.of() : ask());
            }
        }
        return new In(Glyph.Kind.LOCK, root || account.password() == Account.Password.EMPTY ? FineSigns.FAULT : MapSigns.AMBER, in, t(
                "password"), "", Flow.QUIET, "", said, ink, may() && account.password() != Account.Password.UNKNOWN ? hands::password : null, verbs);
    }

    boolean adds() {
        return hands != null && hands.keys();
    }

    // How it is set

    /** What opens when it comes in, where it is then, and until when. */
    List<Fact> facts() {
        List<Fact> all = new ArrayList<>();
        String shell = account.shellShown();
        all.add(new Fact(account.canSignIn() ? shell.substring(shell.lastIndexOf('/') + 1) : t("no session"), may() ? hands::shell : null));
        all.add(new Fact(account.home(), hands == null ? null : hands.browse(account.home())));
        if (!account.root()) {
            Standing standing = report.standing(account.name());
            boolean set = may() && standing.expiry() != Standing.Expiry.SUSPENDED;
            String end = switch (standing.expiry()) {
                case NEVER -> t("no end date");
                case SUSPENDED, UNKNOWN -> "";
                case EXPIRED -> t("ended on {0}", AccountWords.day(standing.expires(), report));
                default -> t("stops on {0}", AccountWords.day(standing.expires(), report));
            };
            if (!end.isEmpty()) {
                all.add(new Fact(end, set ? hands::expire : null));
            }
        }
        return all;
    }

    // What it gets to

    /** Whether somebody gets in as the account itself, and not only for what a key is held to. */
    private boolean whole() {
        return reach.gate() == Gate.OPEN && reach.entering().stream().anyMatch(way -> way.kind() == WayKind.PASSWORD
                || KeyLimits.of(way.key()).opens() == Opens.ALL);
    }

    private boolean unread() {
        return reach.gate() == Gate.OPEN && reach.ways().stream().anyMatch(way -> way.stop() == Stop.UNKNOWN);
    }

    List<Out> outs() {
        boolean live = whole() || unread();
        List<Out> all = new ArrayList<>();
        if (account.root()) {
            all.add(new Out("root", null, MapSigns.AMBER, live, t("everything"), Flow.MUTED, true, List.of()));
        }
        List<Verb> change = may() ? List.of(new Verb(t("change"), hands::sudo)) : List.of();
        reach.ups().stream().filter(up -> up.kind() == UpKind.SUDO).forEach(up -> sudo(all, up, live, change));
        for (Target target : Target.commands(reach.ups().stream().filter(up -> up.kind() == UpKind.COMMAND && !up.shell()).map(Up::command)
                .toList())) {
            all.add(new Out(target.name(), null, MapSigns.CYAN, live, target.said().isEmpty() ? t("as root") : target.said(), Flow.MUTED, false,
                    change));
        }
        for (Up up : reach.ups()) {
            if (up.kind() == UpKind.COMMAND && up.shell()) {
                all.add(new Out(Target.program(up.command()), null, FineSigns.FAULT, live, t("opens a root shell"), MapSigns.AMBER, false,
                        change));
            } else if (up.group() != null) {
                all.add(group(up, live));
            }
        }
        for (Way way : reach.ways()) {
            KeyLimits limits = way.key() == null ? KeyLimits.NONE : KeyLimits.of(way.key());
            if (way.stop() == Stop.NONE && (limits.opens() == Opens.COMMAND || limits.opens() == Opens.PORT)) {
                Target target = Target.of(limits, account.home());
                all.add(new Out(target.name(), null, target.ink(), true, t("for {0} alone", way.key().label()), Flow.MUTED, false, List.of()));
            }
        }
        if (reach.gate() == Gate.TUNNELS) {
            all.add(new Out(t("tunnels"), Glyph.Kind.LINK, MapSigns.GREEN, true, t("and no session"), Flow.MUTED, false, List.of()));
        }
        boolean folder = !account.root() && reach.gate() != Gate.TUNNELS && reach.gate() != Gate.NO_SHELL;
        if (folder && all.stream().noneMatch(Out::acts)) {
            boolean files = !whole() && !unread() && reach.entering().stream().anyMatch(way -> way.key() != null && KeyLimits.of(way.key())
                    .opens() == Opens.FILES);
            all.add(0, new Out(account.home(), Glyph.Kind.FOLDER, MapSigns.GREEN, live || files, files ? t("files only") : "", Flow.MUTED, false,
                    List.of()));
        }
        return all;
    }

    private void sudo(List<Out> all, Up up, boolean live, List<Verb> change) {
        switch (up.pass()) {
            case FREE -> all.add(new Out("root", null, FineSigns.FAULT, live, t("no password"), FineSigns.FAULT, true, change));
            case PASSWORD -> all.add(new Out("root", null, MapSigns.AMBER, live, t("sudo, password"), Flow.MUTED, true, change));
            case BLOCKED -> all.add(new Out("root", null, MapSigns.AMBER, false, t("sudo wants a password, it has none"), MapSigns.AMBER, true,
                    change));
            case UNKNOWN -> all.add(new Out("root", null, MapSigns.AMBER, false, account.sudo() ? t("in {0}, to read as root", report
                    .sudoGroup()) : t("to read as root"), Flow.MUTED, true, List.of()));
            default -> { }
        }
    }

    private Out group(Up up, boolean live) {
        Group group = up.group();
        boolean strong = up.kind() == UpKind.ROOT_GROUP;
        boolean waits = up.lingering() || up.waits();
        String said = up.lingering() ? t("taken out, still active") : up.waits() ? t("from its next sign in") : strong
                ? t("as strong as root") : group.opens().isEmpty() ? t("group") : AccountWords.opens(group);
        List<Verb> verbs = !may() ? List.of() : up.lingering() ? List.of(new Verb(Words.context("session", "disconnect"), hands::endAll))
                : report.primary(
                account, group) ? List.of() : List.of(new Verb(t("take out"), () -> hands.leave(group)));
        return new Out(group.name(), null, strong ? FineSigns.FAULT : FineSigns.BLUE, live, said, waits ? MapSigns.AMBER : Flow.MUTED, false,
                verbs);
    }

    /** Whether it may be given more. */
    boolean gives() {
        return may() && !account.root();
    }

    // What is done to the whole of it

    /** Whether what it is set to may be changed. */
    boolean sets() {
        return may();
    }

    /** What may not be done is dim, and tells why. */
    List<Verb> verbs() {
        if (!may()) {
            return List.of();
        }
        return List.of(reach.gate() == Gate.SUSPENDED ? new Verb(t("let in again"), MapSigns.GREEN, hands::resume) : new Verb(t("suspend"), ink(
                Lockout.suspending(report, account)), hands::suspend), new Verb(t("delete"), ink(Lockout.deleting(report, account)), hands
                        ::delete));
    }

    private static Color ink(String refused) {
        return refused == null ? Flow.MUTED : FineSigns.DEAD;
    }

    // What is wrong

    List<Wrong> wrongs() {
        return one.troubles().stream().map(trouble -> new Wrong(AccountWords.said(trouble, report, account), trouble.grave() ? FineSigns.FAULT
                : MapSigns.AMBER, trouble == Trouble.PASSWORD_IS_ROOT || trouble == Trouble.ROOT_BY_PASSWORD, may() ? cures(trouble) : List.of()))
                .toList();
    }

    private List<Verb> cures(Trouble trouble) {
        Color ink = trouble.grave() ? FineSigns.FAULT : MapSigns.AMBER;
        Verb password = new Verb(t("give it a password"), ink, hands::password);
        Verb key = new Verb(t("add a key"), ink, hands::addKey);
        return switch (trouble) {
            case OPEN_TO_ALL, EMPTY_PASSWORD, NO_PASSWORD_FOR_SUDO -> List.of(password);
            case TWIN -> Lockout.deleting(report, account) == null ? List.of(new Verb(t("delete"), ink, hands::delete)) : List.of();
            case ENDS_SOON -> List.of(new Verb(t("choose"), ink, hands::expire));
            case ROOT_BY_PASSWORD -> List.of(new Verb(t("key only"), ink, hands::rootSignIn));
            case PASSWORD_IS_ROOT -> account.keys().isEmpty() ? List.of(key) : List.of(new Verb(t("keys only"), ink, hands::keysOnly));
            case STILL_THERE -> List.of(new Verb(t("end its sessions"), ink, hands::endAll));
            case SERVICE_OPENS -> List.of(new Verb(t("close its shell"), ink, hands::closeShell));
            case KEY_IS_ROOT -> {
                Up way = AccountWords.throughWhat(reach);
                yield way != null && way.group() != null ? List.of(new Verb(t("take out of {0}", way.group().name()), ink, () -> hands.leave(way
                        .group()))) : List.of(new Verb(t("change its sudo"), ink, hands::sudo));
            }
            case PASSWORD_ONLY -> List.of(key);
        };
    }
}
