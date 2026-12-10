package com.kubo.conf;

import com.kubo.conf.ConfReading.Builder;
import com.kubo.conf.ConfReading.DoorKind;
import com.kubo.conf.ConfReading.Fix;
import com.kubo.conf.ConfReading.Kind;
import com.kubo.conf.ConfReading.Level;
import com.kubo.conf.ConfReading.LinkKind;
import com.kubo.conf.ConfReading.Sign;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An nginx file read the way nginx reads it: statements end at a semicolon, blocks open and close with braces;
 * then what each server answers, where each request goes, and the traps: a name served twice (nginx keeps the
 * first), headers a block no longer inherits once it adds its own, plain http left serving beside https.
 */
final class NginxRead {

    private NginxRead() {
    }

    /** A word as written, where it is. */
    record Word(String text, int start, int end, int line, boolean quoted) {
    }

    /** A statement: its words, and how it ends: ';', '{', '}', or 0 when the text ends first. */
    record Statement(List<Word> words, char end, int endLine) {
        int line() {
            return words.isEmpty() ? endLine : words.get(0).line();
        }

        String name() {
            return words.isEmpty() ? "" : words.get(0).text();
        }

        List<String> args() {
            List<String> out = new ArrayList<>();
            for (int k = 1; k < words.size(); k++) {
                out.add(words.get(k).text());
            }
            return out;
        }
    }

    /** A directive with the block it is in, -1 at the top of the file. */
    record Directive(String name, List<String> args, int line, int block) {
        String arg(int k) {
            return k < args.size() ? args.get(k) : "";
        }
    }

    /** A server's ports, as listened. */
    record Listen(String address, int port, boolean ssl, boolean fallback, int line, boolean socket) {
    }

    /** Statements of a text, as nginx cuts them; also read again for other files, from a dump. */
    static List<Statement> statements(String text) {
        List<Statement> out = new ArrayList<>();
        List<Word> words = new ArrayList<>();
        int n = text.length();
        int k = 0;
        int line = 1;
        while (k < n) {
            char c = text.charAt(k);
            if (c == '\n') {
                line++;
                k++;
                continue;
            }
            if (Character.isWhitespace(c)) {
                k++;
                continue;
            }
            if (c == '#') {
                k = ConfLexer.lineEnd(text, k);
                continue;
            }
            if (c == ';' || c == '{' || c == '}') {
                if (c == '}' && !words.isEmpty()) {
                    out.add(new Statement(List.copyOf(words), '\0', line));
                    words.clear();
                }
                out.add(new Statement(List.copyOf(words), c, line));
                words.clear();
                k++;
                continue;
            }
            if (c == '"' || c == '\'') {
                int end = ConfLexer.quoted(text, k);
                String inner = text.substring(k + 1, Math.max(k + 1, end - (end <= n && text.charAt(end - 1) == c ? 1 : 0)));
                words.add(new Word(inner, k, end, line, true));
                k = end;
                continue;
            }
            int start = k;
            while (k < n && !Character.isWhitespace(text.charAt(k)) && ";{}\"'".indexOf(text.charAt(k)) < 0) {
                k++;
            }
            words.add(new Word(text.substring(start, k), start, k, line, false));
        }
        if (!words.isEmpty()) {
            out.add(new Statement(List.copyOf(words), '\0', line));
        }
        return out;
    }

    /** Blocks whose lines are values, not directives: a word there that names a directive is only a word. */
    private static final Set<String> RAW = Set.of("map", "types", "geo", "split_clients", "match", "charset_map");

    private static final Pattern URL = Pattern.compile("^(https?|grpcs?)://([^/]+)(/.*)?$", Pattern.CASE_INSENSITIVE);

    static void read(Builder b) {
        Set<String> known = ConfWords.names(com.kubo.conf.ConfKind.NGINX);
        List<Directive> directives = new ArrayList<>();
        List<Integer> stack = new ArrayList<>();
        List<int[]> open = new ArrayList<>();
        Map<Integer, Integer> parents = new LinkedHashMap<>();
        for (Statement st : statements(b.text)) {
            boolean raw = !stack.isEmpty() && RAW.contains(b.blocks.get(stack.get(stack.size() - 1)).kind());
            List<Statement> parts = raw ? List.of(st) : split(st, known, b);
            for (Statement part : parts) {
                int top = stack.isEmpty() ? -1 : stack.get(stack.size() - 1);
                if (part.end() == '}' && part.words().isEmpty()) {
                    if (stack.isEmpty()) {
                        b.find(Kind.STRAY_CLOSE, Level.RISK, part.endLine(), "}");
                        continue;
                    }
                    int index = stack.remove(stack.size() - 1);
                    ConfReading.Block block = b.blocks.get(index);
                    b.blocks.set(index, new ConfReading.Block(block.kind(), block.label(), block.line(),
                            part.endLine(), block.depth()));
                    open.remove(open.size() - 1);
                    continue;
                }
                if (part.end() == '{') {
                    String label = String.join(" ", part.args());
                    b.blocks.add(new ConfReading.Block(part.name(), label, part.line(), part.line(), stack.size()));
                    int index = b.blocks.size() - 1;
                    parents.put(index, top);
                    stack.add(index);
                    open.add(new int[]{index, part.line()});
                    b.sign(part.line(), Sign.BLOCK);
                    continue;
                }
                if (part.words().isEmpty()) {
                    continue;
                }
                if (part.end() == '\0') {
                    int last = part.words().get(part.words().size() - 1).line();
                    b.find(Kind.NO_SEMICOLON, Level.RISK, last, part.name(),
                            new Fix("add ;", semicolonAt(last)));
                }
                directives.add(new Directive(part.name(), part.args(), part.line(), top));
            }
        }
        for (int[] still : open) {
            b.find(Kind.UNCLOSED, Level.RISK, still[1], b.blocks.get(still[0]).kind());
        }
        // A block left open reaches the end of the file.
        for (int k = 0; k < b.blocks.size(); k++) {
            ConfReading.Block block = b.blocks.get(k);
            if (block.end() == block.line() && stackHas(open, k)) {
                b.blocks.set(k, new ConfReading.Block(block.kind(), block.label(), block.line(), b.lines.length,
                        block.depth()));
            }
        }
        understand(b, directives, parents);
    }

    private static boolean stackHas(List<int[]> open, int index) {
        for (int[] one : open) {
            if (one[0] == index) {
                return true;
            }
        }
        return false;
    }

    /**
     * A statement that runs over a line where a known directive starts a line of its own lost its semicolon: it is
     * read as the two directives meant, and the first is said to lack its semicolon.
     */
    private static List<Statement> split(Statement st, Set<String> known, Builder b) {
        if (st.words().size() < 2 || st.end() == '{' && st.words().size() < 3) {
            return List.of(st);
        }
        List<Statement> out = new ArrayList<>();
        int from = 0;
        for (int k = 1; k < st.words().size(); k++) {
            Word word = st.words().get(k);
            Word before = st.words().get(k - 1);
            boolean startsLine = word.line() > before.line();
            if (startsLine && !word.quoted() && known.contains(word.text())) {
                out.add(new Statement(List.copyOf(st.words().subList(from, k)), '\0', before.line()));
                b.find(Kind.NO_SEMICOLON, Level.RISK, before.line(), st.words().get(from).text(),
                        new Fix("add ;", semicolonAt(before.line())));
                from = k;
            }
        }
        if (from == 0) {
            return List.of(st);
        }
        out.add(new Statement(List.copyOf(st.words().subList(from, st.words().size())), st.end(), st.endLine()));
        // The ones split off were already said to lack their semicolon.
        List<Statement> marked = new ArrayList<>();
        for (int k = 0; k < out.size(); k++) {
            Statement one = out.get(k);
            marked.add(k < out.size() - 1 ? new Statement(one.words(), ';', one.endLine()) : one);
        }
        return marked;
    }

    private static java.util.function.UnaryOperator<String> semicolonAt(int line) {
        return all -> {
            String[] parts = all.split("\n", -1);
            if (line < 1 || line > parts.length) {
                return all;
            }
            String raw = parts[line - 1];
            boolean cr = raw.endsWith("\r");
            String body = cr ? raw.substring(0, raw.length() - 1) : raw;
            int hash = commentStart(body);
            String code = hash < 0 ? body : body.substring(0, hash);
            String comment = hash < 0 ? "" : body.substring(hash);
            String trimmed = code.stripTrailing();
            String gap = code.substring(trimmed.length());
            parts[line - 1] = trimmed + ";" + (comment.isEmpty() ? "" : (gap.isEmpty() ? " " : gap) + comment)
                    + (cr ? "\r" : "");
            return String.join("\n", parts);
        };
    }

    private static int commentStart(String line) {
        char quote = 0;
        for (int k = 0; k < line.length(); k++) {
            char c = line.charAt(k);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '#') {
                return k;
            }
        }
        return -1;
    }

    // Meaning

    private static void understand(Builder b, List<Directive> all, Map<Integer, Integer> parents) {
        List<ConfReading.Block> blocks = b.blocks;
        Map<String, Integer> upstreams = new LinkedHashMap<>();
        for (int k = 0; k < blocks.size(); k++) {
            if (blocks.get(k).kind().equals("upstream")) {
                upstreams.put(blocks.get(k).label().strip(), k);
            }
        }
        Map<Integer, List<Listen>> listens = new LinkedHashMap<>();
        Map<Integer, List<String>> names = new LinkedHashMap<>();
        Map<Integer, Boolean> certs = new LinkedHashMap<>();
        boolean httpCert = false;
        Map<Integer, List<Directive>> byBlock = new LinkedHashMap<>();
        for (Directive d : all) {
            byBlock.computeIfAbsent(d.block(), key -> new ArrayList<>()).add(d);
        }

        for (Directive d : all) {
            int server = enclosing(blocks, parents, d.block(), "server");
            String name = d.name();
            switch (name) {
                case "listen" -> {
                    Listen listen = listen(d);
                    listens.computeIfAbsent(server, key -> new ArrayList<>()).add(listen);
                    b.say(d.line(), Sign.DOOR, (listen.socket() ? listen.address()
                            : (listen.address().isEmpty() ? "" : listen.address()) + ":" + listen.port())
                            + (listen.ssl() ? "  tls" : "") + (listen.fallback() ? "  default_server" : ""));
                }
                case "server_name" -> {
                    names.computeIfAbsent(server, key -> new ArrayList<>()).addAll(d.args());
                    b.say(d.line(), Sign.NAME, String.join(" ", d.args()));
                }
                case "proxy_pass", "fastcgi_pass", "uwsgi_pass", "scgi_pass", "grpc_pass", "memcached_pass" ->
                        forward(b, d, server, upstreams, all);
                case "root", "alias" -> {
                    String folder = d.arg(0);
                    b.link(LinkKind.FOLDER, folder, name, d.line(), server, "");
                    b.say(d.line(), Sign.FOLDER, folder);
                    b.verbs.add("serves files");
                }
                case "ssl_certificate" -> {
                    String cert = resolve(d.arg(0));
                    b.link(LinkKind.CERT, cert, "", d.line(), server, "");
                    b.say(d.line(), Sign.CERT, cert);
                    if (server >= 0) {
                        certs.put(server, true);
                    } else {
                        httpCert = true;
                    }
                }
                case "ssl_certificate_key" -> {
                    String key = resolve(d.arg(0));
                    b.link(LinkKind.KEY, key, "", d.line(), server, "");
                    b.say(d.line(), Sign.CERT, key);
                }
                case "ssl_trusted_certificate", "ssl_client_certificate", "ssl_dhparam" -> {
                    String file = resolve(d.arg(0));
                    b.link(LinkKind.CERT, file, name.replace("ssl_", ""), d.line(), server, "");
                    b.say(d.line(), Sign.CERT, file);
                }
                case "include" -> {
                    String file = resolve(d.arg(0));
                    b.link(LinkKind.INCLUDE, file, "", d.line(), server, "");
                    b.say(d.line(), Sign.INCLUDE, file);
                }
                case "auth_basic_user_file" -> {
                    String file = resolve(d.arg(0));
                    b.link(LinkKind.PATH, file, "passwords", d.line(), server, "");
                    b.say(d.line(), Sign.FILE, file);
                    b.verbs.add("asks a password");
                }
                case "access_log", "error_log" -> {
                    String file = d.arg(0);
                    if (file.startsWith("/") || !file.isEmpty() && !file.equals("off") && !file.startsWith("syslog:")
                            && !file.equals("stderr") && !file.startsWith("memory:")) {
                        b.link(LinkKind.LOG, resolve(file), name.equals("access_log") ? "access" : "errors",
                                d.line(), server, "");
                        b.say(d.line(), Sign.LOG, resolve(file));
                    }
                }
                case "return" -> {
                    String code = d.arg(0);
                    String target = d.args().size() > 1 ? d.arg(1) : code.matches("\\d+") ? "" : code;
                    if (code.matches("30[1278]|303") || !target.isEmpty() && !code.matches("\\d+")) {
                        b.link(LinkKind.REDIRECT, target, code.matches("\\d+") ? code : "302", d.line(), server, "");
                        b.say(d.line(), Sign.REDIRECT, (code.matches("\\d+") ? code + " " : "") + target);
                        b.verbs.add("redirects");
                    } else if (code.matches("4\\d\\d|444")) {
                        b.say(d.line(), Sign.DENY, code);
                        b.verbs.add("refuses");
                    }
                }
                case "rewrite" -> {
                    String flag = d.args().size() > 2 ? d.arg(2) : "";
                    if (flag.equals("permanent") || flag.equals("redirect") || d.arg(1).matches("https?://.*")) {
                        b.link(LinkKind.REDIRECT, d.arg(1), flag.equals("permanent") ? "301" : "302", d.line(),
                                server, "");
                        b.say(d.line(), Sign.REDIRECT, d.arg(1));
                        b.verbs.add("redirects");
                    }
                }
                case "deny" -> {
                    b.say(d.line(), Sign.DENY, d.arg(0));
                    if (d.arg(0).equals("all")) {
                        b.verbs.add("refuses");
                    }
                }
                case "limit_req", "limit_conn" -> {
                    b.say(d.line(), Sign.SETTING, String.join(" ", d.args()));
                    b.verbs.add("limits");
                }
                case "autoindex" -> {
                    if (d.arg(0).equals("on")) {
                        String line = b.line(d.line());
                        b.find(Kind.AUTOINDEX, Level.WARN, d.line(), "autoindex",
                                new Fix("off", ConfReading.replaceLine(d.line(), line.replaceFirst("\\bon\\b", "off"))));
                    }
                }
                case "ssl_protocols" -> {
                    List<String> old = d.args().stream().filter(p -> p.matches("(?i)SSLv[23]|TLSv1(\\.[01])?")).toList();
                    if (!old.isEmpty()) {
                        String line = b.line(d.line());
                        b.find(Kind.OLD_TLS, Level.WARN, d.line(), String.join(" ", old),
                                new Fix("TLS 1.2 and 1.3", ConfReading.replaceLine(d.line(),
                                        ConfReading.indentOf(line) + "ssl_protocols TLSv1.2 TLSv1.3;")));
                    }
                }
                case "ssl" -> {
                    if (d.arg(0).equals("on") && server >= 0) {
                        listens.computeIfAbsent(server, key -> new ArrayList<>());
                    }
                }
                default -> {
                }
            }
        }

        // The upstreams' own servers, with what reaches them.
        for (Directive d : all) {
            if (d.block() >= 0 && blocks.get(d.block()).kind().equals("upstream") && d.name().equals("server")) {
                String upstream = blocks.get(d.block()).label().strip();
                String address = d.arg(0);
                List<Integer> lines = new ArrayList<>(List.of(d.line()));
                for (Directive other : all) {
                    if (isForward(other.name()) && upstreamOf(other.arg(0)).equals(upstream)) {
                        lines.add(other.line());
                    }
                }
                String note = d.args().stream().skip(1).filter(a -> a.equals("backup") || a.equals("down"))
                        .findFirst().orElse("");
                if (address.startsWith("unix:")) {
                    for (int line : lines) {
                        b.link(LinkKind.SOCKET, address.substring(5), note, line, d.block(), upstream);
                    }
                } else {
                    String withPort = address.matches(".*:\\d+$") || address.startsWith("[") && address.contains("]:")
                            ? address : address + ":80";
                    for (int line : lines) {
                        b.link(LinkKind.ADDRESS, withPort, note, line, d.block(), upstream);
                    }
                }
                b.say(d.line(), Sign.FORWARD, upstream + " → " + address);
            }
        }

        servers(b, blocks, listens, names, certs, httpCert, byBlock, parents, all);
        inheritance(b, blocks, byBlock, parents, "add_header");
        inheritance(b, blocks, byBlock, parents, "proxy_set_header");
        duplicates(b, blocks, byBlock);
    }

    private static boolean isForward(String name) {
        return name.equals("proxy_pass") || name.equals("fastcgi_pass") || name.equals("uwsgi_pass")
                || name.equals("scgi_pass") || name.equals("grpc_pass") || name.equals("memcached_pass");
    }

    /** The upstream name a forward names, or empty when it names an address. */
    static String upstreamOf(String target) {
        Matcher url = URL.matcher(target);
        String host = url.matches() ? url.group(2) : target;
        if (host.startsWith("unix:") || host.contains("$") || target.contains("://unix:")) {
            return "";
        }
        return host.contains(":") ? "" : host;
    }

    private static void forward(Builder b, Directive d, int server, Map<String, Integer> upstreams,
                                List<Directive> all) {
        String target = d.arg(0);
        b.verbs.add("forwards");
        if (target.contains("$")) {
            b.link(LinkKind.ADDRESS, target, "variable", d.line(), server, "");
            b.say(d.line(), Sign.FORWARD, "→ " + target);
            return;
        }
        Matcher url = URL.matcher(target);
        String scheme = url.matches() ? url.group(1).toLowerCase(Locale.ROOT) : "";
        String host = url.matches() ? url.group(2) : target;
        String rest = target.contains("://") ? target.substring(target.indexOf("://") + 3) : target;
        if (rest.startsWith("unix:")) {
            // http://unix:/run/app.sock:/uri: the socket ends where the address part starts.
            String socket = rest.substring(5);
            int colon = socket.indexOf(':');
            socket = colon > 0 ? socket.substring(0, colon) : socket;
            b.link(LinkKind.SOCKET, socket, "", d.line(), server, "");
            b.say(d.line(), Sign.FORWARD, "→ " + socket);
            return;
        }
        String upstream = upstreamOf(target);
        if (!upstream.isEmpty() && upstreams.containsKey(upstream)) {
            List<String> members = new ArrayList<>();
            for (Directive other : all) {
                if (other.block() == upstreams.get(upstream) && other.name().equals("server")) {
                    members.add(other.arg(0));
                }
            }
            b.say(d.line(), Sign.FORWARD, "→ " + upstream + (members.isEmpty() ? "" : " → " + String.join(", ", members)));
            return;
        }
        if (!upstream.isEmpty() && !upstream.contains(".") && !upstream.equals("localhost")) {
            b.link(LinkKind.UPSTREAM, upstream, "", d.line(), server, "");
            b.say(d.line(), Sign.FORWARD, "→ " + upstream);
            b.find(Kind.UPSTREAM_ELSEWHERE, Level.NOTE, d.line(), upstream);
            return;
        }
        String address = host;
        if (!address.matches(".*:\\d+$")) {
            int port = scheme.equals("https") || scheme.equals("grpcs") ? 443 : d.name().equals("fastcgi_pass") ? 9000 : 80;
            address = address + ":" + port;
        }
        b.link(LinkKind.ADDRESS, address, scheme, d.line(), server, "");
        b.say(d.line(), Sign.FORWARD, "→ " + address);
    }

    /** Where a path nginx reads leads: a relative one starts in /etc/nginx. */
    static String resolve(String path) {
        if (path.isEmpty() || path.startsWith("/") || path.contains("$") || path.startsWith("data:")) {
            return path;
        }
        return "/etc/nginx/" + path;
    }

    static Listen listen(Directive d) {
        String first = d.arg(0);
        boolean ssl = d.args().contains("ssl") || d.args().contains("quic");
        boolean fallback = d.args().contains("default_server") || d.args().contains("default");
        if (first.startsWith("unix:")) {
            return new Listen(first, 0, ssl, fallback, d.line(), true);
        }
        String address = "";
        int port = 80;
        if (first.matches("\\d+")) {
            port = Integer.parseInt(first);
        } else if (first.startsWith("[")) {
            int close = first.indexOf(']');
            address = first.substring(0, close + 1);
            String rest = first.substring(close + 1);
            port = rest.startsWith(":") && rest.substring(1).matches("\\d+") ? Integer.parseInt(rest.substring(1)) : 80;
        } else if (first.contains(":")) {
            address = first.substring(0, first.lastIndexOf(':'));
            String p = first.substring(first.lastIndexOf(':') + 1);
            port = p.matches("\\d+") ? Integer.parseInt(p) : 80;
        } else {
            address = first;
        }
        if (address.equals("*") || address.equals("0.0.0.0") || address.equals("[::]")) {
            address = address.equals("[::]") ? "[::]" : "";
        }
        return new Listen(address, port, ssl, fallback, d.line(), false);
    }

    /** The nearest enclosing block of a kind, -1 when none. */
    static int enclosing(List<ConfReading.Block> blocks, Map<Integer, Integer> parents, int block, String kind) {
        int at = block;
        while (at >= 0) {
            if (blocks.get(at).kind().equals(kind)) {
                return at;
            }
            at = parents.getOrDefault(at, -1);
        }
        return -1;
    }

    private static void servers(Builder b, List<ConfReading.Block> blocks, Map<Integer, List<Listen>> listens,
                                Map<Integer, List<String>> names, Map<Integer, Boolean> certs, boolean httpCert,
                                Map<Integer, List<Directive>> byBlock, Map<Integer, Integer> parents,
                                List<Directive> all) {
        record Seen(int server, int line) {
        }
        Map<String, Seen> served = new LinkedHashMap<>();
        Map<String, Seen> fallbacks = new LinkedHashMap<>();
        Set<String> secured = new LinkedHashSet<>();
        Set<Integer> ports = new java.util.TreeSet<>();
        int serverCount = 0;
        List<String> allNames = new ArrayList<>();
        for (int k = 0; k < blocks.size(); k++) {
            if (!blocks.get(k).kind().equals("server") || enclosingUpstream(blocks, parents, k)) {
                continue;
            }
            serverCount++;
            List<Listen> own = listens.getOrDefault(k, List.of());
            if (own.isEmpty()) {
                own = List.of(new Listen("", 80, false, false, blocks.get(k).line(), false));
            }
            List<String> own_names = names.getOrDefault(k, List.of());
            for (String name : own_names) {
                if (!allNames.contains(name) && !name.equals("_") && !name.isEmpty()) {
                    allNames.add(name);
                }
            }
            boolean ssl = own.stream().anyMatch(Listen::ssl);
            if (ssl && !certs.getOrDefault(k, false) && !httpCert && !hasInclude(byBlock.get(k))) {
                Listen first = own.stream().filter(Listen::ssl).findFirst().orElseThrow();
                b.find(Kind.SSL_NO_CERT, Level.RISK, first.line(), String.valueOf(first.port()));
            }
            if (ssl) {
                b.verbs.add("encrypts");
                secured.addAll(own_names);
            }
            StringBuilder detail = new StringBuilder();
            List<String> doorPorts = new ArrayList<>();
            java.util.Set<String> told = new java.util.LinkedHashSet<>();
            for (Listen listen : own) {
                String said = (listen.socket() ? "unix" : listen.port()) + (listen.ssl() ? " tls" : "");
                if (told.add(said)) {
                    detail.append(detail.length() > 0 ? " · " : "").append(said);
                }
                if (!listen.socket()) {
                    ports.add(listen.port());
                    doorPorts.add("tcp:" + (listen.address().isEmpty() ? "*" : listen.address()) + ":" + listen.port());
                }
                String at = (listen.address().isEmpty() ? "*" : listen.address()) + ":" + listen.port();
                if (listen.fallback() && !listen.socket()) {
                    Seen before = fallbacks.get(at);
                    if (before != null && before.server() != k) {
                        b.find(Kind.DEFAULT_TWICE, Level.RISK, listen.line(), String.valueOf(listen.port()),
                                "default_server", before.line(), null);
                    } else {
                        fallbacks.put(at, new Seen(k, listen.line()));
                    }
                }
                for (String name : own_names) {
                    if (name.equals("_") || name.isEmpty()) {
                        continue;
                    }
                    String key = name.toLowerCase(Locale.ROOT) + "@" + at;
                    Seen before = served.get(key);
                    if (before != null && before.server() != k) {
                        int line = names.containsKey(k) ? nameLine(byBlock.get(k), name) : listen.line();
                        b.find(Kind.NAME_TWICE, Level.WARN, line, name + ":" + listen.port(), name, before.line(),
                                null);
                    } else if (before == null) {
                        int line = nameLine(byBlock.get(k), name);
                        served.put(key, new Seen(k, line > 0 ? line : listen.line()));
                    }
                }
            }
            String label = own_names.isEmpty() || own_names.equals(List.of("_")) ? "*"
                    : own_names.get(0) + (own_names.size() > 1 ? " +" + (own_names.size() - 1) : "");
            boolean fallback = own.stream().anyMatch(Listen::fallback);
            b.doors.add(new ConfReading.Door(DoorKind.PORT, label, detail + (fallback ? " · default_server" : ""),
                    blocks.get(k).line(), k, doorPorts));
        }
        // Plain http left serving a name also served with tls, with no redirect at the top of its server.
        for (int k = 0; k < blocks.size(); k++) {
            if (!blocks.get(k).kind().equals("server")) {
                continue;
            }
            List<Listen> own = listens.getOrDefault(k, List.of());
            boolean plain = own.isEmpty() || own.stream().anyMatch(l -> !l.ssl() && !l.socket());
            boolean anySsl = own.stream().anyMatch(Listen::ssl);
            if (!plain || anySsl) {
                continue;
            }
            List<String> own_names = names.getOrDefault(k, List.of());
            String shared = own_names.stream().filter(secured::contains).findFirst().orElse(null);
            int server = k;
            // A file it includes may redirect: what it holds is not read here.
            boolean includes = all.stream().anyMatch(d -> d.name().equals("include")
                    && enclosing(blocks, parents, d.block(), "server") == server);
            if (shared == null || includes) {
                continue;
            }
            boolean redirects = all.stream().filter(d -> enclosing(blocks, parents, d.block(), "server") == server)
                    .anyMatch(d -> d.name().equals("return") && d.arg(0).matches("30[1278]")
                            || d.name().equals("rewrite") && (d.args().contains("permanent")
                            || d.args().contains("redirect")));
            if (!redirects) {
                int line = own.isEmpty() ? blocks.get(k).line() : own.get(0).line();
                b.find(Kind.HTTP_OPEN, Level.WARN, line, shared);
            }
        }
        b.fact("servers", serverCount == 0 ? "" : String.valueOf(serverCount));
        b.fact("names", String.join("  ", allNames.stream().limit(4).toList())
                + (allNames.size() > 4 ? "  +" + (allNames.size() - 4) : ""));
        b.fact("ports", String.join("  ", ports.stream().map(String::valueOf).toList()));
        long proxies = b.links.stream().filter(l -> l.kind() == LinkKind.ADDRESS || l.kind() == LinkKind.SOCKET
                || l.kind() == LinkKind.UPSTREAM).count();
        if (proxies > 0) {
            b.fact("goes to", b.links.stream().filter(l -> l.kind() == LinkKind.ADDRESS || l.kind() == LinkKind.SOCKET
                            || l.kind() == LinkKind.UPSTREAM).map(ConfReading.Link::value).distinct().limit(3)
                    .reduce((x, y) -> x + "  " + y).orElse(""));
        }
    }

    private static boolean enclosingUpstream(List<ConfReading.Block> blocks, Map<Integer, Integer> parents, int k) {
        return enclosing(blocks, parents, parents.getOrDefault(k, -1), "upstream") >= 0;
    }

    private static boolean hasInclude(List<Directive> directives) {
        return directives != null && directives.stream().anyMatch(d -> d.name().equals("include"));
    }

    private static int nameLine(List<Directive> directives, String name) {
        if (directives == null) {
            return 0;
        }
        for (Directive d : directives) {
            if (d.name().equals("server_name") && d.args().contains(name)) {
                return d.line();
            }
        }
        return 0;
    }

    /**
     * nginx gives a block its parent's headers only while the block sets none of its own: the first add_header
     * inside a location drops every add_header of its server, there.
     */
    private static void inheritance(Builder b, List<ConfReading.Block> blocks, Map<Integer, List<Directive>> byBlock,
                                    Map<Integer, Integer> parents, String directive) {
        for (int k = 0; k < blocks.size(); k++) {
            List<Directive> own = byBlock.getOrDefault(k, List.of()).stream()
                    .filter(d -> d.name().equals(directive)).toList();
            if (own.isEmpty()) {
                continue;
            }
            int parent = parents.getOrDefault(k, -1);
            List<Directive> inherited = List.of();
            int at = parent;
            while (inherited.isEmpty()) {
                int search = at;
                inherited = byBlock.getOrDefault(search, List.of()).stream()
                        .filter(d -> d.name().equals(directive)).toList();
                if (at < 0) {
                    break;
                }
                at = parents.getOrDefault(at, -1);
            }
            if (inherited.isEmpty()) {
                continue;
            }
            Set<String> mine = new LinkedHashSet<>();
            own.forEach(d -> mine.add(d.arg(0).toLowerCase(Locale.ROOT)));
            List<String> lost = new ArrayList<>();
            for (Directive d : inherited) {
                String header = d.arg(0).toLowerCase(Locale.ROOT);
                if (!mine.contains(header) && !lost.contains(d.arg(0))) {
                    lost.add(d.arg(0));
                }
            }
            if (!lost.isEmpty()) {
                b.find(Kind.HEADERS_DROPPED, Level.WARN, own.get(0).line(), directive,
                        String.join(" ", lost), inherited.get(0).line(), null);
            }
        }
    }

    /** Two locations of a server with the same match: nginx refuses to start. */
    private static void duplicates(Builder b, List<ConfReading.Block> blocks, Map<Integer, List<Directive>> byBlock) {
        Map<String, Integer> seen = new LinkedHashMap<>();
        for (int k = 0; k < blocks.size(); k++) {
            ConfReading.Block block = blocks.get(k);
            if (!block.kind().equals("location")) {
                continue;
            }
            int server = -1;
            for (int j = k - 1; j >= 0; j--) {
                if (blocks.get(j).kind().equals("server") && blocks.get(j).line() <= block.line()
                        && blocks.get(j).end() >= block.end()) {
                    server = j;
                    break;
                }
            }
            String key = server + "|" + block.depth() + "|" + block.label().replaceAll("\\s+", " ");
            Integer before = seen.get(key);
            if (before != null) {
                b.find(Kind.LOCATION_TWICE, Level.RISK, block.line(), block.label(), block.label(), before, null);
            } else {
                seen.put(key, block.line());
            }
        }
    }
}
