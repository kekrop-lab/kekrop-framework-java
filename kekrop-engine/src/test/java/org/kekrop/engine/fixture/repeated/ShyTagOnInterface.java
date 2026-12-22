package org.kekrop.engine.fixture.repeated;

/** {@link ShyTag} repeated on a static interface method. */
public interface ShyTagOnInterface {
    @ShyTag("a")
    @ShyTag("b")
    static void job() {}
}
