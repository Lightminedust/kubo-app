package com.kubo.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Dockerfile.Stage;
import com.kubo.docker.Dockerfile.Step;
import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Hint;
import com.kubo.docker.Hints.Kind;
import com.kubo.docker.Hints.Said;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What can be written where somebody is in a Dockerfile, and what a line of it does. */
public final class DockerfileHints {

    private static final char CARET = Hints.CARET;
    private static final Pattern WORD = Pattern.compile("^\\s*([A-Za-z]*)$");
    private static final Pattern ORDER = Pattern.compile("^\\s*([A-Za-z]+)\\s+(.*)$", Pattern.DOTALL);
    /** Images a program is built or run on, with a version there was when this was written. */
    private static final List<String> BASES = List.of("node:26-alpine", "python:3.14-slim", "golang:1.27-alpine", "eclipse-temurin:25-jre-alpine",
            "maven:3-eclipse-temurin-25-alpine", "php:8.5-apache", "ruby:3.4-slim", "rust:1-slim", "nginx:1.30-alpine", "alpine:3.25",
            "debian:13-slim", "scratch");

    private final Dockerfile file;
    private final Collection<String> there;
    private final Function<String, List<String>> versions;
    private final List<Hint> all = new ArrayList<>();
    private String typed = "";

    private DockerfileHints(Dockerfile file, Collection<String> there, Function<String, List<String>> versions) {
        this.file = file;
        this.there = there;
        this.versions = versions;
    }

    /** The words of a Dockerfile, each with what it does. */
    private static Map<String, String> words() {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("FROM", t("the image it starts from"));
        all.put("RUN", t("a command, while it is built"));
        all.put("COPY", t("files that go in"));
        all.put("WORKDIR", t("the folder what follows happens in"));
        all.put("ENV", t("a variable it keeps"));
        all.put("ARG", t("a value given when it is built"));
        all.put("EXPOSE", t("the port it listens on"));
        all.put("USER", t("who runs what follows"));
        all.put("CMD", t("what it starts"));
        all.put("ENTRYPOINT", t("what always starts, whatever is asked"));
        all.put("HEALTHCHECK", t("how one knows it is well"));
        all.put("ADD", t("files that go in, unpacked or fetched"));
        all.put("VOLUME", t("a folder kept out of the image"));
        all.put("LABEL", t("a note on the image"));
        all.put("STOPSIGNAL", t("how it is asked to stop"));
        all.put("SHELL", t("what reads the commands"));
        all.put("ONBUILD", t("done when another image starts from it"));
        return all;
    }

    private static Map<String, String> options(String word) {
        Map<String, String> all = new LinkedHashMap<>();
        switch (word) {
            case "FROM" -> all.put("--platform=", t("for which processor"));
            case "RUN" -> {
                all.put("--mount=", t("a folder lent while it runs"));
                all.put("--network=", t("what it may reach while it runs"));
            }
            case "COPY", "ADD" -> {
                if (word.equals("COPY")) {
                    all.put("--from=", t("another stage, or another image"));
                }
                all.put("--chown=", t("whose they are"));
                all.put("--chmod=", t("who may do what with them"));
                all.put("--exclude=", t("those that stay out"));
                all.put("--link", t("kept when what is under it changes"));
            }
            case "HEALTHCHECK" -> {
                all.put("--interval=", t("how often it is asked"));
                all.put("--timeout=", t("how long it has to answer"));
                all.put("--start-period=", t("how long it has to start"));
                all.put("--retries=", t("how many times before it is said ill"));
            }
            default -> {
            }
        }
        return all;
    }

    /**
     * What fits at the caret.
     *
     * @param file     as it was the last time something could be read of it
     * @param there    the names in its folder
     * @param versions the tags of an image, null for one nobody asked for yet
     * @return null where nothing can be proposed
     */
    public static Ask of(String text, int caret, Dockerfile file, Collection<String> there, Function<String, List<String>> versions) {
        int start = text.lastIndexOf('\n', caret - 1) + 1;
        char next = caret < text.length() ? text.charAt(caret) : '\n';
        if (Character.isLetterOrDigit(next) || next == '_') {
            return null;
        }
        DockerfileHints hints = new DockerfileHints(file, there, versions);
        // A line that goes on belongs to the word that began it.
        int from = start;
        while (from > 0 && text.substring(text.lastIndexOf('\n', from - 2) + 1, from - 1).stripTrailing().endsWith("\\")) {
            from = text.lastIndexOf('\n', from - 2) + 1;
        }
        String before = text.substring(from, caret);
        if (text.substring(start, caret).stripLeading().startsWith("#")) {
            return null;
        }
        Matcher word = WORD.matcher(before);
        if (word.matches()) {
            hints.typed = word.group(1);
            hints.word(text);
            return new Ask(caret - hints.typed.length(), hints.typed, false, "", hints.all);
        }
        Matcher order = ORDER.matcher(before);
        if (!order.matches()) {
            return null;
        }
        String said = order.group(2);
        int cut = Math.max(Math.max(said.lastIndexOf(' '), said.lastIndexOf('\n')), said.lastIndexOf('\t')) + 1;
        hints.typed = said.substring(cut);
        int stage = (int) Dockerfile.of(text.substring(0, from)).steps().stream().filter(one -> one.is("FROM")).count() - 1;
        String image = hints.value(order.group(1).toUpperCase(Locale.ROOT), said.substring(0, cut).strip(), stage);
        return image == null ? null : new Ask(caret - hints.typed.length(), hints.typed, true, image, hints.all);
    }

    private void word(String text) {
        if (text.strip().equals(typed)) {
            for (DockerfileMade one : DockerfileMade.of(there)) {
                if (one.name().startsWith(typed.toLowerCase(Locale.ROOT))) {
                    all.add(new Hint(one.text().stripTrailing(), one.name(), one.is(there) ? one.signs().get(0) : "", Kind.READY));
                }
            }
        }
        words().forEach((key, said) -> {
            if (Hints.starts(key, typed)) {
                all.add(new Hint(key + " " + CARET, key, said, Kind.KEY));
            }
        });
    }

    private void offer(String insert, String label, String said, Kind kind) {
        if (Hints.starts(label, typed) && all.stream().noneMatch(one -> one.label().equals(label))) {
            all.add(new Hint(insert, label, said, kind));
        }
    }

    private void values(String... those) {
        for (String one : those) {
            offer(one, one, "", Kind.VALUE);
        }
    }

    /** @param before what is written after the word already; @return the image whose versions are missing, empty for none, null when nothing is known */
    private String value(String word, String before, int stage) {
        boolean first = before.isEmpty() || before.matches("(--\\S+\\s*)+");
        if (typed.startsWith("--") && !typed.contains("=") && first) {
            options(word).forEach((key, said) -> offer(key.endsWith("=") ? key + CARET : key + " " + CARET, key, said, Kind.KEY));
            return "";
        }
        if (typed.startsWith("--") && first) {
            return option(typed.substring(0, typed.indexOf('=') + 1), stage);
        }
        switch (word) {
            case "FROM" -> {
                if (first) {
                    file.stages().stream().filter(one -> !one.name().isEmpty() && one.index() <= stage)
                            .forEach(one -> offer(one.name(), one.name(), t("a stage"), Kind.NAME));
                    return image("");
                }
                if (!before.contains(" ")) {
                    offer("AS " + CARET, "AS", t("the name of the stage"), Kind.KEY);
                }
            }
            case "COPY", "ADD" -> {
                if (!before.contains("--from=")) {
                    there.stream().filter(one -> !one.equals("Dockerfile") && !one.startsWith(".git") && !one.equals(".env")).sorted()
                            .forEach(one -> offer(one, one, "", Kind.NAME));
                    offer("package*.json", "package*.json", "", Kind.VALUE);
                }
                values(".", "./");
            }
            case "RUN" -> commands(before);
            case "WORKDIR" -> values("/app", "/src", "/usr/share/nginx/html");
            case "EXPOSE" -> values("80", "3000", "8000", "8080", "5432/tcp", "53/udp");
            case "USER" -> values("node", "app", "www-data", "nobody", "nginx");
            case "CMD", "ENTRYPOINT" -> {
                if (first && typed.isEmpty()) {
                    offer("[\"" + CARET + "\"]", "[\"…\"]", t("without a shell in between"), Kind.READY);
                }
            }
            case "HEALTHCHECK" -> {
                offer(health(), "CMD", t("a command that fails when it is not well"), Kind.READY);
                offer("NONE", "NONE", t("nobody asks"), Kind.VALUE);
            }
            case "STOPSIGNAL" -> values("SIGTERM", "SIGINT", "SIGQUIT");
            case "ENV" -> {
                if (first) {
                    values("NODE_ENV=production", "TZ=Europe/Paris", "PYTHONUNBUFFERED=1");
                }
            }
            default -> {
                return null;
            }
        }
        return "";
    }

    /** What is usually run on what the stage starts from. */
    private void commands(String before) {
        if (!before.isEmpty() && !before.matches("(?s)(--\\S+\\s*)+") && !before.endsWith("&&")) {
            return;
        }
        String base = file.image();
        Stage last = file.last();
        String image = last == null ? base : last.image() + " " + base;
        boolean alpine = image.contains("alpine");
        if (there.contains("package.json") || image.contains("node")) {
            offer("npm ci", "npm ci", t("what the lock file says, nothing else"), Kind.READY);
            offer("npm run build", "npm run build", "", Kind.READY);
        }
        if (there.contains("requirements.txt") || image.contains("python")) {
            offer("pip install --no-cache-dir -r requirements.txt", "pip install -r requirements.txt", "", Kind.READY);
        }
        if (there.contains("go.mod") || image.contains("golang")) {
            offer("go mod download", "go mod download", "", Kind.READY);
            offer("CGO_ENABLED=0 go build -o /app .", "go build", "", Kind.READY);
        }
        if (!alpine) {
            offer("apt-get update && apt-get install -y --no-install-recommends " + CARET + " && rm -rf /var/lib/apt/lists/*", "apt-get install",
                    t("packages, and nothing else is kept"),
                    Kind.READY);
            offer("useradd --create-home app", "useradd app", t("an account that is not root"), Kind.READY);
        }
        if (alpine || image.isBlank()) {
            offer("apk add --no-cache " + CARET, "apk add", t("packages, and nothing else is kept"), Kind.READY);
            offer("adduser -D app", "adduser app", t("an account that is not root"), Kind.READY);
        }
    }

    private String health() {
        String question = health(file, port(file), "/");
        return "--interval=30s CMD " + (question == null ? String.valueOf(CARET) : question);
    }

    /** The port the image says it listens on, 80 when it says none. */
    public static String port(Dockerfile file) {
        Step port = file.fact("EXPOSE");
        return port == null || port.words().isEmpty() || !port.words().get(0).matches("\\d+(/tcp)?") ? "80" : port.words().get(0).replace("/tcp", "");
    }

    /** The line that puts packages in and keeps nothing else. @return null when it is not known how that image does it */
    public static String installs(String image, String packages) {
        if (image.contains("alpine")) {
            return "RUN apk add --no-cache " + packages;
        }
        return image.matches("(node|python|golang|ruby|rust|php|debian|ubuntu|nginx|maven|gradle|eclipse-temurin)(:.*)?")
                ? "RUN apt-get update && apt-get install -y --no-install-recommends " + packages + " && rm -rf /var/lib/apt/lists/*" : null;
    }

    /** How its own tools ask a page of it. @return null when it is not known which ones it has */
    public static String health(Dockerfile file, String port, String page) {
        String image = file.image();
        String url = "http://127.0.0.1:" + port + (page.startsWith("/") ? page : "/" + page);
        if (image.contains("alpine")) {
            return "wget -qO- " + url + " || exit 1";
        }
        if (image.startsWith("node:")) {
            return "node -e \"fetch('" + url + "').then(r => process.exit(r.ok ? 0 : 1), () => process.exit(1))\"";
        }
        if (image.startsWith("python:")) {
            return "python -c \"import urllib.request; urllib.request.urlopen('" + url + "')\"";
        }
        return image.startsWith("php:") || image.startsWith("nginx:") ? "curl -fsS " + url + " || exit 1" : null;
    }

    private String option(String name, int stage) {
        String its = typed.substring(name.length());
        List<Hint> found = new ArrayList<>();
        switch (name) {
            case "--from=" -> {
                Set<String> names = new LinkedHashSet<>();
                file.stages().stream().filter(one -> !one.name().isEmpty() && one.index() < stage).forEach(one -> names.add(one.name()));
                names.forEach(one -> found.add(new Hint(name + one + " " + CARET, one, t("a stage"), Kind.NAME)));
                found.removeIf(one -> !Hints.starts(one.label(), its));
            }
            case "--mount=" -> List.of("type=cache,target=/root/.npm", "type=cache,target=/root/.cache/pip", "type=cache,target=/go/pkg/mod",
                    "type=cache,target=/root/.m2", "type=secret,id=").forEach(one -> found.add(new Hint(name + one + CARET, one, "", Kind.VALUE)));
            case "--platform=" -> List.of("linux/amd64", "linux/arm64", "$BUILDPLATFORM")
                    .forEach(one -> found.add(new Hint(name + one + " " + CARET, one, "", Kind.VALUE)));
            case "--interval=", "--timeout=", "--start-period=" -> List.of("5s", "10s", "30s", "1m")
                    .forEach(one -> found.add(new Hint(name + one + " " + CARET, one, "", Kind.VALUE)));
            case "--retries=" -> List.of("3", "5").forEach(one -> found.add(new Hint(name + one + " " + CARET, one, "", Kind.VALUE)));
            case "--chown=" -> List.of("node:node", "app:app", "www-data:www-data")
                    .forEach(one -> found.add(new Hint(name + one + " " + CARET, one, "", Kind.VALUE)));
            case "--network=" -> List.of("none", "default").forEach(one -> found.add(new Hint(name + one + " " + CARET, one, "", Kind.VALUE)));
            default -> {
            }
        }
        found.stream().filter(one -> Hints.starts(one.label(), its)).forEach(all::add);
        return "";
    }

    private String image(String lead) {
        int colon = typed.indexOf(':', typed.lastIndexOf('/') + 1);
        if (colon > 0) {
            String image = typed.substring(0, colon);
            List<String> tags = versions.apply(image);
            if (tags == null) {
                return image;
            }
            tags.stream().filter(one -> one.startsWith(typed.substring(colon + 1))).limit(40)
                    .forEach(one -> all.add(new Hint(lead + image + ":" + one, one, "", Kind.VALUE)));
            return "";
        }
        file.stages().stream().filter(one -> one.from() < 0).map(Stage::image).forEach(one -> offer(one, one, "", Kind.VALUE));
        BASES.forEach(one -> offer(one, one, "", Kind.VALUE));
        return "";
    }

    /** What the line of the caret does. @return null on a line that does nothing known */
    public static Said said(String text, int caret) {
        int line = (int) text.substring(0, Math.min(caret, text.length())).chars().filter(one -> one == '\n').count() + 1;
        Step step = Dockerfile.of(text).steps().stream().filter(one -> one.line() <= line && line <= one.end()).findFirst().orElse(null);
        String words = step == null ? null : words().get(step.word());
        return words == null ? null : new Said(step.word(), words);
    }
}
