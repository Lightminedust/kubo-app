package com.kubo.model.packages;

import java.time.LocalDate;

/**
 * Until when this version of the system gets its corrections, as the system itself has it written.
 *
 * @param until  the end for everybody
 * @param longer the end of what comes after it, for those who take it; null when there is none
 */
public record Support(LocalDate until, LocalDate longer) {
}
