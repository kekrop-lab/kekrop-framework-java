package org.kekrop.it;

import org.kekrop.sample.Sample;

/**
 * The acceptance target for the idempotent-package sandbox: a plain class carrying
 * {@code @Sample}, so {@code SampleHandler} rewrites it to add
 * {@code public int kekropSampleMarker() { return 1; }} on the first pass. {@code invoker.properties}
 * drives THREE 'generate' passes without an intervening {@code clean}, ending with {@code package}, so
 * {@code verify.groovy} can additionally inspect the produced jar.
 * <p>
 * The class deliberately owns one ordinary method, so the rewrite must preserve an existing (opaque) body
 * while adding the generated one - unchanged across all three passes once the plugin is idempotent.
 */
@Sample
public class Target {

    public int original() {
        return 42;
    }
}
