package org.kekrop.it.plain;

/** A class that uses no feature of the logger: the plugin must leave it exactly as javac wrote it. */
public class Plain {

    private final String name;

    public Plain(String name) {
        this.name = name;
    }

    public String greet() {
        return "hello " + name;
    }
}
