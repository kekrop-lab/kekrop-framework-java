package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;
import org.kekrop.web.Route;

/**
 * The real-HTTP oracle for comma-separated header binding: a single route whose header group
 * reads {@code Accept-Language} as a {@code String} and as a {@code List<String>}, and
 * {@code User-Agent} as a {@code String}, and echoes what it bound. Kept in its own controller so it
 * touches no route another {@code *IT} in this sandbox already exercises.
 */
@Route("/client-headers")
public final class ClientHeadersController {

    private ClientHeadersController() {
    }

    /** {@code GET /client-headers}: echoes the bound header-group members as JSON. */
    @Get
    public static @NotNull ClientHeadersResult headers(@NotNull ClientHeaders headers) {
        return new ClientHeadersResult(headers.acceptLanguage(), headers.acceptLanguageItems(), headers.userAgent());
    }
}
