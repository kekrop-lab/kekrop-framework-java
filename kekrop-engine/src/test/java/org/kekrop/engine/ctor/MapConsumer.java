package org.kekrop.engine.ctor;

import java.util.Map;

/**
 * A real compiled fixture carrying exactly one constructor, declaring {@code java.util.Map} — never
 * {@code java.util.HashMap} — so the write-back oracle can reproduce the original defect shape: a
 * generated body that declares a local as the narrower {@code HashMap} and hands it to this constructor
 * synthesises a descriptor this class does not declare, which the wired
 * {@link org.kekrop.engine.ClasspathConstructorResolver} must reject at write time — and a body that
 * declares the local as the exact {@code Map} type synthesises a descriptor this class does declare,
 * which must still build and execute.
 */
public final class MapConsumer {

    private final Map<String, String> value;

    public MapConsumer(Map<String, String> value) {
        this.value = value;
    }

    public Map<String, String> value() {
        return value;
    }
}
