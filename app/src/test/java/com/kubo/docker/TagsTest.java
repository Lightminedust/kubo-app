package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class TagsTest {

    @Test
    void onlyComparesTagsWrittenTheSameWay() {
        List<String> all = List.of("16.3-alpine", "16.4-alpine", "17.1-alpine", "17.1-bookworm", "16.4", "16", "latest", "alpine", "16.10-alpine");
        assertEquals(List.of("17.1-alpine", "16.10-alpine", "16.4-alpine"), Tags.newer("16.3-alpine", all));
        assertEquals("16.10-alpine", Tags.next("16.3-alpine", all));
        assertEquals("17.1-alpine", Tags.leap("16.3-alpine", all, Tags.Step.CLOSED));
    }

    @Test
    void neverOffersAVersionThatIsNotFinished() {
        assertEquals(List.of("v1.5.1"), Tags.newer("v1.5.0", List.of("v1.5.1", "v1.6.0-rc1", "v1.6.0-beta.2", "1.6.0")));
    }

    @Test
    void aDayIsNoVersion() {
        assertNull(Tags.next("16.3", List.of("20240115.1", "16.2")));
        assertNull(Tags.leap("16.3", List.of("20240115.1"), Tags.Step.FREE));
        assertEquals("20250101", Tags.leap("20240115", List.of("20250101", "20230101"), Tags.Step.FREE));
    }

    @Test
    void whatCannotSkipAVersionIsOfferedTheVeryNextOne() {
        List<String> all = List.of("5.0.9", "6.0.1", "6.0.12", "7.0.4", "8.0.1");
        assertEquals("6.0.12", Tags.leap("5.0.9", all, Tags.Step.STEP_BY_STEP));
        assertEquals("8.0.1", Tags.leap("5.0.9", all, Tags.Step.ONE_WAY));
    }

    @Test
    void aCommitOrAWordHasNoOrder() {
        for (String tag : List.of("latest", "alpine", "main-3f9c2ab", "3f9c2ab1", "sha-1234abcd", "stable")) {
            assertFalse(Tags.numbered(tag), tag);
            assertTrue(Tags.newer(tag, List.of("9.9.9", "latest2")).isEmpty(), tag);
        }
        assertTrue(Tags.numbered("7.4-alpine"));
        assertTrue(Tags.numbered("RELEASE.2024-01-05T22-17-24Z"));
    }

    @Test
    void figuresAreComparedAsFigures() {
        assertTrue(Tags.compare("1.10.0", "1.9.9") > 0);
        assertTrue(Tags.compare("5.104", "5.96") > 0);
        assertEquals(0, Tags.compare("2.0", "2.0"));
        assertTrue(Tags.compare("2.0.1", "2.0") > 0);
    }

    @Test
    void knowsWhatEachDatabaseDoesWithTheDataOfTheVersionBefore() {
        assertEquals(Tags.Step.CLOSED, Tags.step("postgres"));
        assertEquals(Tags.Step.STEP_BY_STEP, Tags.step("mongo"));
        assertEquals(Tags.Step.ONE_WAY, Tags.step("mysql"));
        assertEquals(Tags.Step.FREE, Tags.step("nginx"));
    }
}
