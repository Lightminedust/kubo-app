package com.kubo.connection;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The lines of an ssh config file as ssh cuts them: words, quotes and comments, and the files it includes in the place where it includes
 * them. What applies to which host is {@link SshConfig}'s to say.
 */
final class SshConfigFile {

    /** Past this the file is something else. */
    static final long LARGEST = 1_000_000;
    private static final int DEEPEST = 8;
    private static final int MOST = 400;

    /** One line that counts. */
    sealed interface Step permits Said, For, When, Also {
    }

    /** A setting: its keyword in lower case, its words, and the line after the keyword as it is written. */
    record Said(String key, List<String> words, String rest) implements Step {
        String first() {
            return words.isEmpty() ? "" : words.get(0);
        }
    }

    /** {@code Host}: what follows is for the names these patterns take. */
    record For(List<String> patterns) implements Step {
    }

    /** {@code Match}: what follows is for the servers that pass these tests. */
    record When(List<String> tests) implements Step {
    }

    /** {@code Include}: the lines of other files, one list each. */
    record Also(List<List<Step>> files) implements Step {
    }

    private final Path folder;
    private final Path home;
    private int read;

    private SshConfigFile(Path folder, Path home) {
        this.folder = folder;
        this.home = home;
    }

    /** @param home what ~ stands for in it */
    static List<Step> read(Path file, Path home) throws IOException {
        // An Include without a folder is looked for beside the first file, from whichever file it is written in.
        return new SshConfigFile(file.toAbsolutePath().getParent(), home).steps(file, 0);
    }

    private List<Step> steps(Path file, int depth) throws IOException {
        List<Step> all = new ArrayList<>();
        if (++read > MOST || Files.size(file) > LARGEST) {
            return all;
        }
        for (String raw : text(Files.readAllBytes(file)).split("\\R")) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int end = 0;
            while (end < line.length() && !Character.isWhitespace(line.charAt(end)) && line.charAt(end) != '=' && line.charAt(end) != '"') {
                end++;
            }
            String key = line.substring(0, end).toLowerCase(Locale.ROOT);
            String rest = line.substring(end).strip();
            if (rest.startsWith("=")) {
                rest = rest.substring(1).strip();
            }
            List<String> words = words(rest);
            switch (key) {
                case "host" -> all.add(new For(words));
                case "match" -> all.add(new When(words));
                case "include" -> {
                    List<List<Step>> files = new ArrayList<>();
                    for (String one : depth < DEEPEST ? words : List.<String>of()) {
                        for (Path found : named(one)) {
                            try {
                                files.add(steps(found, depth + 1));
                            } catch (IOException closed) {
                                // Not this account's to read: ssh goes on without it as well.
                            }
                        }
                    }
                    all.add(new Also(files));
                }
                default -> all.add(new Said(key, words, rest));
            }
        }
        return all;
    }

    /**
     * What is written, whichever way the editor saved it: PowerShell writes UTF-16, old editors the letters of their own country, and one
     * accent in a comment must not hide every server.
     */
    static String text(byte[] bytes) {
        if (starts(bytes, 0xEF, 0xBB, 0xBF)) {
            return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        }
        if (starts(bytes, 0xFF, 0xFE)) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
        }
        if (starts(bytes, 0xFE, 0xFF)) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
        }
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException older) {
            return new String(bytes, Charset.isSupported("windows-1252") ? Charset.forName("windows-1252") : StandardCharsets.ISO_8859_1);
        }
    }

    private static boolean starts(byte[] bytes, int... with) {
        if (bytes.length < with.length) {
            return false;
        }
        for (int i = 0; i < with.length; i++) {
            if ((bytes[i] & 0xFF) != with[i]) {
                return false;
            }
        }
        return true;
    }

    /** The words of a line: quotes hold spaces, a # that starts a word ends the line. */
    static List<String> words(String line) {
        List<String> all = new ArrayList<>();
        int i = 0;
        while (i < line.length()) {
            if (Character.isWhitespace(line.charAt(i))) {
                i++;
                continue;
            }
            if (line.charAt(i) == '#') {
                break;
            }
            StringBuilder word = new StringBuilder();
            char quote = 0;
            for (int from = i; i < line.length(); i++) {
                char c = line.charAt(i);
                char next = i + 1 < line.length() ? line.charAt(i + 1) : 0;
                // A path that starts with two of them is one of a network or a pipe: ssh wants four there, people write two.
                if (c == '\\' && (next == '"' || next == '\'' || next == '\\' && !word.isEmpty() || next == ' ' && quote == 0)) {
                    word.append(next);
                    i++;
                } else if (quote != 0 ? c == quote : c == '"' || c == '\'') {
                    quote = quote == 0 ? c : 0;
                } else if (quote == 0 && Character.isWhitespace(c)) {
                    break;
                } else {
                    word.append(c);
                    if (c == '\\' && next == '\\' && word.length() == 1) {
                        word.append(next);
                        i++;
                    }
                }
            }
            all.add(word.toString());
        }
        return all;
    }

    /** The files an Include names: * and ? stand for anything, in any part of the path. */
    private List<Path> named(String pattern) {
        try {
            String said = SshConfig.variables(pattern);
            String whole = (said.startsWith("~/") || said.startsWith("~\\") ? home + "/" + said.substring(2) : SshConfig.local(said, home))
                    .replace('\\', '/');
            // The folders before the first star are a path; from there on each part is looked for.
            List<String> parts = List.of(whole.split("/"));
            int plain = 0;
            while (plain < parts.size() && !parts.get(plain).contains("*") && !parts.get(plain).contains("?")) {
                plain++;
            }
            String base = String.join("/", parts.subList(0, plain));
            List<Path> found = List.of(folder.resolve(whole.startsWith("/") && base.isEmpty() ? "/" : base));
            for (String part : parts.subList(plain, parts.size())) {
                List<Path> deeper = new ArrayList<>();
                for (Path one : found) {
                    if (Files.isDirectory(one)) {
                        try (DirectoryStream<Path> inside = Files.newDirectoryStream(one)) {
                            for (Path its : inside) {
                                if (SshConfig.glob(part, its.getFileName().toString())
                                        && (part.startsWith(".") || !its.getFileName().toString().startsWith("."))) {
                                    deeper.add(its);
                                }
                            }
                        }
                    }
                }
                found = deeper;
            }
            return found.stream().filter(Files::isRegularFile).sorted().toList();
        } catch (IOException | InvalidPathException none) {
            return List.of();
        }
    }
}
