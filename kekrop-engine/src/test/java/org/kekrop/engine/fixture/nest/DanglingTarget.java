package org.kekrop.engine.fixture.nest;

import org.kekrop.engine.e4.FeatureA;

/**
 * A class whose {@code doomed()} is removed by a handler, next to an overload and a method that stay;
 * the local and anonymous classes of {@code doomed()} are not touched by any handler.
 */
@FeatureA
public class DanglingTarget {

    public static void doomed() {
        class Local {}
        new Local();
        new Object() {};
    }

    public static void doomed(int overload) {}

    public static void survivor() {
        class Kept {}
        new Kept();
    }
}
