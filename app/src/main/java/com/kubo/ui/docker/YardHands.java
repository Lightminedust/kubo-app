package com.kubo.ui.docker;

import com.kubo.model.docker.Box;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.docker.Trouble;
import com.kubo.model.network.Way;

/** What the map and the panels of the Docker screen ask for. */
interface YardHands {

    /** What is done to one container as it is. */
    enum Verb { START, STOP, RESTART, RESUME, DELETE }

    // Looking

    /** Shows this one, or all of them again when it was the one. */
    void open(Box box);

    void stack(String stack);

    void log(Box box);

    void shell(Box box);

    /** @param path where in it, or null for its root */
    void files(Box box, String path);

    void variables(Box box);

    /** The file of a stack, in the editor. */
    void file(String stack);

    /** The address people type. */
    void visit(Way way);

    /** The folder it was started from, looked at as code. Null when it has none. */
    Runnable code(Box box);

    /** The screen of the database it is. Null when it is none. */
    Runnable database(Box box);

    void network(String name);

    /** Everything that happened, to one of them or to all when null. */
    void past(Box box);

    // Changing

    void act(Box box, Verb verb);

    void settings(Box box);

    void door(Box box, PortMapping port);

    void openPort(Box box);

    void plug(Box box);

    void unplug(Box box, String network);

    /** What it keeps there: copied, put back, given a name. */
    void data(Box box, Mount mount);

    /** A folder or a volume more. */
    void give(Box box);

    /** Another version of its image. */
    void update(Box box);

    void updateAll();

    /** Which versions there are of all of them; looks for them when that was not done. */
    void versions();

    void emptyLog(Box box);

    void cure(Trouble trouble);

    /** A file from what was started by hand. */
    void compose();

    /** What stands between the internet and the containers. */
    void wall();

    /** Room on the disk. */
    void free();

    /** @param at where on the screen the right click was */
    void menu(Box box, double[] at);

    /** Reads as root what the account may not see, or null when that would say nothing more. */
    Runnable read();
}
