package com.kubo.library;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Words looked for in a book, whatever their case and their accents. */
public final class BookFind {

    /**
     * One place that holds them.
     *
     * @param block   which block of the chapter
     * @param heading the heading it stands under, or empty
     * @param before  what comes before the words, cut at a word when it is long
     * @param match   the words as they are written there
     */
    public record Hit(int chapter, int block, String heading, String before, String match, String after) {
    }

    /** Fewer letters than that would be found everywhere. */
    public static final int LEAST = 2;
    private static final int BEFORE = 30;
    private static final int AFTER = 70;

    private BookFind() {
    }

    /** The places that hold every one of the words, in the order they are read. */
    public static List<Hit> find(Book book, String wanted) {
        String[] words = fold(wanted == null ? "" : wanted).strip().split("\\s+");
        List<Hit> hits = new ArrayList<>();
        if (words.length == 0 || String.join("", words).length() < LEAST) {
            return hits;
        }
        for (int chapter = 0; chapter < book.chapters().size(); chapter++) {
            List<Book.Block> blocks = book.chapters().get(chapter).blocks();
            String heading = "";
            for (int block = 0; block < blocks.size(); block++) {
                if (blocks.get(block) instanceof Book.Heading its) {
                    heading = its.text();
                }
                for (String text : texts(blocks.get(block))) {
                    Hit hit = hit(chapter, block, blocks.get(block) instanceof Book.Heading ? "" : heading, text, words);
                    if (hit != null) {
                        hits.add(hit);
                        break;
                    }
                }
            }
        }
        return hits;
    }

    private static Hit hit(int chapter, int block, String heading, String text, String[] words) {
        String flat = fold(text);
        for (String word : words) {
            if (!flat.contains(word)) {
                return null;
            }
        }
        int at = flat.indexOf(words[0]);
        int end = at + words[0].length();
        int from = at <= BEFORE ? 0 : text.indexOf(' ', at - BEFORE) + 1;
        if (from > at || from == 0 && at > BEFORE) {
            from = at;
        }
        int to = text.length() - end <= AFTER ? text.length() : text.lastIndexOf(' ', end + AFTER);
        if (to < end) {
            to = end;
        }
        return new Hit(chapter, block, heading, (from > 0 ? "… " : "") + text.substring(from, at), text.substring(at, end),
                text.substring(end, to) + (to < text.length() ? "\u00a0…" : ""));
    }

    /** What a block says, without its marks; a table says as many things as it has rows. */
    static List<String> texts(Book.Block block) {
        return switch (block) {
            case Book.Title title -> List.of(plain(title.text()));
            case Book.Kicker kicker -> List.of(plain(kicker.text()));
            case Book.Heading heading -> List.of(plain(heading.text()));
            case Book.Paragraph paragraph -> List.of(plain(paragraph.text()));
            case Book.Item item -> List.of(plain(item.text()));
            case Book.Status status -> List.of(plain(status.text()));
            case Book.Code code -> code.lines();
            case Book.Table table -> table.rows().stream().map(row -> plain(row.key()) + "  " + plain(row.value())).toList();
            case Book.Picture picture -> List.of(plain(picture.caption()));
            case Book.Rule rule -> List.of();
        };
    }

    private static String plain(String text) {
        StringBuilder all = new StringBuilder();
        Book.spans(text).forEach(span -> all.append(span.text()));
        return all.toString();
    }

    /** Small letters without accents, one for one: what is found stands at the same place in the text as it is written. */
    static String fold(String text) {
        StringBuilder all = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char letter = text.charAt(i);
            all.append(letter < 128 ? letter : Normalizer.normalize(String.valueOf(letter), Normalizer.Form.NFD).charAt(0));
        }
        return all.toString().toLowerCase(Locale.ROOT);
    }
}
