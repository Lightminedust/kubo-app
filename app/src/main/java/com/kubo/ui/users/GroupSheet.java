package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.model.users.Account;
import com.kubo.model.users.Group;
import com.kubo.model.users.Memberships;
import com.kubo.model.users.Sharing;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Face;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import javafx.geometry.Pos;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** One group: who is in it, put in and taken out from here; for one that people made, the folder it shares. */
final class GroupSheet extends Sheet {

    /** What it asks of the screen, which says on it how it goes and shows it the next reading. */
    interface Hands {
        void member(Account account, Group group, boolean add);

        void create(String name);

        void delete(Group group);

        void endAll(Account account);

        /** Opens the server's folders over the window, to walk to the folder rather than type it. */
        void browse(String start, Consumer<String> chosen);

        /**
         * Reads what a folder is: owner, group, rights, how many things in it; null when it is not one.
         *
         * @param unread told why, when the server did not say
         */
        void facts(String path, Consumer<Sharing.Facts> done, Consumer<String> unread);

        /** Gives the folder to the group; told null once done, or what went wrong. */
        void share(Sharing sharing, Consumer<String> done);
    }

    private enum Step { NEW, MEMBERS, ADD, FOLDER }

    private final boolean may;
    private final Hands hands;
    private UsersReport report;
    /** Empty until it is made. */
    private String name;
    private Step step;
    /** The services too are offered. */
    private boolean services;
    private Sharing.Facts facts;
    private final RouteStrip route = new RouteStrip();

    /** @param group the one to show, or null to make one */
    GroupSheet(UsersReport report, Group group, boolean may, Hands hands, Runnable onClose) {
        super(group == null ? t("new group") : group.name(), onClose);
        pin(route);
        this.report = report;
        this.may = may;
        this.hands = hands;
        this.name = group == null ? "" : group.name();
        go(group == null ? Step.NEW : Step.MEMBERS);
    }

    private Group group() {
        return report.group(name);
    }

    /** After a reading. A step where something is typed is left alone. */
    void show(UsersReport read) {
        report = read;
        if (step == Step.NEW && !name.isEmpty() && group() != null) {
            go(Step.ADD);
        } else if (step == Step.MEMBERS || step == Step.ADD) {
            go(group() == null ? Step.NEW : Step.MEMBERS);
        }
    }

    private void go(Step to) {
        step = to;
        clearBody();
        clearActions();
        setSubtitle("");
        switch (to) {
            case NEW -> create();
            case MEMBERS -> members();
            case ADD -> add();
            case FOLDER -> folder();
        }
        body().setDisable(false);
    }

    void working(String what) {
        body().setDisable(true);
        say(Tone.WORKING, what);
    }

    void failed(String trouble) {
        body().setDisable(false);
        say(Tone.PROBLEM, trouble);
        if (primaryButton() != null) {
            primaryButton().setDisable(false);
        }
    }

    void done() {
        say(Tone.NOTE, "");
    }

    // Who is in it

    private void members() {
        Group group = group();
        Memberships all = Memberships.of(report);
        List<Memberships.Link> links = all.of(group);
        Group.Kind kind = report.kindOf(group);
        setTitle(group.name());
        setSubtitle("gid " + group.gid());
        draw(group.name(), group, null, null);
        List<HBox> lines = new ArrayList<>();
        for (Memberships.Link link : links) {
            Account account = link.account();
            HBox line = line(who(account));
            String said = switch (link.state()) {
                case PRIMARY -> t("its own group");
                case WAITS -> t("from its next sign in");
                case LINGERING -> t("taken out, its sessions keep it");
                case MEMBER -> "";
            };
            if (!said.isEmpty()) {
                line.getChildren().add(tone(quiet(said), link.state() == Memberships.State.PRIMARY ? "" : "warn"));
            }
            if (may && link.state() == Memberships.State.LINGERING) {
                line.getChildren().add(link(t("end its sessions"), () -> hands.endAll(account)));
            } else if (may && link.state() != Memberships.State.PRIMARY) {
                line.getChildren().add(link(t("take out"), () -> hands.member(account, group, false)));
            }
            lines.add(line);
        }
        add(lines.isEmpty() ? words(t("nobody")) : lines(lines));
        if (!may) {
            return;
        }
        if (kind != Group.Kind.SYSTEM && !all.openTo(group).isEmpty()) {
            primary(t("add somebody"), () -> go(Step.ADD));
        }
        if (kind == Group.Kind.PROJECT) {
            secondary(t("share a folder"), () -> go(Step.FOLDER));
            if (links.isEmpty() && report.account(group.name()) == null) {
                secondary(t("delete the group"), () -> hands.delete(group)).getStyleClass().add("page-link-danger");
            }
        }
    }

    /**
     * Who is in it, and what that opens.
     *
     * @param folder the one it is given, or null for what it opens now
     * @param rights what may be done there, with a folder
     */
    private void draw(String called, Group group, String folder, String rights) {
        List<Person> people = group == null ? List.of() : Memberships.of(report).of(group).stream().map(link -> Person.of(report, link
                .account())).toList();
        Group.Kind kind = group == null ? Group.Kind.PROJECT : report.kindOf(group);
        RouteStrip.Stop chip = RouteStrip.chip(called.isEmpty() ? "…" : called, GroupsMap.colour(kind), "");
        List<RouteStrip.Stop> all = new ArrayList<>(List.of(RouteStrip.faces(people, people.isEmpty() ? t("nobody") : ""), chip));
        if (folder != null) {
            all.add(RouteStrip.folder(folder.isBlank() ? "/srv/…" : folder, MapSigns.GREEN).over(rights));
        } else if (group != null && group.asRoot()) {
            all.add(RouteStrip.root(group.sudoGroup() ? t("sudo, its password") : t("as strong as root")));
        } else if (group != null && !group.opens().isEmpty()) {
            all.add(RouteStrip.chip(AccountWords.opens(group), FineSigns.BLUE, ""));
        }
        route.waits(all, people.isEmpty() ? 1 : folder != null && folder.isBlank() ? 2 : -1);
    }

    private HBox who(Account account) {
        HBox who = new HBox(14, Face.still(account.name(), 24, Person.of(report, account).look()), name(account.name()));
        who.setAlignment(Pos.CENTER_LEFT);
        who.setMinWidth(USE_PREF_SIZE);
        return who;
    }

    private void add() {
        Group group = group();
        setTitle(t("add to {0}", group.name()));
        draw(group.name(), group, null, null);
        List<Account> open = Memberships.of(report).openTo(group);
        List<HBox> lines = new ArrayList<>();
        for (Account account : open) {
            // A service seldom joins a group: they wait behind one word.
            if (services || !report.service(account)) {
                lines.add(pick(line(who(account), quiet(Person.of(report, account).can())), () -> hands.member(account, group, true)));
            }
        }
        add(lines.isEmpty() ? words(t("nobody else")) : lines(lines));
        secondary(t("back"), () -> go(Step.MEMBERS));
        long left = services ? 0 : open.stream().filter(report::service).count();
        if (left > 0) {
            secondary(left == 1 ? t("1 service too") : t("{0} services too", left), () -> {
                services = true;
                go(Step.ADD);
            });
        }
    }

    // A new one

    private void create() {
        setTitle(t("new group"));
        Field called = Field.text(null, "", "");
        section(t("name"), called);
        draw("", null, null, null);
        primary(t("make it"), () -> {
            String wanted = called.text().strip();
            String trouble = !wanted.matches("^[a-z_][a-z0-9_.-]{0,31}$") ? t("small letters, digits, dots, dashes and underscores")
                    : report.group(wanted) != null || report.account(wanted) != null ? t("{0} is taken", wanted) : "";
            called.say(trouble, false);
            if (trouble.isEmpty()) {
                name = wanted;
                hands.create(wanted);
            }
        }).setDisable(true);
        called.input().textProperty().addListener((observable, before, now) -> {
            primaryButton().setDisable(now.isBlank());
            draw(now.strip(), null, null, null);
        });
        called.input().setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                primaryButton().fire();
                event.consume();
            }
        });
        javafx.application.Platform.runLater(() -> called.input().requestFocus());
    }

    // The folder it shares

    private Field path;
    private VBox rights;
    private Segments<Boolean> writes;

    private void folder() {
        Group group = group();
        facts = null;
        setTitle(t("a folder for {0}", group.name()));
        path = Field.text(null, "/srv/…", "");
        HBox where = new HBox(18, path, link(t("browse"), () -> hands.browse(path.text().isBlank() ? "/srv" : path.text().strip(), chosen -> {
            path.input().setText(chosen);
            read();
        })));
        HBox.setHgrow(path, Priority.ALWAYS);
        where.setAlignment(Pos.CENTER_LEFT);
        path.input().setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                read();
                event.consume();
            }
        });
        path.input().focusedProperty().addListener((observable, before, now) -> {
            if (!now) {
                read();
            }
        });
        path.input().textProperty().addListener((observable, before, now) -> picture());
        section(t("folder"), where);
        writes = new Segments<>(List.of(new Cell<>(true, t("read and write")), new Cell<>(false, t("read only"))), true, picked -> rights());
        section(t("its members"), writes);
        Check inherit = new Check(t("what is made in it later belongs to {0} too", group.name()), "", true, on -> { });
        section(t("later"), inherit);
        rights = new VBox();
        add(rights);
        rights();
        secondary(t("back"), () -> go(Step.MEMBERS));
        primary(t("give it to {0}", group.name()), () -> {
            String refusal = Sharing.refusal(path.text());
            if (refusal != null || facts == null) {
                path.say(refusal != null ? refusal : t("not a folder"), false);
                return;
            }
            Sharing sharing = new Sharing(path.text().strip(), group.name(), writes.chosen(), inherit.on());
            say(Tone.WORKING, t("sending"));
            hands.share(sharing, trouble -> {
                if (trouble == null) {
                    say(Tone.DONE, t("{0} belongs to {1}", sharing.folder(), group.name()));
                    read();
                } else {
                    failed(trouble);
                }
            });
        });
    }

    /** Reads the folder typed or chosen. */
    private void read() {
        String text = path.text().strip();
        String refusal = Sharing.refusal(text);
        if (refusal != null) {
            path.say(text.isEmpty() ? "" : refusal, false);
            tell(null);
            return;
        }
        path.say(t("reading"), true);
        hands.facts(text, read -> {
            tell(read == null || !read.folder() ? null : read);
            path.say(facts == null ? t("not a folder") : facts.more() ? t("more than {0} things", facts.entries()) : facts.entries() == 1
                    ? t("1 thing") : t("{0} things", facts.entries()), facts != null);
        }, why -> path.say(why, false));
    }

    private void tell(Sharing.Facts read) {
        facts = read;
        rights();
    }

    private void picture() {
        draw(name, group(), path.text().strip(), writes.chosen() ? t("read and write") : t("read only"));
    }

    /** Who may do what in it, and what that becomes for the group. */
    private void rights() {
        picture();
        if (facts == null) {
            show(rights, false);
            return;
        }
        List<HBox> lines = new ArrayList<>();
        String[] who = {t("owner"), t("group"), t("others")};
        for (int i = 0; i < who.length; i++) {
            String before = facts.rights(i);
            HBox line = line(quiet(who[i]));
            if (i == 1) {
                // On a folder it can always be entered.
                String after = (writes.chosen() ? "rw" : "r-") + "x";
                line.getChildren().addAll(quiet(facts.group() + "  " + before + "  →"), words(name + "  " + after));
            } else {
                line.getChildren().add(words((i == 0 ? facts.owner() + "  " : "") + before));
            }
            line.setPadding(new javafx.geometry.Insets(6, 0, 6, 0));
            lines.add(line);
        }
        rights.getChildren().setAll(lines(lines));
        show(rights, true);
    }

    /** Only for the previews: one of its steps, with a folder already read. */
    void stepForPreview(boolean add, String folder, Sharing.Facts read) {
        if (folder == null) {
            go(add ? Step.ADD : Step.MEMBERS);
            return;
        }
        go(Step.FOLDER);
        path.input().setText(folder);
        tell(read);
        path.say(t("{0} things", read.entries()), true);
    }
}
