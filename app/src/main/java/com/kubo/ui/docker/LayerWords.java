package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Dockerfile;
import com.kubo.docker.Dockerfile.Again;
import com.kubo.docker.Dockerfile.Stage;
import com.kubo.docker.Dockerfile.Step;
import com.kubo.docker.DockerfileCheck.Flaw;
import com.kubo.docker.Installed;
import com.kubo.docker.Known;
import com.kubo.model.docker.Box;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import javafx.scene.paint.Color;

/** What the drawing of a Dockerfile and its settings say. */
final class LayerWords {

    private LayerWords() {
    }

    static String said(Flaw flaw) {
        String what = flaw.what();
        return switch (flaw.kind()) {
            case UNKNOWN -> t("{0} is unknown", what);
            case NO_STAGE -> t("no stage {0}", what);
            case ASKS -> t("asks a question nobody answers");
            case CD -> t("only for this line");
            case LEAKS -> t("{0} goes in", what);
            case HEAVY -> t("{0} goes in too", what);
            case SECRET -> t("{0} stays readable in the image", what);
            case TWICE -> t("only the last {0} counts", what);
            case NO_VERSION -> t("its version is not fixed");
            case STOPS_LATE -> t("killed instead of stopped");
            case CODE_FIRST -> t("fetched again at each change");
            case ROOT -> t("runs as root");
            case LISTS -> t("what {0} downloads stays in it", what);
            case NO_FILE -> t("{0} is not in the folder", what);
            case OLD_WORD -> t("{0} is no longer used", what);
        };
    }

    /** What puts it right, null when somebody has to choose. */
    static String cure(Flaw flaw) {
        return switch (flaw.kind()) {
            case LEAKS, HEAVY -> t("leave it out");
            case SECRET, NO_FILE, NO_VERSION -> null;
            case UNKNOWN, NO_STAGE -> flaw.cure() == null ? null : t("write {0}", flaw.other());
            case ASKS -> t("say yes");
            case CD -> t("for what follows too");
            case TWICE -> t("take it out");
            case OLD_WORD -> t("into a label");
            case STOPS_LATE -> t("without a shell");
            case CODE_FIRST -> t("fetch it before");
            case ROOT -> t("as {0}", flaw.what());
            case LISTS -> t("keep nothing");
        };
    }

    static Color ink(Flaw flaw) {
        return flaw.grave() ? FineSigns.FAULT : MapSigns.AMBER;
    }

    /** The name of a stage, or what it is there for. */
    static String name(Dockerfile file, Stage stage) {
        return !stage.name().isEmpty() ? stage.name() : stage == file.last() ? t("the image") : t("stage {0}", stage.index() + 1);
    }

    /** What a line does, in the words it is written in: what matters, then what goes with it. */
    static String[] line(Step step, String raw) {
        if (step.is("RUN")) {
            Installed its = Installed.of(step, raw);
            if (its != null && !its.packages().isEmpty()) {
                return new String[]{its.packages().stream().map(Installed.Package::name).collect(Collectors.joining(", ")), its.tool()};
            }
            List<String> commands = Dockerfile.commands(step);
            return new String[]{commands.isEmpty() ? step.said() : commands.get(0), commands.size() > 1 ? "+" + (commands.size() - 1) : ""};
        }
        if (step.is("COPY", "ADD") && step.words().size() > 1) {
            String to = "→ " + step.to();
            String from = step.sources().isEmpty() ? String.join(", ", step.words().subList(0, step.words().size() - 1)) + " " : "";
            return new String[]{from + to, ""};
        }
        if (step.is("ENV", "LABEL", "ARG")) {
            Map<String, String> pairs = step.pairs();
            Map.Entry<String, String> first = pairs.isEmpty() ? null : pairs.entrySet().iterator().next();
            if (first == null) {
                return new String[]{step.said(), ""};
            }
            String value = Known.secret(first.getKey(), first.getValue()) ? "••••" : BenchWords.shown(first.getValue());
            return new String[]{first.getKey(), (value + (pairs.size() > 1 ? "  +" + (pairs.size() - 1) : "")).strip()};
        }
        return new String[]{step.said(), ""};
    }

    static String word(Step step) {
        return step.word().toLowerCase(Locale.ROOT);
    }

    /** What makes a line run again. */
    static String again(Dockerfile file, List<Again> all, Step step) {
        Again again = all.get(step.index());
        if (again != Again.FILES) {
            return again == Again.NEVER ? t("kept from one build to the next") : t("runs again at each change");
        }
        List<String> files = file.steps().stream().filter(one -> one.index() <= step.index() && one.stage() == step.stage())
                .flatMap(one -> one.sources().stream()).distinct()
                .toList();
        return files.isEmpty() ? t("kept from one build to the next") : t("runs again when {0} changes", String.join(", ", files));
    }

    /** What it starts, as it would be typed. */
    static String starts(Dockerfile file) {
        Step entry = file.fact("ENTRYPOINT");
        Step command = file.fact("CMD");
        String all = (entry == null ? "" : typed(entry)) + (command == null ? "" : " " + typed(command));
        return all.isBlank() ? t("what its base starts") : all.strip();
    }

    static String typed(Step step) {
        return step.list() ? step.words().stream().map(one -> one.matches("[^\\s\"']+") ? one : "\"" + one + "\"").collect(Collectors.joining(" "))
                : step.said();
    }

    static String user(Dockerfile file) {
        Step user = file.fact("USER");
        return user == null ? t("whoever its base says") : user.said();
    }

    /** Which page or command says that it is well, short; empty when nobody asks. */
    static String health(Dockerfile file) {
        Step health = file.fact("HEALTHCHECK");
        if (health == null || health.said().equalsIgnoreCase("NONE")) {
            return "";
        }
        java.util.regex.Matcher page = java.util.regex.Pattern.compile("https?://[^/\\s'\"]+(/[^\\s'\"]*)?").matcher(health.said());
        return page.find() ? page.group(1) == null ? "/" : page.group(1) : health.said().replaceFirst("(?i)^CMD\\s+", "");
    }

    static String image(String image) {
        String bare = Box.bare(image);
        int slash = bare.indexOf('/');
        return slash > 0 && (bare.substring(0, slash).contains(".") || bare.substring(0, slash).contains(":")) ? bare.substring(slash + 1) : bare;
    }

    static String version(String image) {
        return image.equals("scratch") ? "" : Box.tag(image);
    }

    /** How many lines run again. */
    static String again(int some, int all) {
        return some == 0 ? t("nothing runs again") : all == 1 ? t("the only line runs again") : t("{0} of {1} lines run again", some, all);
    }
}
