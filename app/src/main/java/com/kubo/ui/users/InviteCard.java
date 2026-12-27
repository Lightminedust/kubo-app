package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Face;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.users.UserService.Invitation;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Lets somebody in: their name on GitHub is enough, for the keys and for the account. What they can do, for how long, and what
 * there is to send them once it is made.
 */
final class InviteCard extends Sheet {

    private enum By { GITHUB, KEY, PASSWORD, NOTHING }

    /**
     * What there is to say to somebody who is let in.
     *
     * @param last the last whole day it works, null when it has no end
     */
    record Letter(String name, String host, int port, List<String> prints, LocalDate last, boolean password) {
    }

    private final UsersReport report;
    private final Runnable onClose;
    private final Consumer<Invitation> onMake;
    private final RouteStrip route = new RouteStrip();
    private final GitHubPick github;
    private final Field name = Field.text(null, "alex", "");
    private final Segments<By> by;
    private final TextArea key = new TextArea();
    private final Field pasted = new Field(null, key);
    private final Segments<String> can;
    private final PasswordCard.Twice secret = new PasswordCard.Twice(this::update);
    private final Segments<Integer> until;
    private final Segments<String> shells;
    private final VBox comes;
    private final VBox hubbed;
    private final VBox named;
    private final VBox typed;
    private final Button other = link(t("another name here"), this::otherName);
    private Button without;
    /** Whether GitHub is where the keys come from; without it a key is pasted, or a password is given. */
    private boolean hub = true;
    /** The name on the server is asked for apart from the one on GitHub. */
    private boolean apart;
    /** The name was put by the card itself, from what was found: it changes with it. */
    private String suggested = "";
    /** All it asks for is there. */
    private boolean ready;

    InviteCard(UsersReport report, GitHubPick.Source source, Runnable onClose, Consumer<Invitation> onMake) {
        super(t("invite someone"), onClose);
        this.report = report;
        this.onClose = onClose;
        this.onMake = onMake;

        github = new GitHubPick(source, print -> false, this::update);
        github.setOnFound(found -> {
            String safe = found.toLowerCase(Locale.ROOT);
            if (name.text().isBlank() || name.text().equals(suggested)) {
                suggested = safe;
                name.input().setText(safe);
            }
        });
        pin(route);
        hubbed = section(t("on github"), new VBox(10, github, other));
        named = section(t("name here"), name);

        by = new Segments<>(List.of(new Cell<>(By.KEY, t("a key")), new Cell<>(By.PASSWORD, t("a password")), new Cell<>(By.NOTHING, t(
                "nothing yet"))), By.KEY, picked -> update());
        key.setWrapText(true);
        key.setPrefRowCount(3);
        key.setMinHeight(28 + 3 * 19);
        key.setPromptText("ssh-ed25519 AAAAC3Nza… alex@laptop");
        comes = section(t("comes in with"), new VBox(8, by, pasted));

        List<Cell<String>> rights = new ArrayList<>();
        rights.add(new Cell<>("", t("its folder")));
        if (report.group("docker") != null) {
            rights.add(new Cell<>("docker", "docker"));
        }
        rights.add(new Cell<>("root", t("everything, as root"), "", report.sudoGroup().isEmpty() ? t("no sudo group") : null));
        can = new Segments<>(rights, "", picked -> update());
        section(t("will use"), can);
        typed = section(t("password"), secret);

        until = new Segments<>(List.of(new Cell<>(0, t("always")), new Cell<>(1, t("1 day")), new Cell<>(7, t("1 week")), new Cell<>(30, t(
                "1 month"))), 0, picked -> update());
        section(Words.context("duration", "for"), until);

        List<Cell<String>> opens = PersonSheets.shells(report, shell -> null);
        shells = new Segments<>(opens, opens.stream().map(Cell::value).filter(shell -> PersonSheets.base(shell).equals("bash")).findFirst()
                .orElse(opens.get(0).value()), picked -> update());
        section(Words.context("account", "opens"), shells);

        name.input().textProperty().addListener((observable, before, now) -> update());
        key.textProperty().addListener((observable, before, now) -> update());
        primary(t("make the account"), this::make).setDisable(true);
        without = secondary(t("no GitHub"), this::turn);
        update();
        github.field().input().requestFocus();
    }

    /** From GitHub to a key or a password of theirs, and back. */
    private void turn() {
        hub = !hub;
        without.setText(hub ? t("no GitHub") : t("with GitHub"));
        update();
        (hub ? github.field() : name).input().requestFocus();
    }

    private void otherName() {
        apart = true;
        update();
        name.input().requestFocus();
    }

    /** The first day it no longer gets in, once it was let in for this many. */
    private LocalDate end(int days) {
        return report.expiryDay().plusDays(days + 1L);
    }

    private By by() {
        return hub ? By.GITHUB : by.chosen();
    }

    private List<String> keys() {
        return switch (by()) {
            case GITHUB -> github.taken();
            case KEY -> AuthorizedKey.problem(key.getText()) == null ? List.of(key.getText().strip()) : List.of();
            case PASSWORD, NOTHING -> List.of();
        };
    }

    /** Whether a password is asked for: to come in with, or for sudo to ask. */
    private boolean typed() {
        return by() == By.PASSWORD || "root".equals(can.chosen());
    }

    private void make() {
        String wanted = name.text().strip();
        char[] password = typed() ? secret.take() : new char[0];
        primaryButton().setDisable(true);
        say(Tone.WORKING, t("creating {0}", wanted));
        List<String> groups = can.chosen().isEmpty() ? List.of() : List.of(can.chosen().equals("root") ? report.sudoGroup() : can.chosen());
        onMake.accept(new Invitation(wanted, shells.chosen(), keys(), password, groups, until.chosen() == 0 ? null : end(until.chosen())));
    }

    void failed(String trouble) {
        update();
        say(Tone.PROBLEM, trouble);
        primaryButton().setDisable(!ready);
    }

    private void update() {
        if (shells == null || without == null) {
            return;
        }
        String wanted = name.text().strip();
        String trouble = wanted.isEmpty() ? "" : !PersonSheets.NAME.matcher(wanted).matches() ? t("a-z, 0-9, - and _, a letter first")
                : report.account(wanted) != null || report.group(wanted) != null ? t("{0} is taken", wanted) : "";
        boolean found = !github.taken().isEmpty();
        // Its name on GitHub is its name here, unless it is not one or somebody has it.
        boolean asks = !hub || found && (apart || !trouble.isEmpty());
        show(hubbed, hub);
        show(named, asks);
        show(other, hub && found && !asks);
        show(comes, !hub);
        show(pasted, by() == By.KEY);
        show(typed, typed());
        name.say(trouble, false);
        String line = key.getText() == null ? "" : key.getText().strip();
        String wrong = line.isEmpty() ? null : AuthorizedKey.problem(line);
        pasted.say(line.isEmpty() ? "" : wrong != null ? wrong : AuthorizedKey.parse(0, line).label(), wrong == null);
        ready = !wanted.isEmpty() && trouble.isEmpty() && (by() == By.PASSWORD || by() == By.NOTHING || !keys().isEmpty()) && (!typed() || secret
                .good());
        say(Tone.NOTE, "");
        primaryButton().setDisable(!ready);
        draw(wanted.isEmpty() ? hub ? github.field().text().strip() : "" : wanted, ready);
    }

    /** From the internet to what they will get to, as it is chosen; what is not there yet is dim. */
    private void draw(String called, boolean whole) {
        int keys = keys().size();
        boolean refused = (by() == By.PASSWORD || by() == By.NOTHING && typed()) && report.sshd().readable() && !report.sshd().passwordsAccepted();
        // With nothing else it still comes in with the password that sudo will ask for.
        boolean none = by() == By.NOTHING && !typed();
        RouteStrip.Stop with = none ? RouteStrip.chip(t("nothing yet"), FineSigns.DEAD, "") : by() == By.PASSWORD || by() == By.NOTHING
                ? RouteStrip.password(t("password")) : RouteStrip.key(keys == 0 ? t("a key") : keys == 1 ? t("1 key") : t("{0} keys", keys));
        String end = until.chosen() == 0 ? "" : t("stops on {0}", AccountWords.day(end(until.chosen()), report));
        String home = "/home/" + (called.isEmpty() ? "…" : called);
        boolean shut = shells.chosen().equals(PersonSheets.nologin(report));
        RouteStrip.Stop to = shut ? RouteStrip.chip(t("a session"), MapSigns.GREEN, "") : switch (can.chosen()) {
            case "root" -> RouteStrip.root(t("sudo, its password"));
            case "docker" -> RouteStrip.root(t("by {0}", "docker"));
            default -> RouteStrip.folder(home, MapSigns.GREEN);
        };
        List<RouteStrip.Stop> all = List.of(RouteStrip.earth(t("internet")), with, refused ? RouteStrip.gate(FineSigns.FAULT, t(
                "ssh refuses it")) : Routes.gate(report, end), RouteStrip.face(called.isEmpty() ? "?" : called, called.isEmpty() ? Face.Look.OFF
                : Face.Look.AWAKE), to);
        if (refused || whole && none) {
            route.show(all, 2);
        } else if (whole) {
            route.show(all, shut ? 4 : -1);
        } else {
            route.waits(all, by() == By.PASSWORD ? secret.good() ? 3 : 1 : keys == 0 ? 1 : 3);
        }
    }

    // What is sent to them

    /** The account is there: what is left is to tell them. */
    void made(Letter letter, String trouble) {
        clearBody();
        clearActions();
        setTitle(t("{0} may come in", letter.name()));
        TextArea words = new TextArea(words(letter));
        words.setWrapText(true);
        words.setPrefRowCount(1);
        words.setMinHeight(28 + 19 * (words.getText().lines().mapToInt(line -> 1 + line.length() / 60).sum()));
        section(t("to send"), new Field(null, words));
        primary(t("copy"), () -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(words.getText());
            Clipboard.getSystemClipboard().setContent(content);
            say(Tone.DONE, t("copied"));
        });
        secondary(t("close"), onClose);
        say(trouble == null ? Tone.NOTE : Tone.PROBLEM, trouble == null ? "" : t("the account is made, but: {0}", trouble));
    }

    static String words(Letter letter) {
        List<String> all = new ArrayList<>();
        all.add(t("Your access to the server is ready:"));
        all.add("");
        all.add("ssh " + (letter.port() == 22 || letter.port() <= 0 ? "" : "-p " + letter.port() + " ") + letter.name() + "@" + letter
                .host());
        if (letter.password()) {
            all.add("");
            all.add(t("I will give you the password another way."));
        }
        if (!letter.prints().isEmpty()) {
            all.add("");
            all.add(letter.prints().size() == 1 ? t("The first time, ssh shows the key of the server. It has to be:")
                    : t("The first time, ssh shows the key of the server. It has to be one of these:"));
            all.addAll(letter.prints());
        }
        if (letter.last() != null) {
            all.add("");
            all.add(t("It works until {0} included.", letter.last().format(DateTimeFormatter.ofPattern("d MMMM yyyy", Words.french()
                    ? Locale.FRENCH : Locale.ENGLISH))));
        }
        return String.join("\n", all);
    }

    /** Only for the previews: no key and no password. */
    void nothingForPreview(String called) {
        turn();
        name.input().setText(called);
        by.choose(By.NOTHING);
        update();
    }

    /** Only for the previews: the name typed, and what was found under it. */
    void fillForPreview(String called, List<String> keys) {
        github.field().input().setText(called);
        github.found(called, keys, null);
        update();
    }
}
