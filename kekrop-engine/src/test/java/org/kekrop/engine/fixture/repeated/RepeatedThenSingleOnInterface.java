package org.kekrop.engine.fixture.repeated;

/** The repeated trigger is declared before the single one. */
public interface RepeatedThenSingleOnInterface {
    @Tag("a")
    @Tag("b")
    static void twice() {}

    @Tag("c")
    static void once() {}
}
