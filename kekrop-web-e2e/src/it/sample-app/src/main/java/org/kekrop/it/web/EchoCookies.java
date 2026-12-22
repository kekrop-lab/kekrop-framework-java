package org.kekrop.it.web;

import org.jetbrains.annotations.Nullable;
import org.kekrop.web.Cookie;
import org.kekrop.web.CookieGroup;

/**
 * Cookie group for the {@code /items/{id}/echo} route: proves an inbound cookie is bound
 * and reaches the handler.
 */
@CookieGroup
public interface EchoCookies {

    @Cookie("session")
    @Nullable String session();
}
