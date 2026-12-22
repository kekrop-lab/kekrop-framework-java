package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.UploadedFile;

/**
 * A {@code multipart/form-data} request body: carries one {@link String} field and one
 * {@link UploadedFile} field, which is exactly what makes {@code kekrop-web-handler} treat the whole
 * body as multipart rather than JSON. Multipart binding constructs this type directly (a no-argument
 * constructor) and assigns each declared field by name AFTER construction, so every bound field must be
 * mutable (non-{@code final}) — see {@code Body}'s own Javadoc.
 */
public final class UploadRequest {

    public @NotNull String title;
    public @NotNull UploadedFile file;
}
