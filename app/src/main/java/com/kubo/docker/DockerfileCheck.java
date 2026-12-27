package com.kubo.docker;

import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.Dockerfile.Stage;
import com.kubo.docker.Dockerfile.Step;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What is wrong in a Dockerfile, seen from the file and from the names beside it: what stops the build, what leaks, what makes it slow. */
public final class DockerfileCheck {

    public enum Kind {
        /** A word Docker does not know. */
        UNKNOWN,
        /** It takes something from a stage that is not there. */
        NO_STAGE,
        /** It installs without saying yes, and nobody answers. */
        ASKS,
        /** Another folder for one line only. */
        CD,
        /** A file of secrets goes into the image. */
        LEAKS,
        SECRET,
        /** Only the last one counts. */
        TWICE,
        NO_VERSION,
        /** A shell stands between Docker and the program, which is killed rather than stopped. */
        STOPS_LATE,
        /** What it needs is fetched again at each change of the code. */
        CODE_FIRST,
        ROOT,
        /** What was only there to install stays in it. */
        LISTS,
        /** A heavy folder goes in with the code. */
        HEAVY,
        /** What it copies is not beside it. */
        NO_FILE,
        OLD_WORD
    }

    /** What puts it right. */
    public interface Cure {
        void on(DockerfileEdit pen) throws Refused;
    }

    /**
     * @param what  what is wrong of it: a word, a name, a command
     * @param other what it should be, or what else there is to say
     * @param cure  null when somebody has to choose, or when another file puts it right
     */
    public record Flaw(Kind kind, boolean grave, Step step, String what, String other, Cure cure) {
    }

    /** What fetches what a program is made of, and the files that say what that is. */
    private record Fetch(Pattern call, List<String> files) {
    }

    private static final List<Fetch> FETCHES = List.of(
            new Fetch(Pattern.compile("npm (ci|install|i)(?! .*(-g|--global))(?! +[a-z@])"), List.of("package*.json")),
            new Fetch(Pattern.compile("yarn( install)?( --\\S+)*"), List.of("package.json", "yarn.lock")),
            new Fetch(Pattern.compile("pnpm (install|i)( --\\S+)*"), List.of("package.json", "pnpm-lock.yaml")),
            new Fetch(Pattern.compile("bun (install|i)( --\\S+)*"), List.of("package.json", "bun.lock")),
            new Fetch(Pattern.compile("go mod download"), List.of("go.mod", "go.sum")),
            new Fetch(Pattern.compile("bundle install.*"), List.of("Gemfile", "Gemfile.lock")));
    private static final Pattern PIP = Pattern.compile("(?:python3? -m )?pip3? install .*-r +(\\S+)");

    /** Images that run as root unless they are told not to, whose programs have no need of it. */
    private static final Set<String> ROOTED = Set.of("node", "python", "golang", "ruby", "rust", "eclipse-temurin", "openjdk", "amazoncorretto",
            "debian", "ubuntu",
            "alpine", "maven", "gradle");
    /** Where the shell stays between Docker and what it starts, as measured: it does not on Alpine. */
    private static final Pattern STAYS = Pattern.compile("(?i).*(debian|ubuntu|slim|bookworm|bullseye|trixie|noble|jammy).*");
    private static final Set<String> DEBIAN = Set.of("node", "python", "golang", "ruby", "php", "debian", "ubuntu");
    private static final Pattern SECRETS = Pattern.compile("(?i)\\.env(\\.(?!example|sample|template|dist)[\\w.-]+)?|id_(rsa|ed25519|ecdsa)|[^/]+\\.pem|\\.npmrc|\\.pypirc|\\.netrc");
    private static final Set<String> HEAVY = Set.of("node_modules", ".git");

    private final Dockerfile file;
    private final Collection<String> there;
    private final List<String> ignored;
    private final List<Flaw> all = new ArrayList<>();

    private DockerfileCheck(Dockerfile file, Collection<String> there, String ignore) {
        this.file = file;
        this.there = there;
        this.ignored = ignore.lines().map(String::strip).filter(one -> !one.isEmpty() && !one.startsWith("#")).toList();
    }

    /**
     * @param there  the names in its folder, none when they are not known
     * @param ignore the text of {@code .dockerignore}, empty when there is none
     */
    public static List<Flaw> of(Dockerfile file, Collection<String> there, String ignore) {
        if (file.broken() != null) {
            return List.of();
        }
        DockerfileCheck check = new DockerfileCheck(file, there, ignore);
        check.steps();
        check.image();
        check.folder();
        List<Flaw> told = new ArrayList<>(check.all);
        told.sort(Comparator.comparingInt((Flaw one) -> one.grave() ? 0 : 1).thenComparing(Flaw::kind).thenComparing(one -> one.step().line()));
        return List.copyOf(told);
    }

    private void add(Kind kind, boolean grave, Step step, String what, String other, Cure cure) {
        all.add(new Flaw(kind, grave, step, what, other, cure));
    }

    // Line by line

    private void steps() {
        for (Step step : file.steps()) {
            if (!Dockerfile.WORDS.contains(step.word())) {
                String near = Dockerfile.WORDS.stream().filter(one -> Book.near(one, step.word())).findFirst().orElse("");
                add(Kind.UNKNOWN, true, step, step.word(), near, near.isEmpty() ? null : pen ->
                        pen.write(step, near + pen.raw(step).stripLeading().substring(step.word().length())));
                continue;
            }
            switch (step.word()) {
                case "FROM" -> base(step);
                case "RUN" -> run(step);
                case "COPY" -> copy(step);
                case "ENV", "ARG" -> step.pairs().forEach((name, value) -> {
                    if (!value.isEmpty() && !value.contains("$") && Known.secret(name, value)) {
                        add(Kind.SECRET, false, step, name, "", null);
                    }
                });
                case "MAINTAINER" -> add(Kind.OLD_WORD, false, step, "MAINTAINER", "", pen ->
                        pen.write(step, "LABEL org.opencontainers.image.authors=\""
                        + step.said().replace("\"", "") + "\""));
                default -> {
                }
            }
        }
    }

    private void base(Step step) {
        Stage stage = file.stages().get(step.stage());
        ImageName image = stage.from() >= 0 || stage.image().equals("scratch") || stage.image().contains("$") ? null : ImageName.of(stage.image());
        if (image != null && !stage.image().contains("@") && (image.tag().isEmpty() || image.tag().equals("latest"))) {
            add(Kind.NO_VERSION, false, step, stage.image(), "", null);
        }
    }

    private void copy(Step step) {
        String from = step.flags().getOrDefault("from", "");
        if (from.isEmpty() || from.contains("$")) {
            return;
        }
        Stage its = file.stage(from);
        if (its != null && its.index() < step.stage()) {
            return;
        }
        // Another name is an image to Docker: only one that looks like a stage was meant to be one.
        String near = file.stages().stream().filter(one -> one.index() < step.stage()).map(Stage::name)
                .filter(one -> !one.isEmpty() && Book.near(one, from))
                .findFirst().orElse("");
        if (!near.isEmpty()) {
            add(Kind.NO_STAGE, true, step, from, near, pen -> pen.write(step,
                    pen.raw(step).replaceFirst("--from=[\"']?" + Pattern.quote(from), "--from=" + near)));
        }
    }

    private void run(Step step) {
        List<String> commands = Dockerfile.commands(step);
        String said = String.join(" && ", commands);
        if (commands.size() == 1 && commands.get(0).matches("cd +[^&|;]+")) {
            String to = commands.get(0).substring(3).strip();
            add(Kind.CD, true, step, to, "", pen -> pen.write(step, "WORKDIR " + to));
            return;
        }
        boolean apt = said.matches("(?s).*(?<![\\w-])apt(-get)?( -\\S+)* install\\b.*");
        if (apt && !said.matches("(?s).*(?<![\\w-])apt(-get)?\\b[^&|;]*?( -\\w*y\\w*\\b| --yes| --assume-yes)[^&|;]*.*")) {
            add(Kind.ASKS, true, step, "apt-get install", "", pen -> pen.option(step, "apt(?:-get)?(?:[ \\t]+-\\S+)*[ \\t]+install", "-y"));
        }
        // What the other stages keep is thrown away with them.
        if (!file.kept(step.stage()) || step.flags().getOrDefault("mount", "").contains("type=cache")) {
            return;
        }
        if (apt && !said.contains("/var/lib/apt/lists")) {
            add(Kind.LISTS, false, step, "apt-get", "", pen -> pen.then(step, "rm -rf /var/lib/apt/lists/*"));
        } else if (said.matches("(?s).*(?<![\\w-])apk( -\\S+)* add\\b.*") && !said.contains("--no-cache") && !said.contains("/var/cache/apk")) {
            add(Kind.LISTS, false, step, "apk", "", pen -> pen.option(step, "(?<![\\w-])apk(?:[ \\t]+-\\S+)*[ \\t]+add", "--no-cache"));
        } else if (said.matches("(?s).*(?<![\\w-])pip3? install\\b.*") && !said.contains("--no-cache-dir") && !said.contains("pip cache purge")
                && file.facts("ENV").stream().noneMatch(one -> one.pairs().containsKey("PIP_NO_CACHE_DIR"))) {
            add(Kind.LISTS, false, step, "pip", "", pen -> pen.option(step, "(?<![\\w-])pip3?[ \\t]+install", "--no-cache-dir"));
        }
    }

    // The image that is made

    private void image() {
        Stage last = file.last();
        String image = file.image();
        ImageName name = ImageName.of(image);
        String program = name == null || image.equals("scratch") || image.contains("/") ? "" : image.replaceAll("[:@].*", "");
        for (String word : List.of("CMD", "ENTRYPOINT")) {
            List<Step> its = last.steps().stream().filter(one -> one.is(word)).toList();
            for (Step step : its.subList(0, Math.max(0, its.size() - 1))) {
                add(Kind.TWICE, false, step, word, "", pen -> pen.drop(step));
            }
            Step step = its.isEmpty() ? null : its.get(its.size() - 1);
            boolean stays = STAYS.matcher(image).matches() || DEBIAN.contains(program) && !image.contains("alpine");
            if (step != null && !step.list() && stays && !image.contains("alpine") && !step.said().matches("(?s)\\s*(exec\\s.*|.*[&|;].*)")) {
                boolean plain = !step.said().contains("$") && !step.said().contains("*");
                add(Kind.STOPS_LATE, false, step, step.said(), "", plain ? pen -> pen.list(step) : pen ->
                        pen.write(step, step.word() + " exec " + step.said()));
            }
        }
        Step user = file.fact("USER");
        if (ROOTED.contains(program) && (user == null || user.said().matches("(root|0)(:.*)?"))) {
            boolean node = program.equals("node");
            String made = image.contains("alpine") ? "RUN adduser -D app" : "RUN useradd --create-home app";
            add(Kind.ROOT, false, user == null ? last.base() : user, node ? "node" : "app", "", pen -> {
                if (!node) {
                    pen.after(last.base(), made);
                }
                pen.fact("USER", node ? "node" : "app");
            });
        }
        for (Stage stage : file.stages()) {
            fetched(stage);
        }
    }

    /** What a program needs is fetched after its code went in: each change of the code fetches it again. */
    private void fetched(Stage stage) {
        Step code = null;
        for (Step step : stage.steps()) {
            if (code == null && step.is("COPY") && step.sources().size() == 1 && step.sources().get(0).matches("\\./?")) {
                code = step;
            }
            if (code == null || !step.is("RUN")) {
                continue;
            }
            Step copy = code;
            String first = Dockerfile.commands(step).stream().findFirst().orElse("");
            Matcher pip = PIP.matcher(first);
            List<String> files = pip.matches() ? List.of(pip.group(1)) : FETCHES.stream().filter(one -> one.call().matcher(first).matches())
                    .map(Fetch::files)
                    .findFirst().orElse(List.of());
            if (!files.isEmpty()) {
                boolean known = there.isEmpty() || files.stream().allMatch(one -> one.contains("*") || there.contains(one));
                boolean plain = step.line() == step.end() && !copy.flags().containsKey("chmod");
                add(Kind.CODE_FIRST, false, step, first, "", known && plain ? pen -> pen.first(copy, step, files) : null);
                return;
            }
        }
    }

    // What stands beside it

    private void folder() {
        Set<String> gone = new LinkedHashSet<>();
        for (Step step : file.steps()) {
            for (String source : step.sources()) {
                if (source.matches("\\./?|\\*")) {
                    whole(step, gone);
                }
            }
        }
        if (there.isEmpty()) {
            return;
        }
        List<Step> copies = file.steps().stream().filter(one -> !one.sources().isEmpty()).toList();
        // Built from another folder, none of them would be here: one that is says that this is the folder.
        boolean here = copies.stream().flatMap(one -> one.sources().stream()).anyMatch(this::there);
        for (Step step : copies) {
            for (String source : step.sources()) {
                if (here && !source.matches(".*[*?\\[$].*") && !source.matches("\\./?") && !there(source)) {
                    add(Kind.NO_FILE, false, step, source, "", null);
                }
            }
        }
    }

    private boolean there(String source) {
        String its = source.replaceFirst("^(\\./|/)+", "");
        int slash = its.indexOf('/');
        return there.contains(slash < 0 ? its : its.substring(0, slash));
    }

    private void whole(Step step, Set<String> gone) {
        for (String name : there) {
            boolean secret = SECRETS.matcher(name).matches() && file.kept(step.stage());
            if ((secret || HEAVY.contains(name)) && !ignores(ignored, name) && gone.add(name)) {
                add(secret ? Kind.LEAKS : Kind.HEAVY, secret, step, name, "", null);
            }
        }
    }

    /** Whether {@code .dockerignore} leaves a name of the folder out: the last line that is about it decides. */
    static boolean ignores(List<String> lines, String name) {
        boolean out = false;
        for (String line : lines) {
            boolean back = line.startsWith("!");
            String its = (back ? line.substring(1) : line).strip().replaceFirst("^(\\*\\*/|\\./|/)+", "").replaceFirst("(/\\*\\*|/\\*|/)+$", "");
            StringBuilder like = new StringBuilder();
            for (char c : its.toCharArray()) {
                like.append(c == '*' ? "[^/]*" : c == '?' ? "[^/]" : Pattern.quote(String.valueOf(c)));
            }
            if (name.matches(like.toString())) {
                out = !back;
            }
        }
        return out;
    }

    public static boolean ignores(String text, String name) {
        return ignores(text.lines().map(String::strip).filter(one -> !one.isEmpty() && !one.startsWith("#")).toList(), name);
    }
}
