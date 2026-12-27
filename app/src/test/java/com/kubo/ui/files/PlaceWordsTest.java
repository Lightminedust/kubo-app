package com.kubo.ui.files;

import com.kubo.model.files.Place;
import com.kubo.model.files.PlaceBook;
import com.kubo.model.files.RemoteEntry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlaceWordsTest {

    private static final PlaceWords WORDS = new PlaceWords(new PlaceBook(List.of(
            new Place(Place.Kind.SERVICE, "/srv/api", "shop-api", "", Place.State.RUNNING),
            new Place(Place.Kind.SITE, "/srv/api", "api.shop.example.com", "", Place.State.UNKNOWN),
            new Place(Place.Kind.PROGRAM, "/srv/tools/preview", "node", "4173", Place.State.RUNNING),
            new Place(Place.Kind.SITE, "/var/www/one", "one.example.com", "", Place.State.UNKNOWN),
            new Place(Place.Kind.SITE, "/var/www/two", "two.example.com", "", Place.State.UNKNOWN),
            new Place(Place.Kind.SERVICE, "/opt/mail/run", "mailer", "", Place.State.FAILED),
            new Place(Place.Kind.TASK, "/srv/backup.sh", "backup.sh", "15 3 * * *", Place.State.UNKNOWN))));

    private static String folder(String path) {
        return WORDS.beside(RemoteEntry.folder(path)).words();
    }

    @Test
    void aFolderIsNamedByWhatSaysTheMostAboutIt() {
        assertEquals("site api.shop.example.com", folder("/srv/api"));
        assertEquals("node on port 4173", folder("/srv/tools"), "one thing inside is named");
        assertEquals("2 sites", folder("/var/www"), "several are counted");
        assertEquals("", folder("/srv/other"));
        assertEquals("", folder("/"), "everything is under it: that says nothing");
        assertEquals("", WORDS.beside(RemoteEntry.folder("/var/www")).opened().words(), "its folders say it once it is open");
        assertEquals("site api.shop.example.com", WORDS.beside(RemoteEntry.folder("/srv/api")).opened().words());
    }

    @Test
    void whatFailsIsSaidFirstEvenFromAbove() {
        assertEquals("service mailer failed", folder("/opt/mail"));
        assertEquals("service mailer failed", folder("/opt"), "before the word every Linux has for it");
    }

    @Test
    void theFoldersOfEverySystemHaveAWord() {
        assertEquals("settings", folder("/etc"));
        assertEquals("logs", folder("/var/log"));
    }

    @Test
    void aProjectIsKnownByWhatItHolds() {
        RemoteEntry project = new RemoteEntry("admin", "/srv/admin", RemoteEntry.Type.DIRECTORY, 0, Instant.EPOCH, "", "",
                "", "", 4, true, "", "git node");
        assertEquals("git  node", WORDS.beside(project).words());
    }

    @Test
    void aTaskSaysWhenItRunsInWords() {
        Place task = WORDS.book().at("/srv/backup.sh").get(0);
        assertEquals("every day at 03:15", PlaceWords.state(task));
        assertEquals("service shop-api", PlaceWords.said(WORDS.book().at("/srv/api").get(1)));
        assertEquals("services:shop-api.service", PlaceWords.screen(WORDS.book().at("/srv/api").get(1)));
    }
}
