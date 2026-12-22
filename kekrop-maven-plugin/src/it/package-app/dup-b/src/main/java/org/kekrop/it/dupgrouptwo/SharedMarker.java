package org.kekrop.it.dupgrouptwo;

/**
 * Naming-collision fixture, half 2 of 2 - see {@code
 * org.kekrop.it.dupgroupone.SharedMarker}'s own Javadoc.
 */
public final class SharedMarker {

    private SharedMarker() {
    }

    public static String marker() {
        return "dupgrouptwo";
    }
}
