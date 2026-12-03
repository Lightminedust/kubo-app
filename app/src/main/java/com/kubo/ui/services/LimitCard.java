package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.model.services.Resource;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Pos;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Holding a service back without stopping it: the memory it may not go past and the share of the processor it may
 * use, drawn as walls that move with every choice. Only what changed is sent.
 */
final class LimitCard extends KuboCard {

    /** Sends one limit. The callback is called with null once it is set, or with what went wrong. */
    interface Setter {
        void set(Resource resource, String value, Consumer<String> done);
    }

    private static final String NONE = "infinity";
    private static final String OTHER = "other";
    private static final long MEGA = 1L << 20;

    private final LimitFlow flow = new LimitFlow();
    private final Setter setter;
    private final long used;
    private String memoryWas;
    private String cpuWas;
    private String memory;
    private String cpu;

    /**
     * @param memoryUsed  systemd's own value, in bytes
     * @param memoryLimit systemd's own value: bytes, or infinity
     * @param cpuLimit    "50 %", or null for none
     */
    LimitCard(String unit, String memoryUsed, String memoryLimit, String cpuLimit, Setter setter, Runnable onClose) {
        super(Glyph.Kind.SERVER, AMBER, unit, "", onClose);
        setMark(t("limits"));
        this.setter = setter;
        this.used = bytes(memoryUsed);
        memoryWas = written(memoryLimit);
        cpuWas = cpuLimit == null ? NONE : cpuLimit.replace(" ", "");
        memory = memoryWas;
        cpu = cpuWas;
        setPrefWidth(760);
        pin(flow);
        section(t("memory"), choices(Resource.MEMORY_MAX, List.of(NONE, "256M", "512M", "1G", "2G"), memoryWas,
                "768M", value -> {
                    memory = value;
                    redraw();
                }));
        section(t("processor"), choices(Resource.CPU_QUOTA, List.of(NONE, "25%", "50%", "100%", "200%"), cpuWas, "150%",
                value -> {
                    cpu = value;
                    redraw();
                }));
        secondary(t("cancel"), onClose);
        primary(t("apply"), this::apply);
        redraw();
    }

    /** Tiles for the usual values and one to write another. */
    private VBox choices(Resource resource, List<String> usual, String now, String prompt, Consumer<String> pick) {
        TextField other = new TextField(usual.contains(now) ? "" : now);
        other.getStyleClass().add("kfield");
        other.setPromptText(prompt);
        other.setPrefColumnCount(8);
        other.setMaxWidth(140);
        List<Option<String>> options = new ArrayList<>();
        for (String value : usual) {
            options.add(new Option<>(value, value.equals(NONE) ? Glyph.Kind.ARROWS : resource == Resource.MEMORY_MAX
                    ? Glyph.Kind.SERVER : Glyph.Kind.WRENCH, words(resource, value), null, value.equals(NONE) ? GREEN
                    : AMBER));
        }
        options.add(new Option<>(OTHER, Glyph.Kind.PLUS, t("another"), null, CYAN));
        HBox row = new HBox(other);
        row.setAlignment(Pos.CENTER_LEFT);
        boolean custom = !usual.contains(now);
        row.setVisible(custom);
        row.setManaged(custom);
        Choice<String> choice = new Choice<>(options, custom ? OTHER : now, value -> {
            boolean own = value.equals(OTHER);
            row.setVisible(own);
            row.setManaged(own);
            pick.accept(own ? other.getText().strip() : value);
            if (own) {
                other.requestFocus();
            }
        });
        other.textProperty().addListener((observable, before, text) -> pick.accept(text.strip()));
        return new VBox(8, choice, row);
    }

    private static String words(Resource resource, String value) {
        if (value.equals(NONE)) {
            return t("no limit");
        }
        if (resource == Resource.MEMORY_MAX) {
            return ServicesBoard.bytes(bytes(value)).replace(".0 ", " ").replace(",0 ", " ");
        }
        return switch (value) {
            case "25%" -> t("a quarter of a core");
            case "50%" -> t("half a core");
            case "100%" -> t("1 core");
            case "200%" -> t("{0} cores", 2);
            default -> value;
        };
    }

    private void redraw() {
        boolean memoryGood = Resource.MEMORY_MAX.accepts(memory);
        boolean cpuGood = Resource.CPU_QUOTA.accepts(cpu);
        flow.show(used, memoryGood && !memory.equals(NONE) ? bytes(memory) : -1, !memory.equals(memoryWas),
                cpuGood && !cpu.equals(NONE) ? Integer.parseInt(cpu.replace("%", "")) : -1, !cpu.equals(cpuWas));
        boolean changed = !memory.equals(memoryWas) || !cpu.equals(cpuWas);
        if (primaryButton() != null) {
            primaryButton().setDisable(!changed || !memoryGood || !cpuGood);
        }
        say(Tone.NOTE, !memoryGood ? memory.isEmpty() ? "" : t("memory: 512M, 2G") : !cpuGood ? cpu.isEmpty() ? ""
                : t("processor: 50%, 200%") : "");
    }

    private void apply() {
        say(Tone.WORKING, t("sending"));
        if (!memory.equals(memoryWas)) {
            String sent = memory;
            setter.set(Resource.MEMORY_MAX, sent, trouble -> {
                if (trouble != null) {
                    say(Tone.PROBLEM, trouble);
                    return;
                }
                memoryWas = sent;
                applyCpu();
            });
        } else {
            applyCpu();
        }
    }

    private void applyCpu() {
        if (cpu.equals(cpuWas)) {
            done();
            return;
        }
        String sent = cpu;
        setter.set(Resource.CPU_QUOTA, sent, trouble -> {
            if (trouble != null) {
                say(Tone.PROBLEM, trouble);
                return;
            }
            cpuWas = sent;
            done();
        });
    }

    private void done() {
        redraw();
        say(Tone.DONE, t("applied"));
        primaryButton().setDisable(true);
    }

    /** Only for the previews. */
    void chooseForPreview(String memory, String cpu) {
        this.memory = memory;
        this.cpu = cpu;
        redraw();
    }

    /** systemd's bytes as a person would have written them. */
    private static String written(String value) {
        long bytes = bytes(value);
        if (bytes <= 0) {
            return NONE;
        }
        if (bytes % (MEGA * 1024) == 0) {
            return bytes / (MEGA * 1024) + "G";
        }
        return bytes % MEGA == 0 ? bytes / MEGA + "M" : String.valueOf(bytes);
    }

    /** 512M, 2G, 1.5G or a plain number of bytes; -1 for anything that is not one. */
    private static long bytes(String value) {
        String text = value == null ? "" : value.strip();
        if (!text.matches("[0-9]{1,15}(\\.[0-9]+)?[KMGT]?")) {
            return -1;
        }
        char unit = text.charAt(text.length() - 1);
        int power = "KMGT".indexOf(unit) + 1;
        double number = Double.parseDouble(power > 0 ? text.substring(0, text.length() - 1) : text);
        double all = number * Math.pow(1024, power);
        return all > 1L << 50 ? -1 : (long) all;
    }
}
