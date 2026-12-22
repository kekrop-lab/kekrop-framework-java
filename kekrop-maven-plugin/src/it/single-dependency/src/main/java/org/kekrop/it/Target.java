package org.kekrop.it;

import org.kekrop.sample.Sample;

/**
 * The acceptance target for the single-dependency oracle: a plain class carrying {@code @Sample}. After the
 * kekrop-maven-plugin {@code generate} goal runs against this project's {@code target/classes}, the
 * auto-resolved {@code SampleHandler} rewrites this class to add
 * {@code public int kekropSampleMarker() { return 1; }}. verify.groovy asserts that the compiled
 * {@code Target.class} carries the marker method and is JVM-valid.
 * <p>
 * The class deliberately owns one ordinary method, so the rewrite must preserve an existing (opaque) body
 * while adding the generated one.
 */
@Sample
public class Target {

    public int original() {
        return 42;
    }
}
