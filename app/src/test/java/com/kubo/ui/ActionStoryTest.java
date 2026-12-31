package com.kubo.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.i18n.Words;
import com.kubo.tasks.TaskWords;
import com.kubo.ui.ActionPreview.Block;
import com.kubo.ui.ActionPreview.Scene;
import com.kubo.ui.ActionPreview.Verb;
import com.kubo.ui.ActionStory.Lane;
import com.kubo.ui.ActionStory.Mark;
import com.kubo.ui.ActionStory.Piece;
import com.kubo.ui.ActionStory.Sign;
import com.kubo.ui.ActionStory.State;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** What a button says it will do: it is true of what was read, and its words have their room in both languages. */
class ActionStoryTest {

    private static final Glyph.Kind SIGN = Glyph.Kind.BOX;

    @AfterEach
    void english() {
        Words.use(Words.Language.ENGLISH);
    }

    private static Scene scene(Verb verb) {
        return Scene.of(verb, "shop-api", SIGN).units(1, count -> count + " processes");
    }

    /** Whether something runs from the first moment to the last. */
    private static boolean neverCut(ActionStory story) {
        return IntStream.range(0, 200).allMatch(i -> story.runs(i / 200.0));
    }

    private static boolean runsAtTheEnd(ActionStory story) {
        return story.runs(0.999);
    }

    // What each action does

    @Test
    void aRestartIsACutHoweverManyProcesses() {
        for (int processes : new int[]{1, 2, 4, 16}) {
            ActionStory story = ActionStory.of(scene(Verb.RESTART).units(processes, count -> count + " processes"));
            assertTrue(story.runs(0), "it runs before");
            assertFalse(neverCut(story), "nobody answers while it restarts");
            assertTrue(runsAtTheEnd(story), "it runs after");
            assertEquals(1, story.lanes().size(), "they all go the same way");
        }
        assertEquals("no answer on :3000 while it restarts",
                ActionStory.of(scene(Verb.RESTART).ports(List.of(3000))).says());
        assertEquals("stops, then starts again", ActionStory.of(scene(Verb.RESTART)).says());
        assertEquals("all stop, then start again",
                ActionStory.of(scene(Verb.RESTART).units(4, count -> count + " processes")).says());
    }

    @Test
    void whatIsReplacedWhileTheOthersAnswerIsNeverCut() {
        for (int processes : new int[]{1, 2, 3, 4, 9}) {
            for (int pace : new int[]{1, 2}) {
                ActionStory story = ActionStory.of(scene(Verb.ROLL).units(processes, count -> count + " processes").pace(pace));
                assertTrue(neverCut(story));
                assertEquals(processes, story.lanes().size() + story.more(), "each of them is told");
                assertTrue(story.lanes().stream().allMatch(lane -> lane.pieces().stream()
                        .allMatch(piece -> piece.state() == State.RUNS)), "not one is cut");
            }
        }
        assertTrue(neverCut(ActionStory.of(scene(Verb.RELOAD))));
    }

    @Test
    void oneAfterTheOtherCutsEachInItsTurn() {
        ActionStory story = ActionStory.of(scene(Verb.RESTART_EACH).units(3, count -> count + " pods")
                .named(List.of("pod 2", "pod 1", "pod 0")));
        assertTrue(neverCut(story), "the others answer");
        double before = 0;
        for (Lane lane : story.lanes()) {
            Piece cut = lane.pieces().stream().filter(piece -> piece.state() == State.CUT).findFirst().orElseThrow();
            assertTrue(cut.from() >= before, lane.name() + " waits for the one before it");
            before = cut.to();
        }
        assertEquals(List.of("pod 2", "pod 1", "pod 0"), story.lanes().stream().map(Lane::name).toList());
        assertFalse(neverCut(ActionStory.of(scene(Verb.RESTART_EACH))), "alone, it is a cut");
    }

    @Test
    void twoAtATimeGoTogether() {
        List<Lane> lanes = ActionStory.of(scene(Verb.ROLL).units(4, count -> count + " processes").pace(2)).lanes();
        assertEquals(lanes.get(0).pieces().get(0).to(), lanes.get(1).pieces().get(0).to());
        assertEquals(lanes.get(2).pieces().get(0).to(), lanes.get(3).pieces().get(0).to());
        assertTrue(lanes.get(0).pieces().get(0).to() < lanes.get(2).pieces().get(0).to());
    }

    @Test
    void whatIsStoppedComesBackWithTheServerOrDoesNot() {
        assertTrue(runsAtTheEnd(ActionStory.of(scene(Verb.STOP).back(true))));
        assertFalse(runsAtTheEnd(ActionStory.of(scene(Verb.STOP).back(false))));
        ActionStory unknown = ActionStory.of(scene(Verb.STOP));
        assertFalse(runsAtTheEnd(unknown));
        assertTrue(unknown.marks().stream().noneMatch(mark -> mark.sign() == Sign.LATER),
                "what happens with the server is not known: nothing is said of it");
        assertEquals("no answer on :3000 until the machine restarts",
                ActionStory.of(scene(Verb.STOP).ports(List.of(3000)).back(true)).says());
        assertEquals("no answer on :3000, even after the machine restarts",
                ActionStory.of(scene(Verb.STOP).ports(List.of(3000)).back(false)).says());
        assertEquals("no answer on :3000 until it is started again",
                ActionStory.of(scene(Verb.STOP).ports(List.of(3000))).says());
    }

    @Test
    void whatIsStartedStaysUpOrDoesNot() {
        ActionStory stays = ActionStory.of(scene(Verb.START).running(false).back(true));
        assertFalse(stays.runs(0));
        assertTrue(runsAtTheEnd(stays));
        ActionStory leaves = ActionStory.of(scene(Verb.START).running(false).back(false));
        assertTrue(leaves.runs(0.6), "it runs");
        assertFalse(runsAtTheEnd(leaves), "until the server restarts");
        assertEquals("runs until the machine restarts", leaves.says());
    }

    @Test
    void whatIsDeletedIsGoneUnlessItIsStartedAgain() {
        assertEquals("deleted for good", ActionStory.of(scene(Verb.REMOVE)).says());
        assertFalse(runsAtTheEnd(ActionStory.of(scene(Verb.REMOVE).back(false))));
        ActionStory saved = ActionStory.of(scene(Verb.REMOVE).running(false).back(true));
        assertEquals("gone, but back when the machine restarts", saved.says());
        assertTrue(runsAtTheEnd(saved));
    }

    @Test
    void theBootSettingChangesNothingNow() {
        for (boolean running : new boolean[]{true, false}) {
            for (Verb verb : List.of(Verb.BOOT_ON, Verb.BOOT_OFF)) {
                ActionStory story = ActionStory.of(scene(verb).running(running));
                assertEquals(running, IntStream.range(0, 60).allMatch(i -> story.runs(i / 100.0)));
                assertEquals(running, IntStream.range(0, 60).anyMatch(i -> story.runs(i / 100.0)));
                assertEquals(verb == Verb.BOOT_ON, runsAtTheEnd(story));
            }
        }
    }

    @Test
    void aTaskHeldBackLeavesOutItsNextRunAndOneTakenUpAgainDoesNot() {
        ActionStory held = ActionStory.of(scene(Verb.PAUSE).scheduled().at("tomorrow 03:30"));
        assertFalse(IntStream.range(0, 200).anyMatch(i -> held.runs(i / 200.0)), "it waits, then its hour goes by");
        assertEquals(State.CUT, held.lanes().get(0).pieces().get(2).state());
        assertEquals("tomorrow 03:30", held.marks().get(2).words(), "the hour it will not run at");
        ActionStory resumed = ActionStory.of(scene(Verb.RESUME).scheduled().running(false).at("tomorrow 03:30"));
        assertTrue(runsAtTheEnd(resumed));
        assertFalse(resumed.runs(0.5), "not before its hour");
        for (Verb verb : List.of(Verb.PAUSE, Verb.RESUME)) {
            assertEquals(2, ActionStory.of(scene(verb).scheduled()).marks().size(), "at every boot: no hour to name");
        }
    }

    @Test
    void aTaskWaitsForItsHourItDoesNotRunAllDay() {
        assertEquals("waiting", ActionStory.of(scene(Verb.REMOVE).scheduled()).lanes().get(0).pieces().get(0).words());
        assertEquals("paused", ActionStory.of(scene(Verb.REMOVE).scheduled().running(false)).lanes().get(0).pieces().get(0).words());
        assertFalse(ActionStory.of(scene(Verb.REMOVE).scheduled()).runs(0));
    }

    @Test
    void theOthersKeepRunningWhenTheirNumberChanges() {
        assertTrue(neverCut(ActionStory.of(scene(Verb.SCALE).units(2, count -> count + " copies").to(5))));
        assertTrue(neverCut(ActionStory.of(scene(Verb.SCALE).units(5, count -> count + " copies").to(2))));
        ActionStory none = ActionStory.of(scene(Verb.SCALE).units(2, count -> count + " copies").to(0));
        assertFalse(runsAtTheEnd(none));
        assertEquals("all stop", none.says());
        ActionStory first = ActionStory.of(scene(Verb.SCALE).units(2, count -> count + " copies").running(false).to(2));
        assertFalse(first.runs(0));
        assertTrue(runsAtTheEnd(first));
    }

    @Test
    void aReplacedOneIsCutAndTheOthersAreNot() {
        assertFalse(neverCut(ActionStory.of(scene(Verb.RECREATE))));
        assertTrue(neverCut(ActionStory.of(scene(Verb.RECREATE).beside("2 pods"))));
    }

    @Test
    void portsAreNamedUpToTwo() {
        assertEquals("", scene(Verb.STOP).ports(List.of()).at());
        assertEquals(":80 and :443", scene(Verb.STOP).ports(List.of(443, 80)).at());
        assertEquals(":80 and 2 more", scene(Verb.STOP).ports(List.of(443, 80, 8080, 80)).at());
    }

    // What is drawn

    /** Every action, on one thing and on many, with what may be known of them and the longest words of the buttons. */
    private static List<Scene> all() {
        List<Scene> all = new ArrayList<>();
        Instant now = Instant.parse("2026-09-24T09:41:00Z");
        List<String> hours = Stream.of(14, 38, 24 * 6 + 14).map(later -> TaskWords.moment(now.plus(Duration.ofHours(later)), now,
                ZoneOffset.UTC)).toList();
        for (Verb verb : Verb.values()) {
            if (verb == Verb.PAUSE || verb == Verb.RESUME) {
                all.add(scene(verb).scheduled());
                hours.forEach(hour -> all.add(scene(verb).scheduled().at(hour)));
                continue;
            }
            for (int units : new int[]{1, 2, 4, 9}) {
                for (Boolean back : new Boolean[]{null, true, false}) {
                    for (String at : List.of("", ":3000", Words.t("{0} and {1} more", ":8080", 12),
                            "shop-notifications-worker-internal")) {
                        for (boolean running : new boolean[]{true, false}) {
                            for (String called : List.of("", Words.t("back to the version before"))) {
                                all.add(Scene.of(verb, "shop-api", SIGN).units(units, count -> Words.t("{0} containers", count))
                                        .named(IntStream.range(0, units).mapToObj(i -> units < 9 ? "#" + i
                                                : "shop-notifications-worker-" + i).toList())
                                        .to(units == 2 ? 5 : 1).at(at).back(back).running(running).called(called)
                                        .beside(units == 1 && !at.isEmpty() ? Words.t("{0} pods", 12) : "")
                                        .host(units == 4 ? Words.t("its host restarts") : ""));
                            }
                        }
                    }
                }
            }
        }
        return all;
    }

    @Test
    void eachThingIsFollowedFromNowToAfter() {
        for (Scene scene : all()) {
            ActionStory story = ActionStory.of(scene);
            assertFalse(story.lanes().isEmpty());
            for (Lane lane : story.lanes()) {
                double at = 0;
                for (Piece piece : lane.pieces()) {
                    assertEquals(at, piece.from(), 1e-9, story.toString());
                    assertTrue(piece.to() > piece.from(), story.toString());
                    at = piece.to();
                }
                assertEquals(1, at, 1e-9, story.toString());
            }
            assertEquals(1, story.marks().stream().filter(mark -> mark.sign() == Sign.CLICK).count());
        }
    }

    @Test
    void theWordsHaveTheirRoom() {
        for (Words.Language language : List.of(Words.Language.ENGLISH, Words.Language.FRENCH)) {
            Words.use(language);
            List<String> tight = new ArrayList<>();
            for (Scene scene : all()) {
                ActionPreview picture = ActionPreview.alone(scene);
                double w = picture.getPrefWidth();
                double left = ActionPreview.SIDE + picture.names(ActionPreview.NAMES);
                double right = w - ActionPreview.SIDE;
                double[] places = picture.places(left, right);
                List<Mark> marks = picture.story().marks();
                for (int i = 0; i < places.length; i++) {
                    double next = i + 1 < places.length ? places[i + 1] - 6 : right + 1;
                    if (places[i] + ActionPreview.wide(marks.get(i)) > next) {
                        tight.add(language + " " + scene.verb() + ": \"" + marks.get(i).words() + "\" at " + places[i]
                                + " runs past " + next);
                    }
                }
                for (Lane lane : picture.story().lanes()) {
                    for (Block block : picture.blocks(lane, left, right, places)) {
                        Piece piece = block.piece();
                        double from = block.from() + (piece.from() <= 0 ? 0 : 3) + 9 + (piece.state() == State.GONE ? 15 : 0);
                        double to = block.to() - (piece.to() >= 1 ? 0 : 3);
                        if (from + Flow.width(piece.words(), Flow.SMALL) > to) {
                            tight.add(language + " " + scene.verb() + " \"" + scene.called() + "\": \"" + piece.words()
                                    + "\" needs " + Flow.width(piece.words(), Flow.SMALL) + ", has " + (to - from));
                        }
                    }
                }
            }
            assertEquals(List.of(), tight.stream().distinct().limit(12).toList());
        }
    }

    @Test
    void everyWordHasItsFrench() {
        Set<String> states = new TreeSet<>(Set.of("after", "copy"));
        Set<String> buttons = new TreeSet<>();
        for (Scene scene : all()) {
            ActionStory.of(scene).lanes().stream().flatMap(lane -> lane.pieces().stream()).map(Piece::words)
                    .filter(word -> !word.isEmpty()).forEach(states::add);
            buttons.add(scene.called());
        }
        Words.use(Words.Language.FRENCH);
        states.removeIf(word -> !Words.context("action", word).equals(word));
        buttons.removeIf(word -> !Words.t(word).equals(word));
        assertEquals(Set.of(), states, "a word without its french stays in english");
        assertEquals(Set.of(), buttons, "a word without its french stays in english");
    }
}
