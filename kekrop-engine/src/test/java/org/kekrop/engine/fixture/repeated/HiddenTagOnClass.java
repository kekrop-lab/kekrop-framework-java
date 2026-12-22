package org.kekrop.engine.fixture.repeated;

/** {@link HiddenTag} repeated on one method. */
public class HiddenTagOnClass {
    @HiddenTag("a")
    @HiddenTag("b")
    public void job() {}
}
