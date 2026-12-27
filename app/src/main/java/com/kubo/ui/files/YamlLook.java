package com.kubo.ui.files;

import com.kubo.databases.Db.Engine;
import com.kubo.databases.mongo.MongoText;
import com.kubo.databases.redis.RedisBook;
import com.kubo.databases.redis.RedisLines;
import com.kubo.databases.sql.SqlBook;
import com.kubo.databases.sql.SqlText;
import com.kubo.ui.KuboCard;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.scene.paint.Color;

/**
 * The colours of the files Docker and Kubernetes read. What a file names, its containers, its networks and its volumes, is in the
 * colour it has on the drawings.
 */
public enum YamlLook {

    COMPOSE, KUBERNETES, JSON, DOCKERFILE,
    /** What GitHub does by itself. */
    WORKFLOW,
    /** The settings of git: sections, words and what they are set to. */
    SETTINGS,
    /** A pattern on each line, and what is said of it. */
    RULES,
    /** Commands of a Redis, one on each line. */
    REDIS,
    /** Queries, as PostgreSQL writes them. */
    POSTGRES,
    /** The same, as MySQL and MariaDB do. */
    MYSQL,
    /** Commands of the shell of MongoDB, and its documents. */
    MONGO,
    /** Words Kubo reads nothing in. */
    PLAIN;

    private static final Color KEY = Color.web("#f4f4f7");
    private static final Color TRUTH = Color.web("#c9a8ff");
    private static final Color MARK = Color.web("#7a7a90");

    private static final Pattern NAMED = Pattern.compile("^(\"[^\"]*\"|'[^']*'|<<|[^\\s#:\"'\\[{&*!|>][^:#]*?)(\\s*):(?=\\s|$)");
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?([a-zA-Z]{1,2})?");
    private static final Pattern PAIR = Pattern.compile("^([A-Za-z_][A-Za-z0-9_.]*)=");
    private static final Pattern VARIABLE = Pattern.compile("\\$\\$|\\$\\{[^}\\n]*}?|\\$[A-Za-z_][A-Za-z0-9_]*");
    private static final Pattern TOLD = Pattern.compile("\\$\\{\\{.*?(?:}}|$)", Pattern.MULTILINE);
    private static final Pattern SECTION = Pattern.compile("^(\\s*\\[\\s*[\\w.-]+)(\\s+\"[^\"]*\")?(\\s*])");
    private static final Pattern WORD = Pattern.compile("^(\\s*[A-Za-z][\\w-]*)(\\s*=)?(.*)$");
    private static final Set<String> TRUTHS = Set.of("true", "false", "yes", "no", "on", "off", "null", "~");

    private static final Pattern ORDER = Pattern.compile("^\\s*(FROM|RUN|CMD|LABEL|MAINTAINER|EXPOSE|ENV|ADD|COPY|ENTRYPOINT|VOLUME|USER|WORKDIR|ARG|ONBUILD"
            + "|STOPSIGNAL|HEALTHCHECK|SHELL)(?=\\s|$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern STAGE = Pattern.compile("\\s(AS)\\s+(\\S+)\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern FLAG = Pattern.compile("(?<=\\s)--[a-z-]+(=)?");

    /** How a text of this kind is cut and painted. */
    Function<String, List<ShellOverlay.Piece>> cutter() {
        return text -> new Cutter(text).cut(this);
    }

    private static final class Cutter {
        private final String text;
        private final List<ShellOverlay.Piece> all = new ArrayList<>();
        /** How deep in brackets the value that is read is. */
        private int flow;
        /** What stands for something else in this kind of text. */
        private Pattern told = VARIABLE;

        Cutter(String text) {
            this.text = text;
        }

        List<ShellOverlay.Piece> cut(YamlLook look) {
            switch (look) {
                case JSON -> json();
                case DOCKERFILE -> orders();
                case SETTINGS -> settings();
                case RULES -> rules();
                case REDIS -> commands();
                case POSTGRES -> queries(Engine.POSTGRES);
                case MYSQL -> queries(Engine.MYSQL);
                case MONGO -> documents();
                case PLAIN -> { }
                default -> yaml(look);
            }
            return all;
        }

        private void piece(int start, int end, Color colour) {
            if (end > start) {
                all.add(new ShellOverlay.Piece(start, end, colour));
            }
        }

        private void documents() {
            for (MongoText.Token one : MongoText.tokens(text)) {
                piece(one.from(), one.to(), switch (one.kind()) {
                    case KEY -> KEY;
                    case WORD -> Color.web("#9fdcff");
                    case OPERATOR -> KuboCard.VIOLET;
                    case TEXT -> ScriptLook.STRING;
                    case FIGURE -> Color.web("#ffb454");
                    case TRUTH, MADE -> TRUTH;
                    case NOTE -> ScriptLook.COMMENT;
                    case MARK -> MARK;
                });
            }
        }

        private void yaml(YamlLook look) {
            String top = "";
            Pattern variables = look == WORKFLOW ? TOLD : VARIABLE;
            told = variables;
            int inside = -1;
            // The indentation of the key a block of plain text hangs under, -1 outside of one.
            int block = -1;
            int next;
            for (int at = 0; at < text.length(); at = next) {
                int end = text.indexOf('\n', at);
                end = end < 0 ? text.length() : end;
                next = end + 1;
                String line = text.substring(at, end);
                if (line.isBlank()) {
                    continue;
                }
                int indent = line.length() - line.stripLeading().length();
                if (block >= 0 && indent > block) {
                    with(at, end, line.strip().startsWith("#") && look == WORKFLOW ? ScriptLook.COMMENT : ScriptLook.STRING);
                    continue;
                }
                block = -1;
                if (line.startsWith("---") || line.startsWith("...")) {
                    piece(at, end, MARK);
                    top = "";
                    continue;
                }
                int from = at + indent;
                while (from < end && text.charAt(from) == '-' && (from + 1 == end || text.charAt(from + 1) == ' ')) {
                    piece(from, from + 1, MARK);
                    from++;
                    while (from < end && text.charAt(from) == ' ') {
                        from++;
                    }
                }
                Matcher key = flow > 0 ? null : NAMED.matcher(text.substring(from, end));
                String named = "";
                if (key != null && key.find()) {
                    named = key.group(1);
                    Color colour = KEY;
                    if (indent == 0 && from == at) {
                        top = named;
                        inside = -1;
                        colour = KuboCard.VIOLET;
                    } else if ((look == COMPOSE || look == WORKFLOW) && from == at + indent && (inside < 0 || indent == inside)) {
                        inside = indent;
                        colour = own(top);
                    }
                    piece(from, from + key.end(1), colour);
                    piece(from + key.end(2), from + key.end(), MARK);
                    from += key.end();
                } else if (flow == 0) {
                    Matcher pair = PAIR.matcher(text.substring(from, end));
                    if (pair.find()) {
                        piece(from, from + pair.end(1), KEY);
                        piece(from + pair.end(1), from + pair.end(), MARK);
                        from += pair.end();
                    }
                }
                Color said = look == KUBERNETES && (named.equals("kind") || named.equals("name") && indent == 2 && top.equals("metadata"))
                        ? KuboCard.AMBER : look == WORKFLOW && named.equals("uses") ? KuboCard.CYAN : null;
                if (value(from, end, said)) {
                    block = indent;
                }
            }
        }

        /** What the file names itself is in the colour of the drawing. */
        private static Color own(String top) {
            return switch (top) {
                case "services", "jobs" -> KuboCard.AMBER;
                case "on" -> KuboCard.CYAN;
                case "networks" -> KuboCard.CYAN;
                case "volumes" -> KuboCard.GREEN;
                default -> KEY;
            };
        }

        /** @return whether what follows is a block of plain text */
        private boolean value(int from, int end, Color said) {
            int at = from;
            boolean first = true;
            while (at < end) {
                char c = text.charAt(at);
                if (c == ' ' || c == '\t' || c == '\r') {
                    at++;
                    continue;
                }
                if (c == '#' && (at == from || Character.isWhitespace(text.charAt(at - 1)))) {
                    piece(at, end, ScriptLook.COMMENT);
                    return false;
                }
                if (first && flow == 0 && (c == '|' || c == '>')) {
                    piece(at, end, MARK);
                    return true;
                }
                first = false;
                if (c == '"' || c == '\'') {
                    int close = close(at, end);
                    boolean key = close < end && text.charAt(close) == ':' && flow > 0;
                    with(at, close, key ? KEY : ScriptLook.STRING);
                    at = close;
                } else if ("[]{},".indexOf(c) >= 0) {
                    flow += c == '[' || c == '{' ? 1 : c == ',' ? 0 : flow > 0 ? -1 : 0;
                    piece(at, ++at, MARK);
                } else if (c == '&' || c == '*' || c == '!') {
                    int stop = at;
                    while (stop < end && !Character.isWhitespace(text.charAt(stop)) && ",]}".indexOf(text.charAt(stop)) < 0) {
                        stop++;
                    }
                    piece(at, stop, TRUTH);
                    at = stop;
                } else if (c == ':') {
                    piece(at, ++at, MARK);
                } else {
                    at = word(at, end, said);
                }
            }
            return false;
        }

        /** One plain value: up to the end of the line, or of its place between brackets. */
        private int word(int at, int end, Color said) {
            int stop = at;
            int dollar = 0;
            while (stop < end) {
                char c = text.charAt(stop);
                if (c == '$' && stop + 1 < end && text.charAt(stop + 1) == '{') {
                    dollar++;
                } else if (c == '}' && dollar > 0) {
                    dollar--;
                } else if (dollar == 0 && (flow > 0 && ",]}".indexOf(c) >= 0 || c == '#' && Character.isWhitespace(text.charAt(stop - 1))
                        || flow > 0 && c == ':' && stop + 1 < end && text.charAt(stop + 1) == ' ')) {
                    break;
                }
                stop++;
            }
            int last = stop;
            while (last > at && Character.isWhitespace(text.charAt(last - 1))) {
                last--;
            }
            String word = text.substring(at, last);
            boolean key = flow > 0 && stop < end && text.charAt(stop) == ':';
            with(at, last, key ? KEY : said != null ? said : TRUTHS.contains(word.toLowerCase(java.util.Locale.ROOT)) ? TRUTH
                    : NUMBER.matcher(word).matches() ? ScriptLook.NUMBER
                    : word.startsWith("/") || word.startsWith("./") || word.startsWith("../") || word.startsWith("~/") ? ScriptLook.PATH
                    : ScriptLook.WORD);
            return stop;
        }

        /** A piece, and the variables in it. */
        private void with(int start, int end, Color colour) {
            Matcher variable = told.matcher(text).region(start, end);
            int at = start;
            while (variable.find()) {
                piece(at, variable.start(), colour);
                piece(variable.start(), variable.end(), ScriptLook.VARIABLE);
                at = variable.end();
            }
            piece(at, end, colour);
        }

        private int close(int at, int end) {
            char quote = text.charAt(at);
            for (int i = at + 1; i < end; i++) {
                if (text.charAt(i) == '\\' && quote == '"') {
                    i++;
                } else if (text.charAt(i) == quote) {
                    return i + 1;
                }
            }
            return end;
        }

        private void json() {
            for (int at = 0; at < text.length(); ) {
                char c = text.charAt(at);
                if (c == '"') {
                    int line = text.indexOf('\n', at);
                    int close = close(at, line < 0 ? text.length() : line);
                    int after = close;
                    while (after < text.length() && Character.isWhitespace(text.charAt(after))) {
                        after++;
                    }
                    piece(at, close, after < text.length() && text.charAt(after) == ':' ? KEY : ScriptLook.STRING);
                    at = close;
                } else if (Character.isLetterOrDigit(c) || c == '-') {
                    int stop = at + 1;
                    while (stop < text.length() && (Character.isLetterOrDigit(text.charAt(stop)) || text.charAt(stop) == '.')) {
                        stop++;
                    }
                    piece(at, stop, Character.isLetter(c) ? TRUTH : ScriptLook.NUMBER);
                    at = stop;
                } else {
                    if (!Character.isWhitespace(c)) {
                        piece(at, at + 1, MARK);
                    }
                    at++;
                }
            }
        }

        private void settings() {
            int next;
            for (int at = 0; at < text.length(); at = next) {
                int end = text.indexOf('\n', at);
                end = end < 0 ? text.length() : end;
                next = end + 1;
                String line = text.substring(at, end);
                if (line.isBlank() || line.strip().startsWith("#") || line.strip().startsWith(";")) {
                    piece(at, end, ScriptLook.COMMENT);
                    continue;
                }
                Matcher head = SECTION.matcher(line);
                if (head.find()) {
                    piece(at, at + head.end(1), KuboCard.VIOLET);
                    if (head.group(2) != null) {
                        piece(at + head.start(2), at + head.end(2), KuboCard.AMBER);
                    }
                    piece(at + head.start(3), at + head.end(3), KuboCard.VIOLET);
                    piece(at + head.end(), end, ScriptLook.COMMENT);
                    continue;
                }
                Matcher its = WORD.matcher(line);
                if (!its.find()) {
                    piece(at, end, ScriptLook.WORD);
                    continue;
                }
                piece(at, at + its.end(1), KEY);
                if (its.group(2) != null) {
                    piece(at + its.start(2), at + its.end(2), MARK);
                }
                String said = its.group(3).strip().toLowerCase(java.util.Locale.ROOT);
                piece(at + its.start(3), end, TRUTHS.contains(said) ? TRUTH : NUMBER.matcher(said).matches() ? ScriptLook.NUMBER : ScriptLook.STRING);
            }
        }

        private void rules() {
            int next;
            for (int at = 0; at < text.length(); at = next) {
                int end = text.indexOf('\n', at);
                end = end < 0 ? text.length() : end;
                next = end + 1;
                String line = text.substring(at, end);
                if (line.isBlank() || line.startsWith("#")) {
                    piece(at, end, ScriptLook.COMMENT);
                    continue;
                }
                boolean back = line.startsWith("!");
                int stop = 0;
                while (stop < line.length() && !(Character.isWhitespace(line.charAt(stop)) && (stop == 0 || line.charAt(stop - 1) != '\\'))) {
                    stop++;
                }
                piece(at, at + stop, back ? KuboCard.GREEN : KEY);
                piece(at + stop, end, KuboCard.CYAN);
            }
        }

        /** What is asked, about which keys, and with what. */
        /** The words of the language, those that change something in their colour, and the tables in the one they have on the map. */
        private void queries(Engine engine) {
            List<SqlText.Token> tokens = SqlText.cut(engine, text);
            boolean first = true;
            boolean table = false;
            for (int i = 0; i < tokens.size(); i++) {
                SqlText.Token one = tokens.get(i);
                boolean call = i + 1 < tokens.size() && tokens.get(i + 1).sign("(");
                boolean named = table;
                table = table && one.sign(".");
                Color colour = switch (one.kind()) {
                    case COMMENT -> ScriptLook.COMMENT;
                    case TEXT -> ScriptLook.STRING;
                    case NUMBER -> KuboCard.AMBER;
                    case SIGN -> MARK;
                    case NAME -> named ? KuboCard.CYAN : KEY;
                    case WORD -> {
                        String low = one.text().toLowerCase(java.util.Locale.ROOT);
                        if (Set.of("from", "join", "into", "update", "table", "references").contains(low)) {
                            table = true;
                        } else if (named && Set.of("only", "if", "not", "exists").contains(low)) {
                            table = true;
                        }
                        if (TRUTHS.contains(low) && !low.equals("on") || low.equals("null")) {
                            yield TRUTH;
                        }
                        if (named && !SqlBook.word(low)) {
                            table = i + 1 < tokens.size() && tokens.get(i + 1).sign(".");
                            yield KuboCard.CYAN;
                        }
                        if (Set.of("drop", "delete", "truncate").contains(low)) {
                            yield KuboCard.RED;
                        }
                        if (first && Set.of("insert", "update", "alter", "create", "merge", "replace", "grant", "revoke").contains(low)) {
                            yield KuboCard.AMBER;
                        }
                        yield call && !Set.of("in", "values", "and", "or", "as", "on", "using", "key", "exists", "over", "not", "select", "where",
                                "by").contains(low)
                                ? TRUTH : SqlBook.word(low) ? KuboCard.VIOLET : KEY;
                    }
                };
                if (one.sign(".") && named) {
                    table = true;
                }
                first = one.sign(";") || first && one.kind() == SqlText.Kind.COMMENT;
                piece(one.start(), one.end(), colour);
            }
        }

        private void commands() {
            int next;
            for (int at = 0; at < text.length(); at = next) {
                int end = text.indexOf('\n', at);
                end = end < 0 ? text.length() : end;
                next = end + 1;
                String line = text.substring(at, end);
                if (line.strip().startsWith("#")) {
                    piece(at, end, ScriptLook.COMMENT);
                    continue;
                }
                List<RedisLines.Piece> pieces = RedisLines.cut(line);
                List<String> words = pieces.stream().map(RedisLines.Piece::text).toList();
                RedisBook.Word its = RedisBook.of(words);
                List<Integer> keys = RedisBook.keys(words);
                for (int i = 0; i < pieces.size(); i++) {
                    RedisLines.Piece one = pieces.get(i);
                    boolean named = its == null ? i == 0 : i < its.long0();
                    Color colour = named ? its == null ? KEY : its.act() == RedisBook.Act.END ? KuboCard.RED : its.act() == RedisBook.Act.WRITE
                            ? KuboCard.AMBER
                            : KuboCard.VIOLET : keys.contains(i) ? KuboCard.CYAN : one.quoted() ? ScriptLook.STRING
                            : words.get(i).matches("-?\\d+(\\.\\d+)?")
                            ? KuboCard.AMBER : words.get(i).matches("[A-Z]{2,}") ? TRUTH : KEY;
                    piece(at + one.start(), at + one.end(), colour);
                }
            }
        }

        private void orders() {
            boolean goesOn = false;
            int next;
            for (int at = 0; at < text.length(); at = next) {
                int end = text.indexOf('\n', at);
                end = end < 0 ? text.length() : end;
                next = end + 1;
                String line = text.substring(at, end);
                if (line.isBlank()) {
                    continue;
                }
                if (line.stripLeading().startsWith("#")) {
                    piece(at, end, ScriptLook.COMMENT);
                    continue;
                }
                int from = at;
                Matcher order = ORDER.matcher(line);
                boolean stage = false;
                if (!goesOn && order.find()) {
                    piece(at + order.start(1), at + order.end(1), KuboCard.VIOLET);
                    from = at + order.end(1);
                    stage = order.group(1).equalsIgnoreCase("FROM");
                }
                int last = end;
                goesOn = line.stripTrailing().endsWith("\\");
                if (goesOn) {
                    last = at + line.stripTrailing().length() - 1;
                }
                Matcher name = STAGE.matcher(text).region(from, last);
                int stop = stage && name.find() ? name.start(1) : last;
                rest(from, stop);
                if (stop < last) {
                    piece(name.start(1), name.end(1), KuboCard.VIOLET);
                    piece(name.start(2), name.end(2), KuboCard.AMBER);
                }
                piece(last, end, MARK);
            }
        }

        /** What an order of a Dockerfile is given: its options, its texts and its variables apart from the rest. */
        private void rest(int from, int end) {
            int at = from;
            while (at < end) {
                char c = text.charAt(at);
                if (c == '"' || c == '\'') {
                    int close = close(at, end);
                    with(at, close, ScriptLook.STRING);
                    at = close;
                    continue;
                }
                Matcher flag = FLAG.matcher(text).region(at, end).useTransparentBounds(true);
                if (c == '-' && flag.lookingAt()) {
                    piece(at, flag.end(), KuboCard.CYAN);
                    at = flag.end();
                    continue;
                }
                int stop = at + 1;
                while (stop < end && "\"'".indexOf(text.charAt(stop)) < 0 && !(text.charAt(stop) == '-'
                        && Character.isWhitespace(text.charAt(stop - 1)))) {
                    stop++;
                }
                with(at, stop, ScriptLook.WORD);
                at = stop;
            }
        }
    }
}
