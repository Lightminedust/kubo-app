package com.kubo.ui.gemmie;

import static com.kubo.i18n.Words.t;

import com.kubo.library.Book;
import com.kubo.library.BookFind;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.List;
import java.util.function.BiConsumer;

/** Where the words looked for are in a book: the chapter, the heading, and the line that holds them. */
final class BookHits extends ClickMap {

    private static final double X = 16;
    private static final double LINE = 16;
    private static final double GAP = 14;

    private final Book book;
    private final BiConsumer<Integer, Integer> onPick;
    private List<BookFind.Hit> hits = List.of();
    private int picked = -1;

    BookHits(Book book, BiConsumer<Integer, Integer> onPick) {
        super(false);
        this.book = book;
        this.onPick = onPick;
    }

    void show(List<BookFind.Hit> hits) {
        this.hits = List.copyOf(hits);
        picked = -1;
        scrollTo(0);
        paint();
    }

    /** Opens the first one, or the one after the last opened. */
    void next() {
        if (!hits.isEmpty()) {
            pick((picked + 1) % hits.size());
        }
    }

    private void pick(int index) {
        picked = index;
        follow();
        paint();
        onPick.accept(hits.get(index).chapter(), hits.get(index).block());
    }

    private static String said(BookFind.Hit hit) {
        return hit.before() + hit.match() + hit.after();
    }

    private static List<String> lines(BookFind.Hit hit, double w) {
        return wrapped(said(hit), FineSigns.SAID, w - X - 14, 4, " ");
    }

    private static double tall(BookFind.Hit hit, double w) {
        return LINE + 4 + lines(hit, w).size() * LINE + GAP;
    }

    @Override
    protected double content(double width) {
        return hits.stream().mapToDouble(hit -> tall(hit, width)).sum() + 8;
    }

    @Override
    protected double[] picked() {
        double y = 4;
        for (int i = 0; i < hits.size(); i++) {
            double tall = tall(hits.get(i), getWidth());
            if (i == picked) {
                return new double[]{y, y + tall};
            }
            y += tall;
        }
        return null;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (hits.isEmpty()) {
            write(gc, t("nothing"), X, 20, MUTED, FineSigns.LINE);
            return;
        }
        double y = 4 - Math.round(offset());
        for (int i = 0; i < hits.size(); i++) {
            BookFind.Hit hit = hits.get(i);
            double tall = tall(hit, w);
            int index = i;
            if (y + tall > 0 && y < h) {
                boolean hot = hit(4, y, w - 8, tall - 4, () -> pick(index));
                if (i == picked || hot) {
                    gc.setFill(i == picked ? PICKED : HOVER);
                    gc.fillRoundRect(4, y, w - 8, tall - 4, 6, 6);
                }
                double line = y + 14;
                double x = X + write(gc, book.chapters().get(hit.chapter()).label(), X, line, i == picked || hot ? Color.WHITE : TEXT,
                        FineSigns.STRONG);
                if (!hit.heading().isEmpty()) {
                    write(gc, cut(hit.heading(), FineSigns.SAID, w - x - 20), x + 10, line, MUTED, FineSigns.SAID);
                }
                line += LINE + 4;
                int from = hit.before().length();
                int to = from + hit.match().length();
                int at = 0;
                String all = said(hit);
                for (String words : lines(hit, w)) {
                    int its = all.indexOf(words, at);
                    // The last line may be cut: it is looked for without its end.
                    at = Math.max(at, its >= 0 || !words.endsWith("…") ? its : all.indexOf(words.substring(0, words.length() - 1).strip(), at));
                    lit(gc, words, at, from, to, line);
                    at += words.length();
                    line += LINE;
                }
            }
            y += tall;
        }
    }

    /** A line of it, the words looked for in light. */
    private static void lit(GraphicsContext gc, String words, int at, int from, int to, double y) {
        int start = Math.max(0, Math.min(words.length(), from - at));
        int end = Math.max(start, Math.min(words.length(), to - at));
        double x = X;
        x += write(gc, words.substring(0, start), x, y, MapSigns.DIM, FineSigns.SAID);
        x += write(gc, words.substring(start, end), x, y, MapSigns.CYAN, FineSigns.TIGHT);
        write(gc, words.substring(end), x, y, MapSigns.DIM, FineSigns.SAID);
    }
}
