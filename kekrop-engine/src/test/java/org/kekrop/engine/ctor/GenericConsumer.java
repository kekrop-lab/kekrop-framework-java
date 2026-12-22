package org.kekrop.engine.ctor;

import java.util.List;

/** A real compiled fixture whose constructors have generic parameter types. */
public final class GenericConsumer<T extends Number> {

    private final Object value;

    public GenericConsumer(T one, List<T> many, T[] array) {
        this.value = List.of(one, many, array);
    }

    public <U extends CharSequence> GenericConsumer(U text) {
        this.value = text;
    }

    public <A extends T> GenericConsumer(A narrower, T wider) {
        this.value = List.of(narrower, wider);
    }

    public Object value() {
        return value;
    }
}
