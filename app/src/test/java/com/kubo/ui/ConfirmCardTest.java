package com.kubo.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

class ConfirmCardTest {

    @Test
    void theCardClosesOnceItIsDoneAndStaysWithWhatWentWrong() {
        List<String> said = new ArrayList<>();
        Consumer<String> told = ConfirmCard.closing(trouble -> said.add("says " + trouble), () -> said.add("closes"));

        told.accept("the snapshot is gone");
        assertEquals(List.of("says the snapshot is gone"), said);

        told.accept(null);
        assertEquals(List.of("says the snapshot is gone", "closes"), said);
    }
}
