package org.kekrop.it.reference.b;

import org.kekrop.it.reference.api.Permission;
import org.kekrop.reference.ReferenceData;

/** module-b's contribution: keys that interleave module-a's — merged, the order alternates b, a, b, a. */
@ReferenceData
public enum BillingPermission implements Permission {
    INVOICE_READ("invoice.read"),
    USER_REWRITE("user.rewrite");

    private final String code;

    BillingPermission(String code) {
        this.code = code;
    }

    @Override
    public String code() {
        return code;
    }
}
