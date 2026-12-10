package com.kubo.library;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** The books Kubo carries, how they are read, and the start that shows the message once and the news once. */
class BookTest {

    private static final List<String> BOOKS = List.of("library", "news", "thanks");
    private static final List<String> LANGUAGES = List.of("en", "fr");

    @Test
    void readsChaptersAndTheirBlocks() {
        Book book = Book.parse(String.join("\n",
                "=== first | note",
                "# A title",
                "@ a date",
                "A paragraph that",
                "goes on.",
                "",
                "## heading",
                "- one",
                "- two",
                "[ok] fine",
                "[warn] careful",
                "$ ls -la",
                "$ df -h",
                "| key | value |",
                "| other | more |",
                "![what it shows](picture.png)",
                "---",
                "=== second",
                "Just words."));
        assertEquals(2, book.chapters().size());
        Book.Chapter first = book.chapters().get(0);
        assertEquals("first", first.label());
        assertEquals("note", first.note());
        assertEquals("A title", first.title());
        List<Book.Block> blocks = first.blocks();
        assertInstanceOf(Book.Title.class, blocks.get(0));
        assertInstanceOf(Book.Kicker.class, blocks.get(1));
        assertEquals(new Book.Paragraph("A paragraph that goes on."), blocks.get(2));
        assertEquals(new Book.Heading("heading"), blocks.get(3));
        assertEquals(new Book.Item("one"), blocks.get(4));
        assertEquals(new Book.Item("two"), blocks.get(5));
        assertEquals(new Book.Status(Book.State.OK, "fine"), blocks.get(6));
        assertEquals(new Book.Status(Book.State.WARN, "careful"), blocks.get(7));
        assertEquals(new Book.Code(List.of("ls -la", "df -h")), blocks.get(8));
        assertEquals(new Book.Table(List.of(new Book.Row("key", "value"), new Book.Row("other", "more"))),
                blocks.get(9));
        assertEquals(new Book.Picture("picture.png", "what it shows"), blocks.get(10));
        assertInstanceOf(Book.Rule.class, blocks.get(11));
        assertEquals("second", book.chapters().get(1).title());
        assertEquals(List.of(new Book.Paragraph("Just words.")), book.chapters().get(1).blocks());
    }

    @Test
    void cutsALineIntoBoldCodeAndLinks() {
        List<Book.Span> spans = Book.spans("run **this** with `ls` or [read](https://example.com) and [not](file:x)");
        assertEquals(List.of(
                new Book.Span(Book.Span.Kind.TEXT, "run ", null),
                new Book.Span(Book.Span.Kind.BOLD, "this", null),
                new Book.Span(Book.Span.Kind.TEXT, " with ", null),
                new Book.Span(Book.Span.Kind.CODE, "ls", null),
                new Book.Span(Book.Span.Kind.TEXT, " or ", null),
                new Book.Span(Book.Span.Kind.LINK, "read", "https://example.com"),
                new Book.Span(Book.Span.Kind.TEXT, " and [not](file:x)", null)), spans);
        // A mark left open is read as it is.
        assertEquals(List.of(new Book.Span(Book.Span.Kind.TEXT, "a ** b ` c", null)), Book.spans("a ** b ` c"));
    }

    @Test
    void picturesStayInTheLibrary() {
        assertTrue(Book.picture("../kubo.css", "en") == null);
        assertTrue(Book.picture("images/x.png", "en") == null);
        assertTrue(Book.picture("", "fr") == null);
    }

    @Test
    void everyBookIsThereInBothLanguagesWithTheSameChapters() {
        for (String name : BOOKS) {
            Book english = Book.load(name, "en");
            Book french = Book.load(name, "fr");
            assertFalse(english.chapters().isEmpty(), name);
            assertEquals(english.chapters().size(), french.chapters().size(), name + ": chapters");
            for (int index = 0; index < english.chapters().size(); index++) {
                Book.Chapter en = english.chapters().get(index);
                Book.Chapter fr = french.chapters().get(index);
                assertEquals(en.pictures().size(), fr.pictures().size(), name + " / " + en.label() + ": pictures");
                assertEquals(en.note(), fr.note(), name + " / " + en.label() + ": note");
                assertFalse(en.blocks().isEmpty(), name + " / " + en.label());
            }
        }
        // The news is one chapter a version, the newest first, with the same versions in both languages.
        Book english = Book.load("news", "en");
        Book french = Book.load("news", "fr");
        for (int index = 0; index < english.chapters().size(); index++) {
            assertEquals(english.chapters().get(index).id(), french.chapters().get(index).id());
            assertTrue(english.chapters().get(index).id().matches("\\d+\\.\\d+\\.\\d+"));
        }
    }

    @Test
    void everyPictureIsThere() {
        for (String name : BOOKS) {
            for (String language : LANGUAGES) {
                for (Book.Chapter chapter : Book.load(name, language).chapters()) {
                    for (Book.Picture picture : chapter.pictures()) {
                        assertNotNull(Book.picture(picture.file(), language),
                                language + "/" + name + " / " + chapter.label() + ": " + picture.file());
                        assertFalse(picture.caption().isBlank(), picture.file() + " has no caption");
                    }
                }
            }
        }
    }

    @Test
    void theNewsCoversTheVersionBeingBuilt() throws IOException {
        Properties gradle = new Properties();
        try (InputStream in = Files.newInputStream(Path.of("..", "gradle.properties"))) {
            gradle.load(in);
        }
        String version = gradle.getProperty("appVersion");
        assertNotNull(Book.load("news", "en").chapter(version), "no news for " + version);
    }

    @Test
    void theMessageAsksWhatItShould() {
        for (String language : LANGUAGES) {
            Book.Chapter message = Book.load("thanks", language).chapters().get(0);
            long items = message.blocks().stream().filter(block -> block instanceof Book.Item).count();
            assertEquals(4, items, language);
            String all = message.blocks().toString();
            assertTrue(all.contains("r/Gemmie") && all.contains("YouTube") && all.contains("GitHub"), language);
        }
    }

    /** The texts follow the rules of Kubo's words: no long dashes, no hyphen standing between spaces. */
    @Test
    void theTextsUseNoDashes() throws IOException {
        Pattern dash = Pattern.compile("—|–| - ");
        for (String name : BOOKS) {
            for (String language : LANGUAGES) {
                String resource = Book.ROOT + language + "/" + name + ".txt";
                try (InputStream in = Book.class.getResourceAsStream(resource)) {
                    assertNotNull(in, resource);
                    String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    Matcher found = dash.matcher(text);
                    if (found.find()) {
                        fail(resource + " has a dash near: " + text.substring(Math.max(0, found.start() - 30),
                                Math.min(text.length(), found.end() + 30)));
                    }
                }
            }
        }
    }

    @Test
    void theMessageComesOnceThenTheNewsOncePerUpdate(@TempDir Path home) {
        Greeting greeting = new Greeting(home.resolve(".kubo").resolve("greeted.properties"));
        assertEquals(Greeting.Due.THANKS, greeting.due("1.8.0", true));
        greeting.thanked("1.8.0");
        assertTrue(Files.isRegularFile(greeting.file()));
        // The same version again: nothing, and not its news either, which the message already points to.
        assertEquals(Greeting.Due.NOTHING, greeting.due("1.8.0", true));
        // The next update: its news, once.
        assertEquals(Greeting.Due.NEWS, greeting.due("1.9.0", true));
        greeting.newsSeen("1.9.0");
        assertEquals(Greeting.Due.NOTHING, greeting.due("1.9.0", true));
        // An update with nothing written about it shows nothing, and never the message again.
        assertEquals(Greeting.Due.NOTHING, greeting.due("1.9.1", false));
        assertEquals(Greeting.Due.NOTHING, greeting.due(null, true));
    }

    @Test
    void aBuildWithoutAVersionStillThanksOnce(@TempDir Path home) {
        Greeting greeting = new Greeting(home.resolve("greeted.properties"));
        assertEquals(Greeting.Due.THANKS, greeting.due(null, false));
        greeting.thanked(null);
        assertEquals(Greeting.Due.NOTHING, greeting.due(null, false));
        assertEquals(Greeting.Due.NEWS, greeting.due("1.8.0", true));
    }
}
