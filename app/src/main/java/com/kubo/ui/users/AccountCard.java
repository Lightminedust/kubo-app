package com.kubo.ui.users;

import com.kubo.model.users.Account;
import com.kubo.model.users.Group;
import com.kubo.model.users.Lockout;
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
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * One account, everything about it that can change: its name, its password, its shell, the groups that give it
 * rights, and deleting it, apart at the bottom.
 *
 * <p>Each change goes on its own, the moment it is asked, and the line at the bottom says how it went. What would
 * shut the person using Kubo out shows a lock instead of the control, the reason under the pointer.
 */
final class AccountCard extends KuboCard {

    /** What the card asks of the screen. Each answer is null when it took, or what went wrong. */
    interface Changes {
        void rename(String newName, boolean moveHome, Consumer<String> done);

        void password(char[] password, Consumer<String> done);

        void shell(String shell, Consumer<String> done);

        void group(String group, boolean add, Consumer<String> done);

        void delete(boolean removeHome, Consumer<String> done);
    }

    static final Pattern NAME = Pattern.compile("^[a-z_][a-z0-9_-]{0,31}$");

    private final UsersReport report;
    private final Account account;
    private final Changes changes;

    AccountCard(UsersReport report, Account account, Changes changes, Runnable onClose) {
        super(Glyph.Kind.USER, UsersBoard.colour(account), account.name(), (account.root() ? "root"
                : "uid " + account.uid()) + "  ·  " + account.home() + (account.name().equals(report.login())
                ? "  ·  kubo is signed in as it" : ""), onClose);
        this.report = report;
        this.account = account;
        this.changes = changes;
        showSettings();
    }

    private void showSettings() {
        clearBody();
        nameSection();
        passwordSection();
        shellSection();
        rightsSection();
        add(dangerZone());
    }

    // Name

    private void nameSection() {
        String refusal = Lockout.renaming(report, account);
        if (refusal != null) {
            section("name", locked(account.name() + " stays " + account.name(), refusal));
            return;
        }
        Field name = Field.text(null, account.name(), account.name());
        HBox.setHgrow(name, Priority.ALWAYS);
        Toggles<String> move = new Toggles<>(List.of(new Option<>("move", Glyph.Kind.FOLDER, "its home follows",
                "/home/" + account.name(), CYAN)), account.home().equals("/home/" + account.name())
                ? List.of("move") : List.of(), (value, on) -> { });
        Button rename = ghost("rename");
        rename.getStyleClass().add("apps-lit");
        rename.setDisable(true);
        name.input().textProperty().addListener((observable, before, now) -> {
            String wanted = now.strip();
            String trouble = wanted.equals(account.name()) ? "" : !NAME.matcher(wanted).matches()
                    ? "small letters, digits, - and _" : report.account(wanted) != null || report.group(wanted) != null
                    ? wanted + " is taken" : "";
            name.say(trouble, false);
            rename.setDisable(wanted.equals(account.name()) || !trouble.isEmpty());
        });
        rename.setOnAction(event -> {
            String wanted = name.text().strip();
            say(Tone.WORKING, "renaming " + account.name());
            rename.setDisable(true);
            changes.rename(wanted, move.isOn("move"), trouble -> answer(trouble, account.name() + " is " + wanted
                    + " now"));
        });
        HBox row = new HBox(10, name, rename);
        row.setAlignment(Pos.TOP_LEFT);
        section("name", "it keeps its files, its keys and its groups. files elsewhere that name it by number stay "
                + "its own.", new javafx.scene.layout.VBox(10, row, move));
    }

    // Password

    private void passwordSection() {
        Field first = Field.password(null, "new password");
        Field again = Field.password(null, "the same again");
        HBox.setHgrow(first, Priority.ALWAYS);
        HBox.setHgrow(again, Priority.ALWAYS);
        Button set = ghost("set it");
        set.getStyleClass().add("apps-lit");
        set.setDisable(true);
        Meter meter = new Meter();
        Runnable check = () -> {
            String a = first.text();
            String b = again.text();
            meter.show(a);
            again.say(!b.isEmpty() && !a.equals(b) ? "not the same" : "", false);
            set.setDisable(a.isEmpty() || !a.equals(b) || a.contains("\n"));
        };
        first.input().textProperty().addListener((observable, before, now) -> check.run());
        again.input().textProperty().addListener((observable, before, now) -> check.run());
        set.setOnAction(event -> {
            char[] password = first.text().toCharArray();
            first.input().clear();
            again.input().clear();
            say(Tone.WORKING, "setting the password");
            changes.password(password, trouble -> answer(trouble, account.name() + " has its new password"));
        });
        HBox fields = new HBox(10, first, again, set);
        fields.setAlignment(Pos.TOP_LEFT);
        List<String> notes = new ArrayList<>();
        if (account.name().equals(report.login())) {
            notes.add("sudo asks for the new one from then on.");
        }
        if (!report.sshd().passwordsAccepted()) {
            notes.add("the ssh server takes keys only: this password is for sudo and the console.");
        }
        if (account.password() == Account.Password.LOCKED) {
            notes.add("its password is locked now: setting one unlocks it.");
        }
        section("password", notes.isEmpty() ? null : String.join(" ", notes),
                new javafx.scene.layout.VBox(8, fields, meter));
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
                bars[i].setStyle(i < score && !password.isEmpty() ? "-fx-background-color: " + colour
                        + "; -fx-background-radius: 2;" : "");
            }
            word.setText(password.isEmpty() ? "" : score <= 1 ? "easy to guess" : score == 2 ? "fair" : "strong");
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
            options.add(new Option<>(shell, Glyph.Kind.TERMINAL, base, shellLine(base), CYAN,
                    Lockout.shell(report, account, shell)));
            if (sameShell(shell, account.shellShown())) {
                current = shell;
            }
        }
        options.add(new Option<>(nologin, Glyph.Kind.LOCK, "no shell", "cannot sign in", RED,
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
            String base = shell.substring(shell.lastIndexOf('/') + 1);
            say(Tone.WORKING, "giving " + account.name() + " " + (shell.equals(nologin) ? "no shell" : base));
            changes.shell(shell, trouble -> {
                answer(trouble, shell.equals(nologin) ? account.name() + " cannot sign in any more: its keys are kept"
                        : account.name() + " gets " + base + " from its next sign in");
                if (trouble != null) {
                    choice[0].pick(before, false);
                }
            });
        });
        section("shell", "what runs when it signs in. no shell keeps the account, its files and its keys, and "
                + "refuses every sign in.", choice[0]);
    }

    private static String shellLine(String shell) {
        return switch (shell) {
            case "bash" -> "the usual one";
            case "sh", "dash" -> "the plainest";
            case "zsh" -> "bash, with more";
            case "fish" -> "friendly";
            case "rbash" -> "bash, restricted";
            case "git-shell" -> "git only";
            default -> "";
        };
    }

    private static boolean sameShell(String a, String b) {
        return a.equals(b) || a.substring(a.lastIndexOf('/')).equals(b.substring(b.lastIndexOf('/')));
    }

    // Rights

    private void rightsSection() {
        List<String> member = report.groupsOf(account);
        List<Group> offered = new ArrayList<>();
        for (Group group : report.groups()) {
            boolean personal = report.account(group.name()) != null;
            if ((group.offered() && !personal || member.contains(group.name())) && !group.name().equals(account.name())) {
                offered.add(group);
            }
        }
        if (offered.isEmpty()) {
            section("rights", muted(report.groups().isEmpty() ? "read from the server" : "no group to offer"));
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
            Color colour = group.asRoot() ? AMBER : group.meaning().isEmpty() ? GREY : CYAN;
            String refusal = member.contains(group.name()) ? Lockout.leaving(report, account, group.name()) : null;
            options.add(new Option<>(group.name(), icon, group.name(), shortMeaning(group), colour, refusal));
        }
        Toggles<String>[] toggles = new Toggles[1];
        toggles[0] = new Toggles<>(options, member, (group, add) -> {
            toggles[0].setBusy(group, true);
            say(Tone.WORKING, (add ? "adding " + account.name() + " to " : "taking " + account.name() + " out of ")
                    + group);
            changes.group(group, add, trouble -> {
                toggles[0].setBusy(group, false);
                if (trouble != null) {
                    toggles[0].set(group, !add);
                }
                Group known = report.group(group);
                answer(trouble, account.name() + (add ? " is in " : " left ") + group
                        + (known != null && known.asRoot() && add ? ": as strong as root from its next sign in" : ""));
            });
        });
        section("rights", "each group gives what its tile says. the orange ones make the account as strong as root. "
                + "changes count from its next sign in.", toggles[0]);
    }

    private static String shortMeaning(Group group) {
        return switch (group.name()) {
            case "sudo", "wheel", "admin" -> "becomes root";
            case "docker", "lxd" -> "runs containers";
            case "adm" -> "reads the logs";
            case "systemd-journal" -> "reads the journal";
            case "www-data" -> "web server files";
            case "ssl-cert" -> "certificate keys";
            case "staff" -> "writes /usr/local";
            case "libvirt", "kvm" -> "virtual machines";
            case "users" -> "ordinary accounts";
            default -> "a group of this server";
        };
    }

    // Deleting

    private Node dangerZone() {
        String refusal = Lockout.deleting(report, account);
        Label words = new Label("delete this account");
        words.getStyleClass().add("ktile-title");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Node action;
        if (refusal != null) {
            action = locked("kept", refusal);
        } else {
            Button delete = ghost("delete…");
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
        setTitle("delete " + account.name() + "?");
        Toggles<String> home = new Toggles<>(List.of(new Option<>("home", Glyph.Kind.FOLDER, "its home too",
                account.home(), RED)), List.of(), (value, on) -> { });
        section("what goes", "it can no longer sign in; its keys, crontab and processes go with it. files it owns "
                + "elsewhere stay, owned by a number.", home);
        Field typed = Field.text("type " + account.name() + " to be sure", account.name(), "");
        section("to be sure", typed);
        secondary("back", () -> {
            setTitle(account.name());
            clearActions();
            showSettings();
        });
        Button delete = primary("delete it", () -> {
            say(Tone.WORKING, "deleting " + account.name());
            changes.delete(home.isOn("home"), trouble -> answer(trouble, account.name() + " is gone"));
        });
        delete.setDisable(true);
        typed.input().textProperty().addListener((observable, before, now) ->
                delete.setDisable(!now.strip().equals(account.name())));
        typed.input().requestFocus();
    }

    // Small pieces

    private void answer(String trouble, String done) {
        say(trouble == null ? Tone.DONE : Tone.PROBLEM, trouble == null ? done : trouble);
    }

    private static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        return label;
    }

    static javafx.scene.control.ToggleButton chip(String text) {
        javafx.scene.control.ToggleButton chip = new javafx.scene.control.ToggleButton(text);
        chip.getStyleClass().add("service-chip");
        chip.setFocusTraversable(false);
        chip.setMnemonicParsing(false);
        return chip;
    }
}
