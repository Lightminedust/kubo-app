package com.kubo.ui.github;

import com.kubo.github.Git;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RepoMapTest {

    private static final double WIDE = 800;
    private static final double TALL = 550;

    @Test
    void whatNeedsSomethingIsSortedByWhatItNeeds() {
        assertEquals(RepoMap.Need.CONFLICT, RepoMap.Need.of(one("a", 0, 0, 2, 1)));
        assertEquals(RepoMap.Need.CONFLICT, RepoMap.Need.of(one("a", 1, 1, 0, 0)));
        assertEquals(RepoMap.Need.CHANGED, RepoMap.Need.of(one("a", 0, 3, 2, 0)));
        assertEquals(RepoMap.Need.BEHIND, RepoMap.Need.of(one("a", 0, 3, 0, 0)));
        assertEquals(RepoMap.Need.AHEAD, RepoMap.Need.of(one("a", 3, 0, 0, 0)));
        assertEquals(RepoMap.Need.FINE, RepoMap.Need.of(one("a", 0, 0, 0, 0)));
    }

    @Test
    void aFewOfEveryKindAreAllDrawnAtLength() {
        RepoMap.Plan plan = RepoMap.plan(mixed(5), WIDE, TALL);
        assertTrue(plan.tall() <= TALL, String.valueOf(plan.tall()));
        assertTrue(plan.blocks().stream().allMatch(block -> block.across() == 1));
        assertEquals(5, plan.blocks().size());
    }

    @Test
    void nothingIsDrawnOverSomethingElse() {
        for (int many : new int[]{1, 4, 7, 12, 25, 46, 90}) {
            for (double wide : new double[]{430, 560, WIDE, 1100}) {
                RepoMap.Plan plan = RepoMap.plan(mixed(many), wide, TALL);
                double last = RepoMap.WALL;
                int all = 0;
                for (RepoMap.Block block : plan.blocks()) {
                    assertTrue(block.y() - 26 >= last - 10, many + " at " + wide + ": " + block);
                    last = block.row(block.its().size() - 1) + (block.across() > 1 ? 13 : block.pitch() / 2 - 2);
                    assertTrue(block.across() == 1 || (wide - 95) / block.across() >= 190, "cells too narrow");
                    all += block.its().size();
                }
                assertEquals(many, all);
                assertTrue(plan.tall() >= last, many + " at " + wide);
            }
        }
    }

    @Test
    void theColumnsHoldInANarrowWindow() {
        for (double wide = 560; wide < 1300; wide += 10) {
            RepoMap.Columns at = RepoMap.Columns.of(wide);
            assertTrue(at.box() < at.name() && at.name() + 90 < at.branch() && at.branch() <= at.files(), at.toString());
            assertTrue(at.end() - at.files() >= 140, at.toString());
        }
    }

    private static List<Git.Summary> mixed(int many) {
        List<Git.Summary> all = new ArrayList<>();
        for (int i = 0; i < many; i++) {
            int kind = i % 5;
            all.add(one("shop-" + i, kind == 3 ? 2 : 0, kind == 2 ? 4 : 0, kind < 2 ? 3 : 0, kind == 0 ? 1 : 0));
        }
        return all;
    }

    private static Git.Summary one(String name, int ahead, int behind, int changes, int conflicts) {
        return new Git.Summary("/srv/" + name, "deploy", "main", "origin/main", ahead, behind, changes, conflicts,
                "git@github.com:acme/" + name + ".git", "acme/" + name, Instant.now(), "Bump the dependencies", null);
    }
}
