package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.users.Account;
import com.kubo.model.users.Lockout;
import com.kubo.model.users.Login;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.users.RouteStrip.Chip;
import com.kubo.users.SshdFiles;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/** What ssh lets in: passwords or keys alone, root or not. And who tried without a way in. */
final class DoorSheet extends Sheet {

    interface Hands {
        /**
         * Changes how ssh lets in.
         *
         * @param passwords whether passwords get in, or null to leave that as it is
         * @param root      PermitRootLogin as it should be, or null
         * @param done      told null once it took, or what went wrong
         */
        void set(Boolean passwords, String root, Consumer<String> done);

        /** Reads as root what the account may not see, or null when that would say nothing more. */
        Runnable read();
    }

    private static final int MOST = 60;
    /** How many of the names that were tried are told. */
    private static final int NAMES = 4;

    private final UsersReport report;
    private final Hands hands;
    private final boolean may;
    private Boolean passwords;
    private String root;
    private final RouteStrip route = new RouteStrip();
    private Segments<Boolean> typed;
    private Segments<String> roots;
    private final Label without = tone(words(""), "warn");
    private final Label files = quiet("");

    /**
     * @param may       whether it may be changed from here
     * @param passwords what is proposed from the start, or null for what is
     * @param root      the same for root
     */
    DoorSheet(UsersReport report, boolean may, Boolean passwords, String root, Hands hands, Runnable onClose) {
        super(t("ssh door"), onClose);
        this.report = report;
        this.hands = hands;
        SshdSettings sshd = report.sshd();
        this.may = may && sshd.readable() && sshd.dropIns();
        this.passwords = passwords == null ? sshd.passwordsAccepted() : passwords;
        this.root = root == null ? login(sshd.rootLogin()) : root;
        door();
    }

    /** The three answers there are, whatever sshd calls them. */
    private static String login(String value) {
        return value.equals("no") || value.equals("yes") ? value : "prohibit-password";
    }

    private void door() {
        SshdSettings sshd = report.sshd();
        clearBody();
        clearActions();
        setTitle(t("ssh door"));
        setSubtitle("");
        pin(route);
        if (!sshd.readable()) {
            Runnable read = hands.read();
            route.waits(List.of(RouteStrip.earth(t("internet")), Routes.gate(report).under(t("to read as root"), Flow.MUTED), inside(false)), 1);
            tried();
            if (read != null) {
                primary(t("become root"), read);
            }
            return;
        }
        String keep = Lockout.passwordsOff(report);
        String stay = Lockout.rootLoginOff(report);
        typed = new Segments<>(List.of(new Cell<>(false, t("a key"), "", sshd.passwordsAccepted() ? keep : null), new Cell<>(true, t(
                "a key or a password"))), passwords, picked -> {
                    passwords = picked;
                    update();
                });
        section(Words.context("people", "come in with"), typed);
        roots = new Segments<>(List.of(new Cell<>("no", t("never"), "", login(sshd.rootLogin()).equals("no") ? null : stay), new Cell<>(
                "prohibit-password", t("with a key")), new Cell<>("yes", t("with a password too"))), root, picked -> {
                    root = picked;
                    update();
                });
        section(t("root comes in"), roots);
        draw();
        if (!may) {
            typed.setDisable(true);
            roots.setDisable(true);
            add(quiet(sshd.dropIns() ? t("needs root") : t("sshd_config does not include sshd_config.d")));
        }
        add(without);
        add(files);
        tried();
        primary(t("apply"), this::apply);
        update();
        if (keep != null && !passwords && sshd.passwordsAccepted()) {
            // Proposed from outside, and it cannot be: the reason is told at once.
            passwords = true;
            typed.choose(true);
            typed.tell(keep, "warn");
            update();
        }
    }

    private void update() {
        SshdSettings sshd = report.sshd();
        boolean first = passwords != sshd.passwordsAccepted();
        boolean second = !root.equals(login(sshd.rootLogin()));
        List<String> out = first && !passwords ? report.withoutKeys().stream().map(Account::name).toList() : List.of();
        without.setText(out.isEmpty() ? "" : out.size() == 1 ? t("{0} has no key, and will not get in", out.get(0))
                : t("{0} have no key, and will not get in", String.join(", ", out)));
        show(without, !out.isEmpty());
        List<String> settings = new ArrayList<>();
        if (first) {
            settings.addAll(List.of("PasswordAuthentication", "KbdInteractiveAuthentication"));
        }
        if (second) {
            settings.add("PermitRootLogin");
        }
        files.setText(t("written in {0}", SshdFiles.FOLDER) + "\n" + String.join("\n", SshdFiles.places(settings)));
        show(files, !settings.isEmpty());
        primaryButton().setDisable(!may || !first && !second);
        if (root.equals("yes")) {
            roots.tell(passwords ? "" : t("with a key, while passwords are refused"), "");
        }
        draw();
    }

    /** What the door lets in, as it is chosen. */
    private void draw() {
        RouteStrip.Stop with = RouteStrip.chips(List.of(new Chip(Glyph.Kind.KEY, t("a key"), FineSigns.VIOLET, !report.sshd().keys()), new Chip(
                Glyph.Kind.LOCK, t("a password"), MapSigns.AMBER, !passwords)), "");
        route.show(List.of(RouteStrip.earth(t("internet")), with, RouteStrip.gate(passwords ? MapSigns.AMBER : MapSigns.GREEN, "ssh " + Routes
                .port(report)), inside(root.equals("no"))));
    }

    private RouteStrip.Stop inside(boolean without) {
        int many = report.everyone().size() - (report.account("root") == null ? 0 : 1);
        return RouteStrip.chips(List.of(new Chip(null, many == 1 ? t("1 account") : t("{0} accounts", many), MapSigns.CYAN, false), new Chip(null,
                "root", MapSigns.AMBER, without)), "");
    }

    private void apply() {
        SshdSettings sshd = report.sshd();
        say(Tone.WORKING, t("changing the ssh server"));
        hands.set(passwords == sshd.passwordsAccepted() ? null : passwords, root.equals(login(sshd.rootLogin())) ? null : root, trouble -> {
            if (trouble != null) {
                update();
                say(Tone.PROBLEM, trouble);
                update();
            }
        });
    }

    // Who tried

    /** How many tried in a day, and the way to who they are. */
    private void tried() {
        if (!report.failuresRead()) {
            return;
        }
        long day = report.failures().stream().filter(one -> Duration.between(one.at(), report.now()).toHours() < 24).count();
        HBox line = new HBox(14, words(day == 0 ? t("nobody in 24 h") : day == 1 ? t("1 try in 24 h") : t("{0} tries in 24 h", day)));
        line.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        if (!report.failures().isEmpty()) {
            line.getChildren().add(link(t("see"), this::who));
        }
        section(t("refused"), line);
    }

    /** Every address, the one that tried most first, with the names it tried. */
    void who() {
        clearBody();
        clearActions();
        setTitle(t("refused tries"));
        Map<String, List<Login>> by = new LinkedHashMap<>();
        report.failures().stream().sorted(Comparator.comparing(Login::at).reversed()).forEach(one -> by.computeIfAbsent(one.from(), from ->
                new ArrayList<>()).add(one));
        List<HBox> lines = by.entrySet().stream().sorted(Comparator.comparingInt((Map.Entry<String, List<Login>> one) -> one.getValue().size())
                .reversed()).limit(MOST).map(one -> address(one.getKey(), one.getValue())).toList();
        int all = report.failures().size();
        // The log is read up to so many lines: with more in it, its first days are not told.
        setSubtitle(report.comings().since() == null ? t("in 14 days") : t("since {0}", AccountWords.when(report.comings().since(), report)));
        route.show(List.of(RouteStrip.earth(by.size() == 1 ? t("1 address") : t("{0} addresses", by.size())).over(PeopleMap.times(all)), Routes
                .gate(report), inside(false)), 1);
        add(lines(lines));
        if (by.size() > MOST) {
            add(quiet(t("{0} more", by.size() - MOST)));
        }
        primary(t("back"), this::door);
    }

    private HBox address(String from, List<Login> tries) {
        Map<String, Integer> names = new TreeMap<>();
        tries.forEach(one -> names.merge(one.user().isEmpty() ? t("no name") : one.user(), 1, Integer::sum));
        List<String> tried = names.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).map(Map.Entry::getKey)
                .toList();
        // A name that is an account here is the one that counts.
        List<String> here = tried.stream().filter(name -> report.account(name) != null).limit(NAMES).toList();
        List<String> others = tried.stream().filter(name -> report.account(name) == null).limit(Math.max(0, NAMES - here.size())).toList();
        HBox said = new HBox(8);
        if (!here.isEmpty()) {
            said.getChildren().add(tone(quiet(String.join(", ", here)), "warn"));
        }
        int left = tried.size() - here.size() - others.size();
        String rest = String.join(", ", others) + (left > 0 ? " +" + left : "");
        if (!rest.isBlank()) {
            said.getChildren().add(quiet(rest.strip()));
        }
        VBox who = new VBox(3, name(from.isEmpty() ? t("at the console") : from), said);
        String times = tries.size() == 1 ? t("once") : t("{0} times", tries.size());
        VBox when = new VBox(3, words(times), quiet(t("{0} ago", AccountWords.lasted(tries.get(0).at(), report))));
        when.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
        when.setMinWidth(USE_PREF_SIZE);
        return line(who, when);
    }
}
