package com.kubo.ui.files;

import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.FolderSign;
import com.kubo.ui.KuboCard;
import com.kubo.ui.look.Worn;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

/** The name of an entry outside the tree, written as the tree writes it: its folder before it, its ending in colour. */
final class EntryName {

    private EntryName() {
    }

    static HBox of(RemoteEntry entry, double size) {
        HBox name = new HBox();
        name.setAlignment(Pos.CENTER_LEFT);
        name.setMinWidth(Region.USE_PREF_SIZE);
        Color colour = entry.isDirectory() && !entry.readable() ? BranchStyle.ALERT : BranchStyle.color(entry);
        boolean opens = entry.isDirectory();
        boolean packed = !opens && com.kubo.files.ArchiveFormat.ofName(entry.name()).isPresent();
        if (opens || packed) {
            double scale = size / 11.5;
            Canvas sign = new Canvas(Math.ceil((FolderSign.WIDE + 8) * scale), Math.ceil(FolderSign.TALL * scale) + 3);
            Worn.still(sign, gc -> FolderSign.draw(gc, 0, sign.getHeight() / 2, scale, colour, BranchStyle.BACKGROUND,
                    opens ? FolderSign.State.CLOSED : FolderSign.State.PACKED, 1));
            name.getChildren().add(sign);
        }
        String whole = ActionCard.displayName(entry).replace('\n', ' ');
        int ending = Math.min(RowWords.ending(entry), whole.length());
        name.getChildren().add(part(whole.substring(0, ending), size, null));
        if (ending < whole.length()) {
            name.getChildren().add(part(whole.substring(ending), size, colour));
        }
        return name;
    }

    private static Label part(String text, double size, Color colour) {
        Label label = new Label(text);
        label.getStyleClass().add("kmenu-name");
        label.setMnemonicParsing(false);
        label.setMinWidth(Region.USE_PREF_SIZE);
        Worn.style(label, "-fx-font-size: " + size + "px;"
                + (colour == null ? "" : " -fx-text-fill: " + KuboCard.hex(colour) + ";"));
        return label;
    }
}
