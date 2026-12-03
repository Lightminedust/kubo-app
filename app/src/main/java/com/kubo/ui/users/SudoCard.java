package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.model.users.Account;
import com.kubo.model.users.Standing;
import com.kubo.model.users.SudoFile;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Pos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * What sudo does for one account, drawn and changed: the account on the left, the sudo wall, and a lane per thing
 * it lets through to root. "Everything" is the sudo group, after the account's password. The commands are Kubo's
 * own sudoers file for the account, one service or one program each, checked by visudo before they are written.
 * Rules written elsewhere are drawn too, grey, with the file they come from: Kubo does not touch other files.
 */
final class SudoCard extends KuboCard {

    /** What the card sends. */
    interface Hands {
        /**
         * @param everything true to be in the sudo group, false to leave it, null to leave it as it is
         * @param rule       Kubo's file as it should be, or null to leave it as it is
         * @param done       told null once it all took, or what went wrong
         */
        void write(Boolean everything, SudoFile rule, Consumer<String> done);
    }

    private final UsersReport report;
    private final Account account;
    private final Standing standing;
    private final Hands hands;
    private final SudoFlow flow = new SudoFlow();
    private final VBox commandRows = new VBox(6);
    private final Field service = Field.text(null, "nginx", "");
    private final Field command = Field.text(null, "/usr/bin/…", "");
    private SudoFile draft;
    private boolean everything;

    SudoCard(UsersReport report, Account account, Runnable onClose, Hands hands) {
        super(Glyph.Kind.SHIELD, AMBER, t("sudo for {0}", account.name()), "", onClose);
        setMark("sudo");
        this.report = report;
        this.account = account;
        this.standing = report.standing(account.name());
        this.hands = hands;
        this.draft = standing.own();
        this.everything = account.sudo();
        setPrefWidth(640);
        pin(flow);

        // Everything, after its password: the sudo group.
        boolean group = !report.sudoGroup().isEmpty();
        String lockedGroup = group ? null : t("no sudo group on this server");
        String keepWhy = account.sudo() && com.kubo.model.users.Lockout.removingSudo(report, account) != null
                ? t(com.kubo.model.users.Lockout.removingSudo(report, account)) : null;
        Choice<Boolean> all = new Choice<>(List.of(
                new Option<>(false, Glyph.Kind.CROSS, t("no"), t("commands only"), GREEN, keepWhy),
                new Option<>(true, Glyph.Kind.LOCK, t("everything"), t("after its password"), AMBER, lockedGroup)),
                everything, value -> {
                    everything = value;
                    redraw();
                });
        section(t("everything"), all);
        if (standing.sudo() == Standing.Sudo.FREE_ALL && !standing.freeIn().isEmpty()) {
            add(locked(t("without a password in {0}", String.join(", ", standing.freeIn())), null));
        }

        // Kubo's commands.
        HBox serviceRow = new HBox(8);
        serviceRow.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(service, Priority.ALWAYS);
        serviceRow.getChildren().add(service);
        for (String verb : SudoFile.VERBS) {
            serviceRow.getChildren().add(smallQuiet(t(verb), () -> addService(verb)));
        }
        HBox commandRow = new HBox(8);
        commandRow.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(command, Priority.ALWAYS);
        commandRow.getChildren().addAll(command, smallQuiet(t("add"), this::addCommand));
        VBox commands = new VBox(10, commandRows, labelled(t("a service"), serviceRow),
                labelled(t("a program"), commandRow));
        section(t("commands"), commands);
        Choice<Boolean> asked = new Choice<>(List.of(
                new Option<>(true, Glyph.Kind.CHECK, t("nothing asked"), "NOPASSWD", AMBER),
                new Option<>(false, Glyph.Kind.LOCK, t("its password"), t("asked first"), GREEN)),
                draft.any() ? draft.noPassword() : true, value -> {
                    draft = draft.asking(!value);
                    redraw();
                });
        section(t("for these commands"), asked);

        secondary(t("cancel"), onClose);
        primary(t("write it"), this::write);
        redraw();
    }

    private void addService(String verb) {
        String unit = service.text().strip();
        String line = SudoFile.serviceCommand(report.tools().systemctl(), verb, unit);
        if (report.tools().systemctl().isEmpty()) {
            service.say(t("no systemctl on this server"), false);
            return;
        }
        if (line == null) {
            service.say(t("a service's name"), false);
            return;
        }
        service.say("", true);
        draft = draft.with(line);
        redraw();
    }

    private void addCommand() {
        String line = command.text().strip();
        String problem = SudoFile.problem(line);
        if (problem != null) {
            command.say(t(problem), false);
            return;
        }
        command.say(SudoFile.escapes(line) ? t("root shell") : "", !SudoFile.escapes(line));
        draft = draft.with(line);
        command.input().clear();
        redraw();
    }

    private void write() {
        Boolean group = everything == account.sudo() ? null : everything;
        SudoFile rule = draft.equals(standing.own()) ? null : draft;
        if (group == null && rule == null) {
            say(Tone.NOTE, t("nothing changed"));
            return;
        }
        Button go = primaryButton();
        go.setDisable(true);
        say(Tone.WORKING, t("sending"));
        hands.write(group, rule, trouble -> {
            go.setDisable(false);
            if (trouble != null) {
                say(Tone.PROBLEM, trouble);
            } else {
                say(Tone.DONE, t("done"));
            }
        });
    }

    /** The list and the drawing, as the draft stands. */
    private void redraw() {
        commandRows.getChildren().clear();
        for (String line : draft.commands()) {
            Label words = new Label(AccountReach.shortCommand(line));
            words.getStyleClass().add("journal-command");
            words.setMinWidth(0);
            HBox.setHgrow(words, Priority.ALWAYS);
            words.setMaxWidth(Double.MAX_VALUE);
            HBox row = new HBox(10, words);
            row.setAlignment(Pos.CENTER_LEFT);
            if (SudoFile.escapes(line)) {
                Label shell = new Label(t("root shell"));
                shell.getStyleClass().add("port-alert");
                shell.setMinWidth(Region.USE_PREF_SIZE);
                row.getChildren().add(shell);
            }
            Button remove = UsersScope.action(t("remove"), event -> {
                draft = draft.without(line);
                redraw();
            });
            remove.getStyleClass().add("port-danger");
            row.getChildren().add(remove);
            commandRows.getChildren().add(row);
        }
        if (draft.commands().isEmpty()) {
            commandRows.getChildren().add(line(com.kubo.i18n.Words.context("command", "none")));
        }
        flow.paint();
    }

    /** Only for the previews. */
    void addForPreview(String line) {
        draft = draft.with(line);
        redraw();
    }

    Flow flowForPreview() {
        return flow;
    }

    private static VBox labelled(String words, javafx.scene.Node content) {
        Label label = new Label(words);
        label.getStyleClass().add("ksection-title");
        return new VBox(6, label, content);
    }

    /** The account, the sudo wall, and a lane for each thing it lets through. */
    private final class SudoFlow extends Flow {

        private static final double ROW = 24;
        private static final double TOP = 34;

        /** A lane: what it lets through, how, and from where when it is not Kubo's. */
        private record Lane(String what, Color colour, boolean through, Glyph.Kind onWall, String note,
                            Color noteColour, boolean dashed) {
        }

        SudoFlow() {
            super(120);
        }

        private List<Lane> lanes() {
            List<Lane> lanes = new ArrayList<>();
            if (everything) {
                boolean locked = account.password() == Account.Password.LOCKED;
                lanes.add(new Lane(t("everything"), locked ? QUIET : AMBER, !locked, Glyph.Kind.LOCK,
                        locked ? t("password locked") : t("its password"), locked ? QUIET : MUTED,
                        everything != account.sudo()));
            }
            if (standing.sudo() == Standing.Sudo.FREE_ALL) {
                lanes.add(new Lane(t("everything"), RED, true, null, t("without a password"), RED, false));
            }
            for (String line : draft.commands()) {
                boolean shell = SudoFile.escapes(line);
                Color colour = shell ? RED : draft.noPassword() ? AMBER : GREEN;
                lanes.add(new Lane(AccountReach.shortCommand(line), colour, true,
                        draft.noPassword() ? null : Glyph.Kind.LOCK, shell ? t("root shell") : "", RED,
                        !standing.own().commands().contains(line) || standing.own().noPassword() != draft.noPassword()));
            }
            for (String line : standing.freeCommands()) {
                if (!line.equals("ALL") && !standing.own().commands().contains(line)) {
                    String file = standing.freeIn().stream().filter(name -> !name.equals(SudoFile.pathFor(
                            account.name()))).findFirst().orElse("sudoers");
                    lanes.add(new Lane(AccountReach.shortCommand(line), SudoFile.escapes(line) ? RED : QUIET, true,
                            null, file, QUIET, false));
                }
            }
            if (lanes.isEmpty()) {
                lanes.add(new Lane("root", QUIET, false, null, t("nothing"), QUIET, false));
            }
            return lanes;
        }

        @Override
        protected void paint(GraphicsContext gc, double w, double h, double t) {
            List<Lane> lanes = lanes();
            double height = TOP + lanes.size() * ROW + 18;
            if (Math.abs(getPrefHeight() - height) > 0.5) {
                setMinHeight(height);
                setPrefHeight(height);
                requestLayout();
            }
            double boxX = 14;
            double boxW = 104;
            double first = TOP + ROW / 2;
            double last = first + (lanes.size() - 1) * ROW;
            double middle = (first + last) / 2;
            double wallX = Math.max(230, w * 0.42);
            double labelX = wallX + 24;
            Color wallColour = lanes.stream().anyMatch(lane -> lane.through() && lane.colour() == RED) ? RED
                    : lanes.stream().anyMatch(Lane::through) ? AMBER : GREEN;
            for (int i = 0; i < lanes.size(); i++) {
                Lane lane = lanes.get(i);
                double y = first + i * ROW;
                if (lane.dashed()) {
                    gc.setLineDashes(3, 4);
                }
                if (lane.through()) {
                    path(gc, boxX + boxW + 2, middle, wallX - 18, y, lane.colour(), !lane.dashed(), t, i * 0.21);
                    path(gc, wallX - 18, y, labelX - 8, y, lane.colour(), !lane.dashed(), t, i * 0.21 + 0.4);
                } else {
                    path(gc, boxX + boxW + 2, middle, wallX - 12, y, QUIET, false, t, 0);
                    gc.setLineDashes();
                    stop(gc, wallX - 12, y, GREEN);
                }
                gc.setLineDashes();
            }
            wall(gc, wallX, first - 13, last + 13, wallColour, Glyph.Kind.SHIELD, false);
            text(gc, "sudo", wallX + 12, first - 23, MUTED);
            for (int i = 0; i < lanes.size(); i++) {
                Lane lane = lanes.get(i);
                double y = first + i * ROW;
                if (lane.through()) {
                    gc.setFill(WELL);
                    gc.fillRect(wallX - 2, y - 2, 4, 4);
                }
                if (lane.onWall() != null && lane.through()) {
                    gc.setFill(WELL);
                    gc.fillRect(wallX - 7, y - 8, 14, 16);
                    sign(gc, lane.onWall(), wallX - 6, y - 6, 12, lane.colour());
                }
                String what = fit(lane.what(), Math.max(60, (w - labelX) * 0.6), 6.4);
                text(gc, what, labelX, y, lane.through() ? TEXT : MUTED);
                if (!lane.note().isEmpty()) {
                    double noteX = labelX + width(what, SMALL) + 12;
                    text(gc, fit(lane.note(), w - 10 - noteX, 6.4), noteX, y, lane.noteColour());
                }
            }
            box(gc, boxX, middle - 22, boxW, 44, UsersBoard.colour(account), account.name(), "");
            gc.setTextAlign(TextAlignment.LEFT);
        }
    }
}
