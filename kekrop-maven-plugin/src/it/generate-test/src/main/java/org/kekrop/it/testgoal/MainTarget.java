package org.kekrop.it.testgoal;

import org.kekrop.sample.Sample;

/**
 * The main-source acceptance target: after the kekrop-maven-plugin {@code
 * generate} goal runs against this project's {@code target/classes}, {@code SampleHandler} rewrites this
 * class to add {@code public int kekropSampleMarker() { return 1; }} - exactly as {@code
 * sample-rewrite}'s own {@code Target} proves, unchanged. {@code verify.groovy} asserts the
 * compiled {@code MainTarget.class} carries the marker method and is JVM-valid, proving {@code generate}'s
 * own weaving of {@code src/main} still holds now that {@code generate-test} exists alongside it.
 */
@Sample
public class MainTarget {

    public int original() {
        return 42;
    }
}
