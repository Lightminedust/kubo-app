package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.databases.redis.Value;
import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Said;
import com.kubo.ui.Figures;
import com.kubo.ui.Sheet;
import com.kubo.ui.files.Insight;
import com.kubo.ui.files.YamlLook;
import com.kubo.ui.files.YamlPane;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.zip.GZIPInputStream;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** What a key holds when it is one text: written in place, a document set out line by line and put back as it was kept. */
final class TextPane extends VBox implements Insight {

    /** What the text is found to be. */
    enum Kind { DOCUMENT, NUMBER, WORDS, PRESSED, BYTES }

    private static final ObjectMapper MAPPER = new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    private final Label what = Sheet.quiet("");
    private final Button turn = Sheet.link("", this::turn);
    private final HBox count = new HBox(14, Sheet.link("\u2212 1", () -> step(-1)), Sheet.link("+ 1", () -> step(1)));
    private final Label state = new Label();
    private final Button undo = Sheet.link(t("as it was"), this::reset);
    private final Button save = new Button(t("save"));
    private Consumer<String> onSave;
    private LongConsumer onStep;

    private YamlPane pane;
    private Kind kind = Kind.WORDS;
    /** The document takes more than one line where it is kept. */
    private boolean aired;
    private boolean setOut;
    private boolean module;
    private boolean locked;
    private String kept = "";
    private String shown = "";
    private String text = "";
    private List<Fault> faults = List.of();

    TextPane() {
        super(10);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox head = new HBox(16, what, gap, count, turn);
        head.setAlignment(Pos.CENTER_LEFT);
        save.getStyleClass().addAll("kprimary", "bench-apply");
        save.setMnemonicParsing(false);
        save.setMinWidth(Region.USE_PREF_SIZE);
        save.setOnAction(event -> send());
        state.getStyleClass().add("bench-count");
        Region wide = new Region();
        HBox.setHgrow(wide, Priority.ALWAYS);
        HBox foot = new HBox(16, state, undo, wide, save);
        foot.setAlignment(Pos.CENTER_LEFT);
        foot.getStyleClass().add("bench-foot");
        foot.setMinHeight(46);
        getChildren().addAll(head, new Region(), foot);
        setMinSize(0, 0);
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.S && event.isShortcutDown()) {
                send();
                event.consume();
            }
        });
    }

    /** @param onSave gets the text to keep; @param onStep gets what to add to a number */
    void setHands(Consumer<String> onSave, LongConsumer onStep) {
        this.onSave = onSave;
        this.onStep = onStep;
    }

    /** @param part how many bytes there are in all when only the start was read, 0 for all of it */
    void show(Value value, long part) {
        module = value instanceof Value.Json;
        byte[] bytes = value instanceof Value.Text its ? its.bytes() : value instanceof Value.Json its ? its.text().getBytes(StandardCharsets.UTF_8)
                : new byte[0];
        String said = Value.text(bytes);
        String open = said == null ? opened(bytes) : null;
        kind = open != null ? Kind.PRESSED : said == null ? Kind.BYTES : said.matches("-?\\d{1,18}") ? Kind.NUMBER : part == 0
                && document(said) != null
                ? Kind.DOCUMENT : Kind.WORDS;
        kept = open != null ? open : said == null ? Value.shown(bytes) : said;
        locked = said == null || part > 0;
        aired = kind == Kind.DOCUMENT && kept.strip().contains("\n");
        setOut = kind == Kind.DOCUMENT && !aired;
        String its = switch (kind) {
            case DOCUMENT -> "json";
            case NUMBER -> t("a number");
            case WORDS -> t("a text");
            case PRESSED -> t("a compressed text, open here");
            case BYTES -> t("bytes");
        };
        what.setText(its + "  ·  " + (part > 0 ? t("the start of {0}", Figures.bytes(part)) : Figures.bytes(bytes.length)));
        pane = new YamlPane(this, this::typed);
        pane.setReadOnly(locked);
        VBox.setVgrow(pane, Priority.ALWAYS);
        getChildren().set(1, pane);
        put(setOut ? aired(kept) : kept);
        pane.text(shown);
        busy(false);
    }

    private void put(String its) {
        shown = its;
        text = its;
        check();
    }

    boolean dirty() {
        return pane != null && !text.equals(shown);
    }

    /** It is being sent: nothing more is until it is told how that went. */
    void busy(boolean on) {
        save.setDisable(on || !dirty() || faults.stream().anyMatch(Fault::grave));
        Sheet.show(save, !locked);
        Sheet.show(undo, !locked && dirty() && !on);
        Sheet.show(count, kind == Kind.NUMBER && !locked && !dirty());
        count.setDisable(on);
        Sheet.show(turn, kind == Kind.DOCUMENT);
        turn.setText(setOut ? t("as it is kept") : t("set out"));
        state.setText(!dirty() ? "" : faults.isEmpty() ? t("not saved") : t("line {0}: {1}", faults.get(0).line(), faults.get(0).words()));
    }

    private void typed(String now) {
        text = now;
        check();
        pane.told();
        busy(false);
    }

    private void check() {
        faults = List.of();
        if (kind == Kind.DOCUMENT || module) {
            try {
                MAPPER.readTree(text);
                if (text.isBlank()) {
                    faults = List.of(new Fault(1, true, t("it cannot be empty"), "", null));
                }
            } catch (JsonProcessingException wrong) {
                int line = wrong.getLocation() == null ? 1 : Math.max(1, wrong.getLocation().getLineNr());
                // A program that reads it would break on it. What Redis keeps by itself is refused; elsewhere it is somebody's choice.
                faults = List.of(new Fault(line, module, t("this is not json any more"), "", null));
            }
        }
    }

    /** The document line by line, or the way it is kept. */
    private void turn() {
        pane.rest(this::typed);
        JsonNode its = document(text);
        if (its == null) {
            pane.go(faults.isEmpty() ? 1 : faults.get(0).line());
            return;
        }
        boolean was = dirty();
        setOut = !setOut;
        String now = setOut ? aired(text) : was ? pressed(text) : kept;
        shown = setOut ? aired(kept) : kept;
        text = now;
        pane.text(now);
        check();
        pane.told();
        busy(false);
    }

    private void reset() {
        text = shown;
        pane.text(shown);
        check();
        pane.told();
        busy(false);
    }

    private void send() {
        if (locked) {
            return;
        }
        pane.rest(this::typed);
        if (!dirty() || onSave == null || faults.stream().anyMatch(Fault::grave)) {
            return;
        }
        busy(true);
        // Kept on one line before, it is again: whoever compares it would see another one.
        onSave.accept(kind == Kind.DOCUMENT && !aired && faults.isEmpty() ? pressed(text) : text);
    }

    private void step(long by) {
        if (onStep != null) {
            busy(true);
            onStep.accept(by);
        }
    }

    static JsonNode document(String text) {
        String its = text.strip();
        if (!its.startsWith("{") && !its.startsWith("[")) {
            return null;
        }
        try {
            return MAPPER.readTree(its);
        } catch (JsonProcessingException noDocument) {
            return null;
        }
    }

    static String aired(String text) {
        JsonNode its = document(text);
        if (its == null) {
            return text;
        }
        DefaultPrettyPrinter lines = new DefaultPrettyPrinter() {
            @Override
            public DefaultPrettyPrinter createInstance() {
                return this;
            }

            @Override
            public void writeObjectFieldValueSeparator(com.fasterxml.jackson.core.JsonGenerator out) throws IOException {
                out.writeRaw(": ");
            }
        };
        DefaultIndenter each = new DefaultIndenter("  ", "\n");
        lines.indentObjectsWith(each);
        lines.indentArraysWith(each);
        try {
            return MAPPER.writer(lines).writeValueAsString(its);
        } catch (JsonProcessingException never) {
            return text;
        }
    }

    private static String pressed(String text) {
        JsonNode its = document(text);
        return its == null ? text : its.toString();
    }

    /** The text in a compressed one, null when it is none. */
    private static String opened(byte[] bytes) {
        if (bytes.length < 18 || (bytes[0] & 0xff) != 0x1f || (bytes[1] & 0xff) != 0x8b) {
            return null;
        }
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
            String its = Value.text(in.readNBytes(1 << 20));
            return its == null ? null : aired(its);
        } catch (IOException broken) {
            return null;
        }
    }

    @Override
    public YamlLook look() {
        return kind == Kind.DOCUMENT || module || kind == Kind.PRESSED && document(kept) != null ? YamlLook.JSON : YamlLook.PLAIN;
    }

    @Override
    public Ask ask(String text, int caret) {
        return null;
    }

    @Override
    public Said said(String text, int caret) {
        return null;
    }

    @Override
    public List<Fault> faults() {
        return faults;
    }

    /** Only for the previews. */
    void settle(int caret) {
        pane.settle(caret);
    }
}
