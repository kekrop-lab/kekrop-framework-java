package org.kekrop.it;

import org.kekrop.sample.SampleCreate;

/**
 * The acceptance target for the unclean-rerun/{@code createClass} sandbox: a plain class
 * carrying {@code @SampleCreate}, so {@code SampleCreateHandler} creates a brand-new COMPANION class
 * ({@code org.kekrop.it.TargetKekropSampleCreated}) from scratch rather than editing this class. {@code
 * invoker.properties} runs the {@code process-classes}-bound {@code generate} goal twice in one build with
 * no intervening {@code clean}; {@code verify.groovy} asserts the second pass does not fail on the
 * companion's own on-disk collision.
 */
@SampleCreate
public class Target {

    public int original() {
        return 42;
    }
}
