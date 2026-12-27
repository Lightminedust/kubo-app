package com.kubo.ui.drawn;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class TextDraftTest {

    @Test
    void typedLetterByLetterItIsOneWayBack() {
        TextDraft draft = new TextDraft("a\nb\nc\n");
        draft.change("image", "a\nb1\nc\n");
        draft.change("image", "a\nb12\nc\n");
        draft.change("port", "a\nb12\nc3\n");
        assertEquals(2, draft.steps());
        draft.undo();
        assertEquals("a\nb12\nc\n", draft.text());
        draft.undo();
        assertEquals("a\nb\nc\n", draft.text());
        assertFalse(draft.canUndo());
        assertFalse(draft.touched());
    }

    @Test
    void theSameThingLaterIsAnotherChange() {
        TextDraft draft = new TextDraft("a\n");
        draft.change("image", "b\n");
        draft.rest();
        draft.change("image", "c\n");
        draft.change("", "d\n");
        draft.change("", "e\n");
        assertEquals(4, draft.steps());
        draft.change("", "e\n");
        assertEquals(4, draft.steps(), "nothing changed");
    }

    @Test
    void itKnowsWhatIsNotAsItWas() {
        TextDraft draft = new TextDraft("a\nb\nc\nd\n");
        draft.change("", "a\nb1\nb2\nc\nd1\n");
        assertEquals(2, draft.changes());
        assertEquals(Set.of(2, 3, 5), draft.lines());
        draft.kept();
        assertFalse(draft.touched());
        assertEquals(0, draft.changes());
        assertTrue(draft.canUndo(), "what was written can be taken back too");
        draft.undo();
        assertTrue(draft.touched());
    }
}
