package org.kekrop.it.testgoal;

import org.kekrop.sample.Sample;

/**
 * The test-source acceptance target: declared under {@code src/test/java} only,
 * with NO production-source counterpart. After the kekrop-maven-plugin {@code generate-test} goal runs
 * against this project's {@code target/test-classes}, {@code SampleHandler} rewrites this class to add
 * {@code public int kekropSampleMarker() { return 1; }} - the exact same rewrite {@link MainTarget} gets
 * from {@code generate}, but woven into the TEST output tree, never {@code target/classes}.
 * {@code verify.groovy} asserts the marker is present in {@code target/test-classes} and ABSENT from the
 * built main jar.
 * <p>
 * Deliberately NOT named to match {@code maven-surefire-plugin}'s default test-class inclusion patterns
 * ({@code **&#47;Test*.java}, {@code **&#47;*Test.java}, {@code **&#47;*Tests.java}, {@code
 * **&#47;*TestCase.java}) - this class is a weaving FIXTURE, not a test case, and must never be picked up
 * and run by surefire.
 */
@Sample
public class WovenTestTarget {

    public int original() {
        return 42;
    }
}
