package com.kubo.ui.tasks;

import com.kubo.i18n.Words;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.Trouble;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgendaTest {

    @BeforeEach
    void english() {
        Words.use(Words.Language.ENGLISH);
    }

    @Test
    void whatIsWrongComesFirstTheWorstOnTop() {
        List<Task> wrong = Agenda.wrong(Task.of(TasksSample.shop()));
        assertEquals("vacuumdb", wrong.get(0).title(), "what never runs says nothing of it: it comes before what failed");
        assertTrue(wrong.stream().map(task -> task.trouble().weight()).toList().indexOf(Trouble.Weight.LATE) != 0);
        assertTrue(wrong.stream().noneMatch(task -> task.trouble() == null));
        assertTrue(wrong.stream().noneMatch(Task::off));
    }

    @Test
    void theOneToLookAtIsPickedWhenTheScreenOpens() {
        TasksReport shop = TasksSample.shop();
        assertEquals("vacuumdb", Agenda.first(shop, Task.of(shop)).title());
        TasksReport bare = TasksSample.bare();
        assertNull(Agenda.first(bare, Task.of(bare).stream().filter(task -> !task.system()).toList()));
    }

    @Test
    void aCronThatDoesNotRunIsSaidOnceAndNotForEachLine() {
        TasksReport stopped = TasksSample.stopped();
        assertTrue(Task.of(stopped).stream().filter(task -> task.cron() != null && !task.off())
                .allMatch(task -> task.troubles().get(0).kind() == Trouble.Kind.CRON_STOPPED));
    }

    @Test
    void theSamplesHaveNothingAServerWouldNotSay() {
        for (TasksReport report : List.of(TasksSample.shop(), TasksSample.first(), TasksSample.closed(), TasksSample.many(),
                TasksSample.bare(), TasksSample.stopped())) {
            List<Task> tasks = Task.of(report);
            assertEquals(tasks.size(), tasks.stream().map(Task::key).distinct().count());
            assertFalse(tasks.isEmpty());
        }
    }

    @Test
    void theRunsOfATaskTakeTheRoomTheyNeed() {
        Task backup = TasksSample.named(TasksSample.shop(), "database backup");
        Task boot = TasksSample.named(TasksSample.shop(), "warm the cache");
        assertTrue(RunsStrip.tall(backup) > RunsStrip.tall(boot));
        assertEquals("21 runs  ·  1 went wrong", RunsStrip.many(backup));
    }

    @Test
    void theStatusLineNamesTheFirstOnesAndCountsTheOthers() {
        assertEquals("a", TasksScope.few(List.of("a")));
        assertEquals("a, b, c", TasksScope.few(List.of("a", "b", "c")));
        assertEquals("a, b, c, 2 more", TasksScope.few(List.of("a", "b", "c", "d", "e")));
    }
}
