package org.kekrop.it;

import org.kekrop.sample.Sample;

/**
 * The acceptance target for the idempotent-re-run sandbox: a plain class carrying
 * {@code @Sample}, so {@code SampleHandler} rewrites it to add
 * {@code public int kekropSampleMarker() { return 1; }} on the first pass. {@code invoker.properties}
 * runs the {@code process-classes}-bound {@code generate} goal twice in one build without an intervening
 * {@code clean}; {@code verify.groovy} asserts the second pass does not re-apply the rewrite.
 * <p>
 * The class deliberately owns one ordinary method, so the rewrite must preserve an existing (opaque) body
 * while adding the generated one - unchanged across both passes once the plugin is idempotent.
 */
@Sample
public class Target {

    public int original() {
        return 42;
    }
}
