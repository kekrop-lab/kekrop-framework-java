package org.kekrop.reference.handler.fixture;

import org.kekrop.reference.ReferenceData;

@ReferenceData
public enum BillingPermission implements Permission {
    INVOICE_READ("invoice.read");

    private final String code;

    BillingPermission(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }
}
