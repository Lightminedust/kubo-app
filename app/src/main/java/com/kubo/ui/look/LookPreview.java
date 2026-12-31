package com.kubo.ui.look;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Draws the backdrops of the home into pictures. */
public final class LookPreview {

    private LookPreview() {
    }

    public static void main(String[] args) {
        Application.launch(Shots.class, args);
    }

    /** What the shell tells in the pictures: a machine nobody has. */
    static final Facts SHOP = new Facts("shop-prod-01", List.of("Debian GNU/Linux 12 (bookworm)", "allumé depuis 41 j"),
            List.of(new Facts.Gauge("processeur", 0.23, "23 %"), new Facts.Gauge("mémoire", 0.61, "9,8 / 16 Go"), new Facts.Gauge("disque /", 0.91, "91 %")),
            List.of(new Facts.Taker("shop-db", "7 %", "1,1 Go"), new Facts.Taker("shop-search", "4 %", "820 Mo"), new Facts.Taker("mariadb", "2 %", "410 Mo"),
                    new Facts.Taker("shop-front", "3 %", "184 Mo"), new Facts.Taker("docker", "1 %", "96 Mo")));

    public static final class Shots extends Application {
        @Override
        public void start(Stage stage) throws Exception {
            Path output = Path.of(getParameters().getRaw().get(0));
            Files.createDirectories(output);
            Map<String, Backdrop> all = new LinkedHashMap<>();
            all.put("night", new NightDrop());
            all.put("cat", new CatDrop());
            all.put("snow", new SnowDrop());
            all.put("shell", new ShellDrop(() -> SHOP));
            all.put("ascii", new AsciiDrop());
            all.put("fuji", new FujiDrop());
            all.put("planet", new PlanetDrop());
            all.put("city", new CityDrop());
            all.put("plain", new PlainDrop());
            all.put("creepy", new HauntDrop());
            all.put("gemmie", new SlashDrop());
            for (int hour : new int[]{3, 7, 13, 19}) {
                all.put("macos" + hour, new WavesDrop(() -> java.time.LocalTime.of(hour, hour == 7 ? 30 : 0)));
            }
            Map<String, String> inks = Map.ofEntries(Map.entry("night", "#a736ff"), Map.entry("cat", "#ffffff"), Map.entry("snow", "#6fb9ff"), Map.entry("shell", "#4fd08a"),
                    Map.entry("ascii", "#35c9c0"), Map.entry("fuji", "#ff6f91"), Map.entry("planet", "#6d83ff"), Map.entry("city", "#4f8dff"), Map.entry("plain", "#a736ff"),
                    Map.entry("creepy", "#e6dfcf"), Map.entry("gemmie", "#f0ede6"));
            for (Map.Entry<String, Backdrop> one : all.entrySet()) {
                if (!one.getKey().matches(System.getProperty("kubo.only", ".*"))) {
                    continue;
                }
                double w = Double.parseDouble(System.getProperty("look.wide", "1365"));
                double h = Double.parseDouble(System.getProperty("look.tall", "663"));
                double unit = Math.min(200, (h - 62 - 116 - 28) / 3);
                double left = 100 + 2 * unit + 14 + 24;
                Ground ground = new Ground(w, h, left, 62, w - 2 * left, 3 * unit + 28, Color.web(inks.getOrDefault(one.getKey(), "#0a84ff")), 1, false);
                Canvas canvas = new Canvas(w, h);
                for (String its : new String[] {"BebasNeue-Regular"}) {
                    javafx.scene.text.Font.loadFont(LookPreview.class.getResourceAsStream("/com/kubo/ui/fonts/" + its + ".ttf"), 12);
                }
                double time = Double.parseDouble(System.getProperty("look.time", "22"));
                Brush.of(canvas).setTextBaseline(VPos.CENTER);
                one.getValue().still(Brush.of(canvas), ground);
                if (Boolean.getBoolean("look.touched")) {
                    one.getValue().live(Brush.of(new Canvas(w, h)), ground, time - 0.1);
                    one.getValue().look(Double.parseDouble(System.getProperty("look.x", "300")), Double.parseDouble(System.getProperty("look.y", "100")));
                    for (int i = 0; i < 20; i++) {
                        one.getValue().live(Brush.of(new Canvas(w, h)), ground, time - 0.1 + i * 0.05);
                    }
                }
                one.getValue().live(Brush.of(canvas), ground, time);
                WritableImage image = canvas.snapshot(null, null);
                ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", output.resolve(one.getKey() + ".png").toFile());
                System.out.println("Wrote " + one.getKey());
            }
            Platform.exit();
        }
    }
}
