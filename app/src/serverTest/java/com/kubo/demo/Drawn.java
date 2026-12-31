package com.kubo.demo;

import com.kubo.ui.look.Brush;

import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.text.Font;
import javafx.scene.text.Text;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * The words written in Kubo's drawings, and where: a drawing is one canvas, whose words are no nodes, and the hand of
 * the demonstrations has to go to them the way a person does. They are read from what the canvas is about to send to
 * the screen, so nothing in Kubo knows about it.
 */
public final class Drawn {

    /** A word of a drawing, by its middle, in the canvas's own coordinates. */
    public record Word(String text, double x, double y, double width) {
    }

    /** What a drawing painted with no argument is painted with. */
    private static final List<String> PAINTERS = List.of("paint", "draw", "redraw", "repaint", "render");

    private Drawn() {
    }

    /** Draws the picture again and reads its words. To be called on the JavaFX thread. */
    public static List<Word> words(Canvas canvas) {
        try {
            Object before = buffer(canvas);
            List<Word> words = painted(canvas, before);
            // A drawing that takes a picture of itself meanwhile hands its instructions over: drawn once more.
            for (int i = 0; i < 3 && words == null; i++) {
                before = buffer(canvas);
                words = painted(canvas, before);
            }
            return words == null ? List.of() : words;
        } catch (ReflectiveOperationException gone) {
            throw new IllegalStateException(gone);
        }
    }

    /** The same, with what is written in several colours put back together: the tree writes "backup", then ".sh". */
    public static List<Word> whole(Canvas canvas) {
        List<Word> whole = new ArrayList<>();
        for (Word word : words(canvas)) {
            Word last = whole.isEmpty() ? null : whole.get(whole.size() - 1);
            double left = word.x() - word.width() / 2;
            if (last != null && Math.abs(last.y() - word.y()) < 0.1 && Math.abs(last.x() + last.width() / 2 - left) < 0.6) {
                double start = last.x() - last.width() / 2;
                double wide = last.width() + word.width();
                whole.set(whole.size() - 1, new Word(last.text() + word.text(), start + wide / 2, word.y(), wide));
            } else {
                whole.add(word);
            }
        }
        return whole;
    }

    private static List<Word> painted(Canvas canvas, Object buffer) throws ReflectiveOperationException {
        try {
            for (Node up = canvas; up != null; up = up.getParent()) {
                Method painter = painter(up);
                if (painter != null) {
                    painter.invoke(up);
                    break;
                }
                if (up.getClass().getSimpleName().equals("BranchCanvas")) {
                    // The tree of the files leaves its drawing to somebody else.
                    Object hand = field(up, "painter");
                    Method paint = hand.getClass().getDeclaredMethod("paint",
                            com.kubo.ui.look.Brush.class, double.class, double.class);
                    paint.setAccessible(true);
                    paint.invoke(hand, Brush.of(canvas), canvas.getWidth(), canvas.getHeight());
                    break;
                }
            }
            return buffer(canvas) == buffer ? read(buffer) : null;
        } catch (java.lang.reflect.InvocationTargetException early) {
            return List.of(); // Asked before it has anything to draw.
        }
    }

    private static Method painter(Node node) {
        for (Class<?> type = node.getClass(); type != null && type.getName().startsWith("com.kubo");
                type = type.getSuperclass()) {
            for (String name : PAINTERS) {
                try {
                    Method method = type.getDeclaredMethod(name);
                    method.setAccessible(true);
                    return method;
                } catch (NoSuchMethodException other) {
                    // Another name, or one of its parents.
                }
            }
        }
        return null;
    }

    private static Object buffer(Canvas canvas) throws ReflectiveOperationException {
        canvas.getGraphicsContext2D(); // One that nothing was drawn on yet has no instructions to read before this.
        Method method = Canvas.class.getDeclaredMethod("getBuffer");
        method.setAccessible(true);
        return method.invoke(canvas);
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static Object ask(Object font, String what) throws ReflectiveOperationException {
        Method method = font.getClass().getMethod(what);
        method.setAccessible(true);
        return method.invoke(font);
    }

    /** The instructions in the order they were given, as NGCanvas reads them. */
    private static List<Word> read(Object buffer) throws ReflectiveOperationException {
        ByteBuffer values = ByteBuffer.wrap((byte[]) field(buffer, "vals"), 0, (int) field(buffer, "writevalpos"))
                .order(ByteOrder.BIG_ENDIAN);
        Object[] objects = (Object[]) field(buffer, "objs");
        int next = 0;
        List<Word> words = new ArrayList<>();
        double[] at = {1, 0, 0, 0, 1, 0};
        int align = 0;
        int baseline = 2;
        double size = 12;
        String family = "Consolas";
        while (values.hasRemaining()) {
            int what = values.get();
            switch (what) {
                case 0, 4, 7, 18 -> skip(values, 4);
                case 1, 2, 3, 12, 13, 17, 60 -> next++;
                case 5, 6, 15, 16, 19, 20 -> skip(values, 1);
                case 10 -> baseline = values.get();
                case 8 -> {
                    if (objects[next] == null) {
                        return null; // Taken by a picture made meanwhile.
                    }
                    Object font = objects[next++];
                    size = ((Number) ask(font, "getSize")).doubleValue();
                    family = String.valueOf(ask(font, "getFamilyName"));
                }
                case 9 -> align = values.get();
                case 11 -> {
                    for (int i = 0; i < 6; i++) {
                        at[i] = values.getDouble();
                    }
                }
                case 14, 40, 45, 46, 47, 48 -> { }
                case 70 -> {
                    at = new double[] {1, 0, 0, 0, 1, 0};
                    align = 0;
                    baseline = 2;
                }
                case 25, 26, 27, 28, 29, 30, 43 -> skip(values, 16);
                case 31, 32, 33, 34, 44 -> skip(values, 24);
                case 41, 42, 71 -> skip(values, 8);
                case 50 -> {
                    skip(values, 16);
                    next++;
                }
                case 51 -> {
                    skip(values, 32);
                    next++;
                }
                case 52 -> skip(values, 12);
                case 35, 36 -> {
                    double x = values.getFloat();
                    double y = values.getFloat();
                    skip(values, 5);
                    String text = String.valueOf(objects[next++]);
                    double wide = width(text, family, size);
                    double middle = align == 1 ? x : align == 2 ? x - wide / 2 : x + wide / 2;
                    double centre = switch (baseline) {
                        case 0 -> y + size / 2;
                        case 2 -> y - size * 0.32;
                        case 3 -> y - size / 2;
                        default -> y;
                    };
                    // Kubo moves and scales its drawings, it never turns them.
                    words.add(new Word(text, at[0] * middle + at[2], at[4] * centre + at[5], wide * at[0]));
                }
                default -> throw new IllegalStateException("drawing instruction " + what);
            }
        }
        return words;
    }

    private static void skip(ByteBuffer values, int bytes) {
        values.position(values.position() + bytes);
    }

    private static double width(String text, String family, double size) {
        Text measured = new Text(text);
        measured.setFont(Font.font(family, size));
        return measured.getLayoutBounds().getWidth();
    }
}
