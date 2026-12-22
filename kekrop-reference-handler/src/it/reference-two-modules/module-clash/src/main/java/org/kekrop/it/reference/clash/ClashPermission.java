package org.kekrop.it.reference.clash;

import org.kekrop.it.reference.api.Permission;
import org.kekrop.reference.ReferenceData;

/** Repeats module-a's "user.read" — legal in isolation, a duplicate the moment both modules are combined. */
@ReferenceData
public enum ClashPermission implements Permission {
    ALSO_USER_READ("user.read");

    private final String code;

    ClashPermission(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }
}
