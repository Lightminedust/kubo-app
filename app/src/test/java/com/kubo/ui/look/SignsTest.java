package com.kubo.ui.look;

import com.kubo.ui.FullSigns;
import com.kubo.ui.home.Place;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The signs that are drawn by hand, in dots and in characters: none is missing, none is too large. */
class SignsTest {

    /** What stands in the bar at the foot of the window, beside the tiles. */
    private static final List<String> DOCK = List.of("desktop", "server", "hardware", "packages", "shell", "local", "logs", "look");

    @ParameterizedTest
    @ValueSource(strings = {"dots", "letters"})
    void everyScreenHasItsOwn(String file) throws IOException {
        TreeSet<String> wanted = new TreeSet<>(DOCK);
        Arrays.stream(Place.values()).map(Place::screen).forEach(wanted::add);
        TreeSet<String> missing = new TreeSet<>(wanted);
        missing.removeAll(read(file).keySet());
        assertTrue(missing.isEmpty(), "not drawn in " + file + ": " + missing);
        assertEquals(List.of(), read(file).keySet().stream().filter(name -> !FullSigns.has(name)).toList(), "drawn for nothing");
    }

    @Test
    void thoseMadeOfDotsFillTheirSquare() throws IOException {
        read("dots").forEach((name, lines) -> {
            assertEquals(16, lines.size(), name);
            lines.forEach(line -> assertTrue(line.matches("[.#o+]{16}"), name + ": " + line));
            assertTrue(lines.stream().mapToLong(line -> line.chars().filter(one -> one != '.').count()).sum() > 60, name + " is hardly there");
        });
    }

    @Test
    void thoseMadeOfCharactersAreInCharactersEveryKeyboardHas() throws IOException {
        read("letters").forEach((name, lines) -> {
            assertTrue(lines.size() <= 6, name + " has " + lines.size() + " lines");
            lines.forEach(line -> assertTrue(line.matches("[ -~]{1,14}") && !line.endsWith(" "), name + ": " + line));
        });
    }

    private static Map<String, List<String>> read(String file) throws IOException {
        Map<String, List<String>> all = new TreeMap<>();
        try (InputStream its = Signs.class.getResourceAsStream("/com/kubo/ui/look/" + file + ".txt")) {
            List<String> now = new ArrayList<>();
            for (String line : new String(its.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (line.startsWith("== ")) {
                    now = new ArrayList<>();
                    all.put(line.substring(3).strip(), now);
                } else {
                    now.add(line);
                }
            }
        }
        return all;
    }
}
