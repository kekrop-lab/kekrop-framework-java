package org.kekrop.it.dupgroupone;

/**
 * Naming-collision fixture, half 1 of 2: shares its artifactId + version with {@code
 * org.kekrop.it.dupgrouptwo.SharedMarker} (a different groupId's own module) - {@code App} calls both
 * static methods directly, which forces the JVM to actually load both classes off the packaged app's
 * {@code lib/} entries, proving neither jar silently overwrote the other on disk.
 */
public final class SharedMarker {

    private SharedMarker() {
    }

    public static String marker() {
        return "dupgroupone";
    }
}
