package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.users.Account;
import com.kubo.model.users.AccountChange;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Group;
import com.kubo.model.users.KeyLimits;
import com.kubo.model.users.Power;
import com.kubo.model.users.Reach;
import com.kubo.model.users.RootAct;
import com.kubo.model.users.Session;
import com.kubo.model.users.Trouble;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Figures;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Parts;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** How the accounts are told: the words and the colours their list, their drawing, what they do and their cards share. */
final class AccountWords {

    static final Color GREY = Color.web("#6b6b80");

    private AccountWords() {
    }

    /** Who it is at a glance: root, one that may become root, anybody else, one that opens no session. */
    static Color colour(Account account) {
        return !account.canSignIn() ? GREY : account.root() ? MapSigns.ALERT : account.sudo() ? MapSigns.AMBER : MapSigns.CYAN;
    }

    static Color ink(Trouble trouble) {
        return trouble.grave() ? MapSigns.ALERT : MapSigns.AMBER;
    }

    // What it can do, and what is wrong

    static String title(Power power) {
        return switch (power) {
            case ROOT -> t("everything, as root");
            case SOME -> t("some commands as root");
            case OWN -> t("its own folder");
            case UNREAD -> t("to read as root");
            case SHUT -> t("nobody gets in");
        };
    }

    static String said(Trouble trouble, UsersReport report, Account account) {
        return switch (trouble) {
            case OPEN_TO_ALL -> t("signs in without a password");
            case TWIN -> t("root under another name");
            case ROOT_BY_PASSWORD, PASSWORD_IS_ROOT -> t("a password is enough for root");
            case STILL_THERE -> t("shut out, and still there");
            case SERVICE_OPENS -> t("a program that opens a session");
            case KEY_IS_ROOT -> {
                Reach.Up way = throughWhat(Reach.of(report, account));
                yield way == null || way.kind() == Reach.UpKind.SUDO ? t("root without a password")
                        : t("root through {0}", way.group() != null ? way.group().name() : shortCommand(way.command()));
            }
            case PASSWORD_ONLY -> t("a password only, no key");
            case NO_PASSWORD_FOR_SUDO -> t("sudo asks for a password it does not have");
            case EMPTY_PASSWORD -> t("its password is empty");
            case ENDS_SOON -> t("stops on {0}", day(report.standing(account.name()).expires(), report));
        };
    }

    /** The same in two or three words, for somebody drawn small. */
    static String brief(Trouble trouble) {
        return switch (trouble) {
            case OPEN_TO_ALL -> t("open to all");
            case TWIN -> t("another root");
            case ROOT_BY_PASSWORD, PASSWORD_IS_ROOT -> t("root by password");
            case STILL_THERE -> t("still there");
            case SERVICE_OPENS -> t("opens a shell");
            case KEY_IS_ROOT -> t("root by its key");
            case PASSWORD_ONLY -> t("no key");
            case NO_PASSWORD_FOR_SUDO -> t("sudo blocked");
            case EMPTY_PASSWORD -> t("empty password");
            case ENDS_SOON -> t("ends soon");
        };
    }

    /** What makes it root and asks for nothing, or null. */
    static Reach.Up throughWhat(Reach reach) {
        return reach.ups().stream().filter(Reach::givesRoot).findFirst().orElse(null);
    }

    static String said(AccountChange change, UsersReport report) {
        return switch (change.kind()) {
            case ACCOUNT -> t("new account");
            case ACCOUNT_GONE -> t("account deleted");
            case NUMBER -> t("its number is {0} now", change.what());
            case SHELL -> t("opens a session now");
            case SHELL_GONE -> t("no longer opens a session");
            case KEY -> t("key added: {0}", change.what());
            case KEY_GONE -> t("key removed: {0}", change.what());
            case KEY_LIMITS -> t("limits changed: {0}", change.what());
            case PASSWORD -> t("a password works now");
            case PASSWORD_CHANGED -> t("password changed on {0}", day(LocalDate.ofEpochDay(Long.parseLong(change.what())), report));
            case PASSWORD_GONE -> t("password locked");
            case GROUP -> t("put in {0}", change.what());
            case GROUP_GONE -> t("taken out of {0}", change.what());
            case SUDO -> t("sudo lets it do more");
            case SUDO_LESS -> t("sudo lets it do less");
        };
    }

    // Keys

    /** ed25519, rsa, ecdsa, with a word for one that is on a token. */
    static String type(AuthorizedKey key) {
        String type = key.type().replace("sk-", "").replace("ssh-", "").replaceFirst("-sha2-nistp\\d+", "").replace("@openssh.com", "");
        return key.hardware() ? type + " · " + t("on a token") : type;
    }

    /** The one thing a key opens, empty when it opens everything. */
    static String opens(KeyLimits limits) {
        return switch (limits.opens()) {
            case ALL -> "";
            case FILES -> t("files only");
            case COMMAND -> t("one command only");
            case PORT -> t("port {0} only", limits.target().replace("localhost:", "").replace(",", ", "));
        };
    }

    /** What a key is held to, each in a few words. */
    static List<String> limits(KeyLimits limits, UsersReport report) {
        List<String> all = new ArrayList<>();
        if (!opens(limits).isEmpty()) {
            all.add(opens(limits));
        }
        if (!limits.from().isEmpty()) {
            all.add(Words.context("key", "from {0}").replace("{0}", limits.from().replace(",", ", ")));
        }
        if (limits.until() != null) {
            LocalDateTime now = clock(report);
            all.add(until(limits.until(), limits.over(now), now));
        }
        return all;
    }

    /** What this fingerprint is called on that account: its name, or that the key is no longer there. */
    static String key(Account account, String fingerprint) {
        return account == null ? t("a key") : account.keys().stream().filter(key -> key.fingerprint().equals(fingerprint)).findFirst()
                .map(AuthorizedKey::label).orElse(t("a removed key"));
    }

    /** How somebody came in: the name of the key, or a password. */
    static String how(Account account, String method, String key) {
        if (!key.isEmpty()) {
            return key(account, key);
        }
        return switch (method) {
            case "" -> "";
            case "publickey" -> t("a key");
            case "password", "keyboard-interactive/pam" -> t("a password");
            default -> method;
        };
    }

    /** A sentence said beside something, and not on its own. */
    static String aside(String sentence) {
        String said = Parts.lower(sentence);
        return said.endsWith(".") ? said.substring(0, said.length() - 1) : said;
    }

    // Groups, commands and processes

    /** What being in a group gives: the words it has, or what kind of group it is. */
    static String gives(UsersReport report, Group group) {
        Group.Kind kind = report.kindOf(group);
        if (!group.meaning().isEmpty()) {
            return kind == Group.Kind.ROOT && !group.sudoGroup() ? t("{0}, as strong as root", t(group.meaning())) : t(group.meaning());
        }
        return kind == Group.Kind.PRIVATE ? t("the group of {0}", group.name()) : kind == Group.Kind.PROJECT ? t("shares its folders")
                : "gid " + group.gid();
    }

    /** What being in this group opens, or its name. */
    static String opens(Group group) {
        return group.opens().isEmpty() ? group.name() : t(group.opens());
    }

    /** A command the way a person reads it: the program's name, not its folder, and what it is asked. */
    static String shortCommand(String command) {
        if (command == null) {
            return "";
        }
        String text = command.strip();
        int space = text.indexOf(' ');
        String program = space < 0 ? text : text.substring(0, space);
        return program.substring(program.lastIndexOf('/') + 1) + (space < 0 ? "" : text.substring(space));
    }

    static String refused(RootAct.Outcome outcome) {
        return switch (outcome) {
            case RAN -> "";
            case WRONG_PASSWORD -> t("wrong password");
            case NOT_ALLOWED -> t("not allowed");
            case NO_PASSWORD -> t("no password given");
        };
    }

    static String memory(long kb) {
        return Figures.bytes(Math.max(0, kb) * 1024);
    }

    // Time

    /** What the clock of the server says. */
    static LocalDateTime clock(UsersReport report) {
        return LocalDateTime.ofInstant(report.now(), report.offset());
    }

    static LocalDateTime there(Instant at, UsersReport report) {
        return LocalDateTime.ofInstant(at, report.offset());
    }

    /** Until when something is good. French says a day and an hour differently. */
    static String until(LocalDateTime end, boolean over, LocalDateTime now) {
        String said = Figures.when(end, now);
        boolean today = end.toLocalDate().equals(now.toLocalDate());
        return over ? today ? Words.context("hour", "ended at {0}", said) : t("ended on {0}", said)
                : today ? Words.context("hour", "until {0}", said) : t("until {0}", said);
    }

    static String since(Instant at, UsersReport report) {
        String said = when(at, report);
        return there(at, report).toLocalDate().equals(clock(report).toLocalDate()) ? t("there since {0}", said)
                : Words.context("day", "there since {0}", said);
    }

    static String newSince(Instant at, UsersReport report) {
        LocalDate day = there(at, report).toLocalDate();
        return day.equals(clock(report).toLocalDate()) ? t("new since {0}", when(at, report)) : Words.context("day", "new since {0}",
                day(day, report));
    }

    /** 14:02 today, 21 Dec 14:02 before. */
    static String when(Instant at, UsersReport report) {
        return at == null ? "" : Figures.when(there(at, report), clock(report));
    }

    /** How long since then: 3 min, 2 h, 9 d. */
    static String lasted(Instant at, UsersReport report) {
        return at == null ? "" : Figures.lasted(Duration.between(at, report.now()));
    }

    static String ago(Duration duration) {
        long minutes = Math.max(0, duration.toMinutes());
        return minutes < 60 ? t("{0} min ago", minutes) : minutes < 48 * 60 ? t("{0} h ago", minutes / 60) : t("{0} d ago", minutes
                / 1440);
    }

    /** 3 Jan, or 3 Jan 2028 when its year is not plain. */
    static String day(LocalDate day, UsersReport report) {
        if (day == null) {
            return "";
        }
        String form = Math.abs(day.toEpochDay() - clock(report).toLocalDate().toEpochDay()) > 300 ? "d MMM yyyy" : "d MMM";
        return day.format(DateTimeFormatter.ofPattern(form, Words.french() ? Locale.FRENCH : Locale.ENGLISH));
    }

    /** Where a session comes from, in as many words as there are for it. */
    static String from(Session session) {
        return session.console() ? t("at the console") : session.from().isEmpty() ? t("address not read") : session.from();
    }
}
