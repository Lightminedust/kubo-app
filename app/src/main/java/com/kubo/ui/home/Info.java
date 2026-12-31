package com.kubo.ui.home;

import com.kubo.health.Gauge.Tone;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One thing a screen has to tell on the home: a figure, and what it counts.
 *
 * @param figure what is written large, empty for plain words
 * @param words  what stands under it, and {@code more} a quieter line under that
 * @param share  how full it is, from 0 to 1; negative when that means nothing for it
 * @param opens  what a click opens while it is told
 */
record Info(String figure, String words, String more, Tone tone, double share, String opens) {

    /** An amount at the head of a sentence, with its unit: "9 containers", "4.2 GB free". */
    private static final Pattern COUNTED = Pattern.compile("^(\\d[\\d.,:]*(?:\\s?(?:%|[KMGT]?[oB])(?=\\s))?)\\s+(\\S.*)$");

    /** These words, the figure they begin with set apart. */
    static Info of(String said, Tone tone, String opens) {
        Matcher counted = COUNTED.matcher(said);
        return counted.matches() ? new Info(counted.group(1), counted.group(2), "", tone, -1, opens) : new Info("", said, "", tone, -1, opens);
    }

    Info more(String more) {
        return new Info(figure, words, more, tone, share, opens);
    }

    Info full(double share) {
        return new Info(figure, words, more, tone, share, opens);
    }
}
