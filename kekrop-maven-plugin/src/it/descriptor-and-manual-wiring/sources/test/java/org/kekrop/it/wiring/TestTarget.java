package org.kekrop.it.wiring;

import org.kekrop.sample.Sample;

/** A test-source class both modules compile; the sample handler rewrites it once through generate-test. */
@Sample
public class TestTarget {

    public int original() {
        return 7;
    }
}
