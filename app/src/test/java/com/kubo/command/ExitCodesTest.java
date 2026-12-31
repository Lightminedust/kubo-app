package com.kubo.command;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ExitCodesTest {

    @Test
    void knowsThoseOfWindowsToo() {
        assertEquals(ExitCodes.known(127), ExitCodes.known(0x80070002));
        assertNotNull(ExitCodes.known(0xC0000005));
        assertNull(ExitCodes.known(3));
    }

    @Test
    void writesThemAsTheirSystemDoes() {
        assertEquals("3", ExitCodes.written(3));
        assertEquals("0x80040154", ExitCodes.written(0x80040154));
    }
}
