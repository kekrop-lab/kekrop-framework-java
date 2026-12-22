package org.kekrop.reference.handler.fixture;

import org.kekrop.reference.ReferenceData;

/** Hosts a nested annotated enum, whose binary name contains a {@code $}. */
public final class Holder {

    private Holder() {}

    @ReferenceData
    public enum Nested implements Permission {
        INNER("inner");

        private final String code;

        Nested(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }
    }
}
