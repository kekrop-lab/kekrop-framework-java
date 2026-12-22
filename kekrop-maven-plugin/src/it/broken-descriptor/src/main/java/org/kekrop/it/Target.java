package org.kekrop.it;

/**
 * A plain compilable class for the broken-descriptor fail-fast sandbox. It carries no annotation: the build
 * must fail during the plugin's dependency scan (the single dependency ships a malformed handler descriptor),
 * long before any class rewrite would matter. Its only job is to give the sandbox something to compile so the
 * build reaches the plugin's process-classes phase.
 */
public class Target {

    public int original() {
        return 42;
    }
}
