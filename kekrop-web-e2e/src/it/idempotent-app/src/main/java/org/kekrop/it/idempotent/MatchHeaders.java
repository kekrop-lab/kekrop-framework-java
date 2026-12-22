package org.kekrop.it.idempotent;

import org.jetbrains.annotations.Nullable;
import org.kekrop.web.Header;
import org.kekrop.web.HeaderGroup;

/** The conditional header of the {@code PUT /orders/{id}} route. */
@HeaderGroup
public interface MatchHeaders {

    @Header("If-Match")
    @Nullable String ifMatch();
}
