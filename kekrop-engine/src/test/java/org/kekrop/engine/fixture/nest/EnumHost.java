package org.kekrop.engine.fixture.nest;

/** A compiled enum host. */
public enum EnumHost {
    FIRST,
    SECOND;

    public static int visible() {
        return values().length;
    }
}
