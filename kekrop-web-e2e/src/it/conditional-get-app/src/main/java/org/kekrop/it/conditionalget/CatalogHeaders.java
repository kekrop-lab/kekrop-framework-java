package org.kekrop.it.conditionalget;

import org.jetbrains.annotations.Nullable;
import org.kekrop.web.Header;
import org.kekrop.web.HeaderGroup;

/** The request header a revalidating client sends back: the tag of the copy it already holds. */
@HeaderGroup
public interface CatalogHeaders {

    @Header("If-None-Match")
    @Nullable String ifNoneMatch();
}
