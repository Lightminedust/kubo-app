package com.kubo.model.packages;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.kubo.model.packages.DebVersion.Leap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Versions as Debian writes and compares them. */
class DebVersionTest {

    @ParameterizedTest
    @CsvSource({
            "1.24.0-2ubuntu7.3, 1.24.0",
            "1:9.6p1-3ubuntu13.5, 9.6p1",
            "2.6.13+dfsg-0ubuntu0.26.04.1, 2.6.13",
            "3.0.13-0ubuntu3.4, 3.0.13",
            "1.0, 1.0",
            "7.7.0+7.0.0-56.56, 7.7.0+7.0.0",
            "2.4.134-3~ubuntu0.26.04.1, 2.4.134",
            "5:27.3.1-1~ubuntu.24.04~noble, 27.3.1",
    })
    void whatItsAuthorsCallAVersion(String version, String upstream) {
        assertEquals(upstream, DebVersion.upstream(version));
    }

    @ParameterizedTest
    @CsvSource({
            "8.5.0-2ubuntu10.1, 8.5.0-2ubuntu10.6, FIX",
            "1.24.0-2, 1.26.0-1, NEWER",
            "2.6.1, 2.8.0, NEWER",
            "15.8-0, 16.1-0, MAJOR",
            "0.15-1, 0.16-1, MAJOR",
            "0.15.1-1, 0.15.2-1, NEWER",
            // Named by the day they were made: a new year is no other program.
            "2025b-0, 2026a-0, NEWER",
            "20240203, 20260601, NEWER",
            "5:27.3.1-1, 5:28.0.0-1, MAJOR",
    })
    void howFarANewVersionIs(String from, String to, Leap leap) {
        assertEquals(leap, DebVersion.leap(from, to));
    }

    @ParameterizedTest
    @CsvSource({
            "1.0, 1.0, 0",
            "1.0, 1.1, -1",
            "1.9, 1.10, -1",
            "1.0-1, 1.0-2, -1",
            "1.0~rc1, 1.0, -1",
            "1.0, 1.0+deb12u1, -1",
            "1.0-1ubuntu1, 1.0-1ubuntu1.1, -1",
            "2:1.0, 3.0, 1",
            "1.0a, 1.0+, -1",
            "1.02, 1.2, 0",
            "7.0.0-56.56, 7.0.0-44.44, 1",
            "2.4.134-3~ubuntu0.26.04.1, 2.4.134-3, -1",
            "1.0-1, 1.0-1~, 1",
            "'', 0, 0",
    })
    void whichOfTwoIsNewer(String one, String other, int sign) {
        assertEquals(sign, Integer.signum(DebVersion.compare(one, other)));
        assertEquals(-sign, Integer.signum(DebVersion.compare(other, one)));
    }

    @Test
    void nothingAtAllIsNoVersion() {
        assertEquals("", DebVersion.upstream(null));
        assertEquals("", DebVersion.upstream(""));
    }
}
