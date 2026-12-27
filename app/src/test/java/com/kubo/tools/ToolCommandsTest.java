package com.kubo.tools;

import com.kubo.model.tools.Tool;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolCommandsTest {

    @Test
    void readsWhichProbesAreThere() {
        assertEquals(Set.of(Tool.PING, Tool.WHOIS), ToolCommands.parseTools("@@tools\nping\nwhois\nsomething\n"));
        assertTrue(ToolCommands.parseTools("@@tools\n").isEmpty());
        assertTrue(ToolCommands.parseTools("").isEmpty());
    }

    @Test
    void theLastLookupNeverMakesItFail() {
        assertTrue(ToolCommands.DETECT.endsWith("true"));
        for (Tool tool : Tool.values()) {
            assertTrue(ToolCommands.DETECT.contains("command -v " + tool.binary() + " "), tool.binary());
        }
    }
}
