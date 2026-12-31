package com.kubo.here.tool;

import com.kubo.here.sh.Tool;

import java.util.HashMap;
import java.util.Map;

/** The commands that Kubo does itself, by name: they do as the GNU ones do. */
public final class Tools {

    private static final Map<String, Tool> ALL = new HashMap<>();

    static {
        put(Texts::cat, "cat");
        put(Texts::head, "head");
        put(Texts::tail, "tail");
        put(Texts::tac, "tac");
        put(Texts::cut, "cut");
        put(Texts::tr, "tr");
        put(Texts::wc, "wc");
        put(Texts::tee, "tee");
        put(Texts::paste, "paste");
        put(Texts::uniq, "uniq");
        put(Texts::sort, "sort");
        put(Texts::base64, "base64");
        put(Texts::hash, "sha256sum", "sha1sum", "sha224sum", "sha384sum", "sha512sum", "md5sum");
        put(Texts::cksum, "cksum");
        put(Texts::cmp, "cmp");
        put(Texts::od, "od");
        put(Texts::seq, "seq");
        put(Texts::rev, "rev");
        put(Texts::comm, "comm");
        put(Grep::run, "grep", "egrep", "fgrep");
        put(Sed::run, "sed");
        put(Awk::run, "awk", "gawk", "mawk");
        put(Find::run, "find");
        put(Dates::run, "date");
        put(Looks::basename, "basename");
        put(Looks::dirname, "dirname");
        put(Looks::readlink, "readlink", "realpath");
        put(Looks::stat, "stat");
        put(Looks::ls, "ls");
        put(Looks::du, "du");
        put(Looks::df, "df");
        put(Moves::rm, "rm");
        put(Moves::rmdir, "rmdir");
        put(Moves::mv, "mv");
        put(Moves::cp, "cp");
        put(Moves::ln, "ln");
        put(Moves::mkdir, "mkdir");
        put(Moves::touch, "touch");
        put(Moves::mktemp, "mktemp");
        put(Moves::truncate, "truncate");
        put(Moves::install, "install");
        put(Moves::chmod, "chmod");
        put(Moves::chown, "chown", "chgrp");
        put(Running::sh, "sh", "bash", "dash", "ash");
        put(Running::xargs, "xargs");
        put(Running::sleep, "sleep");
        put(Running::timeout, "timeout");
        put(Running::env, "env");
        put(Running::printenv, "printenv");
        put(Running::nohup, "nohup", "setsid");
        put(Running::nice, "nice", "ionice", "stdbuf");
        put(Running::which, "which");
        put(call -> 0, "sync");
        put(call -> {
            call.line("not a tty");
            return 1;
        }, "tty");
    }

    private Tools() {
    }

    private static void put(Tool tool, String... names) {
        for (String name : names) {
            ALL.put(name, guarded(tool));
        }
    }

    /** What cannot be read in what a command is given ends that command, and nothing else. */
    private static Tool guarded(Tool tool) {
        return call -> {
            try {
                return tool.run(call);
            } catch (Regex.Odd odd) {
                call.complain(odd.getMessage());
                return 2;
            } catch (NumberFormatException odd) {
                call.complain("invalid number: " + odd.getMessage());
                return 1;
            } catch (java.io.UncheckedIOException e) {
                throw e.getCause();
            }
        };
    }

    /** The command of that name, or null. */
    public static Tool of(String name) {
        return ALL.get(name);
    }

    /** False for what a Mac puts beside the files of its owner for itself: it is all on the same disk. */
    public static boolean disk(String type, String at) {
        return !com.kubo.platform.Host.isMac() || !at.startsWith("/System/Volumes/") && !java.util.Set.of("devfs", "autofs", "nullfs").contains(type);
    }
}
