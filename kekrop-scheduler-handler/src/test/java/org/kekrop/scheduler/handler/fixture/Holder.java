package org.kekrop.scheduler.handler.fixture;

import org.kekrop.scheduler.Every;

/** A nested declaring class: its binary name carries a {@code $}, which the registrar name keeps. */
public final class Holder {

    private Holder() {}

    /** The declaring class of the nested job. */
    public static final class Nested {

        private Nested() {}

        @Every(minutes = 10)
        static void tick() {}
    }
}
