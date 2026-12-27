package com.kubo.model.docker;

/**
 * Something to put right, found in what was read.
 *
 * @param box    the container it is about, null for the server itself
 * @param figure what there is to count of it: how many times, a port, a size, a code
 * @param said   what the container, its check or Docker said of it, in their own words; empty when nothing
 */
public record Trouble(Kind kind, Box box, long figure, String said) {

    /** The worst first. */
    public enum Kind {
        /** It ends as soon as it starts, again and again. */
        AGAIN(true),
        /** The kernel ended it for want of memory. */
        KILLED(true),
        /** Its check fails. */
        UNWELL(true),
        /** It ended with an error. */
        ENDED(true),
        /** The disk Docker keeps everything on is nearly full. */
        FULL(true),
        /** Anybody can reach what should be reached by nobody. */
        OPEN(true),
        /** It is still not ready long after it started. */
        SLOW(false),
        /** Docker lets in what the firewall keeps out: {@code figure} is the port, or how many of them when they are several. */
        AROUND(false),
        /** Its log grows and nothing stops it. */
        LOG(false),
        /** It takes nearly all the memory it may. */
        TIGHT(false),
        /** It is not there any more once the server has started again. */
        STAYS_OFF(false),
        /** It keeps data in a volume nobody named: the next one made in its place starts without it. */
        NAMELESS(false),
        /** Somebody paused it. */
        PAUSED(false);

        private final boolean grave;

        Kind(boolean grave) {
            this.grave = grave;
        }

        public boolean grave() {
            return grave;
        }
    }

    public Trouble {
        said = said == null ? "" : said.strip();
    }

    public boolean grave() {
        return kind.grave();
    }
}
