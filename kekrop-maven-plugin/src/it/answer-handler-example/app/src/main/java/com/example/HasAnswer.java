package com.example;

/** The class marked {@code @WithAnswer} cannot call {@code answer()}; it declares it here, and the handler overrides it. */
public interface HasAnswer {

    default int answer() {
        throw new UnsupportedOperationException("answer() is written by the build");
    }
}
