package org.kekrop.it.web;

import org.jetbrains.annotations.Nullable;
import org.kekrop.web.Header;
import org.kekrop.web.HeaderGroup;

/**
 * Header group for the {@code /items/{id}/echo} route: proves an inbound request header is
 * bound and reaches the handler.
 */
@HeaderGroup
public interface EchoHeaders {

    @Header("X-Echo")
    @Nullable String echo();
}
