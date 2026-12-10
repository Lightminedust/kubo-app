package com.kubo.files;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.FileText;
import com.kubo.model.files.RemoteEntry;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * The shell behind archives: listing one without extracting it, reading one of its files straight out of it,
 * extracting it on the server, testing it, and making one. Only the tools every server has are used, tar, gzip and
 * the others it already holds; nothing is installed and nothing is left behind on the server.
 *
 * <p>Every path goes through {@link ShellQuote}. What is extracted lands in a hidden folder next to where it goes and
 * takes its place only once whole, so a stopped extraction leaves nothing; an archive being written is a hidden file
 * until it is complete.
 */
public final class ArchiveCommands {

    /** Exit code of an extraction refused because the destination has not the room for it. */
    public static final int NO_ROOM_EXIT = 28;
    static final String RESULT = "@@RESULT ";
    static final String ROOM = "@@ROOM ";
    static final String BROKEN = "@@BROKEN";

    /**
     * For a zip on a server without unzip, which is most fresh Ubuntu servers: Python's own zipfile, which they all
     * have. Names travel in hexadecimal, so none can break a line.
     */
    static final String ZIP_PYTHON = String.join("\n",
            "import sys, os, shutil, zipfile",
            "op, path = sys.argv[1], sys.argv[2]",
            "z = zipfile.ZipFile(path)",
            "def name(h):",
            "    return bytes.fromhex(h).decode('utf-8', 'surrogateescape')",
            "def raw(n):",
            "    return n.encode('utf-8', 'surrogateescape').hex()",
            "if op == 'list':",
            "    for i in z.infolist():",
            "        y, mo, d, h, mi, s = i.date_time",
            "        sys.stdout.write('%o\\t%d\\t%d\\t%04d%02d%02d.%02d%02d%02d\\t%d\\t%d\\t%s\\n' % ("
                    + "(i.external_attr >> 16) & 0o177777, i.file_size, i.compress_size, y, mo, d, h, mi, s, "
                    + "i.filename.endswith('/'), i.flag_bits & 1, raw(i.filename)))",
            "elif op == 'cat':",
            "    with z.open(name(sys.argv[3])) as f:",
            "        shutil.copyfileobj(f, sys.stdout.buffer)",
            "elif op == 'test':",
            "    bad = z.testzip()",
            "    if bad is not None:",
            "        sys.stderr.write('damaged: %s\\n' % bad)",
            "        sys.exit(2)",
            "elif op == 'extract':",
            "    out = sys.argv[3]",
            "    wanted = [name(h).rstrip('/') for h in sys.argv[4:]]",
            "    for i in z.infolist():",
            "        n = i.filename.rstrip('/')",
            "        if wanted and not any(n == w or n.startswith(w + '/') for w in wanted):",
            "            continue",
            "        p = z.extract(i, out)",
            "        m = (i.external_attr >> 16) & 0o777",
            "        if m and not i.filename.endswith('/'):",
            "            os.chmod(p, m)",
            "        sys.stdout.write(raw(i.filename) + '\\n')");

    /**
     * What every archive command starts with: which tar this is, what it can be asked, and the Python above.
     * GNU tar is asked to escape names it cannot print and to give full times in UTC; BusyBox's tar knows neither.
     */
    static final String PRELUDE = "GNU=; NW=; TO=; SK=-k; OW=; "
            + "if tar --version 2>/dev/null | head -n 1 | grep -q GNU; then GNU=1; NW=--no-wildcards; "
            + "TO=--quoting-style=escape; OW=--overwrite; H=$(tar --help 2>/dev/null); "
            + "case \"$H\" in *--full-time*) TO=\"$TO --full-time\";; esac; "
            + "case \"$H\" in *--utc*) TO=\"$TO --utc\";; esac; "
            + "case \"$H\" in *--skip-old-files*) SK=--skip-old-files;; esac; fi; "
            + "KZ=" + ShellQuote.quote(ZIP_PYTHON) + "; ";

    private ArchiveCommands() {
    }

    // Listing

    /**
     * Lists an archive, a line per entry after a few lines saying what it is: {@code @@FORMAT}, {@code @@ENGINE},
     * then {@code @@END} and the lister's exit code. The listing is cut one line past {@link ArchiveReader#MAX_MEMBERS}.
     * A file of the server is known by its first bytes; an archive inside another by its name, as reading its first
     * bytes would mean reading the other one twice.
     */
    public static String list(ArchiveSource source) {
        int most = ArchiveReader.MAX_MEMBERS;
        StringBuilder script = new StringBuilder(PRELUDE);
        if (!source.onDisk()) {
            ArchiveFormat format = source.format();
            if (format.isZip()) {
                throw new IllegalArgumentException("a zip can only be read from a file of the server");
            }
            need(script, format.compressor());
            script.append("echo '@@FORMAT ").append(format.tag()).append("'; ");
            if (format.isSingle()) {
                return script.append("echo '@@ENGINE single'; echo '@@END 0'").toString();
            }
            return script.append("if [ -n \"$GNU\" ]; then echo '@@ENGINE gnu'; else echo '@@ENGINE busybox'; fi; ")
                    .append("( { ").append(decompressed(source)).append(" || echo '").append(BROKEN)
                    .append("' >&2; } | tar -t -v $TO -f -; echo \"@@END $?\" )")
                    .append(" | head -n ").append(most + 1).toString();
        }
        script.append("A=").append(ShellQuote.quote(source.diskPath())).append("; H=")
                .append(ShellQuote.quote(source.format().tag())).append("; ")
                .append("if [ ! -f \"$A\" ] || [ ! -r \"$A\" ]; then echo '@@DENIED'; exit 0; fi; ")
                .append("M=$(head -c 6 -- \"$A\" 2>/dev/null | od -An -tx1 | tr -d ' \\n'); ")
                .append("case \"$M\" in 1f8b*) F=gz;; 425a68*) F=bz2;; fd377a585a00*) F=xz;; 28b52ffd*) F=zst;; ")
                .append("504b0304*|504b0506*|504b0708*) F=zip;; *) F=raw;; esac; ")
                .append("case \"$F\" in gz) D='gzip -dc';; bz2) D='bzip2 -dc';; xz) D='xz -dc';; ")
                .append("zst) D='zstd -dcq';; *) D=;; esac; ")
                .append("if [ -n \"$D\" ]; then P=${D%% *}; ")
                .append("command -v \"$P\" >/dev/null 2>&1 || { echo \"@@NEED $P\"; exit 0; }; fi; ")
                // A compressed file is a compressed tar when the tar's mark is where a tar keeps it.
                .append("if [ \"$F\" = zip ]; then K=zip; else ")
                .append("if [ -n \"$D\" ]; then U=$($D -- \"$A\" 2>/dev/null | head -c 262 | tail -c 5); ")
                .append("else U=$(head -c 262 -- \"$A\" 2>/dev/null | tail -c 5); fi; ")
                .append("if [ \"$U\" = ustar ]; then K=tar; ")
                .append("elif [ \"$F\" = raw ]; then if [ \"$H\" = tar ]; then K=tar; else echo '@@NOTARCHIVE'; exit 0; fi; ")
                .append("else case \"$H\" in tar*) K=tar;; *) K=single;; esac; fi; fi; ")
                .append("case \"$K\" in zip) T=zip;; tar) if [ -n \"$D\" ]; then T=tar.$F; else T=tar; fi;; ")
                .append("*) T=$F;; esac; ")
                .append("echo \"@@FORMAT $T\"; ")
                .append("if [ \"$K\" = tar ]; then ")
                .append("if [ -n \"$GNU\" ]; then echo '@@ENGINE gnu'; else echo '@@ENGINE busybox'; fi; ")
                // tar's status says nothing of the decompressor's: an archive cut short says so on its own.
                .append("if [ -n \"$D\" ]; then ( { $D -- \"$A\" || echo '").append(BROKEN)
                .append("' >&2; } | tar -t -v $TO -f -; echo \"@@END $?\" ) | head -n ")
                .append(most + 1).append("; ")
                .append("else ( tar -t -v $TO -f \"$A\"; echo \"@@END $?\" ) | head -n ").append(most + 1).append("; fi; ")
                .append("elif [ \"$K\" = zip ]; then ")
                .append("if command -v unzip >/dev/null 2>&1 && unzip -v 2>/dev/null | head -n 1 | grep -q UnZip; then ")
                .append("echo '@@ENGINE zipinfo'; ( LC_ALL=C.UTF-8 unzip -Z -l -T \"$A\"; echo \"@@END $?\" ) | head -n ")
                .append(most + 4).append("; ")
                .append("elif command -v python3 >/dev/null 2>&1; then ")
                .append("echo '@@ENGINE python'; ( python3 -c \"$KZ\" list \"$A\"; echo \"@@END $?\" ) | head -n ")
                .append(most + 1).append("; ")
                .append("else echo '@@NEED unzip'; fi; ")
                .append("else echo '@@ENGINE single'; case \"$F\" in ")
                .append("gz) S=$(gzip -l -- \"$A\" 2>/dev/null | awk 'NR==2{print $2}');; ")
                .append("xz) S=$(xz -l --robot -- \"$A\" 2>/dev/null | awk '$1==\"totals\"{print $5}');; ")
                .append("zst) S=$(zstd -lv -- \"$A\" 2>/dev/null ")
                .append("| sed -n 's/.*Decompressed Size:.*(\\([0-9]*\\) B).*/\\1/p' | head -n 1);; ")
                .append("*) S=;; esac; ")
                .append("if [ -n \"$S\" ]; then echo \"@@SIZE $S\"; fi; echo '@@END 0'; fi");
        return script.toString();
    }

    // Reading

    /**
     * One file of an archive, to look at: its first {@code most} bytes and one more, which tells whether there is
     * more; or, with {@code end}, its last {@code most} bytes, which is where a log says what happened last.
     */
    public static String read(ArchiveSource source, String engine, ArchiveMember member, long most, boolean end) {
        return PRELUDE + memberStream(source, engine, member)
                + (end ? " | tail -c " + most : " | head -c " + (most + 1));
    }

    /** Why a file of an archive is shown and not edited; also how the viewer knows it reads one. */
    public static final String IN_ARCHIVE = "In an archive";
    /** The same, when only its start is shown. */
    public static final String IN_ARCHIVE_START = "In an archive, its start";
    /** The same, when only its end is shown. */
    public static final String IN_ARCHIVE_END = "In an archive, its end";

    /**
     * What {@link #read} gave, as the viewer shows it: never to be saved, cut at a line when only a part was read.
     *
     * @param size the entry's size when the listing gave it, -1 otherwise
     */
    public static FileText parseText(String path, CommandEntry entry, long most, boolean end, long size) {
        if (!entry.ran()) {
            return FileText.failed(path, entry.error());
        }
        // Reading only the start stops what feeds it: a broken pipe is the reading's own doing.
        String problems = String.join("\n", entry.error().lines().filter(line -> !line.isBlank()
                && !line.contains("Broken pipe") && !line.contains("broken pipe")).limit(3).toList());
        String content = entry.output();
        if (content.isEmpty() && (!problems.isEmpty() || !entry.success())) {
            return FileText.failed(path, problems.isEmpty() ? t("Failed with exit code {0}", entry.exitCode())
                    : problems);
        }
        long read = content.getBytes(StandardCharsets.UTF_8).length;
        boolean cut = size >= 0 ? size > most : end ? read >= most : read > most;
        if (cut && end) {
            int newline = content.indexOf('\n');
            content = newline >= 0 && newline + 1 < content.length() ? content.substring(newline + 1) : content;
        } else if (cut) {
            int newline = content.lastIndexOf('\n');
            content = newline > 0 ? content.substring(0, newline + 1) : content;
        }
        boolean crlf = content.contains("\r\n");
        String text = crlf ? content.replace("\r\n", "\n") : content;
        String reason = cut ? end ? IN_ARCHIVE_END : IN_ARCHIVE_START : IN_ARCHIVE;
        if (text.indexOf('\0') >= 0) {
            // The same reason the editor knows a binary file by.
            reason = "Binary file";
            text = "";
        }
        return new FileText(path, text, "", crlf, reason, "");
    }

    /** One file of an archive, whole, on standard output: to save it on this computer. */
    public static String stream(ArchiveSource source, String engine, ArchiveMember member) {
        return PRELUDE + memberStream(source, engine, member);
    }

    /**
     * A fingerprint of one file of an archive, read straight out of it: the sum, or {@code @@BROKEN} on standard
     * error when the file could not be read whole.
     */
    public static String sum(ArchiveSource source, String engine, ArchiveMember member, String algorithm) {
        if (!algorithm.equals("sha256") && !algorithm.equals("sha1") && !algorithm.equals("md5")) {
            throw new IllegalArgumentException(algorithm);
        }
        return PRELUDE + "{ " + memberStream(source, engine, member) + " || echo '" + BROKEN + "' >&2; } | "
                + algorithm + "sum | cut -d ' ' -f 1";
    }

    /**
     * Says whether an archive reads to its end: the entries counted on standard output, {@code @@BROKEN} on standard
     * error after what went wrong when it does not.
     */
    public static String test(ArchiveSource source, String engine) {
        ArchiveFormat format = source.format();
        StringBuilder script = new StringBuilder(PRELUDE);
        if (format.isZip()) {
            String file = ShellQuote.quote(source.diskPath());
            return script.append(engine.equals("python")
                            ? "python3 -c \"$KZ\" test " + file
                            : "LC_ALL=C.UTF-8 unzip -tq " + file)
                    .append(" || echo '" + BROKEN + "' >&2").toString();
        }
        if (format.isSingle()) {
            String test = format.compressor() + " -t" + (format == ArchiveFormat.ZST ? "q" : "");
            return script.append(source.onDisk() ? test + " -- " + ShellQuote.quote(source.diskPath())
                            : memberStream(source.parent(), source.engine(), source.member()) + " | " + test)
                    .append(" || echo '" + BROKEN + "' >&2").toString();
        }
        String reading = source.onDisk() && format == ArchiveFormat.TAR
                ? "{ tar -t -f " + ShellQuote.quote(source.diskPath()) + " || echo '" + BROKEN + "' >&2; }"
                : "{ " + decompressed(source) + " || echo '" + BROKEN + "' >&2; } | { tar -t -f - || echo '"
                        + BROKEN + "' >&2; }";
        return script.append(reading).append(" | wc -l").toString();
    }

    // Extracting

    /** Where what is extracted goes and how it is placed. */
    public enum Placement {
        /** The whole archive: its one top folder beside it when it has one and the name is free, else a new folder. */
        AUTO,
        /** The whole archive into a new folder. */
        FOLDER,
        /** Into the destination as it is, beside what is already there. */
        MERGE,
        /** One entry, file or folder, beside what is already there under a name of its own. */
        MEMBER
    }

    /**
     * An extraction.
     *
     * @param destination an existing folder of the server
     * @param placement   how it is placed there
     * @param name        the new folder's name, or the entry's name without its ending for {@link Placement#MEMBER}
     * @param ending      the entry's ending, such as ".conf", kept when a free name is found for it
     * @param members     what to extract, empty for everything; for {@link Placement#MEMBER}, the one entry
     * @param refused     entries never written, whose paths climb out or run through a link
     * @param bytes       what it all takes once extracted, 0 when not known
     * @param replace     with {@link Placement#MERGE}, write over files already there; they are kept otherwise
     * @param keepOwners  as root, give the files the owners the archive names; they belong to whoever extracts them
     *                    otherwise
     */
    public record Extraction(String destination, Placement placement, String name, String ending,
                             List<ArchiveMember> members, List<ArchiveMember> refused, long bytes, boolean replace,
                             boolean keepOwners) {

        public Extraction {
            Objects.requireNonNull(destination, "destination");
            Objects.requireNonNull(placement, "placement");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(ending, "ending");
            members = members == null ? List.of() : List.copyOf(members);
            refused = refused == null ? List.of() : List.copyOf(refused);
            if (!destination.startsWith("/") || !RemoteEntry.join(destination, "x").equals(clean(destination) + "/x")) {
                throw new IllegalArgumentException("Refusing to extract into " + destination);
            }
            if (placement == Placement.MEMBER && members.size() != 1) {
                throw new IllegalArgumentException("One entry is placed at a time");
            }
            if (placement != Placement.MERGE && FileCommands.nameProblem(name + ending).isPresent()) {
                throw new IllegalArgumentException("Not a name: " + name + ending);
            }
        }
    }

    /**
     * Extracts, printing a line per entry as it goes, then {@code @@RESULT} with the exit code of the extraction
     * (1 when some entries were left out) and where it all is.
     */
    public static String extract(ArchiveSource source, String engine, Extraction what) {
        StringBuilder script = new StringBuilder(PRELUDE);
        script.append("D=").append(ShellQuote.quote(what.destination())).append("; ")
                .append("if [ ! -d \"$D\" ]; then echo 'No such folder' >&2; exit 2; fi; ")
                .append("if [ ! -w \"$D\" ] || [ ! -x \"$D\" ]; then echo 'Permission denied' >&2; exit 3; fi; ");
        if (what.bytes() > 0) {
            long kib = what.bytes() / 1024 + 64;
            script.append("R=$(df -Pk -- \"$D\" 2>/dev/null | awk 'NR==2{print $4}'); ")
                    .append("if [ -n \"$R\" ] && [ \"$R\" -lt ").append(kib).append(" ] 2>/dev/null; then echo '")
                    .append(ROOM).append(kib).append(" '\"$R\"; exit ").append(NO_ROOM_EXIT).append("; fi; ");
        }
        boolean merge = what.placement() == Placement.MERGE;
        if (merge) {
            script.append("cd -- \"$D\" || exit 1; ");
        } else {
            script.append("W=$(mktemp -d \"$D/.kubo-extract.XXXXXX\") || exit 1; ")
                    .append("trap 'rm -rf -- \"$W\"' EXIT HUP INT TERM; ")
                    .append("chmod \"$(printf '%o' $((0777 & ~$(umask))))\" \"$W\"; ")
                    .append("cd -- \"$W\" || exit 1; ");
        }
        script.append(extraction(source, engine, what)).append("; ");
        if (merge) {
            return script.append("if [ \"$S\" -gt 1 ]; then exit \"$S\"; fi; echo '").append(RESULT)
                    .append("'\"$S $D\"").toString();
        }
        script.append("cd /; if [ \"$S\" -gt 1 ]; then exit \"$S\"; fi; ");
        String name = ShellQuote.quote(what.name());
        String ending = ShellQuote.quote(what.ending());
        String free = "N=" + name + "; E=" + ending + "; NN=\"$N$E\"; i=2; "
                + "while [ -e \"$D/$NN\" ] || [ -L \"$D/$NN\" ]; do NN=\"$N-$i$E\"; i=$((i+1)); done; ";
        switch (what.placement()) {
            case AUTO -> script.append("C=0; X=; for Y in \"$W\"/* \"$W\"/.[!.]* \"$W\"/..?*; do ")
                    .append("if [ -e \"$Y\" ] || [ -L \"$Y\" ]; then C=$((C+1)); X=$Y; fi; done; B=${X##*/}; ")
                    .append("if [ \"$C\" = 1 ] && [ ! -e \"$D/$B\" ] && [ ! -L \"$D/$B\" ]; then ")
                    .append("mv -- \"$X\" \"$D/$B\" || exit 1; T=\"$D/$B\"; ")
                    .append("else ").append(free).append("mv -- \"$W\" \"$D/$NN\" || exit 1; T=\"$D/$NN\"; fi; ");
            case FOLDER -> script.append(free).append("mv -- \"$W\" \"$D/$NN\" || exit 1; T=\"$D/$NN\"; ");
            case MEMBER -> {
                ArchiveMember member = what.members().get(0);
                String landed = source.format().isSingle() ? ArchiveFormat.baseName(source.member() == null
                        ? RemoteEntry.folder(source.diskPath()).name() : source.member().name()) : member.path();
                script.append("X=\"$W\"/").append(ShellQuote.quote(landed)).append("; ")
                        .append("if [ ! -e \"$X\" ] && [ ! -L \"$X\" ]; then echo 'Nothing was extracted' >&2; exit 2; fi; ")
                        .append(free).append("mv -- \"$X\" \"$D/$NN\" || exit 1; T=\"$D/$NN\"; ");
            }
            default -> throw new IllegalStateException();
        }
        return script.append("echo '").append(RESULT).append("'\"$S $T\"").toString();
    }

    /** The extraction itself, into the current folder, leaving its exit code in S: 0, 1 for some left out, 2 and up. */
    private static String extraction(ArchiveSource source, String engine, Extraction what) {
        ArchiveFormat format = source.format();
        boolean merge = what.placement() == Placement.MERGE;
        if (format.isSingle()) {
            String landed = ArchiveFormat.baseName(source.member() == null
                    ? RemoteEntry.folder(source.diskPath()).name() : source.member().name());
            return decompressed(source) + " > " + ShellQuote.quote("./" + landed) + "; S=$?; [ \"$S\" = 0 ] || S=2";
        }
        if (format.isZip()) {
            String file = ShellQuote.quote(source.diskPath());
            if (engine.equals("python")) {
                StringBuilder command = new StringBuilder("python3 -c \"$KZ\" extract ").append(file).append(" .");
                for (ArchiveMember member : what.members()) {
                    command.append(' ').append(hex(member.stored()));
                }
                return command.append("; S=$?; [ \"$S\" = 0 ] || S=2").toString();
            }
            StringBuilder command = new StringBuilder("LC_ALL=C.UTF-8 unzip ")
                    .append(merge && !what.replace() ? "-n " : "-o ").append(file);
            for (ArchiveMember member : what.members()) {
                String pattern = zipPattern(member.stored());
                command.append(' ').append(ShellQuote.quote(member.isDirectory()
                        ? (pattern.endsWith("/") ? pattern : pattern + "/") + "*" : pattern));
            }
            if (!what.refused().isEmpty() && what.refused().size() <= 500) {
                command.append(" -x");
                for (ArchiveMember member : what.refused()) {
                    command.append(' ').append(ShellQuote.quote(zipPattern(member.stored())));
                }
            }
            return command.append("; Z=$?; case \"$Z\" in 0) S=0;; 1) S=1;; *) S=2;; esac").toString();
        }
        String options = "-x -v" + (what.keepOwners() ? "" : " -o") + (merge ? what.replace() ? " $OW" : " $SK" : "");
        StringBuilder names = new StringBuilder();
        for (ArchiveMember member : what.members()) {
            String stored = member.stored();
            while (stored.length() > 1 && stored.endsWith("/")) {
                stored = stored.substring(0, stored.length() - 1);
            }
            names.append(' ').append(ShellQuote.quote(stored));
        }
        StringBuilder excluded = new StringBuilder();
        if (what.refused().size() <= 500) {
            for (ArchiveMember member : what.refused()) {
                excluded.append(" --exclude=").append(ShellQuote.quote(member.stored()));
            }
        }
        String plain = tar(source, options, "$NW --" + names);
        if (excluded.isEmpty()) {
            return plain + "; S=$?";
        }
        // Only GNU tar is sure to know --exclude; it also refuses those paths on its own.
        return "if [ -n \"$GNU\" ]; then " + tar(source, options, "$NW" + excluded + " --" + names)
                + "; S=$?; else " + plain + "; S=$?; fi";
    }

    // Making an archive

    /**
     * What will be packed, measured before it is: bytes and entries, how many cannot be read, the room where it
     * will go, and whether something already has the archive's name there.
     */
    public static String measure(String folder, List<String> names, String destination, String output) {
        StringBuilder quoted = new StringBuilder();
        StringBuilder dotted = new StringBuilder();
        for (String name : names) {
            quoted.append(' ').append(ShellQuote.quote(name));
            dotted.append(' ').append(ShellQuote.quote("./" + name));
        }
        String into = ShellQuote.quote(destination);
        return "cd -- " + ShellQuote.quote(folder) + " || { echo 'Permission denied' >&2; exit 3; }; "
                + "B=$(du -scb --" + quoted + " 2>/dev/null | tail -n 1 | cut -f1); "
                + "if [ -z \"$B\" ]; then K=$(du -sck --" + quoted + " 2>/dev/null | tail -n 1 | cut -f1); "
                + "[ -n \"$K\" ] && B=$((K * 1024)); fi; echo \"@@BYTES ${B:-0}\"; "
                + "echo \"@@ENTRIES $(find" + dotted + " 2>/dev/null | head -n 1000000 | wc -l)\"; "
                + "if find --version 2>/dev/null | head -n 1 | grep -q GNU; then "
                + "echo \"@@UNREADABLE $(find" + dotted + " ! -readable 2>/dev/null | head -n 100000 | wc -l)\"; fi; "
                + "echo \"@@FREE $(df -Pk -- " + into + " 2>/dev/null | awk 'NR==2{print $4}')\"; "
                + "if [ -w " + into + " ] && [ -x " + into + " ]; then echo '@@WRITABLE'; fi; "
                + "O=" + ShellQuote.quote(output) + "; if [ -e \"$O\" ] || [ -L \"$O\" ]; then echo '@@EXISTS'; fi";
    }

    /** What {@link #measure} found. Counts that could not be read are -1. */
    public record Measure(long bytes, long entries, long unreadable, long freeBytes, boolean writable,
                          boolean exists) {
    }

    public static Optional<Measure> parseMeasure(CommandEntry entry) {
        if (!entry.success()) {
            return Optional.empty();
        }
        return Optional.of(new Measure(number(entry.output(), "@@BYTES "), number(entry.output(), "@@ENTRIES "),
                number(entry.output(), "@@UNREADABLE "), number(entry.output(), "@@FREE ") * 1024,
                entry.output().lines().anyMatch(line -> line.strip().equals("@@WRITABLE")),
                entry.output().lines().anyMatch(line -> line.strip().equals("@@EXISTS"))));
    }

    /**
     * Packs entries of one folder into a new archive. It is written as a hidden file beside where it goes and takes
     * its name once complete; what tar or zip says about each entry comes on standard output as it goes, then
     * {@code @@RESULT} with their exit code (1 or 2 when some entries could not be read) and the archive's path.
     *
     * @param names   entries of {@code folder}
     * @param output  the archive's full path
     * @param replace write over an archive already there; refused with {@link FileCommands#EXISTS_EXIT} otherwise
     */
    public static String compress(String folder, List<String> names, String output, ArchiveFormat format,
                                  boolean replace) {
        if (names.isEmpty() || format.isSingle()) {
            throw new IllegalArgumentException("Nothing to pack, or not a way to pack several entries");
        }
        String outputFolder = RemoteEntry.parentOf(output).orElseThrow();
        String outputName = RemoteEntry.folder(output).name();
        String partName = "." + outputName + ".kubo-part";
        String part = RemoteEntry.join(outputFolder, partName);
        StringBuilder script = new StringBuilder(PRELUDE);
        script.append("cd -- ").append(ShellQuote.quote(folder)).append(" || { echo 'Permission denied' >&2; exit 3; }; ")
                .append("O=").append(ShellQuote.quote(output)).append("; P=").append(ShellQuote.quote(part)).append("; ");
        if (!replace) {
            script.append("if [ -e \"$O\" ] || [ -L \"$O\" ]; then echo 'Something with this name is already there' >&2; ")
                    .append("exit ").append(FileCommands.EXISTS_EXIT).append("; fi; ");
        }
        script.append("if [ ! -w ").append(ShellQuote.quote(outputFolder)).append(" ]; then ")
                .append("echo 'Permission denied' >&2; exit 3; fi; ")
                .append("rm -f -- \"$P\"; trap 'rm -f -- \"$P\"' EXIT HUP INT TERM; ");
        if (format.isZip()) {
            script.append("command -v zip >/dev/null 2>&1 || { echo 'zip is not installed' >&2; exit 127; }; ")
                    .append("zip -r -y \"$P\"");
            for (String name : names) {
                script.append(' ').append(ShellQuote.quote("./" + name));
            }
            script.append(" -x ").append(ShellQuote.quote("*" + partName)).append("; Z=$?; ")
                    .append("case \"$Z\" in 0|18) ;; *) exit \"$Z\";; esac; ")
                    .append("mv -f -- \"$P\" \"$O\" || exit 1; trap - EXIT HUP INT TERM; ")
                    .append("echo '").append(RESULT).append("'\"$Z $O\"");
            return script.toString();
        }
        String compress = format.compress().isEmpty() ? "cat" : format.compress();
        if (!format.compressor().isEmpty()) {
            script.append("command -v ").append(format.compressor()).append(" >/dev/null 2>&1 || { echo '")
                    .append(format.compressor()).append(" is not installed' >&2; exit 127; }; ");
        }
        StringBuilder list = new StringBuilder(" --");
        for (String name : names) {
            list.append(' ').append(ShellQuote.quote(name));
        }
        // tar's own exit code goes out on 3, the compressor's is the pipe's; what tar says about each entry goes out
        // on 4, the command's own output, line by line.
        String exclude = " --exclude=" + ShellQuote.quote(partName);
        script.append("exec 4>&1; ")
                .append("if [ -n \"$GNU\" ]; then X=1; else X=; fi; ")
                .append("T=$( { { if [ -n \"$X\" ]; then tar -c -v -f - $NW").append(exclude).append(list)
                .append(" 2>&4; else tar -c -v -f -").append(list).append(" 2>&4; fi; echo $? >&3; } | ")
                .append(compress).append(" > \"$P\"; } 3>&1 ); G=$?; ")
                .append("if [ \"$G\" != 0 ]; then exit 2; fi; ")
                .append("case \"$T\" in 0|1|2) ;; *) exit 2;; esac; ")
                .append("mv -f -- \"$P\" \"$O\" || exit 1; trap - EXIT HUP INT TERM; ")
                .append("echo '").append(RESULT).append("'\"$T $O\"");
        return script.toString();
    }

    // Answers

    /** The exit code of the tool and the path written, from {@code @@RESULT}. */
    public record Result(int code, String path) {
    }

    public static Optional<Result> parseResult(String output) {
        return output.lines().filter(line -> line.startsWith(RESULT)).reduce((first, second) -> second)
                .flatMap(line -> {
                    String rest = line.substring(RESULT.length());
                    int space = rest.indexOf(' ');
                    if (space <= 0) {
                        return Optional.empty();
                    }
                    try {
                        return Optional.of(new Result(Integer.parseInt(rest.substring(0, space)),
                                rest.substring(space + 1)));
                    } catch (NumberFormatException e) {
                        return Optional.empty();
                    }
                });
    }

    /** Room needed and room there is, in bytes, from a refusal for want of room. */
    public static Optional<long[]> parseRoom(String output) {
        return output.lines().filter(line -> line.startsWith(ROOM)).findFirst().flatMap(line -> {
            String[] parts = line.substring(ROOM.length()).strip().split("\\s+");
            try {
                return parts.length == 2 ? Optional.of(new long[]{Long.parseLong(parts[0]) * 1024,
                        Long.parseLong(parts[1]) * 1024}) : Optional.empty();
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
        });
    }

    /** What a test found: whole, with how many entries when they were counted, or what is wrong. */
    public record Test(boolean whole, OptionalLong entries, String problem) {
    }

    public static Test parseTest(CommandEntry entry) {
        boolean broken = !entry.ran() || entry.error().contains(BROKEN);
        String problem = entry.error().lines().filter(line -> !line.contains(BROKEN) && !line.isBlank()).limit(3)
                .reduce((a, b) -> a + "\n" + b).orElse(entry.ran() ? "" : entry.error());
        OptionalLong count = OptionalLong.empty();
        String output = entry.output().strip();
        if (output.matches("\\d+")) {
            count = OptionalLong.of(Long.parseLong(output));
        }
        return new Test(!broken && entry.success(), count, problem);
    }

    // Pieces

    /**
     * The bytes of one entry of an archive on standard output. A link or a hard link must have been followed to
     * what it names first: tar gives nothing for either.
     */
    static String memberStream(ArchiveSource source, String engine, ArchiveMember member) {
        ArchiveFormat format = source.format();
        if (format.isSingle()) {
            return decompressed(source);
        }
        if (format.isZip()) {
            if (!source.onDisk()) {
                throw new IllegalArgumentException("a zip can only be read from a file of the server");
            }
            String file = ShellQuote.quote(source.diskPath());
            return engine.equals("python")
                    ? "python3 -c \"$KZ\" cat " + file + " " + hex(member.stored())
                    : "LC_ALL=C.UTF-8 unzip -p " + file + " " + ShellQuote.quote(zipPattern(member.stored()));
        }
        return tar(source, "-x -O", "$NW -- " + ShellQuote.quote(member.stored()));
    }

    /** tar reading the archive: straight from the file for a plain tar on the server, from a pipe otherwise. */
    private static String tar(ArchiveSource source, String options, String after) {
        if (source.onDisk() && source.format() == ArchiveFormat.TAR) {
            return "tar " + options + " -f " + ShellQuote.quote(source.diskPath()) + " " + after;
        }
        return decompressed(source) + " | tar " + options + " -f - " + after;
    }

    /** The archive's content on standard output, decompressed: the tar it holds, or its one file. */
    static String decompressed(ArchiveSource source) {
        String decompress = source.format().decompress();
        if (source.onDisk()) {
            return decompress.isEmpty() ? "cat -- " + ShellQuote.quote(source.diskPath())
                    : decompress + " -- " + ShellQuote.quote(source.diskPath());
        }
        String raw = memberStream(source.parent(), source.engine(), source.member());
        return decompress.isEmpty() ? raw : raw + " | " + decompress;
    }

    /** unzip reads names as patterns: [, * and ? are put in brackets to be taken as they are. */
    static String zipPattern(String name) {
        StringBuilder pattern = new StringBuilder(name.length() + 8);
        for (char c : name.toCharArray()) {
            switch (c) {
                case '[' -> pattern.append("[[]");
                case '*' -> pattern.append("[*]");
                case '?' -> pattern.append("[?]");
                default -> pattern.append(c);
            }
        }
        return pattern.toString();
    }

    private static void need(StringBuilder script, String program) {
        if (!program.isEmpty()) {
            script.append("command -v ").append(program).append(" >/dev/null 2>&1 || { echo '@@NEED ")
                    .append(program).append("'; exit 0; }; ");
        }
    }

    static String hex(String text) {
        return HexFormat.of().formatHex(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String clean(String path) {
        String trimmed = path.length() > 1 && path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        for (String part : trimmed.split("/")) {
            if (part.equals("..") || part.equals(".")) {
                return "";
            }
        }
        return trimmed.contains("//") ? "" : trimmed;
    }

    private static long number(String output, String key) {
        return output.lines().filter(line -> line.startsWith(key)).findFirst().map(line -> {
            try {
                return Long.parseLong(line.substring(key.length()).strip());
            } catch (NumberFormatException e) {
                return -1L;
            }
        }).orElse(-1L);
    }
}
