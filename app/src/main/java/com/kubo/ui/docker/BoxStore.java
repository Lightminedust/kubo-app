package com.kubo.ui.docker;

import com.kubo.model.docker.Mount;
import com.kubo.ui.Flow;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.text.Font;

/** What a container keeps, as it is named on the screen. */
final class BoxStore {

    private BoxStore() {
    }

    /** A volume without the name of its stack in front, a folder by its last two names. */
    static String name(Mount mount, String stack) {
        if (mount.isBind()) {
            String[] part = mount.source().split("/");
            return part.length <= 2 ? mount.source() : part[part.length - 1];
        }
        String volume = mount.volume();
        return !stack.isEmpty() && volume.startsWith(stack + "_") && volume.length() > stack.length() + 1 ? volume.substring(stack.length() + 1)
                : volume;
    }

    /** A name on as many lines as it needs, broken after what holds its parts together; what does not fit even so is cut. */
    static List<String> folded(String name, Font font, double room, int most) {
        List<String> lines = new ArrayList<>();
        String rest = name;
        while (lines.size() < most - 1 && Flow.width(rest, font) > room) {
            int fits = 1;
            while (fits < rest.length() && Flow.width(rest.substring(0, fits + 1), font) <= room) {
                fits++;
            }
            int cut = fits;
            for (int i = fits; i > fits / 3; i--) {
                if ("-_. ".indexOf(rest.charAt(i - 1)) >= 0) {
                    cut = i;
                    break;
                }
            }
            lines.add(rest.substring(0, cut).strip());
            rest = rest.substring(cut).strip();
        }
        lines.add(Flow.fit(rest, font, room));
        return List.copyOf(lines);
    }
}
