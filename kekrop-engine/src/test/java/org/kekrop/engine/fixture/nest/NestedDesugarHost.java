package org.kekrop.engine.fixture.nest;

import org.kekrop.engine.e4.FeatureA;

/** A compiled outer class whose nested member receives a generated anonymous class. */
public class NestedDesugarHost {

    /** The outer class of the generated anonymous class, itself nested. */
    @FeatureA
    public static class Member {}
}
