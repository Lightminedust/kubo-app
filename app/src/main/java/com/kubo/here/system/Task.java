package com.kubo.here.system;

/**
 * A process, as every system has them.
 *
 * @param user     whose it is, or {@code -} when this account may not know
 * @param name     what it is called, without what Windows adds to it
 * @param line     how it was started; its name when that is not said
 * @param path     where its program is, as a script names it, or empty
 * @param born     when it started, in milliseconds since 1970
 * @param resident the memory it holds, in bytes
 * @param virtual  the memory it may ask for, in bytes
 * @param busy     how long it kept a processor, in milliseconds
 * @param unit     the service it is part of, such as {@code ssh.service}, or empty
 */
public record Task(long pid, long parent, String user, String name, String line, String path, long born, long resident, long virtual,
                   long busy, int threads, int session, String unit) {
}
