package org.kekrop.maven.fixture.rerun;

/**
 * A user class that happens to carry the name {@link RerunHandler} gives the companion class of
 * {@link RerunTarget}, and is itself handled: the case of a once-generated path that later holds a real
 * source class which a handler rewrites.
 */
@RerunTrigger
public class RerunTargetGenerated {}
