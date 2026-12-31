package com.kubo.ui;

import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Style;
import com.kubo.ui.look.Worn;

import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * A drawing that fills its tile, whose words and shapes are clicked: it keeps where each one stands, lights what is
 * under the pointer and scrolls when it is taller than its tile.
 *
 * <p>Subclasses draw in {@link #draw}, register what a click does with {@link #hit} as they go, and say how tall the
 * whole picture is with {@link #content}. What is above {@link #head} never scrolls.
 */
public abstract class ClickMap extends Flow {

    protected static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 12.5);
    protected static final Font BIG = Font.font("Consolas", FontWeight.BOLD, 19);
    protected static final Font HEADING = Font.font("Consolas", FontWeight.BOLD, 12);
    protected static final Color RULE = Color.web("#24242f");
    protected static final Color HOVER = Color.rgb(255, 255, 255, 0.03);
    protected static final Color PICKED = Color.rgb(255, 255, 255, 0.055);

    /** @param twice what a second click in a row does, or null for the same */
    private record Hit(double x0, double y0, double x1, double y1, Runnable act, Runnable twice) {
        boolean holds(double x, double y) {
            return x >= x0 && x <= x1 && y >= y0 && y <= y1;
        }
    }

    private final List<Hit> hits = new ArrayList<>();
    private double offset;
    private double slide;
    private double grabX;
    private double grabY;
    private double pointerX = -1;
    private double pointerY = -1;
    /** What is picked is kept in sight until somebody scrolls. */
    private boolean following;
    /** What a click where there is nothing does. */
    private Runnable blank = () -> { };
    /** The look its words were last measured in. */
    private Style worn = Style.KUBO;

    protected ClickMap(boolean moves) {
        super(120, moves);
        getStyleClass().remove("kdiagram");
        setMinSize(0, 0);
        setOnMouseMoved(event -> {
            pointerX = event.getX();
            pointerY = event.getY();
            setCursor(at(pointerX, pointerY) == null ? Cursor.DEFAULT : Cursor.HAND);
            paint();
        });
        setOnMouseExited(event -> {
            pointerX = -1;
            pointerY = -1;
            paint();
        });
        setOnScroll(event -> {
            double before = offset;
            double beside = slide;
            scrollTo(offset - event.getDeltaY());
            slideTo(slide - event.getDeltaX());
            if (before != offset || beside != slide) {
                following = false;
                event.consume();
                paint();
            }
        });
        setOnMousePressed(event -> {
            grabX = event.getX() + slide;
            grabY = event.getY() + offset;
        });
        setOnMouseDragged(event -> {
            // Only a picture wider than its tile is moved by hand; the others scroll.
            if (across(getWidth()) > getWidth() + 1) {
                slideTo(grabX - event.getX());
                scrollTo(grabY - event.getY());
                paint();
            }
        });
        setOnMouseClicked(event -> {
            if (!event.isStillSincePress() || event.getButton() == MouseButton.SECONDARY && menu(event)) {
                return;
            }
            Hit hit = at(event.getX(), event.getY());
            Runnable act = hit == null ? null : event.getClickCount() == 2 && hit.twice() != null ? hit.twice()
                    : hit.act();
            if (act != null) {
                act.run();
            } else if (hit == null && event.getButton() == MouseButton.PRIMARY) {
                blank.run();
            }
        });
    }

    /** What a click where nothing is drawn does, such as letting go of what is chosen. */
    public final void setOnBlank(Runnable blank) {
        this.blank = blank;
    }

    /** What a right click opens. False when it opens nothing, and is a click like any other. */
    protected boolean menu(MouseEvent event) {
        return false;
    }

    /** How tall the whole picture is at this width. */
    protected double content(double width) {
        return 0;
    }

    /** How wide the whole picture is at this width; wider than its tile, it is moved sideways. */
    protected double across(double width) {
        return 0;
    }

    /** Its letters are others from now on: what was worked out from how wide they are has to be worked out again. */
    protected void forget() {
    }

    private double tall() {
        return needs(getWidth());
    }

    /** How tall the whole picture is at this width in the letters of its window: for what gives it its room. */
    public final double needs(double width) {
        return dressed(() -> content(width));
    }

    /** Works something out as its window has it, once what was kept from another look is forgotten. */
    protected final <T> T dressed(Supplier<T> work) {
        Style its = Worn.in(this);
        if (!its.equals(worn)) {
            worn = its;
            forget();
        }
        return Worn.as(this, work);
    }

    /** What stays in place on top while the rest scrolls. */
    protected double head() {
        return 0;
    }

    protected abstract void draw(Brush gc, double w, double h, double t);

    @Override
    protected final void paint(Brush gc, double w, double h, double t) {
        hits.clear();
        scrollTo(offset);
        slideTo(slide);
        draw(gc, w, h, t);
        double content = content(w);
        if (content > h + 1) {
            double track = h - head();
            double size = Math.max(24, track * track / (content - head()));
            gc.setFill(Color.web("#262633"));
            gc.fillRect(w - 4 + beyond(), head() + (track - size) * Math.min(1, offset / Math.max(1, content - h)), 4, size);
        }
        double across = across(w);
        if (across > w + 1) {
            double size = Math.max(24, w * w / across);
            gc.setFill(Color.web("#262633"));
            gc.fillRect((w - size) * Math.min(1, slide / (across - w)), h - 4, size, 4);
        }
    }

    @Override
    protected void layoutChildren() {
        scrollTo(offset);
        see();
        super.layoutChildren();
    }

    /** Where what is picked is, its top and its bottom from the top of the whole picture; null when nothing is. */
    protected double[] picked() {
        return null;
    }

    /** Brings what is picked in sight, now or once there is a height for it, and keeps it there until somebody scrolls. */
    protected final void follow() {
        following = true;
        see();
    }

    private void see() {
        double[] its = following && getHeight() > 0 ? Worn.as(this, this::picked) : null;
        if (its != null) {
            reveal(its[0], its[1]);
        }
    }

    protected final double offset() {
        return offset;
    }

    protected final void scrollTo(double wanted) {
        offset = Fibers.clamp(wanted, 0, Math.max(0, tall() - getHeight()));
    }

    protected final double slide() {
        return slide;
    }

    protected final void slideTo(double wanted) {
        slide = Fibers.clamp(wanted, 0, Math.max(0, Worn.as(this, () -> across(getWidth())) - getWidth()));
    }

    /** Brings the piece between these two heights in sight, both counted from the top of the whole picture. */
    protected final void reveal(double top, double bottom) {
        if (top - offset < head()) {
            scrollTo(top - head());
        } else if (bottom - offset > getHeight()) {
            scrollTo(bottom - getHeight());
        }
    }

    /** Brings the piece between these two places across in sight, by moving as little as possible. */
    protected final void revealAcross(double left, double right) {
        if (left < slide) {
            slideTo(left);
        } else if (right - slide > getWidth()) {
            slideTo(right - getWidth());
        }
    }

    /** Only for the previews: scrolled this far. */
    public final void scrollForPreview(double to) {
        scrollTo(to);
        paint();
    }

    /** Draws only under the head: call {@code gc.restore()} once what scrolls is drawn. */
    protected final void clipUnderHead(Brush gc, double w, double h) {
        gc.save();
        gc.beginPath();
        gc.rect(0, head(), w, Math.max(0, h - head()));
        gc.closePath();
        gc.clip();
    }

    private Hit at(double x, double y) {
        // The last one drawn is on top.
        for (int i = hits.size() - 1; i >= 0; i--) {
            if (hits.get(i).holds(x, y)) {
                return hits.get(i);
            }
        }
        return null;
    }

    /** What a click in this box does. True when the pointer is on it. */
    protected final boolean hit(double x, double y, double width, double height, Runnable act) {
        return hit(x, y, width, height, act, null);
    }

    /** The same, with something else for a double click. */
    protected final boolean hit(double x, double y, double width, double height, Runnable act, Runnable twice) {
        Hit hit = new Hit(x, y, x + width, y + height, act, twice);
        hits.add(hit);
        return hit.holds(pointerX, pointerY);
    }

    protected final boolean over(double x, double y, double width, double height) {
        return pointerX >= x && pointerX <= x + width && pointerY >= y && pointerY <= y + height;
    }

    /** A word that acts, underlined, in its colour under the pointer. Gives back how wide it is. */
    protected final double verb(Brush gc, String words, double x, double y, Color colour, Runnable act) {
        double wide = width(words, SMALL);
        boolean hot = hit(x - 5, y - 10, wide + 10, 21, act);
        write(gc, words, x, y, hot ? colour : MUTED, SMALL);
        gc.setStroke(hot ? colour : RULE);
        gc.setLineWidth(1);
        gc.strokeLine(x, Math.round(y + 8) + 0.5, x + wide, Math.round(y + 8) + 0.5);
        return wide;
    }

    /** Gives back how wide the words are. */
    protected static double write(Brush gc, String words, double x, double y, Color colour, Font font) {
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.setFont(font);
        gc.setFill(colour);
        gc.fillText(words, x, y);
        return width(words, font);
    }

    /** The same, ending at x. */
    protected static double writeTo(Brush gc, String words, double right, double y, Color colour,
                                    Font font) {
        double wide = width(words, font);
        write(gc, words, right - wide, y, colour, font);
        return wide;
    }

    /** The heading of what is under it, how many they are at its end, and a rule from one to the other. */
    protected static void heading(Brush gc, String title, Color colour, String many, double x, double end,
                                  double y) {
        double wide = writeTo(gc, many, end, y, MUTED, SMALL);
        double from = x + write(gc, cut(title, HEADING, end - wide - 10 - x), x, y, colour, HEADING) + 9;
        double to = end - (many.isEmpty() ? 0 : wide + 8);
        if (to - from > 8) {
            line(gc, from, y, to, y, RULE);
        }
    }

    protected static void line(Brush gc, double x1, double y1, double x2, double y2, Color colour) {
        gc.setStroke(colour);
        gc.setLineWidth(1);
        if (y1 == y2) {
            gc.strokeLine(x1, Math.round(y1) + 0.5, x2, Math.round(y1) + 0.5);
        } else if (x1 == x2) {
            gc.strokeLine(Math.round(x1) + 0.5, y1, Math.round(x1) + 0.5, y2);
        } else {
            gc.strokeLine(x1, y1, x2, y2);
        }
    }

    protected static Color faded(Color colour, double opacity) {
        return colour.deriveColor(0, 1, 1, opacity);
    }

    /** Cut from the right with an ellipsis, or nothing when there is no room for a letter. */
    protected static String cut(String words, Font font, double room) {
        if (words == null || words.isEmpty() || width(words, font) <= room) {
            return words == null ? "" : words;
        }
        int low = 0;
        int high = words.length();
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (width(words.substring(0, middle) + "…", font) <= room) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        return low == 0 ? "" : words.substring(0, low).stripTrailing() + "…";
    }

    /** The words on several lines when they are too long for one, cut only when even that is not enough. */
    protected static List<String> wrapped(String words, Font font, double room, int most) {
        return wrapped(words, font, room, most, " -_./:@");
    }

    /** @param at what it may be broken after */
    public static List<String> wrapped(String words, Font font, double room, int most, String at) {
        List<String> lines = new ArrayList<>();
        String rest = words == null ? "" : words;
        while (lines.size() < most - 1 && width(rest, font) > room) {
            int fits = 1;
            while (fits < rest.length() && width(rest.substring(0, fits + 1), font) <= room) {
                fits++;
            }
            int cut = fits;
            // A word that ends just there stays whole.
            for (int i = fits; rest.charAt(fits) != ' ' && i > fits / 3; i--) {
                if (at.indexOf(rest.charAt(i - 1)) >= 0) {
                    cut = i;
                    break;
                }
            }
            lines.add(rest.substring(0, cut).stripTrailing());
            rest = rest.substring(cut).stripLeading();
        }
        lines.add(cut(rest, font, room));
        return lines;
    }
}
