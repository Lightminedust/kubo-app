package com.kubo.github;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LocalGitHubCliTest {
    private static List<String> child(String mode) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classes = Path.of(Child.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        return List.of(java, "-cp", classes, Child.class.getName(), mode);
    }

    @Test
    void separatesWarningsFromJsonAndMarksCommandsLocal() throws Exception {
        var result = LocalGitHubCli.execute(child("output"), Duration.ofSeconds(10));
        assertTrue(result.success(), result.error());
        assertEquals("{\"login\":\"offline-test\"}", result.output());
        assertEquals("a warning", result.error());
        assertTrue(result.command().startsWith("[local]"));
    }

    @Test
    void timesOutAndStopsTheChild() throws Exception {
        long start = System.nanoTime();
        var result = LocalGitHubCli.execute(child("wait"), Duration.ofMillis(250));
        assertFalse(result.ran());
        assertTrue(result.error().contains("timed out"));
        assertTrue(Duration.ofNanos(System.nanoTime() - start).toSeconds() < 5);
    }

    @Test
    void unavailableExecutableGivesSetupInstructions() {
        var result = LocalGitHubCli.execute(List.of("kubo-nonexistent-gh-test-executable"), Duration.ofSeconds(1));
        assertFalse(result.ran());
        assertTrue(result.error().contains("not on this computer"));
    }

    @Test
    void propagatesExitCodeWithoutTreatingErrorsAsSuccess() throws Exception {
        var result = LocalGitHubCli.execute(child("fail"), Duration.ofSeconds(10));
        assertEquals(4, result.exitCode());
        assertFalse(result.success());
    }

    public static final class Child {
        public static void main(String[] args) throws Exception {
            switch (args[0]) {
                case "output" -> {
                    if (!"1".equals(System.getenv("GH_PROMPT_DISABLED"))) System.exit(8);
                    if (!"github.com".equals(System.getenv("GH_HOST"))) System.exit(9);
                    System.out.print("{\"login\":\"offline-test\"}");
                    System.err.print("a warning");
                }
                case "wait" -> Thread.sleep(60_000);
                case "fail" -> System.exit(4);
                default -> throw new IllegalArgumentException("Unknown test mode");
            }
        }
    }
}
