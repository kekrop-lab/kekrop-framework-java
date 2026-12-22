package org.kekrop.web.core.document;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.core.KekropWebCoreException;

/**
 * Thrown when the API-document fragments found on the classpath (or handed to {@link FragmentMerger}
 * directly, in a test) cannot be honestly assembled into one document ({@code WEB-CORE-DOCUMENT-5}): a
 * fragment that is not valid JSON, a duplicate (path, verb) pair, channel or operation id declared by
 * two different fragments (the build-time cross-controller check already rejects a duplicate route
 * inside one application build — reaching this class means it arrived anyway), a fragment in the
 * unsupported AsyncAPI 2.x shape, or a component or tag name collision whose content differs (a hard
 * error, never a silent pick).
 *
 * <p>Extends {@link KekropWebCoreException}, the same base every other startup/infrastructure failure
 * in this module uses: assembling the application's
 * own generated documentation happens at startup, or in a standalone CI step with no server running at
 * all, never while handling a request — so a failure here has no HTTP status to map to.
 */
public final class ApiDocumentMergeException extends KekropWebCoreException {

    @Serial private static final long serialVersionUID = 1L;

    /** Package-private: only this package raises it. */
    ApiDocumentMergeException(@NotNull String message) {
        super(message);
    }

    /** Package-private: only this package raises it. */
    ApiDocumentMergeException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
