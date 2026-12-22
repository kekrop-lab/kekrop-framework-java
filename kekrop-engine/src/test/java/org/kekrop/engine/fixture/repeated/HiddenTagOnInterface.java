package org.kekrop.engine.fixture.repeated;

/** {@link HiddenTag} repeated on a static interface method. */
public interface HiddenTagOnInterface {
    @HiddenTag("a")
    @HiddenTag("b")
    static void job() {}
}
