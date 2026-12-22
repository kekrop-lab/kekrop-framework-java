package org.kekrop.it.idempotent;

import org.jetbrains.annotations.Nullable;
import org.kekrop.web.Header;
import org.kekrop.web.HeaderGroup;

/** The header the interceptor reads to know who calls; the sandbox's stand-in for authentication. */
@HeaderGroup
public interface UserHeaders {

    @Header("X-User")
    @Nullable String user();
}
