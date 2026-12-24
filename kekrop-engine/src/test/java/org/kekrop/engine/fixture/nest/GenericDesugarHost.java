package org.kekrop.engine.fixture.nest;

import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.e4.FeatureA;

/**
 * A compiled generic class around the outer class of a generated anonymous class: {@code T} is declared neither by
 * {@link Member} nor by its methods.
 */
public class GenericDesugarHost<T> {

    /** The outer class of the generated anonymous class, an inner class of the generic one. */
    @FeatureA
    public class Member {

        /** Uses the host's {@code T}, so this class has to be an inner one. */
        @NotNull
        public T pass(@NotNull T value) {
            return value;
        }
    }
}
