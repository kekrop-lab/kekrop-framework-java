package org.kekrop.it.reference.a;

import org.kekrop.it.reference.api.Permission;
import org.kekrop.reference.ReferenceData;

/** module-a's contribution: "user.read" and "user.write", with module-b's "user.rewrite" sorting between them. */
@ReferenceData
public enum AuthPermission implements Permission {
    USER_READ("user.read"),
    USER_WRITE("user.write");

    private final String code;

    AuthPermission(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }
}
