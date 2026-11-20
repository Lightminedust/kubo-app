package com.kubo.ui.users;

import com.kubo.model.users.UsersReport;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/**
 * A new account: its name, a password or none, its shell, and sudo or not. Without a password it signs in with a
 * key only, which the account card offers to add right after.
 */
final class NewAccountCard extends VBox {

    /** The account asked for. The password is wiped by whoever takes it. */
    record Draft(String name, char[] password, String shell, boolean sudo) {
    }

    private final Label problem = new Label();
    private final Button make = new Button("make it");

    NewAccountCard(UsersReport report, Runnable onClose, java.util.function.Consumer<Draft> onMake) {
        getStyleClass().addAll("float-card", "redis-help");
        setSpacing(14);
        setPadding(new Insets(22, 26, 18, 26));
        setPrefWidth(600);
        setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                onClose.run();
                event.consume();
            }
        });

        Label title = new Label("new account");
        title.getStyleClass().add("fetch-host");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button close = UsersScope.action("close", event -> onClose.run());
        HBox top = new HBox(14, title, spacer, close);
        top.setAlignment(Pos.BASELINE_LEFT);

        TextField name = new TextField();
        name.setPromptText("olivier");
        Label home = muted("its home: /home/…");
        PasswordField first = new PasswordField();
        PasswordField again = new PasswordField();
        first.setPromptText("password, or none");
        again.setPromptText("the same again");
        Label passwordNote = muted("");
        HBox fields = new HBox(10, first, again);
        HBox.setHgrow(first, Priority.ALWAYS);
        HBox.setHgrow(again, Priority.ALWAYS);

        List<String> shells = new ArrayList<>(report.shells());
        if (shells.isEmpty()) {
            shells.add("/bin/bash");
        }
        ToggleGroup choice = new ToggleGroup();
        FlowPane shellChips = new FlowPane(8, 8);
        for (String shell : shells) {
            ToggleButton chip = AccountCard.chip(shell.substring(shell.lastIndexOf('/') + 1));
            chip.setUserData(shell);
            chip.setToggleGroup(choice);
            chip.setSelected(shell.endsWith("/bash") || choice.getSelectedToggle() == null && shells.size() == 1);
            shellChips.getChildren().add(chip);
        }
        if (choice.getSelectedToggle() == null && !choice.getToggles().isEmpty()) {
            choice.getToggles().get(0).setSelected(true);
        }
        choice.selectedToggleProperty().addListener((observable, before, now) -> {
            if (now == null) {
                before.setSelected(true);
            }
        });
        ToggleButton sudo = AccountCard.chip(report.sudoGroup().isEmpty() ? "no sudo group on this server"
                : "can become root with sudo");
        sudo.setDisable(report.sudoGroup().isEmpty());

        problem.getStyleClass().add("card-problem");
        problem.setWrapText(true);
        problem.setMinHeight(Region.USE_PREF_SIZE);
        problem.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(problem, Priority.ALWAYS);
        make.getStyleClass().addAll("primary-button", "compact-button");
        make.setMinWidth(Region.USE_PREF_SIZE);
        Runnable check = () -> {
            String wanted = name.getText().strip();
            home.setText("its home: /home/" + (wanted.isEmpty() ? "…" : wanted));
            String trouble = wanted.isEmpty() ? "" : !AccountCard.NAME.matcher(wanted).matches()
                    ? "lower case letters, digits, - and _ ; a letter first"
                    : report.account(wanted) != null || report.group(wanted) != null ? wanted + " is taken" : "";
            if (trouble.isEmpty() && !first.getText().equals(again.getText())) {
                trouble = "the two passwords are not the same";
            }
            passwordNote.setText(first.getText().isEmpty() ? "no password: it signs in with a key only, added next"
                    : first.getText().length() < 10 ? "short: a guessed password is a way in" : "");
            problem.setText(trouble);
            make.setDisable(wanted.isEmpty() || !trouble.isEmpty());
        };
        name.textProperty().addListener((observable, before, now) -> check.run());
        first.textProperty().addListener((observable, before, now) -> check.run());
        again.textProperty().addListener((observable, before, now) -> check.run());
        check.run();
        make.setOnAction(event -> {
            make.setDisable(true);
            make.setText("making it…");
            char[] password = first.getText().toCharArray();
            first.clear();
            again.clear();
            onMake.accept(new Draft(name.getText().strip(), password,
                    (String) choice.getSelectedToggle().getUserData(), sudo.isSelected()));
        });
        Button cancel = UsersScope.action("cancel", event -> onClose.run());
        HBox buttons = new HBox(16, problem, cancel, make);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        getChildren().addAll(top, line("name", new VBox(6, name, home)), line("password", new VBox(6, fields,
                passwordNote)), line("shell", shellChips), line("rights", sudo), buttons);
        name.requestFocus();
    }

    void failed(String trouble) {
        make.setDisable(false);
        make.setText("try again");
        problem.setText(trouble);
    }

    private static HBox line(String key, javafx.scene.Node value) {
        Label name = new Label(key);
        name.getStyleClass().add("fetch-key");
        name.setMinWidth(76);
        HBox row = new HBox(12, name, value);
        row.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(value, Priority.ALWAYS);
        return row;
    }

    private static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }
}
