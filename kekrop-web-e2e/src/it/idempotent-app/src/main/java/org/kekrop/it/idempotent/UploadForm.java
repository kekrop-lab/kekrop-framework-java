package org.kekrop.it.idempotent;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.UploadedFile;

/**
 * A {@code multipart/form-data} request body: one {@link String} field and one {@link UploadedFile} field,
 * which is what makes the handler treat the body as multipart. Multipart binding assigns the fields after
 * construction, so they are mutable.
 */
public final class UploadForm {

    public @NotNull String title;
    public @NotNull UploadedFile file;
}
