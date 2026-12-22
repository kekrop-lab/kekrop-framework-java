package org.kekrop.reference.handler.fixture;

import org.kekrop.reference.ReferenceData;

@ReferenceData
public enum SpecialAuth implements SpecialPermission {
    ROOT("root");

    private final String code;

    SpecialAuth(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }
}
