package com.kubo.ui.gemmie;

import com.kubo.library.Book;
import com.kubo.ui.Glyph;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The signs and the places of the library follow the order of its chapters: a chapter added to the book moves them. */
class BookSheetTest {

    private static final List<Book.Chapter> CHAPTERS = Book.load("library", "en").chapters();

    @Test
    void everyChapterHasItsOwnSign() {
        assertEquals(CHAPTERS.size(), BookSheet.SIGNS.size());
        assertEquals(Glyph.Kind.KEY, BookSheet.SIGNS.get(at("keys and tokens")));
        assertEquals(Glyph.Kind.CRATES, BookSheet.SIGNS.get(at("docker")));
        assertEquals(Glyph.Kind.DATABASE, BookSheet.SIGNS.get(at("databases")));
        assertEquals(Glyph.Kind.BRANCH, BookSheet.SIGNS.get(at("github")));
    }

    @Test
    void whatIsOnAServerIsDrawnInIt() {
        assertEquals(BookMap.Part.LINE, BookSheet.part(at("root and safety")));
        assertEquals(BookMap.Part.SERVER, BookSheet.part(at("the server")));
        assertEquals(BookMap.Part.SERVER, BookSheet.part(at("the editor")));
        assertEquals(BookMap.Part.OTHERS, BookSheet.part(at("servers")));
        assertEquals(BookMap.Part.LAST, BookSheet.part(at("the rest")));
    }

    private static int at(String label) {
        for (int i = 0; i < CHAPTERS.size(); i++) {
            if (CHAPTERS.get(i).label().equals(label)) {
                return i;
            }
        }
        throw new AssertionError("no chapter " + label);
    }
}
