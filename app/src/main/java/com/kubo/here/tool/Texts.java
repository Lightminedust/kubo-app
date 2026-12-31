package com.kubo.here.tool;

import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Disk;
import com.kubo.here.sh.Facts;
import com.kubo.here.sh.Format;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;

/** The small commands that work on text. */
final class Texts {

    private static final int BLOCK = 32 * 1024;

    private Texts() {
    }

    /** What is done of each file given. */
    @FunctionalInterface
    private interface Work {
        void on(String name, InputStream in) throws IOException, InterruptedException;
    }

    /** @return 1 when one of the files could not be read: it was told */
    private static int each(Call call, List<String> names, Work work) throws IOException, InterruptedException {
        int status = 0;
        for (String name : names.isEmpty() ? List.of("-") : names) {
            call.check();
            InputStream in;
            try {
                in = call.open(name);
            } catch (IOException e) {
                call.complain(name + ": " + Disk.why(e));
                status = 1;
                continue;
            }
            try {
                work.on(name, in);
            } finally {
                if (!name.equals("-")) {
                    in.close();
                }
            }
        }
        return status;
    }

    /** As cat, head and tail say it. */
    private static int each(Call call, List<String> names, String verb, Work work) throws IOException, InterruptedException {
        int status = 0;
        for (String name : names.isEmpty() ? List.of("-") : names) {
            call.check();
            Facts facts = name.equals("-") ? null : call.disk().facts(call.path(name), true);
            try {
                if (facts != null && facts.folder()) {
                    call.complain((verb.isEmpty() ? "" : "error reading '") + name + (verb.isEmpty() ? "" : "'") + ": Is a directory");
                    status = 1;
                    continue;
                }
                InputStream in = call.open(name);
                try {
                    work.on(name, in);
                } finally {
                    if (!name.equals("-")) {
                        in.close();
                    }
                }
            } catch (java.nio.file.FileSystemException e) {
                call.complain((verb.isEmpty() ? name : "cannot open '" + name + "' for reading") + ": " + Disk.why(e));
                status = 1;
            }
        }
        return status;
    }

    static int cat(Call call) throws IOException, InterruptedException {
        Options options = Options.of(call, "nbsuvAeETt");
        if (options.wrong() != null) {
            return call.fail(options.wrong());
        }
        if (!options.has("n")) {
            return each(call, options.rest(), "", (name, in) -> {
                byte[] block = new byte[BLOCK];
                int many;
                while ((many = in.read(block)) >= 0) {
                    call.out().write(block, 0, many);
                    if (in.available() == 0) {
                        call.out().flush();
                    }
                }
            });
        }
        long[] number = new long[1];
        return each(call, options.rest(), "", (name, in) -> {
            Lines lines = new Lines(in, '\n');
            String line;
            while ((line = lines.next()) != null) {
                call.say(Format.whole(new Format.Spec("", 6, -1, 'd'), ++number[0]) + "\t" + line + (lines.ended() ? "\n" : ""));
            }
        });
    }

    /** {@code 10}, {@code 10K}, {@code 10M}. */
    static long size(String text) {
        String said = text.startsWith("+") || text.startsWith("-") ? text.substring(1) : text;
        int end = 0;
        while (end < said.length() && Character.isDigit(said.charAt(end))) {
            end++;
        }
        long many = end == 0 ? 1 : Long.parseLong(said.substring(0, end));
        String unit = said.substring(end).toUpperCase(java.util.Locale.ROOT);
        long thousand = unit.endsWith("B") && unit.length() == 2 ? 1000 : 1024;
        return switch (unit.isEmpty() ? ' ' : unit.charAt(0)) {
            case 'B' -> many * 512;
            case 'K' -> many * thousand;
            case 'M' -> many * thousand * thousand;
            case 'G' -> many * thousand * thousand * thousand;
            case 'T' -> many * thousand * thousand * thousand * thousand;
            default -> many;
        };
    }

    /** {@code -5} is an old way to say {@code -n 5}. */
    private static List<String> old(List<String> args) {
        List<String> out = new ArrayList<>();
        for (String one : args) {
            if (one.matches("-[0-9]+") && (out.isEmpty() || !out.get(out.size() - 1).matches("-[ncs]"))) {
                out.add("-n");
                out.add(one.substring(1));
            } else {
                out.add(one);
            }
        }
        return out;
    }

    static int head(Call call) throws IOException, InterruptedException {
        Options options = Options.of(call.with(old(call.args())), "n:c:qvz", "lines>n", "bytes>c", "quiet>q", "verbose>v", "zero-terminated>z");
        if (options.wrong() != null) {
            return call.fail(options.wrong());
        }
        String asked = options.has("c") ? options.get("c") : options.get("n") == null ? "10" : options.get("n");
        boolean bytes = options.has("c");
        boolean but = asked.startsWith("-");
        long many = size(asked);
        char end = options.has("z") ? '\0' : '\n';
        boolean names = options.has("v") || options.rest().size() > 1 && !options.has("q");
        boolean[] later = new boolean[1];
        return each(call, options.rest(), "head", (name, in) -> {
            if (names) {
                call.say((later[0] ? "\n" : "") + "==> " + (name.equals("-") ? "standard input" : name) + " <==\n");
                later[0] = true;
            }
            if (bytes) {
                long left = many;
                if (but) {
                    byte[] all = in.readAllBytes();
                    call.out().write(all, 0, (int) Math.max(0, all.length - left));
                    return;
                }
                byte[] block = new byte[BLOCK];
                int read;
                while (left > 0 && (read = in.read(block, 0, (int) Math.min(block.length, left))) >= 0) {
                    call.out().write(block, 0, read);
                    left -= read;
                }
                return;
            }
            if (but) {
                ArrayDeque<String> kept = new ArrayDeque<>();
                Lines lines = new Lines(in, end);
                String line;
                while ((line = lines.next()) != null) {
                    kept.addLast(line);
                    if (kept.size() > many) {
                        call.say(kept.removeFirst() + end);
                    }
                }
                return;
            }
            Lines lines = new Lines(in, end);
            String line;
            for (long i = 0; i < many && (line = lines.next()) != null; i++) {
                call.say(line + (lines.ended() ? String.valueOf(end) : ""));
            }
        });
    }

    static int tail(Call call) throws IOException, InterruptedException {
        List<String> args = new ArrayList<>(old(call.args()));
        if (!args.isEmpty() && args.get(0).matches("\\+[0-9]+")) {
            args.set(0, "-n" + args.get(0));
        }
        Options options = Options.of(call.with(args), "n:c:qvzfFs:", "lines>n", "bytes>c", "quiet>q", "verbose>v", "follow=?", "retry", "pid=",
                "sleep-interval>s", "zero-terminated>z");
        if (options.wrong() != null) {
            return call.fail(options.wrong());
        }
        String asked = options.has("c") ? options.get("c") : options.get("n") == null ? "10" : options.get("n");
        boolean bytes = options.has("c");
        boolean from = asked.startsWith("+");
        long many = size(asked);
        char end = options.has("z") ? '\0' : '\n';
        List<String> names = options.rest();
        boolean told = options.has("v") || names.size() > 1 && !options.has("q");
        boolean[] later = new boolean[1];
        java.util.Map<String, Long> ends = new java.util.LinkedHashMap<>();
        boolean follows = options.has("f") || options.has("F") || options.has("follow");
        int status = each(call, names, "tail", (name, in) -> {
            if (told) {
                call.say((later[0] ? "\n" : "") + "==> " + (name.equals("-") ? "standard input" : name) + " <==\n");
                later[0] = true;
            }
            Path real = name.equals("-") ? null : call.disk().at(call.path(name));
            if (real != null && Files.isRegularFile(real)) {
                ends.put(name, last(call, real, many, bytes, from, end));
            } else {
                last(call, in, many, bytes, from, end);
            }
        });
        if (!follows || names.isEmpty()) {
            return status;
        }
        if (options.has("F") || options.has("retry")) {
            for (String name : names) {
                ends.putIfAbsent(name, 0L);
            }
        }
        follow(call, ends, options.get("s") == null ? 0.5 : Double.parseDouble(options.get("s")), told, options.get("pid"));
        return status;
    }

    /** The end of what is read. */
    private static void last(Call call, InputStream in, long many, boolean bytes, boolean from, char end) throws IOException {
        if (bytes && from) {
            in.skipNBytes(0);
            long left = many - 1;
            while (left > 0 && in.read() >= 0) {
                left--;
            }
            in.transferTo(call.out());
            return;
        }
        if (bytes) {
            byte[] all = in.readAllBytes();
            int start = (int) Math.max(0, all.length - many);
            call.out().write(all, start, all.length - start);
            return;
        }
        Lines lines = new Lines(in, end);
        ArrayDeque<String> kept = new ArrayDeque<>();
        String line;
        long number = 0;
        while ((line = lines.next()) != null) {
            String said = line + (lines.ended() ? String.valueOf(end) : "");
            if (from) {
                if (++number >= many) {
                    call.say(said);
                }
                continue;
            }
            kept.addLast(said);
            if (kept.size() > many) {
                kept.removeFirst();
            }
        }
        for (String said : kept) {
            call.say(said);
        }
    }

    /** The end of a file, found from its end: a journal of a gigabyte is not read for its last lines. */
    private static long last(Call call, Path file, long many, boolean bytes, boolean from, char end) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            long size = channel.size();
            long start;
            if (from) {
                start = bytes ? Math.min(size, many - 1) : skipped(channel, many - 1, end);
            } else if (bytes) {
                start = Math.max(0, size - many);
            } else {
                start = back(channel, size, many, end);
            }
            return copy(call, channel, start, size);
        }
    }

    private static long skipped(FileChannel channel, long lines, char end) throws IOException {
        long at = 0;
        long left = lines;
        ByteBuffer block = ByteBuffer.allocate(BLOCK);
        while (left > 0) {
            block.clear();
            int read = channel.read(block, at);
            if (read < 0) {
                return at;
            }
            for (int i = 0; i < read; i++) {
                if (block.get(i) == (byte) end && --left == 0) {
                    return at + i + 1;
                }
            }
            at += read;
        }
        return at;
    }

    private static long back(FileChannel channel, long size, long lines, char end) throws IOException {
        if (lines == 0) {
            return size;
        }
        long left = lines;
        long to = size;
        ByteBuffer block = ByteBuffer.allocate(BLOCK);
        while (to > 0) {
            int many = (int) Math.min(BLOCK, to);
            block.clear().limit(many);
            long from = to - many;
            while (block.hasRemaining() && channel.read(block, from + block.position()) >= 0) {
                // Until all of it is there.
            }
            for (int i = block.position() - 1; i >= 0; i--) {
                // What ends the last line does not part it from another one.
                if (block.get(i) == (byte) end && from + i < size - 1 && --left == 0) {
                    return from + i + 1;
                }
            }
            to = from;
        }
        return 0;
    }

    private static long copy(Call call, FileChannel channel, long from, long to) throws IOException {
        ByteBuffer block = ByteBuffer.allocate(BLOCK);
        long at = from;
        while (at < to) {
            block.clear().limit((int) Math.min(BLOCK, to - at));
            int read = channel.read(block, at);
            if (read < 0) {
                break;
            }
            call.out().write(block.array(), 0, read);
            at += read;
        }
        return at;
    }

    private static void follow(Call call, java.util.Map<String, Long> ends, double every, boolean told, String pid)
            throws IOException, InterruptedException {
        call.out().flush();
        String last = null;
        while (true) {
            Thread.sleep(Math.max(50, (long) (every * 1000)));
            call.check();
            for (String name : ends.keySet()) {
                Path real = call.disk().at(call.path(name));
                if (real == null || !Files.isRegularFile(real)) {
                    continue;
                }
                try (FileChannel channel = FileChannel.open(real, StandardOpenOption.READ)) {
                    long size = channel.size();
                    long at = ends.get(name);
                    if (size < at) {
                        call.complain(name + ": file truncated");
                        at = 0;
                    }
                    if (size > at) {
                        if (told && !name.equals(last)) {
                            call.say("\n==> " + name + " <==\n");
                        }
                        last = name;
                        at = copy(call, channel, at, size);
                        call.out().flush();
                    }
                    ends.put(name, at);
                } catch (java.nio.file.FileSystemException busy) {
                    // It is looked at again a little later.
                }
            }
            if (pid != null && ProcessHandle.of(Long.parseLong(pid)).isEmpty()) {
                return;
            }
        }
    }

    static int tac(Call call) throws IOException, InterruptedException {
        return each(call, call.args(), (name, in) -> {
            List<String> all = new ArrayList<>();
            Lines lines = new Lines(in, '\n');
            String line;
            while ((line = lines.next()) != null) {
                all.add(line + (lines.ended() ? "\n" : ""));
            }
            for (int i = all.size() - 1; i >= 0; i--) {
                call.say(all.get(i));
            }
        });
    }

    /** What a list such as {@code 1,3-5,7-} holds, counted from 1; the last bit says that it goes on. */
    private static BitSet list(String said) {
        BitSet all = new BitSet();
        for (String one : said.split("[, ]")) {
            int dash = one.indexOf('-');
            int from = dash == 0 || one.isEmpty() ? 1 : Integer.parseInt(dash < 0 ? one : one.substring(0, dash));
            int to = dash < 0 ? from : dash == one.length() - 1 ? 1 << 20 : Integer.parseInt(one.substring(dash + 1));
            if (from < 1 || to < from) {
                throw new NumberFormatException(one);
            }
            all.set(from, to + 1);
        }
        return all;
    }

    static int cut(Call call) throws IOException, InterruptedException {
        Options options = Options.of(call, "d:f:c:b:snz", "delimiter>d", "fields>f", "characters>c", "bytes>b", "only-delimited>s",
                "output-delimiter=", "complement", "zero-terminated>z");
        String asked = options.get("f") != null ? options.get("f") : options.get("c") != null ? options.get("c") : options.get("b");
        if (options.wrong() != null || asked == null) {
            return call.fail(options.wrong() == null ? "you must specify a list of bytes, characters, or fields" : options.wrong());
        }
        BitSet kept;
        try {
            kept = list(asked);
        } catch (NumberFormatException e) {
            return call.fail("invalid field value '" + asked + "'");
        }
        if (options.has("complement")) {
            kept.flip(1, 1 << 20);
        }
        boolean fields = options.get("f") != null;
        char sign = options.get("d") == null || options.get("d").isEmpty() ? '\t' : options.get("d").charAt(0);
        String between = options.get("output-delimiter") == null ? String.valueOf(sign) : options.get("output-delimiter");
        char end = options.has("z") ? '\0' : '\n';
        return each(call, options.rest(), (name, in) -> {
            Lines lines = new Lines(in, end);
            String line;
            while ((line = lines.next()) != null) {
                if (!fields) {
                    StringBuilder said = new StringBuilder();
                    for (int i = kept.nextSetBit(0); i > 0 && i <= line.length(); i = kept.nextSetBit(i + 1)) {
                        said.append(line.charAt(i - 1));
                    }
                    call.say(said.append(end).toString());
                    continue;
                }
                if (line.indexOf(sign) < 0) {
                    if (!options.has("s")) {
                        call.say(line + end);
                    }
                    continue;
                }
                StringBuilder said = new StringBuilder();
                int from = 0;
                boolean first = true;
                for (int number = 1; from >= 0; number++) {
                    int to = line.indexOf(sign, from);
                    if (kept.get(number)) {
                        said.append(first ? "" : between).append(line, from, to < 0 ? line.length() : to);
                        first = false;
                    }
                    from = to < 0 ? -1 : to + 1;
                }
                call.say(said.append(end).toString());
            }
        });
    }

    /** The signs that a set of tr stands for, in order. */
    private static String set(String said) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < said.length()) {
            if (said.startsWith("[:", i) && said.indexOf(":]", i + 2) > 0) {
                int end = said.indexOf(":]", i + 2);
                java.util.regex.Pattern kind = Regex.of("[[:" + said.substring(i + 2, end) + ":]]", Regex.Kind.BASIC, false);
                for (char c = 0; c < 256; c++) {
                    if (kind.matcher(String.valueOf(c)).matches()) {
                        out.append(c);
                    }
                }
                i = end + 2;
                continue;
            }
            int[] next = new int[1];
            char low = sign(said, i, next);
            i = next[0];
            if (i + 1 < said.length() && said.charAt(i) == '-') {
                char high = sign(said, i + 1, next);
                i = next[0];
                for (int c = low; c <= high; c++) {
                    out.append((char) c);
                }
            } else {
                out.append(low);
            }
        }
        return out.toString();
    }

    private static char sign(String said, int at, int[] next) {
        char c = said.charAt(at);
        next[0] = at + 1;
        if (c != '\\' || at + 1 >= said.length()) {
            return c;
        }
        char then = said.charAt(at + 1);
        next[0] = at + 2;
        if (then >= '0' && then <= '7') {
            int value = 0;
            int i = at + 1;
            while (i < said.length() && i < at + 4 && said.charAt(i) >= '0' && said.charAt(i) <= '7') {
                value = value * 8 + said.charAt(i++) - '0';
            }
            next[0] = i;
            return (char) (value & 0xff);
        }
        return switch (then) {
            case 'n' -> '\n';
            case 't' -> '\t';
            case 'r' -> '\r';
            case 'a' -> '\u0007';
            case 'b' -> '\b';
            case 'f' -> '\f';
            case 'v' -> '\u000b';
            default -> then;
        };
    }

    static int tr(Call call) throws IOException {
        Options options = Options.of(call, "+cCdst", "complement>c", "delete>d", "squeeze-repeats>s", "truncate-set1>t");
        List<String> rest = options.rest();
        if (options.wrong() != null || rest.isEmpty()) {
            return call.fail(options.wrong() == null ? "missing operand" : options.wrong());
        }
        String from = set(rest.get(0));
        String to = rest.size() > 1 ? set(rest.get(1)) : "";
        boolean[] first = new boolean[256];
        for (char c : from.toCharArray()) {
            first[c & 0xff] = true;
        }
        if (options.has("c") || options.has("C")) {
            StringBuilder other = new StringBuilder();
            for (int c = 0; c < 256; c++) {
                first[c] = !first[c];
                if (first[c]) {
                    other.append((char) c);
                }
            }
            from = other.toString();
        }
        boolean deletes = options.has("d");
        int[] turned = new int[256];
        for (int c = 0; c < 256; c++) {
            turned[c] = c;
        }
        if (!deletes && !to.isEmpty()) {
            for (int i = 0; i < from.length(); i++) {
                turned[from.charAt(i) & 0xff] = to.charAt(Math.min(i, to.length() - 1)) & 0xff;
            }
        }
        boolean[] once = new boolean[256];
        if (options.has("s")) {
            for (char c : (to.isEmpty() ? from : to).toCharArray()) {
                once[c & 0xff] = true;
            }
        }
        InputStream in = call.in();
        byte[] block = new byte[BLOCK];
        byte[] said = new byte[BLOCK];
        int before = -1;
        int many;
        while ((many = in.read(block)) >= 0) {
            int size = 0;
            for (int i = 0; i < many; i++) {
                int c = block[i] & 0xff;
                if (deletes && first[c]) {
                    continue;
                }
                c = turned[c];
                if (once[c] && c == before) {
                    continue;
                }
                before = c;
                said[size++] = (byte) c;
            }
            call.out().write(said, 0, size);
        }
        return 0;
    }

    static int wc(Call call) throws IOException, InterruptedException {
        Options options = Options.of(call, "lwcmL", "lines>l", "words>w", "bytes>c", "chars>m", "max-line-length>L");
        if (options.wrong() != null) {
            return call.fail(options.wrong());
        }
        boolean all = !options.has("l") && !options.has("w") && !options.has("c") && !options.has("m") && !options.has("L");
        List<String> shown = new ArrayList<>();
        for (String one : new String[]{"l", "w", "m", "c", "L"}) {
            if (options.has(one) || all && "lwc".contains(one)) {
                shown.add(one);
            }
        }
        List<long[]> rows = new ArrayList<>();
        List<String> names = new ArrayList<>();
        int status = each(call, options.rest(), (name, in) -> {
            long[] row = new long[5];
            byte[] block = new byte[BLOCK];
            boolean word = false;
            long line = 0;
            int many;
            while ((many = in.read(block)) >= 0) {
                row[3] += many;
                for (int i = 0; i < many; i++) {
                    int c = block[i];
                    if (c == '\n') {
                        row[0]++;
                        row[4] = Math.max(row[4], line);
                        line = 0;
                    } else {
                        line++;
                    }
                    boolean blank = c == ' ' || c >= '\t' && c <= '\r';
                    row[1] += !blank && !word ? 1 : 0;
                    word = !blank;
                    row[2] += (c & 0xc0) != 0x80 ? 1 : 0;
                }
            }
            row[4] = Math.max(row[4], line);
            rows.add(row);
            names.add(name);
        });
        if (rows.size() > 1) {
            long[] sum = new long[5];
            for (long[] row : rows) {
                for (int i = 0; i < 5; i++) {
                    sum[i] = i == 4 ? Math.max(sum[i], row[i]) : sum[i] + row[i];
                }
            }
            rows.add(sum);
            names.add("total");
        }
        boolean said = !options.rest().isEmpty();
        long most = 0;
        for (long[] row : rows) {
            most = Math.max(most, row[3]);
        }
        int width = shown.size() == 1 && rows.size() == 1 ? 1 : said ? String.valueOf(most).length() : 7;
        for (int i = 0; i < rows.size(); i++) {
            StringBuilder line = new StringBuilder();
            for (String one : shown) {
                String number = String.valueOf(rows.get(i)["lwmcL".indexOf(one)]);
                line.append(line.isEmpty() ? "" : " ").append(" ".repeat(Math.max(0, width - number.length()))).append(number);
            }
            call.line(line + (said ? " " + names.get(i) : ""));
        }
        return status;
    }

    static int tee(Call call) throws IOException {
        Options options = Options.of(call, "aip", "append>a", "ignore-interrupts>i");
        List<OutputStream> files = new ArrayList<>();
        int status = 0;
        for (String name : options.rest()) {
            try {
                files.add(call.disk().write(call.path(name), options.has("a"), false));
            } catch (IOException e) {
                status = call.fail(name + ": " + Disk.why(e));
            }
        }
        try {
            byte[] block = new byte[BLOCK];
            int many;
            while ((many = call.in().read(block)) >= 0) {
                for (OutputStream file : files) {
                    file.write(block, 0, many);
                }
                call.out().write(block, 0, many);
                call.out().flush();
            }
        } finally {
            for (OutputStream file : files) {
                file.close();
            }
        }
        return status;
    }

    static int paste(Call call) throws IOException {
        Options options = Options.of(call, "sd:z", "serial>s", "delimiters>d");
        String signs = options.get("d") == null ? "\t" : AwkReader.escapes(options.get("d").replace("\\0", ""));
        List<Lines> all = new ArrayList<>();
        List<InputStream> open = new ArrayList<>();
        // Named twice, what it reads gives a line to each in turn.
        Lines read = null;
        for (String name : options.rest().isEmpty() ? List.of("-") : options.rest()) {
            try {
                if (name.equals("-")) {
                    read = read == null ? new Lines(call.in(), '\n') : read;
                    all.add(read);
                    continue;
                }
                InputStream in = call.open(name);
                open.add(in);
                all.add(new Lines(in, '\n'));
            } catch (IOException e) {
                return call.fail(name + ": " + Disk.why(e));
            }
        }
        if (options.has("s")) {
            for (Lines lines : all) {
                StringBuilder said = new StringBuilder();
                String line;
                for (int i = 0; (line = lines.next()) != null; i++) {
                    said.append(i > 0 && !signs.isEmpty() ? String.valueOf(signs.charAt((i - 1) % signs.length())) : "").append(line);
                }
                call.line(said.toString());
            }
        } else {
            while (true) {
                StringBuilder said = new StringBuilder();
                boolean any = false;
                for (int i = 0; i < all.size(); i++) {
                    String line = all.get(i).next();
                    any |= line != null;
                    said.append(i > 0 && !signs.isEmpty() ? String.valueOf(signs.charAt((i - 1) % signs.length())) : "").append(line == null ? "" : line);
                }
                if (!any) {
                    break;
                }
                call.line(said.toString());
            }
        }
        for (InputStream in : open) {
            in.close();
        }
        return 0;
    }

    static int uniq(Call call) throws IOException {
        Options options = Options.of(call, "cduif:s:w:z", "count>c", "repeated>d", "unique>u", "ignore-case>i");
        InputStream in = options.rest().isEmpty() ? call.in() : call.open(options.rest().get(0));
        Lines lines = new Lines(in, options.has("z") ? '\0' : '\n');
        String before = null;
        long many = 0;
        while (true) {
            String line = lines.next();
            if (line != null && before != null && (options.has("i") ? line.equalsIgnoreCase(before) : line.equals(before))) {
                many++;
                continue;
            }
            if (before != null && !(options.has("d") && many < 2) && !(options.has("u") && many > 1)) {
                call.say((options.has("c") ? Format.whole(new Format.Spec("", 7, -1, 'd'), many) + " " : "") + before + (options.has("z") ? '\0' : '\n'));
            }
            if (line == null) {
                return 0;
            }
            before = line;
            many = 1;
        }
    }

    /** One of the keys of sort. */
    private record Key(int from, int fromSign, int to, int toSign, String how) {
    }

    static int sort(Call call) throws IOException, InterruptedException {
        Options options = Options.of(call, "nrufhVgbdiMszck:t:o:S:T:", "numeric-sort>n", "reverse>r", "unique>u", "ignore-case>f", "human-numeric-sort>h",
                "version-sort>V", "key>k", "field-separator>t", "output>o", "stable>s", "zero-terminated>z", "general-numeric-sort>g", "check>c",
                "ignore-leading-blanks>b", "parallel=");
        if (options.wrong() != null) {
            call.complain(options.wrong());
            return 2;
        }
        StringBuilder global = new StringBuilder();
        for (char c : "nfhVgbrdM".toCharArray()) {
            global.append(options.has(String.valueOf(c)) ? String.valueOf(c) : "");
        }
        List<Key> keys = new ArrayList<>();
        for (String one : options.all("k")) {
            keys.add(key(one, global.toString()));
        }
        String sign = options.get("t") == null ? null : AwkReader.escapes(options.get("t"));
        char end = options.has("z") ? '\0' : '\n';
        List<String> all = new ArrayList<>();
        int status = each(call, options.rest(), (name, in) -> {
            Lines lines = new Lines(in, end);
            String line;
            while ((line = lines.next()) != null) {
                all.add(line);
            }
        });
        Comparator<String> asked = (a, b) -> {
            if (keys.isEmpty()) {
                int by = compare(a, b, global.toString());
                return global.indexOf("r") >= 0 ? -by : by;
            }
            for (Key key : keys) {
                int by = compare(part(a, key, sign), part(b, key, sign), key.how());
                if (by != 0) {
                    return key.how().indexOf('r') >= 0 ? -by : by;
                }
            }
            return 0;
        };
        // Lines that are alike for what is asked are told apart by all they say.
        Comparator<String> order = options.has("u") || options.has("s") ? asked
                : asked.thenComparing(options.has("r") ? Comparator.reverseOrder() : Comparator.naturalOrder());
        if (options.has("c")) {
            for (int i = 1; i < all.size(); i++) {
                if (order.compare(all.get(i - 1), all.get(i)) > 0) {
                    return call.fail("-:" + (i + 1) + ": disorder: " + all.get(i));
                }
            }
            return 0;
        }
        try {
            all.sort(order);
        } catch (IllegalArgumentException odd) {
            all.sort(Comparator.naturalOrder());
        }
        StringBuilder said = new StringBuilder();
        String before = null;
        for (String line : all) {
            if (!options.has("u") || before == null || asked.compare(before, line) != 0) {
                said.append(line).append(end);
                before = line;
                if (said.length() > BLOCK && options.get("o") == null) {
                    call.say(said.toString());
                    said.setLength(0);
                }
            }
        }
        if (options.get("o") != null) {
            try (OutputStream out = call.disk().write(call.path(options.get("o")), false, false)) {
                out.write(Bytes.raw(said.toString()));
            }
        } else {
            call.say(said.toString());
        }
        return status == 0 ? 0 : 2;
    }

    private static Key key(String said, String global) {
        java.util.regex.Matcher parts = java.util.regex.Pattern.compile("(\\d+)(?:\\.(\\d+))?([a-zA-Z]*)(?:,(\\d+)(?:\\.(\\d+))?([a-zA-Z]*))?").matcher(said);
        if (!parts.matches()) {
            throw new Regex.Odd("invalid number at field start: invalid count at start of '" + said + "'");
        }
        String how = parts.group(3) + (parts.group(6) == null ? "" : parts.group(6));
        return new Key(Integer.parseInt(parts.group(1)), parts.group(2) == null ? 1 : Integer.parseInt(parts.group(2)),
                parts.group(4) == null ? 0 : Integer.parseInt(parts.group(4)), parts.group(5) == null ? 0 : Integer.parseInt(parts.group(5)),
                how.isEmpty() ? global : how);
    }

    /** What a key takes of a line. */
    private static String part(String line, Key key, String sign) {
        int start = field(line, key.from(), sign, false);
        if (key.how().indexOf('b') >= 0 || key.fromSign() > 1 && sign == null) {
            while (start < line.length() && (line.charAt(start) == ' ' || line.charAt(start) == '\t')) {
                start++;
            }
        }
        start = Math.min(line.length(), start + key.fromSign() - 1);
        int end = key.to() == 0 ? line.length() : key.toSign() == 0 ? field(line, key.to(), sign, true)
                : Math.min(line.length(), field(line, key.to(), sign, false) + key.toSign());
        return end <= start ? "" : line.substring(start, end);
    }

    private static int field(String line, int number, String sign, boolean end) {
        int at = 0;
        int n = line.length();
        for (int i = 1; ; i++) {
            int to = at;
            if (sign == null) {
                while (to < n && (line.charAt(to) == ' ' || line.charAt(to) == '\t')) {
                    to++;
                }
                while (to < n && line.charAt(to) != ' ' && line.charAt(to) != '\t') {
                    to++;
                }
            } else {
                to = line.indexOf(sign.charAt(0), at);
                to = to < 0 ? n : to;
            }
            if (i == number) {
                return end ? to : at;
            }
            if (to >= n) {
                return n;
            }
            at = sign == null ? to : to + 1;
        }
    }

    private static int compare(String a, String b, String how) {
        for (char c : how.toCharArray()) {
            switch (c) {
                case 'n':
                    return number(a).compareTo(number(b));
                case 'g':
                    return Double.compare(Format.number(a), Format.number(b));
                case 'h':
                    return Double.compare(human(a), human(b));
                case 'V':
                    return version(a, b);
                case 'M':
                    return Integer.compare(month(a), month(b));
                default:
            }
        }
        String first = how.indexOf('b') >= 0 ? a.stripLeading() : a;
        String second = how.indexOf('b') >= 0 ? b.stripLeading() : b;
        return how.indexOf('f') >= 0 ? first.toUpperCase(java.util.Locale.ROOT).compareTo(second.toUpperCase(java.util.Locale.ROOT)) : first.compareTo(second);
    }

    private static int month(String text) {
        String said = text.strip().toUpperCase(java.util.Locale.ROOT);
        return said.length() < 3 ? 0 : ("JANFEBMARAPRMAYJUNJULAUGSEPOCTNOVDEC".indexOf(said.substring(0, 3)) + 3) / 3;
    }

    private static java.math.BigDecimal number(String text) {
        int from = 0;
        while (from < text.length() && (text.charAt(from) == ' ' || text.charAt(from) == '\t')) {
            from++;
        }
        int i = from;
        if (i < text.length() && text.charAt(i) == '-') {
            i++;
        }
        int digits = i;
        while (i < text.length() && Character.isDigit(text.charAt(i))) {
            i++;
        }
        int many = i - digits;
        if (i < text.length() && text.charAt(i) == '.') {
            i++;
            while (i < text.length() && Character.isDigit(text.charAt(i))) {
                i++;
                many++;
            }
        }
        return many == 0 ? java.math.BigDecimal.ZERO : new java.math.BigDecimal(text.substring(from, i).replaceFirst("\\.$", ""));
    }

    private static double human(String text) {
        String said = text.strip();
        int end = 0;
        while (end < said.length() && "+-.0123456789".indexOf(said.charAt(end)) >= 0) {
            end++;
        }
        double value = Format.number(said.substring(0, end));
        int unit = end < said.length() ? " KMGTPEZY".indexOf(Character.toUpperCase(said.charAt(end))) : 0;
        return value * Math.pow(1024, Math.max(0, unit));
    }

    /** Numbers in a text count as numbers. */
    static int version(String a, String b) {
        int i = 0;
        int j = 0;
        while (i < a.length() && j < b.length()) {
            if (Character.isDigit(a.charAt(i)) && Character.isDigit(b.charAt(j))) {
                int from = i;
                int start = j;
                while (i < a.length() && Character.isDigit(a.charAt(i))) {
                    i++;
                }
                while (j < b.length() && Character.isDigit(b.charAt(j))) {
                    j++;
                }
                int by = new java.math.BigInteger(a.substring(from, i)).compareTo(new java.math.BigInteger(b.substring(start, j)));
                if (by != 0) {
                    return by;
                }
                continue;
            }
            if (a.charAt(i) != b.charAt(j)) {
                return rank(a.charAt(i)) - rank(b.charAt(j));
            }
            i++;
            j++;
        }
        if (i < a.length() || j < b.length()) {
            char left = i < a.length() ? a.charAt(i) : b.charAt(j);
            int by = left == '~' ? -1 : 1;
            return i < a.length() ? by : -by;
        }
        return a.compareTo(b);
    }

    private static int rank(char c) {
        return c == '~' ? -1 : Character.isLetter(c) ? c : Character.isDigit(c) ? 0 : c + 256;
    }

    static int base64(Call call) throws IOException {
        Options options = Options.of(call, "diw:", "decode>d", "ignore-garbage>i", "wrap>w");
        byte[] all = call.all(options.rest().isEmpty() ? "-" : options.rest().get(0));
        if (options.has("d")) {
            String said = Bytes.of(all).replaceAll("[\r\n]", "");
            String clean = options.has("i") ? said.replaceAll("[^A-Za-z0-9+/=]", "") : said;
            try {
                call.out().write(Base64.getDecoder().decode(clean));
                return 0;
            } catch (IllegalArgumentException odd) {
                return call.fail("invalid input");
            }
        }
        String said = Base64.getEncoder().encodeToString(all);
        int width = options.get("w") == null ? 76 : Integer.parseInt(options.get("w"));
        if (width == 0) {
            call.say(said);
            return 0;
        }
        for (int i = 0; i < said.length(); i += width) {
            call.line(said.substring(i, Math.min(said.length(), i + width)));
        }
        return 0;
    }

    static int hash(Call call) throws IOException, InterruptedException {
        String kind = switch (call.name()) {
            case "md5sum" -> "MD5";
            case "sha1sum" -> "SHA-1";
            case "sha224sum" -> "SHA-224";
            case "sha384sum" -> "SHA-384";
            case "sha512sum" -> "SHA-512";
            default -> "SHA-256";
        };
        Options options = Options.of(call, "bctwz", "binary>b", "check>c", "text>t", "status", "quiet", "warn>w", "zero>z");
        if (options.wrong() != null) {
            return call.fail(options.wrong());
        }
        if (options.has("c")) {
            int[] bad = new int[1];
            int status = each(call, options.rest(), (name, in) -> {
                Lines lines = new Lines(in, '\n');
                String line;
                while ((line = lines.next()) != null) {
                    int blank = line.indexOf(' ');
                    if (blank < 0 || line.length() < blank + 3) {
                        continue;
                    }
                    String file = line.substring(blank + 2);
                    boolean same;
                    try (InputStream held = call.open(file)) {
                        same = digest(kind, held).equalsIgnoreCase(line.substring(0, blank));
                    } catch (IOException e) {
                        call.complain(file + ": " + Disk.why(e));
                        same = false;
                    }
                    bad[0] += same ? 0 : 1;
                    if (!options.has("status") && !(same && options.has("quiet"))) {
                        call.line(file + ": " + (same ? "OK" : "FAILED"));
                    }
                }
            });
            return bad[0] > 0 ? 1 : status;
        }
        return each(call, options.rest(), (name, in) -> call.say(digest(kind, in) + (options.has("b") ? " *" : "  ") + name
                + (options.has("z") ? '\0' : '\n')));
    }

    private static String digest(String kind, InputStream in) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance(kind);
            byte[] block = new byte[64 * 1024];
            int many;
            while ((many = in.read(block)) >= 0) {
                digest.update(block, 0, many);
            }
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException never) {
            throw new IllegalStateException(never);
        }
    }

    static int cksum(Call call) throws IOException, InterruptedException {
        int[] table = new int[256];
        for (int i = 0; i < 256; i++) {
            int value = i << 24;
            for (int bit = 0; bit < 8; bit++) {
                value = value < 0 ? value << 1 ^ 0x04c11db7 : value << 1;
            }
            table[i] = value;
        }
        return each(call, call.args(), (name, in) -> {
            int crc = 0;
            long size = 0;
            byte[] block = new byte[BLOCK];
            int many;
            while ((many = in.read(block)) >= 0) {
                size += many;
                for (int i = 0; i < many; i++) {
                    crc = crc << 8 ^ table[(crc >>> 24 ^ block[i]) & 0xff];
                }
            }
            for (long left = size; left != 0; left >>>= 8) {
                crc = crc << 8 ^ table[(int) ((crc >>> 24 ^ left) & 0xff)];
            }
            call.line((~crc & 0xffffffffL) + " " + size + (name.equals("-") ? "" : " " + name));
        });
    }

    static int cmp(Call call) throws IOException {
        Options options = Options.of(call, "slbn:i:", "silent>s", "quiet>s");
        List<String> rest = options.rest();
        if (rest.isEmpty()) {
            call.complain("missing operand");
            return 2;
        }
        byte[] first;
        byte[] second;
        String name = rest.get(0);
        try {
            first = call.all(name);
            name = rest.size() > 1 ? rest.get(1) : "-";
            second = call.all(name);
        } catch (IOException e) {
            if (!options.has("s")) {
                call.complain(name + ": " + Disk.why(e));
            }
            return 2;
        }
        int at = java.util.Arrays.mismatch(first, second);
        if (at >= 0 && !options.has("s")) {
            if (at >= first.length || at >= second.length) {
                call.complain("EOF on " + rest.get(at >= first.length ? 0 : 1));
            } else {
                long line = 1;
                for (int i = 0; i < at; i++) {
                    line += first[i] == '\n' ? 1 : 0;
                }
                call.line(rest.get(0) + " " + name + " differ: byte " + (at + 1) + ", line " + line);
            }
        }
        return at < 0 ? 0 : 1;
    }

    static int od(Call call) throws IOException {
        Options options = Options.of(call, "A:N:j:t:vw::xcbod", "address-radix>A", "read-bytes>N", "skip-bytes>j", "format>t", "output-duplicates>v");
        byte[] all = call.all(options.rest().isEmpty() ? "-" : options.rest().get(0));
        int from = options.get("j") == null ? 0 : (int) Math.min(all.length, size(options.get("j")));
        int to = options.get("N") == null ? all.length : (int) Math.min(all.length, from + size(options.get("N")));
        String kind = options.has("c") ? "c" : options.get("t") == null ? "o1" : options.get("t");
        boolean named = !"n".equals(options.get("A"));
        int width = options.get("w") == null || options.get("w").isEmpty() ? 16 : Integer.parseInt(options.get("w"));
        for (int i = from; i < to; i += width) {
            StringBuilder line = new StringBuilder(named ? String.format("%07o", i) : "");
            for (int j = i; j < Math.min(to, i + width); j++) {
                int c = all[j] & 0xff;
                line.append(switch (kind.charAt(0)) {
                    case 'x' -> String.format(" %02x", c);
                    case 'u' -> String.format(" %3d", c);
                    case 'd' -> String.format(" %4d", (int) all[j]);
                    case 'c' -> String.format(" %3s", c == '\n' ? "\\n" : c == '\t' ? "\\t" : c == 0 ? "\\0" : c == '\r' ? "\\r"
                            : c >= ' ' && c < 0x7f ? String.valueOf((char) c) : String.format("%03o", c));
                    default -> String.format(" %03o", c);
                });
            }
            call.line(line.toString());
        }
        if (named) {
            call.line(String.format("%07o", to));
        }
        return 0;
    }

    static int seq(Call call) throws IOException {
        List<String> args = new ArrayList<>(call.args());
        String between = "\n";
        while (!args.isEmpty() && args.get(0).startsWith("-") && !args.get(0).matches("-[0-9.]+")) {
            String one = args.remove(0);
            if (one.startsWith("-s")) {
                between = one.length() > 2 ? one.substring(2) : args.remove(0);
            }
        }
        if (args.isEmpty()) {
            return call.fail("missing operand");
        }
        java.math.BigDecimal first = args.size() > 1 ? new java.math.BigDecimal(args.get(0)) : java.math.BigDecimal.ONE;
        java.math.BigDecimal step = args.size() > 2 ? new java.math.BigDecimal(args.get(1)) : java.math.BigDecimal.ONE;
        java.math.BigDecimal last = new java.math.BigDecimal(args.get(args.size() - 1));
        if (step.signum() == 0) {
            return call.fail("invalid Zero increment value: '0'");
        }
        boolean any = false;
        for (java.math.BigDecimal one = first; step.signum() > 0 ? one.compareTo(last) <= 0 : one.compareTo(last) >= 0; one = one.add(step)) {
            call.check();
            call.say((any ? between : "") + one.toPlainString());
            any = true;
        }
        if (any) {
            call.say("\n");
        }
        return 0;
    }

    static int rev(Call call) throws IOException, InterruptedException {
        return each(call, call.args(), (name, in) -> {
            Lines lines = new Lines(in, '\n');
            String line;
            while ((line = lines.next()) != null) {
                call.line(Bytes.in(new StringBuilder(Bytes.out(line)).reverse().toString()));
            }
        });
    }

    /** Lines that are in one file, in the other, or in both; the two are in order. */
    static int comm(Call call) throws IOException {
        Options options = Options.of(call, "123");
        if (options.rest().size() < 2) {
            return call.fail("missing operand");
        }
        Lines first = new Lines(new ByteArrayInputStream(call.all(options.rest().get(0))), '\n');
        Lines second = new Lines(new ByteArrayInputStream(call.all(options.rest().get(1))), '\n');
        String tab2 = options.has("1") ? "" : "\t";
        String tab3 = tab2 + (options.has("2") ? "" : "\t");
        String a = first.next();
        String b = second.next();
        while (a != null || b != null) {
            int by = a == null ? 1 : b == null ? -1 : a.compareTo(b);
            if (by == 0) {
                if (!options.has("3")) {
                    call.line(tab3 + a);
                }
                a = first.next();
                b = second.next();
            } else if (by < 0) {
                if (!options.has("1")) {
                    call.line(a);
                }
                a = first.next();
            } else {
                if (!options.has("2")) {
                    call.line(tab2 + b);
                }
                b = second.next();
            }
        }
        return 0;
    }
}
