package org.kekrop.engine.fixture.nest;

/** A compiled interface host whose default and static method bodies the model does not carry. */
public interface InterfaceHost {

    default int greet() {
        return 21;
    }

    static int visible() {
        return new InterfaceHost() {}.greet();
    }
}
