package com.kubo.tools;

import com.kubo.model.tools.Tool;

import java.util.EnumSet;
import java.util.Set;

/** Which of the {@link Tool}s a server has. */
public final class ToolCommands {

    /** Which of them are there, in one round trip. */
    public static final String DETECT = detect();

    private ToolCommands() {
    }

    private static String detect() {
        StringBuilder command = new StringBuilder("echo '@@tools'; ");
        for (Tool tool : Tool.values()) {
            command.append("command -v ").append(tool.binary())
                    .append(" >/dev/null 2>&1 && printf '%s\\n' ").append(tool.binary()).append("; ");
        }
        // Always ends well: the exit code of the last lookup says nothing about whether the answer is usable.
        return command.append("true").toString();
    }

    /**
     * The tools present, from the answer to {@link #DETECT}.
     */
    public static Set<Tool> parseTools(String output) {
        Set<Tool> found = EnumSet.noneOf(Tool.class);
        String block = com.kubo.network.LinkCommands.section(output, "tools");
        for (String line : block.split("\\R")) {
            String name = line.strip();
            for (Tool tool : Tool.values()) {
                if (tool.binary().equals(name)) {
                    found.add(tool);
                }
            }
        }
        return found;
    }
}
