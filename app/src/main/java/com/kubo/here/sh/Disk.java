package com.kubo.here.sh;

import com.kubo.platform.Host;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystemLoopException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.NotLinkException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The files of this computer under the names a Linux gives them: {@code C:\Users} is {@code /C:/Users}, and {@code /} holds
 * the drives. The few files a Linux has and it has not are answered by its {@link Extra}. Every name is made of {@link Bytes}.
 */
public final class Disk {

    /** What a Linux says of itself through files, such as {@code /proc} and {@code /etc}. */
    public interface Extra {

        /** What a file holds, or null when there is none of that name. */
        byte[] file(String path);

        /** The names in a folder, or null when there is none of that name. */
        List<String> folder(String path);

        /** True for a file this computer has, where it does not say all there is to know. */
        default boolean first(String path) {
            return false;
        }

        /** Where a link leads, or null when there is none of that name. */
        String link(String path);

        /** Nothing more than what is there. */
        Extra NONE = new Extra() {
            @Override
            public byte[] file(String path) {
                return null;
            }

            @Override
            public List<String> folder(String path) {
                return null;
            }

            @Override
            public String link(String path) {
                return null;
            }
        };
    }

    private static final boolean WINDOWS = Host.isWindows();
    private static final int LINKS = 40;

    private final Extra extra;

    public Disk(Extra extra) {
        this.extra = extra;
    }

    // Names

    /** The whole name of a file, from the folder one is in. */
    public static String whole(String folder, String path) {
        String all = path.startsWith("/") ? path : folder.endsWith("/") ? folder + path : folder + "/" + path;
        if (all.indexOf("//") < 0 && all.indexOf("/.") < 0) {
            return all.length() > 1 && all.endsWith("/") ? all.substring(0, all.length() - 1) : all;
        }
        java.util.ArrayDeque<String> parts = new java.util.ArrayDeque<>();
        for (String part : all.split("/")) {
            if (part.equals("..")) {
                parts.pollLast();
            } else if (!part.isEmpty() && !part.equals(".")) {
                parts.addLast(part);
            }
        }
        return "/" + String.join("/", parts);
    }

    /** Where a file is on this computer, or null when its name cannot be one here. */
    public Path at(String path) {
        try {
            String name = Bytes.out(path);
            if (!WINDOWS) {
                return Path.of(name);
            }
            if (name.equals("/tmp") || name.startsWith("/tmp/")) {
                return Path.of(System.getProperty("java.io.tmpdir")).resolve(name.substring(Math.min(5, name.length())));
            }
            if (name.length() < 3 || name.charAt(2) != ':' || !Character.isLetter(name.charAt(1))) {
                return null;
            }
            return Path.of(name.substring(1) + (name.length() == 3 ? "/" : ""));
        } catch (InvalidPathException impossible) {
            return null;
        }
    }

    /** The name a Linux gives a file of this computer. */
    public static String named(Path path) {
        String text = path.toString();
        return Bytes.in(WINDOWS ? named(text) : text);
    }

    /** The same for a path that was only read: {@code C:\Users} or {@code C:/Users}. */
    public static String named(String windows) {
        String text = windows.replace('\\', '/');
        return text.length() > 1 && text.charAt(1) == ':' && Character.isLetter(text.charAt(0))
                ? "/" + Character.toUpperCase(text.charAt(0)) + (text.length() == 2 ? ":" : text.length() == 3 ? ":" : text.substring(1)) : text;
    }

    // What is there

    /** What is known of a file; null when it is not there or cannot be looked at. */
    public Facts facts(String path, boolean follow) {
        try {
            return look(path, follow);
        } catch (IOException gone) {
            return null;
        }
    }

    public boolean there(String path) {
        return facts(path, true) != null;
    }

    public Facts look(String path, boolean follow) throws IOException {
        if (path.equals("/dev/null") || path.equals("/dev/zero") || path.equals("/dev/urandom") || path.equals("/dev/tty")) {
            return Facts.made('c', 0, 0666);
        }
        if (WINDOWS && path.equals("/")) {
            return Facts.made('d', 0, 0755);
        }
        Path real = extra.first(path) ? null : at(path);
        if (real != null) {
            try {
                return Facts.of(real, follow);
            } catch (NoSuchFileException maybeOurs) {
                // One of those answered for, perhaps.
            }
        }
        String link = extra.link(path);
        if (link != null) {
            return follow ? look(whole(parent(path), link), true) : Facts.link(link);
        }
        byte[] held = extra.file(path);
        if (held != null) {
            return Facts.made('f', path.startsWith("/proc/") ? 0 : held.length, 0444);
        }
        if (extra.folder(path) != null) {
            return Facts.made('d', 0, 0555);
        }
        throw new NoSuchFileException(Bytes.out(path));
    }

    /** What is in a folder, by name. */
    public Map<String, Facts> entries(String path) throws IOException {
        Map<String, Facts> all = new LinkedHashMap<>();
        if (WINDOWS && path.equals("/")) {
            File[] drives = File.listRoots();
            for (File drive : drives == null ? new File[0] : drives) {
                all.put(drive.getPath().substring(0, 2), Facts.made('d', 0, 0755));
            }
            return all;
        }
        Path real = at(path);
        List<String> made = extra.folder(path);
        if (made != null && (real == null || extra.first(path) || !Files.isDirectory(real))) {
            for (String name : made) {
                Facts facts = facts(path + "/" + name, false);
                if (facts != null) {
                    all.put(name, facts);
                }
            }
            return all;
        }
        if (real == null) {
            throw new NoSuchFileException(Bytes.out(path));
        }
        if (!Files.isDirectory(real)) {
            throw Files.exists(real) ? new NotDirectoryException(real.toString()) : new NoSuchFileException(real.toString());
        }
        // Walked one step deep: the system hands over what it knows of each file with its name, without asking again.
        Files.walkFileTree(Files.isSymbolicLink(real) || Facts.junction(real) ? real.toRealPath() : real, EnumSet.noneOf(FileVisitOption.class), 1,
                new SimpleFileVisitor<>() {
                    private boolean inside;

                    @Override
                    public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes read) {
                        inside = true;
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes read) throws IOException {
                        Path name = file.getFileName();
                        if (name != null) {
                            try {
                                all.put(Bytes.in(name.toString()), Facts.of(file, read));
                            } catch (NoSuchFileException goneMeanwhile) {
                                // Between its name and what it is.
                            }
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException why) throws IOException {
                        if (!inside) {
                            throw why;
                        }
                        Path name = file.getFileName();
                        if (name != null) {
                            all.put(Bytes.in(name.toString()), Facts.made('?', 0, 0));
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
        return all;
    }

    /** The names in a folder; none when there is none, or it cannot be looked into. */
    List<String> names(String path) {
        Path real = at(path);
        List<String> made = WINDOWS && path.equals("/") ? null : extra.folder(path);
        if (made != null && (real == null || extra.first(path) || !Files.isDirectory(real))) {
            return made;
        }
        if (real == null) {
            try {
                return List.copyOf(entries(path).keySet());
            } catch (IOException none) {
                return List.of();
            }
        }
        List<String> names = new java.util.ArrayList<>();
        try (java.nio.file.DirectoryStream<Path> all = Files.newDirectoryStream(real)) {
            for (Path one : all) {
                Path name = one.getFileName();
                if (name != null) {
                    names.add(Bytes.in(name.toString()));
                }
            }
        } catch (IOException | java.nio.file.DirectoryIteratorException none) {
            return names;
        }
        return names;
    }

    static String parent(String path) {
        int slash = path.lastIndexOf('/');
        return slash <= 0 ? "/" : path.substring(0, slash);
    }

    /** A name with every link in it followed; the last part, or all that is missing, may not be there when that is allowed. */
    public String real(String path, boolean missing) throws IOException {
        String whole = whole("/", path);
        String done = "/";
        List<String> left = new java.util.ArrayList<>(List.of(whole.substring(1).split("/")));
        int followed = 0;
        while (!left.isEmpty()) {
            String part = left.remove(0);
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                done = parent(done);
                continue;
            }
            String next = whole(done, part);
            Facts facts = facts(next, false);
            if (facts == null) {
                if (!missing && !left.isEmpty() || !missing && facts(next, false) == null) {
                    throw new NoSuchFileException(Bytes.out(path));
                }
                done = next;
            } else if (facts.kind() == 'l') {
                if (++followed > LINKS) {
                    throw new FileSystemLoopException(Bytes.out(path));
                }
                String to = facts.target();
                if (to.startsWith("/")) {
                    done = "/";
                }
                left.addAll(0, List.of(to.split("/")));
            } else {
                done = next;
            }
        }
        return done;
    }

    // What is in it

    public InputStream open(String path) throws IOException {
        switch (path) {
            case "/dev/null":
                return InputStream.nullInputStream();
            case "/dev/zero":
                return endless(false);
            case "/dev/urandom", "/dev/random":
                return endless(true);
            default:
        }
        Path real = extra.first(path) ? null : at(path);
        if (real != null && Files.exists(real)) {
            if (Files.isDirectory(real)) {
                throw new FileSystemException(real.toString(), null, "Is a directory");
            }
            return new BufferedInputStream(Files.newInputStream(real), 32 * 1024);
        }
        String link = extra.link(path);
        if (link != null) {
            return open(whole(parent(path), link));
        }
        byte[] held = extra.file(path);
        if (held == null) {
            throw new NoSuchFileException(Bytes.out(path));
        }
        return new ByteArrayInputStream(held);
    }

    private static InputStream endless(boolean random) {
        java.security.SecureRandom dice = random ? new java.security.SecureRandom() : null;
        return new InputStream() {
            @Override
            public int read() {
                return random ? dice.nextInt(256) : 0;
            }

            @Override
            public int read(byte[] into, int at, int most) {
                byte[] made = new byte[most];
                if (random) {
                    dice.nextBytes(made);
                }
                System.arraycopy(made, 0, into, at, most);
                return most;
            }
        };
    }

    /** @param fresh true to refuse a file that is already there */
    public OutputStream write(String path, boolean append, boolean fresh) throws IOException {
        if (path.equals("/dev/null")) {
            return OutputStream.nullOutputStream();
        }
        Path real = must(path);
        if (Files.isDirectory(real)) {
            throw new FileSystemException(real.toString(), null, "Is a directory");
        }
        if (fresh && Files.isRegularFile(real)) {
            throw new FileAlreadyExistsException(real.toString());
        }
        return new BufferedOutputStream(append ? Files.newOutputStream(real, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
                : Files.newOutputStream(real), 32 * 1024);
    }

    /** Where a file is or would be on this computer. */
    public Path must(String path) throws IOException {
        Path real = at(path);
        if (real == null) {
            throw new NoSuchFileException(Bytes.out(path));
        }
        return real;
    }

    public boolean readable(String path) {
        Path real = at(path);
        if (real == null || !Files.exists(real)) {
            return there(path);
        }
        if (WINDOWS && !Files.isDirectory(real)) {
            // Trying to open each would have it looked at by what guards this computer: its rights are enough when they say yes.
            return real.startsWith(HOME) || Files.isExecutable(real) || Files.isReadable(real);
        }
        return Files.isReadable(real);
    }

    /** Where this account does as it likes. */
    private static final Path HOME = Path.of(System.getProperty("user.home"));

    public boolean writable(String path) {
        Path real = at(path);
        return path.equals("/dev/null") || real != null && (WINDOWS && real.startsWith(HOME) ? real.toFile().canWrite() : Files.isWritable(real));
    }

    public boolean executable(String path) {
        Path real = at(path);
        if (real == null || !Files.exists(real)) {
            Facts facts = facts(path, true);
            return facts != null && facts.folder();
        }
        return Files.isDirectory(real) || (WINDOWS ? Facts.runs(real) : Files.isExecutable(real));
    }

    /** Why something could not be done with a file, in the words of the system. */
    public static String why(IOException e) {
        if (e instanceof NoSuchFileException || e instanceof java.io.FileNotFoundException) {
            return "No such file or directory";
        }
        if (e instanceof AccessDeniedException) {
            return "Permission denied";
        }
        if (e instanceof FileAlreadyExistsException) {
            return "File exists";
        }
        if (e instanceof DirectoryNotEmptyException) {
            return "Directory not empty";
        }
        if (e instanceof NotDirectoryException) {
            return "Not a directory";
        }
        if (e instanceof NotLinkException) {
            return "Invalid argument";
        }
        if (e instanceof FileSystemLoopException) {
            return "Too many levels of symbolic links";
        }
        if (e instanceof FileSystemException system && system.getReason() != null) {
            return Bytes.in(system.getReason().strip());
        }
        return Bytes.in(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage().strip());
    }

    static LinkOption[] how(boolean follow) {
        return follow ? new LinkOption[0] : new LinkOption[]{LinkOption.NOFOLLOW_LINKS};
    }
}
