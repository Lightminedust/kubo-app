package com.kubo.ui.files;

import javafx.scene.shape.MoveTo;
import javafx.scene.shape.PathElement;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.text.TextBoundsType;

/**
 * How a text area spaces its lines, for what is drawn beside them or over them. A text area centres its lines on their
 * capitals, which spaces them wider than the same font does in a plain text: measured any other way, the numbers in the
 * margin drift away from their lines, a little more at each one.
 *
 * @param height from one line to the next
 * @param ascent from the top of a line to the foot of its letters
 */
record AreaLines(double height, double ascent) {

    static AreaLines of(Font font) {
        // Words no file holds: JavaFX keeps the layout of a text it has seen, with the spacing it was first given.
        Text two = new Text("Ag\u2060\nAg\u2060");
        two.setBoundsType(TextBoundsType.LOGICAL_VERTICAL_CENTER);
        two.setFont(font);
        double first = top(two.caretShape(0, true));
        return new AreaLines(top(two.caretShape(4, true)) - first, -first);
    }

    private static double top(PathElement[] caret) {
        return ((MoveTo) caret[0]).getY();
    }
}
