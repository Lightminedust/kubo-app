package com.kubo.model.tools;

/** What the network screen asks its questions with, each one offered only on a server that has it. */
public enum Tool {

    PING("ping"),
    DIG("dig"),
    MTR("mtr"),
    WHOIS("whois");

    private final String binary;

    Tool(String binary) {
        this.binary = binary;
    }

    public String binary() {
        return binary;
    }
}
