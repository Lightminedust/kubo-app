package com.kubo.github;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FileChangesTest {

    private static final String BEFORE = "one\ntwo\nthree\nfour\nfive\n";

    @Test
    void eachPlaceIsToldApart() {
        FileChanges changes = FileChanges.of(BEFORE, "one\nTWO\nthree\nfour\nfive\nsix\n");
        assertEquals(List.of(new FileChanges.Hunk(2, List.of("two"), List.of("TWO")), new FileChanges.Hunk(6, List.of(), List.of("six"))),
                changes.hunks());
        assertEquals(2, changes.added());
        assertEquals(1, changes.removed());
        assertEquals(0, changes.was(2));
        assertEquals(3, changes.was(3));
        assertEquals(0, changes.was(6));
        assertEquals(0, changes.was(99));
        assertNull(changes.on(1));
        assertEquals(6, changes.on(6).at());
        assertTrue(FileChanges.of(BEFORE, BEFORE).hunks().isEmpty());
        assertTrue(FileChanges.of(BEFORE, BEFORE.replace("\n", "\r\n")).hunks().isEmpty(), "the ends of lines are not a change of the text");
    }

    @Test
    void linesTakenOutAreMarkedOnTheNextOne() {
        FileChanges changes = FileChanges.of(BEFORE, "one\nfour\nfive\n");
        assertEquals(List.of(new FileChanges.Hunk(2, List.of("two", "three"), List.of())), changes.hunks());
        assertEquals(4, changes.was(2));
    }

    @Test
    void everyPlaceCanBePutBackAlone() {
        for (String now : List.of("one\nTWO\nthree\nfour\nfive\nsix\n", "two\nthree\nfive\n", "zero\none\ntwo\nthree\nfour\n", "", "x\n",
                "one\ntwo\nthree\nfour\nfive",
                "one\ntwo\nthree\nfour\n", "four\none\ntwo\nthree\nfive\n\n")) {
            String text = now;
            for (int left = FileChanges.of(BEFORE, text).hunks().size(); left > 0; left--) {
                List<FileChanges.Hunk> hunks = FileChanges.of(BEFORE, text).hunks();
                text = FileChanges.without(text, hunks.get(hunks.size() - 1));
                assertEquals(left - 1, FileChanges.of(BEFORE, text).hunks().size(), now + " -> " + text);
            }
            assertEquals(BEFORE.strip(), text.strip());
        }
    }

    @Test
    void aFileIsReadWithItsCommitsAndItsOldNames() {
        FileStory story = FileStory.parse("""
                @@root
                /srv/shop
                @@file
                docs/install.md
                @@owner
                deploy
                @@branch
                main
                @@origin
                https://nadia:secret@github.com/acme/shop.git
                @@name
                Nadia
                @@email
                nadia@example.com
                @@merging
                @@state
                 M
                @@ahead
                2
                @@log
                \u001e4c1d2e9\u001fNadia\u001f1766000000\u001fRename it

                docs/install.md
                \u001e1a2b3c4\u001fTom\u001f1765000000\u001fFirst version

                "docs/d\\303\\251but.md"
                @@end
                """);
        assertTrue(story.told());
        assertFalse(story.fresh());
        assertEquals(" M", story.state());
        assertEquals(2, story.ahead());
        assertEquals("acme/shop", story.github());
        assertFalse(story.origin().contains("secret"), story.origin());
        assertEquals(2, story.past().size());
        assertEquals("docs/install.md", story.past().get(0).file());
        assertEquals("docs/d\u00e9but.md", story.past().get(1).file());
        assertEquals("First version", story.past().get(1).commit().subject());
    }

    @Test
    void aFileOutsideOfGitOrLeftAloneHasNoStory() {
        assertFalse(FileStory.parse("").told());
        assertFalse(FileStory.parse("@@root\n/srv/shop\n@@file\n.env\n@@state\n!!\n@@ahead\n@@log\n@@end\n").told());
        FileStory fresh = FileStory.parse("@@root\n/srv/shop\n@@file\na.txt\n@@state\n??\n@@ahead\n@@log\n@@end\n");
        assertTrue(fresh.told() && fresh.fresh());
        assertEquals(-1, fresh.ahead(), "a branch that follows nothing has nothing to push that is known");
    }

    @Test
    void whoWroteEachLineIsRead() {
        String a = "a".repeat(40);
        String b = "b".repeat(40);
        Map<Integer, Git.Commit> lines = FileStory.written(a
                + " 1 3 2\nauthor Nadia\nauthor-mail <n@example.com>\nauthor-time 1766000000\nsummary Saved cards\n"
                + "filename x\n" + b + " 1 1 1\nauthor Tom\nauthor-time 1765000000\nsummary First version\nfilename x\n" + a
                + " 9 2 1\nfilename x\n");
        assertEquals(4, lines.size());
        assertEquals("Tom", lines.get(1).author());
        assertEquals("Nadia", lines.get(2).author());
        assertEquals("Saved cards", lines.get(4).subject());
    }

    @Test
    void theCommandsNameOneFileOnly() {
        assertThrows(IllegalArgumentException.class, () -> GitCommands.about("a.txt"));
        assertTrue(GitCommands.about("/srv/it's/a").startsWith("f='/srv/it'\\''s/a'; "));
        assertTrue(GitCommands.version("/srv/shop", "HEAD", "a b.txt").contains("show --no-textconv 'HEAD:a b.txt'"));
        assertThrows(IllegalArgumentException.class, () -> GitCommands.version("/srv/shop", "--all", "a"));
        assertThrows(IllegalArgumentException.class, () -> GitCommands.version("/srv/shop", "HEAD", "../a"));
        assertThrows(IllegalArgumentException.class, () -> GitCommands.written("/srv/shop", "/etc/passwd"));
    }
}
