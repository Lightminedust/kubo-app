package com.kubo.ui.look;

import com.kubo.ui.Flow;
import com.kubo.ui.look.Style.Frame;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.Effect;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Paint;
import javafx.scene.paint.RadialGradient;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;
import javafx.scene.transform.Affine;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * What everything is drawn with, on a canvas. In a window that follows the look of the user it draws in this look: it is given the colours, the
 * letters and the lines of Kubo, and turns them into those of the look, so a drawing is made once and follows every look.
 *
 * <p>What is filled with the ground of a pane, {@link Flow#WELL} or another of the near blacks of Kubo, is taken off instead: panes may be made of glass.
 */
public final class Brush {

    /** What a look needs to know of how things are drawn now. */
    private static final class State implements Cloneable {
        double mxx = 1;
        double myx;
        double mxy;
        double myy = 1;
        double tx;
        double ty;
        double width = 1;
        boolean dashed;
        boolean fine;
        boolean shown;
        boolean clears;
        boolean hides;
        boolean glows;
        boolean named;
        Color line = Color.BLACK;

        State copy() {
            try {
                return (State) clone();
            } catch (CloneNotSupportedException e) {
                throw new AssertionError(e);
            }
        }
    }

    private final GraphicsContext gc;
    private final Style style;
    /** Null in the look of Kubo itself, where everything is drawn as it is given. */
    private final Dye dye;
    /** Null where a line is drawn as a line. */
    private final Hand hand;
    /** Whether lines only turn at right angles. */
    private final boolean square;
    /** Whether every corner is round. */
    private final boolean rounds;
    private final Hand.Ink ink = new Hand.Ink();
    private final Outline outline = new Outline();
    private final Deque<State> kept = new ArrayDeque<>();
    private State now = new State();

    private Brush(GraphicsContext gc, Style style, Dye dye) {
        this.gc = gc;
        this.style = style;
        this.dye = dye;
        this.hand = dye == null ? null : Hand.of(style);
        this.square = dye != null && Hand.square(style);
        this.rounds = dye != null && style.frame() == Frame.ROUNDED;
        ink.gc = gc;
        if (dye != null) {
            Affine at = gc.getTransform();
            now.mxx = at.getMxx();
            now.myx = at.getMyx();
            now.mxy = at.getMxy();
            now.myy = at.getMyy();
            now.tx = at.getTx();
            now.ty = at.getTy();
            now.width = gc.getLineWidth();
        }
    }

    /** In the look of the window this canvas is in. */
    public static Brush of(Canvas canvas) {
        Style style = Worn.drawing(canvas);
        return new Brush(canvas.getGraphicsContext2D(), style, Dye.of(style));
    }

    /** In the colours it is given: for what is drawn with those of a look already. */
    static Brush plain(Canvas canvas) {
        return new Brush(canvas.getGraphicsContext2D(), Style.KUBO, null);
    }

    /** The same place, in the colours it is given. */
    public Brush plain() {
        return dye == null ? this : new Brush(gc, Style.KUBO, null);
    }

    /** The look it draws in. */
    public Style style() {
        return style;
    }

    /** What this colour of Kubo is in the look. */
    public Color its(Color colour) {
        return dye == null ? colour : dye().of(colour);
    }

    private Dye dye() {
        return now.named ? dye.named() : dye;
    }

    /** What is red from here on is so because Kubo is, until what was kept is taken up again: it has the colour of the look. */
    public void named() {
        now.named = true;
    }

    /** Whether it draws in another look than that of Kubo. */
    public boolean dressed() {
        return dye != null;
    }

    /** What is drawn from here on is a small sign, until what was kept is taken up again: its lines are as fine as those of the letters. */
    public void fine() {
        now.fine = true;
    }

    /** The same for one that is a single colour: it is seen in it, a dark one too, which stands on something bright and takes nothing off. */
    public void sign() {
        now.fine = true;
        now.shown = true;
    }

    public Canvas getCanvas() {
        return gc.getCanvas();
    }

    // How it draws

    public void setFill(Paint paint) {
        gc.setFill(dye == null ? paint : dye().of(paint));
        now.clears = dye != null && !now.shown && ground(paint);
        // The light under a thing, that fades to nothing.
        now.glows = dye != null && style.frame() != Frame.PANE && paint instanceof RadialGradient light && !light.getStops().getLast().getColor().isOpaque();
    }

    private static boolean ground(Paint paint) {
        return paint instanceof Color colour && colour.isOpaque() && Math.max(colour.getRed(), Math.max(colour.getGreen(), colour.getBlue())) <= 0.06;
    }

    /** What Kubo names things in, its red: that is the colour of the look, where red is what is wrong. */
    public void setNamed(Color red) {
        gc.setFill(dye == null ? red : dye.named().of(red));
        now.clears = false;
        now.glows = false;
    }

    public Paint getFill() {
        return gc.getFill();
    }

    public void setStroke(Paint paint) {
        Paint its = dye == null ? paint : dye().of(paint);
        gc.setStroke(its);
        if (dye != null) {
            now.hides = !now.shown && ground(paint);
            now.line = its instanceof Color colour ? colour : its instanceof LinearGradient fade ? fade.getStops().getLast().getColor() : style.ink();
        }
    }

    public Paint getStroke() {
        return gc.getStroke();
    }

    public void setLineWidth(double width) {
        now.width = width;
        // The lines of a sticker are bold ones.
        gc.setLineWidth(style.frame() == Frame.STICKER && dye != null && width < 2.2 ? width * 1.5 : width);
    }

    public double getLineWidth() {
        return dye == null ? gc.getLineWidth() : now.width;
    }

    public void setLineCap(StrokeLineCap cap) {
        gc.setLineCap(cap);
    }

    public void setLineJoin(StrokeLineJoin join) {
        gc.setLineJoin(join);
    }

    public void setMiterLimit(double limit) {
        gc.setMiterLimit(limit);
    }

    public void setLineDashes(double... dashes) {
        gc.setLineDashes(dashes);
        now.dashed = dashes != null && dashes.length > 0;
    }

    public void setLineDashOffset(double offset) {
        gc.setLineDashOffset(offset);
    }

    public void setFont(Font font) {
        gc.setFont(dye == null ? font : style.letters().instead(font));
    }

    /** For a text placed letter by letter, such as that of a file. */
    public void setColumns(Font font) {
        gc.setFont(dye == null ? font : style.letters().columns(font));
    }

    public Font getFont() {
        return gc.getFont();
    }

    public void setTextAlign(TextAlignment align) {
        gc.setTextAlign(align);
    }

    public void setTextBaseline(VPos baseline) {
        gc.setTextBaseline(baseline);
    }

    public void setGlobalAlpha(double alpha) {
        gc.setGlobalAlpha(alpha);
    }

    public double getGlobalAlpha() {
        return gc.getGlobalAlpha();
    }

    public void setFillRule(FillRule rule) {
        gc.setFillRule(rule);
    }

    public void setImageSmoothing(boolean smooth) {
        gc.setImageSmoothing(smooth);
    }

    public void setEffect(Effect effect) {
        gc.setEffect(effect);
    }

    // Where it draws

    public void save() {
        gc.save();
        if (dye != null) {
            kept.push(now.copy());
        }
    }

    public void restore() {
        gc.restore();
        if (!kept.isEmpty()) {
            now = kept.pop();
        }
    }

    public void translate(double x, double y) {
        gc.translate(x, y);
        now.tx += now.mxx * x + now.mxy * y;
        now.ty += now.myx * x + now.myy * y;
    }

    public void scale(double x, double y) {
        gc.scale(x, y);
        now.mxx *= x;
        now.myx *= x;
        now.mxy *= y;
        now.myy *= y;
    }

    public void rotate(double degrees) {
        gc.rotate(degrees);
        double cos = Math.cos(Math.toRadians(degrees));
        double sin = Math.sin(Math.toRadians(degrees));
        double xx = now.mxx * cos + now.mxy * sin;
        double xy = -now.mxx * sin + now.mxy * cos;
        double yx = now.myx * cos + now.myy * sin;
        double yy = -now.myx * sin + now.myy * cos;
        now.mxx = xx;
        now.mxy = xy;
        now.myx = yx;
        now.myy = yy;
    }

    /** What is drawn next leans: it goes that far to the right for each point it goes down. */
    void lean(double far) {
        gc.transform(1, 0, far, 1, 0, 0);
        now.mxy += now.mxx * far;
        now.myy += now.myx * far;
    }

    public void setTransform(double mxx, double myx, double mxy, double myy, double mxt, double myt) {
        gc.setTransform(mxx, myx, mxy, myy, mxt, myt);
        now.mxx = mxx;
        now.myx = myx;
        now.mxy = mxy;
        now.myy = myy;
        now.tx = mxt;
        now.ty = myt;
    }

    public Affine getTransform() {
        return gc.getTransform();
    }

    public void clip() {
        gc.clip();
    }

    private double x(double x, double y) {
        return now.mxx * x + now.mxy * y + now.tx;
    }

    private double y(double x, double y) {
        return now.myx * x + now.myy * y + now.ty;
    }

    /** Whether what is straight across stays so. */
    private boolean upright() {
        return now.mxy == 0 && now.myx == 0;
    }

    /** What the hand draws is in the units of the canvas: what was set for the rest is taken up again after it. */
    private void begin() {
        gc.save();
        gc.setTransform(1, 0, 0, 1, 0, 0);
        double large = Math.sqrt(Math.abs(now.mxx * now.myy - now.mxy * now.myx));
        ink.width = now.width * large;
        ink.colour = now.line;
        ink.dashed = now.dashed;
        ink.fine = now.fine;
    }

    private void end() {
        gc.restore();
    }

    /** Whether nothing is to be seen of a line: it hid what is behind it, or only glowed. */
    private boolean unseen() {
        return dye != null && (now.hides || style.frame() == Frame.STICKER && now.width > 2.2 && now.line.getOpacity() < 0.16);
    }

    // What it draws

    public void clearRect(double x, double y, double w, double h) {
        gc.clearRect(x, y, w, h);
    }

    public void fillRect(double x, double y, double w, double h) {
        if (now.clears) {
            gc.clearRect(x, y, w, h);
        } else if (rounds && Dress.corner(w, h) > 0) {
            fillRoundRect(x, y, w, h, 0, 0);
        } else {
            gc.fillRect(x, y, w, h);
        }
    }

    public void strokeRect(double x, double y, double w, double h) {
        strokeRoundRect(x, y, w, h, 0, 0);
    }

    public void fillRoundRect(double x, double y, double w, double h, double wide, double tall) {
        if (dye == null || style.frame() == Frame.PANE && !now.clears) {
            gc.fillRoundRect(x, y, w, h, wide, tall);
        } else if (rounds && !now.clears) {
            double r = 2 * Dress.corner(w, h);
            gc.fillRoundRect(x, y, w, h, Math.max(r, wide), Math.max(r, tall));
        } else if (now.clears) {
            gc.clearRect(x, y, w, h);
        } else if (hand != null && upright()) {
            double left = x(x, y);
            double top = y(x, y);
            begin();
            hand.filled(ink, left, top, w * now.mxx, h * now.myy);
            end();
        } else {
            gc.fillRect(x, y, w, h);
        }
    }

    public void strokeRoundRect(double x, double y, double w, double h, double wide, double tall) {
        if (dye == null || style.frame() == Frame.PANE && !now.hides) {
            if (wide == 0 && tall == 0) {
                gc.strokeRect(x, y, w, h);
            } else {
                gc.strokeRoundRect(x, y, w, h, wide, tall);
            }
        } else if (rounds && !now.hides) {
            double r = 2 * Dress.corner(w, h);
            gc.strokeRoundRect(x, y, w, h, Math.max(r, wide), Math.max(r, tall));
        } else if (!unseen()) {
            if (hand != null && upright()) {
                double left = x(x, y);
                double top = y(x, y);
                begin();
                hand.box(ink, left, top, w * now.mxx, h * now.myy);
                end();
            } else {
                gc.strokeRect(x, y, w, h);
            }
        }
    }

    public void fillOval(double x, double y, double w, double h) {
        if (now.glows) {
            return;
        }
        if (dye == null || hand == null && !now.clears) {
            gc.fillOval(x, y, w, h);
        } else if (now.clears || !upright()) {
            round(x, y, w, h, 0, 360);
            outline.close();
            filled();
        } else {
            double left = x(x, y);
            double top = y(x, y);
            begin();
            hand.disc(ink, left, top, w * now.mxx, h * now.myy);
            end();
        }
    }

    public void strokeOval(double x, double y, double w, double h) {
        if (unseen()) {
            return;
        }
        if (hand == null || !upright()) {
            gc.strokeOval(x, y, w, h);
        } else {
            double left = x(x, y);
            double top = y(x, y);
            begin();
            hand.ring(ink, left, top, w * now.mxx, h * now.myy);
            end();
        }
    }

    private void round(double x, double y, double w, double h, double start, double length) {
        double[][] all = Outline.round(x + w / 2, y + h / 2, w / 2, h / 2, start, length);
        outline.clear();
        for (int i = 0; i < all[0].length; i++) {
            outline.line(x(all[0][i], all[1][i]), y(all[0][i], all[1][i]));
        }
    }

    public void fillArc(double x, double y, double w, double h, double start, double extent, ArcType closure) {
        if (hand == null && !now.clears) {
            gc.fillArc(x, y, w, h, start, extent, closure);
            return;
        }
        round(x, y, w, h, start, extent);
        if (closure == ArcType.ROUND) {
            outline.line(x(x + w / 2, y + h / 2), y(x + w / 2, y + h / 2));
        }
        outline.close();
        filled();
    }

    public void strokeArc(double x, double y, double w, double h, double start, double extent, ArcType closure) {
        if (unseen()) {
            return;
        }
        if (hand == null) {
            gc.strokeArc(x, y, w, h, start, extent, closure);
            return;
        }
        round(x, y, w, h, start, extent);
        if (closure == ArcType.ROUND) {
            outline.line(x(x + w / 2, y + h / 2), y(x + w / 2, y + h / 2));
        }
        if (closure != ArcType.OPEN) {
            outline.close();
        }
        drawn();
    }

    public void strokeLine(double x1, double y1, double x2, double y2) {
        if (unseen()) {
            return;
        }
        if (hand == null) {
            gc.strokeLine(x1, y1, x2, y2);
            return;
        }
        outline.clear();
        outline.move(x(x1, y1), y(x1, y1));
        outline.line(x(x2, y2), y(x2, y2));
        drawn();
    }

    private void through(double[] xs, double[] ys, int count) {
        outline.clear();
        for (int i = 0; i < count; i++) {
            outline.line(x(xs[i], ys[i]), y(xs[i], ys[i]));
        }
    }

    public void strokePolyline(double[] xs, double[] ys, int count) {
        if (unseen()) {
            return;
        }
        if (hand == null) {
            gc.strokePolyline(xs, ys, count);
            return;
        }
        through(xs, ys, count);
        drawn();
    }

    public void strokePolygon(double[] xs, double[] ys, int count) {
        if (unseen()) {
            return;
        }
        if (hand == null) {
            gc.strokePolygon(xs, ys, count);
            return;
        }
        through(xs, ys, count);
        outline.close();
        drawn();
    }

    public void fillPolygon(double[] xs, double[] ys, int count) {
        if (hand == null && !now.clears) {
            gc.fillPolygon(xs, ys, count);
            return;
        }
        through(xs, ys, count);
        outline.close();
        filled();
    }

    /** Draws the line of what was gathered. */
    private void drawn() {
        begin();
        for (int part = 0; part < outline.parts; part++) {
            hand.line(ink, outline.xs, outline.ys, outline.starts[part], outline.end(part), outline.closed[part]);
        }
        end();
    }

    /** Fills what was gathered, or takes it off. */
    private void filled() {
        if (now.clears) {
            gc.save();
            gc.setTransform(1, 0, 0, 1, 0, 0);
            outline.rows(1, (row, from, to) -> gc.clearRect(from, row, to - from, 1));
            gc.restore();
        } else {
            begin();
            hand.shape(ink, outline);
            end();
        }
    }

    public void fillText(String words, double x, double y) {
        // The letters made of dots stand on the dots of the screen.
        if (hand != null && style.frame() == Frame.DOTS && upright() && now.mxx == 1 && now.myy == 1) {
            gc.fillText(words, Math.round(x + now.tx) - now.tx, Math.round(y + now.ty) - now.ty);
        } else {
            gc.fillText(words, x, y);
        }
    }

    /** In the letters of the look, but in the colour that is given. */
    public void write(String words, double x, double y, Color colour, Font font) {
        setFont(font);
        gc.setFill(colour);
        now.clears = false;
        now.glows = false;
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        fillText(words, x, y);
    }

    public void fillText(String words, double x, double y, double room) {
        gc.fillText(words, x, y, room);
    }

    public void drawImage(Image image, double x, double y) {
        gc.drawImage(image, x, y);
    }

    public void drawImage(Image image, double x, double y, double w, double h) {
        gc.drawImage(image, x, y, w, h);
    }

    public void drawImage(Image image, double sx, double sy, double sw, double sh, double dx, double dy, double dw, double dh) {
        gc.drawImage(image, sx, sy, sw, sh, dx, dy, dw, dh);
    }

    // A line of many pieces

    /** Whether the points of it are gathered: for the hand, and for what is taken off. */
    private boolean gathers() {
        return dye != null;
    }

    public void beginPath() {
        gc.beginPath();
        outline.clear();
    }

    public void moveTo(double x, double y) {
        gc.moveTo(x, y);
        if (gathers()) {
            outline.move(x(x, y), y(x, y));
        }
    }

    public void lineTo(double x, double y) {
        gc.lineTo(x, y);
        if (gathers()) {
            outline.line(x(x, y), y(x, y));
        }
    }

    public void quadraticCurveTo(double cx, double cy, double x, double y) {
        gc.quadraticCurveTo(cx, cy, x, y);
        if (gathers()) {
            corner(x(cx, cy), y(cx, cy), x(x, y), y(x, y));
        }
    }

    /** A curve around a corner: the corner itself where lines only turn at right angles. */
    private void corner(double cx, double cy, double x, double y) {
        double fromX = outline.points == 0 ? cx : outline.xs[outline.points - 1];
        double fromY = outline.points == 0 ? cy : outline.ys[outline.points - 1];
        boolean right = Math.abs(fromX - cx) < 0.01 && Math.abs(cy - y) < 0.01 || Math.abs(fromY - cy) < 0.01 && Math.abs(cx - x) < 0.01;
        if (square && right && !now.fine && Math.max(Math.abs(x - fromX), Math.abs(y - fromY)) < 16) {
            outline.line(cx, cy);
            outline.line(x, y);
        } else if (outline.points > 0) {
            outline.quad(cx, cy, x, y);
        } else {
            outline.move(x, y);
        }
    }

    public void bezierCurveTo(double ax, double ay, double bx, double by, double x, double y) {
        gc.bezierCurveTo(ax, ay, bx, by, x, y);
        if (!gathers() || outline.points == 0) {
            return;
        }
        double fromX = outline.xs[outline.points - 1];
        double fromY = outline.ys[outline.points - 1];
        double px = x(ax, ay);
        double py = y(ax, ay);
        double qx = x(bx, by);
        double qy = y(bx, by);
        double toX = x(x, y);
        double toY = y(x, y);
        // It leaves and arrives the same way: across, then down, then across, or the other way round.
        boolean down = Math.abs(px - fromX) < 0.01 && Math.abs(qx - toX) < 0.01 && Math.abs(py - qy) < 0.01;
        boolean across = Math.abs(py - fromY) < 0.01 && Math.abs(qy - toY) < 0.01 && Math.abs(px - qx) < 0.01;
        if (square && !now.fine && (down || across)) {
            outline.line(px, py);
            outline.line(qx, qy);
            outline.line(toX, toY);
        } else {
            outline.cubic(px, py, qx, qy, toX, toY);
        }
    }

    public void arcTo(double x1, double y1, double x2, double y2, double radius) {
        gc.arcTo(x1, y1, x2, y2, radius);
        if (!gathers() || outline.points == 0) {
            return;
        }
        double cx = x(x1, y1);
        double cy = y(x1, y1);
        double ax = outline.xs[outline.points - 1] - cx;
        double ay = outline.ys[outline.points - 1] - cy;
        double bx = x(x2, y2) - cx;
        double by = y(x2, y2) - cy;
        double before = Math.hypot(ax, ay);
        double after = Math.hypot(bx, by);
        if (before < 0.01 || after < 0.01) {
            outline.line(cx, cy);
            return;
        }
        double half = Math.acos(Math.max(-1, Math.min(1, (ax * bx + ay * by) / before / after))) / 2;
        double far = radius * Math.sqrt(Math.abs(now.mxx * now.myy - now.mxy * now.myx)) / Math.max(0.01, Math.tan(half));
        outline.line(cx + ax / before * far, cy + ay / before * far);
        corner(cx, cy, cx + bx / after * far, cy + by / after * far);
    }

    public void arc(double x, double y, double rx, double ry, double start, double length) {
        gc.arc(x, y, rx, ry, start, length);
        if (gathers()) {
            double[][] all = Outline.round(x, y, rx, ry, start, length);
            for (int i = 0; i < all[0].length; i++) {
                outline.line(x(all[0][i], all[1][i]), y(all[0][i], all[1][i]));
            }
        }
    }

    public void rect(double x, double y, double w, double h) {
        gc.rect(x, y, w, h);
        if (gathers()) {
            outline.move(x(x, y), y(x, y));
            outline.line(x(x + w, y), y(x + w, y));
            outline.line(x(x + w, y + h), y(x + w, y + h));
            outline.line(x(x, y + h), y(x, y + h));
            outline.close();
        }
    }

    public void appendSVGPath(String path) {
        gc.appendSVGPath(path);
    }

    public void closePath() {
        gc.closePath();
        outline.close();
    }

    public void fill() {
        if (dye == null || outline.points == 0 || hand == null && !now.clears) {
            gc.fill();
        } else {
            filled();
        }
    }

    public void stroke() {
        if (unseen()) {
            return;
        }
        if (hand == null || outline.points == 0) {
            gc.stroke();
        } else {
            drawn();
        }
    }

    // What runs along a line

    /** Something runs along a line, the way the look has it; not when that is a light, as Kubo has it. */
    public boolean pulse(Flow.Along line, double head, Color colour) {
        if (hand == null) {
            return false;
        }
        State at = now;
        begin();
        hand.pulse(ink, new Flow.Along() {
            @Override
            public double length() {
                return line.length();
            }

            @Override
            public double[] at(double distance) {
                double[] its = line.at(distance);
                return new double[]{at.mxx * its[0] + at.mxy * its[1] + at.tx, at.myx * its[0] + at.myy * its[1] + at.ty};
            }
        }, head, dye().of(colour));
        end();
        return true;
    }
}
