package com.kubo.ui.connection;

import com.kubo.connection.AddressBook;
import com.kubo.connection.AddressBook.Known;
import com.kubo.connection.AddressBook.Offer;
import com.kubo.ui.Flow;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What an address goes on with, while it is typed: the rest of the first one in grey after the caret, and all of them under
 * the field. Tab takes the lit one, the right arrow what is grey. Enter never takes the place of an address that is whole.
 */
final class AddressHints extends VBox {

    private static final int SHOWN = 7;

    private final TextField field;
    /** Whether several go in the field, between commas: the one that is typed is the last. */
    private final boolean several;
    private final Label rest = new Label();
    private final StackPane place;
    private final Supplier<List<Known>> known;
    private final Consumer<Offer> onTake;
    private List<Offer> offers = List.of();
    /** The lit one, -1 for none; and whether somebody went to it. */
    private int lit = -1;
    private boolean went;
    private int first;
    /** Written by the page, or taken here: nothing more is proposed for it. */
    private String settled = "";

    /** It goes in the pane the field is in, above everything else. */
    AddressHints(TextField field, boolean several, Supplier<List<Known>> known, Consumer<Offer> onTake) {
        this.field = field;
        this.several = several;
        this.known = known;
        this.onTake = onTake;
        getStyleClass().add("completion-box");
        setManaged(false);
        setVisible(false);
        rest.getStyleClass().add("address-rest");
        rest.setMouseTransparent(true);
        rest.setManaged(false);
        rest.setVisible(false);
        rest.setMnemonicParsing(false);
        place = new StackPane(field, rest);
        place.setMinWidth(0);

        field.textProperty().addListener((observable, before, now) -> {
            if (now.isEmpty() || now.equals(settled) || !field.isFocused()) {
                hide();
                return;
            }
            settled = "";
            // The caret follows the text a moment later.
            Platform.runLater(() -> {
                if (field.isFocused() && now.equals(field.getText()) && !now.equals(settled)) {
                    look();
                }
            });
        });
        field.caretPositionProperty().addListener((observable, before, now) -> grey());
        field.focusedProperty().addListener((observable, before, now) -> {
            if (!now) {
                hide();
            }
        });
        field.addEventFilter(KeyEvent.KEY_PRESSED, this::pressed);
    }

    /** The field, with what is grey in it. */
    Region place() {
        return place;
    }

    void hide() {
        offers = List.of();
        lit = -1;
        went = false;
        setVisible(false);
        rest.setVisible(false);
    }

    /** To be called before this is written in the field. */
    void settle(String text) {
        settled = text;
        hide();
    }

    /** What stands before the one that is typed. */
    private String before() {
        String all = field.getText();
        int from = several ? all.lastIndexOf(',') + 1 : 0;
        while (from > 0 && from < all.length() && all.charAt(from) == ' ') {
            from++;
        }
        return all.substring(0, from);
    }

    private String typed() {
        return field.getText().substring(before().length());
    }

    /** The proposals for what is typed. */
    void look() {
        String typed = typed();
        int caret = field.getCaretPosition() - before().length();
        offers = caret < 0 ? List.of() : AddressBook.offers(typed, caret, known.get());
        first = 0;
        went = false;
        if (offers.isEmpty()) {
            hide();
            return;
        }
        boolean same = !offers.get(0).id().isEmpty() && AddressBook.rest(typed, offers.get(0)).isEmpty()
                && offers.get(0).address().equalsIgnoreCase(typed.strip());
        lit = same || !AddressBook.ended(typed) ? 0 : -1;
        draw();
        setVisible(true);
        toFront();
        lay();
        grey();
    }

    private void pressed(KeyEvent event) {
        switch (event.getCode()) {
            case DOWN, UP -> {
                if (!isVisible()) {
                    look();
                } else {
                    int by = event.getCode() == javafx.scene.input.KeyCode.DOWN ? 1 : -1;
                    lit = lit < 0 && by < 0 ? offers.size() - 1 : Math.floorMod(lit + by, offers.size());
                    went = true;
                    first = Math.clamp(first, Math.max(0, lit - SHOWN + 1), lit);
                    draw();
                    lay();
                }
                event.consume();
            }
            case TAB -> {
                if (isVisible() && lit >= 0 && !event.isShiftDown()) {
                    take(offers.get(lit));
                    event.consume();
                }
            }
            case ENTER -> {
                if (isVisible() && lit >= 0 && (went || !AddressBook.whole(typed().strip()) || known(offers.get(lit)))) {
                    take(offers.get(lit));
                    event.consume();
                }
            }
            case RIGHT -> {
                if (rest.isVisible() && !event.isShiftDown()) {
                    take(offers.get(Math.max(0, lit)));
                    event.consume();
                }
            }
            case ESCAPE -> {
                if (isVisible()) {
                    hide();
                    event.consume();
                }
            }
            default -> {
            }
        }
    }

    /** Typed to its end, and kept with what signs in to it. */
    private boolean known(Offer offer) {
        return !offer.id().isEmpty() && offer.address().equalsIgnoreCase(typed().strip());
    }

    private void take(Offer offer) {
        hide();
        onTake.accept(new Offer(offer.id(), before() + offer.address(), offer.title()));
    }

    // What is seen

    private void draw() {
        getChildren().clear();
        for (int i = first; i < Math.min(offers.size(), first + SHOWN); i++) {
            Offer one = offers.get(i);
            Label address = new Label(one.address());
            address.getStyleClass().add("completion-name");
            address.setMinWidth(USE_PREF_SIZE);
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            Label title = new Label(one.title());
            title.getStyleClass().add("completion-hint");
            for (Label its : List.of(address, title)) {
                its.setMnemonicParsing(false);
            }
            HBox row = new HBox(16, address, gap, title);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(4, 10, 4, 10));
            row.getStyleClass().add(i == lit ? "completion-row-chosen" : "completion-row");
            row.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
                take(one);
                event.consume();
            });
            getChildren().add(row);
        }
    }

    /** Under the field, as wide as its longest line needs and never out of the pane. */
    private void lay() {
        Region over = (Region) getParent();
        Bounds its = over.sceneToLocal(field.localToScene(field.getBoundsInLocal()));
        applyCss();
        double width = Math.min(over.getWidth(), Math.max(its.getWidth(), Math.ceil(prefWidth(-1))));
        resize(width, Math.ceil(prefHeight(width)));
        relocate(Math.round(Math.max(0, Math.min(its.getMinX(), over.getWidth() - width))), Math.round(its.getMaxY() + 2));
        layout();
    }

    /** The rest of the lit one, or of the first, where the caret stands. */
    private void grey() {
        String typed = field.getText();
        String its = offers.isEmpty() || field.getCaretPosition() != typed.length() ? ""
                : AddressBook.rest(typed(), offers.get(Math.max(0, lit)));
        double from = field.getInsets().getLeft() + Flow.width(typed, field.getFont());
        double wide = Flow.width(its, field.getFont());
        boolean seen = !its.isEmpty() && from + wide <= field.getWidth() - field.getInsets().getRight();
        rest.setVisible(seen);
        if (seen) {
            rest.setText(its);
            rest.setFont(field.getFont());
            rest.resizeRelocate(from, 0, wide + 4, field.getHeight());
        }
    }
}
