package com.kubo.ui.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.kubo.docker.Draft;
import com.kubo.docker.Jobs;
import com.kubo.docker.Shift;
import java.util.List;
import org.junit.jupiter.api.Test;

class ShiftWordsTest {

    private static final String FILE = """
            services:
              db:
                image: postgres:16.3
                restart: unless-stopped
                environment:
                  POSTGRES_PASSWORD: not-a-real-one
                  DATABASE_URL: postgres://app:not-a-real-one@db:5432/shop
            """;

    private static List<ShiftWords> after(Draft.Act act) throws Exception {
        Draft draft = new Draft(List.of(new Jobs.Text("/srv/shop/compose.yml", FILE)), new Jobs.Text("/srv/shop/.env", null));
        draft.change("", act);
        return Shift.of(draft).stream().map(one -> ShiftWords.of(one, draft)).toList();
    }

    @Test
    void twoWaysOfComingBackAreToldApart() throws Exception {
        assertEquals(List.of(new ShiftWords("starts again", "unless-stopped", "always")), after(pens -> pens.set("db", "restart", "always")));
        assertEquals(List.of(new ShiftWords("starts again", "always", "never")), after(pens -> pens.set("db", "restart", "no")));
    }

    @Test
    void ofAnImageOnlyTheVersionIsTold() throws Exception {
        assertEquals(List.of(new ShiftWords("image", "16.3", "17.2")), after(pens -> pens.set("db", "image", "postgres:17.2")));
    }

    @Test
    void noPasswordIsShown() throws Exception {
        List<ShiftWords> all = after(pens -> pens.of("db").put("db", "postgres://app:another-one@db:5432/shop", "environment", "DATABASE_URL"));
        assertEquals(1, all.size());
        assertFalse(all.toString().contains("not-a-real") || all.toString().contains("another"), all.toString());
        assertEquals("postgres://app:••••@db:5432/shop", BenchWords.shown("postgres://app:not-a-real-one@db:5432/shop"));
        assertEquals("http://db:5432/shop", BenchWords.shown("http://db:5432/shop"));
    }
}
