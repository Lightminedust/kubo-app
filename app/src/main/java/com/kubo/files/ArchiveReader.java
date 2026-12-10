package com.kubo.files;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.RemoteEntry.Type;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reads the listing of an archive as it streams in, line by line, so an archive of a hundred thousand entries is
 * counted on screen while it is read and never held twice in memory.
 *
 * <p>The command it reads is {@link ArchiveCommands#list}: a few lines starting with "@@" say what was found, then one
 * line per entry in the shape of whatever listed it, GNU or BusyBox tar, zipinfo, or Kubo's own few lines of Python
 * when the server has no unzip.
 */
public final class ArchiveReader extends OutputStream {

    /** Entries kept at most; the listing is cut on the server one line further. */
    public static final int MAX_MEMBERS = 200_000;

    // "-rw-r--r-- xana/xana      1234 2024-01-15 10:23:45 site/index.html", from GNU or BusyBox tar.
    private static final Pattern TAR_LINE = Pattern.compile(
            "^(\\S)(\\S{9})\\+?\\s+(\\S+)\\s+(\\d+(?:,\\s*\\d+)?)\\s+(\\d{4}-\\d{2}-\\d{2})\\s+"
                    + "(\\d{1,2}:\\d{2}(?::\\d{2}(?:\\.\\d+)?)?)\\s(.*)$");
    // "-rw-r--r--  3.0 unx     1234 tx      567 defN 20240115.102345 site/index.html", from unzip -Z -l -T.
    private static final Pattern ZIPINFO_LINE = Pattern.compile(
            "^(\\S+)\\s+(\\S+)\\s+(\\S+)\\s+(\\d+)\\s+(\\S{2})\\s+(\\d+)\\s+(\\S+)\\s+(\\d{8}\\.\\d{6})\\s(.*)$");
    private static final Pattern MODE = Pattern.compile("[-dlcbps][-rwxsStT]{9}");

    private final ByteArrayOutputStream line = new ByteArrayOutputStream(256);
    private final List<ArchiveMember> members = new ArrayList<>();
    private final IntConsumer onCount;
    private String format = "";
    private String engine = "";
    private String missing = "";
    private boolean denied;
    private boolean notArchive;
    private boolean ended;
    private int endStatus;
    private boolean cut;
    private int unread;
    private long singleSize = -1;

    /**
     * @param onCount told how many entries have been read so far, every thousand and at the end; on the reading
     *                thread
     */
    public ArchiveReader(IntConsumer onCount) {
        this.onCount = onCount == null ? count -> { } : onCount;
    }

    @Override
    public void write(int b) {
        if (b == '\n') {
            accept(line.toByteArray());
            line.reset();
        } else if (line.size() < 64 * 1024) {
            line.write(b);
        }
    }

    @Override
    public void write(byte[] bytes) {
        write(bytes, 0, bytes.length);
    }

    @Override
    public void write(byte[] bytes, int offset, int length) {
        int start = offset;
        int end = offset + length;
        for (int i = offset; i < end; i++) {
            if (bytes[i] == '\n') {
                if (line.size() + i - start < 64 * 1024) {
                    line.write(bytes, start, i - start);
                }
                accept(line.toByteArray());
                line.reset();
                start = i + 1;
            }
        }
        if (start < end && line.size() < 64 * 1024) {
            line.write(bytes, start, Math.min(end - start, 64 * 1024 - line.size()));
        }
    }

    private void accept(byte[] raw) {
        // Kept byte for byte: a name is decoded once its escapes are undone, not before.
        String text = new String(raw, StandardCharsets.ISO_8859_1);
        if (text.endsWith("\r")) {
            text = text.substring(0, text.length() - 1);
        }
        if (text.startsWith("@@")) {
            header(text);
            return;
        }
        if (text.isBlank() || ended) {
            return;
        }
        if (members.size() >= MAX_MEMBERS) {
            cut = true;
            return;
        }
        ArchiveMember member = switch (engine) {
            case "gnu" -> tar(text, true);
            case "busybox" -> tar(text, false);
            case "zipinfo" -> zipinfo(new String(raw, StandardCharsets.UTF_8).strip());
            case "python" -> python(text);
            default -> null;
        };
        if (member == null) {
            // zipinfo writes a head and a total around its entries: only tar's lines are all entries.
            if (engine.equals("gnu") || engine.equals("busybox") || engine.equals("python")) {
                unread++;
            }
            return;
        }
        if (member.path().isEmpty()) {
            return;
        }
        members.add(member);
        if (members.size() % 1000 == 0) {
            onCount.accept(members.size());
        }
    }

    private void header(String text) {
        String value = text.contains(" ") ? text.substring(text.indexOf(' ') + 1).strip() : "";
        if (text.startsWith("@@FORMAT ")) {
            format = value;
        } else if (text.startsWith("@@ENGINE ")) {
            engine = value;
        } else if (text.startsWith("@@NEED ")) {
            missing = value;
        } else if (text.equals("@@DENIED")) {
            denied = true;
        } else if (text.equals("@@NOTARCHIVE")) {
            notArchive = true;
        } else if (text.startsWith("@@SIZE ")) {
            try {
                singleSize = Long.parseLong(value);
            } catch (NumberFormatException e) {
                singleSize = -1;
            }
        } else if (text.startsWith("@@END ")) {
            ended = true;
            try {
                endStatus = Integer.parseInt(value);
            } catch (NumberFormatException e) {
                endStatus = 1;
            }
        }
    }

    /**
     * What was read, once the command is over.
     *
     * @param name   the archive's own name, which names the one file a compressed file holds
     * @param packed the archive's size, to tell whether gzip's count of what it holds can be trusted
     */
    public ArchiveListing finish(String name, long packed, CommandEntry entry) {
        if (line.size() > 0) {
            accept(line.toByteArray());
            line.reset();
        }
        onCount.accept(members.size());
        if (!entry.ran()) {
            return ArchiveListing.failed(entry.error().isBlank() ? t("No answer") : entry.error());
        }
        if (denied) {
            return ArchiveListing.failed("Permission denied");
        }
        if (!missing.isEmpty()) {
            return ArchiveListing.needs(missing);
        }
        if (notArchive) {
            return ArchiveListing.failed(t("Not an archive Kubo can read"));
        }
        ArchiveFormat kind = ArchiveFormat.ofTag(format).orElse(null);
        if (kind == null) {
            String problem = DownloadCommands.problems(entry.error());
            return ArchiveListing.failed(problem.isEmpty() ? t("Unexpected answer from the server") : firstLines(problem));
        }
        if (engine.equals("single")) {
            // gzip keeps the size modulo 4 GiB: trusted only when the archive is too small to hold that much.
            boolean known = singleSize >= 0 && (kind != ArchiveFormat.GZ || packed >= 0 && packed < 4_000_000);
            ArchiveMember only = new ArchiveMember(ArchiveFormat.baseName(name), ArchiveFormat.baseName(name),
                    Type.FILE, known ? singleSize : 0, known, Instant.EPOCH, "", "", "", "", false, false, packed);
            return new ArchiveListing(kind, engine, List.of(only), false, 0, "", "", "");
        }
        boolean truncated = cut || !ended && members.size() >= MAX_MEMBERS;
        String problems = firstLines(DownloadCommands.problems(entry.error().lines()
                .filter(said -> !said.contains(ArchiveCommands.BROKEN)).collect(Collectors.joining("\n"))));
        if (!ended && !truncated) {
            return ArchiveListing.failed(problems.isEmpty() ? t("The listing stopped before its end") : problems);
        }
        // The decompressor failed while tar was content: the archive is cut short or damaged past what was listed.
        // A listing cut on purpose stops the decompressor too, which says nothing.
        boolean broken = !truncated && entry.error().contains(ArchiveCommands.BROKEN);
        boolean failed = endStatus != 0 && !(engine.equals("zipinfo") && endStatus == 1);
        if (ended && (failed || broken)) {
            String said = !problems.isEmpty() ? problems
                    : failed ? t("Failed with exit code {0}", endStatus) : t("damaged");
            if (members.isEmpty()) {
                return ArchiveListing.failed(said);
            }
            return new ArchiveListing(kind, engine, members, truncated, unread, said, "", "");
        }
        return new ArchiveListing(kind, engine, members, truncated, unread, "", "", "");
    }

    /** How many entries have been read so far. */
    public int count() {
        return members.size();
    }

    // Lines

    static ArchiveMember tar(String text, boolean escaped) {
        Matcher match = TAR_LINE.matcher(text);
        if (!match.matches()) {
            return null;
        }
        char kind = match.group(1).charAt(0);
        String owners = match.group(3);
        int slash = owners.indexOf('/');
        String owner = slash < 0 ? owners : owners.substring(0, slash);
        String group = slash < 0 ? "" : owners.substring(slash + 1);
        long size = match.group(4).contains(",") ? 0 : parseLong(match.group(4));
        Instant modified = time(match.group(5), match.group(6));
        String rest = match.group(7);
        String target = "";
        boolean hard = kind == 'h';
        if (kind == 'l') {
            int arrow = rest.indexOf(" -> ");
            if (arrow >= 0) {
                target = rest.substring(arrow + 4);
                rest = rest.substring(0, arrow);
            }
        } else if (hard) {
            int link = rest.indexOf(" link to ");
            if (link >= 0) {
                target = rest.substring(link + 9);
                rest = rest.substring(0, link);
            }
        }
        String stored = decode(rest, escaped);
        Type type = switch (kind) {
            case 'd' -> Type.DIRECTORY;
            case 'l' -> Type.LINK;
            case '-', 'h', 'C' -> stored.endsWith("/") ? Type.DIRECTORY : Type.FILE;
            default -> Type.OTHER;
        };
        String permissions = (hard || kind == 'C' ? '-' : kind) + match.group(2);
        if (!MODE.matcher(permissions).matches()) {
            permissions = "";
        }
        return new ArchiveMember(ArchiveMember.clean(stored), stored, type, size, true, modified, permissions, owner,
                group, decode(target, escaped), hard, false, -1);
    }

    static ArchiveMember zipinfo(String text) {
        Matcher match = ZIPINFO_LINE.matcher(text);
        if (!match.matches()) {
            return null;
        }
        String mode = match.group(1);
        String stored = match.group(9);
        boolean directory = stored.endsWith("/") || mode.startsWith("d");
        Type type = directory ? Type.DIRECTORY : mode.startsWith("l") ? Type.LINK : Type.FILE;
        String permissions = MODE.matcher(mode).matches() ? mode : "";
        // The first of the two letters is t or b, text or binary, in capitals when the entry is encrypted.
        boolean encrypted = Character.isUpperCase(match.group(5).charAt(0));
        Instant modified = zipTime(match.group(8));
        return new ArchiveMember(ArchiveMember.clean(stored), stored, type, parseLong(match.group(4)), true, modified,
                permissions, "", "", "", false, encrypted, parseLong(match.group(6)));
    }

    /** "mode size packed yyyymmdd.hhmmss isdir encrypted hexname", tab separated, from Kubo's own Python. */
    static ArchiveMember python(String text) {
        String[] fields = text.split("\t", -1);
        if (fields.length != 7) {
            return null;
        }
        try {
            String stored = new String(HexFormat.of().parseHex(fields[6]), StandardCharsets.UTF_8);
            int mode = Integer.parseInt(fields[0], 8);
            boolean directory = fields[4].equals("1") || stored.endsWith("/");
            boolean link = (mode & 0170000) == 0120000;
            Type type = directory ? Type.DIRECTORY : link ? Type.LINK : Type.FILE;
            String permissions = mode == 0 ? "" : symbolic(mode, directory, link);
            return new ArchiveMember(ArchiveMember.clean(stored), stored, type, Long.parseLong(fields[1]), true,
                    zipTime(fields[3]), permissions, "", "", "", false, fields[5].equals("1"),
                    Long.parseLong(fields[2]));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // Pieces

    /**
     * A name as tar printed it, back to what it is. GNU tar escapes what it cannot print the way C does, "\303\251"
     * for an é in a plain locale; BusyBox prints names as they are.
     */
    static String decode(String latin1, boolean escaped) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(latin1.length());
        for (int i = 0; i < latin1.length(); i++) {
            char c = latin1.charAt(i);
            if (!escaped || c != '\\' || i + 1 >= latin1.length()) {
                bytes.write(c & 0xff);
                continue;
            }
            char next = latin1.charAt(i + 1);
            if (next >= '0' && next <= '7') {
                int value = 0;
                int digits = 0;
                while (digits < 3 && i + 1 < latin1.length() && latin1.charAt(i + 1) >= '0'
                        && latin1.charAt(i + 1) <= '7') {
                    value = value * 8 + (latin1.charAt(i + 1) - '0');
                    i++;
                    digits++;
                }
                bytes.write(value & 0xff);
                continue;
            }
            int written = switch (next) {
                case 'n' -> '\n';
                case 't' -> '\t';
                case 'r' -> '\r';
                case 'a' -> 7;
                case 'b' -> 8;
                case 'f' -> 12;
                case 'v' -> 11;
                default -> next;
            };
            bytes.write(written & 0xff);
            i++;
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }

    private static Instant time(String date, String time) {
        try {
            String[] parts = time.split("[:.]");
            LocalTime clock = LocalTime.of(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]),
                    parts.length > 2 ? Integer.parseInt(parts[2]) : 0);
            return LocalDateTime.of(LocalDate.parse(date), clock).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException | NumberFormatException e) {
            return Instant.EPOCH;
        }
    }

    private static Instant zipTime(String stamp) {
        try {
            return LocalDateTime.of(Integer.parseInt(stamp.substring(0, 4)), Integer.parseInt(stamp.substring(4, 6)),
                            Integer.parseInt(stamp.substring(6, 8)), Integer.parseInt(stamp.substring(9, 11)),
                            Integer.parseInt(stamp.substring(11, 13)), Integer.parseInt(stamp.substring(13, 15)))
                    .toInstant(ZoneOffset.UTC);
        } catch (RuntimeException e) {
            return Instant.EPOCH;
        }
    }

    static String symbolic(int mode, boolean directory, boolean link) {
        StringBuilder text = new StringBuilder(directory ? "d" : link ? "l" : "-");
        String letters = "rwxrwxrwx";
        for (int i = 0; i < 9; i++) {
            text.append((mode & (1 << (8 - i))) != 0 ? letters.charAt(i) : '-');
        }
        return text.toString();
    }

    private static long parseLong(String text) {
        try {
            return Math.max(0, Long.parseLong(text.strip()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String firstLines(String text) {
        return String.join("\n", text.strip().lines().limit(3).toList());
    }
}
