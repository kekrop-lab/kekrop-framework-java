package org.kekrop.engine.fixture.nest;

import org.kekrop.engine.e4.FeatureA;

/** A compiled class whose class two levels deep receives a generated anonymous class. */
public class DeepDesugarHost {

    /** The class between the top-level class and the outer class. */
    public static class Member {

        /** The outer class of the generated anonymous class. */
        @FeatureA
        public static class Deep {}
    }
}
