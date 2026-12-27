package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.line.Reply;
import com.kubo.databases.redis.RedisLines;
import com.kubo.databases.redis.RedisTalk;
import com.kubo.databases.redis.Value;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataWords;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** What came back for each command, drawn as what it is: a figure, a text, a table of names and values, a list. The last one is on top. */
final class Answers extends ClickMap {

    private static final double HEAD = 26;
    private static final double LINE = 19;
    private static final int MOST = 400;

    /** @param name what stands before the value, its place or its field; empty for none */
    private record Line(int depth, String name, boolean named, String said, Color ink) {
    }

    /** @param stop why it was not sent, with what sends it all the same */
    private record Answer(String asked, List<Line> lines, Duration took, RedisTalk.Undo undo, boolean refused, String stop, Runnable anyway) {
        double tall() {
            return HEAD + Math.max(1, lines.size()) * LINE + 12;
        }
    }

    private final List<Answer> all = new ArrayList<>();
    private Consumer<RedisTalk.Undo> onUndo;
    private Consumer<String> onAgain;
    private Consumer<String> onClip;

    Answers() {
        super(true);
    }

    @Override
    protected double beyond() {
        return 8;
    }

    void setHands(Consumer<RedisTalk.Undo> onUndo, Consumer<String> onAgain, Consumer<String> onClip) {
        this.onUndo = onUndo;
        this.onAgain = onAgain;
        this.onClip = onClip;
    }

    void add(String asked, RedisTalk.Ran ran) {
        List<Line> lines = new ArrayList<>();
        lines(lines, ran.reply(), 0, "", false, pairs(asked));
        put(new Answer(asked, lines, ran.took(), ran.undo() != null && ran.undo().possible() ? ran.undo() : null, ran.reply().refused(), "", null));
    }

    void failed(String asked, String why) {
        put(new Answer(asked, List.of(new Line(0, "", false, why, FineSigns.FAULT)), null, null, true, "", null));
    }

    /** It is not sent before somebody says so. */
    void stop(String asked, String why, Runnable anyway) {
        put(new Answer(asked, List.of(new Line(0, "", false, why, FineSigns.FAULT)), null, null, true, why, anyway));
    }

    private void put(Answer one) {
        all.removeIf(its -> its.anyway() != null);
        all.add(0, one);
        while (all.size() > 60) {
            all.remove(all.size() - 1);
        }
        scrollTo(0);
        paint();
    }

    boolean isEmpty() {
        return all.isEmpty();
    }

    void undone(RedisTalk.Undo undo) {
        all.replaceAll(one -> one.undo() == undo ? new Answer(one.asked(), one.lines(), one.took(), null, one.refused(), "", null) : one);
        paint();
    }

    /** Whether what comes back is a name, then its value, and so on. */
    private static boolean pairs(String asked) {
        return asked.strip().matches("(?is)(HGETALL|CONFIG\\s+GET|XINFO|MEMORY\\s+STATS|PUBSUB\\s+NUMSUB)\\b.*|(ZRANGE|ZREVRANGE|ZRANGEBYSCORE)\\b.*\\bWITHSCORES\\b.*");
    }

    /** Whether a list inside of another one is such names and values, which Redis does not say. */
    private static boolean names(List<Reply> each) {
        for (int i = 0; i < each.size(); i += 2) {
            if (!(each.get(i) instanceof Reply.Bytes one) || !Value.shown(one.bytes()).matches("[a-z][a-z-]*")) {
                return false;
            }
        }
        return each.size() > 3 && each.size() % 2 == 0;
    }

    private static void lines(List<Line> all, Reply reply, int depth, String name, boolean named, boolean pairs) {
        if (all.size() > MOST) {
            return;
        }
        switch (reply) {
            case Reply.Many many -> {
                List<Reply> each = many.list();
                if (!name.isEmpty()) {
                    all.add(new Line(depth, name, named, each.isEmpty() ? t("nothing") : "", MapSigns.MUTED));
                    depth++;
                } else if (each.isEmpty()) {
                    all.add(new Line(depth, "", false, t("nothing"), MapSigns.MUTED));
                }
                if (pairs && depth == 0 && each.size() % 2 == 0 && !(each.get(0) instanceof Reply.Many) || depth > 0 && names(each)) {
                    for (int i = 0; i < each.size(); i += 2) {
                        lines(all, each.get(i + 1), depth, Value.shown(each.get(i).bytes()), true, false);
                    }
                } else {
                    for (int i = 0; i < each.size(); i++) {
                        lines(all, each.get(i), depth, String.valueOf(i + 1), false, pairs);
                    }
                }
            }
            case Reply.Nothing nothing -> all.add(new Line(depth, name, named, t("nothing"), MapSigns.MUTED));
            case Reply.Figure figure -> all.add(new Line(depth, name, named, String.valueOf(figure.value()), MapSigns.AMBER));
            case Reply.Refused refused -> all.add(new Line(depth, name, named, RedisTalk.plain(refused.text()), FineSigns.FAULT));
            case Reply.Said said -> all.add(new Line(depth, name, named, said.text(), MapSigns.GREEN));
            case Reply.Bytes bytes -> {
                String[] rows = Value.shown(bytes.bytes()).split("\r?\n", -1);
                for (int i = 0; i < rows.length && all.size() <= MOST; i++) {
                    all.add(new Line(depth, i == 0 ? name : "", named, rows[i], TEXT));
                }
            }
        }
    }

    @Override
    protected double content(double width) {
        return all.stream().mapToDouble(Answer::tall).sum() + 4;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        double y = 4 - Math.round(offset());
        for (Answer one : all) {
            if (y + one.tall() > 0 && y < h) {
                answer(gc, one, w, h, y);
            }
            y += one.tall();
        }
    }

    private void answer(GraphicsContext gc, Answer one, double w, double h, double top) {
        double y = top + 10;
        gc.setFill(one.refused() ? FineSigns.FAULT : FineSigns.VIOLET);
        gc.fillRect(0, top + 3, 2, one.tall() - 14);
        double right = w - 4;
        if (one.took() != null) {
            right -= writeTo(gc, took(one.took()), right, y, QUIET, FineSigns.SAID) + 16;
        }
        if (one.anyway() != null) {
            right -= width(t("send it anyway"), SMALL);
            verb(gc, t("send it anyway"), right, y, FineSigns.FAULT, one.anyway());
            right -= 16;
        } else {
            String copy = com.kubo.i18n.Words.context("verb", "copy");
            right -= width(copy, SMALL);
            verb(gc, copy, right, y, Color.WHITE, onClip == null ? null : () -> onClip.accept(String.join("\n", one.lines().stream()
                    .map(line -> "  ".repeat(line.depth()) + (line.name().isEmpty() ? "" : line.name() + "  ") + line.said()).toList())));
            right -= 16;
            if (one.undo() != null) {
                right -= width(t("undo"), SMALL);
                verb(gc, t("undo"), right, y, MapSigns.AMBER, onUndo == null ? null : () -> onUndo.accept(one.undo()));
                right -= 16;
            }
        }
        String asked = one.asked().replace('\n', ' ');
        boolean hot = onAgain != null && hit(10, top, right - 24, 22, () -> onAgain.accept(one.asked()));
        write(gc, cut(asked, FineSigns.STRONG, right - 24), 14, y, hot ? Color.WHITE : MapSigns.DIM, FineSigns.STRONG);
        y = top + HEAD + 6;
        double names = Math.min(w * 0.4, one.lines().stream().limit(MOST).filter(line -> !line.name().isEmpty())
                .mapToDouble(line -> width(line.name(), FineSigns.LINE)).max().orElse(0));
        for (Line line : one.lines()) {
            if (y > h + LINE) {
                break;
            }
            if (y > -LINE) {
                double x = 14 + line.depth() * 18;
                if (!line.name().isEmpty()) {
                    write(gc, cut(line.name(), FineSigns.LINE, names), x, y, line.named() ? MapSigns.CYAN : QUIET, FineSigns.LINE);
                }
                x += names > 0 ? names + 16 : 0;
                write(gc, cut(line.said().length() > 600 ? line.said().substring(0, 600) : line.said(), FineSigns.LINE, w - x - 6), x, y, line.ink(),
                        FineSigns.LINE);
            }
            y += LINE;
        }
    }

    private static String took(Duration took) {
        double ms = took.toNanos() / 1e6;
        return ms < 10 ? String.format(java.util.Locale.ROOT, "%.1f ms", ms) : DataWords.many(Math.round(ms)) + " ms";
    }

    /** The commands that were sent, the last first, each once. */
    List<String> asked() {
        return all.stream().filter(one -> one.anyway() == null).map(Answer::asked).distinct().toList();
    }

    static boolean dangerous(String line) {
        com.kubo.databases.redis.RedisBook.Word word = RedisLines.blank(line) ? null : RedisLines.word(RedisLines.cut(line));
        return word != null && (word.act() == com.kubo.databases.redis.RedisBook.Act.END || word.whole());
    }
}
