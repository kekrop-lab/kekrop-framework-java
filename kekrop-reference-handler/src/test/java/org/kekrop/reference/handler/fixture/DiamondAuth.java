package org.kekrop.reference.handler.fixture;

import org.kekrop.reference.ReferenceData;

@ReferenceData
public enum DiamondAuth implements DiamondPermission {
    BOTH("both");

    private final String code;

    DiamondAuth(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }
}
