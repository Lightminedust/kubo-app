package com.kubo.here.sh;

import com.kubo.platform.Host;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * What is known of a file, as a Linux says it. A Windows keeps no such rights: the ones given are what may be done with the file.
 * Times are in nanoseconds since 1970.
 */
public final class Facts {

    private static final boolean WINDOWS = Host.isWindows();
    /** What a Linux calls the number of the account Kubo runs as, told once by the system. */
    private static volatile int mine = 1000;
    private static final String ME = System.getProperty("user.name", "");

    private final char kind;
    private final long size;
    private final int mode;
    private final long modified;
    private final long accessed;
    private final long born;
    private final Path path;
    private final String target;
    private Map<String, Object> more;
    private String owner;

    private Facts(char kind, long size, int mode, long modified, long accessed, long born, Path path, String target) {
        this.kind = kind;
        this.size = size;
        this.mode = mode;
        this.modified = modified;
        this.accessed = accessed;
        this.born = born;
        this.path = path;
        this.target = target;
    }

    public static void me(int number) {
        mine = number;
    }

    /** One that is on no disk. */
    static Facts made(char kind, long size, int mode) {
        long now = System.currentTimeMillis() * 1_000_000L;
        return new Facts(kind, size, mode, now, now, now, null, null);
    }

    static Facts link(String target) {
        long now = System.currentTimeMillis() * 1_000_000L;
        return new Facts('l', target.length(), 0777, now, now, now, null, target);
    }

    /** What is known of a file of this computer, whatever leads to it. */
    public static Facts of(Path path) throws IOException {
        return of(path, true);
    }

    static Facts of(Path path, boolean follow) throws IOException {
        if (follow) {
            return of(path, Files.readAttributes(path, BasicFileAttributes.class));
        }
        return of(path, Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS));
    }

    static Facts of(Path path, BasicFileAttributes read) throws IOException {
        boolean link = read.isSymbolicLink() || WINDOWS && read.isOther() && read.isDirectory();
        String target = null;
        if (link) {
            try {
                Path to = read.isSymbolicLink() ? Files.readSymbolicLink(path) : path.toRealPath();
                target = Disk.named(to);
            } catch (IOException unreadable) {
                target = "";
            }
        }
        char kind = link ? 'l' : read.isDirectory() ? 'd' : read.isRegularFile() || WINDOWS ? 'f' : 's';
        int mode;
        if (WINDOWS) {
            mode = kind == 'l' ? 0777 : kind == 'd' || runs(path) ? 0755 : 0644;
            if (kind == 'f' && read instanceof java.nio.file.attribute.DosFileAttributes dos && dos.isReadOnly()) {
                mode &= 0555;
            }
        } else {
            int whole = (Integer) Files.getAttribute(path, "unix:mode", link ? new LinkOption[]{LinkOption.NOFOLLOW_LINKS} : new LinkOption[0]);
            kind = switch (whole & 0170000) {
                case 0040000 -> 'd';
                case 0120000 -> 'l';
                case 0020000 -> 'c';
                case 0060000 -> 'b';
                case 0010000 -> 'p';
                case 0140000 -> 's';
                default -> 'f';
            };
            mode = whole & 07777;
        }
        return new Facts(kind, kind == 'd' && WINDOWS ? 0 : read.size(), mode, nanos(read.lastModifiedTime()), nanos(read.lastAccessTime()),
                nanos(read.creationTime()), path, target);
    }

    private static long nanos(FileTime time) {
        return time.to(TimeUnit.NANOSECONDS);
    }

    /** A folder that is another one: Windows keeps them for its old names. */
    static boolean junction(Path path) {
        if (!WINDOWS) {
            return false;
        }
        try {
            BasicFileAttributes read = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return read.isOther() && read.isDirectory();
        } catch (IOException gone) {
            return false;
        }
    }

    static boolean runs(Path path) {
        String name = path.toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".exe") || name.endsWith(".cmd") || name.endsWith(".bat") || name.endsWith(".ps1") || name.endsWith(".com");
    }

    /** f, d, l, and c, b, p, s for those that are none of these; {@code ?} for one that cannot be looked at. */
    public char kind() {
        return kind;
    }

    public boolean folder() {
        return kind == 'd';
    }

    public boolean file() {
        return kind == 'f';
    }

    public long size() {
        return size;
    }

    public int mode() {
        return mode;
    }

    public long modified() {
        return modified;
    }

    public long accessed() {
        return accessed;
    }

    public long born() {
        return born;
    }

    public long changed() {
        return more().get("ctime") instanceof FileTime time ? nanos(time) : modified;
    }

    /** Where a link leads; empty when that cannot be read. */
    public String target() {
        return target == null ? "" : target;
    }

    /** A number of its own. Windows keeps none that is easily read: when it was made is one that another file of that name has not. */
    public long inode() {
        return more().get("ino") instanceof Number number ? number.longValue()
                : path == null ? 1 : (born / 100 ^ (long) path.toString().toLowerCase(Locale.ROOT).hashCode() << 20) & 0x7fffffffffffL;
    }

    public long device() {
        if (more().get("dev") instanceof Number number) {
            return number.longValue();
        }
        return path == null || path.getRoot() == null ? 0 : path.getRoot().toString().charAt(0);
    }

    public long links() {
        return more().get("nlink") instanceof Number number ? number.longValue() : 1;
    }

    public int user() {
        return more().get("uid") instanceof Number number ? number.intValue() : path == null ? 0
                : owner().equalsIgnoreCase(Bytes.in(ME)) ? mine : 0;
    }

    public int group() {
        return more().get("gid") instanceof Number number ? number.intValue() : user();
    }

    public String owner() {
        if (owner == null) {
            String name = "root";
            if (path != null) {
                try {
                    name = Files.getOwner(path, LinkOption.NOFOLLOW_LINKS).getName();
                    name = name.substring(name.lastIndexOf('\\') + 1);
                } catch (IOException | UnsupportedOperationException unreadable) {
                    name = "?";
                }
            }
            owner = Bytes.in(name);
        }
        return owner;
    }

    public String groupName() {
        if (WINDOWS || path == null) {
            return owner();
        }
        try {
            return Bytes.in(Files.readAttributes(path, java.nio.file.attribute.PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS).group().getName());
        } catch (IOException | UnsupportedOperationException unreadable) {
            return "?";
        }
    }

    /** What only a real Unix knows, read when it is asked. */
    private Map<String, Object> more() {
        if (more == null) {
            more = Map.of();
            if (!WINDOWS && path != null) {
                try {
                    more = Files.readAttributes(path, "unix:ino,dev,nlink,uid,gid,ctime", kind == 'l' ? new LinkOption[]{LinkOption.NOFOLLOW_LINKS}
                            : new LinkOption[0]);
                } catch (IOException | UnsupportedOperationException | IllegalArgumentException unreadable) {
                    more = Map.of();
                }
            }
        }
        return more;
    }

    /** drwxr-xr-x */
    public String letters() {
        StringBuilder out = new StringBuilder().append(kind == 'f' ? '-' : kind);
        String signs = "rwxrwxrwx";
        for (int i = 0; i < 9; i++) {
            out.append((mode >> 8 - i & 1) == 1 ? signs.charAt(i) : '-');
        }
        mark(out, 04000, 3, 's', 'S');
        mark(out, 02000, 6, 's', 'S');
        mark(out, 01000, 9, 't', 'T');
        return out.toString();
    }

    private void mark(StringBuilder out, int bit, int at, char on, char off) {
        if ((mode & bit) != 0) {
            out.setCharAt(at, out.charAt(at) == 'x' ? on : off);
        }
    }
}
