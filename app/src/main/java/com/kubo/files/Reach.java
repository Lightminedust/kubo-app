package com.kubo.files;

import com.kubo.files.FileFacts.Step;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Whether someone can reach a path: every folder on the way must let them through, then the entry itself says what
 * they may do with it. Worked out from the modes read, the way the kernel does it: one class applies, owner, group
 * or others, even when another would allow more.
 *
 * <p>An ACL can say otherwise for anyone but the owner, so past one the answer is unknown rather than guessed.
 */
public final class Reach {

    public enum Pass { YES, NO, UNKNOWN }

    /**
     * Someone to walk the path as.
     *
     * @param uid    their id, or -1 for someone who owns nothing on the way
     * @param groups the names of their groups
     */
    public record Who(String label, int uid, Set<String> groups, boolean root) {

        public Who {
            Objects.requireNonNull(label, "label");
            groups = Set.copyOf(groups);
        }

        public static Who superuser() {
            return new Who("root", 0, Set.of(), true);
        }
    }

    /**
     * One walk.
     *
     * @param through  each folder on the way, whether it lets them through
     * @param stopped  the first folder that does not, or -1
     */
    public record Lane(Who who, List<Pass> through, int stopped, Pass read, Pass write, Pass run) {
    }

    private Reach() {
    }

    /**
     * Walks the steps, the folders from "/" down then the entry itself last.
     */
    public static Lane walk(Who who, List<Step> steps) {
        List<Pass> through = new ArrayList<>();
        int stopped = -1;
        boolean doubt = false;
        for (int i = 0; i < steps.size() - 1; i++) {
            Pass pass = stopped >= 0 ? Pass.NO : allows(who, steps.get(i), 1, true);
            through.add(pass);
            if (pass == Pass.NO && stopped < 0) {
                stopped = i;
            }
            doubt |= pass == Pass.UNKNOWN;
        }
        if (steps.isEmpty()) {
            return new Lane(who, through, stopped, Pass.UNKNOWN, Pass.UNKNOWN, Pass.UNKNOWN);
        }
        if (stopped >= 0) {
            return new Lane(who, through, stopped, Pass.NO, Pass.NO, Pass.NO);
        }
        Step last = steps.get(steps.size() - 1);
        boolean folder = last.type().equals("directory");
        Pass read = doubt(allows(who, last, 4, folder), doubt);
        Pass write = doubt(allows(who, last, 2, folder), doubt);
        Pass run = doubt(allows(who, last, 1, folder), doubt);
        return new Lane(who, through, stopped, read, write, run);
    }

    /**
     * Whether a step allows one right: 4 read, 2 write, 1 execute or enter.
     */
    static Pass allows(Who who, Step step, int right, boolean folder) {
        if (!step.known() || step.mode() < 0) {
            return Pass.UNKNOWN;
        }
        int mode = step.mode() & 0777;
        if (who.root()) {
            // Root reads and writes anything, enters any folder, and runs a file only when someone may.
            return right != 1 || folder || (mode & 0111) != 0 ? Pass.YES : Pass.NO;
        }
        int shift;
        boolean owner = who.uid() >= 0 && who.uid() == step.uid();
        if (owner) {
            shift = 6;
        } else {
            if (step.acl()) {
                return Pass.UNKNOWN;
            }
            shift = who.groups().contains(step.group()) ? 3 : 0;
        }
        return (mode >> shift & right) != 0 ? Pass.YES : Pass.NO;
    }

    private static Pass doubt(Pass pass, boolean doubt) {
        return doubt && pass == Pass.YES ? Pass.UNKNOWN : pass;
    }
}
