package org.kekrop.it;

/**
 * A plain compilable class for the handler-version-mismatch fail-fast sandbox. It carries no annotation: the
 * build must fail in the plugin's version check (MAVEN-PLUGIN-DISCOVERY-17), because the single dependency's
 * well-formed descriptor names an {@code org.kekrop.framework} handler at a version other than the plugin's,
 * before any handler resolution. Its only job is to give the sandbox something to compile so the build
 * reaches the plugin's process-classes phase.
 */
public class Target {

    public int original() {
        return 42;
    }
}
