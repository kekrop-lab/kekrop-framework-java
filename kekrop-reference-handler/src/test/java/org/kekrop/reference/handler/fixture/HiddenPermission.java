package org.kekrop.reference.handler.fixture;

import org.kekrop.reference.ReferenceData;

/** Package-private on purpose: the generated registration shares the package, so its class literal stays legal. */
@ReferenceData
enum HiddenPermission implements Permission {
    SECRET("secret");

    private final String code;

    HiddenPermission(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }
}
