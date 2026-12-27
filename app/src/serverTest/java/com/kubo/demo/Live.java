package com.kubo.demo;

import com.kubo.ui.files.ScreenDriver;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;

/**
 * A scene being written: Kubo stays open and does each line added to a file, one gesture a line, so what comes next is
 * looked at before it is decided. {@code click docker}, {@code clickin edit | StackView}, {@code words}, {@code shot 3}.
 */
final class Live {

    private Live() {
    }

    static void follow(Path lines, Path shots, Hand hand) throws Exception {
        Files.createDirectories(shots);
        hand.patience = 12;
        int done = 0;
        long last = System.currentTimeMillis();
        while (System.currentTimeMillis() - last < 900_000) {
            List<String> all = Files.exists(lines) ? Files.readAllLines(lines) : List.of();
            if (all.size() <= done) {
                Thread.sleep(120);
                continue;
            }
            String line = all.get(done++).strip();
            last = System.currentTimeMillis();
            if (line.equals("end")) {
                return;
            }
            try {
                if (!line.isEmpty()) {
                    one(line, shots, hand);
                }
                Demo.say("#" + done + " ok  " + line);
            } catch (Exception | AssertionError why) {
                Demo.say("#" + done + " BROKE  " + line + "  " + why);
            }
        }
    }

    private static void one(String line, Path shots, Hand hand) throws Exception {
        String verb = line.contains(" ") ? line.substring(0, line.indexOf(' ')) : line;
        String[] with = line.substring(verb.length()).strip().split(" \\| ");
        String first = with[0].replace("\\n", "\n");
        switch (verb) {
            case "click" -> {
                if (first.isEmpty()) {
                    hand.click();
                } else {
                    hand.click(first);
                }
            }
            case "clickin" -> hand.click(first, with[1]);
            case "clicknear" -> hand.clickNear(first, with[1]);
            case "node" -> hand.click(hand.node(first));
            case "style" -> hand.click(hand.styled(first));
            case "go" -> hand.go(first);
            case "goin" -> hand.goIn(first, with[1]);
            case "at" -> hand.move(Double.parseDouble(first), Double.parseDouble(with[1]));
            case "double" -> {
                hand.go(first);
                hand.doubleClick();
            }
            case "right" -> {
                hand.go(first);
                hand.rightClick();
            }
            case "see" -> hand.see(first);
            case "gone" -> hand.gone(first);
            case "close" -> hand.close();
            case "read" -> hand.read(Double.parseDouble(first));
            case "scroll" -> hand.scroll(Double.parseDouble(first));
            case "pick" -> hand.pick(first);
            case "after" -> hand.after(first);
            case "field" -> hand.fill(hand.field(first), with[1]);
            case "password" -> hand.fill(hand.password(), first);
            case "type" -> hand.type(first);
            case "press" -> hand.press(KeyCode.valueOf(first));
            case "ctrl" -> hand.press(KeyCode.valueOf(first), true);
            case "words" -> words(hand);
            case "shot" -> shot(hand, shots.resolve(first + ".png"));
            default -> throw new IllegalArgumentException("no gesture " + verb);
        }
    }

    /** What can be read in the window in front, and on what: a button, a drawing, a line, a field. */
    private static void words(Hand hand) throws Exception {
        Set<String> said = ScreenDriver.fx(() -> {
            Set<String> found = new LinkedHashSet<>();
            for (Node node : ScreenDriver.all(ScreenDriver.root(hand.front()))) {
                if (!ScreenDriver.shown(node)) {
                    continue;
                }
                if (node instanceof Canvas canvas && canvas.getWidth() > 60) {
                    String drawn = Drawn.whole(canvas).stream().map(word -> word.text().strip())
                            .filter(word -> !word.isEmpty()).distinct().collect(Collectors.joining(" · "));
                    if (!drawn.isEmpty()) {
                        found.add("  drawn " + canvas.getClass().getSimpleName() + "/"
                                + (canvas.getParent() == null ? "" : canvas.getParent().getClass().getSimpleName())
                                + ": " + drawn);
                    }
                } else if (node instanceof Labeled labeled && labeled.getText() != null
                        && !labeled.getText().isBlank()) {
                    found.add((node instanceof ButtonBase ? "  [" : "  ") + labeled.getText().replace("\n", "⏎")
                            + (node instanceof ButtonBase ? "]" : "") + (labeled.isDisabled() ? " off" : ""));
                } else if (node instanceof TextInputControl input) {
                    String text = input.getText() == null ? "" : input.getText();
                    found.add("  field “" + input.getPromptText() + "” "
                            + text.substring(0, Math.min(60, text.length())).replace("\n", "⏎"));
                }
            }
            return found;
        });
        said.forEach(Demo::say);
    }

    private static void shot(Hand hand, Path file) throws Exception {
        var image = ScreenDriver.fx(() -> hand.front().getScene().snapshot(null));
        try {
            javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(image, null), "png",
                    file.toFile());
        } catch (IOException e) {
            Demo.say("no picture: " + e);
        }
    }
}
