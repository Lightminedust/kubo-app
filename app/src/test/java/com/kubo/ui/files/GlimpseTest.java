package com.kubo.ui.files;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class GlimpseTest {

    @Test
    void aSettingNamedForASecretLosesItsValue() {
        List<String> shown = Glimpse.shown(List.of("PORT=3000", "SESSION_SECRET=not-a-real-one", "  password: 'nope'",
                "\"author\": \"Nell\"", "# SECRET=example"));
        assertEquals("PORT=3000", shown.get(0));
        assertEquals("SESSION_SECRET=", shown.get(1).substring(0, 15));
        assertFalse(shown.get(1).contains("real"));
        assertFalse(shown.get(2).contains("nope"));
        assertEquals("\"author\": \"Nell\"", shown.get(3), "an author is no authorisation");
        assertEquals("# SECRET=", shown.get(4).substring(0, 9));
    }

    @Test
    void endlessLinesAndControlLettersAreLeftOut() {
        assertEquals(401, Glimpse.shown(List.of("x".repeat(5000))).get(0).length());
        assertEquals("red [31mword", Glimpse.shown(List.of("red \u001b[31mword")).get(0));
        assertEquals("a    b", Glimpse.shown(List.of("a\tb")).get(0));
    }
}
