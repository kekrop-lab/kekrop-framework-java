package org.kekrop.engine.srcfile;

import org.kekrop.engine.e4.FeatureA;

/**
 * Compiled fixture for {@code KekropEngineSourceFileWriteBackTest}: carries {@link FeatureA}, so the engine
 * re-emits it, and its only real method throws from an opaque body. The marker comment on the throwing line
 * is how the test finds the expected line number, so keep it on that line.
 */
@FeatureA
public class SourceLineTarget {

    /** Throws from an opaque body that the write copies verbatim. */
    public int boom() {
        throw new IllegalStateException("boom"); // THROW-LINE
    }
}
