package org.kekrop.engine.fixture.nest;

/** A compiled record host. */
public record RecordHost(int value) {

    public static int visible() {
        return new RecordHost(31).value();
    }
}
