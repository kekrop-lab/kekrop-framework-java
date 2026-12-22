package org.kekrop.reference.handler.fixture;

import org.kekrop.reference.ReferenceData;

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
