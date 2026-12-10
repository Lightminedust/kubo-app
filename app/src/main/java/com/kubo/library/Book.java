package com.kubo.library;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A text Kubo carries with it, such as the library or the news, read from a plain file of its resources.
 *
 * <p>The file is cut into chapters by lines that start with {@code ===}. Inside a chapter:
 * <pre>
 * === menu label | note     a chapter, named in the menu, with a short note beside the name
 * # Title                   the chapter's title
 * &#64; words                   a short dim line, such as a date
 * ## Heading                a heading
 * - item                    one item of a list
 * [ok] [warn] [alert] [no]  a line opened by a state, the way the journal writes one
 * $ command                 a command, as typed
 * | key | value |           one row of a two column table
 * ![caption](file.png)      a picture of the library's, and what it shows
 * ---                       a line across
 * </pre>
 * Any other line belongs to a paragraph, and a blank line ends one. Inside a line, {@code **bold**},
 * {@code `code`} and {@code [text](https://…)} are read by {@link #spans(String)}.
 */
public final class Book {

    /** One part of a chapter, in the order it is read. */
    public sealed interface Block permits Title, Kicker, Heading, Paragraph, Item, Status, Code, Table, Picture, Rule {
    }

    public record Title(String text) implements Block {
    }

    public record Kicker(String text) implements Block {
    }

    public record Heading(String text) implements Block {
    }

    public record Paragraph(String text) implements Block {
    }

    public record Item(String text) implements Block {
    }

    public enum State { OK, WARN, ALERT, NO }

    public record Status(State state, String text) implements Block {
    }

    public record Code(List<String> lines) implements Block {
    }

    public record Table(List<Row> rows) implements Block {
    }

    public record Row(String key, String value) {
    }

    public record Picture(String file, String caption) implements Block {
    }

    public record Rule() implements Block {
    }

    /**
     * @param id    the menu label as written, which the news uses as the version
     * @param label the name in the menu
     * @param note  what stands beside it, or an empty string
     */
    public record Chapter(String id, String label, String note, List<Block> blocks) {

        /** The chapter's own title, or its menu label when it has none. */
        public String title() {
            for (Block block : blocks) {
                if (block instanceof Title title) {
                    return title.text();
                }
            }
            return label;
        }

        /** Every picture of the chapter, for the checks. */
        public List<Picture> pictures() {
            List<Picture> all = new ArrayList<>();
            for (Block block : blocks) {
                if (block instanceof Picture picture) {
                    all.add(picture);
                }
            }
            return all;
        }
    }

    /** A piece of a line: plain, bold, code, or a link with where it goes. */
    public record Span(Kind kind, String text, String url) {
        public enum Kind { TEXT, BOLD, CODE, LINK }
    }

    private final List<Chapter> chapters;

    private Book(List<Chapter> chapters) {
        this.chapters = List.copyOf(chapters);
    }

    public List<Chapter> chapters() {
        return chapters;
    }

    /** The chapter of that id, such as a version in the news, or null. */
    public Chapter chapter(String id) {
        for (Chapter chapter : chapters) {
            if (chapter.id().equalsIgnoreCase(id)) {
                return chapter;
            }
        }
        return null;
    }

    /** Where the texts are, under the resources. */
    public static final String ROOT = "/com/kubo/library/";

    /**
     * The book of that name in that language, such as {@code library} in {@code fr}, falling back to English when
     * the language has none. Empty when neither is there.
     */
    public static Book load(String name, String language) {
        String text = read(ROOT + language + "/" + name + ".txt");
        if (text == null && !"en".equals(language)) {
            text = read(ROOT + "en/" + name + ".txt");
        }
        return parse(text == null ? "" : text);
    }

    private static String read(String resource) {
        try (InputStream in = Book.class.getResourceAsStream(resource)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException unreadable) {
            return null;
        }
    }

    /** The picture's address among the resources, in the language asked for when it has its own, or null. */
    public static java.net.URL picture(String file, String language) {
        if (file == null || file.isBlank() || file.contains("..") || file.contains("/") || file.contains("\\")) {
            return null;
        }
        java.net.URL own = "en".equals(language) ? null : Book.class.getResource(ROOT + "images/" + language + "/" + file);
        return own != null ? own : Book.class.getResource(ROOT + "images/" + file);
    }

    public static Book parse(String text) {
        List<Chapter> chapters = new ArrayList<>();
        String id = null;
        String label = null;
        String note = "";
        List<Block> blocks = new ArrayList<>();
        StringBuilder paragraph = new StringBuilder();
        List<String> code = new ArrayList<>();
        List<Row> rows = new ArrayList<>();

        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        for (String raw : lines) {
            String line = raw.strip();
            boolean isCode = line.startsWith("$ ") || line.equals("$");
            boolean isRow = line.startsWith("|") && line.endsWith("|") && line.length() > 1;
            if (!isCode && !code.isEmpty()) {
                blocks.add(new Code(List.copyOf(code)));
                code.clear();
            }
            if (!isRow && !rows.isEmpty()) {
                blocks.add(new Table(List.copyOf(rows)));
                rows.clear();
            }
            boolean continues = !line.isEmpty() && !line.startsWith("===") && !line.startsWith("#")
                    && !line.startsWith("@ ") && !line.startsWith("- ") && !line.startsWith("![") && !isCode && !isRow
                    && !line.equals("---") && state(line) == null;
            if (!continues && paragraph.length() > 0) {
                blocks.add(new Paragraph(paragraph.toString()));
                paragraph.setLength(0);
            }
            if (line.isEmpty() || line.startsWith("//")) {
                continue;
            }
            if (line.startsWith("===")) {
                if (label != null) {
                    chapters.add(new Chapter(id, label, note, List.copyOf(blocks)));
                }
                blocks.clear();
                String head = line.substring(3).strip();
                int bar = head.indexOf('|');
                label = (bar < 0 ? head : head.substring(0, bar)).strip();
                note = bar < 0 ? "" : head.substring(bar + 1).strip();
                id = label;
                continue;
            }
            if (label == null) {
                // Text before the first chapter is a chapter of its own, named by its title.
                label = "";
                id = "";
            }
            if (line.startsWith("## ")) {
                blocks.add(new Heading(line.substring(3).strip()));
            } else if (line.startsWith("# ")) {
                blocks.add(new Title(line.substring(2).strip()));
            } else if (line.startsWith("@ ")) {
                blocks.add(new Kicker(line.substring(2).strip()));
            } else if (line.startsWith("- ")) {
                blocks.add(new Item(line.substring(2).strip()));
            } else if (isCode) {
                code.add(line.length() > 2 ? line.substring(2) : "");
            } else if (isRow) {
                String[] cells = line.substring(1, line.length() - 1).split("\\|", 2);
                rows.add(new Row(cells[0].strip(), cells.length > 1 ? cells[1].strip() : ""));
            } else if (line.equals("---")) {
                blocks.add(new Rule());
            } else if (line.startsWith("![")) {
                int close = line.indexOf("](");
                if (close > 0 && line.endsWith(")")) {
                    blocks.add(new Picture(line.substring(close + 2, line.length() - 1).strip(),
                            line.substring(2, close).strip()));
                }
            } else if (state(line) != null) {
                State state = state(line);
                blocks.add(new Status(state, line.substring(line.indexOf(']') + 1).strip()));
            } else {
                if (paragraph.length() > 0) {
                    paragraph.append(' ');
                }
                paragraph.append(line);
            }
        }
        if (!code.isEmpty()) {
            blocks.add(new Code(List.copyOf(code)));
        }
        if (!rows.isEmpty()) {
            blocks.add(new Table(List.copyOf(rows)));
        }
        if (paragraph.length() > 0) {
            blocks.add(new Paragraph(paragraph.toString()));
        }
        if (label != null) {
            if (label.isEmpty()) {
                Chapter untitled = new Chapter("", "", "", List.copyOf(blocks));
                label = untitled.title();
            }
            chapters.add(new Chapter(id, label, note, List.copyOf(blocks)));
        }
        return new Book(chapters);
    }

    private static State state(String line) {
        String lower = line.toLowerCase(Locale.ROOT);
        if (lower.startsWith("[ok]")) {
            return State.OK;
        }
        if (lower.startsWith("[warn]")) {
            return State.WARN;
        }
        if (lower.startsWith("[alert]")) {
            return State.ALERT;
        }
        if (lower.startsWith("[no]")) {
            return State.NO;
        }
        return null;
    }

    /** A line cut into what is plain, bold, code and links. Marks left open are read as they are. */
    public static List<Span> spans(String text) {
        List<Span> spans = new ArrayList<>();
        StringBuilder plain = new StringBuilder();
        int at = 0;
        while (at < text.length()) {
            char c = text.charAt(at);
            if (c == '*' && text.startsWith("**", at)) {
                int end = text.indexOf("**", at + 2);
                if (end > at + 2) {
                    flush(spans, plain);
                    spans.add(new Span(Span.Kind.BOLD, text.substring(at + 2, end), null));
                    at = end + 2;
                    continue;
                }
            } else if (c == '`') {
                int end = text.indexOf('`', at + 1);
                if (end > at + 1) {
                    flush(spans, plain);
                    spans.add(new Span(Span.Kind.CODE, text.substring(at + 1, end), null));
                    at = end + 1;
                    continue;
                }
            } else if (c == '[') {
                int middle = text.indexOf("](", at + 1);
                int end = middle < 0 ? -1 : text.indexOf(')', middle + 2);
                if (middle > at + 1 && end > middle + 2) {
                    String url = text.substring(middle + 2, end).strip();
                    if (url.startsWith("https://") || url.startsWith("mailto:")) {
                        flush(spans, plain);
                        spans.add(new Span(Span.Kind.LINK, text.substring(at + 1, middle), url));
                        at = end + 1;
                        continue;
                    }
                }
            }
            plain.append(c);
            at++;
        }
        flush(spans, plain);
        return spans;
    }

    private static void flush(List<Span> spans, StringBuilder plain) {
        if (plain.length() > 0) {
            spans.add(new Span(Span.Kind.TEXT, plain.toString(), null));
            plain.setLength(0);
        }
    }
}
