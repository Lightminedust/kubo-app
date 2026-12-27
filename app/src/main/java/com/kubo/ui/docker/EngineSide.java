package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.EngineCheck.Flaw;
import com.kubo.docker.EngineFile;
import com.kubo.i18n.Words;
import com.kubo.model.docker.ComposeFile.Log;
import com.kubo.ui.Sheet;
import com.kubo.ui.Sheet.Cell;
import com.kubo.ui.Sheet.Segments;
import com.kubo.ui.docker.EngineHands.Part;
import com.kubo.ui.docker.EngineHands.View;
import com.kubo.ui.drawn.PartRows;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import javafx.scene.Node;
import javafx.scene.control.TextField;

/** What Docker itself is set to. */
final class EngineSide extends PartRows<Part> {

    interface Work extends EngineHands {

        View view();

        /** @param key what is changed: the same one again takes the place of the change before */
        boolean change(String key, UnaryOperator<String> act);

        void rest();
    }

    private static final Log USUAL = new Log("", "", "");
    private static final Log OFF = new Log("none", "", "");
    private static final String ADDRESS = "[0-9a-fA-F:.]{3,45}";
    private static final String MIRROR = "https?://[^\\s/]+\\S*";

    private final Work work;

    EngineSide(Work work) {
        this.work = work;
    }

    void show(Part part) {
        boolean first = empty();
        show(first ? List.of(Part.values()) : null, part != null || !first ? part : usual());
    }

    @Override
    protected Part usual() {
        return Part.LOG;
    }

    private EngineFile file() {
        return work.view().file();
    }

    @Override
    protected Told told(Part part) {
        View view = work.view();
        return switch (part) {
            case FLAWS -> {
                List<Flaw> all = view.flaws();
                yield new Told(t("to fix"), all.size() == 1 ? EngineWords.said(all.get(0)) : String.valueOf(all.size()),
                        all.stream().anyMatch(Flaw::grave) ? BAD : WARN,
                        !all.isEmpty());
            }
            case LOG -> new Told(Words.context("engine", "logs"), EngineWords.log(file().log()));
            case PORTS -> new Told(t("ports"), EngineWords.opens(file()));
            case GOES -> new Told(t("restart"), file().on(EngineFile.GOES_ON) ? t("containers go on") : t("containers stop"));
            case NAMES -> new Told("dns", EngineWords.some(file().list("dns"), t("the one of the server")));
            case MIRRORS -> new Told(t("images"), EngineWords.some(file().list("registry-mirrors"), "docker hub"));
            case OTHERS -> new Told(t("others"), String.valueOf(others().size()), "", !others().isEmpty());
        };
    }

    private List<String> others() {
        return file().keys().stream().filter(one -> !EngineWords.TOLD.contains(one)).toList();
    }

    @Override
    protected void rest() {
        work.rest();
    }

    @Override
    protected Node last() {
        return null;
    }

    private void once(UnaryOperator<String> act) {
        once(() -> work.change("", act));
    }

    @Override
    protected List<Node> inside(Part part) {
        return switch (part) {
            case FLAWS -> work.view().flaws().stream().map(flaw -> {
                String cure = EngineWords.cure(flaw);
                return fault(EngineWords.said(flaw), flaw.grave(), cure == null ? t("see") : cure, () -> work.cure(flaw));
            }).toList();
            case LOG -> log();
            case PORTS -> List.of(quiet(t("one that does not say opens to")),
                    new Segments<>(List.of(new Cell<>("", t("everyone")), new Cell<>("127.0.0.1", t("this server only"))),
                            file().opensAt().equals("0.0.0.0") ? "" : file().opensAt(),
                            value -> once(text -> EngineFile.of(text).opensAt(value))));
            case GOES -> List.of(quiet(t("while docker restarts")),
                    new Segments<>(List.of(new Cell<>(false, t("they stop")), new Cell<>(true, t("they go on"))), file().on(EngineFile.GOES_ON),
                            value -> once(text -> value ? EngineFile.of(text).goesOn(true) : EngineFile.of(text).set(EngineFile.GOES_ON, null))));
            case NAMES -> list("dns", "1.1.1.1", ADDRESS);
            case MIRRORS -> list("registry-mirrors", "https://mirror.example.com", MIRROR);
            case OTHERS -> othersToo();
        };
    }

    private List<Node> log() {
        Log now = file().log();
        Log some = new Log("json-file", "10m", "3");
        Log more = new Log("json-file", "20m", "5");
        List<Cell<Log>> cells = new ArrayList<>(List.of(new Cell<>(USUAL, t("no limit")), new Cell<>(some, BoxWords.whole(30L << 20)),
                new Cell<>(more, BoxWords.whole(100L << 20)), new Cell<>(OFF, t("not kept"))));
        Log chosen = now == null || LogPaper.plain(now) && now.most().isEmpty() ? USUAL : now.off() ? OFF : cells.stream().map(Cell::value)
                .filter(one -> LogPaper.plain(now) && !one.most().isEmpty() && one.most().equals(now.most()) && one.files().equals(now.files()))
                .findFirst().orElse(now);
        if (chosen == now) {
            cells.add(new Cell<>(now, EngineWords.log(now)));
        }
        List<Node> nodes = new ArrayList<>();
        nodes.add(new Segments<>(cells, chosen, Math.min(4, cells.size()), value ->
                once(text -> EngineFile.of(text).log(value == USUAL ? null : value))));
        if (now != null && now.off()) {
            return nodes;
        }
        if (now != null && !now.most().isEmpty()) {
            TextField most = field("log.most", now.most(), "10m", 70, null);
            TextField files = field("log.files", now.files(), "1", 46, null);
            Runnable typed = () -> {
                boolean size = LimitSheet.size(most.getText().strip()) != null;
                boolean many = files.getText().isBlank() || number(files.getText(), 1000) > 0;
                wrong(most, !size);
                wrong(files, !many);
                if (size && many) {
                    work.change("log", text -> EngineFile.of(text).log(new Log(EngineFile.of(text).word("log-driver").isEmpty() ? "json-file"
                            : EngineFile.of(text).word("log-driver"),
                            most.getText().strip(), files.getText().strip())));
                }
            };
            most.textProperty().addListener((observable, before, text) -> typed.run());
            files.textProperty().addListener((observable, before, text) -> typed.run());
            nodes.add(line(title(t("each file")), most, quiet("×"), files));
        }
        String driver = now == null || now.driver().isEmpty() ? "json-file" : now.driver();
        List<Cell<String>> to = new ArrayList<>(List.of(new Cell<>("json-file", t("docker")), new Cell<>("journald", t("journal")),
                new Cell<>("syslog", "syslog")));
        if (to.stream().noneMatch(one -> one.value().equals(driver))) {
            to.add(new Cell<>(driver, driver));
        }
        nodes.add(line(title(t("kept by")), new Segments<>(to, driver, to.size(),
                value -> once(text -> EngineFile.of(text).log(value.equals("json-file") ? some : new Log(value, "", ""))))));
        return nodes;
    }

    private List<Node> list(String key, String prompt, String good) {
        List<Node> nodes = new ArrayList<>();
        List<String> all = file().list(key);
        for (int i = 0; i < all.size(); i++) {
            int at = i;
            TextField field = field(key + i, all.get(i), prompt, 0, null);
            field.textProperty().addListener((observable, before, text) -> {
                boolean right = text.strip().matches(good);
                wrong(field, !right);
                if (right && at < file().list(key).size()) {
                    List<String> next = new ArrayList<>(file().list(key));
                    next.set(at, text.strip());
                    work.change(key + at, its -> EngineFile.of(its).list(key, next));
                }
            });
            nodes.add(line(field, cross(() -> {
                List<String> next = new ArrayList<>(file().list(key));
                next.remove(at);
                once(text -> EngineFile.of(text).list(key, next));
            })));
        }
        nodes.add(created(prompt, key + ".new", good, t("add it"), its -> {
            List<String> next = new ArrayList<>(file().list(key));
            next.add(its);
            once(text -> EngineFile.of(text).list(key, next));
        }));
        return nodes;
    }

    private List<Node> othersToo() {
        List<Node> nodes = new ArrayList<>();
        for (String key : others()) {
            String said = file().at(key).isValueNode() ? file().at(key).asText() : file().at(key).toString();
            nodes.add(line(quiet(key), gap(), quiet(said.length() > 30 ? said.substring(0, 29) + "…" : said)));
        }
        nodes.add(Sheet.link(t("in the text"), work::text));
        return nodes;
    }
}
