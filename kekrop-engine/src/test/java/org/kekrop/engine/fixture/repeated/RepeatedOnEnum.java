package org.kekrop.engine.fixture.repeated;

/** A repeated trigger on an enum method. */
public enum RepeatedOnEnum {
    ONE;

    @Tag("a")
    @Tag("b")
    void job() {}
}
