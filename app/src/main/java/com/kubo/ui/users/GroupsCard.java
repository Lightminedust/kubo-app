package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.model.users.Account;
import com.kubo.model.users.Group;
import com.kubo.model.users.Memberships;
import com.kubo.model.users.Sharing;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The groups of the server and who is in them, as a map read by account or by group. Every line carries what can be
 * done about it; adding opens a short list beside the map, and everything else stays out of sight until it is asked
 * for. The card takes the size of the window it is over, never more.
 */
final class GroupsCard extends KuboCard {

    interface Hands {
        void member(Account account, Group group, boolean add);

        void create(String name);

        void delete(Group group);

        void endAll(Account account);

        /** Opens what sudo does for an account over the card. */
        void restrict(Account account);

        /** Opens the server's folders over the card, to walk to the folder rather than type it. */
        void browse(String start, Consumer<String> chosen);

        /** Reads what a folder is: owner, group, rights, how many things in it; null when it is not one. */
        void facts(String path, Consumer<Sharing.Facts> done);

        /** Gives the folder to the group; told null once done, or what went wrong. */
        void share(Sharing sharing, Consumer<String> done);
    }

    /** What the panel beside the map shows; nothing until something is asked for. */
    private enum Panel { NONE, ACCOUNT, GROUP, ADD_TO_ACCOUNT, ADD_TO_GROUP, NEW_GROUP }

    private static final double PANEL = 268;

    private final GroupsNet net = new GroupsNet();
    private final Button byAccount = UsersScope.action(t("by account"), event -> turn(GroupsNet.View.ACCOUNTS));
    private final Button byGroup = UsersScope.action(t("by group"), event -> turn(GroupsNet.View.GROUPS));
    private final VBox panel = new VBox(10);
    private final ScrollPane panelScroll = new ScrollPane(panel);
    private final StackPane stage = new StackPane(net);
    private final VBox main = new VBox(10);
    private final boolean canChange;
    private final Hands hands;
    private UsersReport report;
    private GroupsNet.View view = GroupsNet.View.ACCOUNTS;
    private Panel open = Panel.NONE;
    private String account = "";
    private String group = "";
    private boolean sharing;
    /** True once the services were asked for in the list of accounts to add. */
    private boolean services;

    GroupsCard(UsersReport report, boolean canChange, Runnable onClose, Hands hands) {
        super(Glyph.Kind.PEOPLE, CYAN, t("groups"), "", onClose);
        setMark(t("group"));
        this.canChange = canChange;
        this.hands = hands;
        setPrefWidth(980);

        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox camera = new HBox(12, UsersScope.action("−", event -> net.zoomOut()),
                UsersScope.action(t("fit"), event -> net.fit()), UsersScope.action("+", event -> net.zoomIn()));
        camera.setAlignment(Pos.CENTER_RIGHT);
        HBox tools = new HBox(18, byAccount, byGroup, gap, camera);
        tools.setAlignment(Pos.CENTER_LEFT);
        if (canChange) {
            Button make = UsersScope.action(t("new group"), event -> show(Panel.NEW_GROUP));
            make.getStyleClass().add("apps-lit");
            tools.getChildren().add(make);
        }
        stage.setMinSize(0, 0);
        // Moved about, the map stays in its frame.
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(stage.widthProperty());
        clip.heightProperty().bind(stage.heightProperty());
        stage.setClip(clip);
        HBox.setHgrow(stage, Priority.ALWAYS);

        panel.setPadding(new Insets(2, 10, 8, 18));
        panelScroll.setFitToWidth(true);
        panelScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        panelScroll.getStyleClass().add("track-scroll");
        panelScroll.setMinWidth(PANEL);
        panelScroll.setPrefWidth(PANEL);
        panelScroll.setMaxWidth(PANEL);
        HBox across = new HBox(stage, panelScroll);
        across.setMinHeight(0);
        stage.setPrefHeight(420);
        main.getChildren().setAll(tools, across);
        main.setPadding(new Insets(0, 0, 14, 0));
        parentProperty().addListener((observable, before, now) -> {
            if (now instanceof Region frame) {
                frame.widthProperty().addListener(size -> fitTo(frame));
                frame.heightProperty().addListener(size -> fitTo(frame));
                fitTo(frame);
            }
        });
        showMain();
        show(report);
    }

    /** As large as the window it is over allows, and never larger. */
    private void fitTo(Region frame) {
        if (frame.getWidth() < 1 || frame.getHeight() < 1) {
            return;
        }
        setPrefWidth(Math.max(520, Math.min(1180, frame.getWidth() - 72)));
        stage.setPrefHeight(Math.max(160, Math.min(600, frame.getHeight() - 224)));
        panelScroll.setPrefHeight(stage.getPrefHeight());
    }

    private void showMain() {
        sharing = false;
        clearBody();
        clearActions();
        showBody(false);
        setTitle(t("groups"));
        pin(main);
    }

    /** Draws a reading, keeping what was open when it is still there. */
    void show(UsersReport read) {
        report = read;
        net.setBusy(false);
        boolean onAccount = open == Panel.ACCOUNT || open == Panel.ADD_TO_ACCOUNT;
        boolean onGroup = open == Panel.GROUP || open == Panel.ADD_TO_GROUP;
        if (onAccount && read.account(account) == null || onGroup && read.group(group) == null) {
            open = Panel.NONE;
        }
        if (open == Panel.NEW_GROUP && !group.isEmpty() && read.group(group) != null) {
            // The group just made: shown, with who to put in it.
            view = GroupsNet.View.GROUPS;
            open = Panel.ADD_TO_GROUP;
        }
        if (sharing) {
            return;
        }
        if (open == Panel.NEW_GROUP) {
            // A name being typed is left alone: only the map is drawn again.
            panel.setDisable(false);
            drawMap();
            return;
        }
        draw();
    }

    private void turn(GroupsNet.View to) {
        view = to;
        open = Panel.NONE;
        draw();
    }

    /** Opens a panel beside the map, or closes it when it is the one open already. */
    private void show(Panel which) {
        open = open == which ? Panel.NONE : which;
        if (which == Panel.NEW_GROUP) {
            group = "";
        }
        draw();
    }

    private void showFor(Panel which, Account of, Group in) {
        String name = of == null ? "" : of.name();
        String to = in == null ? "" : in.name();
        boolean same = open == which && account.equals(name) && group.equals(to);
        account = name;
        group = to;
        services = false;
        open = same ? Panel.NONE : which;
        draw();
    }

    private void draw() {
        drawMap();
        drawPanel();
    }

    private void drawMap() {
        byAccount.getStyleClass().remove("tab-on");
        byGroup.getStyleClass().remove("tab-on");
        (view == GroupsNet.View.ACCOUNTS ? byAccount : byGroup).getStyleClass().add("tab-on");
        boolean onAccount = open == Panel.ACCOUNT || open == Panel.ADD_TO_ACCOUNT;
        boolean onGroup = open == Panel.GROUP || open == Panel.ADD_TO_GROUP;
        net.show(report, view, onAccount ? "account:" + account : onGroup ? "group:" + group : "", canChange,
                netHands());
    }

    private GroupsNet.Hands netHands() {
        return new GroupsNet.Hands() {
            @Override
            public void pick(Account picked) {
                showFor(Panel.ACCOUNT, picked, null);
            }

            @Override
            public void pick(Group picked) {
                showFor(Panel.GROUP, null, picked);
            }

            @Override
            public void remove(Memberships.Link link) {
                if (link.state() == Memberships.State.LINGERING) {
                    hands.endAll(link.account());
                } else {
                    hands.member(link.account(), link.group(), false);
                }
            }

            @Override
            public void restrict(Account of) {
                hands.restrict(of);
            }

            @Override
            public void folder(Group of) {
                showSharing(of);
            }

            @Override
            public void addTo(Account of) {
                showFor(Panel.ADD_TO_ACCOUNT, of, null);
            }

            @Override
            public void addTo(Group of) {
                showFor(Panel.ADD_TO_GROUP, null, of);
            }
        };
    }

    void failed(String trouble) {
        net.setBusy(false);
        panel.setDisable(false);
        say(Tone.PROBLEM, trouble);
    }

    void working(String what) {
        net.setBusy(true);
        panel.setDisable(true);
        say(Tone.WORKING, what);
    }

    void done(String what) {
        say(Tone.DONE, what);
    }

    /** Only for the previews: a view, and what is open beside it. */
    void openForPreview(boolean groups, String addTo, String picked) {
        view = groups ? GroupsNet.View.GROUPS : GroupsNet.View.ACCOUNTS;
        if (addTo != null) {
            showFor(groups ? Panel.ADD_TO_GROUP : Panel.ADD_TO_ACCOUNT, groups ? null : report.account(addTo),
                    groups ? report.group(addTo) : null);
        } else if (picked != null) {
            showFor(groups ? Panel.GROUP : Panel.ACCOUNT, groups ? null : report.account(picked),
                    groups ? report.group(picked) : null);
        } else {
            draw();
        }
    }

    GroupsNet netForPreview() {
        return net;
    }

    // The panel

    private void drawPanel() {
        panel.setDisable(false);
        panel.getChildren().clear();
        boolean shown = open != Panel.NONE;
        panelScroll.setVisible(shown);
        panelScroll.setManaged(shown);
        if (!shown) {
            return;
        }
        Memberships all = Memberships.of(report);
        Account of = report.account(account);
        Group in = report.group(group);
        switch (open) {
            case ADD_TO_ACCOUNT -> {
                panelHead(t("add {0} to", of.name()));
                List<Group> groups = new ArrayList<>(all.openTo(of));
                // The ones that give root come last: never the first under the pointer.
                groups.sort(java.util.Comparator.comparing(Group::asRoot));
                for (Group each : groups) {
                    Group.Kind kind = report.kindOf(each);
                    panel.getChildren().add(actionTile(GroupsNet.signOf(each), each.name(),
                            GroupsNet.gives(each, kind), GroupsNet.colourOf(kind), null,
                            () -> hands.member(of, each, true)));
                }
            }
            case ADD_TO_GROUP -> {
                panelHead(t("add to {0}", in.name()));
                // A service seldom joins a group: they wait behind one line.
                List<Account> accounts = all.openTo(in);
                accounts.stream().filter(each -> services || !report.service(each))
                        .forEach(each -> panel.getChildren().add(accountTile(each, in)));
                long left = services ? 0 : accounts.stream().filter(report::service).count();
                if (left > 0) {
                    panel.getChildren().add(UsersScope.action(left == 1 ? t("+ 1 service")
                            : t("+ {0} services", left), event -> {
                                services = true;
                                drawPanel();
                            }));
                }
            }
            case ACCOUNT -> accountPanel(all, of);
            case GROUP -> groupPanel(all, in);
            case NEW_GROUP -> newGroupPanel();
            default -> { }
        }
    }

    private Node accountTile(Account each, Group in) {
        return actionTile(Glyph.Kind.USER, each.name(), report.service(each) ? t("service") : "uid " + each.uid(),
                UsersBoard.colour(each), null, () -> hands.member(each, in, true));
    }

    private void panelHead(String words) {
        Label title = new Label(words);
        title.getStyleClass().add("kpanel-name");
        title.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Button close = UsersScope.action("×", event -> show(open));
        HBox row = new HBox(8, title, gap, close);
        row.setAlignment(Pos.CENTER_LEFT);
        panel.getChildren().add(row);
    }

    private void accountPanel(Memberships all, Account of) {
        panelHead(of.name());
        List<Memberships.Link> links = all.of(of);
        panel.getChildren().add(line(of.root() ? t("every right") : links.isEmpty() ? t("no group")
                : String.join(", ", links.stream().map(link -> link.group().name()).toList())));
        if (!canChange || of.root()) {
            return;
        }
        if (!all.openTo(of).isEmpty()) {
            Button add = UsersScope.action(t("add to a group"), event -> showFor(Panel.ADD_TO_ACCOUNT, of, null));
            add.getStyleClass().add("apps-lit");
            panel.getChildren().add(add);
        }
        panel.getChildren().add(UsersScope.action(t("restrict sudo"), event -> hands.restrict(of)));
    }

    private void groupPanel(Memberships all, Group in) {
        Group.Kind kind = report.kindOf(in);
        panelHead(in.name());
        panel.getChildren().add(line(GroupsNet.gives(in, kind) + "  ·  gid " + in.gid()));
        List<Memberships.Link> links = all.of(in);
        panel.getChildren().add(line(links.isEmpty() ? t("nobody")
                : String.join(", ", links.stream().map(link -> link.account().name()).toList())));
        if (!canChange) {
            return;
        }
        if (!all.openTo(in).isEmpty() && kind != Group.Kind.SYSTEM) {
            Button add = UsersScope.action(t("add an account"), event -> showFor(Panel.ADD_TO_GROUP, null, in));
            add.getStyleClass().add("apps-lit");
            panel.getChildren().add(add);
        }
        if (kind == Group.Kind.PROJECT) {
            panel.getChildren().add(UsersScope.action(t("give it a folder"), event -> showSharing(in)));
        }
        boolean deletable = kind == Group.Kind.PROJECT && links.isEmpty() && report.account(in.name()) == null;
        if (deletable) {
            Button delete = UsersScope.action(t("delete the group"), event -> hands.delete(in));
            delete.getStyleClass().add("port-danger");
            panel.getChildren().add(delete);
        }
    }

    private void newGroupPanel() {
        panelHead(t("new group"));
        Field name = Field.text(null, t("its name"), "");
        Button make = small(t("make it"), () -> {
            String wanted = name.text().strip();
            if (!wanted.matches("^[a-z_][a-z0-9_.-]{0,31}$")) {
                name.say(t("small letters, digits, dots, dashes and underscores"), false);
                return;
            }
            if (report.group(wanted) != null || report.account(wanted) != null) {
                name.say(t("{0} is taken", wanted), false);
                return;
            }
            name.say("", true);
            group = wanted;
            hands.create(wanted);
        });
        if (name.input() instanceof javafx.scene.control.TextField field) {
            field.setOnAction(event -> make.fire());
        }
        panel.getChildren().addAll(name, make);
        javafx.application.Platform.runLater(() -> name.input().requestFocus());
    }

    // A folder given to the group

    /** The card turns into the step that gives a folder to the group, the rights drawn before and after. */
    private void showSharing(Group group) {
        sharing = true;
        clearBody();
        showBody(true);
        setTitle(t("a folder for {0}", group.name()));
        setSubtitle("");
        FolderRights rights = new FolderRights(group);
        pin(rights);
        Field path = Field.text(t("folder"), "/srv/…", "");
        Button browse = UsersScope.action(t("browse"), event -> hands.browse(path.text().isBlank() ? "/srv"
                : path.text().strip(), chosen -> {
                    path.input().setText(chosen);
                    read(path, rights);
                }));
        HBox where = new HBox(10, path, browse);
        HBox.setHgrow(path, Priority.ALWAYS);
        where.setAlignment(Pos.BOTTOM_LEFT);
        if (path.input() instanceof javafx.scene.control.TextField field) {
            field.setOnAction(event -> read(path, rights));
        }
        path.input().focusedProperty().addListener((observable, before, now) -> {
            if (!now) {
                read(path, rights);
            }
        });
        add(where);
        Choice<Boolean> write = new Choice<>(List.of(
                new Option<>(true, Glyph.Kind.FILE, t("read and write"), "g+rwX", GREEN),
                new Option<>(false, Glyph.Kind.EYE, t("read only"), "g+rX", CYAN)),
                true, value -> rights.change(value, null));
        section(t("its members"), write);
        Toggles<String> inherit = new Toggles<>(List.of(new Option<>("inherit", Glyph.Kind.PEOPLE,
                t("new files stay {0}'s", group.name()), "g+s", GREEN)), List.of("inherit"),
                (value, on) -> rights.change(null, on));
        add(inherit);
        clearActions();
        secondary(t("back"), () -> {
            say(Tone.NOTE, "");
            showMain();
            draw();
        });
        primary(t("give it to {0}", group.name()), () -> {
            String refusal = Sharing.refusal(path.text());
            if (refusal != null) {
                path.say(refusalWords(refusal), false);
                return;
            }
            if (rights.facts == null) {
                path.say(t("not a folder"), false);
                return;
            }
            Sharing sharing = new Sharing(path.text().strip(), group.name(), write.chosen(),
                    inherit.isOn("inherit"));
            Button go = primaryButton();
            go.setDisable(true);
            say(Tone.WORKING, t("sending"));
            hands.share(sharing, trouble -> {
                go.setDisable(false);
                say(trouble == null ? Tone.DONE : Tone.PROBLEM, trouble == null
                        ? t("{0} belongs to {1}", sharing.folder(), group.name()) : trouble);
                if (trouble == null) {
                    read(path, rights);
                }
            });
        });
    }

    /** Reads the folder typed or chosen, and draws its rights. */
    private void read(Field path, FolderRights rights) {
        String text = path.text().strip();
        String refusal = Sharing.refusal(text);
        if (refusal != null) {
            path.say(text.isEmpty() ? "" : refusalWords(refusal), false);
            rights.show(text, null);
            return;
        }
        path.say(t("reading"), true);
        hands.facts(text, facts -> {
            rights.show(text, facts);
            if (facts == null || !facts.folder()) {
                path.say(t("not a folder"), false);
                return;
            }
            path.say("", true);
            long count = facts.entries();
            say(Tone.NOTE, (facts.more() ? t("more than {0} things", count) : count == 1 ? t("1 thing")
                    : t("{0} things", count)) + "  ·  " + facts.owner() + ":" + facts.group());
        });
    }

    private static String refusalWords(String refusal) {
        String inside = "a folder inside ";
        return refusal.startsWith(inside) ? t("a folder inside {0}", refusal.substring(inside.length())) : t(refusal);
    }

    /** Only for the previews: the step that gives a folder, with a folder already read. */
    void sharingForPreview(String group, String folder, Sharing.Facts facts) {
        showSharing(report.group(group));
        for (javafx.scene.Node node : body().getChildren()) {
            if (node instanceof HBox row && !row.getChildren().isEmpty() && row.getChildren().get(0) instanceof Field f) {
                f.input().setText(folder);
            }
        }
        if (pinnedPicture() instanceof FolderRights rights) {
            rights.show(folder, facts);
            rights.freeze(1);
        }
        say(Tone.NOTE, t("{0} things", facts.entries()) + "  ·  " + facts.owner() + ":" + facts.group());
    }

    /**
     * Who may do what in the folder, before and after: the owner, the group, everybody else, each with its three
     * rights lit or not, and the folder on the right. The group's line shows the group that takes it over and the
     * rights it gets; the mark that passes the group on to new files is drawn on the folder.
     */
    private static final class FolderRights extends Flow {

        private final Group group;
        private String path = "";
        private Sharing.Facts facts;
        private boolean write = true;
        private boolean inherit = true;

        FolderRights(Group group) {
            super(118);
            this.group = group;
        }

        void show(String path, Sharing.Facts facts) {
            this.path = path == null ? "" : path;
            this.facts = facts == null || !facts.folder() ? null : facts;
            paint();
        }

        void change(Boolean write, Boolean inherit) {
            if (write != null) {
                this.write = write;
            }
            if (inherit != null) {
                this.inherit = inherit;
            }
            paint();
        }

        @Override
        protected void paint(GraphicsContext gc, double w, double h, double t) {
            double boxW = Math.min(200, w * 0.32);
            double boxX = w - boxW - 14;
            double middle = h / 2;
            String[] who = {t("owner"), t("group"), t("others")};
            for (int i = 0; i < 3; i++) {
                double y = 24 + i * 34;
                String before = facts == null ? "---" : facts.rights(i);
                String after = before;
                String name = facts == null ? "" : i == 0 ? facts.owner() : i == 1 ? facts.group() : "";
                String newName = name;
                if (i == 1) {
                    newName = group.name();
                    // g+rwX or g+rX on a folder: it can always be entered.
                    after = (write ? "rw" : "r-") + "x";
                }
                boolean changes = facts != null && i == 1 && (!after.equals(before) || !newName.equals(name));
                text(gc, who[i], 12, y - 6, MUTED);
                text(gc, fit(name, 90, 6.4), 12, y + 7, i == 1 && changes ? QUIET : TEXT);
                pips(gc, 112, y, before, i == 1 && changes ? QUIET : KuboCard.LIGHT);
                if (changes) {
                    text(gc, "→", 160, y, KuboCard.GREEN);
                    pips(gc, 180, y, after, KuboCard.GREEN);
                    text(gc, fit(newName, boxX - 260, 6.4), 228, y, KuboCard.GREEN);
                }
                Color lane = after.charAt(1) == 'w' ? KuboCard.GREEN : after.charAt(0) == 'r' ? KuboCard.CYAN : QUIET;
                boolean flows = facts != null && after.charAt(0) == 'r';
                path(gc, Math.max(250, boxX - 70), y, boxX - 4, middle, lane, flows && i == 1, t, i * 0.3);
            }
            box(gc, boxX, middle - 24, boxW, 48, facts == null ? QUIET : KuboCard.GREEN,
                    path.isEmpty() ? t("a folder") : path, facts == null ? "" : facts.more()
                    ? t("more than {0} things", facts.entries()) : t("{0} things", facts.entries()));
            if (facts != null && (inherit || facts.inherits())) {
                tag(gc, boxX + 6, middle - 36, KuboCard.GREEN, Glyph.Kind.PEOPLE, "g+s");
            }
        }

        /** Three rights as three small squares: read, write, enter. */
        private static void pips(GraphicsContext gc, double x, double y, String rights, Color colour) {
            String[] letters = {"r", "w", "x"};
            for (int i = 0; i < 3; i++) {
                boolean on = rights.charAt(i) != '-';
                double px = x + i * 14;
                gc.setStroke(on ? colour : Color.web("#262633"));
                gc.setLineWidth(1);
                gc.strokeRect(px + 0.5, y - 6.5, 11, 13);
                if (on) {
                    gc.setFill(colour.deriveColor(0, 1, 1, 0.18));
                    gc.fillRect(px + 1, y - 6, 10, 12);
                }
                gc.setFont(SMALL);
                gc.setFill(on ? colour : QUIET);
                gc.setTextAlign(javafx.scene.text.TextAlignment.CENTER);
                gc.fillText(on ? letters[i] : "-", px + 6, y);
                gc.setTextAlign(javafx.scene.text.TextAlignment.LEFT);
            }
        }
    }
}
