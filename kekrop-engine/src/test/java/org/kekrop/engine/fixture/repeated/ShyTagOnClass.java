package org.kekrop.engine.fixture.repeated;

/** {@link ShyTag} repeated on one method. */
public class ShyTagOnClass {
    @ShyTag("a")
    @ShyTag("b")
    public void job() {}
}
