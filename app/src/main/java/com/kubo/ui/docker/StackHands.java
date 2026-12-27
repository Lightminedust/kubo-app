package com.kubo.ui.docker;

import com.kubo.docker.ComposeCommands.Order;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Stack;

/** What can be asked of a whole stack. */
interface StackHands {

    void open(Box box);

    void edit(Stack stack);

    /** What its files say, drawn, to be changed there. */
    void settings(Stack stack);

    /** The logs of all its containers together. */
    void log(Stack stack);

    /** Its folder, on the server. */
    void files(Stack stack);

    void order(Stack stack, Order order);

    /** Its containers started, stopped or restarted by their ids, where there is no Compose. */
    void each(Stack stack, String verb);

    /** The images it had before the last update from here. */
    void goBack(Stack stack);

    /** Everything that happened to it. */
    void past(String stack);
}
