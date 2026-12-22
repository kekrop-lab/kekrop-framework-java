package org.kekrop.engine.fixture.repeated;

/** A repeated trigger on a static interface method. */
public interface RepeatedOnInterface {
    @Tag("a")
    @Tag("b")
    static void job() {}
}
