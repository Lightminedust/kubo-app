package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.model.users.Account;
import com.kubo.model.users.Group;
import com.kubo.model.users.Lockout;
import com.kubo.model.users.Standing;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * One account, everything about it that can change: its name, its password, its shell, the groups that give it
 * rights, the day it stops signing in, and deleting it, apart at the bottom, with its home folder deleted, archived
 * or kept.
 *
 * <p>Each change goes on its own, the moment it is asked, and the line at the bottom says how it went. What would
 * shut the person using Kubo out shows a lock instead of the control. Root has no rights to give and no end.
 */
final class AccountCard extends KuboCard {

    /** What the card asks of the screen. Each answer is null when it took, or what went wrong. */
    interface Changes {
        void rename(String newName, boolean moveHome, Consumer<String> done);

        void password(char[] password, Consumer<String> done);

        void shell(String shell, Consumer<String> done);

        void group(String group, boolean add, Consumer<String> done);

        /** Sets the day the account stops signing in; null takes it away. */
        void expire(LocalDate day, Consumer<String> done);

        void delete(Home home, Consumer<String> done);
    }

    /** What becomes of the home folder of an account deleted. */
    enum Home { ARCHIVE, REMOVE, KEEP }

    static final Pattern NAME = Pattern.compile("^[a-z_][a-z0-9_-]{0,31}$");

    private final UsersReport report;
    private final Account account;
    private final Changes changes;

    AccountCard(UsersReport report, Account account, Changes changes, Runnable onClose) {
        super(Glyph.Kind.USER, UsersBoard.colour(account), account.name(), (account.root() ? "root"
                : "uid " + account.uid()) + "  ·  " + account.home(), onClose);
        this.report = report;
        this.account = account;
        this.changes = changes;
        setPrefWidth(640);
        showSettings();
    }

    private void showSettings() {
        clearBody();
        nameSection();
        passwordSection();
        shellSection();
        if (!account.root()) {
            rightsSection();
            expirySection();
        }
        add(dangerZone());
    }

    // Name

    private void nameSection() {
        String refusal = Lockout.renaming(report, account);
        if (refusal != null) {
            section(t("name"), locked(t("{0} keeps its name", account.name()), refusal));
            return;
        }
        Field name = Field.text(null, account.name(), account.name());
        HBox.setHgrow(name, Priority.ALWAYS);
        Toggles<String> move = new Toggles<>(List.of(new Option<>("move", Glyph.Kind.FOLDER, t("its home follows"),
                "/home/…", CYAN)), account.home().equals("/home/" + account.name())
                ? List.of("move") : List.of(), (value, on) -> { });
        Button rename = ghost(t("rename"));
        rename.getStyleClass().add("apps-lit");
        rename.setDisable(true);
        name.input().textProperty().addListener((observable, before, now) -> {
            String wanted = now.strip();
            String trouble = wanted.equals(account.name()) ? "" : !NAME.matcher(wanted).matches()
                    ? t("a-z, 0-9, - and _") : report.account(wanted) != null || report.group(wanted) != null
                    ? t("{0} is taken", wanted) : "";
            name.say(trouble, false);
            rename.setDisable(wanted.equals(account.name()) || !trouble.isEmpty());
        });
        rename.setOnAction(event -> {
            String wanted = name.text().strip();
            say(Tone.WORKING, t("renaming {0}", account.name()));
            rename.setDisable(true);
            changes.rename(wanted, move.isOn("move"), trouble -> answer(trouble, t("{0} is {1} now",
                    account.name(), wanted)));
        });
        HBox row = new HBox(10, name, rename);
        row.setAlignment(Pos.TOP_LEFT);
        section(t("name"), new VBox(10, row, move));
    }

    // Password

    private void passwordSection() {
        Field first = Field.password(null, t("new password"));
        Field again = Field.password(null, t("the same again"));
        HBox.setHgrow(first, Priority.ALWAYS);
        HBox.setHgrow(again, Priority.ALWAYS);
        Button set = ghost(t("set it"));
        set.getStyleClass().add("apps-lit");
        set.setDisable(true);
        Meter meter = new Meter();
        Runnable check = () -> {
            String a = first.text();
            String b = again.text();
            meter.show(a);
            again.say(!b.isEmpty() && !a.equals(b) ? t("not the same") : "", false);
            set.setDisable(a.isEmpty() || !a.equals(b) || a.contains("\n"));
        };
        first.input().textProperty().addListener((observable, before, now) -> check.run());
        again.input().textProperty().addListener((observable, before, now) -> check.run());
        set.setOnAction(event -> {
            char[] password = first.text().toCharArray();
            first.input().clear();
            again.input().clear();
            say(Tone.WORKING, t("setting the password"));
            changes.password(password, trouble -> answer(trouble, t("new password set")));
        });
        HBox fields = new HBox(10, first, again, set);
        fields.setAlignment(Pos.TOP_LEFT);
        section(t("password"), new VBox(8, fields, meter));
    }

    /** How strong a password is, as four bars: long and varied fills them. */
    private static final class Meter extends HBox {
        private final Region[] bars = new Region[4];
        private final Label word = new Label();

        Meter() {
            setSpacing(4);
            setAlignment(Pos.CENTER_LEFT);
            for (int i = 0; i < bars.length; i++) {
                bars[i] = new Region();
                bars[i].setMinSize(38, 4);
                bars[i].setMaxSize(38, 4);
                bars[i].getStyleClass().add("kmeter-track");
                getChildren().add(bars[i]);
            }
            word.getStyleClass().add("kfield-message");
            HBox.setMargin(word, new javafx.geometry.Insets(0, 0, 0, 8));
            getChildren().add(word);
            show("");
        }

        void show(String password) {
            int score = 0;
            if (password.length() >= 8) {
                score++;
            }
            if (password.length() >= 14) {
                score++;
            }
            int kinds = (password.matches(".*[a-z].*") ? 1 : 0) + (password.matches(".*[A-Z].*") ? 1 : 0)
                    + (password.matches(".*[0-9].*") ? 1 : 0) + (password.matches(".*[^A-Za-z0-9].*") ? 1 : 0);
            if (kinds >= 3) {
                score++;
            }
            if (password.length() >= 20 || password.length() >= 12 && kinds == 4) {
                score++;
            }
            String colour = score <= 1 ? "#ff2d55" : score == 2 ? "#ffb347" : "#35e0a1";
            for (int i = 0; i < bars.length; i++) {
                bars[i].setStyle(i < score && !password.isEmpty() ? "-fx-background-color: " + colour + ";" : "");
            }
            word.setText(password.isEmpty() ? "" : score <= 1 ? t("easy to guess") : score == 2 ? t("fair")
                    : t("strong"));
            word.setStyle("-fx-text-fill: " + colour + ";");
        }
    }

    // Shell

    private void shellSection() {
        List<String> shells = new ArrayList<>();
        for (String shell : report.shells()) {
            String base = shell.substring(shell.lastIndexOf('/') + 1);
            // Multiplexers are listed in /etc/shells on some systems; nobody means them as a login shell.
            if (!base.equals("tmux") && !base.equals("screen")) {
                shells.add(shell);
            }
        }
        if (shells.isEmpty()) {
            shells.add(account.shellShown());
        }
        String nologin = "/usr/sbin/nologin";
        List<Option<String>> options = new ArrayList<>();
        String current = null;
        for (String shell : shells) {
            String base = shell.substring(shell.lastIndexOf('/') + 1);
            options.add(new Option<>(shell, Glyph.Kind.TERMINAL, base, base.equals("rbash") ? t("restricted") : "",
                    CYAN, Lockout.shell(report, account, shell)));
            if (sameShell(shell, account.shellShown())) {
                current = shell;
            }
        }
        options.add(new Option<>(nologin, Glyph.Kind.LOCK, t("no shell"), t("cannot sign in"), RED,
                Lockout.shell(report, account, nologin)));
        if (current == null && !account.canSignIn()) {
            current = nologin;
        }
        String before = current;
        Choice<String>[] choice = new Choice[1];
        choice[0] = new Choice<>(options, current, shell -> {
            if (shell.equals(before)) {
                return;
            }
            String base = shell.equals(nologin) ? t("no shell") : shell.substring(shell.lastIndexOf('/') + 1);
            say(Tone.WORKING, t("giving {0} {1}", account.name(), base));
            changes.shell(shell, trouble -> {
                answer(trouble, base);
                if (trouble != null) {
                    choice[0].pick(before, false);
                }
            });
        });
        section(t("shell"), choice[0]);
    }

    private static boolean sameShell(String a, String b) {
        return a.equals(b) || a.substring(a.lastIndexOf('/')).equals(b.substring(b.lastIndexOf('/')));
    }

    // Rights

    private void rightsSection() {
        List<String> member = report.groupsOf(account);
        List<Group> offered = new ArrayList<>();
        for (Group group : report.groups()) {
            // An account's own group is not a right to give; www-data the group is one, whatever account shares its name.
            boolean personal = report.kindOf(group) == Group.Kind.PRIVATE;
            if ((group.offered() && !personal || member.contains(group.name())) && !group.name().equals(account.name())
                    && !group.name().equals("users")) {
                offered.add(group);
            }
        }
        if (offered.isEmpty()) {
            return;
        }
        offered.sort((a, b) -> a.asRoot() != b.asRoot() ? (a.asRoot() ? -1 : 1) : a.name().compareTo(b.name()));
        List<Option<String>> options = new ArrayList<>();
        for (Group group : offered) {
            Glyph.Kind icon = switch (group.name()) {
                case "sudo", "wheel", "admin" -> Glyph.Kind.SHIELD;
                case "docker", "lxd" -> Glyph.Kind.BOX;
                case "adm", "systemd-journal" -> Glyph.Kind.LOG;
                case "www-data" -> Glyph.Kind.GLOBE;
                default -> Glyph.Kind.PEOPLE;
            };
            Color colour = group.asRoot() ? RED : group.meaning().isEmpty() ? GREY : CYAN;
            String refusal = member.contains(group.name()) ? Lockout.leaving(report, account, group.name()) : null;
            options.add(new Option<>(group.name(), icon, group.name(), shortMeaning(group), colour, refusal));
        }
        Toggles<String>[] toggles = new Toggles[1];
        toggles[0] = new Toggles<>(options, member, (group, add) -> {
            toggles[0].setBusy(group, true);
            say(Tone.WORKING, add ? t("putting {0} in {1}", account.name(), group)
                    : t("taking {0} out of {1}", account.name(), group));
            changes.group(group, add, trouble -> {
                toggles[0].setBusy(group, false);
                if (trouble != null) {
                    toggles[0].set(group, !add);
                }
                answer(trouble, add ? t("{0} is in {1}", account.name(), group)
                        : t("{0} left {1}", account.name(), group));
            });
        });
        section(t("rights"), toggles[0]);
    }

    private static String shortMeaning(Group group) {
        return switch (group.name()) {
            case "sudo", "wheel", "admin" -> t("becomes root");
            case "docker", "lxd" -> t("root through containers");
            case "adm" -> t("reads the logs");
            case "systemd-journal" -> t("reads the journal");
            case "www-data" -> t("web server files");
            case "ssl-cert" -> t("certificate keys");
            case "staff" -> t("writes /usr/local");
            case "libvirt", "kvm" -> t("virtual machines");
            default -> "";
        };
    }

    // Expiry

    private void expirySection() {
        Standing standing = report.standing(account.name());
        if (standing.expiry() == Standing.Expiry.UNKNOWN) {
            section(t("expires"), locked(t("needs root"), t("needs root")));
            return;
        }
        LocalDate today = LocalDate.ofInstant(report.now(), report.offset());
        LocalDate month = today.plusDays(30);
        LocalDate quarter = today.plusDays(90);
        Field day = Field.text(null, "2027-01-31", standing.expires() == null ? "" : standing.expires().toString());
        day.setMaxWidth(160);
        Button apply = ghost(t("set it"));
        apply.getStyleClass().add("apps-lit");
        HBox dayRow = new HBox(10, day, apply);
        dayRow.setAlignment(Pos.TOP_LEFT);
        String current = switch (standing.expiry()) {
            case NEVER -> "never";
            default -> "day";
        };
        Choice<String>[] choice = new Choice[1];
        choice[0] = new Choice<>(List.of(
                new Option<>("never", Glyph.Kind.CHECK, t("never"), "", GREEN),
                new Option<>("30", Glyph.Kind.CLOCK, t("in 30 days"), SettingsDay.of(month), AMBER,
                        Lockout.expiring(report, account, month)),
                new Option<>("90", Glyph.Kind.CLOCK, t("in 90 days"), SettingsDay.of(quarter), AMBER,
                        Lockout.expiring(report, account, quarter)),
                new Option<>("day", Glyph.Kind.CLOCK, t("a day"), standing.expires() == null ? ""
                        : SettingsDay.of(standing.expires()), standing.expiry() == Standing.Expiry.EXPIRED
                        ? RED : GREY)),
                current, picked -> {
                    dayRow.setVisible(picked.equals("day"));
                    dayRow.setManaged(picked.equals("day"));
                    if (picked.equals("never")) {
                        expire(null);
                    } else if (picked.equals("30")) {
                        expire(month);
                    } else if (picked.equals("90")) {
                        expire(quarter);
                    }
                });
        dayRow.setVisible(current.equals("day"));
        dayRow.setManaged(current.equals("day"));
        apply.setOnAction(event -> {
            try {
                LocalDate wanted = LocalDate.parse(day.text().strip());
                String refusal = Lockout.expiring(report, account, wanted);
                if (refusal != null) {
                    day.say(refusal, false);
                    return;
                }
                day.say("", true);
                expire(wanted);
            } catch (DateTimeParseException notADay) {
                day.say(t("a day: 2027-01-31"), false);
            }
        });
        section(t("expires"), new VBox(10, choice[0], dayRow));
    }

    private void expire(LocalDate day) {
        say(Tone.WORKING, day == null ? t("taking the end away") : t("ending {0} on {1}", account.name(),
                SettingsDay.of(day)));
        changes.expire(day, trouble -> answer(trouble, day == null ? t("{0} never expires", account.name())
                : t("{0} ends on {1}", account.name(), SettingsDay.of(day))));
    }

    /** A day as the card writes it: 31 jan 2027. */
    static final class SettingsDay {
        private SettingsDay() {
        }

        static String of(LocalDate day) {
            java.util.Locale locale = com.kubo.i18n.Words.french() ? java.util.Locale.FRENCH
                    : java.util.Locale.ENGLISH;
            return day.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", locale))
                    .toLowerCase(locale).replace(".", "");
        }
    }

    // Deleting

    private Node dangerZone() {
        String refusal = Lockout.deleting(report, account);
        Label words = new Label(t("delete this account"));
        words.getStyleClass().add("ktile-title");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Node action;
        if (refusal != null) {
            action = locked(t("kept"), refusal);
        } else {
            Button delete = ghost(t("delete…"));
            delete.getStyleClass().add("port-danger");
            delete.setOnAction(event -> showDelete());
            action = delete;
        }
        HBox zone = new HBox(10, Glyph.of(Glyph.Kind.TRASH, 15, RED), words, gap, action);
        zone.setAlignment(Pos.CENTER_LEFT);
        zone.getStyleClass().add("kdanger");
        return zone;
    }

    private void showDelete() {
        clearBody();
        setTitle(t("delete {0}?", account.name()));
        Choice<Home> home = new Choice<>(List.of(
                new Option<>(Home.ARCHIVE, Glyph.Kind.PACKAGE, t("archive it"), "/var/backups/kubo", AMBER),
                new Option<>(Home.REMOVE, Glyph.Kind.TRASH, t("delete the folder"), account.home(), RED),
                new Option<>(Home.KEEP, Glyph.Kind.FOLDER, t("keep it"), account.home(), GREY)),
                Home.ARCHIVE, picked -> { });
        section(t("its home"), home);
        Field typed = Field.text(null, account.name(), "");
        section(t("type {0} to be sure", account.name()), typed);
        secondary(t("back"), () -> {
            setTitle(account.name());
            clearActions();
            showSettings();
        });
        Button delete = primary(t("delete it"), () -> {
            say(Tone.WORKING, t("deleting {0}", account.name()));
            changes.delete(home.chosen(), trouble -> answer(trouble, t("{0} is deleted", account.name())));
        });
        delete.setDisable(true);
        typed.input().textProperty().addListener((observable, before, now) ->
                delete.setDisable(!now.strip().equals(account.name())));
        typed.input().requestFocus();
    }

    /** Only for the previews: the step that deletes the account. */
    void deleteForPreview() {
        showDelete();
    }

    // Small pieces

    private void answer(String trouble, String done) {
        say(trouble == null ? Tone.DONE : Tone.PROBLEM, trouble == null ? done : trouble);
    }
}
