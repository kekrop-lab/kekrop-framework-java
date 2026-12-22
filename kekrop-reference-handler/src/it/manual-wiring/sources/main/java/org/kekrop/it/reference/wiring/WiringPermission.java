package org.kekrop.it.reference.wiring;

import org.jetbrains.annotations.NotNull;
import org.kekrop.reference.ReferenceData;

/** The reference-data enum both modules of the manual-wiring sandbox compile from the same source. */
@ReferenceData
public enum WiringPermission implements WiringElement {
    READ("wiring.read"),
    WRITE("wiring.write");

    private final String code;

    WiringPermission(String code) {
        this.code = code;
    }

    @Override
    public @NotNull String key() {
        return code;
    }
}
