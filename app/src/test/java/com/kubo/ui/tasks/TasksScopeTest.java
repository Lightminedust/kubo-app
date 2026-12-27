package com.kubo.ui.tasks;

import com.kubo.i18n.Words;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.ui.ClickMap;
import javafx.application.Platform;
import javafx.scene.Scene;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** What the screen does by itself when it reads again, without a server. */
class TasksScopeTest {

    private TasksScope scope;

    @BeforeAll
    static void toolkit() {
        assumeFalse(java.awt.GraphicsEnvironment.isHeadless(), "a build machine without a screen");
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException already) {
            // Another test started it.
        }
    }

    @BeforeEach
    void open() throws Exception {
        Words.use(Words.Language.ENGLISH);
        fx(() -> {
            scope = new TasksScope(null);
            new Scene(scope, 1365, 735);
        });
    }

    @AfterEach
    void close() throws Exception {
        fx(scope::shutdown);
    }

    private static void fx(Runnable work) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                work.run();
                done.complete(null);
            } catch (Throwable why) {
                done.completeExceptionally(why);
            }
        });
        done.get(20, TimeUnit.SECONDS);
    }

    private void read(TasksReport report) throws Exception {
        fx(() -> {
            scope.apply(report);
            scope.applyCss();
            scope.layout();
        });
    }

    private static Object field(Class<?> type, Object owner, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private Agenda list() throws Exception {
        return (Agenda) field(TasksScope.class, scope, "agenda");
    }

    private double scrolled() throws Exception {
        return (double) field(ClickMap.class, list(), "offset");
    }

    private String chosen() throws Exception {
        Task task = Task.of((TasksReport) field(TasksScope.class, scope, "report")).stream().filter(one -> {
            try {
                return one.key().equals(field(TasksScope.class, scope, "chosen"));
            } catch (Exception changed) {
                throw new IllegalStateException(changed);
            }
        }).findFirst().orElseThrow();
        return task.title();
    }

    @Test
    void whatIsWrongIsOnScreenOnceItIsKnown() throws Exception {
        read(TasksSample.many().with(com.kubo.model.tasks.Findings.NONE));
        String before = chosen();
        read(TasksSample.many());
        assertNotEquals(before, chosen());
        assertEquals("licences", chosen());
    }

    @Test
    void whatSomebodyPickedStaysPicked() throws Exception {
        read(TasksSample.many().with(com.kubo.model.tasks.Findings.NONE));
        fx(() -> scope.chooseForPreview("taxes"));
        read(TasksSample.many());
        assertEquals("taxes", chosen());
        assertTrue(scrolled() > 0, "and it is in sight, below the ones to look at");
    }

    @Test
    void theListStaysWhereItWasLeftWhenItIsReadAgain() throws Exception {
        read(TasksSample.many());
        assertEquals(0, scrolled());
        Agenda list = list();
        fx(() -> list.scrollForPreview(240));
        read(TasksSample.many());
        assertEquals(240, scrolled(), "somebody is reading further down");
        fx(() -> scope.chooseForPreview("invoices"));
        assertTrue(scrolled() < 240, "picking one brings it in sight");
    }

    @Test
    void whatIsFoundIsSeenFromItsFirst() throws Exception {
        read(TasksSample.many());
        fx(() -> scope.chooseForPreview("sitemap"));
        double there = scrolled();
        assertTrue(there > 0);
        fx(() -> scope.findForPreview("s"));
        assertEquals(0, scrolled());
        fx(() -> scope.findForPreview(""));
        assertEquals(there, scrolled(), "back to the one that is picked");
    }
}
