package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Header;
import org.kekrop.web.HeaderGroup;

/**
 * The header group of {@link ValidationController#search}: a MANDATORY header, so a
 * request without {@code X-Tenant} answers a {@code REQUIRED} violation with {@code in: header}, in the
 * same response as any query violation of that request.
 */
@HeaderGroup
public interface TenantHeaders {

    @Header("X-Tenant")
    @NotNull String tenant();
}
