package org.kekrop.it.wiring;

import org.kekrop.sample.Sample;

/** A main-source class both modules compile; the sample handler rewrites it once. */
@Sample
public class MainTarget {

    public int original() {
        return 42;
    }
}
