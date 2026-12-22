package org.kekrop.engine.fixture.repeated;

/** The same trigger once and repeated on different members. */
public class SingleAndRepeatedOnClass {
    @Tag("a")
    public void once() {}

    @Tag("b")
    @Tag("c")
    public void twice() {}
}
