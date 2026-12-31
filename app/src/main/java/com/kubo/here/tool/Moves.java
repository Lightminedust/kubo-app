package com.kubo.here.tool;

import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Disk;
import com.kubo.here.sh.Facts;
import com.kubo.platform.Host;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.FileTime;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** The commands that make files, move them and take them away. */
final class Moves {

    private static final boolean WINDOWS = Host.isWindows();
    private static final SecureRandom DICE = new SecureRandom();

    private Moves() {
    }

    // Away

    /**
     * Why a file is never taken away, or null: the start of a disk, the folders of the system, a home as a whole. A script that
     * was given an empty name must not be able to do on this computer what no one can undo.
     */
    static String kept(Disk disk, String path) {
        String plain = path.toLowerCase(Locale.ROOT);
        try {
            String real = disk.real(path, true).toLowerCase(Locale.ROOT);
            return kept(plain) ? "it belongs to the system" : kept(real) && !isLink(disk, path) ? "it belongs to the system" : null;
        } catch (IOException unknown) {
            return kept(plain) ? "it belongs to the system" : null;
        }
    }

    private static boolean isLink(Disk disk, String path) {
        Facts facts = disk.facts(path, false);
        return facts != null && facts.kind() == 'l';
    }

    private static boolean kept(String path) {
        String home = Disk.named(Path.of(System.getProperty("user.home"))).toLowerCase(Locale.ROOT);
        if (path.equals("/") || path.equals(home) || home.startsWith(path + "/")) {
            return true;
        }
        if (WINDOWS) {
            String inside = path.length() > 3 && path.charAt(2) == ':' ? path.substring(3) : "";
            if (inside.isEmpty()) {
                return true;
            }
            for (String one : List.of("/windows", "/program files", "/program files (x86)", "/programdata/microsoft", "/recovery",
                    "/system volume information", "/$recycle.bin", "/boot", "/efi")) {
                if (inside.equals(one) || one.startsWith(inside + "/") || (one.equals("/windows") || one.equals("/boot")) && inside.startsWith(one + "/")) {
                    return true;
                }
            }
            // A home, whoever it belongs to; what is inside of it is another matter.
            return inside.equals("/users") || inside.startsWith("/users/") && inside.indexOf('/', 7) < 0
                    || List.of("/pagefile.sys", "/swapfile.sys", "/hiberfil.sys", "/bootmgr").contains(inside);
        }
        for (String one : List.of("/system", "/library", "/applications", "/usr", "/bin", "/sbin", "/etc", "/var", "/private", "/private/var",
                "/private/etc", "/dev", "/cores", "/opt", "/users", "/volumes", "/tmp", "/private/tmp")) {
            if (path.equals(one)) {
                return true;
            }
        }
        return path.startsWith("/system/") || path.startsWith("/users/") && path.indexOf('/', 7) < 0;
    }

    static int rm(Call call) throws IOException {
        Options options = Options.of(call, "rRfidvI", "recursive>r", "force>f", "dir>d", "verbose>v", "one-file-system", "preserve-root=?",
                "no-preserve-root", "interactive=?");
        if (options.wrong() != null) {
            return call.fail(options.wrong());
        }
        boolean deep = options.has("r") || options.has("R");
        boolean force = options.has("f");
        if (options.rest().isEmpty()) {
            return force ? 0 : call.fail("missing operand");
        }
        int status = 0;
        for (String one : options.rest()) {
            String path = one.isEmpty() ? null : call.path(one);
            Facts facts = path == null ? null : call.disk().facts(path, false);
            if (facts == null) {
                status = force ? status : call.fail("cannot remove '" + one + "': No such file or directory");
                continue;
            }
            String kept = kept(call.disk(), path);
            if (kept != null) {
                status = call.fail("refusing to remove '" + one + "': " + kept);
                continue;
            }
            if (facts.folder() && !deep && !options.has("d")) {
                status = call.fail("cannot remove '" + one + "': Is a directory");
                continue;
            }
            status |= gone(call, one, path, facts, deep, options.has("v"));
        }
        return status;
    }

    /** Takes away a file, or a folder with what is in it; a link goes, never what it leads to. */
    private static int gone(Call call, String name, String path, Facts facts, boolean deep, boolean tells) throws IOException {
        call.check();
        int status = 0;
        if (facts.folder() && deep) {
            Map<String, Facts> inside;
            try {
                inside = call.disk().entries(path);
            } catch (IOException e) {
                return call.fail("cannot open directory '" + name + "': " + Disk.why(e));
            }
            for (Map.Entry<String, Facts> one : inside.entrySet()) {
                status |= gone(call, name + "/" + one.getKey(), path + "/" + one.getKey(), one.getValue(), true, tells);
            }
        }
        try {
            delete(call.disk().must(path));
            if (tells) {
                call.line("removed '" + name + "'");
            }
        } catch (NoSuchFileException already) {
            return status;
        } catch (IOException e) {
            return call.fail("cannot remove '" + name + "': " + Disk.why(e));
        }
        return status;
    }

    /** Windows keeps a file that is only to be read from being taken away; a Linux does not. */
    private static void delete(Path file) throws IOException {
        try {
            Files.delete(file);
        } catch (AccessDeniedException e) {
            DosFileAttributeView view = WINDOWS ? Files.getFileAttributeView(file, DosFileAttributeView.class, LinkOption.NOFOLLOW_LINKS) : null;
            if (view == null || !view.readAttributes().isReadOnly()) {
                throw e;
            }
            view.setReadOnly(false);
            Files.delete(file);
        }
    }

    static int rmdir(Call call) throws IOException {
        Options options = Options.of(call, "pv", "ignore-fail-on-non-empty", "parents>p");
        int status = 0;
        for (String one : options.rest()) {
            String path = call.path(one);
            Facts facts = call.disk().facts(path, false);
            String why = facts == null ? "No such file or directory" : !facts.folder() ? "Not a directory" : null;
            if (why == null && kept(call.disk(), path) != null) {
                why = kept(call.disk(), path);
            }
            if (why == null) {
                try {
                    Files.delete(call.disk().must(path));
                } catch (java.nio.file.DirectoryNotEmptyException e) {
                    if (options.has("ignore-fail-on-non-empty")) {
                        continue;
                    }
                    why = Disk.why(e);
                } catch (IOException e) {
                    why = Disk.why(e);
                }
            }
            if (why != null) {
                status = call.fail("failed to remove '" + one + "': " + why);
            }
        }
        return status;
    }

    // Elsewhere

    /** Where each of the things given goes. */
    private static List<String[]> pairs(Call call, Options options, String verb) {
        List<String> rest = new ArrayList<>(options.rest());
        List<String[]> pairs = new ArrayList<>();
        String into = options.get("t");
        if (into == null && rest.size() < 2) {
            call.complain(rest.isEmpty() ? "missing file operand" : "missing destination file operand after '" + rest.get(0) + "'");
            return null;
        }
        String to = into == null ? rest.remove(rest.size() - 1) : into;
        Facts facts = call.disk().facts(call.path(to), true);
        boolean inside = into != null || !options.has("T") && facts != null && facts.folder();
        if (rest.size() > 1 && !inside) {
            call.complain("target '" + to + "' is not a directory");
            return null;
        }
        for (String one : rest) {
            String plain = one.replaceAll("/+$", "");
            pairs.add(new String[]{one, inside ? to + (to.endsWith("/") ? "" : "/") + plain.substring(plain.lastIndexOf('/') + 1) : to});
        }
        return pairs;
    }

    static int mv(Call call) throws IOException {
        Options options = Options.of(call, "fiTnt:vu", "force>f", "no-target-directory>T", "no-clobber>n", "target-directory>t", "verbose>v");
        List<String[]> pairs = options.wrong() != null ? null : pairs(call, options, "move");
        if (pairs == null) {
            return options.wrong() == null ? 1 : call.fail(options.wrong());
        }
        int status = 0;
        for (String[] pair : pairs) {
            String from = call.path(pair[0]);
            String to = call.path(pair[1]);
            Facts facts = call.disk().facts(from, false);
            Facts there = call.disk().facts(to, false);
            if (facts == null) {
                status = call.fail("cannot stat '" + pair[0] + "': No such file or directory");
                continue;
            }
            String kept = kept(call.disk(), from);
            if (kept != null) {
                status = call.fail("cannot move '" + pair[0] + "': " + kept);
                continue;
            }
            if (there != null && options.has("n")) {
                continue;
            }
            if (there != null && there.folder() && !facts.folder()) {
                status = call.fail("cannot overwrite directory '" + pair[1] + "' with non-directory");
                continue;
            }
            if (there != null && facts.folder() && !there.folder()) {
                status = call.fail("cannot overwrite non-directory '" + pair[1] + "' with directory '" + pair[0] + "'");
                continue;
            }
            if (facts.folder() && (to + "/").startsWith(from + "/") && !to.equals(from)) {
                status = call.fail("cannot move '" + pair[0] + "' to a subdirectory of itself, '" + pair[1] + "'");
                continue;
            }
            try {
                Path source = call.disk().must(from);
                Path target = call.disk().must(to);
                if (there != null && there.folder()) {
                    // Only an empty folder gives its place.
                    Files.delete(target);
                }
                move(call, source, target, from, to, facts);
                if (options.has("v")) {
                    call.line("renamed '" + pair[0] + "' -> '" + pair[1] + "'");
                }
            } catch (IOException e) {
                status = call.fail("cannot move '" + pair[0] + "' to '" + pair[1] + "': " + Disk.why(e));
            }
        }
        return status;
    }

    private static void move(Call call, Path source, Path target, String from, String to, Facts facts) throws IOException {
        try {
            Swap.move(source, target);
        } catch (AccessDeniedException e) {
            DosFileAttributeView view = WINDOWS && Files.isRegularFile(target) ? Files.getFileAttributeView(target, DosFileAttributeView.class) : null;
            if (view == null || !view.readAttributes().isReadOnly()) {
                throw e;
            }
            view.setReadOnly(false);
            Swap.move(source, target);
        } catch (FileSystemException other) {
            // On another disk, a folder is copied, and goes only once all of it is there.
            if (!facts.folder() || Files.getFileStore(source).equals(Files.getFileStore(target.getParent()))) {
                throw other;
            }
            if (copy(call, from, to, from, to, facts, true, false) != 0) {
                throw new FileSystemException(from, to, "Not everything could be copied");
            }
            gone(call, from, from, facts, true, false);
        }
    }

    static int cp(Call call) throws IOException {
        Options options = Options.of(call, "aprRfTnt:vdLPuiHxl", "archive>a", "recursive>r", "force>f", "no-target-directory>T", "no-clobber>n",
                "target-directory>t", "verbose>v", "preserve=?", "dereference>L", "no-dereference>P", "update>u", "reflink=?", "one-file-system>x",
                "remove-destination");
        List<String[]> pairs = options.wrong() != null ? null : pairs(call, options, "copy");
        if (pairs == null) {
            return options.wrong() == null ? 1 : call.fail(options.wrong());
        }
        boolean deep = options.has("a") || options.has("r") || options.has("R");
        boolean keeps = options.has("a") || options.has("p") || options.has("preserve");
        boolean links = (options.has("a") || options.has("P") || options.has("d") || deep) && !options.has("L");
        int status = 0;
        for (String[] pair : pairs) {
            String from = call.path(pair[0]);
            String to = call.path(pair[1]);
            Facts facts = call.disk().facts(from, !links);
            Facts there = call.disk().facts(to, true);
            if (facts == null) {
                status = call.fail("cannot stat '" + pair[0] + "': No such file or directory");
            } else if (facts.folder() && !deep) {
                status = call.fail("-r not specified; omitting directory '" + pair[0] + "'");
            } else if (facts.folder() && (to + "/").startsWith(from + "/")) {
                status = call.fail("cannot copy a directory, '" + pair[0] + "', into itself, '" + pair[1] + "'");
            } else if (there != null && !facts.folder() && call.disk().real(to, true).equals(call.disk().real(from, true))) {
                status = call.fail("'" + pair[0] + "' and '" + pair[1] + "' are the same file");
            } else if (there == null || !options.has("n") && !(options.has("u") && there.modified() >= facts.modified())) {
                status |= copy(call, pair[0], pair[1], from, to, facts, keeps, options.has("v"));
            }
        }
        return status;
    }

    private static int copy(Call call, String name, String into, String from, String to, Facts facts, boolean keeps, boolean tells) {
        call.check();
        int status = 0;
        try {
            Path target = call.disk().must(to);
            Path source = call.disk().at(from);
            if (facts.kind() == 'l' && source != null) {
                Files.copy(source, target, LinkOption.NOFOLLOW_LINKS, StandardCopyOption.REPLACE_EXISTING);
            } else if (facts.folder()) {
                if (!Files.isDirectory(target)) {
                    Files.createDirectory(target);
                }
                for (Map.Entry<String, Facts> one : call.disk().entries(from).entrySet()) {
                    status |= copy(call, name + "/" + one.getKey(), into + "/" + one.getKey(), from + "/" + one.getKey(), to + "/" + one.getKey(),
                            one.getValue(), keeps, tells);
                }
                if (keeps && source != null) {
                    times(source, target);
                }
            } else {
                try (InputStream in = call.disk().open(from); var out = Files.newOutputStream(target)) {
                    in.transferTo(out);
                }
                if (source != null) {
                    if (!WINDOWS) {
                        Files.setPosixFilePermissions(target, Files.getPosixFilePermissions(source));
                    }
                    if (keeps) {
                        times(source, target);
                    }
                }
            }
            if (tells) {
                call.line("'" + name + "' -> '" + into + "'");
            }
            return status;
        } catch (IOException e) {
            return call.fail("cannot create regular file '" + into + "': " + Disk.why(e));
        }
    }

    private static void times(Path from, Path to) throws IOException {
        var read = Files.readAttributes(from, java.nio.file.attribute.BasicFileAttributes.class);
        Files.getFileAttributeView(to, BasicFileAttributeView.class).setTimes(read.lastModifiedTime(), read.lastAccessTime(), null);
    }

    static int ln(Call call) throws IOException {
        Options options = Options.of(call, "sfnTvrit:", "symbolic>s", "force>f", "no-dereference>n", "no-target-directory>T");
        List<String> rest = options.rest();
        if (options.wrong() != null || rest.isEmpty()) {
            return call.fail(options.wrong() == null ? "missing file operand" : options.wrong());
        }
        String to = rest.get(0);
        String at = rest.size() > 1 ? rest.get(1) : ".";
        Facts there = call.disk().facts(call.path(at), !options.has("n"));
        if (there != null && there.folder() && !options.has("T")) {
            at = at + "/" + to.substring(to.lastIndexOf('/') + 1);
            there = call.disk().facts(call.path(at), false);
        }
        try {
            Path link = call.disk().must(call.path(at));
            if (there != null || call.disk().facts(call.path(at), false) != null) {
                if (!options.has("f")) {
                    throw new FileAlreadyExistsException(at);
                }
                Files.delete(link);
            }
            if (options.has("s")) {
                Path target = to.startsWith("/") ? call.disk().must(to) : Path.of(Bytes.out(to));
                Files.createSymbolicLink(link, target);
            } else {
                Files.createLink(link, call.disk().must(call.path(to)));
            }
            return 0;
        } catch (FileSystemException e) {
            // Windows leaves links to its administrators, or to whoever turned its developer mode on.
            boolean right = WINDOWS && !(e instanceof FileAlreadyExistsException) && !(e instanceof NoSuchFileException);
            return call.fail("failed to create " + (options.has("s") ? "symbolic" : "hard") + " link '" + at + "': "
                    + (right ? "Operation not permitted" : Disk.why(e)));
        }
    }

    // New

    static int mkdir(Call call) throws IOException {
        Options options = Options.of(call, "pm:v", "parents>p", "mode>m", "verbose>v");
        if (options.wrong() != null || options.rest().isEmpty()) {
            return call.fail(options.wrong() == null ? "missing operand" : options.wrong());
        }
        int status = 0;
        for (String one : options.rest()) {
            try {
                Path folder = call.disk().must(call.path(one));
                if (options.has("p")) {
                    Files.createDirectories(folder);
                } else {
                    Files.createDirectory(folder);
                }
                if (options.get("m") != null) {
                    mode(folder, options.get("m"));
                }
            } catch (IOException e) {
                status = call.fail("cannot create directory '" + one + "': " + Disk.why(e));
            }
        }
        return status;
    }

    static int touch(Call call) throws IOException {
        Options options = Options.of(call, "acmd:t:r:h", "no-create>c", "date>d", "reference>r");
        if (options.wrong() != null || options.rest().isEmpty()) {
            return call.fail(options.wrong() == null ? "missing file operand" : options.wrong());
        }
        FileTime when = FileTime.fromMillis(System.currentTimeMillis());
        if (options.get("d") != null) {
            Dates.When said = Dates.read(options.get("d"), java.time.ZoneId.systemDefault());
            if (said == null) {
                return call.fail("invalid date format '" + options.get("d") + "'");
            }
            when = FileTime.from(java.time.Instant.ofEpochSecond(said.seconds(), said.nanos()));
        } else if (options.get("r") != null) {
            Facts other = call.disk().facts(call.path(options.get("r")), true);
            if (other == null) {
                return call.fail("failed to get attributes of '" + options.get("r") + "': No such file or directory");
            }
            when = FileTime.from(other.modified(), TimeUnit.NANOSECONDS);
        }
        int status = 0;
        for (String one : options.rest()) {
            try {
                Path file = call.disk().must(call.path(one));
                if (!Files.exists(file)) {
                    if (options.has("c")) {
                        continue;
                    }
                    Files.createFile(file);
                }
                Files.setLastModifiedTime(file, when);
            } catch (IOException e) {
                status = call.fail("cannot touch '" + one + "': " + Disk.why(e));
            }
        }
        return status;
    }

    static int mktemp(Call call) throws IOException {
        Options options = Options.of(call, "dp:tqu", "directory>d", "tmpdir=?", "suffix=", "quiet>q", "dry-run>u");
        if (options.wrong() != null) {
            return call.fail(options.wrong());
        }
        String asked = options.rest().isEmpty() ? "tmp.XXXXXXXXXX" : options.rest().get(0);
        String folder = options.get("p") != null ? options.get("p") : options.has("tmpdir") && !options.get("tmpdir").isEmpty() ? options.get("tmpdir")
                : options.rest().isEmpty() || options.has("t") || options.has("tmpdir")
                ? call.variable("TMPDIR") == null || call.variable("TMPDIR").isEmpty() ? "/tmp" : call.variable("TMPDIR") : null;
        if (folder != null) {
            asked = folder + (folder.endsWith("/") ? "" : "/") + asked;
        }
        int end = asked.lastIndexOf('X') + 1;
        int from = end;
        while (from > 0 && asked.charAt(from - 1) == 'X') {
            from--;
        }
        if (end - from < 3) {
            return call.fail("too few X's in template '" + asked + "'");
        }
        String signs = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        String suffix = options.get("suffix") == null ? "" : options.get("suffix");
        for (int tries = 0; ; tries++) {
            StringBuilder name = new StringBuilder(asked.substring(0, from));
            for (int i = from; i < end; i++) {
                name.append(signs.charAt(DICE.nextInt(signs.length())));
            }
            name.append(asked.substring(end)).append(suffix);
            try {
                Path file = call.disk().must(call.path(name.toString()));
                if (options.has("u")) {
                    call.line(name.toString());
                    return 0;
                }
                if (options.has("d")) {
                    Files.createDirectory(file);
                } else {
                    Files.createFile(file);
                }
                if (!WINDOWS) {
                    mode(file, options.has("d") ? "700" : "600");
                }
                call.line(name.toString());
                return 0;
            } catch (FileAlreadyExistsException again) {
                if (tries > 50) {
                    throw again;
                }
            } catch (IOException e) {
                return call.fail("failed to create " + (options.has("d") ? "directory" : "file") + " via template '" + asked + "': " + Disk.why(e));
            }
        }
    }

    static int truncate(Call call) throws IOException {
        Options options = Options.of(call, "cs:r:", "size>s", "no-create>c");
        if (options.get("s") == null) {
            return call.fail("you must specify either '--size' or '--reference'");
        }
        int status = 0;
        for (String one : options.rest()) {
            try (var file = new java.io.RandomAccessFile(call.disk().must(call.path(one)).toFile(), "rw")) {
                long now = file.length();
                String asked = options.get("s");
                long size = Texts.size(asked);
                file.setLength(asked.startsWith("+") ? now + size : asked.startsWith("-") ? Math.max(0, now - size) : size);
            } catch (IOException e) {
                status = call.fail("cannot open '" + one + "' for writing: " + Disk.why(e));
            }
        }
        return status;
    }

    static int install(Call call) throws IOException {
        Options options = Options.of(call, "dm:o:g:Dt:pTv", "directory>d", "mode>m", "owner>o", "group>g", "target-directory>t");
        if (options.wrong() != null || options.rest().isEmpty()) {
            return call.fail(options.wrong() == null ? "missing file operand" : options.wrong());
        }
        String mode = options.get("m") == null ? "755" : options.get("m");
        if (options.has("d")) {
            for (String one : options.rest()) {
                Path folder = call.disk().must(call.path(one));
                Files.createDirectories(folder);
                mode(folder, mode);
            }
            return 0;
        }
        List<String[]> pairs = pairs(call, options, "install");
        if (pairs == null) {
            return 1;
        }
        int status = 0;
        for (String[] pair : pairs) {
            try {
                Path target = call.disk().must(call.path(pair[1]));
                if (options.has("D") && target.getParent() != null) {
                    Files.createDirectories(target.getParent());
                }
                byte[] held = call.all(pair[0]);
                Files.deleteIfExists(target);
                Files.write(target, held);
                mode(target, mode);
            } catch (IOException e) {
                status = call.fail("cannot install '" + pair[0] + "' to '" + pair[1] + "': " + Disk.why(e));
            }
        }
        return status;
    }

    // Rights

    static int chmod(Call call) throws IOException {
        List<String> args = new ArrayList<>(call.args());
        boolean deep = false;
        boolean quiet = false;
        String like = null;
        while (!args.isEmpty() && args.get(0).startsWith("-") && !args.get(0).matches("-[rwxXstugo,+=-]+")) {
            String one = args.remove(0);
            if (one.equals("--")) {
                break;
            }
            deep |= one.equals("-R") || one.equals("--recursive");
            quiet |= one.equals("-f") || one.equals("--silent") || one.equals("--quiet");
            like = one.startsWith("--reference=") ? one.substring(12) : like;
        }
        String asked;
        if (like != null) {
            Facts other = call.disk().facts(call.path(like), true);
            if (other == null) {
                return call.fail("failed to get attributes of '" + like + "': No such file or directory");
            }
            asked = Integer.toOctalString(other.mode());
        } else if (args.size() < 2) {
            return call.fail("missing operand");
        } else {
            asked = args.remove(0);
            if (!args.isEmpty() && args.get(0).equals("--")) {
                args.remove(0);
            }
        }
        int status = 0;
        for (String one : args) {
            status |= rights(call, one, call.path(one), asked, deep, quiet);
        }
        return status;
    }

    private static int rights(Call call, String name, String path, String asked, boolean deep, boolean quiet) throws IOException {
        call.check();
        int status = 0;
        Facts facts = call.disk().facts(path, true);
        try {
            if (facts == null) {
                throw new NoSuchFileException(name);
            }
            if (kept(call.disk(), path) != null) {
                throw new AccessDeniedException(name);
            }
            mode(call.disk().must(path), asked);
            if (deep && facts.folder()) {
                for (Map.Entry<String, Facts> one : call.disk().entries(path).entrySet()) {
                    if (one.getValue().kind() != 'l') {
                        status |= rights(call, name + "/" + one.getKey(), path + "/" + one.getKey(), asked, true, quiet);
                    }
                }
            }
        } catch (IOException e) {
            if (!quiet) {
                call.complain((facts == null ? "cannot access '" : "changing permissions of '") + name + "': " + Disk.why(e));
            }
            return 1;
        }
        return status;
    }

    /** Gives a file the rights asked. Windows knows two of them: a file that is only to be read, and one that nobody else may open. */
    static void mode(Path file, String asked) throws IOException {
        Facts facts = Facts.of(file);
        int mode = Rights.of(asked, facts.mode(), facts.folder());
        if (!WINDOWS) {
            Files.setAttribute(file, "unix:mode", mode & 07777);
            return;
        }
        if (facts.folder()) {
            return;
        }
        DosFileAttributeView view = Files.getFileAttributeView(file, DosFileAttributeView.class);
        view.setReadOnly(false);
        if ((mode & 077) == 0 && asked.matches("0?[0-7]00")) {
            alone(file);
        }
        if ((mode & 0200) == 0) {
            view.setReadOnly(true);
        }
    }

    private static void alone(Path file) throws IOException {
        AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
        if (view == null) {
            return;
        }
        List<AclEntry> kept = new ArrayList<>();
        var people = file.getFileSystem().getUserPrincipalLookupService();
        kept.add(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(view.getOwner())
                .setPermissions(EnumSet.allOf(AclEntryPermission.class)).build());
        kept.add(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(people.lookupPrincipalByName(System.getProperty("user.name")))
                .setPermissions(EnumSet.allOf(AclEntryPermission.class)).build());
        for (AclEntry one : view.getAcl()) {
            String name = one.principal().getName().toUpperCase(Locale.ROOT);
            if (name.endsWith("\\SYSTEM") || name.endsWith("\\SYSTÈME")) {
                kept.add(one);
            }
        }
        view.setAcl(kept);
    }

    static int chown(Call call) throws IOException {
        Options options = Options.of(call, "Rhfcv", "recursive>R", "no-dereference>h", "reference=", "from=", "silent>f", "quiet>f");
        List<String> rest = new ArrayList<>(options.rest());
        String like = options.get("reference");
        if (options.wrong() != null || rest.size() < (like == null ? 2 : 1)) {
            return call.fail(options.wrong() == null ? "missing operand" : options.wrong());
        }
        boolean group = call.name().equals("chgrp");
        if (WINDOWS) {
            // A new file belongs to who makes it: what is asked "like another one" is so already.
            return like != null || options.has("f") ? 0 : call.fail("changing ownership of '" + rest.get(1) + "': Operation not supported");
        }
        String asked = like == null ? rest.remove(0) : null;
        String owner = asked == null || group ? null : asked.replaceFirst("[:.].*$", "");
        String its = asked == null ? null : group ? asked : asked.matches("[^:.]*[:.].*") ? asked.replaceFirst("^[^:.]*[:.]", "") : null;
        Integer user = null;
        Integer wide = null;
        if (like != null) {
            Facts other = call.disk().facts(call.path(like), true);
            if (other == null) {
                return call.fail("failed to get attributes of '" + like + "': No such file or directory");
            }
            user = group ? null : other.user();
            wide = other.group();
        }
        int status = 0;
        for (String one : rest) {
            status |= own(call, one, call.path(one), owner, its, user, wide, options.has("R"));
        }
        return status;
    }

    private static int own(Call call, String name, String path, String owner, String group, Integer user, Integer wide, boolean deep) throws IOException {
        call.check();
        int status = 0;
        try {
            Path file = call.disk().must(path);
            var people = file.getFileSystem().getUserPrincipalLookupService();
            var view = Files.getFileAttributeView(file, java.nio.file.attribute.PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (owner != null && !owner.isEmpty()) {
                view.setOwner(people.lookupPrincipalByName(Bytes.out(owner)));
            }
            if (group != null && !group.isEmpty()) {
                view.setGroup(people.lookupPrincipalByGroupName(Bytes.out(group)));
            }
            if (user != null) {
                Files.setAttribute(file, "unix:uid", user, LinkOption.NOFOLLOW_LINKS);
            }
            if (wide != null) {
                Files.setAttribute(file, "unix:gid", wide, LinkOption.NOFOLLOW_LINKS);
            }
            Facts facts = call.disk().facts(path, false);
            if (deep && facts != null && facts.folder()) {
                for (String one : call.disk().entries(path).keySet()) {
                    status |= own(call, name + "/" + one, path + "/" + one, owner, group, user, wide, true);
                }
            }
            return status;
        } catch (java.nio.file.attribute.UserPrincipalNotFoundException e) {
            return call.fail("invalid user: '" + e.getName() + "'");
        } catch (IOException e) {
            return call.fail("changing ownership of '" + name + "': " + (e instanceof NoSuchFileException ? Disk.why(e) : "Operation not permitted"));
        }
    }
}
