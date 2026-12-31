package com.kubo.ui.look;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the user chose for the home is found again, whatever happened to its file. */
class LooksTest {

    @TempDir
    Path folder;

    @Test
    void theFirstOneIsTheOneOfAllWindows() {
        Look first = new Looks(folder).now();
        assertEquals("kubo", first.backdrop());
        assertTrue(first.coloured(), "each screen has its colour, as on the maps");
        assertFalse(first.still(), "it moves");
        assertFalse(Files.exists(folder.resolve("look.json")), "nothing is written before something is chosen");
    }

    @Test
    void whatIsChosenIsFoundAgain() {
        Looks looks = new Looks(folder);
        looks.change(looks.now().on(Drop.CAT).ink("#35c9d6").coloured(true).still(true).blur(0.4).dark(0.6));
        Look again = new Looks(folder).now();
        assertEquals(looks.now(), again);
        assertEquals("cat", again.backdrop());
        assertEquals("#35c9d6", again.ink());
        assertTrue(again.coloured() && again.still());
        assertFalse(Files.exists(folder.resolve("look.json.new")), "nothing is left beside it");
    }

    @Test
    void whatIsStillBeingSlidIsNotKept() {
        Looks looks = new Looks(folder);
        looks.change(looks.now().dark(0.3));
        looks.show(looks.now().dark(0.9));
        assertEquals(0.3, new Looks(folder).now().dark());
        looks.keep();
        assertEquals(0.9, new Looks(folder).now().dark());
    }

    @Test
    void aFileThatCannotBeReadGivesTheFirstOne() throws IOException {
        Files.writeString(folder.resolve("look.json"), "{ not json");
        assertEquals(Look.FIRST, new Looks(folder).now());
    }

    @Test
    void whatAnotherVersionWroteIsTakenForWhatItIs() throws IOException {
        Files.writeString(folder.resolve("look.json"), "{\"backdrop\":\"volcano\",\"ink\":\"red\",\"coloured\":true,\"blur\":7,\"shadows\":[1,2]}");
        Look its = new Looks(folder).now();
        assertEquals("kubo", its.backdrop(), "a picture nobody knows here");
        assertEquals("", its.ink());
        assertTrue(its.coloured());
        assertEquals(1, its.blur());
        assertEquals("", its.image());
    }

    @Test
    void aPictureThatWasRemovedByHandIsForgotten() throws IOException {
        Looks looks = new Looks(folder);
        Files.writeString(folder.resolve("wallpaper.png"), "-");
        looks.change(looks.now().image("wallpaper.png"));
        assertEquals("image", new Looks(folder).now().backdrop());
        Files.delete(folder.resolve("wallpaper.png"));
        Look its = new Looks(folder).now();
        assertEquals("kubo", its.backdrop());
        assertEquals("", its.image());
    }

    @Test
    void theColourGoesWithThePictureUntilOneIsPicked() {
        Look look = Look.FIRST;
        Set<Object> inks = new HashSet<>();
        for (Drop one : Drop.values()) {
            assertEquals(one.ink(), Looks.ink(look.on(one)));
            inks.add(one.ink());
        }
        assertTrue(inks.size() >= 7, "they do not all have the same: " + inks);
        assertEquals("0x46d08cff", Looks.ink(look.on(Drop.CAT).ink("#46d08c")).toString());
        assertTrue(Looks.light(Drop.CAT.ink()) && !Looks.light(Drop.NIGHT.ink()), "white wants a dark sign on it, violet a white one");
    }

    @Test
    void everyPictureHasItsOwnNameInBothLanguages() {
        Set<String> keys = new HashSet<>();
        for (Drop one : Drop.values()) {
            assertTrue(keys.add(one.key()));
            assertEquals(one, Drop.of(one.key()));
        }
        assertEquals(Drop.KUBO, Drop.of(null));
    }

    @Test
    void theSignsGoWithThePictureUntilTheUserSaysOtherwise() {
        assertTrue(Look.FIRST.coloured());
        assertFalse(Look.FIRST.on(Drop.NIGHT).coloured(), "that one has white ones");
        assertTrue(Look.FIRST.on(Drop.NIGHT).on(Drop.KUBO).coloured());
        Look white = Look.FIRST.coloured(false);
        assertFalse(white.coloured() || white.on(Drop.CAT).coloured() || white.on(Drop.CAT).on(Drop.KUBO).coloured(), "white was asked for");
        Look coloured = Look.FIRST.on(Drop.NIGHT).coloured(true);
        assertTrue(coloured.coloured() && coloured.on(Drop.CAT).coloured());
        assertEquals(Look.FIRST, white.coloured(true), "what goes with the picture is no choice");
    }

    @Test
    void whatWasKeptBeforeTheBaseThemeIsStillWhatWasChosen() throws IOException {
        Files.writeString(folder.resolve("look.json"), "{\"backdrop\":\"shell\",\"ink\":\"#b58cff\",\"coloured\":false,\"still\":false,\"quiet\":false,"
                + "\"image\":\"\",\"blur\":0.0,\"dark\":0.2}");
        Look its = new Looks(folder).now();
        assertEquals("shell", its.backdrop());
        assertEquals("#b58cff", its.ink());
        assertFalse(its.coloured());
        Files.writeString(folder.resolve("look.json"), "{\"backdrop\":\"cat\",\"coloured\":true}");
        assertTrue(new Looks(folder).now().coloured());
    }
}
