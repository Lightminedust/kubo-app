package com.kubo.ui.github;

import static com.kubo.i18n.Words.t;

import com.kubo.github.Git;
import com.kubo.github.GitHubService;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Worn;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What GitHub counts about a repository: who starred, forked and watches it, how many gave code to it, what it is
 * written in, and who came to look or clone it over the last two weeks, day by day.
 */
final class RepoStats extends VBox {

    private static final Color[] LANGUAGE = {Color.web("#35e8ff"), Color.web("#35e0a1"), Color.web("#ffb347"),
            Color.web("#b58cff"), Color.web("#ff6b9a"), Color.web("#8a8ca0")};

    RepoStats(GitHubService.Stats stats, Instant now, java.util.function.Consumer<String> browse) {
        super(14);
        setPadding(new Insets(6, 0, 4, 0));

        HBox numbers = new HBox(0);
        numbers.getChildren().addAll(number(stats.stars(), t("stars"), KuboCard.AMBER),
                number(stats.forks(), t("forks"), KuboCard.VIOLET),
                number(stats.watchers(), t("watching"), KuboCard.CYAN),
                number(stats.openIssues(), t("open issues"), stats.openIssues() > 0 ? KuboCard.AMBER : KuboCard.GREY),
                number(stats.contributors(), t("contributors"), KuboCard.GREEN));
        getChildren().add(numbers);

        if (!stats.languages().isEmpty()) {
            getChildren().add(languages(stats.languages()));
        }

        if (stats.views() != null || stats.clones() != null) {
            HBox traffic = new HBox(28);
            if (stats.views() != null) {
                traffic.getChildren().add(traffic(t("views"), stats.views(), KuboCard.CYAN));
            }
            if (stats.clones() != null) {
                traffic.getChildren().add(traffic(t("clones"), stats.clones(), KuboCard.GREEN));
            }
            getChildren().add(traffic);
        } else {
            getChildren().add(Parts.muted(t("visits: only those who may push see them")));
        }

        FlowPane facts = new FlowPane(8, 6);
        if (!stats.visibility().isBlank()) {
            facts.getChildren().add(KuboCard.fact(t("seen by"), t(stats.visibility())));
        }
        String license = stats.license();
        facts.getChildren().add(KuboCard.fact(t("licence"), license.isBlank() ? t("none")
                : license.equals("NOASSERTION") ? t("its own") : license));
        facts.getChildren().add(KuboCard.fact(t("size"), Parts.bytes(stats.sizeKb() * 1024)));
        if (stats.created() != null) {
            facts.getChildren().add(KuboCard.fact(t("made"), Git.age(stats.created(), now)));
        }
        if (stats.pushed() != null) {
            facts.getChildren().add(KuboCard.fact(t("pushed"), Git.age(stats.pushed(), now)));
        }
        if (!stats.parent().isBlank()) {
            facts.getChildren().add(KuboCard.fact(t("fork of"), stats.parent()));
        }
        if (stats.archived()) {
            facts.getChildren().add(KuboCard.pill(t("archived"), KuboCard.AMBER));
        }
        if (stats.source() == GitHubService.Source.SERVER) {
            facts.getChildren().add(KuboCard.pill(t("through the server's gh"), KuboCard.GREY));
        }
        getChildren().add(facts);

        if (!stats.topics().isEmpty()) {
            FlowPane topics = new FlowPane(6, 6);
            for (String topic : stats.topics()) {
                topics.getChildren().add(KuboCard.mono(topic));
            }
            getChildren().add(topics);
        }
        if (!stats.homepage().isBlank() && stats.homepage().startsWith("https://")) {
            getChildren().add(KuboCard.smallQuiet(stats.homepage(), () -> browse.accept(stats.homepage())));
        }
    }

    private static Node number(int value, String words, Color colour) {
        Label count = new Label(value < 0 ? "—" : String.format(Locale.ROOT, "%,d", value).replace(',', ' '));
        Worn.style(count, "-fx-font-family: 'Consolas'; -fx-font-size: 22px; -fx-text-fill: "
                + KuboCard.hex(value <= 0 ? KuboCard.GREY : KuboCard.terminal(colour)) + ";");
        Label said = new Label(words);
        said.getStyleClass().add("home-muted");
        count.setMinWidth(Region.USE_PREF_SIZE);
        said.setMinWidth(Region.USE_PREF_SIZE);
        VBox box = new VBox(0, count, said);
        box.setPadding(new Insets(0, 26, 0, 0));
        return box;
    }

    /** One thin strip shared out by bytes of code, the names under it. It takes the width it is given. */
    private static Node languages(Map<String, Long> languages) {
        long total = Math.max(1, languages.values().stream().mapToLong(Long::longValue).sum());
        javafx.scene.layout.GridPane strip = new javafx.scene.layout.GridPane();
        strip.setHgap(2);
        strip.setMinWidth(0);
        strip.setMaxWidth(Double.MAX_VALUE);
        List<Node> names = new ArrayList<>();
        List<Map.Entry<String, Long>> shown = new ArrayList<>();
        long others = 0;
        for (Map.Entry<String, Long> language : languages.entrySet()) {
            if (shown.size() < LANGUAGE.length - 1) {
                shown.add(language);
            } else {
                others += language.getValue();
            }
        }
        if (others > 0) {
            shown.add(Map.entry(t("others"), others));
        }
        int column = 0;
        for (int i = 0; i < shown.size(); i++) {
            double share = shown.get(i).getValue() / (double) total;
            Color colour = i < shown.size() - 1 || others == 0 ? LANGUAGE[Math.min(i, LANGUAGE.length - 1)]
                    : LANGUAGE[LANGUAGE.length - 1];
            Region bar = new Region();
            bar.setMinSize(1, 4);
            bar.setPrefHeight(4);
            bar.setMaxWidth(Double.MAX_VALUE);
            Worn.style(bar, "-fx-background-color: " + KuboCard.hex(colour) + ";");
            javafx.scene.layout.ColumnConstraints width = new javafx.scene.layout.ColumnConstraints();
            width.setPercentWidth(Math.max(0.4, share * 100));
            strip.getColumnConstraints().add(width);
            strip.add(bar, column++, 0);
            if (share >= 0.005) {
                names.add(languageName(shown.get(i).getKey(), share, colour));
            }
        }
        FlowPane legend = new FlowPane(16, 4);
        legend.getChildren().addAll(names);
        VBox box = new VBox(6, strip, legend);
        box.setMinWidth(0);
        return box;
    }

    private static Node languageName(String name, double share, Color colour) {
        Region dot = new Region();
        dot.setMinSize(6, 6);
        dot.setMaxSize(6, 6);
        Worn.style(dot, "-fx-background-color: " + KuboCard.hex(colour) + ";");
        Label words = new Label(name.toLowerCase(Locale.ROOT) + "  " + percent(share));
        words.getStyleClass().add("home-muted");
        HBox row = new HBox(6, dot, words);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static String percent(double share) {
        return share < 0.01 ? "<1 %" : Math.round(share * 100) + " %";
    }

    /** Fourteen days as fourteen thin bars, the total and the people over them. */
    private static Node traffic(String words, GitHubService.Traffic traffic, Color colour) {
        Label title = new Label(words + "  " + traffic.count() + "  ·  " + (traffic.uniques() == 1
                ? t("1 person") : t("{0} people", traffic.uniques())));
        title.getStyleClass().add("home-muted");
        double width = 14 * 12.0;
        double height = 34;
        Canvas bars = Worn.still(new Canvas(width, height + 12), g -> days(g, traffic, colour, width, height));
        return new VBox(6, title, bars);
    }

    private static void days(Brush g, GitHubService.Traffic traffic, Color colour, double width, double height) {
        int most = traffic.days().stream().mapToInt(Integer::intValue).max().orElse(0);
        g.setStroke(Color.web("#262633"));
        g.setLineWidth(1);
        g.strokeLine(0, height + 0.5, width, height + 0.5);
        List<Integer> shown = traffic.days().size() > 14 ? traffic.days().subList(traffic.days().size() - 14,
                traffic.days().size()) : traffic.days();
        int offset = 14 - shown.size();
        for (int i = 0; i < shown.size(); i++) {
            int value = shown.get(i);
            double x = (offset + i) * 12.0 + 3;
            double h = most == 0 ? 0 : value / (double) most * (height - 4);
            g.setFill(value == 0 ? Color.web("#2a2a36") : KuboCard.terminal(colour));
            g.fillRect(x, height - Math.max(1, h), 6, Math.max(1, h));
        }
        g.setFill(Color.web("#5c5e72"));
        g.setFont(Font.font("Consolas", 9.5));
        g.setTextAlign(javafx.scene.text.TextAlignment.LEFT);
        g.fillText(t("14 days"), 0, height + 11);
        g.setTextAlign(javafx.scene.text.TextAlignment.RIGHT);
        g.fillText(t("today"), width, height + 11);
    }
}
