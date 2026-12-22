package org.kekrop.engine.fixture.repeated;

/** The package-private look-alike on a static interface method. */
public interface HiddenTagArrayOnInterface {
    @HiddenTagArray(@HiddenTag("a"))
    static void job() {}
}
