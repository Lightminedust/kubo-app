package com.kubo.library;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the search of the library finds, and how each place is shown. */
class BookFindTest {

    private static final Book BOOK = Book.parse(String.join("\n",
            "=== net | ports",
            "# Le réseau",
            "",
            "## pare-feu",
            "Chaque port ouvert est dessiné devant le Pare-Feu.",
            "",
            "- un port fermé",
            "",
            "=== keys | tokens",
            "# Keys",
            "",
            "A private key which no passphrase protects opens the same doors to whoever copies it, and that is why it"
                    + " is drawn first on the map, before all of the others that are kept as they should be.",
            ""));

    @Test
    void looksPastCaseAndAccents() {
        List<BookFind.Hit> hits = BookFind.find(BOOK, "RESEAU");
        assertEquals(1, hits.size());
        assertEquals("réseau", hits.get(0).match());
        assertEquals("Le ", hits.get(0).before());
        assertEquals("", hits.get(0).after());
    }

    @Test
    void everyWordMustBeThere() {
        assertEquals(2, BookFind.find(BOOK, "port").size());
        List<BookFind.Hit> both = BookFind.find(BOOK, "port ferme");
        assertEquals(1, both.size());
        assertEquals("pare-feu", both.get(0).heading());
        assertTrue(BookFind.find(BOOK, "port passphrase").isEmpty());
    }

    @Test
    void aHeadingIsNotSaidTwice() {
        BookFind.Hit first = BookFind.find(BOOK, "pare-feu").get(0);
        assertEquals("", first.heading());
        assertEquals("pare-feu", first.match());
    }

    @Test
    void aLongTextIsCutAtItsWords() {
        BookFind.Hit hit = BookFind.find(BOOK, "copies").get(0);
        assertEquals(1, hit.chapter());
        assertTrue(hit.before().startsWith("… "), hit.before());
        assertTrue(hit.after().endsWith("\u00a0…"), hit.after());
        String whole = BookFind.texts(BOOK.chapters().get(1).blocks().get(hit.block())).get(0);
        assertTrue(whole.contains(" " + hit.before().substring(2) + hit.match()
                + hit.after().substring(0, hit.after().length() - 2) + " "), hit.toString());
    }

    @Test
    void oneLetterIsNotASearch() {
        assertTrue(BookFind.find(BOOK, "a").isEmpty());
        assertTrue(BookFind.find(BOOK, "  ").isEmpty());
        assertTrue(BookFind.find(BOOK, null).isEmpty());
    }
}
